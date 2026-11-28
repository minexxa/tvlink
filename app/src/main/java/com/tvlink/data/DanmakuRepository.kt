package com.tvlink.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 云弹幕数据源（移植自 ubox DanmakuApi，服务为 echo-danmaku）。
 *
 * 链路：
 *   search/episodes?anime=<片名>&episode=<集数> → episodes[].episodeId
 *   comment/<episodeId>?format=json → {comments:[{p,m}]} → B 站 XML
 * 兜底：search/anime → bangumi → 找集。
 */
object DanmakuRepository {

    const val BUILTIN_API = "https://logvardanmu.konfan.cn/87654321"

    private const val MAX_RETRY = 2
    private const val RETRY_BASE_MS = 1500L

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    data class SearchResult(val name: String, val commentUrl: String)

    /** 自动搜弹幕：片名 + 集数（"第N集"或纯数字）→ B 站 XML，失败返回 null */
    suspend fun search(name: String, episode: String): String? = withContext(Dispatchers.IO) {
        if (name.isBlank()) return@withContext null
        val base = normalizeBase(DanmuSettings.apiUrl.ifBlank { BUILTIN_API })
        val epNum = extractNumber(episode)

        // 1) search/episodes：先带数字，再不带
        for (withEp in listOf(true, false)) {
            var url = "$base/api/v2/search/episodes?anime=${encode(name)}"
            val epQuery = if (withEp && epNum > 0) epNum.toString() else ""
            if (epQuery.isNotEmpty()) url += "&episode=$epQuery"
            val body = try { getWithRetry(url) } catch (_: Exception) { null } ?: continue
            val match = findEpisode(body, episode, epNum)
            if (match != null) {
                return@withContext loadComment("$base/api/v2/comment/$match?format=json")
            }
            // 命中电影但没匹配上，不回落 anime（避免张冠李戴）
            if (isMovieResult(body)) break
        }

        // 2) 兜底 search/anime → bangumi
        try {
            val animeBody = getWithRetry("$base/api/v2/search/anime?keyword=${encode(name)}")
            val animeId = findAnimeId(animeBody)
            if (animeId.isEmpty()) return@withContext null
            val bangumi = getWithRetry("$base/api/v2/bangumi/$animeId")
            val match = findEpisode(bangumi, episode, epNum)
            if (match != null) return@withContext loadComment("$base/api/v2/comment/$match?format=json")
        } catch (_: Exception) {
        }
        null
    }

    /** 云搜候选列表：列剧集供用户手动选 */
    suspend fun searchList(name: String): List<SearchResult> = withContext(Dispatchers.IO) {
        if (name.isBlank()) return@withContext emptyList()
        val base = normalizeBase(DanmuSettings.apiUrl.ifBlank { BUILTIN_API })
        val body = try {
            getWithRetry("$base/api/v2/search/episodes?anime=${encode(name)}")
        } catch (_: Exception) {
            return@withContext emptyList()
        }
        parseSearchList(body, base)
    }

    /** 加载云搜选中的条目 → B 站 XML（内置条目须取 comment 再转；自定义地址直接当 XML/URL） */
    suspend fun loadSearchResult(result: SearchResult): String? = withContext(Dispatchers.IO) {
        if (result.commentUrl.startsWith("http")) {
            val body = try { getWithRetry(result.commentUrl) } catch (_: Exception) { return@withContext null }
            commentJsonToXml(body).ifEmpty { body.takeIf { it.trimStart().startsWith("<i") } }
        } else null
    }

    /** 从 URL / 内联 XML 加载弹幕内容（自定义弹幕地址场景） */
    suspend fun loadSource(source: String): String? = withContext(Dispatchers.IO) {
        val text = source.trim()
        if (text.isEmpty()) return@withContext null
        if (!text.startsWith("http")) return@withContext text
        val body = try { getWithRetry(text) } catch (_: Exception) { return@withContext null }
        if (body.trimStart().startsWith("<i")) body else commentJsonToXml(body).ifEmpty { null }
    }

