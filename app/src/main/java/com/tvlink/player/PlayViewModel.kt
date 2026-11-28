package com.tvlink.player

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.exoplayer.ExoPlayer
import com.tvlink.data.Episode
import com.tvlink.data.RankedCandidate
import com.tvlink.data.TitleResolver
import com.tvlink.data.WsyzyRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

/** 解析→播放的 UI 状态 */
sealed interface PlayState {
    data object Idle : PlayState

    /** 正在解析，message 为当前阶段提示 */
    data class Loading(val message: String) : PlayState

    /** 搜到多个候选，需用户选择 */
    data class PickCandidate(val candidates: List<RankedCandidate>) : PlayState

    /** 播放就绪 */
    data class Ready(
        val title: String,
        val episodes: List<Episode>,
        val currentIndex: Int,
    ) : PlayState

    data class Error(val message: String) : PlayState
}

class PlayViewModel(application: Application) : AndroidViewModel(application) {

    private val repo = WsyzyRepository

    private val _state = MutableStateFlow<PlayState>(PlayState.Idle)
    val state: StateFlow<PlayState> = _state.asStateFlow()

    private val _controlsVisible = MutableStateFlow(false)
    val controlsVisible: StateFlow<Boolean> = _controlsVisible.asStateFlow()

    /** 当前链路上下文：片名 + 链接里识别到的集数 */
    private var pendingTitle = ""
    private var pendingEpisodeNo = 0

    /** ExoPlayer 由 ViewModel 持有，跨页面（选候选/播放）复用 */
    val exoPlayer: ExoPlayer by lazy {
        ExoPlayer.Builder(application).build()
    }

    /**
     * 入口：输入视频平台链接 → 片名 → 候选。
     * 候选唯一或明显命中（精确/前缀）时直接取第一部；否则进入候选选择。
     */
    fun resolveLink(url: String) {
        val link = url.trim()
        if (link.isEmpty()) {
            _state.value = PlayState.Error("请输入视频链接")
            return
        }
        if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) {
            _state.value = PlayState.Error("链接需以 http(s):// 开头")
            return
        }
        viewModelScope.launch {
            _state.value = PlayState.Loading("正在读取页面片名…")
            val resolved = TitleResolver.resolve(link)
            if (resolved.title.isEmpty()) {
                _state.value = PlayState.Error("无法读取片名，请检查链接是否可访问")
                return@launch
            }
            pendingTitle = resolved.title
            pendingEpisodeNo = resolved.episode
            val title = resolved.title

            _state.value = PlayState.Loading("正在搜索「$title」…")
            val candidates = repo.search(title)
            when {
                candidates.isEmpty() -> {
                    _state.value = PlayState.Error("资源站未搜到「$title」")
                }
                candidates.size == 1 || candidates.first().score >= 3 -> {
                    loadEpisodes(candidates.first())
                }
                else -> {
                    _state.value = PlayState.PickCandidate(candidates)
                }
            }
        }
    }

    /** 用户从候选列表选中一部 */
    fun selectCandidate(candidate: RankedCandidate) {
        pendingTitle = candidate.name
        loadEpisodes(candidate)
    }

    private fun loadEpisodes(candidate: RankedCandidate) {
        viewModelScope.launch {
            _state.value = PlayState.Loading("正在获取「${candidate.name}」分集…")
            val episodes = repo.episodes(candidate.id)
            if (episodes.isEmpty()) {
                _state.value = PlayState.Error("未获取到分集，请换个片源")
                return@launch
            }
            // 按链接里的集数定位（第 N 集 → index N-1），否则第一集
            val idx = if (pendingEpisodeNo in 1..episodes.size) pendingEpisodeNo - 1 else 0
            _state.value = PlayState.Ready(pendingTitle, episodes, idx)
            playEpisode(idx)
        }
    }

    /** 播放指定分集 */
    fun playEpisode(index: Int) {
        val s = _state.value as? PlayState.Ready ?: return
        if (index !in s.episodes.indices) return
        _state.value = s.copy(currentIndex = index)
        val url = s.episodes[index].url
        // 显式指定 M3U8 类型，避免资源站地址不带 .m3u8 后缀时识别失败
        val item = MediaItem.Builder()
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .build()
        exoPlayer.setMediaItem(item)
        exoPlayer.prepare()
        exoPlayer.playWhenReady = true
    }

    fun togglePlayPause() {
        if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
    }

    fun seekBy(deltaMs: Long) {
        val duration = exoPlayer.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val target = (exoPlayer.currentPosition + deltaMs).coerceIn(0, duration)
        exoPlayer.seekTo(target)
    }

    fun skipEpisode(delta: Int) {
        val s = _state.value as? PlayState.Ready ?: return
        val next = s.currentIndex + delta
        if (next in s.episodes.indices) playEpisode(next)
    }

    fun toggleControls() {
        _controlsVisible.value = !_controlsVisible.value
    }

    fun backToIdle() {
        exoPlayer.stop()
        _state.value = PlayState.Idle
        _controlsVisible.value = false
    }

    fun isPlaying(): Boolean = exoPlayer.isPlaying

    override fun onCleared() {
        exoPlayer.release()
        super.onCleared()
    }
}
