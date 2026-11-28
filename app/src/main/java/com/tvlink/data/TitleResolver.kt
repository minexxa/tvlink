package com.tvlink.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URL
import java.util.concurrent.TimeUnit

/** 片名解析结果：title 为清洗后的片名，episode 为识别到的集数（0 表示未识别） */
data class TitleResult(val title: String, val episode: Int = 0)

/**
 * 从视频平台链接提取片名与集数。
 *
 * 对应油猴脚本：
 *  - wsyzyCleanTitle：清洗片名（去平台名、在线观看等杂质）
 *  - readVideoTitle：读 og:title / <title>
 *  - curEpNum：从 URL / 标题里识别集数
 *
 * TV 版没有"当前页面 DOM"，改为 OkHttp 拉取链接 HTML，从 og:title / <title> 提取标题。
 * 爱奇艺/腾讯的 <title> 是平台占位符（"爱奇艺-在线视频网站…"/"腾讯视频"），
 * 因此补了平台专用兜底接口。
 */
object TitleResolver {

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** 腾讯对爬虫 UA 会返回带真实片名的 SEO 版本页面 */
    private const val BAIDU_UA =
        "Mozilla/5.0 (compatible; Baiduspider/2.0; +http://www.baidu.com/search/spider.html)"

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

    /** 平台首页/播放器占位标题，不能当片名用 */
    private val placeholderRegex = Regex(
        "^(视频网站|在线视频|高清视频|海量正版|腾讯视频|爱奇艺|优酷|芒果TV|首页|播放|视频)",
        RegexOption.IGNORE_CASE,
    )

    /**
     * 统一入口：先常规抓 <title>/og:title，若命中平台占位符则走平台专用接口。
     */
    suspend fun resolve(url: String): TitleResult = withContext(Dispatchers.IO) {
        val (raw, cleaned) = extractTitle(get(url, UA))
        if (isValid(cleaned)) {
            return@withContext TitleResult(cleaned, extractEpisode(url, raw))
        }
        val host = runCatching { URL(url).host.lowercase() }.getOrDefault("")
        val fallback = when {
            host.contains("iqiyi.com") || host.contains("iq.com") -> resolveIqiyi(url)
            host.contains("qq.com") -> resolveTencent(url)
            else -> null
        }
        fallback ?: TitleResult("", 0)
    }

    /** 兼容旧调用：只取片名 */
    suspend fun fetchHtmlTitle(url: String): String = resolve(url).title

    private fun extractTitle(html: String?): Pair<String, String> {
        if (html.isNullOrEmpty()) return "" to ""
        val og = ogTitleRegex.find(html)?.groupValues?.get(1)
            ?: ogTitleRegexAlt.find(html)?.groupValues?.get(1)
        val raw = og?.trim().takeUnless { it.isNullOrEmpty() }
            ?: titleTagRegex.find(html)?.groupValues?.get(1)?.trim().orEmpty()
        return raw to cleanTitle(raw)
    }

    private fun isValid(cleaned: String): Boolean =
        cleaned.isNotBlank() && !placeholderRegex.containsMatchIn(cleaned)

    private fun get(url: String, ua: String = UA): String? = try {
        val req = Request.Builder().url(url).header("User-Agent", ua).build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) null else resp.body?.string()
        }
    } catch (_: Exception) {
        null
    }

    /** 爱奇艺：v_xxx.html 里的 xxx 是 vid，先 decode 成 tvid，再取 baseinfo.name */
    private fun resolveIqiyi(url: String): TitleResult? {
        val vid = Regex("v_([a-z0-9]{8,20})").find(url)?.groupValues?.get(1) ?: return null
        val decode = get("https://pcw-api.iq.com/api/decode/$vid?platformId=3&modeCode=intl&langCode=sg")
            ?: return null
        val tvid = Regex("\"data\"\\s*:\\s*\"?(\\d+)\"?").find(decode)?.groupValues?.get(1)
            ?: return null
        val info = get("https://pcw-api.iqiyi.com/video/video/baseinfo/$tvid") ?: return null
        val name = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").find(info)?.groupValues?.get(1)
            ?: return null
        val cleaned = cleanTitle(name)
        if (!isValid(cleaned)) return null
        return TitleResult(cleaned, extractEpisode(url, name))
    }

    /** 腾讯：① 爬虫 UA 拿 SEO 版 title；② getinfo(platform=11001) 拿 ti */
    private fun resolveTencent(url: String): TitleResult? {
        val (raw, cleaned) = extractTitle(get(url, BAIDU_UA))
        if (isValid(cleaned)) return TitleResult(cleaned, extractEpisode(url, raw))

        val vid = Regex("/x/cover/[^/]+/([^/?]+)\\.html").find(url)?.groupValues?.get(1)
            ?: Regex("/([a-z][a-z0-9]{9,14})\\.html").find(url)?.groupValues?.get(1)
            ?: return null
        val body = get("https://vv.video.qq.com/getinfo?vid=$vid&otype=json&platform=11001")
            ?: return null
        val ti = Regex("\"ti\"\\s*:\\s*\"([^\"]+)\"").find(body)?.groupValues?.get(1)
            ?: return null
        val c = cleanTitle(ti)
        if (!isValid(c)) return null
        return TitleResult(c, extractEpisode(url, ti))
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
     * URL 查询参数优先，再匹配 /pN.html、/epN，最后标题里的"第X集"或"_NN_"。
     * @return 集数，0 表示未识别到（电影/单集）
     */
    fun extractEpisode(url: String, title: String = ""): Int {
        patterns.forEach { regex ->
            regex.find(url)?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
        }
        val m = Regex("第?\\s*(\\d{1,8})\\s*[集期话]").find(title)
            ?: Regex("_(\\d{1,5})(?:_|$)").find(title)
        m?.groupValues?.get(1)?.toIntOrNull()?.let { return it }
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
