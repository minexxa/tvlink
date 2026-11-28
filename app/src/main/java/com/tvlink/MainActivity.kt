package com.tvlink

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.tvlink.player.PlayState
import com.tvlink.player.PlayViewModel
import com.tvlink.ui.CandidatePicker
import com.tvlink.ui.HomeScreen
import com.tvlink.ui.PlayerScreen
import com.tvlink.ui.theme.TVLinkTheme

class MainActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            TVLinkTheme {
                val vm: PlayViewModel = viewModel()
                val state by vm.state.collectAsState()
                var url by remember { mutableStateOf("") }

                // 非首页状态：返回键回到首页（弹窗/设置由 PlayerScreen 内部优先处理）
                BackHandler(enabled = state !is PlayState.Idle && state !is PlayState.Ready) {
                    vm.backToIdle()
                }

                when (val s = state) {
                    PlayState.Idle -> HomeScreen(
                        url = url,
                        onUrlChange = { url = it },
                        onPlay = { vm.resolveLink(url) },
                    )

                    is PlayState.PickCandidate -> Box(
                        Modifier.fillMaxSize().background(Color.Black),
                    ) {
                        CandidatePicker(candidates = s.candidates, onPick = { vm.selectCandidate(it) })
                    }

                    is PlayState.Loading -> Box(
                        Modifier.fillMaxSize().background(Color.Black),
                        contentAlignment = Alignment.Center,
                    ) {
                        CircularProgressIndicator(color = androidx.compose.material3.MaterialTheme.colorScheme.primary)
                        Text(
                            text = s.message,
                            color = Color.White,
                            fontSize = 18.sp,
                            modifier = Modifier.align(Alignment.BottomCenter),
                        )
                    }

                    is PlayState.Error -> Box(
                        Modifier.fillMaxSize().background(Color.Black),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(s.message, color = Color.White, fontSize = 20.sp)
                    }

                    is PlayState.Ready -> PlayerScreen(viewModel = vm, onBack = { vm.backToIdle() })
                }
            }
        }
    }
}
