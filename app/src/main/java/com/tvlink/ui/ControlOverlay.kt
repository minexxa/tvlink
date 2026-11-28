package com.tvlink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvlink.player.DanmuLoadStatus

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val totalSec = ms / 1000
    val h = totalSec / 3600
    val m = (totalSec % 3600) / 60
    val s = totalSec % 60
    return if (h > 0) "%02d:%02d:%02d".format(h, m, s) else "%02d:%02d".format(m, s)
}

/** 底部控制栏：按钮行（对齐截图）+ 进度条 + 时间 */
@Composable
fun BoxScope.ControlOverlay(
    title: String,
    position: Long,
    duration: Long,
    speed: Float,
    danmuStatus: DanmuLoadStatus,
    onSeek: (Float) -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onEpisodePicker: () -> Unit,
    onDanmuSearch: () -> Unit,
    onSpeed: () -> Unit,
    onDanmuToggle: () -> Unit,
    onDanmuSettings: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.BottomCenter)
            .background(Color(0xCC000000))
            .padding(horizontal = 24.dp, vertical = 16.dp),
    ) {
        // 按钮行
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvButton("▶ 下一集", onNext)
            Spacer(Modifier.size(10.dp))
            TvButton("◀ 上一集", onPrev)
            Spacer(Modifier.size(10.dp))
            TvButton("选集", onEpisodePicker)
            Spacer(Modifier.size(10.dp))
            TvButton("搜弹幕", onDanmuSearch)
            Spacer(Modifier.size(10.dp))
            TvButton("倍速 %.1fx".format(speed), onSpeed)
            Spacer(Modifier.size(10.dp))
            TvButton("画面 默认", onClick = {})
            Spacer(Modifier.size(10.dp))
            TvButton("片头尾", onClick = {})
            Spacer(Modifier.size(10.dp))
            TvButton(
                text = when (danmuStatus) {
                    DanmuLoadStatus.LOADED -> "弹幕开"
                    DanmuLoadStatus.LOADING -> "弹幕…"
                    DanmuLoadStatus.NONE, DanmuLoadStatus.FAILED -> "无弹幕"
                    else -> "弹幕关"
                },
                onClick = onDanmuToggle,
            )
            Spacer(Modifier.size(10.dp))
            TvButton("弹幕设置", onDanmuSettings)
        }

        Spacer(Modifier.height(14.dp))

        // 进度条 + 时间
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = formatTime(position),
                color = Color.White,
                fontSize = 13.sp,
                modifier = Modifier.width(56.dp),
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(24.dp)
                    .clickable { /* TV 上主要用左右键，点击留给触摸设备 */ },
                contentAlignment = Alignment.Center,
            ) {
                LinearProgressIndicator(
                    progress = { if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(RoundedCornerShape(2.dp)),
                    color = Color(0xFF2196F3),
                    trackColor = Color(0xFF555555),
                )
            }
            Text(
                text = formatTime(duration),
                color = Color(0xFFAAAAAA),
                fontSize = 13.sp,
                modifier = Modifier.width(56.dp),
                textAlign = TextAlign.End,
            )
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "OK 播放/暂停 · ← 快退 10s · → 长按快进 · ↑↓ 换集 · 返回键退出",
            color = Color(0xFF888888),
            fontSize = 12.sp,
        )
    }
}

/** TV 焦点按钮：聚焦时蓝底白字 */
@Composable
private fun TvButton(text: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (focused) Color(0xFF2196F3) else Color(0xFF333333))
            .border(
                width = if (focused) 2.dp else 1.dp,
                color = if (focused) Color.White else Color(0xFF666666),
                shape = RoundedCornerShape(6.dp),
            )
            .clickable(onClick = onClick)
            .focusable()
            .onFocusChanged { focused = it.isFocused }
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = Color.White,
            fontSize = 13.sp,
            maxLines = 1,
        )
    }
}