    // ---------------- comment JSON → B站 XML ----------------

    fun commentJsonToXml(body: String): String {
        if (body.isBlank()) return ""
        return try {
            val obj = json.parseToJsonElement(body).jsonObject
            val comments = (obj["comments"] ?: obj["data"])?.jsonArray ?: return ""
            if (comments.isEmpty()) return ""
            val sb = StringBuilder("<i>")
            for (el in comments) {
                val c = el.jsonObject
                val param = asText(c["p"])
                var text = asText(c["m"])
                if (text.isEmpty()) text = asText(c["text"])
                if (param.isEmpty() || text.isEmpty()) continue
                sb.append("<d p=\"${escapeXml(normalizeParam(param))}\">${escapeXml(text)}</d>")
            }
            sb.append("</i>")
            sb.toString()
        } catch (_: Exception) {
            ""
        }
    }

    /** p 的第4位常是来源标记([qiyi]/[qq])，颜色可能在第3位——归一成 time,type,size,color */
    private fun normalizeParam(param: String): String {
        val values = param.split(',')
        if (values.size < 4) return param
        val time = values[0]
        val type = values[1]
        var size = values[2]
        var color = values[3]
        if (isColorValue(size)) {
            color = size
            size = "25"
        } else if (!isColorValue(color)) {
            color = "16777215"
        }
        return "$time,$type,$size,${normalizeColor(color)}"
    }

    private fun isColorValue(value: String): Boolean {
        val t = value.trim()
        if (t.isEmpty()) return false
        if (t.startsWith("#") || t.startsWith("0x", true)) return true
        val n = t.toIntOrNull() ?: return false
        return n in 0..0x00FFFFFF
    }

    private fun normalizeColor(color: String): String {
        val t = color.trim()
        return try {
            when {
                t.startsWith("#") -> t.substring(1).toInt(16).toString()
                t.startsWith("0x", true) -> t.substring(2).toInt(16).toString()
                else -> t
            }
        } catch (_: Exception) {
            "16777215"
        }
    }

    private fun escapeXml(text: String): String = text
        .replace("&", "&amp;")
        .replace("\"", "&quot;")
        .replace("'", "&apos;")
        .replace(">", "&gt;")
        .replace("<", "&lt;")

    // ---------------- 响应解析 ----------------

    private fun findEpisode(body: String, episode: String, epNum: Int): String? {
        try {
            val obj = json.parseToJsonElement(body).jsonObject
            val eps = findEpisodeArray(obj) ?: return null
            var first: String? = null
            for (el in eps) {
                val e = el.jsonObject
                val id = asText(e["episodeId"] ?: e["id"])
                if (id.isEmpty()) continue
                if (first == null) first = id
                val title = asText(e["episodeTitle"] ?: e["title"] ?: e["name"])
                if (episode.isNotEmpty() && title.contains(episode)) return id
                val number = parseNum(asText(e["episodeNumber"] ?: e["number"] ?: e["sort"]))
                if (epNum > 0 && number == epNum) return id
                if (epNum > 0 && extractNumber(title) == epNum) return id
            }
            // 电影类型回落第一条；电视剧集数没匹配上就不回落（避免张冠李戴）
            return if (episode.isEmpty()) first else if (isMovieResult(body)) first else null
        } catch (_: Exception) {
            return null
        }
    }

    private fun findEpisodeArray(obj: JsonObject): JsonArray? {
        obj["episodes"]?.jsonArray?.let { return it }
        obj["bangumi"]?.jsonObject?.get("episodes")?.jsonArray?.let { return it }
        val animes = obj["animes"]?.jsonArray ?: obj["anime"]?.jsonArray ?: obj["data"]?.jsonArray
        if (animes != null) {
            for (el in animes) {
                val eps = el.jsonObject["episodes"]?.jsonArray
                if (eps != null && eps.isNotEmpty()) return eps
            }
        }
        return null
    }

