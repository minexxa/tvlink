package com.tvlink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tvlink.danmaku.DanmakuApi
import com.tvlink.danmaku.DanmakuManager
import com.tvlink.danmaku.DanmuSearchResult
import com.tvlink.danmaku.DanmuSettings
import kotlinx.coroutines.launch

private val DialogBg = Color(0xFF1E1E1E)

/** 播放页弹窗外壳：深色圆角面板，返回键 / 点空白处关闭。 */
@Composable
private fun PlayerDialog(
    title: String,
    onDismiss: () -> Unit,
    widthFraction: Float = 0.5f,
    content: @Composable () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(widthFraction)
                    .background(DialogBg, RoundedCornerShape(12.dp))
                    .padding(24.dp),
            ) {
                Text(title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(14.dp))
                content()
            }
        }
    }
}

// ---------------------------------------------------------------- 通用单选（倍速 / 画面 / 片头尾）

@Composable
fun <T> PickDialog(
    title: String,
    items: List<T>,
    labelOf: (T) -> String,
    isSelected: (T) -> Boolean,
    onPick: (T) -> Unit,
    onDismiss: () -> Unit,
    subtitleOf: ((T) -> String)? = null,
) {
    val selIdx = items.indexOfFirst(isSelected).coerceAtLeast(0)
    val listState = rememberLazyListState(initialFirstVisibleItemIndex = maxOf(0, selIdx - 2))
    PlayerDialog(title = title, onDismiss = onDismiss, widthFraction = 0.4f) {
        LazyColumn(
            state = listState,
            modifier = Modifier.heightIn(max = 420.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            itemsIndexed(items) { index, item ->
                val selected = isSelected(item)
                TvFocusable(
                    onTap = { onPick(item) },
                    modifier = Modifier.fillMaxWidth(),
                    autofocus = index == selIdx,
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (selected) AccentBlue else Color(0x6C3D3D3D))
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                    ) {
                        Text(
                            text = labelOf(item),
                            color = Color.White,
                            fontSize = 17.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        val sub = subtitleOf?.invoke(item).orEmpty()
                        if (sub.isNotEmpty()) {
                            Text(sub, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 选集

/** 选集弹窗（对照 ubox EpisodeSelectDialog）：网格列数按集名长度自适应，当前集自动获焦。 */
@Composable
fun EpisodeSelectDialog(
    epNames: List<String>,
    currentIdx: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    if (epNames.isEmpty()) return
    fun label(i: Int) = epNames.getOrNull(i)?.takeIf { it.isNotEmpty() } ?: "第${i + 1}集"
    val maxLen = epNames.indices.maxOfOrNull { label(it).length } ?: 3
    val columns = when {
        maxLen <= 3 -> 6
        maxLen <= 6 -> 5
        maxLen <= 10 -> 4
        maxLen <= 16 -> 3
        else -> 2
    }
    // 先滚到当前集附近，再让当前集 autofocus（懒网格里未组合的项无法获得焦点）
    val gridState = rememberLazyGridState(initialFirstVisibleItemIndex = maxOf(0, currentIdx - columns))
    PlayerDialog(title = "选集", onDismiss = onDismiss, widthFraction = 0.7f) {
        LazyVerticalGrid(
            state = gridState,
            columns = GridCells.Fixed(columns),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 400.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(epNames.size) { i ->
                val selected = i == currentIdx
                TvFocusable(
                    onTap = { onSelect(i) },
                    modifier = Modifier.height(48.dp),
                    autofocus = selected,
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(if (selected) AccentBlue else Color.White.copy(alpha = 0.12f))
                            .padding(horizontal = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label(i),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            fontSize = if (selected) 15.sp else 14.sp,
                            color = Color.White,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 弹幕设置

private val DANMU_SPEEDS = listOf(2.4, 1.8, 1.5, 1.0)
private val DANMU_SPEED_NAMES = listOf("超慢", "慢", "适中", "快")

/**
 * 弹幕全量设置弹窗（对照 ubox DanmuFullSettingDialog）：
 * 开关 / 速度 / 字号 / 行数 / 透明度 / 行间距 / 顶部边距 / 随机颜色。
 * 每次改动立即热更新库参数；关闭时再按已加载的数据重新 prepare，行数/边距/字号/随机色才会生效。
 */
@Composable
fun DanmuSettingDialog(onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var open by remember { mutableStateOf(DanmuSettings.open) }
    var speed by remember { mutableStateOf(DanmuSettings.speed) }
    var sizeScale by remember { mutableStateOf(DanmuSettings.sizeScale) }
    var maxLine by remember { mutableStateOf(DanmuSettings.maxLine) }
    var alpha by remember { mutableStateOf(DanmuSettings.alpha) }
    var lineSpacing by remember { mutableStateOf(DanmuSettings.lineSpacingPx) }
    var topMargin by remember { mutableStateOf(DanmuSettings.topMarginPx) }
    var randomColor by remember { mutableStateOf(DanmuSettings.randomColor) }

    fun commit(block: () -> Unit) {
        block()
        DanmakuManager.applySettings()
    }

    val close: () -> Unit = {
        // 布局类参数需重备才生效（对照原版关闭弹窗时 reload = true）
        scope.launch { DanmakuManager.onSettingsChanged(reload = true) }
        onDismiss()
    }

    PlayerDialog(title = "弹幕设置", onDismiss = close, widthFraction = 0.5f) {
        Column(
            modifier = Modifier
                .heightIn(max = 460.dp)
                .verticalScroll(rememberScrollState()),
        ) {
            SettingLabel("弹幕开关")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    TvButton("开启", selected = open, fillWidth = true, autofocus = true,
                        onTap = { commit { DanmuSettings.setOpen(true); open = true } })
                }
                Box(Modifier.weight(1f)) {
                    TvButton("关闭", selected = !open, fillWidth = true,
                        onTap = { commit { DanmuSettings.setOpen(false); open = false } })
                }
            }
            SettingLabel("滚动速度")
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (i in DANMU_SPEED_NAMES.indices) {
                    Box(Modifier.weight(1f)) {
                        TvButton(
                            DANMU_SPEED_NAMES[i],
                            selected = kotlin.math.abs(speed - DANMU_SPEEDS[i]) < 0.001,
                            fillWidth = true,
                            onTap = { commit { DanmuSettings.setSpeed(DANMU_SPEEDS[i]); speed = DanmuSettings.speed } },
                        )
                    }
                }
            }
            SettingLabel("弹幕字号")
            Stepper(
                valueText = "${"%.1f".format(sizeScale)}x",
                canMinus = sizeScale > 0.4 + 0.001,
                canPlus = sizeScale < 2.4 - 0.001,
                onMinus = { commit { DanmuSettings.setSizeScale(sizeScale - 0.1); sizeScale = DanmuSettings.sizeScale } },
                onPlus = { commit { DanmuSettings.setSizeScale(sizeScale + 0.1); sizeScale = DanmuSettings.sizeScale } },
            )
            SettingLabel("弹幕行数")
            Stepper(
                valueText = "${maxLine}行",
                canMinus = maxLine > 1,
                canPlus = maxLine < 30,
                onMinus = { commit { DanmuSettings.setMaxLine(maxLine - 1); maxLine = DanmuSettings.maxLine } },
                onPlus = { commit { DanmuSettings.setMaxLine(maxLine + 1); maxLine = DanmuSettings.maxLine } },
            )
            SettingLabel("弹幕透明度")
            Stepper(
                valueText = "${(alpha * 100).toInt()}%",
                canMinus = alpha > 0.1 + 0.001,
                canPlus = alpha < 1.0 - 0.001,
                onMinus = { commit { DanmuSettings.setAlpha(alpha - 0.1); alpha = DanmuSettings.alpha } },
                onPlus = { commit { DanmuSettings.setAlpha(alpha + 0.1); alpha = DanmuSettings.alpha } },
            )
            SettingLabel("行间距")
            Stepper(
                valueText = "${lineSpacing}px",
                canMinus = lineSpacing > 0,
                canPlus = lineSpacing < 32,
                onMinus = { commit { DanmuSettings.setLineSpacingPx(lineSpacing - 4); lineSpacing = DanmuSettings.lineSpacingPx } },
                onPlus = { commit { DanmuSettings.setLineSpacingPx(lineSpacing + 4); lineSpacing = DanmuSettings.lineSpacingPx } },
            )
            SettingLabel("顶部边距")
            Stepper(
                valueText = "${topMargin}px",
                canMinus = topMargin > 0,
                canPlus = topMargin < 300,
                onMinus = { commit { DanmuSettings.setTopMarginPx(topMargin - 20); topMargin = DanmuSettings.topMarginPx } },
                onPlus = { commit { DanmuSettings.setTopMarginPx(topMargin + 20); topMargin = DanmuSettings.topMarginPx } },
            )
            SettingLabel("随机颜色")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    TvButton("开", selected = randomColor, fillWidth = true,
                        onTap = { commit { DanmuSettings.setRandomColor(true); randomColor = true } })
                }
                Box(Modifier.weight(1f)) {
                    TvButton("关", selected = !randomColor, fillWidth = true,
                        onTap = { commit { DanmuSettings.setRandomColor(false); randomColor = false } })
                }
            }
            Spacer(Modifier.height(16.dp))
            TvButton("完成", fillWidth = true, onTap = close)
        }
    }
}

@Composable
private fun SettingLabel(text: String) {
    Text(
        text = text,
        color = Color.White.copy(alpha = 0.7f),
        fontSize = 15.sp,
        modifier = Modifier.padding(top = 14.dp, bottom = 6.dp),
    )
}

@Composable
private fun Stepper(
    valueText: String,
    canMinus: Boolean,
    canPlus: Boolean,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) {
            TvButton("－", fillWidth = true, fontSize = 18, onTap = { if (canMinus) onMinus() })
        }
        Box(Modifier.width(96.dp), contentAlignment = Alignment.Center) {
            Text(valueText, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.weight(1f)) {
            TvButton("＋", fillWidth = true, fontSize = 18, onTap = { if (canPlus) onPlus() })
        }
    }
}

// ---------------------------------------------------------------- 弹幕云搜

/** 云搜弹窗（对照 ubox DanmuSearchDialog）：打开即用当前片名自动搜；点选候选后加载。 */
@Composable
fun DanmuSearchDialog(
    initialWord: String,
    episode: String,
    onLoaded: (String) -> Unit,
    onToast: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    var input by remember { mutableStateOf(initialWord) }
    var results by remember { mutableStateOf<List<DanmuSearchResult>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    fun doSearch(word: String) {
        if (word.isBlank()) {
            onToast("输入内容不能为空")
            return
        }
        loading = true
        results = emptyList()
        scope.launch {
            val result = DanmakuApi.searchList(word.trim(), episode)
            loading = false
            searched = true
            results = result.results
            // 失败与"查到了但列表为空"要区分提示
            if (result.isError) onToast(result.error)
            else if (result.results.isEmpty()) onToast("未查询到匹配弹幕")
        }
    }

    fun pick(r: DanmuSearchResult) {
        scope.launch {
            loading = true
            val source = DanmakuApi.loadSearchResult(r)
            loading = false
            if (source.isEmpty()) {
                onToast("弹幕加载失败")
            } else {
                onDismiss()
                onLoaded(source)
            }
        }
    }

    // 对照 ubox：打开即用当前片名自动搜索
    LaunchedEffect(Unit) { doSearch(input) }

    PlayerDialog(title = "弹幕云搜", onDismiss = onDismiss, widthFraction = 0.6f) {
        Column(modifier = Modifier.height(420.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    singleLine = true,
                    textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 17.sp),
                    placeholder = { Text("输入片名搜索弹幕", color = Color.White.copy(alpha = 0.38f)) },
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { doSearch(input) }),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(10.dp))
                TvButton("搜索", onTap = { doSearch(input) })
            }
            Spacer(Modifier.height(10.dp))
            when {
                loading -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(strokeWidth = 3.dp)
                }
                results.isEmpty() && searched -> Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                    Text("未查询到匹配弹幕", color = Color.White.copy(alpha = 0.54f))
                }
                else -> LazyColumn(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    itemsIndexed(results) { index, r ->
                        TvFocusable(
                            onTap = { pick(r) },
                            modifier = Modifier.fillMaxWidth(),
                            autofocus = index == 0,
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(Color(0x6C3D3D3D))
                                    .padding(10.dp),
                            ) {
                                Text(
                                    text = r.name.ifEmpty { r.url },
                                    color = Color.White,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 16.sp,
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            TvButton("取消", onTap = onDismiss)
        }
    }
}
