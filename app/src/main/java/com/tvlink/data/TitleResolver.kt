package com.tvlink.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * 从视频平台链接提取片名与集数。
 *
 * 对应油猴脚本：
 *  - wsyzyCleanTitle：清洗片名（去平台名、在线观看等杂质）
 *  - readVideoTitle：读 og:title / <title>
 *  - curEpNum：从 URL / 标题里识别集数
 *
 * TV 版没有"当前页面 DOM"，改为 OkHttp 拉取链接 HTML，从 og:title / <title> 提取标题。
 */
object TitleResolver {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private const val SITE_NAMES =
        "爱奇艺|腾讯视频|腾讯|优酷|芒果TV|芒果|哔哩哔哩|bilibili|B站|搜狐视频|搜狐|乐视视频|乐视|" +
            "PPTV聚力|PPTV|1905电影网|1905|土豆网|土豆|风行网|风行|西瓜视频|咪咕视频|咪咕|AcFun"

    private val siteNameRegex = Regex(
        "(?:^|[\\s\\-_：:|｜，,。·]+)(?:$SITE_NAMES)(?=\$|[\\s\\-_：:|｜，,。·]+)",
        RegexOption.IGNORE_CASE,
    )
    private val siteLeadRegex = Regex("^(?:$SITE_NAMES)+", RegexOption.IGNORE_CASE)
    private val siteTailRegex = Regex("(?:[\\s\\-_：:|｜]+|^)(?:$SITE_NAMES)\$", RegexOption.IGNORE_CASE)
    private val siteWordRegex = Regex("^(?:$SITE_NAMES)\$", RegexOption.IGNORE_CASE)

    private val titleTagRegex = Regex("<title[^>]*>([\\s\\S]*?)</title>", RegexOption.IGNORE_CASE)
    private val ogTitleRegex = Regex(
        "<meta[^>]*property=[\"']og:title[\"'][^>]*content=[\"']([^\"']+)[\"']",
        RegexOption.IGNORE_CASE,
    )
    private val ogTitleRegexAlt = Regex(
        "<meta[^>]*content=[\"']([^\"']+)[\"'][^>]*property=[\"']og:title[\"']",
        RegexOption.IGNORE_CASE,
    )

    /** 拉取链接页面 HTML，优先取 og:title，再取 <title> */
    suspend fun fetchHtmlTitle(url: String): String = withContext(Dispatchers.IO) {
        val html = try {
            val req = Request.Builder().url(url).header("User-Agent", UA).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@withContext ""
                resp.body?.string().orEmpty()
            }
        } catch (_: Exception) {
            return@withContext ""
        }
        if (html.isEmpty()) return@withContext ""
        val og = ogTitleRegex.find(html)?.groupValues?.get(1)
            ?: ogTitleRegexAlt.find(html)?.groupValues?.get(1)
        val raw = og?.trim().takeUnless { it.isNullOrEmpty() }
            ?: titleTagRegex.find(html)?.groupValues?.get(1)?.trim().orEmpty()
        cleanTitle(raw)
    }

    /** 清洗片名：去书名号、平台名、在线观看等杂质，返回最可能的片子名 */
    fun cleanTitle(input: String): String {
        var t = input.replace(Regex("[《》【】「」]"), "")
        t = siteNameRegex.replace(t, " ")
        t = siteLeadRegex.replace(t, "")
        t = siteTailRegex.replace(t, "")
        t = t.replace(Regex("在线观看|高清正版|免费观看|完整版|正片|预告|全集"), "")
        val parts = t.split(Regex("[-_\\s（(|｜]"))
            .map { it.replace(Regex("第.+[集季部]"), "").trim() }
            .filter { it.isNotEmpty() }
        return parts.firstOrNull {
            it.length >= 2 && !siteWordRegex.matches(it) && !Regex("第\\d{1,8}[集期话季]").containsMatchIn(it)
        } ?: parts.firstOrNull().orEmpty()
    }

    /**
     * 从链接 / 标题识别集数（对应 curEpNum）。
     * URL 查询参数优先，再匹配 /pN.html、/epN，最后标题里的"第X集"。
     * @return 集数，0 表示未识别到（电影/单集）
     */
    fun extractEpisode(url: String, title: String = ""): Int {
        patterns.forEach { regex ->
            regex.find(url)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        }
        Regex("第?\\s*(\\d{1,8})\\s*[集期话]").find(title)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        return 0
    }

    private val patterns = listOf(
        Regex("[?&](?:ep|episode|p|e|cur)=(\\d{1,5})(?!\\d)", RegexOption.IGNORE_CASE),
        Regex("/p(\\d{1,5})\\.html", RegexOption.IGNORE_CASE),
        Regex("/ep(\\d{1,5})(?!\\d)", RegexOption.IGNORE_CASE),
    )

    /** 判断是否是可播放的直链（资源站返回的 m3u8/mp4） */
    fun isPlayable(url: String): Boolean =
        url.startsWith("http://", ignoreCase = true) || url.startsWith("https://", ignoreCase = true)
}
