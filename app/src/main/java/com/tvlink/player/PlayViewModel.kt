package com.tvlink.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import com.tvlink.data.DanmakuRepository
import com.tvlink.data.DanmuSettings
import com.tvlink.data.Episode
import com.tvlink.data.RankedCandidate
import com.tvlink.data.TitleResolver
import com.tvlink.data.WsyzyRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 解析→播放的 UI 状态 */
sealed interface PlayState {
    data object Idle : PlayState
    data class Loading(val message: String) : PlayState
    data class PickCandidate(val candidates: List<RankedCandidate>) : PlayState
    data class Ready(
        val title: String,
        val episodes: List<Episode>,
        val currentIndex: Int,
    ) : PlayState
    data class Error(val message: String) : PlayState
}

enum class DanmuLoadStatus { IDLE, LOADING, LOADED, NONE, FAILED }

class PlayViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = WsyzyRepository
    private val danmakuRepo = DanmakuRepository

    private val _state = MutableStateFlow<PlayState>(PlayState.Idle)
    val state: StateFlow<PlayState> = _state.asStateFlow()

    private val _controlsVisible = MutableStateFlow(false)
    val controlsVisible: StateFlow<Boolean> = _controlsVisible.asStateFlow()

    /** 播放进度（定时采样，驱动进度条） */
    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()
    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()
    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering.asStateFlow()

    /** 倍速：1.0 / 1.25 / 1.5 / 2.0 */
    private val _speed = MutableStateFlow(1.0f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    /** 长按快进中的倍率（0 = 未快进） */
    private val _fastForward = MutableStateFlow(0f)
    val fastForward: StateFlow<Float> = _fastForward.asStateFlow()

    /** 弹幕加载状态 */
    private val _danmuStatus = MutableStateFlow(DanmuLoadStatus.IDLE)
    val danmuStatus: StateFlow<DanmuLoadStatus> = _danmuStatus.asStateFlow()

    /** 云搜弹幕候选 */
    private val _danmuCandidates = MutableStateFlow<List<DanmakuRepository.SearchResult>>(emptyList())
    val danmuCandidates: StateFlow<List<DanmakuRepository.SearchResult>> = _danmuCandidates.asStateFlow()
    private val _danmuPickerOpen = MutableStateFlow(false)
    val danmuPickerOpen: StateFlow<Boolean> = _danmuPickerOpen.asStateFlow()

    /** 弹幕设置面板开关 */
    private val _danmuSettingsOpen = MutableStateFlow(false)
    val danmuSettingsOpen: StateFlow<Boolean> = _danmuSettingsOpen.asStateFlow()

    /** 一次性提示（toast） */
    private val _toast = MutableStateFlow("")
    val toast: StateFlow<String> = _toast.asStateFlow()

    private var pendingTitle = ""
    private var pendingEpisodeNo = 0
    private var progressJob: Job? = null
    private var toastJob: Job? = null

    val exoPlayer: ExoPlayer by lazy {
        ExoPlayer.Builder(application).build().apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    _buffering.value = state == Player.STATE_BUFFERING
                }
                override fun onPlayerError(error: PlaybackException) {
                    showToast("播放出错：${error.message ?: "未知错误"}")
                }
            })
        }
    }

    init {
        DanmuSettings.init(application)
        startProgressLoop()
    }

    private fun startProgressLoop() {
        progressJob?.cancel()
        progressJob = viewModelScope.launch {
            while (isActive) {
                _position.value = exoPlayer.currentPosition
                _duration.value = exoPlayer.duration.takeIf { it > 0 } ?: 0L
                // 弹幕时间轴同步（含 seek 对齐）
                DanmakuController.sync(_position.value, exoPlayer.isPlaying)
                delay(200)
            }
        }
    }

    fun resolveLink(url: String) {
        val link = url.trim()
        if (link.isEmpty()) { _state.value = PlayState.Error("请输入视频链接"); return }
        if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) {
            _state.value = PlayState.Error("链接需以 http(s):// 开头"); return
        }
        viewModelScope.launch {
            _state.value = PlayState.Loading("正在读取页面片名…")
            val resolved = TitleResolver.resolve(link)
            if (resolved.title.isEmpty()) {
                _state.value = PlayState.Error("无法读取片名，请检查链接是否可访问"); return@launch
            }
            pendingTitle = resolved.title
            pendingEpisodeNo = resolved.episode
            val title = resolved.title

            _state.value = PlayState.Loading("正在搜索「$title」…")
            val candidates = repo.search(title)
            when {
                candidates.isEmpty() -> _state.value = PlayState.Error("资源站未搜到「$title」")
                candidates.size == 1 || candidates.first().score >= 3 -> loadEpisodes(candidates.first())
                else -> _state.value = PlayState.PickCandidate(candidates)
            }
        }
    }

    fun selectCandidate(candidate: RankedCandidate) {
        pendingTitle = candidate.name
        loadEpisodes(candidate)
    }

    private fun loadEpisodes(candidate: RankedCandidate) {
        viewModelScope.launch {
            _state.value = PlayState.Loading("正在获取「${candidate.name}」分集…")
            val episodes = repo.episodes(candidate.id)
            if (episodes.isEmpty()) {
                _state.value = PlayState.Error("未获取到分集，请换个片源"); return@launch
            }
            val idx = if (pendingEpisodeNo in 1..episodes.size) pendingEpisodeNo - 1 else 0
            _state.value = PlayState.Ready(pendingTitle, episodes, idx)
            playEpisode(idx)
        }
    }

    fun playEpisode(index: Int) {
        val s = _state.value as? PlayState.Ready ?: return
        if (index !in s.episodes.indices) return
        _state.value = s.copy(currentIndex = index)
        val url = s.episodes[index].url
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        exoPlayer.setMediaItem(item)
        exoPlayer.playbackParameters = exoPlayer.playbackParameters.withSpeed(_speed.value)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        _position.value = 0L
        _duration.value = 0L
        // 换集自动搜弹幕
        loadDanmakuForCurrent()
    }

    /** 自动搜弹幕（片名 + 当前集数） */
    fun loadDanmakuForCurrent() {
        val s = _state.value as? PlayState.Ready ?: return
        if (!DanmuSettings.open.value) return
        viewModelScope.launch {
            _danmuStatus.value = DanmuLoadStatus.LOADING
            val epName = s.episodes.getOrNull(s.currentIndex)?.name.orEmpty()
            val epNo = (s.currentIndex + 1).toString()
            val xml = danmakuRepo.search(s.title, epNo.ifEmpty { epName })
            if (xml.isNullOrEmpty()) {
                _danmuStatus.value = DanmuLoadStatus.NONE
                showToast("未找到弹幕")
                return@launch
            }
            DanmakuController.load(xml)
            DanmakuController.setEnabled(true)
            _danmuStatus.value = DanmuLoadStatus.LOADED
            showToast("弹幕已加载")
        }
    }

    /** 云搜弹幕：列出候选 */
    fun searchDanmakuList() {
        val s = _state.value as? PlayState.Ready ?: return
        viewModelScope.launch {
            showToast("正在云搜弹幕…")
            val list = danmakuRepo.searchList(s.title)
            _danmuCandidates.value = list
            _danmuPickerOpen.value = list.isNotEmpty()
            if (list.isEmpty()) showToast("未搜到弹幕候选")
        }
    }

    /** 选中云搜候选 */
    fun selectDanmuCandidate(index: Int) {
        val result = _danmuCandidates.value.getOrNull(index) ?: return
        _danmuPickerOpen.value = false
        viewModelScope.launch {
            _danmuStatus.value = DanmuLoadStatus.LOADING
            val xml = danmakuRepo.loadSearchResult(result)
            if (xml.isNullOrEmpty()) {
                _danmuStatus.value = DanmuLoadStatus.FAILED
                showToast("弹幕加载失败")
                return@launch
            }
            DanmakuController.load(xml)
            DanmakuController.setEnabled(true)
            _danmuStatus.value = DanmuLoadStatus.LOADED
            showToast("弹幕已加载：${result.name}")
        }
    }

    fun closeDanmuPicker() { _danmuPickerOpen.value = false }
    fun openDanmuSettings() { _danmuSettingsOpen.value = true }
    fun closeDanmuSettings() { _danmuSettingsOpen.value = false }

    fun toggleDanmu() {
        val next = !DanmuSettings.open.value
        DanmuSettings.setOpen(next)
        DanmakuController.setEnabled(next)
        if (next && _danmuStatus.value == DanmuLoadStatus.IDLE) loadDanmakuForCurrent()
        showToast(if (next) "弹幕已开" else "弹幕已关")
    }

    fun applyDanmuSettings() {
        DanmakuController.applySettings()
        _danmuSettingsOpen.value = false
        showToast("弹幕设置已保存")
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekBy(deltaMs: Long) {
        val duration = exoPlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0, duration)
        exoPlayer.seekTo(target)
        _position.value = target
    }

    /** 进度条拖动跳转 */
    fun seekTo(fraction: Float) {
        val duration = exoPlayer.duration.takeIf { it > 0 } ?: return
        val target = (duration * fraction.coerceIn(0f, 1f)).toLong()
        exoPlayer.seekTo(target)
        _position.value = target
    }

    fun skipEpisode(delta: Int) {
        val s = _state.value as? PlayState.Ready ?: return
        val next = s.currentIndex + delta
        if (next in s.episodes.indices) playEpisode(next)
    }

    /** 倍速切换（按钮循环） */
    fun cycleSpeed() {
        val speeds = floatArrayOf(1.0f, 1.25f, 1.5f, 2.0f)
        val idx = speeds.indexOfFirst { it >= _speed.value - 0.01f }
        val next = speeds[(idx + 1) % speeds.size]
        _speed.value = next
        exoPlayer.playbackParameters = exoPlayer.playbackParameters.withSpeed(next)
        showToast("倍速 ${next}x")
    }

    /** 长按快进：按住时倍率递增 */
    fun startFastForward() {
        if (_fastForward.value != 0f) return
        _fastForward.value = 2f
        exoPlayer.playbackParameters = exoPlayer.playbackParameters.withSpeed(2f)
    }

    fun stopFastForward() {
        if (_fastForward.value == 0f) return
        _fastForward.value = 0f
        exoPlayer.playbackParameters = exoPlayer.playbackParameters.withSpeed(_speed.value)
    }

    fun toggleControls() { _controlsVisible.value = !_controlsVisible.value }
    fun showControls() { _controlsVisible.value = true }

    fun backToIdle() {
        exoPlayer.stop()
        DanmakuController.clear()
        _state.value = PlayState.Idle
        _controlsVisible.value = false
        _danmuStatus.value = DanmuLoadStatus.IDLE
        _danmuPickerOpen.value = false
        _danmuSettingsOpen.value = false
    }

    fun showToast(msg: String) {
        _toast.value = msg
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(1800)
            _toast.value = ""
        }
    }

    fun isPlaying(): Boolean = exoPlayer.isPlaying

    override fun onCleared() {
        progressJob?.cancel()
        toastJob?.cancel()
        DanmakuController.release()
        exoPlayer.release()
        super.onCleared()
    }
}
