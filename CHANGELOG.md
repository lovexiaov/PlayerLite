# 更新记录

格式参考 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [语义化版本](https://semver.org/lang/zh-CN/)。

## [Unreleased]

## [1.0.0] - 2026-12-02

首个正式版本。面向 Android 4.4（API 19）及以上的本地音乐 / 视频播放器。

### 新增

- **播放**：单队列状态机，支持顺序 / 单曲循环 / 列表循环 / 随机；音乐与视频共用同一套播放控制
- **三级降级链**：`content://` Uri → 真实路径 → libVLC 软解，硬解不支持时自动落到软解
- **浏览**：MediaStore 扫描的音乐 / 视频列表，以及按目录浏览的文件夹视图
- **视频舞台**：SurfaceView 常驻根布局，旋转与进出全屏不重建 Surface，画面不断、进度不丢
- **两种信息密度**：横屏 36 : 64 分栏（左浏览右播放），竖屏内联舞台 + 独立播放页
- **元信息**：自研标签解析器，支持 ID3v2.2 / 2.3 / 2.4、ID3v1、FLAC（Vorbis Comment）、Ogg、MP4（`ilst`）
- **歌词**：同级目录 `.lrc` 优先，回退内嵌歌词；自绘歌词视图，支持拖动滚动
- **封面**：内嵌封面 + 系统缩略图，带 LRU 缓存与负缓存
- **车机适配**：活动层按键、`MediaSession.Callback`、静态 `MEDIA_BUTTON` 广播三入口合一；API 19/20 由静态接收器兜底
- **按 ABI 拆包**：armeabi-v7a / arm64-v8a / universal 三个包，`versionCode` 相同，可互相覆盖安装
- **CI 发布**：推 `v*` 标签自动构建、校验签名证书指纹、发布到 GitHub Releases

### 修复

- 切换曲目时画面连闪数次：换队列与降级链重试不再重复通知界面，一次点击只产生一次 `bindItem`
- 切换到视频时先黑一下：占位改由首帧信号（`MEDIA_INFO_VIDEO_RENDERING_START` / libVLC `Event.Vout`）驱动，不再以 `PLAYING` 为准
- 视频换视频时中间的灰块：改为停住上一帧，等新首帧到达再替换
- 长 GOP 视频切全屏后从头播放：不再重建 Activity，避免 `seekTo` 吸附到前一个关键帧
- Android 4.4 上 `Switch` 关掉态糊成纯色、`SeekBar` 两端各截 9dp：改用自绘 `ToggleSwitch` 与 `PlayerSeekBar`

### 已知限制

- 只支持 `armeabi-v7a` / `arm64-v8a`，x86 设备需自行在 `abiFilters` 中加入并重新构建
- `.lrc` 被发现依赖文件系统访问，Android 13+ 需授予「所有文件访问」
- 文件夹视图关闭了快速滚动：部分 ROM 的快速滚动触摸热区会吃掉列表右端的点击
