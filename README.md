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
| 播放页 | OK | 播放 / 暂停 + 显示信息浮层 |
| 播放页 | ← / → | 快退 / 快进 10 秒 |
| 播放页 | ↑ / ↓ | 上一集 / 下一集 |
| 任意 | 返回键 | 回到首页 |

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
├── player/
│   └── PlayViewModel.kt            # 解析编排 + ExoPlayer 控制
└── ui/
    ├── HomeScreen.kt               # 链接输入
    ├── CandidatePicker.kt          # 候选选择
    ├── PlayerScreen.kt             # 全屏播放 + 遥控器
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
- 暂未引入弹幕（按需求聚焦播放主链路）。
