package com.tvlink.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay

/** 播放页进度条 / 高亮用的蓝色（同 ubox AccentBlue）。 */
internal val AccentBlue = Color(0xFF1890FF)

internal fun fmtTime(ms: Long): String {
    val totalSec = (ms.coerceAtLeast(0L)) / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

// ---------------------------------------------------------------- UI 状态

/** 遥控器操作时在画面中央显示的提示（快进时间等）。 */
data class PlayerOsd(val glyph: GlyphKind, val text: String)

/**
 * 播放页界面状态（对照 ubox PlayerUiState）：控制层显隐 + 自动隐藏计时、提示、各类弹层开关。
 * 控制层显隐只和按键交互有关，放在界面层而不是 ViewModel。
 */
@Stable
class PlayerUiState {
    var overlay by mutableStateOf(false)
    var overlayTick by mutableIntStateOf(0)
    var osd by mutableStateOf<PlayerOsd?>(null)

    var showEpisodes by mutableStateOf(false)
    var showSpeed by mutableStateOf(false)
    var showScale by mutableStateOf(false)
    var showSkip by mutableStateOf(false)
    var showDanmuSetting by mutableStateOf(false)
    var showDanmuSearch by mutableStateOf(false)

    /** 任何交互都调用：重置自动隐藏计时。 */
    fun poke() { overlayTick++ }

    fun showOverlay() {
        overlay = true
        overlayTick++
    }

    fun hideOverlay() { overlay = false }

    /** 是否有弹层打开（自动隐藏计时暂停、返回键交给弹层）。 */
    val anyDialog: Boolean
        get() = showEpisodes || showSpeed || showScale || showSkip || showDanmuSetting || showDanmuSearch
}

// ---------------------------------------------------------------- 图标（Canvas 绘制，不引入 icons-extended）

enum class GlyphKind { SkipNext, SkipPrev, FastForward, FastRewind, Play }

@Composable
fun Glyph(kind: GlyphKind, modifier: Modifier = Modifier, tint: Color = Color.White) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        fun tri(x0: Float, x1: Float, pointRight: Boolean): Path = Path().apply {
            if (pointRight) {
                moveTo(x0, h * 0.12f); lineTo(x1, h * 0.5f); lineTo(x0, h * 0.88f)
            } else {
                moveTo(x1, h * 0.12f); lineTo(x0, h * 0.5f); lineTo(x1, h * 0.88f)
            }
            close()
        }
        when (kind) {
            GlyphKind.Play -> drawPath(tri(w * 0.15f, w * 0.9f, true), tint)
            GlyphKind.FastForward -> {
                drawPath(tri(0f, w * 0.5f, true), tint)
                drawPath(tri(w * 0.5f, w, true), tint)
            }
            GlyphKind.FastRewind -> {
                drawPath(tri(0f, w * 0.5f, false), tint)
                drawPath(tri(w * 0.5f, w, false), tint)
            }
            GlyphKind.SkipNext -> {
                drawPath(tri(0f, w * 0.72f, true), tint)
                drawRect(tint, Offset(w * 0.8f, h * 0.12f), Size(w * 0.14f, h * 0.76f))
            }
            GlyphKind.SkipPrev -> {
                drawPath(tri(w * 0.28f, w, false), tint)
                drawRect(tint, Offset(w * 0.06f, h * 0.12f), Size(w * 0.14f, h * 0.76f))
            }
        }
    }
}

// ---------------------------------------------------------------- 遥控器焦点控件

/**
 * 遥控器可聚焦控件（对照 ubox TvFocusable）：
 * 焦点态 = 白色描边 + 1.04 放大；OK / 确认键与点击等价；autofocus 时等节点挂载后再请求焦点（失败只放弃，不崩）。
 */
@Composable
fun TvFocusable(
    onTap: () -> Unit,
    modifier: Modifier = Modifier,
    autofocus: Boolean = false,
    radius: Dp = 8.dp,
    onFocusChanged: (Boolean) -> Unit = {},
    content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(autofocus) {
        if (autofocus) {
            // 懒列表 / 刚弹出的弹窗里，效果可能先于节点挂载执行，requestFocus 会抛
            // IllegalStateException；等几帧重试，失败也只放弃。
            repeat(8) {
                withFrameNanos { }
                val ok = try {
                    focusRequester.requestFocus()
                    true
                } catch (_: IllegalStateException) {
                    false
                }
                if (ok) return@LaunchedEffect
            }
        }
    }
    val onFocusChangedState by rememberUpdatedState(onFocusChanged)
    LaunchedEffect(focused) { onFocusChangedState(focused) }
    val scale by animateFloatAsState(
        targetValue = if (focused) 1.04f else 1f,
        animationSpec = tween(durationMillis = 120),
        label = "tv-focus-scale",
    )
    val shape = RoundedCornerShape(radius)
    Box(
        modifier = modifier
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .focusRequester(focusRequester)
            .clip(shape)
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onTap),
    ) { content() }
}

