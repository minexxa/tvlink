package com.tvlink.player

import android.graphics.Color
import master.flame.danmaku.danmaku.model.BaseDanmaku
import master.flame.danmaku.danmaku.model.Duration
import master.flame.danmaku.danmaku.model.IDanmakus
import master.flame.danmaku.danmaku.model.IDisplayer
import master.flame.danmaku.danmaku.model.SpecialDanmaku
import master.flame.danmaku.danmaku.model.android.DanmakuFactory
import master.flame.danmaku.danmaku.model.android.Danmakus
import master.flame.danmaku.danmaku.parser.BaseDanmakuParser
import master.flame.danmaku.danmaku.util.DanmakuUtils
import org.json.JSONArray
import java.util.Random

/** B 站 XML 弹幕条目 */
data class DanmuItem(val param: String, val text: String)

/** 正则解析 <d p="...">text</d>，XML 非法实体先兜底 */
object DanmuXml {
    private val tagPattern = Regex(
        "<d\\s+[^>]*\\bp\\s*=\\s*(['\"])(.*?)\\1[^>]*>(.*?)</d>",
        setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL),
    )

    fun parse(xml: String): List<DanmuItem> {
        if (xml.isEmpty()) return emptyList()
        return tagPattern.findAll(xml).mapNotNull { m ->
            val param = decode(m.groupValues[2])
            val text = m.groupValues[3]
            if (param.isNotEmpty() && text.isNotEmpty()) DanmuItem(param, text) else null
        }.toList()
    }

    fun decode(s: String): String = s
        .replace("&amp;", "&").replace("&quot;", "\"").replace("&apos;", "'")
        .replace("&gt;", ">").replace("&lt;", "<")
}

/** 把 DanmuItem 列表转成弹幕大师可消费的解析器 */
class TvDanmakuParser(
    private val items: List<DanmuItem>,
    private val randomColor: Boolean = false,
    private val palette: IntArray = intArrayOf(),
) : BaseDanmakuParser() {

    private var scaleX = 1f
    private var scaleY = 1f
    private var index = 0
    private val random = Random()

    val itemCount: Int get() = items.size

    override fun parse(): Danmakus {
        val result = Danmakus(IDanmakus.ST_BY_TIME)
        for (data in items) {
            val danmaku = create(data) ?: continue
            synchronized(result.obtainSynchronizer()) { result.addItem(danmaku) }
        }
        return result
    }

    override fun setDisplayer(display: IDisplayer): BaseDanmakuParser {
        super.setDisplayer(display)
        scaleX = mDispWidth.toFloat() / DanmakuFactory.BILI_PLAYER_WIDTH
        scaleY = mDispHeight.toFloat() / DanmakuFactory.BILI_PLAYER_HEIGHT
        return this
    }

    private fun create(data: DanmuItem): BaseDanmaku? {
        val v = data.param.split(',')
        if (v.size < 4) return null
        return try {
        val type = v[1].trim().toInt()
        val item = mContext.mDanmakuFactory.createDanmaku(type, mContext) ?: return null
        item.time = (v[0].trim().toFloat() * 1000).toLong()
        item.setTimer(mTimer)
        item.textSize = v[2].trim().toFloat() * maxOf(1.0f, mDispDensity - 0.6f)
        val parsedColor = (0xFF000000L or v[3].trim().toLong()).toInt()
        val color = if (randomColor && palette.isNotEmpty()) palette[random.nextInt(palette.size)] else parsedColor
        item.textColor = color
        item.textShadowColor = if (color == Color.BLACK) Color.WHITE else Color.BLACK
        item.flags = mContext.mGlobalFlagValues
        item.index = index++

        val text = DanmuXml.decode(data.text)
        // 高级弹幕：text 是 JSON 数组，取第 5 项为实际文本
        val finalText = if (item.type == BaseDanmaku.TYPE_SPECIAL && text.startsWith("[") && text.endsWith("]")) {
            val arr = JSONArray(text)
            if (arr.length() < 5) return null
            item.duration = Duration((arr.optDouble(3, 3.0) * 1000).toLong())
            arr.optString(4)
        } else text
        DanmakuUtils.fillText(item, finalText)
        if (item.type == BaseDanmaku.TYPE_SPECIAL && item is SpecialDanmaku) return null
        item
        } catch (_: Throwable) {
            null
        }
    }
}
