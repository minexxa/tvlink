package com.tvlink.player

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.VideoSize
import androidx.media3.exoplayer.ExoPlayer
import com.tvlink.danmaku.DanmakuLoadResult
import com.tvlink.danmaku.DanmakuManager
import com.tvlink.danmaku.DanmuSettings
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

/** 倍速 / 画面比例选项（对照 ubox PlayerOptions）。 */
object PlayerOptions {
    /** 菜单里的倍速档位（长按加速固定 3.0x，不在此列）。 */
    val SPEEDS = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f, 3.0f)

    /** 0 默认(适应) / 1 16:9 / 2 4:3 / 3 填充(拉伸) / 4 原始 / 5 裁剪(铺满)。 */
    val SCALE_NAMES = listOf("默认", "16:9", "4:3", "填充", "原始", "裁剪")

    const val BOOST_SPEED = 3.0f

    fun speedLabel(v: Float): String =
        if (v == v.toInt().toFloat()) "${v.toInt()}.0x" else "${v}x"
}

class PlayViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = WsyzyRepository
    private val prefs = application.getSharedPreferences("tvlink_play", Context.MODE_PRIVATE)

    private val _state = MutableStateFlow<PlayState>(PlayState.Idle)
    val state: StateFlow<PlayState> = _state.asStateFlow()

    // ---------------- 播放状态（驱动全屏播放页） ----------------

    private val _position = MutableStateFlow(0L)
    val position: StateFlow<Long> = _position.asStateFlow()
    private val _duration = MutableStateFlow(0L)
    val duration: StateFlow<Long> = _duration.asStateFlow()
    private val _bufferedMs = MutableStateFlow(0L)
    val bufferedMs: StateFlow<Long> = _bufferedMs.asStateFlow()
    private val _buffering = MutableStateFlow(false)
    val buffering: StateFlow<Boolean> = _buffering.asStateFlow()
    private val _playing = MutableStateFlow(false)
    val playing: StateFlow<Boolean> = _playing.asStateFlow()

    /** 播放错误文案；空串 = 无错误。 */
    private val _error = MutableStateFlow("")
    val error: StateFlow<String> = _error.asStateFlow()

    private val _videoWidth = MutableStateFlow(0)
    val videoWidth: StateFlow<Int> = _videoWidth.asStateFlow()
    private val _videoHeight = MutableStateFlow(0)
    val videoHeight: StateFlow<Int> = _videoHeight.asStateFlow()

    /** 菜单选择的倍速（长按加速期间实际速度为 3x，不改这个值）。 */
    private val _speed = MutableStateFlow(1.0f)
    val speed: StateFlow<Float> = _speed.asStateFlow()

    private val _scaleType = MutableStateFlow(0)
    val scaleType: StateFlow<Int> = _scaleType.asStateFlow()

    private val _skipStartSec = MutableStateFlow(0)
    val skipStartSec: StateFlow<Int> = _skipStartSec.asStateFlow()
    private val _skipEndSec = MutableStateFlow(0)
    val skipEndSec: StateFlow<Int> = _skipEndSec.asStateFlow()

    /** 长按 ↑ 的 3x 加速中。 */
    private val _boosting = MutableStateFlow(false)
    val boosting: StateFlow<Boolean> = _boosting.asStateFlow()

    /** 一次性提示（toast） */
    private val _toast = MutableStateFlow("")
    val toast: StateFlow<String> = _toast.asStateFlow()

    private var pendingTitle = ""
    /** 页面解析出的原始片名：弹幕按它搜（资源站候选名常带"国语/高清"等后缀，匹配度差）。 */
    private var danmuTitle = ""
    private var pendingEpisodeNo = 0
    /** 当前片源 id：倍速/画面/片头尾按片源持久化。 */
    private var vodKey = ""
    private var endSkipFired = false
    private var progressJob: Job? = null
    private var toastJob: Job? = null
    private var danmakuJob: Job? = null

    val exoPlayer: ExoPlayer by lazy {
        ExoPlayer.Builder(application).build().apply {
            addListener(object : Player.Listener {
                override fun onPlaybackStateChanged(state: Int) {
                    val buffering = state == Player.STATE_BUFFERING
                    _buffering.value = buffering
                    DanmakuManager.setBuffering(buffering)
                    when (state) {
                        Player.STATE_READY -> _error.value = ""
                        Player.STATE_ENDED -> onEnded()
                    }
                }

                override fun onIsPlayingChanged(isPlaying: Boolean) {
                    _playing.value = isPlaying
                    DanmakuManager.setPlaying(isPlaying)
                }

                override fun onVideoSizeChanged(videoSize: VideoSize) {
                    // 像素宽高比不是 1 的视频，用显示宽度参与"原始"尺寸与比例计算。
                    _videoWidth.value = (videoSize.width * videoSize.pixelWidthHeightRatio).toInt()
                    _videoHeight.value = videoSize.height
                }

                override fun onPlayerError(error: PlaybackException) {
                    _buffering.value = false
                    _error.value = "播放出错：${error.message ?: error.errorCodeName}"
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
                val pos = exoPlayer.currentPosition.coerceAtLeast(0)
                val dur = exoPlayer.duration.takeIf { it > 0 } ?: 0L
                _position.value = pos
                _duration.value = dur
                _bufferedMs.value = exoPlayer.bufferedPosition
                checkSkipEnd(pos, dur)
                // 弹幕时间轴同步（只在 seek 跳变 / 首次就绪时对齐，其余交给库自走）
                DanmakuManager.syncPosition(pos, exoPlayer.isPlaying)
                delay(200)
            }
        }
    }

    // ---------------- 解析 → 选片源 → 取分集 ----------------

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
            danmuTitle = resolved.title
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
            vodKey = candidate.id
            loadConfig()
            val idx = if (pendingEpisodeNo in 1..episodes.size) pendingEpisodeNo - 1 else 0
            _state.value = PlayState.Ready(pendingTitle, episodes, idx)
            playEpisode(idx)
        }
    }

    // ---------------- 播放 / 换集 ----------------

    fun playEpisode(index: Int) {
        val s = _state.value as? PlayState.Ready ?: return
        if (index !in s.episodes.indices) return
        _state.value = s.copy(currentIndex = index)
        val url = s.episodes[index].url
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        endSkipFired = false
        _error.value = ""
        _position.value = 0L
        _duration.value = 0L
        _bufferedMs.value = 0L
        // 起始位置：设置了片头就直接从片头之后开始
        exoPlayer.setMediaItem(item, _skipStartSec.value * 1000L)
        exoPlayer.playbackParameters = exoPlayer.playbackParameters
            .withSpeed(if (_boosting.value) PlayerOptions.BOOST_SPEED else _speed.value)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
        // 换集：作废上一集在途的搜索/加载并清空画面，再按新集搜弹幕
        launchDanmakuLoad()
    }

    fun skipEpisode(delta: Int) {
        val s = _state.value as? PlayState.Ready ?: return
        val next = s.currentIndex + delta
        if (next in s.episodes.indices) {
            playEpisode(next)
        } else if (delta > 0) {
            showToast("已经是最后一集了")
        }
    }

    fun hasPrev(): Boolean = (_state.value as? PlayState.Ready)?.let { it.currentIndex > 0 } ?: false
    fun hasNext(): Boolean = (_state.value as? PlayState.Ready)?.let { it.currentIndex + 1 < it.episodes.size } ?: false

    /** 重播当前集（出错后重试）。 */
    fun retry() {
        val s = _state.value as? PlayState.Ready ?: return
        playEpisode(s.currentIndex)
    }

    private fun onEnded() {
        // 对照 ubox：播完自动下一集
        skipEpisode(1)
    }

    /** 片尾自动下一集（设置了片尾秒数、且还有下一集时）。 */
    private fun checkSkipEnd(pos: Long, dur: Long) {
        val et = _skipEndSec.value
        if (et <= 0 || endSkipFired || dur <= et * 1000L || pos <= 0) return
        if (!hasNext()) return
        if (pos + et * 1000L >= dur) {
            endSkipFired = true
            showToast("已跳过片尾")
            skipEpisode(1)
        }
    }

    // ---------------- 播放控制 ----------------

    val positionNow: Long get() = exoPlayer.currentPosition.coerceAtLeast(0)
    val durationNow: Long get() = exoPlayer.duration.takeIf { it > 0 } ?: 0L
    val isPlayingNow: Boolean get() = exoPlayer.isPlaying

    fun play() { exoPlayer.play() }
    fun pause() { exoPlayer.pause() }
    fun playOrPause() { if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play() }

    fun seekBy(seconds: Int) {
        val dur = durationNow
        var target = exoPlayer.currentPosition + seconds * 1000L
        if (target < 0) target = 0
        if (dur > 0 && target > dur) target = dur
        seekTo(target)
    }

    fun seekTo(ms: Long) {
        exoPlayer.seekTo(ms)
        _position.value = ms
        DanmakuManager.resync()
    }

    // ---------------- 倍速 / 画面 / 片头尾 / 长按加速 ----------------

    fun setSpeed(v: Float) {
        _speed.value = v
        if (!_boosting.value) exoPlayer.playbackParameters = exoPlayer.playbackParameters.withSpeed(v)
        DanmakuManager.resync()
        saveConfig()
    }

    fun setScale(type: Int) {
        _scaleType.value = type.coerceIn(0, PlayerOptions.SCALE_NAMES.size - 1)
        saveConfig()
    }

    fun markSkipStart() {
        _skipStartSec.value = (exoPlayer.currentPosition / 1000L).toInt().coerceAtLeast(0)
        saveConfig()
    }

    fun markSkipEnd() {
        val dur = durationNow
        if (dur <= 0) return
        _skipEndSec.value = ((dur - exoPlayer.currentPosition) / 1000L).toInt().coerceAtLeast(0)
        saveConfig()
    }

    fun clearSkip() {
        _skipStartSec.value = 0
        _skipEndSec.value = 0
        saveConfig()
    }

    fun boostStart() {
        if (_boosting.value || !exoPlayer.isPlaying) return
        _boosting.value = true
        exoPlayer.playbackParameters = exoPlayer.playbackParameters.withSpeed(PlayerOptions.BOOST_SPEED)
    }

    fun boostEnd() {
        if (!_boosting.value) return
        _boosting.value = false
        exoPlayer.playbackParameters = exoPlayer.playbackParameters.withSpeed(_speed.value)
        // 3x 期间库按 1x 走，松手后把弹幕时间轴对齐回视频位置
        DanmakuManager.resync()
    }

    private fun cfgKey(name: String) = "cfg_${vodKey}_$name"

    private fun loadConfig() {
        _speed.value = prefs.getFloat(cfgKey("sp"), 1.0f)
        _scaleType.value = prefs.getInt(cfgKey("sc"), 0).coerceIn(0, PlayerOptions.SCALE_NAMES.size - 1)
        _skipStartSec.value = prefs.getInt(cfgKey("st"), 0).coerceAtLeast(0)
        _skipEndSec.value = prefs.getInt(cfgKey("et"), 0).coerceAtLeast(0)
    }

    private fun saveConfig() {
        if (vodKey.isEmpty()) return
        prefs.edit()
            .putFloat(cfgKey("sp"), _speed.value)
            .putInt(cfgKey("sc"), _scaleType.value)
            .putInt(cfgKey("st"), _skipStartSec.value)
            .putInt(cfgKey("et"), _skipEndSec.value)
            .apply()
    }

    // ---------------- 弹幕 ----------------

    /** 换集：作废上一集在途的搜索/加载并清空画面，再按片名 + 当前集自动搜弹幕（对照 ubox launchDanmakuLoad）。 */
    private fun launchDanmakuLoad() {
        danmakuJob?.cancel()
        DanmakuManager.reset()
        searchDanmakuForCurrent()
    }

    private fun searchDanmakuForCurrent() {
        val s = _state.value as? PlayState.Ready ?: return
        if (!DanmuSettings.open) return
        val epName = s.episodes.getOrNull(s.currentIndex)?.name.orEmpty()
        // 集名含数字（"第3集"）就用集名；"正片/HD"之类无数字时退回序号
        val episode = if (epName.any { it.isDigit() }) epName else (s.currentIndex + 1).toString()
        val title = danmuTitle.ifEmpty { s.title }
        danmakuJob?.cancel()
        danmakuJob = viewModelScope.launch {
            reportDanmaku(DanmakuManager.loadBySearch(title, episode))
        }
    }

    /** 云搜弹窗默认搜索词：页面原始片名。 */
    fun danmuSearchWord(): String =
        danmuTitle.ifEmpty { (_state.value as? PlayState.Ready)?.title.orEmpty() }

    /** 加载云搜选中的弹幕源。 */
    fun loadDanmakuSource(source: String) {
        danmakuJob?.cancel()
        danmakuJob = viewModelScope.launch {
            reportDanmaku(DanmakuManager.loadSource(source))
        }
    }

    private fun reportDanmaku(result: DanmakuLoadResult) {
        when (result) {
            DanmakuLoadResult.OK -> showToast("弹幕已加载")
            DanmakuLoadResult.EMPTY -> showToast("未找到弹幕")
            DanmakuLoadResult.FAILED -> showToast("弹幕加载失败")
            DanmakuLoadResult.SUPERSEDED, DanmakuLoadResult.SKIPPED -> {}
        }
    }

    fun toggleDanmu() {
        val next = !DanmuSettings.open
        DanmuSettings.setOpen(next)
        DanmakuManager.applySettings()
        // 关着进来的这一集没加载过弹幕：开启时补一次搜索
        if (next && !DanmakuManager.hasDanmaku) searchDanmakuForCurrent()
        showToast(if (next) "弹幕已开启" else "弹幕已关闭")
    }

    // ---------------- 其它 ----------------

    fun backToIdle() {
        exoPlayer.stop()
        danmakuJob?.cancel()
        DanmakuManager.reset()
        _boosting.value = false
        _error.value = ""
        _state.value = PlayState.Idle
    }

    fun showToast(msg: String) {
        _toast.value = msg
        toastJob?.cancel()
        toastJob = viewModelScope.launch {
            delay(1800)
            _toast.value = ""
        }
    }

    override fun onCleared() {
        progressJob?.cancel()
        toastJob?.cancel()
        danmakuJob?.cancel()
        DanmakuManager.reset()
        DanmakuManager.detachAll()
        exoPlayer.release()
        super.onCleared()
    }
}
