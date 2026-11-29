package com.tvlink.ui

import android.view.KeyEvent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.nativeKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.tvlink.danmaku.DanmakuManager
import com.tvlink.danmaku.DanmuSettings
import com.tvlink.player.PlayState
import com.tvlink.player.PlayViewModel
import com.tvlink.player.PlayerOptions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import master.flame.danmaku.ui.widget.DanmakuView

/**
 * 全屏播放页（操作逻辑对照 ubox FullscreenPlayer）。
 *
 * 控制层隐藏时：
 *   ←/→ 累计快进（首次 10s，连按 800ms 内每次 20s，松键提交） · OK 播放/暂停
 *   ↓/菜单 呼出控制层 · ↑ 短按呼出控制层，长按 3x 加速（松手恢复）
 *   媒体键：播放/暂停/快进/快退/上一集/下一集
 * 控制层显示时：按键交给焦点导航，3 秒无操作自动收起；返回键先收起控制层，再退出。
 */
@OptIn(ExperimentalLayoutApi::class, UnstableApi::class)
@Composable
fun PlayerScreen(
    viewModel: PlayViewModel,
    onBack: () -> Unit,
) {
    val vm = viewModel
    val state by vm.state.collectAsState()
    val position by vm.position.collectAsState()
    val duration by vm.duration.collectAsState()
    val bufferedMs by vm.bufferedMs.collectAsState()
    val buffering by vm.buffering.collectAsState()
    val playing by vm.playing.collectAsState()
    val error by vm.error.collectAsState()
    val speed by vm.speed.collectAsState()
    val scaleType by vm.scaleType.collectAsState()
    val boosting by vm.boosting.collectAsState()
    val videoW by vm.videoWidth.collectAsState()
    val videoH by vm.videoHeight.collectAsState()
    val skipStart by vm.skipStartSec.collectAsState()
    val skipEnd by vm.skipEndSec.collectAsState()
    val toast by vm.toast.collectAsState()

    val ready = state as? PlayState.Ready
    val ui = remember { PlayerUiState() }
    val scope = rememberCoroutineScope()
    val rootFocus = remember { FocusRequester() }

    val hasPrev = ready != null && ready.currentIndex > 0
    val hasNext = ready != null && ready.currentIndex + 1 < ready.episodes.size
    val overlay = ui.overlay || error.isNotEmpty()
    val anyDialog = ui.anyDialog

    // 返回键：先收起控制层，再退出（弹层是独立窗口，自己消化返回键）
    BackHandler(enabled = true) { onBack() }
    BackHandler(enabled = ui.overlay && !anyDialog) { ui.hideOverlay() }

    LaunchedEffect(Unit) { ui.hideOverlay() }

    // 3 秒无操作自动收起控制层（弹层打开时不计时）
    LaunchedEffect(ui.overlay, ui.overlayTick, anyDialog) {
        if (ui.overlay && !anyDialog) {
            delay(3000)
            ui.hideOverlay()
        }
    }

    // 控制层收起 / 弹层关闭后，把焦点还给根节点，否则遥控器按键没有落点
    LaunchedEffect(overlay, anyDialog) {
        if (!overlay && !anyDialog) {
            repeat(6) {
                withFrameNanos { }
                try {
                    rootFocus.requestFocus()
                    return@LaunchedEffect
                } catch (_: IllegalStateException) {
                }
            }
        }
    }

    // ---- 遥控器累计快进：首次 10s，连按 800ms 内每次 20s，松键提交 ----
    var seekTarget by remember { mutableStateOf<Long?>(null) }
    var lastSeekKeyAt by remember { mutableLongStateOf(0L) }
    fun startSeek(dir: Int) {
        val dur = vm.durationNow
        if (dur <= 0) return
        val now = System.currentTimeMillis()
        val base = seekTarget ?: vm.positionNow
        val step = if (seekTarget != null && now - lastSeekKeyAt <= 800) 20_000L else 10_000L
        val t = (base + dir * step).coerceIn(0L, dur)
        seekTarget = t
        lastSeekKeyAt = now
        ui.osd = PlayerOsd(
            glyph = if (dir > 0) GlyphKind.FastForward else GlyphKind.FastRewind,
            text = "${fmtTime(t)} / ${fmtTime(dur)}",
        )
    }
    fun commitSeek() {
        val t = seekTarget ?: return
        vm.seekTo(t)
        if (!vm.isPlayingNow) vm.play()
        seekTarget = null
        scope.launch {
            delay(700)
            if (seekTarget == null) ui.osd = null
        }
    }

    // ---- ↑ 长按 3x 加速 ----
    var upJob by remember { mutableStateOf<Job?>(null) }
    var upBoosted by remember { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .focusRequester(rootFocus)
            .focusable()
            .onPreviewKeyEvent { event ->
                val k = event.nativeKeyEvent.keyCode
                val down = event.type == KeyEventType.KeyDown
                val up = event.type == KeyEventType.KeyUp
                val first = down && event.nativeKeyEvent.repeatCount == 0
                if (down) {
                    when (k) {
                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { vm.playOrPause(); return@onPreviewKeyEvent true }
                        KeyEvent.KEYCODE_MEDIA_PLAY -> { vm.play(); return@onPreviewKeyEvent true }
                        KeyEvent.KEYCODE_MEDIA_PAUSE -> { vm.pause(); return@onPreviewKeyEvent true }
                        KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { vm.seekBy(30); return@onPreviewKeyEvent true }
                        KeyEvent.KEYCODE_MEDIA_REWIND -> { vm.seekBy(-30); return@onPreviewKeyEvent true }
                        KeyEvent.KEYCODE_MEDIA_NEXT -> { vm.skipEpisode(1); return@onPreviewKeyEvent true }
                        KeyEvent.KEYCODE_MEDIA_PREVIOUS -> { vm.skipEpisode(-1); return@onPreviewKeyEvent true }
                    }
                }
                if (overlay) {
                    if (down) ui.poke()
                    return@onPreviewKeyEvent false
                }
                when (k) {
                    KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> {
                        if (down) startSeek(if (k == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1)
                        else if (up) commitSeek()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                        if (first) vm.playOrPause()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_MENU -> {
                        if (down) ui.showOverlay()
                        true
                    }
                    KeyEvent.KEYCODE_DPAD_UP -> {
                        if (first) {
                            upBoosted = false
                            upJob?.cancel()
                            upJob = scope.launch {
                                delay(600)
                                vm.boostStart()
                                upBoosted = vm.boosting.value
                            }
                        } else if (up) {
                            upJob?.cancel()
                            if (upBoosted) {
                                vm.boostEnd()
                                upBoosted = false
                            } else {
                                ui.showOverlay()
                            }
                        }
                        true
                    }
                    else -> false
                }
            },
    ) {
        VideoSurface(vm = vm, scaleType = scaleType, videoW = videoW, videoH = videoH)
        DanmakuLayer(modifier = Modifier.fillMaxSize())

        if (overlay && ready != null) {
            // 顶栏：片名 · 集名（退出走返回键）
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val epName = ready.episodes.getOrNull(ready.currentIndex)?.name.orEmpty()
                Text(
                    text = if (epName.isEmpty()) ready.title else "${ready.title} · $epName",
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = 18.sp,
                    modifier = Modifier.weight(1f),
                )
            }
            // 底栏：按钮行 + 进度条
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                val firstAuto = error.isEmpty()
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (hasNext) {
                        TvButton(
                            label = "下一集",
                            glyph = GlyphKind.SkipNext,
                            autofocus = firstAuto,
                            onTap = { vm.skipEpisode(1); ui.poke() },
                        )
                    }
                    if (hasPrev) {
                        TvButton(
                            label = "上一集",
                            glyph = GlyphKind.SkipPrev,
                            autofocus = firstAuto && !hasNext,
                            onTap = { vm.skipEpisode(-1); ui.poke() },
                        )
                    }
                    TvButton(
                        label = "选集",
                        autofocus = firstAuto && !hasNext && !hasPrev,
                        onTap = { ui.showEpisodes = true },
                    )
                    TvButton(label = "搜弹幕", onTap = { ui.showDanmuSearch = true })
                    TvButton(label = "倍速 ${PlayerOptions.speedLabel(speed)}", onTap = { ui.showSpeed = true })
                    TvButton(label = "画面 ${PlayerOptions.SCALE_NAMES[scaleType]}", onTap = { ui.showScale = true })
                    TvButton(label = "片头尾", onTap = { ui.showSkip = true })
                    TvButton(label = "弹幕开关", onTap = { vm.toggleDanmu(); ui.poke() })
                    TvButton(label = "弹幕设置", onTap = { ui.showDanmuSetting = true })
                }
                Row(
                    modifier = Modifier.padding(top = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(fmtTime(position), color = Color.White, fontSize = 14.sp, modifier = Modifier.width(64.dp))
                    PlayerSeekBar(
                        positionMs = position,
                        durationMs = duration,
                        bufferedMs = bufferedMs,
                        onSeek = { vm.seekTo(it); ui.poke() },
                        onInteract = ui::poke,
                        modifier = Modifier.weight(1f),
                        height = 36.dp,
                    )
                    Text(
                        fmtTime(duration),
                        color = Color.White,
                        fontSize = 14.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.width(64.dp),
                    )
                }
            }
        }

        if (boosting) {
            BoostIndicator(
                label = PlayerOptions.speedLabel(PlayerOptions.BOOST_SPEED),
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 18.dp),
            )
        }
        ui.osd?.let { PlayerOsdView(it, Modifier.align(Alignment.Center)) }
        if (buffering && error.isEmpty() && ui.osd == null) {
            CircularProgressIndicator(
                color = Color.White,
                strokeWidth = 3.dp,
                modifier = Modifier.align(Alignment.Center).size(44.dp),
            )
        }
        // 暂停时的居中播放图标
        if (!playing && !buffering && error.isEmpty() && !overlay && ui.osd == null && !anyDialog) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(72.dp)
                    .background(Color.Black.copy(alpha = 0.45f), CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Glyph(GlyphKind.Play, Modifier.size(34.dp))
            }
        }
        // 播放出错：重试 / 下一集
        if (error.isNotEmpty()) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = error,
                        color = Color.White,
                        fontSize = 16.sp,
                        maxLines = 6,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        TvButton(label = "重试", autofocus = true, onTap = { vm.retry() })
                        if (hasNext) TvButton(label = "下一集", onTap = { vm.skipEpisode(1) })
                    }
                }
            }
        }

        if (toast.isNotEmpty()) {
            Text(
                text = toast,
                color = Color.White,
                fontSize = 16.sp,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 72.dp)
                    .background(Color(0xCC000000), androidx.compose.foundation.shape.RoundedCornerShape(8.dp))
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
    }

    // ---------------------------------------------------------------- 弹层
    if (ready != null) {
        if (ui.showEpisodes) {
            EpisodeSelectDialog(
                epNames = ready.episodes.map { it.name },
                currentIdx = ready.currentIndex,
                onSelect = { i ->
                    ui.showEpisodes = false
                    if (i != ready.currentIndex) vm.playEpisode(i)
                },
                onDismiss = { ui.showEpisodes = false },
            )
        }
        if (ui.showSpeed) {
            PickDialog(
                title = "倍速",
                items = PlayerOptions.SPEEDS,
                labelOf = { PlayerOptions.speedLabel(it) },
                isSelected = { it == speed },
                onPick = { vm.setSpeed(it); ui.showSpeed = false },
                onDismiss = { ui.showSpeed = false },
            )
        }
        if (ui.showScale) {
            PickDialog(
                title = "画面比例",
                items = PlayerOptions.SCALE_NAMES.indices.toList(),
                labelOf = { PlayerOptions.SCALE_NAMES[it] },
                isSelected = { it == scaleType },
                onPick = { vm.setScale(it); ui.showScale = false },
                onDismiss = { ui.showScale = false },
            )
        }
        if (ui.showSkip) {
            val skipActions = listOf("标记当前位置为片头", "标记当前位置为片尾", "清除片头尾")
            PickDialog(
                title = "片头尾",
                items = skipActions,
                labelOf = { it },
                subtitleOf = { act ->
                    when (act) {
                        skipActions[0] -> if (skipStart > 0) "当前片头：${skipStart}秒" else "未设置"
                        skipActions[1] -> if (skipEnd > 0) "当前片尾：${skipEnd}秒" else "未设置"
                        else -> ""
                    }
                },
                isSelected = { false },
                onPick = { act ->
                    ui.showSkip = false
                    when (act) {
                        skipActions[0] -> {
                            vm.markSkipStart()
                            vm.showToast("片头已标记")
                        }
                        skipActions[1] -> {
                            if (vm.durationNow > 0) {
                                vm.markSkipEnd()
                                vm.showToast("片尾已标记")
                            } else {
                                vm.showToast("时长未知，无法标记片尾")
                            }
                        }
                        else -> {
                            vm.clearSkip()
                            vm.showToast("已清除片头尾")
                        }
                    }
                },
                onDismiss = { ui.showSkip = false },
            )
        }
        if (ui.showDanmuSetting) {
            DanmuSettingDialog(onDismiss = { ui.showDanmuSetting = false })
        }
        if (ui.showDanmuSearch) {
            val epName = ready.episodes.getOrNull(ready.currentIndex)?.name.orEmpty()
            val episode = if (epName.any { it.isDigit() }) epName else (ready.currentIndex + 1).toString()
            DanmuSearchDialog(
                initialWord = vm.danmuSearchWord(),
                episode = episode,
                onLoaded = { vm.loadDanmakuSource(it) },
                onToast = { vm.showToast(it) },
                onDismiss = { ui.showDanmuSearch = false },
            )
        }
    }
}

