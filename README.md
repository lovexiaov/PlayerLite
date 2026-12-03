# PlayerLite

面向 **Android 4.4（API 19）** 的本地音乐 / 视频播放器。为老手机和老车机而写：装上就能放本机的歌和视频，不联网、不要账号、不依赖 AndroidX。

- **minSdk 19** — Android 4.4 起可装，与 5.0+ 共用同一套代码，没有单独的兼容分支
- **零 AndroidX / 零 Compose / 零 Kotlin** — 只有框架 View 与 Java 8，安装包不会为了兼容库膨胀一倍
- **唯一第三方运行时依赖是 libVLC**（软解兜底），且以独立 `.so` 形式分发，满足 LGPL 可替换要求

> 目标机型是 2018 款吉利帝豪 GL 车机（Android 4.4），日常在车上当媒体播放器用；`minSdk 19` 就是为它定的，不是为了兼容而兼容。

---

## 下载

正式包在 [Releases](https://github.com/lovexiaov/PlayerLite/releases/latest) 页，按 ABI 拆分：

| 文件 | 体积 | 适用 |
| --- | --- | --- |
| `app-phone-armeabi-v7a-release.apk` | 19 MB | 2015 年前后的老手机、老车机（先试这个） |
| `app-phone-arm64-v8a-release.apk` | 20 MB | 明确知道是 64 位设备 |
| `app-phone-universal-release.apk` | 38 MB | 不确定 ABI，两个 `.so` 都在 |

三个包 `versionCode` 相同，可互相 `-r` 覆盖安装。签名证书 SHA-256 固定为 `9C:38:8F:10:…:DE:6B`，可用 `apksigner verify --print-certs` 自查。

老车机侧载：FAT32 U 盘建 `appsinstall` 文件夹放 APK，拨号盘输 `95279527` 进工程模式安装。

---

## 为什么它在 4.4 上还能用

低版本 Android 不是「把 compileSdk 调低」就能跑。这个项目在实现层面做了这些取舍：

| 常见做法 | 4.4 上的问题 | 本项目的做法 |
| --- | --- | --- |
| 引入 AndroidX / AppCompat | 方法数翻倍、启动变慢，4.4 上还要 multidex | 全部 `android.*` 框架类，`ListView` + ViewHolder 手写复用 |
| 用 `Switch` / `SeekBar` 系统控件 | Holo 主题下着色不一致，4.4 关掉态糊成纯色，`SeekBar` 两端各截 9dp | 自绘 `ToggleSwitch`、`PlayerSeekBar`（轨道固定 4dp，thumb 画布撑满高度） |
| 依赖系统解码器 | 老设备硬解支持残缺，某些 H.264 High profile 直接 `Decoder failed` | 三级降级链，最终落到 libVLC 软解 |
| 用 `AudioFocusRequest` / Notification Channel | API 26+ 才有 | 分别用 `Build.VERSION.SDK_INT` 守卫，4.4 走旧接口 |
| 车机媒体键依赖 MediaSession | `MediaSession` 从 API 21 开始 | API 19/20 用静态 `MEDIA_BUTTON` 广播接收器兜底 |
| 自适应图标 | API 26+ | 传统 `mipmap-*` 位图 |

---

## 特点

### 播放：三级降级链，失败才降级

单队列状态机，优先走系统解码器，逐级退化：

```
content:// Uri  →  DATA 真实路径  →  libVLC 软解
```

`MediaPlayer` 换读法不需要用户感知。降级链的内部重试**不重复通知界面**——早期版本每换一种读法就重发一次「换曲 + 准备中」，用户看到的是占位图连闪三下；现在一次点击只产生一次 `bindItem`。

### 画面：只在首帧上屏那一刻切换

- 占位封面由**首帧信号**驱动（`MEDIA_INFO_VIDEO_RENDERING_START` / libVLC `Event.Vout`），不是 `PLAYING`——`start()` 返回时解码器往往还没吐第一帧，早收一帧就是一次黑屏
- 视频换视频时**停住上一帧**，等新首帧到达再替换，中间不铺占位（缩略图生成不出来时，那块占位就是一片灰，切一次跳一次）
- 只有首次播放、从音频切过来、Surface 被系统重建时才铺占位兜底
- 兜底：`PLAYING` 后 1.2s 仍未收到首帧、且进度已前进，就主动让位，防个别机型不回调导致占位永久盖住画面

### 旋转与全屏不重建 Surface

`SurfaceView` 放在**永不离开窗口**的根布局常驻节点里，布局中只留空槽位（竖屏 `stageSlotInline` / 横屏 `stageSlotPanel`），每次 `OnGlobalLayout` 读槽位屏幕坐标贴上去，只改 `LayoutParams`。

配合 `configChanges=orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|navigation` 与单一布局（运行时算分栏），旋转和进出全屏只发生一次 surface resize，画面不断、进度不丢。

> 这条是踩出来的：早期「重建 Activity + 恢复位置」的方案，切全屏必然断几百毫秒，且 `MediaPlayer.seekTo()` 默认吸附前一个关键帧，Long-GOP 录屏会退回数秒，看着就是「从头播放」。

### 布局：横竖屏两套信息密度

- **横屏 36 : 64 分栏** — 左浏览、右播放，比例运行时按根布局实测宽度算
- **竖屏内联舞台** — 视频画面在列表上方，播放页为独立全屏页
- **全屏** — 左下常驻进度胶囊（控制层淡隐后仍可见），右下退出口独占通道，不与「下一集」重叠
- **尺寸四档** — `values`（紧凑）/ `-sw360dp` / `-sw400dp` / `-sw600dp`，布局 0 处硬编码 dp，自绘 stroke / radius / thumb 也走 `UiDimens.dp()`

### 元信息与歌词：自己解析，只解析当前曲目

- 标签：ID3v2.2/2.3/2.4、ID3v1、FLAC（Vorbis Comment）、Ogg、MP4（`ilst`）
- 歌词：同级目录 `.lrc` 优先，回退内嵌歌词；自绘 `LyricsView`（`TextPaint` + `GestureDetector` + `OverScroller`），支持拖动滚动
- **编码判定按「替换字符数量择优」**，不按「有没有乱码」——真实歌词常有一两个 GBK 也解不出的生僻字，只比是否存在替换字符会把 UTF-8 误判成 GBK
- 只对当前播放的那一首做文件 IO，切歌时旧结果按「类型 + id」作废，防止串歌

### 车机与物理按键

- `CarMediaKeys` 把活动层按键、`MediaSession.Callback`、静态广播三个入口统一成「按键 → 播放动作」
- `MediaSession` 同步元数据、播放状态与 transport controls（API 21+）；API 19/20 由静态 `MEDIA_BUTTON` 接收器接管
- 上一首 / 下一首复用 `PlaybackController.playPrev/playNext`，音乐切歌与视频切集天然一致
- `HEADSETHOOK` 不抢，双击判定留给系统

### 界面：一套深色主题

浏览层与沉浸区共用一套语义 token（`shell_bg` / `surface` / `surface_2` / `text_*` / `accent` / `divider`），切音乐/视频 tab 只换数据与文案，不翻整屏底色。系统 `PopupMenu` 默认继承 `Theme.Holo.Light`，深色界面上必须用 `ContextThemeWrapper` 包一层，否则白底白字。

---

## 构建与安装

```bash
# 调试包
./gradlew assembleDebug

# 发布包（R8 混淆 + 资源压缩）
./gradlew assembleRelease
```

产物按 ABI 拆包，`versionCode` 相同，全量包与拆分包可互相 `-r` 覆盖安装：

| 包 | 体积 |
| --- | --- |
| `app-phone-arm64-v8a-{debug,release}.apk` | 约 20 MB |
| `app-phone-armeabi-v7a-{debug,release}.apk` | 约 19 MB |
| `app-phone-universal-{debug,release}.apk` | 约 39 MB（两个 ABI 都在） |

侧载老设备时用 universal 包最省事。只保留 `armeabi-v7a` / `arm64-v8a` 两个 ABI——libVLC 的 `.so` 占包体 99%，加一个 ABI 就多 20 MB。

CI 会把这三个包一起传到 Release，下载选择见上面的[下载](#下载)小节。

签名：本地默认用 debug keystore（能和已装的 debug 包互相覆盖，方便车机上反复替换）。推 `v*` 标签会触发 GitHub Actions 用 release keystore 签名并发布，见 `SPEC.md` 的「CI 发布」。

## 项目结构

```
app-phone/                 # 应用模块：Activity、列表、播放页、视频舞台、自绘控件
common/                    # 库模块：扫描、播放控制、标签/歌词解析、封面、车机按键
  core/data/               # MediaScanner、ArtworkLoader、SongMetaStore、LyricsLoader、meta/*
  core/manager/            # PlaybackController、CarMediaKeys、CarMediaSession
  core/engine/             # VlcEngine（软解兜底）
docs/prototype/            # 定稿 HTML 原型（可直接用浏览器打开）
docs/UI-UX-DESIGN.md       # 视觉与交互规范
SPEC.md                    # 能力地图、UI 规格、硬约束
tasks/                     # 任务与验收记录
```

## 已知边界

- **`.lrc` 发现依赖文件系统**：Android 13+ 的 `MediaStore.Files` 不再暴露非媒体文件，只能靠文件直读 / `MANAGE_EXTERNAL_STORAGE` 兜底
- **文件夹视图关闭快速滚动**：ColorOS 的快速滚动拇指触摸热区会吃掉行右端约 75dp，目录行的「▶」会完全点不动。同一现象在别的 ROM 上可能不存在，但关闭是唯一稳的做法
- **封面可能取不到**：无内嵌封面且缩略图生成失败时显示占位图形，不是黑块
- **只支持 32/64 位 ARM**：Intel 模拟器需要临时把 `x86_64` 加进 `abiFilters`
- **视频解码能力取决于设备**：软解能救格式，救不了性能，高分片源在老车机上仍会卡

## 第三方组件

运行时唯一的第三方组件是 [libVLC for Android](https://code.videolan.org/videolan/libvlcjni)（`org.videolan.android:libvlc-all:3.6.5`，LGPLv2.1），仅用于软解兜底。它随 APK 以独立 `.so` 分发，可替换、可重新链接，详见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

## 设计稿

`docs/prototype/player-lite.html`（定稿）与 `folder-browse.html` 是纯前端原型，浏览器直接打开即可交互，也是 UI 验收的基准。

## 许可

本项目以 [MIT](LICENSE) 许可发布，可自由使用、修改与再分发，保留版权声明即可。

第三方组件 libVLC 单独遵循 LGPLv2.1，见 [`THIRD_PARTY_NOTICES.md`](THIRD_PARTY_NOTICES.md)。

## 参与

这个项目只有一个维护者，issue 和 PR 都欢迎。先看清下面几条能省掉大部分来回。

### 报问题

- 走 [issue 表单](https://github.com/lovexiaov/PlayerLite/issues/new/choose)。它会强制填设备型号、Android 版本、设备类型、安装的包是哪个 ABI、问题出在哪——这些不是走过场：本项目大量缺陷只在特定机型或特定片源上复现
- **只有某个文件出问题时，务必写清文件名与编码格式**（视频可用 `ffprobe` 看 profile / 分辨率 / 码率）。解码兼容问题几乎都与片源相关，只描述「放不了」没法定位
- 车机连不上 adb、抓不到日志没关系，但要说明出现频率：每次必现 / 偶发 / 只在冷启动后出现
- 提之前请确认装的是 [最新 Release](https://github.com/lovexiaov/PlayerLite/releases/latest) 对应 ABI 的包，而不是自己改过的构建

### 改代码

- 先读 [CONTRIBUTING](.github/CONTRIBUTING.md)：环境版本、七条硬约束**及每条的由来**、提交信息格式、文档三处同步的要求
- 硬约束不是风格偏好。零 AndroidX、minSdk 19、API 21+ 必须 `Build.VERSION.SDK_INT` 守卫、尺寸只走资源表——每一条都对应过一次真实故障
- 改完请说明验证方式：真机 / 车机实测、AVD、还是仅编译通过。**涉及视觉或播放行为的改动要有可复现的证据**——逐帧截图比、logcat 时序、`dumpsys media_session` 状态，光说「点了有反应」会漏掉「看不见但点得到」那类问题

### 其他

- 安全问题走私密渠道，见 [SECURITY](.github/SECURITY.md)，不要开公开 issue
- 交流底线见 [CODE_OF_CONDUCT](.github/CODE_OF_CONDUCT.md)
- 版本变化见 [CHANGELOG](CHANGELOG.md)


