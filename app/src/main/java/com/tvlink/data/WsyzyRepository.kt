package com.tvlink.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * 无损云（wsyzy）资源站解析层，移植自 video_vip.user.js 的 wsyzyDirect 模块。
 *
 * 链路：
 *  - suggest：${SITE}/index.php/ajax/suggest?mid=1&wd=<片名>  → [{id, name}]
 *  - detail ：${API}?ac=detail&ids=<id>  → list[0].vod_play_url
 *  - 分集串：线路用 $$$ 分隔，集用 # 分隔，名称与地址用 $ 分隔
 */
object WsyzyRepository {

    private const val SITE = "https://wsyzy.cc"
    private const val API = "https://api.wsyzy.net/api.php/provide/vod/"
    private const val UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val client: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    /** 搜索候选，先按原片名搜，无结果再用清洗后的片名重搜；返回按匹配度排序的列表 */
    suspend fun search(rawTitle: String): List<RankedCandidate> = withContext(Dispatchers.IO) {
        if (rawTitle.isBlank()) return@withContext emptyList()

        var list = suggestOnce(rawTitle)
        var usedTitle = rawTitle
        if (list.isEmpty()) {
            val alt = TitleResolver.cleanTitle(rawTitle)
            if (alt.isNotEmpty() && alt != rawTitle) {
                delay(600)
                usedTitle = alt
                list = suggestOnce(alt)
            }
        }
        rankCandidates(list, usedTitle)
    }

    /** 取某个片子的分集列表 */
    suspend fun episodes(id: String): List<Episode> = withContext(Dispatchers.IO) {
        if (id.isBlank()) return@withContext emptyList()
        val text = get("$API?ac=detail&ids=${encode(id)}") ?: return@withContext emptyList()
        val list = safeArray(text, "list") ?: return@withContext emptyList()
        val first = list.firstOrNull()?.jsonObject ?: return@withContext emptyList()
        val playUrl = first["vod_play_url"]?.asText().orEmpty()
        parseEpisodes(playUrl)
    }

    // ---------------------------------------------------------------- 内部实现

    private suspend fun suggestOnce(title: String): List<Candidate> {
        // 官网联想偶发抖动，空结果/失败自动重试一次
        repeat(2) { attempt ->
            if (attempt > 0) delay(600)
            val text = get("${SITE}/index.php/ajax/suggest?mid=1&wd=${encode(title)}")
            if (text.isNullOrEmpty()) return@repeat
            val arr = safeArray(text, "list") ?: return@repeat
            val parsed = arr.mapNotNull { el ->
                val obj = el.jsonObject
                val id = obj["id"]?.asText().orEmpty()
                val name = obj["name"]?.asText().orEmpty()
                if (id.isNotEmpty() && name.isNotEmpty()) Candidate(id, name) else null
            }
            if (parsed.isNotEmpty()) return parsed
        }
        return emptyList()
    }

    /** 匹配度：精确 4 > 前缀 3 > 包含 2 > 反向包含 1 > 其他 0 */
    private fun rankCandidates(list: List<Candidate>, title: String): List<RankedCandidate> {
        fun score(x: Candidate): Int = when {
            x.name == title -> 4
            x.name.startsWith(title) -> 3
            x.name.contains(title) -> 2
            title.length >= 2 && title.contains(x.name) -> 1
            else -> 0
        }
        return list.map { RankedCandidate(it.id, it.name, score(it)) }
            .sortedByDescending { it.score }
    }

    /** 解析分集串：线路 $$$ → 集 # → 名称$地址 */
    private fun parseEpisodes(playUrl: String): List<Episode> {
        if (playUrl.isBlank()) return emptyList()
        return playUrl.split("$$$").firstOrNull().orEmpty()
            .split('#')
            .mapNotNull { seg ->
                val idx = seg.indexOf('$')
                val name = if (idx > 0) seg.substring(0, idx) else ""
                val url = if (idx > 0) seg.substring(idx + 1) else seg
                if (TitleResolver.isPlayable(url)) Episode(name, url) else null
            }
    }

    private fun safeArray(text: String, key: String): kotlinx.serialization.json.JsonArray? = try {
        json.parseToJsonElement(text).jsonObject[key]?.jsonArray
    } catch (_: Exception) {
        null
    }

    private fun get(url: String): String? = try {
        val req = Request.Builder().url(url).header("User-Agent", UA).build()
        client.newCall(req).execute().use { resp ->
            if (resp.isSuccessful) resp.body?.string() else null
        }
    } catch (_: Exception) {
        null
    }

    private fun encode(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun JsonElement.asText(): String = try {
        this.jsonPrimitive.content
    } catch (_: Exception) {
        ""
    }
}
