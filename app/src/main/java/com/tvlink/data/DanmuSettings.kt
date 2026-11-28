package com.tvlink.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * 弹幕设置（精简自 ubox DanmuSettings）。
 * open/行数/速度/透明度/字号/行距/上方留白/随机色 映射到 DanmakuContext。
 */
object DanmuSettings {

    private const val PREF = "tvlink_danmu"
    private const val K_OPEN = "open"
    private const val K_MAX_LINE = "max_line"
    private const val K_SPEED = "speed"
    private const val K_ALPHA = "alpha"
    private const val K_SIZE = "size_scale"
    private const val K_LINE_SPACING = "line_spacing"
    private const val K_TOP_MARGIN = "top_margin"
    private const val K_RANDOM_COLOR = "random_color"
    private const val K_API = "api"
    private const val K_USE_DEFAULT = "use_default"

    val PALETTE = intArrayOf(
        0xFFFFFFFF.toInt(), 0xFF70F3FF.toInt(), 0xFF44CEF6.toInt(), 0xFF3EEDE7.toInt(),
        0xFF00E079.toInt(), 0xFF2EDFA3.toInt(), 0xFFBCE672.toInt(), 0xFFFFF143.toInt(),
        0xFFFFA631.toInt(), 0xFFFF7500.toInt(), 0xFFFF4E20.toInt(), 0xFFFF2D51.toInt(),
        0xFFEF7A82.toInt(), 0xFFFF0097.toInt(), 0xFFB0A4E3.toInt(), 0xFF4B5CC4.toInt(),
    )

    private lateinit var prefs: SharedPreferences

    private val _open = MutableStateFlow(true)
    val open: StateFlow<Boolean> = _open.asStateFlow()
    private val _maxLine = MutableStateFlow(3)
    val maxLine: StateFlow<Int> = _maxLine.asStateFlow()
    private val _speed = MutableStateFlow(1.5f)
    val speed: StateFlow<Float> = _speed.asStateFlow()
    private val _alpha = MutableStateFlow(0.9f)
    val alpha: StateFlow<Float> = _alpha.asStateFlow()
    private val _sizeScale = MutableStateFlow(1.2f)
    val sizeScale: StateFlow<Float> = _sizeScale.asStateFlow()
    private val _lineSpacing = MutableStateFlow(8)
    val lineSpacing: StateFlow<Int> = _lineSpacing.asStateFlow()
    private val _topMargin = MutableStateFlow(40)
    val topMargin: StateFlow<Int> = _topMargin.asStateFlow()
    private val _randomColor = MutableStateFlow(false)
    val randomColor: StateFlow<Boolean> = _randomColor.asStateFlow()
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision.asStateFlow()

    var apiUrl: String = ""
        private set
    var useDefaultApi: Boolean = false
        private set

    fun init(context: Context) {
        if (::prefs.isInitialized) return
        prefs = context.applicationContext.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        _open.value = prefs.getBoolean(K_OPEN, true)
        _maxLine.value = prefs.getInt(K_MAX_LINE, 3)
        _speed.value = prefs.getFloat(K_SPEED, 1.5f)
        _alpha.value = prefs.getFloat(K_ALPHA, 0.9f)
        _sizeScale.value = prefs.getFloat(K_SIZE, 1.2f)
        _lineSpacing.value = prefs.getInt(K_LINE_SPACING, 8)
        _topMargin.value = prefs.getInt(K_TOP_MARGIN, 40)
        _randomColor.value = prefs.getBoolean(K_RANDOM_COLOR, false)
        apiUrl = prefs.getString(K_API, "").orEmpty()
        useDefaultApi = prefs.getBoolean(K_USE_DEFAULT, false)
    }

    fun setOpen(v: Boolean) { _open.value = v; prefs.edit().putBoolean(K_OPEN, v).apply() }
    fun setMaxLine(v: Int) {
        val c = v.coerceIn(1, 15); _maxLine.value = c; bump()
        prefs.edit().putInt(K_MAX_LINE, c).apply()
    }
    fun setSpeed(v: Float) {
        val c = v.coerceIn(0.5f, 3f); _speed.value = c; bump()
        prefs.edit().putFloat(K_SPEED, c).apply()
    }
    fun setAlpha(v: Float) {
        val c = v.coerceIn(0.1f, 1f); _alpha.value = c; bump()
        prefs.edit().putFloat(K_ALPHA, c).apply()
    }
    fun setSizeScale(v: Float) {
        val c = v.coerceIn(0.5f, 2.5f); _sizeScale.value = c; bump()
        prefs.edit().putFloat(K_SIZE, c).apply()
    }
    fun setLineSpacing(v: Int) {
        val c = v.coerceIn(0, 32); _lineSpacing.value = c; bump()
        prefs.edit().putInt(K_LINE_SPACING, c).apply()
    }
    fun setTopMargin(v: Int) {
        val c = v.coerceIn(0, 300); _topMargin.value = c; bump()
        prefs.edit().putInt(K_TOP_MARGIN, c).apply()
    }
    fun setRandomColor(v: Boolean) { _randomColor.value = v; bump(); prefs.edit().putBoolean(K_RANDOM_COLOR, v).apply() }
    fun setApiUrl(v: String) { apiUrl = v.trim(); prefs.edit().putString(K_API, apiUrl).apply() }
    fun setUseDefault(v: Boolean) { useDefaultApi = v; prefs.edit().putBoolean(K_USE_DEFAULT, v).apply() }

    private fun bump() { _revision.value += 1 }

    fun pickRandomColor(): Int = PALETTE.random()
}
