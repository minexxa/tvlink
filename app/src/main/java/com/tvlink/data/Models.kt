package com.tvlink.data

/** suggest 接口候选条目 */
data class Candidate(
    val id: String,
    val name: String,
)

/** 排序后的候选（带匹配分，供 UI 展示与自动选择） */
data class RankedCandidate(
    val id: String,
    val name: String,
    val score: Int,
)

/** 分集：名称 + 播放地址（通常为 m3u8 直链） */
data class Episode(
    val name: String,
    val url: String,
)
