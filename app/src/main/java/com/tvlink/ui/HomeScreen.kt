package com.tvlink.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * 首页：一个视频平台链接输入框 + 播放按钮。
 * TV 遥控：输入框聚焦后可直接用软键盘/adb 输入，方向键移动焦点到播放按钮，OK 播放。
 */
@Composable
fun HomeScreen(
    url: String,
    onUrlChange: (String) -> Unit,
    onPlay: () -> Unit,
) {
    val inputFocus = remember { FocusRequester() }
    val buttonFocus = remember { FocusRequester() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .padding(horizontal = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = "TVLink",
            color = MaterialTheme.colorScheme.primary,
            fontSize = 44.sp,
            fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "输入视频平台链接，解析后全屏播放",
            color = Color(0xFFAAAAAA),
            fontSize = 18.sp,
        )
        Spacer(Modifier.height(40.dp))

        OutlinedTextField(
            value = url,
            onValueChange = onUrlChange,
            modifier = Modifier
                .fillMaxWidth()
                .focusRequester(inputFocus)
                .onKeyEvent { event ->
                    if (event.key == Key.Enter || event.key == Key.DirectionCenter) {
                        onPlay()
                        true
                    } else {
                        false
                    }
                },
            label = { Text("视频链接（爱奇艺 / 腾讯 / 优酷 / 芒果 / B站 …）") },
            singleLine = true,
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = MaterialTheme.colorScheme.primary,
                unfocusedBorderColor = Color(0xFF555555),
                focusedTextColor = Color.White,
                unfocusedTextColor = Color.White,
                cursorColor = MaterialTheme.colorScheme.primary,
            ),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        )

        Spacer(Modifier.height(24.dp))

        Button(
            onClick = onPlay,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .focusRequester(buttonFocus),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.Black,
            ),
            shape = RoundedCornerShape(8.dp),
        ) {
            Text("播放", fontSize = 22.sp, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
        }

        Spacer(Modifier.height(32.dp))
        Text(
            text = "支持：平台链接 → 片名 → 资源站匹配 → 选集 → m3u8 全屏播放",
            color = Color(0xFF777777),
            fontSize = 14.sp,
            textAlign = TextAlign.Center,
        )
    }

    LaunchedEffect(Unit) {
        inputFocus.requestFocus()
    }
}
