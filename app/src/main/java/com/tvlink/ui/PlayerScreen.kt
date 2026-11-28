package com.tvlink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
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
import com.tvlink.player.PlayState
import com.tvlink.player.PlayViewModel

/** 全屏播放页：ExoPlayer + 自绘 TV 控件 */
@Composable
fun PlayerScreen(
    viewModel: PlayViewModel,
    onBack: () -> Unit,
) {
    val state by viewModel.state.collectAsState()
    val controls by viewModel.controlsVisible.collectAsState()
    val focus = remember { FocusRequester() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(focus)
            .focusable()
            .onKeyEvent { event ->
                if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (event.key) {
                    Key.Enter, Key.DirectionCenter -> {
                        viewModel.togglePlayPause()
                        viewModel.toggleControls()
                        true
                    }
                    Key.DirectionLeft -> { viewModel.seekBy(-10_000); true }
                    Key.DirectionRight -> { viewModel.seekBy(10_000); true }
                    Key.DirectionUp -> { viewModel.skipEpisode(-1); true }
                    Key.DirectionDown -> { viewModel.skipEpisode(1); true }
                    Key.Back -> { onBack(); true }
                    else -> false
                }
            },
    ) {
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

        when (state) {
            is PlayState.Loading -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.height(16.dp))
            }
            is PlayState.Error -> Box(Modifier.fillMaxSize(), Alignment.Center) {
                Text((state as PlayState.Error).message, color = Color.White, fontSize = 20.sp)
            }
            else -> {}
        }

        val ready = state as? PlayState.Ready
        if (controls && ready != null) {
            ControlOverlay(
                title = ready.title,
                currentIndex = ready.currentIndex,
                total = ready.episodes.size,
                epName = ready.episodes.getOrNull(ready.currentIndex)?.name.orEmpty(),
                playing = viewModel.isPlaying(),
            )
        }
    }

    LaunchedEffect(Unit) { focus.requestFocus() }
}

@Composable
private fun BoxScope.ControlOverlay(
    title: String,
    currentIndex: Int,
    total: Int,
    epName: String,
    playing: Boolean,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.BottomCenter)
            .background(Color(0xCC000000))
            .padding(24.dp),
    ) {
        Text(
            text = title,
            color = Color.White,
            fontSize = 24.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(8.dp))
        Row {
            Text(
                text = "第 ${currentIndex + 1}/$total 集 ${if (epName.isNotBlank()) "· $epName" else ""}",
                color = Color(0xFFCCCCCC),
                fontSize = 16.sp,
            )
            Spacer(Modifier.weight(1f))
            Text(
                text = if (playing) "播放中" else "已暂停",
                color = MaterialTheme.colorScheme.primary,
                fontSize = 16.sp,
            )
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "OK 播放/暂停 · ←→ 快进快退 10s · ↑↓ 切换上下集 · 返回键退出",
            color = Color(0xFF888888),
            fontSize = 13.sp,
        )
    }
}