/** 遥控器按钮：文字（可带图标），焦点态白描边加粗，选中态（未聚焦）白底黑字。 */
@Composable
fun TvButton(
    label: String,
    modifier: Modifier = Modifier,
    glyph: GlyphKind? = null,
    onTap: () -> Unit,
    autofocus: Boolean = false,
    selected: Boolean = false,
    height: Dp = 48.dp,
    fontSize: Int = 16,
    fillWidth: Boolean = false,
) {
    var focused by remember { mutableStateOf(false) }
    TvFocusable(
        onTap = onTap,
        modifier = modifier.height(height).then(if (fillWidth) Modifier.fillMaxWidth() else Modifier),
        autofocus = autofocus,
        onFocusChanged = { focused = it },
    ) {
        val selectedOnly = selected && !focused
        Box(
            modifier = Modifier
                .then(if (fillWidth) Modifier.fillMaxWidth() else Modifier)
                .fillMaxHeight()
                .background(if (selectedOnly) Color.White else Color(0x6C3D3D3D))
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                if (glyph != null) {
                    Glyph(
                        kind = glyph,
                        modifier = Modifier.size((fontSize + 2).dp),
                        tint = if (selectedOnly) Color.Black else Color.White.copy(alpha = if (focused) 1f else 0.7f),
                    )
                    Spacer(Modifier.width(6.dp))
                }
                Text(
                    text = label,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    fontSize = fontSize.sp,
                    fontWeight = if (focused || selected) FontWeight.Bold else FontWeight.Medium,
                    color = if (selectedOnly) Color.Black else Color.White,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 进度条

/**
 * 播放进度条（对照 ubox PlayerSeekBar）：
 *   - 遥控器：获得焦点后 左/右 累计快进（首次 10s，连按 800ms 内每次 20s），停手 600ms 后提交；
 *   - 触摸：点按跳转，拖动只更新预览、松手才 seek。
 */
@Composable
fun PlayerSeekBar(
    positionMs: Long,
    durationMs: Long,
    bufferedMs: Long,
    onSeek: (Long) -> Unit,
    modifier: Modifier = Modifier,
    onInteract: () -> Unit = {},
    height: Dp = 36.dp,
) {
    var dragFrac by remember { mutableStateOf<Float?>(null) }
    var kbTarget by remember { mutableStateOf<Long?>(null) }
    var lastKeyAt by remember { mutableLongStateOf(0L) }
    var focused by remember { mutableStateOf(false) }
    val dur = durationMs.coerceAtLeast(0L)
    val onSeekState by rememberUpdatedState(onSeek)
    val onInteractState by rememberUpdatedState(onInteract)

    // 遥控器：停止按键 600ms 后提交（每次按键重启计时）
    LaunchedEffect(kbTarget, lastKeyAt) {
        val t = kbTarget ?: return@LaunchedEffect
        delay(600)
        onSeekState(t)
        kbTarget = null
    }

    val frac = when {
        dragFrac != null -> dragFrac!!
        kbTarget != null && dur > 0 -> kbTarget!!.toFloat() / dur
        dur > 0 -> positionMs.toFloat() / dur
        else -> 0f
    }.coerceIn(0f, 1f)
    val bufFrac = if (dur > 0) (bufferedMs.toFloat() / dur).coerceIn(0f, 1f) else 0f

    Box(
        modifier = modifier
            .height(height)
            .onFocusChanged { focused = it.isFocused }
            .focusable()
            .onPreviewKeyEvent { e ->
                if (dur <= 0 || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                val dir = when (e.key) {
                    Key.DirectionLeft -> -1
                    Key.DirectionRight -> 1
                    else -> return@onPreviewKeyEvent false
                }
                onInteractState()
                val now = System.currentTimeMillis()
                val base = kbTarget ?: positionMs
                val step = if (kbTarget != null && now - lastKeyAt <= 800) 20_000L else 10_000L
                kbTarget = (base + dir * step).coerceIn(0L, dur)
                lastKeyAt = now
                true
            }
            .pointerInput(dur) {
                detectTapGestures { off ->
                    if (dur > 0) {
                        onInteractState()
                        onSeekState(((off.x / size.width).coerceIn(0f, 1f) * dur).toLong())
                    }
                }
            }
            .pointerInput(dur) {
                detectHorizontalDragGestures(
                    onDragStart = { off ->
                        if (dur > 0) {
                            dragFrac = (off.x / size.width).coerceIn(0f, 1f)
                            onInteractState()
                        }
                    },
                    onHorizontalDrag = { change, _ ->
                        if (dur > 0) {
                            change.consume()
                            dragFrac = (change.position.x / size.width).coerceIn(0f, 1f)
                            onInteractState()
                        }
                    },
                    onDragEnd = {
                        dragFrac?.let { onSeekState((it * dur).toLong()) }
                        dragFrac = null
                    },
                    onDragCancel = { dragFrac = null },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val trackH = (if (focused) 6.dp else 4.dp).toPx()
            val r = CornerRadius(trackH / 2f)
            val y = (size.height - trackH) / 2f
            drawRoundRect(Color.White.copy(alpha = 0.28f), Offset(0f, y), Size(size.width, trackH), r)
            if (bufFrac > 0f) {
                drawRoundRect(Color.White.copy(alpha = 0.45f), Offset(0f, y), Size(size.width * bufFrac, trackH), r)
            }
            if (frac > 0f) {
                drawRoundRect(AccentBlue, Offset(0f, y), Size(size.width * frac, trackH), r)
            }
            val thumbR = (if (focused || dragFrac != null) 9.dp else 6.dp).toPx()
            drawCircle(Color.White, thumbR, Offset(size.width * frac, size.height / 2f))
        }
    }
}

// ---------------------------------------------------------------- OSD / 指示器

@Composable
fun PlayerOsdView(osd: PlayerOsd, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(12.dp))
            .padding(horizontal = 22.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(osd.glyph, Modifier.size(26.dp))
        Spacer(Modifier.width(10.dp))
        Text(osd.text, color = Color.White, fontSize = 20.sp)
    }
}

/** 长按 3x 加速指示（顶部居中）。 */
@Composable
fun BoostIndicator(label: String, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .background(Color.Black.copy(alpha = 0.6f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Glyph(GlyphKind.FastForward, Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("$label 加速中", color = Color.White, fontSize = 14.sp)
    }
}