    private fun isMovieResult(body: String): Boolean {
        try {
            val obj = json.parseToJsonElement(body).jsonObject
            val animes = obj["animes"]?.jsonArray ?: obj["anime"]?.jsonArray ?: obj["data"]?.jsonArray
                ?: return false
            return animes.any { asText(it.jsonObject["type"] ?: it.jsonObject["typeDescription"]) == "电影" }
        } catch (_: Exception) {
            return false
        }
    }

    private fun findAnimeId(body: String): String {
        try {
            val obj = json.parseToJsonElement(body).jsonObject
            val arr = obj["animes"]?.jsonArray ?: obj["anime"]?.jsonArray ?: obj["data"]?.jsonArray
            val first = arr?.firstOrNull()?.jsonObject ?: return ""
            return asText(first["animeId"] ?: first["id"])
        } catch (_: Exception) {
            return ""
        }
    }

    private fun parseSearchList(body: String, base: String): List<SearchResult> = try {
        val obj = json.parseToJsonElement(body).jsonObject
        val out = mutableListOf<SearchResult>()
        val animes = obj["animes"]?.jsonArray ?: obj["anime"]?.jsonArray ?: obj["data"]?.jsonArray
        if (animes != null) {
            for (el in animes) {
                val anime = el.jsonObject
                val animeName = asText(anime["animeTitle"] ?: anime["title"] ?: anime["name"])
                appendResults(out, base, anime, animeName)
                anime["bangumi"]?.jsonObject?.let { appendResults(out, base, it, animeName) }
            }
        }
        appendResults(out, base, obj, "")
        obj["bangumi"]?.jsonObject?.let { b ->
            appendResults(out, base, b, asText(b["animeTitle"] ?: b["title"] ?: b["name"]))
        }
        out
    } catch (_: Exception) {
        emptyList()
    }

    private fun appendResults(out: MutableList<SearchResult>, base: String, obj: JsonObject, animeName: String) {
        val eps = obj["episodes"]?.jsonArray ?: return
        for (el in eps) {
            val e = el.jsonObject
            val id = asText(e["episodeId"] ?: e["id"])
            if (id.isEmpty()) continue
            val epName = asText(e["episodeTitle"] ?: e["title"] ?: e["name"])
            val name = if (animeName.isNotEmpty()) "$animeName $epName" else epName.ifEmpty { id }
            out.add(SearchResult(name, "$base/api/v2/comment/$id?format=json"))
        }
    }

    private fun loadComment(url: String): String? {
        val body = try { getWithRetry(url) } catch (_: Exception) { return null }
        return commentJsonToXml(body).ifEmpty { null }
    }

    // ---------------- HTTP / 工具 ----------------

    private fun getWithRetry(url: String): String {
        var retry = 0
        while (true) {
            try {
                val req = Request.Builder().url(url).header("User-Agent", UA).build()
                client.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) throw IllegalStateException("HTTP ${resp.code}")
                    val body = resp.body?.string().orEmpty()
                    if (body.isEmpty()) throw IllegalStateException("empty body")
                    return body
                }
            } catch (e: Exception) {
                if (retry >= MAX_RETRY) throw e
                Thread.sleep(RETRY_BASE_MS * (retry + 1))
                retry++
            }
        }
    }

    private fun normalizeBase(url: String): String {
        var u = url.trim().trimEnd('/')
        if (u.endsWith("/87654321")) u = u.removeSuffix("/87654321")
        return u
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun asText(el: JsonElement?): String = try {
        el?.jsonPrimitive?.content.orEmpty()
    } catch (_: Exception) {
        ""
    }

    private fun extractNumber(text: String): Int {
        val digits = text.filter { it.isDigit() }
        return if (digits.isEmpty()) -1 else digits.toIntOrNull() ?: -1
    }

    private fun parseNum(value: String): Int {
        if (value.isEmpty()) return -1
        value.toDoubleOrNull()?.let { return it.toInt() }
        return extractNumber(value)
    }

    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"
}
