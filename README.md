# TVLink — Android TV 链接解析播放器

一个面向 Android TV / 盒子的极简播放器：**首页输入视频平台链接，点播放，自动解析出片名 → 匹配资源站 → 选集 → 全屏播放 m3u8**。

> 技术验证工程，仅用于学习研究。解析链路来自公开资源站接口，不隶属于任何平台官方。

## 播放链路

```
平台链接
  → 拉取页面 og:title / <title>，清洗出片名        TitleResolver
  → 资源站 suggest 搜索，按匹配度排序               WsyzyRepository
  → detail 取 vod_play_url，解析分集                 WsyzyRepository
  → 按链接里的集数定位分集（第N集 → 第N集）          PlayViewModel
  → ExoPlayer + HLS 全屏播放                         PlayerScreen
```

资源站（无损云）：
- `https://wsyzy.cc/index.php/ajax/suggest?mid=1&wd=<片名>`
- `https://api.wsyzy.net/api.php/provide/vod/?ac=detail&ids=<id>`

分集串格式：线路用 `$$$` 分隔（取第一条），集用 `#` 分隔，名称与地址用 `$` 分隔。

## 支持的输入

任意能在浏览器中打开的视频详情页链接，例如：

```
https://www.iqiyi.com/v_xxxxx.html
https://v.qq.com/x/cover/xxx/yyy.html
https://v.youku.com/v_show/id_xxx.html
https://www.mgtv.com/b/xxx/yyy.html
https://www.bilibili.com/video/BVxxxx
```

链接里若含 `?ep=3` / `/p3.html` / `/ep3` / "第3集"，会自动定位到第 3 集；否则从第 1 集开始。

## 遥控器操作

| 页面 | 按键 | 行为 |
|---|---|---|
| 首页 | OK | 播放（输入框聚焦时直接解析） |
| 候选页 | 上下 / OK | 选择候选片源 |
| 播放页（控制层隐藏） | OK | 播放 / 暂停 |
| 播放页（控制层隐藏） | ← / → | 累计快退 / 快进（首次 10 秒，连按每次 20 秒，松键提交） |
| 播放页（控制层隐藏） | ↓ / 菜单 | 呼出控制层 |
| 播放页（控制层隐藏） | ↑ 短按 / 长按 | 呼出控制层 / 长按 3x 加速（松手恢复） |
| 播放页（控制层显示） | 方向键 / OK | 在按钮与进度条间移动 / 确认；3 秒无操作自动收起 |
| 播放页 | 媒体键 | 播放暂停 / 快进快退 30 秒 / 上一集下一集 |
| 播放页 | 返回键 | 先收起控制层，再退出到首页 |
| 其它页面 | 返回键 | 回到首页 |

## 技术栈

| 层 | 选型 | 版本 |
|---|---|---|
| 语言 | Kotlin | 2.0.20 |
| 构建 | Gradle / AGP | 8.9 / 8.6.1 |
| UI | Compose + Material3 | BOM 2024.09.03 |
| 播放器 | Media3 ExoPlayer + HLS | 1.4.1 |
| 网络 | OkHttp + kotlinx-serialization | 4.12.0 / 1.7.3 |
| SDK | compileSdk / minSdk | 35 / 24 |

## 工程结构

```
app/src/main/java/com/tvlink/
├── MainActivity.kt                 # 页面导航（首页/候选/加载/错误/播放）
├── data/
│   ├── Models.kt                   # 候选 / 分集数据模型
│   ├── TitleResolver.kt            # 链接 → 片名 + 集数
│   └── WsyzyRepository.kt          # suggest / detail / 候选排序 / 分集解析
├── danmaku/                        # 弹幕（移植自 ubox：解析 / 搜索 / 调度 / 设置）
├── player/
│   └── PlayViewModel.kt            # 解析编排 + ExoPlayer 控制 + 倍速/画面/片头尾
└── ui/
    ├── HomeScreen.kt               # 链接输入
    ├── CandidatePicker.kt          # 候选选择
    ├── PlayerScreen.kt             # 全屏播放 + 遥控器逻辑 + 弹幕层
    ├── PlayerDialogs.kt            # 选集 / 倍速 / 画面 / 片头尾 / 弹幕设置 / 弹幕云搜
    ├── TvWidgets.kt                # TV 焦点按钮 / 进度条 / OSD
    └── theme/Theme.kt
```

## 编译

签名信息已直接写入工程（`app/signing/tvlink.jks` + `app/build.gradle.kts` 内密码/别名），
debug 与 release 均带签名，无需额外环境变量。

CI（GitHub Actions）推送 `master`/`main` 自动构建并校验签名：

- 产物 `tvlink-*-signed.apk`（Actions Artifacts）
- 同时发布到 GitHub Releases（tag `v<版本>-<构建号>`）

本地：

```bash
# local.properties 配置 sdk.dir
./gradlew assembleRelease
# 产物 app/build/outputs/apk/release/app-release.apk（已签名）

./gradlew assembleDebug
# 产物 app/build/outputs/apk/debug/app-debug.apk（已签名）
```

> 注意：keystore 与密码随源码公开，仅用于个人技术验证；正式发布请改用私密签名。

## 已知限制

- 资源站接口为第三方非官方链路，可能失效；片名清洗对特殊标题格式可能不到位。
- 只对首页链接做一次 HTTP 拉取取标题；纯 SPA 且服务端 `<title>` 为占位符的站点会取不到片名（此时报错，可换带 og:title 的链接）。
- 弹幕按「页面原始片名 + 当前集」自动搜索，匹配不准时可在控制层点「搜弹幕」手动云搜；
  自定义弹幕接口地址暂无界面入口（沿用内置接口）。
