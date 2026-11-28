package com.tvlink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tvlink.data.DanmuSettings

/** 弹幕设置面板（对齐 ubox 的设置项） */
@Composable
fun DanmuSettingsPanel(
    onDismiss: () -> Unit,
    onApply: () -> Unit,
) {
    val open by DanmuSettings.open.collectAsState()
    val maxLine by DanmuSettings.maxLine.collectAsState()
    val speed by DanmuSettings.speed.collectAsState()
    val alpha by DanmuSettings.alpha.collectAsState()
    val sizeScale by DanmuSettings.sizeScale.collectAsState()
    val lineSpacing by DanmuSettings.lineSpacing.collectAsState()
    val topMargin by DanmuSettings.topMargin.collectAsState()
    val randomColor by DanmuSettings.randomColor.collectAsState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1E1E1E))
                .padding(24.dp)
                .clickable(enabled = false) {},
        ) {
            Text("弹幕设置", color = Color.White, fontSize = 22.sp)
            Spacer(Modifier.height(16.dp))

            StepRow("弹幕开关", if (open) "开" else "关") {
                DanmuSettings.setOpen(!open)
            }
            StepRow("显示行数", "$maxLine") { DanmuSettings.setMaxLine(if (maxLine >= 15) 1 else maxLine + 1) }
            StepRow("滚动速度", "%.1f".format(speed)) { DanmuSettings.setSpeed(if (speed >= 3f) 0.5f else speed + 0.1f) }
            StepRow("透明度", "%.1f".format(alpha)) { DanmuSettings.setAlpha(if (alpha >= 1f) 0.1f else alpha + 0.1f) }
            StepRow("字号", "%.1fx".format(sizeScale)) { DanmuSettings.setSizeScale(if (sizeScale >= 2.5f) 0.5f else sizeScale + 0.1f) }
            StepRow("行间距", "$lineSpacing px") { DanmuSettings.setLineSpacing(if (lineSpacing >= 32) 0 else lineSpacing + 2) }
            StepRow("上方留白", "$topMargin px") { DanmuSettings.setTopMargin(if (topMargin >= 300) 0 else topMargin + 20) }
            StepRow("随机颜色", if (randomColor) "开" else "关") { DanmuSettings.setRandomColor(!randomColor) }

            Spacer(Modifier.height(16.dp))
            Row {
                Button(onClick = onApply) { Text("应用并返回") }
                Spacer(Modifier.weight(1f))
                Button(onClick = onDismiss) { Text("取消") }
            }
        }
    }
}

@Composable
private fun StepRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color(0xFFCCCCCC), fontSize = 16.sp, modifier = Modifier.weight(1f))
        Text(value, color = Color.White, fontSize = 16.sp)
    }
}