// ---------------------------------------------------------------- 画面

/**
 * 视频画面：0 默认(适应) / 1 16:9 / 2 4:3 / 3 填充(拉伸) / 4 原始(像素 1:1) / 5 裁剪(铺满)。
 * 16:9 与 4:3 用固定宽高比的容器 + FILL，把画面拉伸到该比例。
 */
@OptIn(UnstableApi::class)
@Composable
private fun VideoSurface(vm: PlayViewModel, scaleType: Int, videoW: Int, videoH: Int) {
    val density = LocalDensity.current
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val surfaceModifier = when {
            scaleType == 1 -> Modifier.aspectRatio(16f / 9f)
            scaleType == 2 -> Modifier.aspectRatio(4f / 3f)
            scaleType == 4 && videoW > 0 && videoH > 0 ->
                Modifier.requiredSize(with(density) { videoW.toDp() }, with(density) { videoH.toDp() })
            else -> Modifier.fillMaxSize()
        }
        AndroidView(
            factory = { context ->
                PlayerView(context).apply {
                    player = vm.exoPlayer
                    useController = false
                    setShowBuffering(PlayerView.SHOW_BUFFERING_NEVER)
                    keepScreenOn = true
                }
            },
            update = { v ->
                v.resizeMode = when (scaleType) {
                    1, 2, 3 -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                    5 -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                }
            },
            onRelease = { it.player = null },
            modifier = surfaceModifier,
        )
    }
}

// ---------------------------------------------------------------- 弹幕层

/**
 * 弹幕层（对照 ubox DanmakuLayer）：View 只负责挂载，数据和时间轴都在 [DanmakuManager]；
 * 弹幕关闭时直接不挂载；顶部边距用 offset 实现（px → dp）。
 */
@Composable
private fun DanmakuLayer(modifier: Modifier = Modifier) {
    // 订阅设置版本：任何设置变化都热更新库参数（行数/边距/字号等需重备的项在设置弹窗关闭时 reload）
    val revision by DanmuSettings.revisionFlow.collectAsState()
    LaunchedEffect(revision) { DanmakuManager.onSettingsChanged(reload = false) }

    if (!DanmuSettings.open) return
    val density = LocalDensity.current
    val topMarginDp = with(density) { DanmuSettings.topMarginPx.toDp() }
    AndroidView(
        factory = { context -> DanmakuView(context).also { DanmakuManager.attach(it) } },
        onRelease = { DanmakuManager.detach(it) },
        modifier = modifier.offset(y = topMarginDp),
    )
}
