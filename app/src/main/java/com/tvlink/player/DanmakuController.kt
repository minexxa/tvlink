package com.tvlink.player

import android.view.View
import com.tvlink.data.DanmuSettings
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.IDisplayer
import master.flame.danmaku.danmaku.model.android.DanmakuContext
import master.flame.danmaku.ui.widget.DanmakuView
import kotlin.math.abs

/**
 * 弹幕渲染控制器：管理 DanmakuView 生命周期与时间轴同步。
 * 关键设计（移植自 ubox DanmakuManager）：
 *  - View 与数据解耦：Compose 重建视图时用已缓存的 items 重新 prepare，不丢弹幕；
 *  - 库自带时间轴，仅在 seek 跳变/首次就绪时对齐到播放器位置；
 *  - 缓冲时暂停弹幕动画，避免恢复瞬间跳变。
 */
object DanmakuController {

    private var view: DanmakuView? = null
    private val context: DanmakuContext by lazy { DanmakuContext.create() }
    private var items: List<DanmuItem> = emptyList()
    private var prepared = false
    private var started = false
    private var lastPosMs = -1L
    private var pendingEnabled = true
    private var buffering = false

    /** 视图挂载：post 到视图队列再 prepare（组合阶段视图尚未 attach 到窗口） */
    fun attach(v: DanmakuView) {
        detach(v)
        view = v
        applySettings()
        v.post {
            if (view === v) {
                prepared = prepareView(v)
                if (prepared && pendingEnabled) {
                    v.start(lastPosMs.coerceAtLeast(0))
                    started = true
                }
            }
        }
    }

    fun detach(v: DanmakuView) {
        if (view !== v) return
        try { v.release() } catch (_: Exception) {}
        view = null
        prepared = false
        started = false
        lastPosMs = -1L
    }

    /** 装入新弹幕数据 */
    fun load(xml: String) {
        items = DanmuXml.parse(xml)
        prepared = false
        started = false
        view?.post {
            val v = view ?: return@post
            prepared = prepareView(v)
        }
    }

    fun clear() {
        items = emptyList()
        prepared = false
        started = false
        view?.post {
            try { view?.release() } catch (_: Exception) {}
        }
    }

    private fun prepareView(v: DanmakuView): Boolean = try {
        v.prepare(TvDanmakuParser(items, DanmuSettings.randomColor.value, DanmuSettings.PALETTE), context)
        true
    } catch (_: Exception) {
        false
    }

    /** 应用设置到 DanmakuContext（速度/透明度/字号/行数/行距/描边） */
    fun applySettings() {
        try {
            context.setScrollSpeedFactor(DanmuSettings.speed.value)
                .setDanmakuTransparency(DanmuSettings.alpha.value)
                .setScaleTextSize(DanmuSettings.sizeScale.value)
            context.setDanmakuStyle(IDisplayer.DANMAKU_STYLE_STROKEN, 3f)
                .setDanmakuMargin(DanmuSettings.lineSpacing.value)
            context.setMaximumLines(mapOf(
                BaseDanmaku.TYPE_SCROLL_RL to DanmuSettings.maxLine.value,
                BaseDanmaku.TYPE_FIX_TOP to DanmuSettings.maxLine.value,
                BaseDanmaku.TYPE_FIX_BOTTOM to DanmuSettings.maxLine.value,
            ))
        } catch (_: Exception) {
        }
    }

    /** 播放位置同步：seek 跳变时 seekTo；首次就绪时 start；否则让库自行推进 */
    fun sync(positionMs: Long, playing: Boolean) {
        val v = view ?: return
        if (!prepared || !pendingEnabled) return
        val seeked = lastPosMs < 0 || abs(positionMs - lastPosMs) > 1000
        lastPosMs = positionMs
        try {
            when {
                seeked -> {
                    v.seekTo(positionMs)
                    if (!playing) v.pause() else if (!started || buffering) { v.start(positionMs); started = true }
                }
                !started && playing -> { v.start(positionMs); started = true }
            }
        } catch (_: Exception) {
        }
    }

    fun setEnabled(enabled: Boolean) {
        pendingEnabled = enabled
        val v = view ?: return
        try {
            if (enabled) {
                if (prepared) { v.resume(); started = true }
                else if (items.isNotEmpty()) prepared = prepareView(v)
            } else {
                v.release()
                prepared = false
                started = false
            }
        } catch (_: Exception) {
        }
    }

    fun setBuffering(buffering: Boolean) {
        this.buffering = buffering
        val v = view ?: return
        if (!prepared) return
        try { if (buffering) v.pause() else v.resume() } catch (_: Exception) {}
    }

    fun release() {
        view?.let { detach(it) }
    }
}
