package com.tvlink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.tvlink.player.DanmakuController
import com.tvlink.player.DanmuLoadStatus
import com.tvlink.player.PlayState
import com.tvlink.player.PlayViewModel
import master.flame.danmaku.ui.widget.DanmakuView

/** 全屏播放页：ExoPlayer + DanmakuFlameMaster + 自绘 TV 控件 */
@Composable
fun PlayerScreen(
    viewModel: PlayViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val controls by viewModel.controlsVisible.collectAsState()
    val position by viewModel.position.collectAsState()
    val duration by viewModel.duration.collectAsState()
    val speed by viewModel.speed.collectAsState()
    val fastForward by viewModel.fastForward.collectAsState()
    val danmuStatus by viewModel.danmuStatus.collectAsState()
    val danmuCandidates by viewModel.danmuCandidates.collectAsState()
    val danmuPickerOpen by viewModel.danmuPickerOpen.collectAsState()
    val danmuSettingsOpen by viewModel.danmuSettingsOpen.collectAsState()
    val toast by viewModel.toast.collectAsState()
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        DanmakuController.applySettings()
        focus.requestFocus()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type == KeyEventType.KeyUp) {
                    if (event.key == Key.DirectionRight) viewModel.stopFastForward()
                    return@onKeyEvent true
                }
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Enter, Key.DirectionCenter -> {
                        viewModel.togglePlayPause()
                        viewModel.showControls()
                        true
                    }
                    Key.DirectionLeft -> { viewModel.seekBy(-10_000); viewModel.showControls(); true }
                    Key.DirectionRight -> { viewModel.startFastForward(); viewModel.showControls(); true }
                    Key.DirectionUp -> { viewModel.skipEpisode(-1); true }
                    Key.DirectionDown -> { viewModel.skipEpisode(1); true }
                    Key.Back -> {
                        when {
                            danmuPickerOpen -> viewModel.closeDanmuPicker()
                            danmuSettingsOpen -> viewModel.closeDanmuSettings()
                            else -> onBack()
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        // 视频
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    player = viewModel.exoPlayer
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                }
            },
            modifier = Modifier.fillMaxSize(),
        )

        // 弹幕覆盖层
        AndroidView(
            factory = { context ->
                DanmakuView(context).apply {
                    DanmakuController.attach(this)
                }
            },
            update = { v ->
                v.translationY = com.tvlink.data.DanmuSettings.topMargin.value.toFloat()
            },
            modifier = Modifier.fillMaxSize(),
        )

        val ready = state as? PlayState.Ready

        // 左上角片名（始终显示）
        if (ready != null) {
            Text(
                text = ready.title + (ready.episodes.getOrNull(ready.currentIndex)?.name?.let { " · $it" } ?: ""),
                color = Color.White,
                fontSize = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(16.dp)
                    .background(Color(0x88000000), RoundedCornerShape(4.dp))
                    .padding(horizontal = 10.dp, vertical = 5.dp),
            )
        }

        // 加载 / 错误
        when (state) {
            is PlayState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
            is PlayState.Error -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text((state as PlayState.Error).message, color = Color.White, fontSize = 20.sp)
            }
            else -> {}
        }

        // 长按快进提示
        if (fastForward > 0f) {
            Text(
                text = "▶▶ ${fastForward.toInt()}x 快进中",
                color = Color(0xFFFFD54F),
                fontSize = 24.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(20.dp),
            )
        }

        // 控制栏
        if (controls && ready != null) {
            ControlOverlay(
                title = ready.title,
                position = position,
                duration = duration,
                speed = speed,
                danmuStatus = danmuStatus,
                onSeek = { viewModel.seekTo(it) },
                onPrev = { viewModel.skipEpisode(-1) },
                onNext = { viewModel.skipEpisode(1) },
                onEpisodePicker = { viewModel.showToast("↑↓ 键切换上下集") },
                onDanmuSearch = { viewModel.searchDanmakuList() },
                onSpeed = { viewModel.cycleSpeed() },
                onDanmuToggle = { viewModel.toggleDanmu() },
                onDanmuSettings = { viewModel.openDanmuSettings() },
            )
        }

        // Toast
        if (toast.isNotEmpty()) {
            Text(
                text = toast,
                color = Color.White,
                fontSize = 18.sp,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Color(0xCC000000), RoundedCornerShape(8.dp))
                    .padding(horizontal = 24.dp, vertical = 12.dp),
            )
        }

        // 云搜弹幕弹窗
        if (danmuPickerOpen) {
            DanmuPickerDialog(
                candidates = danmuCandidates,
                onSelect = { viewModel.selectDanmuCandidate(it) },
                onDismiss = { viewModel.closeDanmuPicker() },
            )
        }

        // 弹幕设置面板
        if (danmuSettingsOpen) {
            DanmuSettingsPanel(
                onDismiss = { viewModel.closeDanmuSettings() },
                onApply = { viewModel.applyDanmuSettings() },
            )
        }
    }
}
