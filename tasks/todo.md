# PlayerLite Task List

## 第一轮：可编译可播放骨架（已完成）

- [x] Task 1: 编写 SPEC.md、tasks/plan.md 与本清单
- [x] Task 2: 制作可交互 HTML 原型（7 视图，契约 0 ERROR）
- [x] Task 3: 搭建 Android 工程骨架（Gradle 7.5.1 / AGP 7.4.2 / minSdk 19）
- [x] Task 4: 实现 media-scan 与 playback
- [x] Task 5: 实现 browse-ui 与横竖屏（列表 + 底部面板）
- [x] Task 6: 最终编译与交付检查

## 第二轮：按 V2 设计重做界面（已完成）

- [x] Task 7: 规格同步
  - Acceptance: SPEC.md 含「UI 规格（V2）」逐项数值表，清单与实现一一对应
  - Verify: 文档与 docs/prototype/player-lite.html 数值一致
  - Files: SPEC.md, tasks/plan.md, tasks/todo.md

- [x] Task 8: common 层增量
  - Acceptance: `MediaItem` 有 `width/height`；`MediaScanner` 投影 WIDTH/HEIGHT 并输出「1080p · 本地视频」；`PlaybackController` 有 `onVideoSizeChanged`、随机、循环
  - Verify: `./gradlew assembleDebug` 成功
  - Files: common/.../model/MediaItem.java, data/MediaScanner.java, manager/PlaybackController.java

- [x] Task 9: UI 基础件
  - Acceptance: `IconDrawable`（play/pause/prev/next/±10s/fullscreen/back/refresh/playing/shuffle/repeat）、`MotifDrawable`（8 变体 + 8 配色 + 圆角 + 内描边）、`TabsBar`（48dp + 3dp 指示条 + 无障碍）、`AspectFrameLayout`（按比例、可全屏）
  - Verify: 临时页面渲染全部图标与封面，截图无变形
  - Files: app-phone/.../ui/{IconDrawable,MotifDrawable,TabsBar,AspectFrameLayout}.java

- [x] Task 10: 竖屏布局与列表
  - Acceptance: app bar 56dp、tab 48dp、行 64dp、迷你条 64dp、封面 48dp；当前曲目有播放中/已暂停两态
  - Verify: 截图与原型 music 视图一致
  - Files: layout/activity_main.xml, item_media.xml, item_video.xml, view_mini_bar.xml, MediaAdapter.java, VideoAdapter.java

- [x] Task 11: 播放页与横屏
  - Acceptance: 深色播放页（封面 268dp、主键 60dp、随机/循环为真实开关）；横屏 3:2 分栏；全屏隐藏左栏与面板
  - Verify: 三种形态截图对照原型
  - Files: view_player_page.xml, layout-land/*, MainActivity.java

- [x] Task 12: 视频控制层
  - Acceptance: 播放 3 秒淡出、暂停常显、点击切换、±10s、进度拖动、错误遮罩带重试/下一条
  - Verify: 真机/模拟器点按验证
  - Files: view_video_stage.xml, VideoControls.java

- [x] Task 13: 编译与静态检查
  - Acceptance: `./gradlew clean assembleDebug` 成功；lint 无 NewApi；无 AndroidX 依赖
  - Verify: 上述命令 + `./gradlew lintDebug`
  - Result: BUILD SUCCESSFUL，APK 81 KB；lint 0 error，剩余 49 条告警均为可解释项
    （26 RtlHardcoded 面向中文单语、8 InconsistentLayout 竖/横布局有意不同、7 Overdraw、
    4 SmallSp 横屏面板 10sp 时间、2 OldTargetApi=33、2 NestedWeights）
  - Files: 全部

- [x] Task 14: 设备走查
  - Acceptance: 竖屏音乐/视频/播放页、横屏、全屏截图与原型对齐；旋转后进度与播放态保持
  - Verify: adb 安装 + 截图
  - Result: 真机（1080×2376）+ 模拟器（720×1280/320dpi）双尺寸走查通过；
    音乐行高亮/迷你条进度、视频 16:9 与 9:16 信箱化（实测 405×720 = 0.5625）、
    控制层 3 秒淡出、全屏退出常驻左上、旋转后条目与进度保持均已验证
  - Files: 全部

## 走查中发现并修复的问题（第二轮收尾）

- 循环图标原为两条横线，读作「=」：重画为矩形闭环 + 两枚箭头，单曲循环改为圆圈内「1」
- 视频舞台把音频进度当视频进度显示（假控件）：`VideoControls` 增加 `videoActive` 闸门
- 9:16 竖屏视频会把内联舞台撑到超出屏幕：舞台带固定 16:9，内部新增 `videoBox` 按真实比例信箱化
- 全屏退出入口在右下且随控制层淡出：改为左上角常驻返回键，全屏时隐藏底部「退出全屏」
- 全屏未隐藏系统栏：补 `SYSTEM_UI_FLAG_IMMERSIVE_STICKY`
- 全屏标题与退出键重叠：标题左边距随全屏态让位 54dp
- 音频播放时切到视频页没有控制入口：跨 tab 一律暂停（进度保留）
- 视频行竖条只在播放时出现：改为「已载入」语义，暂停/播完仍保留

## 第三轮：视频换集按钮 + 解码兼容层（已完成）

- [x] Task 15: 舞台加「上一个 / 下一个视频」
  - Acceptance: 视频控制层出现换集按钮，与 ±10s 语义区分；队列 ≤1 条时隐藏；320dp 宽度不溢出
  - Verify: 模拟器点按 + `uiautomator dump` 核对边界
  - Result: 传输行变为 `上一个/-10s/播放/+10s/下一个`，两侧等权空白让其在「去掉全屏后的剩余宽度」里居中，
    全屏（全屏按钮隐藏）时落到屏幕中线；五个按钮 + 「全屏」文本在 360dp 下实测 24..696px 无重叠
  - Files: view_video_stage.xml, VideoControls.java, strings.xml

- [x] Task 16: 解码能力探测 `CodecSupport`
  - Acceptance: 能给出容器 MIME、每条轨 MIME、本机解码器可用性；探测失败不得影响播放
  - Verify: 用 ProRes(.mov) 素材验证「轨道格式本机无法识别」的归因
  - Result: `MediaMetadataRetriever` 取容器 + `MediaExtractor` 取轨道 + `MediaCodecList` 判可用；
    `application/*` 不再被当成格式名（上一版会显示「octet-stream」）
  - Files: common/core/util/CodecSupport.java

- [x] Task 17: 错误归因与数据源降级
  - Acceptance: `what/extra` 翻成具体原因；探测确认可解时退回真实路径重试一次；不可解时直接报因
  - Verify: ProRes 素材（Toast「系统无法解码该文件：轨道格式本机无法识别」）+ 正常视频无回归
  - Result: 三级判断落地——探测不可解直接报因、可解则换读法重试、仍失败按 `extra` 分类；
    `lastErrorDetail` 回传给舞台错误遮罩显示真实封装
  - Files: PlaybackController.java, MainActivity.java

- [x] Task 18: 错误态不再被控制层压住
  - Acceptance: ERROR 时舞台只留错误遮罩，控制层不得重新浮上来
  - Verify: 截图核对「重试/下一条」不再与进度条、传输键重叠
  - Result: `VideoControls` 增加 `failed` 闸门，`setOverlayEnabled(true)` 在失败态不再拉起控制层
  - Files: VideoControls.java

- [x] Task 19: 构建、lint 与走查
  - Acceptance: `assembleDebug` 成功；lint 0 error；竖/横/全屏三态换集可用
  - Verify: `./gradlew assembleDebug` + `lintDebug` + 模拟器 720×1280/320dpi 截图
  - Result: BUILD SUCCESSFUL；lint 0 error（49 条告警，构成与上一轮一致，仅 InconsistentLayout 8→9，
    来自上一轮新增的 `playerHeaderLabel`，竖屏播放页独有，属有意差异且代码已做空判断）；
    上一集/下一集、全屏、横屏面板、旋转保持均已验证
  - Files: 全部

## 第四轮：软解兜底（libVLC）

- [x] Task 20: 选型与可行性前置验证
  - Acceptance: 确认软件解码方案能在「保持 API 19」前提下成立，且不引入 AndroidX/Kotlin
  - Verify: 解包 AAR 读 `minSdkVersion`、`META-INF/.../aar-metadata.properties`、`readelf` 式解析 so 的 LOAD 段对齐
  - Result: libVLC 3.x `minSdk=17` 可行；3.7.x 要求 compileSdk 36（与本工程 AGP 7.4.2 冲突），
    3.6.5 元数据 `minCompileSdk=1` 且三个 so 均为 `0x4000` 页对齐（16KB 页设备可加载），故选 3.6.5；
    POM 的 `androidx.legacy`/`kotlin-stdlib` 用 `transitive = false` 短路，dex 里仅剩 `util/DisplayManager`
    对我们不可达的 LiveData 符号，`MediaPlayer`/`AWindow` 均无 androidx 成员
  - Files: common/build.gradle

- [x] Task 21: VlcEngine 软解引擎
  - Acceptance: 能用 fd 打开 `content://`、绑定现有 `SurfaceHolder`、上报时长/尺寸/完成/错误，且任何失败只回调不抛
  - Verify: 模拟器（Android 17 / arm64 / 16KB 页）实测 ProRes 由彩条画面起播
  - Result: `Media(ILibVLC, FileDescriptor)` + `IVLCVout.setVideoSurface(Surface, SurfaceHolder)`；
    事件转主线程；15s 首帧 watchdog；`orientation` 90/270 时交换显示尺寸
  - Files: common/core/engine/VlcEngine.java

- [x] Task 22: 降级链接入 PlaybackController
  - Acceptance: `MediaPlayer(uri)` → `MediaPlayer(path)` → `libVLC`；公开 API、状态机、错误文案不变
  - Verify: 日志确认 `mp fail ... undecodable=true → playWithVlc`；t-horizon/t-portrait/t-song 仍走系统解码无回归
  - Result: `SOURCE_VLC=2` 作为第三级策略；软解起点取 `lastKnownPosition`；`usingVlc` 在
    pause/seek/音量/焦点/attachSurface 六处分流；软解不可用或 so 加载失败时回退原错误路径
  - Files: PlaybackController.java

- [x] Task 23: 回归走查与交付
  - Acceptance: `clean assembleDebug` 成功；lint 0 error；软解场景横竖屏/全屏/音频均正常
  - Verify: 720×1280/320dpi 模拟器：ProRes 起播、旋转重绑、全屏、播完自动进下一条、AC-3 纯音频
  - Result: BUILD SUCCESSFUL，APK 43 MB（arm64-v8a + armeabi-v7a，so 压缩存放、安装时解压，兼容 API 19）；
    lint 0 error / 49 warning（构成与上轮一致）；AC-3 纯音频走软解可播，进度与迷你条正常；
    软解视频全屏与旋转后画面均正常重绑
  - Files: 全部

- [x] Task 24: 按 ABI 拆包
  - Acceptance: 每个包只含自己那套 so；单机安装量明显下降；安装/覆盖安装不因版本号被判降级
  - Verify: `assembleDebug` 后逐个包 `unzip -l | grep lib/` 与 `aapt2 dump badging` 核对 ABI；模拟器装 arm64 包跑起播/全屏/旋转
  - Result: `splits.abi { include armeabi-v7a, arm64-v8a; universalApk true }`，产物 23 MB / 20 MB / 43 MB；
    三个包 versionCode 同为 1（不给 ABI 加偏移，才能与全量包互相 `-r` 覆盖）；`installDebug` 自动按设备 ABI 选包
  - Files: app-phone/build.gradle, SPEC.md

- [x] Task 25: 修软解画面尺寸（拆包验证时发现）
  - Acceptance: 软解视频按输出窗口缩放，填满/居中于舞台，不再只占一角
  - Verify: 720×1280 模拟器实测 long-prores 画面 x 覆盖 0..718（此前 0..638），9:16 视频左右对称黑边，全屏铺满 1280×720
  - Result: `VlcEngine.attachVout()` 增加 `IVLCVout.setWindowSize(holder.getSurfaceFrame())`；
    根因是 AWindow 拿不到窗口尺寸时按视频原始像素摆放子 Surface（640×360 落在 720×405 舞台上）
  - Files: common/core/engine/VlcEngine.java

## 第五轮：音视频封面 + 功能开关

- [x] Task 26: 封面读取与缓存
  - Acceptance: 音频取内嵌图、视频取首帧缩略图；API 19 可用；探测不阻塞扫描与 prepare
  - Verify: 模拟器造带 ID3 封面的 mp3 与 testsrc2 mp4，比对缩略图像素与真实首帧色值
  - Result: `ArtworkLoader` 三条路径（Q+ `loadThumbnail` / 19-28 `Video.Thumbnails` / 音频 `getEmbeddedPicture`）；
    独立低优先级线程 + `LruCache`（4–16 MB 自适应）；实测 t-bars 缩略图唯一色 2930（真实帧）、
    t-horizon 底色 (30,59,67) 与真实首帧 (30,58,67) 吻合，ProRes 取不到回退几何封面
  - Files: common/core/data/ArtworkLoader.java

- [x] Task 27: 封面绘制与四处接入
  - Acceptance: 音乐行 / 视频行 / 播放页 / 迷你条 / 视频舞台占位都用真实封面，滚动复用不错位
  - Verify: 混排 15 首带封面音频滚动到底，抽查各行封面；横竖屏播放页各截一张
  - Result: `ArtworkDrawable`（centerCrop + 圆角 + 内描边 + 当前项描边）与 `MotifDrawable` 同槽位互斥；
    迟到回调校验条目 id；舞台占位仅视频条目用真实封面（音频条目放专辑封面会让人误以为在放视频）
  - Files: ArtworkDrawable / MediaAdapter / VideoAdapter / MainActivity / VideoControls

- [x] Task 28: 设置入口与开关
  - Acceptance: 顶栏三点入口 → 轻量浮层 → 「显示封面」开关；即时生效 + 持久化
  - Verify: 关→开→重启→旋转，逐处截图核对；关掉后确认不再读文件
  - Result: `SettingsPanel` + 自绘 `ToggleSwitch`（系统 `Switch` 在 Holo 与 Material 下着色不一致，
    关掉态在白面板上糊成纯色）；`Settings` 用 SharedPreferences 持久化；
    关闭时 `ArtworkLoader.load` 直接返回，只清位图缓存
  - Files: SettingsPanel / ToggleSwitch / Settings / MainActivity

- [x] Task 29: 修负缓存永久化（实测暴露）
  - Acceptance: 开关重新打开后，之前取图失败的条目仍能拿到封面
  - Verify: 开关关→开后逐处截图，确认海报/缩略图恢复
  - Result: 原实现把「没有封面」永久记进 `missing`，一次失败即终身失败；
    改为带 60 秒冷却期的负缓存（过期自动重试），并给 Q+ 大尺寸缩略图失败加 256px 回退
  - Files: common/core/data/ArtworkLoader.java

- [x] Task 30: 修视频控制层不可见（实测暴露，严重）
  - Acceptance: 视频播放时控制层（标题、进度条、传输键、错误遮罩）在画面上**可见**
  - Verify: 逐帧统计舞台带内白色像素：修复前 0 → 修复后点亮 3934 / 淡出后 0；全屏态 4024
  - Result: 根因是 SurfaceView 默认在窗口上打洞，洞内普通 View 一律不绘制，控制层成了
    「看不见但点得到」的隐形控件（libVLC 路径因走媒体层反而正常，掩盖了问题）；
    修法 `videoSurface.setZOrderMediaOverlay(true)` 把 surface 降到媒体层。
    这条此前三轮都没发现——当时只验证了「点了有反应」，没验证「看得见」
  - Files: app-phone/ui/MainActivity.java

- [x] Task 31: 修 libVLC 媒体选项写法
  - Acceptance: libVLC 模块级选项真正生效
  - Verify: 复核 `Media.addOption` 语义
  - Result: 冒号前缀是「只作用于这一个 item」，模块选项必须双横线；
    `":no-sub-autodetect-file"` 改为 `"--no-sub-autodetect-file"`，
    另加 `--no-video-title-show` / `--video-video-title-timeout=0` 与 `setVideoTitleDisplay(0, 0)` 兜底
  - Files: common/core/engine/VlcEngine.java

## 第六轮：歌曲元信息 + 同级目录歌词

- [x] Task 32: 自研标签解析层
  - Acceptance: 解析出标题/歌手/专辑/专辑艺术家/年份/流派/作曲/音轨/碟片/注释 + 格式/码率/采样率/声道/位深；零第三方依赖；标签优先于媒体库
  - Verify: JVM 临时 harness 直接跑解析器；ffmpeg 造 5 种样本逐项核对
  - Result: `MetadataExtractor` 按魔数分派到 `Id3Parser` / `FlacParser` / `OggParser` / `Mp4Parser`；
    ID3v2.2/2.3/2.4 + ID3v1 + MPEG 帧头全部落地；
    修 MP3 注释读不出（ffmpeg 把注释写进 `TXXX` 而非 `COMM`，两种都认）；
    修 M4A 采样率/声道为 0（mp4a 采样条目的 `vendor` 只有 4 字节，字段偏移整体错位 2 字节，
    改为 channels@24 / samplesize@26 / samplerate@32）
  - Files: common/core/data/meta/*.java, model/SongMeta.java

- [x] Task 33: LRC 解析与同级目录歌词发现
  - Acceptance: 解析 `[mm:ss]` / `[mm:ss.xx]` / `[mm:ss:xx]` / 一行多时间戳 / 头标签 / 无时间轴纯文本；自动发现歌曲同目录的 `.lrc`
  - Verify: 同名 / 异名 / 无 `.lrc` 三种情况分别验证
  - Result: `LrcParser` 解析时间轴；`LyricsLoader` 双通道发现（`File.listFiles()` + `MediaStore.Files` 按 `DISPLAY_NAME LIKE '%.lrc'` 过滤父目录）；
    命名打分：同名 100 → 去音轨号 90 → 歌名 80 → 歌手-歌名 76/74 → 包含 40；目录唯一候选直接用；都匹配不上则不猜
  - Files: common/core/util/LrcParser.java, data/LyricsLoader.java, model/Lyrics.java

- [x] Task 34: 播放页接入元信息与歌词
  - Acceptance: 标题/歌手用标签；技术信息行可点开「歌曲信息」浮层；歌词与封面互斥、可滚动、高亮当前行
  - Verify: 模拟器逐项走查
  - Result: `MainActivity` 加 `loadTrackInfo()`（后台解析标签 → 再加载歌词，异步结果按「类型+id」防串歌）；
    新增 `LyricsView`（自绘 `TextPaint` + `GestureDetector` + `OverScroller`，指数逼近 lerp 0.22）与 `MetaPanel`；
    竖屏与横屏布局同步加歌词层与信息行
  - Files: app-phone/ui/{LyricsView,MetaPanel}.java, MainActivity.java, layout*/view_player_page.xml

- [x] Task 35: 修歌词高亮位置错位（实测暴露）
  - Acceptance: 高亮行落在视觉区 36% 焦点处，不是焦点下方
  - Verify: 0:06 / 0:24 逐点核对高亮行
  - Result: `focusOffset()` 多减了 `focusY`，导致基线公式 `focusY - offset + i*lineHeight` 整体错位；
    改为 `index * lineHeight` 并重写 min/max 偏移
  - Files: app-phone/ui/LyricsView.java

- [x] Task 36: 修切歌后歌词模式被重置（实测暴露）
  - Acceptance: 切歌保持歌词视图，不退回封面
  - Verify: 歌词模式下点下一曲，确认仍是歌词
  - Result: `setPlaylist()` 会先发 `notifyTrack(null,-1)`，`loadTrackInfo(null)` 把 `lyricsMode` 置回 false；改为不再重置
  - Files: app-phone/ui/MainActivity.java

- [x] Task 37: 修手动拖动后不恢复跟随（实测暴露）
  - Acceptance: 拖动歌词后 4 秒自动回到跟随位
  - Verify: 拖到任意位置后静置 4 秒以上
  - Result: 拖完没有 invalidate，`onDraw` 里的「时间到了没」永远不会被调用；改为 `postDelayed(resumeFollow, 4000)`
  - Files: app-phone/ui/LyricsView.java

- [x] Task 38: 现代 Android 的文件访问与权限路径
  - Acceptance: Android 11+ 上歌词仍能加载；确实读不到时给出「去授权」入口，且不主动弹窗索要权限
  - Verify: 模拟器（API 37）确认 `.lrc` 经 `MediaStore.Files` content Uri 通道读到；直接文件访问被系统拒绝
  - Result: 三通道设计（直接 `File` / `MediaStore.Files` / `MANAGE_EXTERNAL_STORAGE`）；
    `requestLegacyExternalStorage="true"` 覆盖 Android 10；API 30+ 才请求 `MANAGE_EXTERNAL_STORAGE`，
    授权入口只在歌词确实缺失时出现；`requestAllFilesAccess()` + `offerAllFilesAccessInSettings()`
  - Files: app-phone/AndroidManifest.xml, MainActivity.java

- [x] Task 39: 构建、lint 与设备走查
  - Acceptance: `clean assembleDebug` 成功；lint 0 error；元信息与歌词在设备上逐项核对
  - Verify: 模拟器 720×1280 走查 + `lintDebug`
  - Result: BUILD SUCCESSFUL，lint 0 error（新代码无告警）；
    设备端核对：标题/歌手来自标签、技术信息行正确、歌词随播放滚动并高亮（0:06→第二行、0:24→最后一行）、
    无歌词时多行提示、歌曲信息浮层字段完整、横屏布局无错位、旋转后歌词模式保持、
    拖动后 4 秒自动回到跟随位、轻点歌词回到封面、封面↔歌词胶囊双向切换
  - Files: 全部

- [x] Task 40: 文档与原型同步
  - Acceptance: 原型含歌词层、技术信息行、歌曲信息浮层与对应动作契约；SPEC.md 含元信息/歌词模块与规格表
  - Verify: 原型 JS 语法检查 + Chrome headless 截图核对三态（有歌词 / 无歌词 / 歌曲信息浮层）
  - Result: 原型新增 `.mvisual`/`.lyrics-layer`/`.mtech-row`/`.meta-overlay` 样式与 `toggle-lyrics`/`open-meta`/`lyrics-access` 动作；
    动作契约 JSON 补 3 条并更新 state 字段与验收清单；
    SPEC.md Capability Map 加 `metadata`/`lyrics` 模块、Project Structure 补 12 个新文件、
    UI 规格表补 4 行、新增「元信息解析与同级目录歌词」与「现代 Android 的文件访问与歌词权限」两节
  - Files: docs/prototype/player-lite.html, SPEC.md, tasks/todo.md

- [x] Task 41: 车机物理媒体键动作分发器
  - Acceptance: 上一项/下一项/播放暂停/快进快退映射到当前队列，长按连发只影响快进快退
  - Verify: `KEYCODE_MEDIA_NEXT/PREVIOUS` 在音乐与视频上分别切一项
  - Result: 新增 `CarMediaKeys`，三条入口（Activity KeyEvent / MediaSession / 静态广播）合一；
    `PLAY`/`PAUSE` 幂等，`STOP` 按暂停保留进度，`HEADSETHOOK` 不抢系统双击判定
  - Files: common/core/manager/CarMediaKeys.java

- [x] Task 42: MediaSession 与静态媒体键接收器
  - Acceptance: API 21+ 车机可见标题/状态并能用 transport controls；API 19/20 有接收器兜底
  - Verify: `dumpsys media_session` 核对元数据、PlaybackState 与 actions
  - Result: 新增进程级 `CarMediaSession`（元数据按内容键缓存、进度 1 秒节流、旋转不释放）；
    `CarMediaButtonReceiver` 静态注册 `ACTION_MEDIA_BUTTON`，API 19/20 由 AudioManager 提优先级
  - Files: common/core/manager/CarMediaSession.java, app-phone/ui/CarMediaButtonReceiver.java, AndroidManifest.xml

- [x] Task 43: MainActivity 接线与状态同步
  - Acceptance: 前台按键被消费、后台按键能响应、切集后车机与 UI 状态一致
  - Verify: 点播后发媒体键，核对标题变化；旋转后 Session 不断开
  - Result: `dispatchKeyEvent` 只拦截媒体键；onResume 重新对齐状态；
    曲目/状态/进度/标签解析完成四处同步 Session；按键反馈用无障碍播报，不弹 Toast
  - Files: app-phone/ui/MainActivity.java, res/values/strings.xml

- [x] Task 44: 文档与原型同步（车机按键）
  - Acceptance: SPEC.md 含按键映射表与兼容策略；原型可用键盘模拟媒体键
  - Verify: 原型 JS 语法检查通过；契约 JSON 37 条动作 / 16 条验收项，含 3 条 car-key 动作
  - Result: SPEC.md Capability Map 加 `car-keys`、Project Structure 补 3 个文件、
    Tech Stack 改为「MediaSession 仅 API 21+ 守卫使用」、新增「车机 / 线控物理媒体键」一节；
    原型加 Space/←/→/Shift+←/→ 键盘演示与动作契约条目
  - Files: SPEC.md, tasks/todo.md, docs/prototype/player-lite.html

- [x] Task 45: 构建、lint 与按键实测
  - Acceptance: clean assembleDebug 成功、lint 0 error、模拟器媒体键逐项通过
  - Verify: adb input keyevent + dumpsys media_session + logcat 路径追踪
  - Result: BUILD SUCCESSFUL；lint 0 error / 53 warning（与上轮持平，无新增）；
    前台 Activity 路径：NEXT/PREVIOUS 在音乐与视频上均切项（t-bars→long-prores→t-bars）、
    PLAY_PAUSE 暂停→继续、FF/RW 进度 2128→12312→3314；
    后台 HOME 后走 MediaSession（session onMediaButtonEvent 日志确认），metadata 从晨间练习曲→M4A 标题；
    dumpsys 显示 session active=true、actions=383、metadata 含标题/歌手/专辑/封面
  - Files: 全部

## 第七轮：真实曲库导入验证

- [x] Task 46: 导入酷我真实音乐并验证元信息 / 歌词
  - Acceptance: 中文标签、内嵌封面、GBK 同级 .lrc、内嵌歌词、车机媒体键均在实际歌曲上通过
  - Verify: 从 `/Volumes/NO NAME/车载音乐/酷我音乐/` 导入 6 首（含中文名、&/括号、超长文件名、纯英文、无 .lrc），
    content scan_file 入库，逐个点播截图核对
  - Result: 媒体库 20→26 首；封面取到真实专辑图；技术行 `MP3 · 320 kbps · 44.1 kHz · 立体声`；
    泡沫 / 海阔天空 / That Girl / 天若有情(Live) / 拴娃娃 的 GBK `.lrc` 全部正常显示并高亮；
    MEDIA_NEXT 连续切 5 首稳定
  - Files: 仅设备侧数据，无源码改动

- [x] Task 47: 修复酷我内嵌歌词（非标准 TEXT 帧 + 编码判定）
  - Acceptance: 无 .lrc 的酷我 MP3 能回退到内嵌 GBK 歌词，中文不乱码
  - Verify: 「Zyboy忠宇-妈妈的话」只推 mp3 不推 lrc，播放页显示内嵌歌词；
    回归其余 5 首同级 .lrc 不受影响
  - Result: `Id3Parser` 新增非标准 `TEXT` 帧分支，仅在含 LRC 时间轴/头标签时收作歌词；
    `TextCodec` / `LyricsLoader` 的编码判定从「有没有替换字符」改为「替换字符数量择优」
    （酷我样本 UTF-8 661 个 vs GBK 2 个，旧逻辑误判回 Latin-1 导致整段乱码）
  - Files: common/core/data/meta/Id3Parser.java, TextCodec.java, core/data/LyricsLoader.java, SPEC.md

- [x] Task 48: 界面图标风格统一为「实心 + 统一线宽线性」
  - Acceptance: 媒体操作实心、导航/设置线性的分工保留；线性图标不再有 1.9 / 1.8 混用
  - Verify: `assembleDebug` 通过；原型返回箭头 SVG 线宽对齐 1.8
  - Result: 从会话记录恢复实心化前的 `IconDrawable`，三档线宽收敛为 `STROKE = 1.8f`；
    实心图形的 1.3f 描边仅用于磨圆尖角，与线性线宽解耦
  - Files: app-phone/ui/IconDrawable.java, docs/prototype/player-lite.html, SPEC.md

- [x] Task 49: 传输控制条图标成套（随机/循环改实心）
  - Acceptance: 同一排随机/上一首/播放/下一首/循环不再混用实心与线性
  - Verify: Chrome headless 按 22/26/32px 实际尺寸本地渲染核对；`assembleDebug` + lint
  - Result: `SHUFFLE` / `REPEAT` / `REPEAT_ONE` 移出 `isStroked()`，改用宽折带 + 大箭头；
    随机在交叉口留 4 单位缺口，循环用双回弯 + 放大箭头，避免小尺寸读成 X / 方框
  - Files: app-phone/ui/IconDrawable.java, docs/prototype/player-lite.html, SPEC.md

- [x] Task 50: 上一首/下一首图标同源化
  - Acceptance: 两枚按钮竖条宽度、三角尖角、间距完全一致，仅方向相反；代码上不得再出现两套独立坐标
  - Verify: Chrome headless 放大对比 prev / next / next mirrored 三者轮廓一致；`assembleDebug` + lint
  - Result: `IconDrawable` 新增 `buildSkip(boolean forward)`，上一首用基准路径，下一首经 `Matrix(-1,1)` + 平移 24 镜像；
    原型三处下一首 SVG 改为同一 `path` 外套 `translate(24 0) scale(-1 1)`，并同步修正图标规格表
  - Files: app-phone/ui/IconDrawable.java, docs/prototype/player-lite.html, docs/UI-UX-DESIGN.md, SPEC.md

- [x] Task 51: 应用启动图标
  - Acceptance: 替换纯色占位符；品牌蓝圆角方块 + 白色媒体圈 + 播放三角；五档密度圆角外透明；Manifest 指向 mipmap 资源
  - Verify: Chrome 渲染 512px 母版后 LANCZOS 缩放导出，逐档校验尺寸与 alpha；`assembleDebug` + lint
  - Result: 新增 `docs/icons/ic_launcher.svg`（生产级可编辑源文件，24 网格、语义化 id）；
    导出 mipmap-mdpi/hdpi/xhdpi/xxhdpi/xxxhdpi 五档 PNG（48/72/96/144/192）；
    Manifest 改用 `@mipmap/ic_launcher`，删除旧 `drawable/ic_launcher.xml` 占位符
  - Files: docs/icons/ic_launcher.svg, app-phone/src/main/AndroidManifest.xml, app-phone/src/main/res/mipmap-*/ic_launcher.png, SPEC.md

- [ ] Task 52: 应用内图标落地 Icon System v2（全套线性）
  - Acceptance: 16 枚图标全部线性 1.8dp；MORE 实心圆点、主播放键蓝底白色为例外；快退/快进双三角、刷新尖角贴弧、播放中三竖条参差；上一首/下一首与快退/快进各自镜像同源
  - Verify: Chrome 放大渲染设计稿三处 REFRESH 与参差播放中一致、自检脚本 OK；`assembleDebug` + lint 0 error；原型图标与代码路径一致
  - Result: 先出设计稿 `docs/icons/icon-system-v2.html`，按用户反馈修正刷新（L 形折角→尖角贴弧）与播放中（等长→左矮中高右次）后定稿；
    `IconDrawable.java` 重写为全线性（删除 ribbon/solidArrow/实心画法，MORE 用独立 dots 实心路径），SVG 弧按圆心/半径精确转 `addArc`/`arcTo`；
    原型内联 SVG（播放/暂停/上一首/下一首/快退/快进/随机/循环/返回/全屏/退出全屏/更多）与规格表同步；UI-UX-DESIGN / SPEC 同步
  - Files: app-phone/ui/IconDrawable.java, docs/prototype/player-lite.html, docs/icons/icon-system-v2.html, docs/UI-UX-DESIGN.md, SPEC.md

- [ ] Task 53: 修正全屏按钮——进入改图标、退出图标常驻且不再用返回箭头
  - Acceptance: 竖屏视频控制栏「全屏」为图标按钮（非文字）；全屏态左上退出用 EXIT_FULLSCREEN（四角向内、非 BACK 返回箭头）且常驻不随控制层淡隐；底部不再有第二个「退出全屏」入口；进入/退出动作契约保持
  - Verify: 原型竖屏/全屏/淡隐三态渲染；`assembleDebug` + lint 0 error；代码确认 EXIT_FULLSCREEN 被真正使用、BACK 不再用于退出
  - Result: 根因是应用 `stageExit` 一直用 IconDrawable.BACK、EXIT_FULLSCREEN 定义了却从未使用，`stageFullscreen` 是 TextView 文字按钮；原型退出图标误放在 .vctl 内会随 3 秒淡隐消失。修复：布局 stageFullscreen 改 ImageButton 并注入 FULLSCREEN 图标；VideoControls 字段类型改 ImageButton、去掉 setText、退出改注入 EXIT_FULLSCREEN（白色）；原型 710 行文字改图标、退出图标移到 .vctl 外作 .fs-exit 常驻并去掉底部文字按钮、标题右缩让位；stage-note/SPEC/UI-UX-DESIGN 同步
  - Files: app-phone/res/layout/view_video_stage.xml, app-phone/ui/VideoControls.java, docs/prototype/player-lite.html, SPEC.md, docs/UI-UX-DESIGN.md

- [x] Task 54: 修复切换全屏时视频从头播放
  - Acceptance: 进入/退出全屏（Activity 重建）后播放进度保持，不归零；舞台进度条重建后无闪回 0；播放不中断、进程不崩
  - Verify: 用文件日志（`run-as` 拉取，绕开 ColorOS 对第三方 logcat 的过滤）采样 progress 曲线：修复前 20.3s → 11.7s（回退 8.6s），修复后 15.7s → 16.7 → ... → 24.8s 单调递增；前 3 秒切全屏 3.09s → 4.14 → 8.18s 不回 0；退出全屏 16.1s → 17.1 → 21.1s 连续；真机截图确认全屏为边到边画面 + 左上退出图标、无列表/面板残留；`assembleDebug` 成功、lint 0 error / 53 warning；无诊断残留
  - Result（三轮）:
    1. 第一轮（Activity 层）：`onSaveInstanceState` 存 `STATE_POSITION`、`onCreate` 里 `seekTo`。API36 通过但 ColorOS 失效——onCreate 时新 Surface 未绑定，seek 作用不到视频轨。
    2. 第二轮（控制器层）：`detachSurface` 解绑前锁真实位置到 `rebindPositionMs`；进度上报在「解绑→重建」窗口跳过归零读数；`attachSurface` 重绑后 seek 回去；换条目清残留；`MainActivity` 改 `prepareRebind()` 只注入位置。**仍报没修好**。
    3. 第三轮（真根因）：用文件日志抓到位置曲线在 seek 后 1 秒从 20.3s 掉到 11.7s。`MediaPlayer.seekTo(ms)` 默认 **SEEK_PREVIOUS_SYNC**，吸附到前一个关键帧；关键帧稀疏的视频（录屏/长 GOP）会退回数秒甚至 0:00，这正是用户看到的「从头播放」。改用 `seekTo(ms, SEEK_CLOSEST)`（API 26+，低版本回退普通 seek）。另加「同一 Surface 只变尺寸时不重复 setSurface」，避免尺寸变化也重置管线。
    - 曾试 `android:configChanges` 阻止重建：因项目有 `layout-land/` 独立布局，不重建就不会重新加载横屏布局，全屏退化成被拉伸的播放页，已回退。
  - 附带发现: ① ABI split 的 `app-phone-arm64-v8a-debug.apk` 单独 `adb install -r` 会破坏已装包 Activity 解析（报 class does not exist）；实测用 universal 完整包。② ColorOS 会过滤第三方应用 logcat，诊断需写应用私有目录 + `run-as cat`。③ 控制条 3 秒自动淡隐会让 adb 坐标点击落空，验证切全屏要「先点亮再点」，或用暂停态（常显）。
  - Files: common/core/manager/PlaybackController.java, app-phone/ui/MainActivity.java, app-phone/ui/VideoControls.java, SPEC.md

- [x] Task 55: 打出 release 包并完成构建优化
  - Acceptance: `assembleRelease` 产出 arm64 / armeabi-v7a / universal 三份可安装 APK；开启 R8 混淆与资源压缩但不能破坏 JNI、XML 引用的自定义 View、系统回调；包体较 debug 明显下降；签名兼容 minSdk 19
  - Verify: `assembleRelease` 成功；`apksigner verify` 确认 V1+V2 均启用、证书为 debug key；R8 mapping 确认 `org.videolan.libvlc.**` 成员、`MainActivity` / `LyricsView` / `CarMediaButtonReceiver` 类名、`MediaSession.Callback` 与 `AudioManager.OnAudioFocusChangeListener` / MediaPlayer 回调方法名均保持原样；`aapt_rules.txt` 含全部 XML 引用 View；`lintRelease` 0 error / 53 warning；dex 351KB → 246KB；APK arm64 23 → 20MB、universal 43 → 39MB
  - Result: `app-phone/build.gradle` 新增 release signingConfig（沿用 `~/.android/debug.keystore`，与已装 debug 包同签名可 `-r` 覆盖，正式发布需替换）、`minifyEnabled true`、`shrinkResources true`、`resConfigs 'zh'`、`proguard-android-optimize.txt`；`proguard-rules.pro` 保留 libVLC 全部成员（JNI 按名字查找）、native 方法宿主类与行号表。libVLC AAR 的 arm64 `libc++_shared.so` 带 debug_info（8.8MB），AGP strip 任务跳过它，改用 `llvm-strip --strip-unneeded` 生成 1.1MB 版本放入 `jniLibs/arm64-v8a/` 覆盖；armeabi-v7a 那份本来就是 stripped。曾尝试 `packagingOptions.excludes` 排除 libVLC 的 HRTF/lua assets，AGP 7.4 对 AAR assets 不生效，已撤回。
  - Files: app-phone/build.gradle, app-phone/proguard-rules.pro, app-phone/src/main/jniLibs/arm64-v8a/libc++_shared.so, SPEC.md

- [x] Task 56: release 包真机验收
  - Acceptance: release 包覆盖安装 debug 包后，音乐/视频播放、封面与歌词、设置开关、媒体键、切全屏位置连续均正常，确认 R8 未破坏运行时行为
  - Verify: OPPO PJE110（ColorOS）真机，`adb install -r universal-release.apk` 成功覆盖 11-27 的 debug 包（lastUpdateTime 19:52:35）；音乐列表 393 首封面/标题/时长正常；`dumpsys media_session` active=true、state=PLAYING、actions=383、metadata 正确；`KEYCODE_MEDIA_NEXT` 成功切歌（标题与 position 均变化）证明 R8 后 MediaSession.Callback 正常；1:14 视频播放中切全屏（Window token 变化证实重建）后进度 0:17/1:14 连续、画面正常、左上退出图标在，退出全屏后 0:32 继续播；歌词面板正确显示「未找到歌词」提示；设置面板「显示封面」开关可切换；无应用进程崩溃
  - Result: 全部通过。中途 `adb devices` 一度为空、USB 上无设备，稍后设备自行恢复连接后完成验收。`dumpsys crash` 里的 SIGSEGV 均属 ColorOS 系统进程（oplus.dmp / oplus.romupdate / huawei.health），与 PlayerLite 无关。
  - Files: —

- [x] Task 57: 修复 Android 4.4 启动误报「授予权限」
  - Acceptance: API 19/21 低版本启动后不再出现「未授予存储权限 / 授予权限」误报；audio 与 video 各自使用兼容的 MediaStore 投影；非权限类扫描错误显示「重新扫描」而非「授予权限」
  - Verify: CarApi19 模拟器（`ro.build.version.sdk=21`，与 4.4 同属低版本 MediaStore 行为）实测：修复前 `content query --projection ...:width:height` 对 audio 表抛 `SQLiteException: no such column: width`，应用启动显示「扫描本地媒体失败 + 授予权限」；修复后 audio 投影去掉 width/height、video 投影保留，两条查询均返回 `No result found.`（无异常），应用启动显示「没有找到本地媒体 + 重新扫描」，不再有「授予权限」按钮；debug 与 release 两个包均验证通过，`assembleRelease` 成功，无应用崩溃
  - Result: 根因是 `MediaScanner` 的 audio/video 共用一份投影，其中含 `MediaColumns.WIDTH/HEIGHT`——低版本 audio 表没有这两列，查询抛 SQLiteException 后被 catch 成通用扫描失败，而 `MainActivity.onScanError` 把所有错误都标记为 `permissionDenied=true`，于是误报权限。修复：① 拆成 `AUDIO_PROJECTION`（无 width/height）与 `VIDEO_PROJECTION`（含 width/height）；② `ScanCallback.onScanError` 增加 `permissionIssue` 参数，`SecurityException` 才判为权限问题；③ `onScanError` 里 `permissionIssue=false` 时显示「扫描本地媒体失败，请重试」+「重新扫描」；④ 新增 string `scan_failed_hint`
  - Files: common/core/data/MediaScanner.java, app-phone/ui/MainActivity.java, app-phone/src/main/res/values/strings.xml

- [x] Task 58: 文件夹浏览功能（设计稿 → 已落地）
  - Acceptance: 产出独立可交互设计稿，验证方案 A 的交互形态；不改动已定稿原型与实现代码；交互确认后再落地
  - Verify: `docs/prototype/folder-browse.html` 通过 `check_prototype.py`（0 error / 0 warning）、`describe_prototype.py` 摘要完整（3 视图 / 16 动作 / 9 验收点）；headless Chrome 逐场景验证：媒体库根、集合入口、一级目录自动铺平、▶播放指定目录（音乐/视频）、面包屑（最深到一级目录）、列表模式、队列语义页、多曲目文件夹、子目录自动铺平边界、深色窄屏（无溢出）均正常
  - Result（设计稿）: 采用方案 A——保留列表/文件夹切换；文件夹视图为「全部曲目(N)聚合入口 + 目录行(N首·可展开) + 展开后缩进的直属曲目 + 本目录曲目(带小标题、不缩进)」；点目录行只展开折叠不改路径，点「进入」才下钻；面包屑逐级可点、返回上级逐层退出；边界状态覆盖空目录/单曲文件夹聚合/深层路径。设计过程中修正一处归属混淆：本目录曲目与子目录曲目原本同缩进会误读，已加「本目录曲目(N)」分隔并取消缩进。
  - Result（用户反馈后修订 A2）: 用户指出「音乐和视频都是集合文件夹」，设计稿改为两级信息架构——媒体库根只显示「音乐」「视频」两个虚拟集合入口；点集合进入集合根，显示「本集合全部曲目(N)」聚合入口与真实顶层目录；面包屑任意深度保留集合层级，集合根「返回上级」回到媒体库；去掉原「音乐/视频」分段控件（集合本身即入口）；队列范围由「全部媒体库」改为「当前集合」，不跨音频/视频混排；深层路径、空目录与聚合入口同步适配。视觉验证补修一处：`.item .title/.sub` 未设 `display:block` 导致标题与副标题挤在同一行。**用户再次纠正**：曲库不是单曲文件夹，而是「一个目录里多首曲目」（如流行、DJ、车载DJ）；演示数据已改为流行 5 首 / DJ 3 首 / 车载DJ 2 首 / 铃声空目录，边界态 `aggregated` 改为 `many`（多曲目文件夹：本目录曲目小节 + 整目录播放入口），契约 3 视图 / 16 动作 / 7 验收点复验 PASS。**待确认项**：① 真实曲库是否还有二级子目录（当前按一层多曲目目录设计，深层路径仅用视频目录演示）；② 展开状态跨旋转/重启的保存载体；③ 横屏 layout-land 独立布局同步；④ 队列范围默认值是否符合用户预期。
  - Result（再次修订 A3）: 用户要求「优先支持一级目录，最好做成自动检测，自动展开铺平子目录」。设计稿改为 v1 只按一级目录浏览：集合根只列一级目录；检测到某目录含子目录时，目录行显示「检测到 N 个子目录（已自动铺平）」+「自动铺平」标记，展开后直接列出该目录及所有子目录的曲目（不再生成子目录行和「进入」按钮），副标题标出来源子目录；面包屑最深到一级目录；边界态 `deep` 改为 `flat`（子目录自动铺平）。演示数据：流行=直属 3 首 + 华语子目录 2 首（共 5），DJ=直属 1 首 + 串烧子目录 2 首（共 3），车载DJ 2 首，铃声空。契约复验 PASS（3 视图 / 16 动作 / 8 验收点），深色窄屏截图无溢出。**待确认项更新**：① 一级目录内子目录层数（当前按任意深度递归铺平，副标题拼相对路径）；② 展开状态跨旋转/重启保存载体；③ 横屏 layout-land 同步；④ 队列范围默认值。
  - Result（再次修订 A4）: 用户追问「要支持播放指定目录下的音视频呢」。一级目录行改为「展开/折叠 + ▶ 播放」双入口：点行只展开折叠（子目录自动铺平），点▶直接把该目录（含铺平子目录）的全部音频/视频设为队列并播放；`play-folder` 动作语义扩展为按 data-path 递归收集并明确「音频/视频各自成队不混排」，toast 显示「正在播放「流行目录」5 首 · 队列已设为该范围」；一级目录视图顶部聚合入口改名为「播放本目录（N 首）」。队列页补充说明。契约复验 PASS（3 视图 / 16 动作 / 9 验收点），音乐/视频目录播放截图均正常。
  - Files: docs/prototype/folder-browse.html, SPEC.md

  - Result（落地实现）: 按 A4 设计落地第一版。新增 `MediaFolder`（一级目录模型：铺平曲目 + `subdirOf` + `subdirCount`）、`FolderTreeBuilder`（文件父目录的公共祖先求 anchor，anchor 下第一段为一级目录，其余段记作曲目来源，递归收集铺平；全部文件同目录时 anchor 上提一级；`/` 与 `/storage` 视为存储根）、`FolderAdapter`（`ROW_ALL / ROW_FOLDER / ROW_TRACK` 三类行 + `getItemViewType`，视频深色配色，播放态跟随控制器）、`item_folder.xml` / `item_folder_track.xml`。`MainActivity` 增加 `folderMode`、`btnViewMode`、`folderPath`、两个 `FolderAdapter` 与展开集合，`onSaveInstanceState` 保存 `folderMode` 与展开目录名，`applyViewMode()` 只换 adapter 不重建页面，`toggleFolder` 改 `expanded` 后必须 `refresh()` 重建 rows（行数变了仅 `notifyDataSetChanged` 不够），`playFolder` 用 `folder.tracks` 作队列、`playFolderTrack` 复用同队列时切暂停/继续。踩坑与修复：① 行内 `folderPlay` 抢走 ListView item click → 行根加 `blocksDescendants`、按钮 `focusable/focusableInTouchMode=false`，箭头字号提到 18sp bold；② 曲目副标题出现「华语 · 华语」→ `FolderAdapter` 判重（`equals` 与 `startsWith(subdir + " · ")`）；③ lint `SdCardPath` → 去掉硬编码 `/sdcard`，只用 `Environment.getExternalStorageDirectory()` 与 `/storage/<vol>`；④ 硬编码 `▸/▾/≡/♪` 与 `paddingLeft/Right` → 改 string 资源（`translatable="false"`）与 `paddingStart/End`，lint 由 57 warning 降到 53、0 error、新增文件 0 告警。
  - Files: app-phone/ui/MediaFolder.java, app-phone/ui/FolderTreeBuilder.java, app-phone/ui/FolderAdapter.java, app-phone/ui/MainActivity.java, res/layout/item_folder.xml, res/layout/item_folder_track.xml, res/layout/activity_main.xml, res/layout-land/activity_main.xml, res/values/strings.xml

- [x] Task 59: 文件夹视图真机验收 + 修复目录行 ▶ 点不动
  - Acceptance: 真机上音乐/视频的目录分组、展开铺平、目录播放、旋转保持、空态均正常；目录行右侧「▶」在任意列表长度下都能点
  - Verify: OPPO PJE110（ColorOS / Android 16）实测。分组：音乐 `MusicFreeLite 2 首`、`MusicLite 1 首`、`Recordings 389 首 · 1 个子目录已自动铺平`、`根目录 1 首`；视频 `全部曲目（146）`、`DCIM 116 首 · 4 个子目录已自动铺平`、`Download 4 首`、`Movies 19 首 · 2 个`、`Pictures 7 首 · 2 个`。展开 DCIM 后 116 首铺平、副标题标 `weibovideo`；点曲目行切歌正常；目录 ▶ 播放：音乐 → `很爱很爱你`、视频 → AXxGg… 并出画面。旋转往返（`user_rotation 0→1→0`）后 `folderMode`、展开状态、播放位置均保持（横屏分栏正常，位置 22.5s→33.9s 连续）。lint 0 error。**修复**：起初目录行 ▶ 完全无响应（`uiautomator` 坐标正确、`clickable=true`、`focusable=false`），用左右对照定位到 ListView 右端约 75dp 是死区——同一曲目行 x=850 可点、x=900 不可点；不可滚动时（音频仅 4 行）按钮正常，可滚动时（DCIM 展开 116 行）失效，判定为快速滚动/滚动条拇指的触摸热区。改为 `applyViewMode()` 里 `setFastScrollEnabled(!folderMode)` 后，116 行可滚动状态下点 ▶ 立即从 12.3s 重播回 0，音频页同步正常
  - Result: 通过。副作用：文件夹视图失去快速滚动（可接受——目录本身即为导航），列表视图保留快速滚动
  - Result（release 复验）: `assembleRelease`（R8 + 资源压缩 + resConfigs zh）成功；arm64 release 包覆盖安装后音乐文件夹视图 `全部曲目（393）`、`MusicFreeLite / MusicLite / Recordings / 根目录` 正常，点 MusicFreeLite ▶ 播放 `很爱很爱你`；视频 `全部曲目（146）`、`DCIM 116 首 · 4 个子目录已自动铺平` 等正常，点 DCIM ▶ 播放 AXxGg… 且画面可见（0:02/0:40），确认 R8 未破坏文件夹视图的任何反射/路径解析
  - Files: app-phone/ui/MainActivity.java, SPEC.md

- [x] Task 60: 视频舞台抽成常驻组件，切全屏/旋转不再重建 Surface
  - Acceptance: 进入/退出全屏与横竖屏旋转时 Activity 不重建、SurfaceView 不销毁重建，画面不黑不断、进度连续；竖屏内联、横屏分栏、全屏三种形态共用同一套控制层；音频页与文件夹视图无回归
  - Verify: 先量化现状（临时打点写应用私有目录，ColorOS 过滤第三方 logcat）：点「全屏」到画面重新绑定 348ms，其中 236ms 完全无输出；拆解为 系统轮转重建 142ms → `setSurface(null)` 87ms（主线程同步）→ `onDestroy→onCreate` 40ms → `setSurface(new)` 37ms；反证：横屏下退出全屏那次未触发重建，日志只有一条 `surface.changed 196x340`，无 destroy/create/seek，位置连续。改后 API 21 模拟器复验（`wm size 720x1280 ↔ 1280x720` 制造方向变化，日志打点）：`onConfigurationChanged land=false/true` 交替出现，**全程无 `onCreate`、无 `surfaceDestroyed`**；竖屏点全屏（`setRequestedOrientation(LANDSCAPE)`）同样只触发 `onConfigurationChanged land=true`；stage 与槽位坐标逐像素吻合（横屏 `stageSlotPanel 0,0-488,567` vs `videoStageHost 780,68-1268,635`，竖屏 `stageSlotInline 0,0-720,405` vs `videoStageHost 0,104-720,509`）；面板模式传输行收敛为 4 键、全屏图标不再被挤出边界；退出全屏后舞台回到面板槽位且仍是同一个 view 实例（`ae1a0f2`）
  - Result: 通过。关键改动：① manifest 加 `configChanges=orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|navigation`；② 删掉 `layout-land/activity_main.xml` 与 `layout-land/view_player_page.xml`，横竖屏共用一套布局，3:2 分栏由 `applySplit()` 按根布局实测宽度运行时计算；③ 新增 `VideoStageHost`（常驻舞台 + `SurfaceHolder.Callback` + `OnGlobalLayoutListener` 槽位跟随 + `INLINE/PANEL/FULL/HIDDEN` 四模式），舞台是根布局最后一个子节点，换位置只改 `LayoutParams`，绝不 remove/add；④ 布局新增两个空槽位 `stageSlotInline`（竖屏 16:9 带）/ `stageSlotPanel`（横屏面板视觉区）；⑤ `MainActivity` 用 `applyChrome()` 一次算清可见性/分栏/舞台模式，横屏播视频时面板正文整块收起（控制权交给画面浮层，避免两套控件）；⑥ `VideoControls.setCompact()` 在窄面板收起上/下一条。清理：删未使用的 `app_player_bg`、`Text.PlayerHint.Small`，`Gravity.LEFT→START`，lint 53 → 32 warning / 0 error
  - 待办: 真机 OPPO PJE110 在验收中途 USB 掉线（`adb devices` 只剩模拟器），portrait→全屏 的真机画面衔接与肉眼观感尚未复核
  - 复验（11-30，API 21 模拟器）: 重新 `assembleDebug` + `install -r` arm64 包，临时推 120s Baseline H.264 长片（避免 3s 样片自动切歌污染曲线）。播放中点全屏前后 `ActivityRecord` 恒为 `34a49fb9`、`SurfaceView` Window 恒为 `2dd86e99`，`dumpsys media_session` 位置 0 → 1009 → 2013 → 3020ms 单调递增、metadata 始终 `long120`；退出全屏到横屏面板，舞台 `[780,93][1268,660]` 与 `stageSlotPanel` 逐像素一致、`playerPanelBody` 收起；`wm size` 切回竖屏后舞台 `[0,129][720,534]` 与 `stageSlotInline` 一致，位置 8069 → 21141ms 连续，两个 hash 全程未变。截图确认全屏传输键完整、横屏面板画面无遮挡；logcat 无 FATAL / ANR / E/MediaPlayer。测试片与 `wm size` / 旋转设置已还原。
  - 踩坑（复验工具）: `dumpsys media_session | grep -m1 state=PlaybackState` 会先命中 telecom 的空 session（position 恒 0），必须按 `package=cn.lovexiaov.lite.player` 分块取 state；`settings put system user_rotation` 在该模拟器上不触发 Activity 配置变化，得用 `wm size 720x1280 ↔ 1280x720` 并留 >1s 稳定期；3s 样片会在测量期间自动切下一条，必须用 >60s 片源。
  - Files: app-phone/ui/VideoStageHost.java, app-phone/ui/VideoControls.java, app-phone/ui/MainActivity.java, res/layout/activity_main.xml, res/layout/view_video_stage.xml, res/layout/view_player_page.xml, AndroidManifest.xml, res/values/colors.xml, res/values/styles.xml, SPEC.md

- [x] Task 61: 修复 Android 4 进度条圆点被截 / 与细轨错位
  - Acceptance: 音乐播放页（44dp 触摸区）与视频控制层（36dp 触摸区）的进度条都是 4dp 细轨 + 14dp 居中白色圆点；进度 0 / 50 / 100 时圆点完整可见、不越界，圆心与轨道两端对齐；拖动/点按改进度仍正常；minSdk 19 可用
  - 调研: `Widget.Holo.SeekBar` 默认 `thumbOffset=16dip`（配系统 32dp thumb），本项目 thumb 只有 14dp、padding 7dp。Android 4 的 `AbsSeekBar` 按 `canvas.translate(paddingLeft - thumbOffset)` 画 thumb，7-16=-9dp → 0% 时圆点左 9dp 被截、100% 右 9dp 被截；API 21 模拟器改前实测：进度 0 时亮像素只有 `x=58..62`（视图左沿 58，14px 圆点仅 5px 可见），圆点中心还在 `y≈448` 而触摸区中心 `y=460`，明显偏上。另 layer-list 轨道被 `AbsSeekBar` 拉伸到触摸区高度（约 26px），与原型 3~4dp 细轨不符，圆点糊在粗带里
  - Verify: 新增 `PlayerSeekBar` 后 API 21 模拟器 `screencap` + Pillow 逐列弦高实测：视频 stageSeek（视图 `[58,442][662,478]`）0% 圆点 `x=59..70`、50% `x=354..365`、100% `x=649..660`，亮柱弦高恒 14px，`y=453..466` 中心 `459.5` ≈ 视图中心 460；音乐 playerSeek（视图 `[20,1089][700,1133]`）0/50/100 圆点 `x=21..32 / 354..365 / 687..698`，`y=1104..1117` 中心 `1110.5` ≈ 视图中心 1111；点按两端与中点后圆点随之移动，进度可读。`assembleDebug` / `lintDebug`（43 warning / 0 error）/ `assembleRelease` 均成功；arm64 release 覆盖安装后 50% 圆点 `x=354..365, y=453..466, 弦高 14`，R8 未影响自绘 View/Drawable
  - Result: 通过。做法：① 样式把 `thumbOffset` 改为 `@dimen/seek_thumb_offset`（= thumb 半径 7dp），不再继承 Holo 的 16dip；② 新增 `PlayerSeekBar`，构造时再次按 thumb 实际宽度归位 offset，并在 `onSizeChanged` 里换成 `DotThumbDrawable`——可见圆点仍是 14dp，但画布高度=控件高度（36/44dp），让系统在 `y=0..h` 定位 thumb 时圆点自然垂直居中；③ 轨道改由 `TrackDrawable` 自绘，固定 4dp 高、垂直居中、按 level 画进度，取代被拉伸的 `seek_track_dark.xml`（已删）；④ 两处布局换成 `PlayerSeekBar`，交互仍走原生 `SeekBar`（`OnSeekBarChangeListener` / `setProgress` 不变）。踩坑：第一版只改了 offset 和轨道，圆点仍贴在触摸区顶部（截图肉眼可见），因为 `AbsSeekBar` 把 thumb 上沿固定在 0 而不是垂直居中——必须同时把 thumb 的画布高度撑到控件高度。另：删除资源后 release 增量构建报 `Unable to locate resourceFile ... seek_track_dark.xml` 并伴随 StackOverflowError，`clean` 后重建即恢复
  - Files: app-phone/ui/PlayerSeekBar.java, res/layout/view_video_stage.xml, res/layout/view_player_page.xml, res/values/styles.xml, res/values/dimens.xml, res/drawable/seek_thumb_dark.xml（保留）, res/drawable/seek_track_dark.xml（删除）, SPEC.md

- [x] Task 62: 修复原型 car-key 动作契约锚点 ERROR
  - Acceptance: `docs/prototype/player-lite.html` 自检 0 ERROR / 0 WARN；car-key-next / car-key-prev / car-key-play-pause 在 manifest 与 DOM 双向对齐；车机键按钮与键盘映射都有可见反馈，Shift+←/→ 快退/快进 10 秒不受影响
  - Verify: `check_prototype.py --json` 从 3 ERROR 变为 PASS（ERROR 0 / WARN 0 / INFO 0），`describe_prototype.py --json` 显示 37 个动作且三条 trigger 均为 `[data-action='car-key-*']`。无头 Chrome 注入点击/按键：点「下一项」标题 晨间练习曲→城市漫游、toast「车机键 → 下一项」，点「上一项」回到晨间练习曲；`Space` 后 mPlayState 从播放中→已暂停；`ArrowRight` 再切到城市漫游；`Shift+ArrowRight` 时间 0:00→0:10 且 toast「车机键 → 快进 10 秒」；390px 视口无横向溢出（`scrollWidth 485 <= innerWidth 500`，车机键行换行高 62px，3 枚按钮都在）
  - Result: 通过。根因是三条 car-key 动作只在 manifest 登记为 `window:keydown ...` 语义，没有 DOM/JS 锚点，双向对齐判定「契约有、实现无」。修复：① 工作台 nav 下新增常驻「车机键模拟」行，三枚真实按钮带 `data-action="car-key-*"`；② manifest 三条 trigger 改为对应 `[data-action='car-key-*']`，does/feedback 写明「键盘与按钮共用动作」；③ 点击分发里 car-key-* 转调既有 `next/prev/play-pause` 按钮并提示，键盘 handler 改为点击 car-key-* 锚点，非 car-key 的 Shift+方向键保留原提示
  - Files: docs/prototype/player-lite.html, SPEC.md, tasks/todo.md

- [x] Task 63: 尺寸按屏幕档位动态化（四档 smallestWidth + 运行时重读）
  - Acceptance: 布局 0 处硬编码 dp、Java 0 处裸 `* density`；尺寸只来自 `res/values*/dimens.xml`；320 / 360 / 411 / 600dp 四档各有正确数值；触摸区 ≥48dp、`seek_thumb_offset` = `seek_thumb_size / 2`；旋转/全屏不重建 Activity 的既有约束不被破坏
  - 方案: 只分 `smallestWidth` 四档（默认紧凑 / `-sw360dp` 基准 / `-sw400dp` / `-sw600dp`），不按像素缩放、不做整体 `setScaleX/Y`。**qualifier 是「≥」语义**：`values-sw320dp` 会连 360dp 一起命中，所以基准表必须落在 `values-sw360dp`，`values/` 反过来当紧凑档。原计划的 `values-h480dp` 被否——`h` 在旋转时会翻、且在限定符优先级上输给 `sw`，横屏矮屏改用"实测高度 + 收敛规则"处理
  - Verify（四台 API 21 arm64 AVD，均实测 `uiautomator bounds` + `screencap` 量像素）:
    - 320dp（480x800@240，density 1.5）: appBar 78px=52dp、tabs 66px=44dp、列表封面 66px=44dp、stageSeek 触摸区 54px=36dp；进度圆点弦高 18px=12dp，轨道 6px=4dp，0% 圆点中心 `x=87` = 轨道起点 78 + offset 9，圆心 `y=343.5` ≈ 轨道中心 344
    - 360dp（720x1280@320，density 2）: appBar 112px=56dp、tabs 96px=48dp、列表封面 96px=48dp；圆点 28px=14dp，0% 圆心 `x=129.5` = 116 + 14
    - 411dp（1080x1920@420，density 2.625）: appBar 147px=56dp、tabs 126px=48dp、列表封面 137px=52dp、stageSeek 105px=40dp；圆点 42px=16dp，0% 圆心 `x=188.5` = 168 + 21，`y` 中心 743.5 ≈ 744
    - 600dp（1200x1920@320）: appBar 128px=64dp、tabs 112px=56dp、列表封面 112px=56dp；圆点 36px=18dp，0% 圆心 `x=165.5` = 148 + 18、100% 圆心 `x=1033.5` = 1052 − 18
    - 600dp 全屏: 根布局 1920x1104、舞台铺满、`stageExit` 112px=56dp（`touch_target` 跟着档位放大）；`ActivityRecord 29f42df` / `SurfaceView 3c1f7b51` 进出全屏全程不变，`media_session` 位置不跳
    - 320dp 播放页: 视觉区 246px=164dp，封面按 `164 − 2×8` 收到 222px=148dp（改前 348px 会压到顶栏与歌名）；横屏紧凑档（800x480）视觉区只剩 4px，封面判定 `available < 72dp` 后整块 GONE，面板只留文字/进度/传输键，不再出现"封面盖住歌名"
  - Result: 通过。① 布局 94 处非零 dp 字面量全部换 `@dimen`，Java 里的 `dp(...)` 私有方法与 `* density` 计算收敛到 `UiDimens`（`px` / `dp` 两个入口）；② 拆出 `values/`（紧凑 109 项全量）、`values-sw360dp`（基准全量）、`values-sw400dp` / `values-sw600dp`（差价覆盖）；③ `MainActivity#applyMetrics()` 以 `smallestWidth*10000 + densityDpi` 为 key，在 `applyChrome()` 开头重设顶栏 / tab / 迷你条 / 面板 padding 并让四个 adapter 重绑，`appliedSplitWidth` 同时失效；④ `density` / `fontScale` 刻意不进 `configChanges`——它们会改全部 sp 文字，重建比手工重设安全；⑤ 封面尺寸改为"上限 + 实测收敛 + 过小收起"。`assembleDebug` / `lintDebug`（32 warning / 0 error，无 unused resource）/ `assembleRelease` 均通过
  - 踩坑: ① `values-sw320dp` 不是"≤320dp"，它把 360dp 手机也一起改成紧凑——四档必须以"默认=最小"排列；② 新建的 arm64 AVD 没有 sdcard 时 `/sdcard` 只读，手工 `mount -t tmpfs /storage/sdcard` 虽可写但 SELinux 标签不对，应用 `lstat` 直接 Permission denied；正解是给 AVD 配 FAT32 镜像（`-sdcard`），vold 才会挂成 `/storage/sdcard`；③ 同一个 sdcard 镜像被两台模拟器同时挂载会让文件凭空消失，必须串行；④ 播放中 `uiautomator dump` 常报 `could not get idle state`，先暂停再 dump；⑤ `wm density` 不在 `configChanges` 里，改它会重建 Activity——正好用来快速切档位做视觉检查
  - Files: app-phone/ui/UiDimens.java（新增）, app-phone/ui/MainActivity.java, app-phone/ui/VideoControls.java, app-phone/ui/VideoStageHost.java, app-phone/ui/TabsBar.java, app-phone/ui/MediaAdapter.java, app-phone/ui/VideoAdapter.java, app-phone/ui/MetaPanel.java, app-phone/ui/SettingsPanel.java, app-phone/ui/LyricsView.java, res/values/dimens.xml, res/values-sw360dp/dimens.xml, res/values-sw400dp/dimens.xml, res/values-sw600dp/dimens.xml, res/layout/*.xml, SPEC.md

- [x] Task 64: 车机模拟器实测媒体键并修复 `MediaPlayer.release()` 主线程 ANR
  - Acceptance: 在 1280x720 横屏车机 AVD（API 21 arm64）上，前台与后台两条通路的方向盘键（NEXT / PREV / PLAY / PAUSE / PLAY_PAUSE / FF / REW）都能改变播放状态与曲目；连续切曲不出现 ANR；全屏切换不重建 Activity
  - Verify:
    - 前台（`dispatchKeyEvent`）: PAUSE → `state=2` 且位置保留 17535ms；PLAY → `state=3` 从 18596ms 续播；NEXT → 稻香（位置回 1971ms）；连按 4 次 NEXT 队列按 稻香→夜曲→车载串烧A→晴天→稻香 循环；PREV → 晴天
    - 快进快退（暂停态精确量）: 12896ms → FF 22896ms（+10000）→ REW 12896ms（−10000）
    - 后台（HOME 后 `MediaSession.Callback` / 静态接收器）: NEXT 稻香→夜曲、PREV 回稻香、PLAY_PAUSE → `state=2`，`mCurrentFocus` 已是 Launcher
    - 压力: 连按 8 次 NEXT，`logcat` 里 `ANR in` 计数 0，进程存活，`state=3` 继续走
    - 视频: 无声 40s 片 `state=3` 位置 2403→6904ms；全屏后 `browsePage`/`playerPage` 全部从层级消失、`root` 铺到 `[0,0][1280,672]`，`ActivityRecord 378a0c06` 进出全屏不变，播完 `state=1`
  - Result: 通过。**发现并修复一个真问题**：切歌时 `playNext → play → releasePlayer → MediaPlayer.release()` 在 mediaserver 卡住时同步等 binder，主线程被拖死，实测弹「PlayerLite 无响应」；ANR trace 的 `Libraries:` 里也只有 10 个系统库，说明 libVLC 当时根本没加载，降级链是空转。修复：`AppExecutor` 增加 `recycle()` 独立单线程（不能复用 IO 线程，否则排队中的 `prepare` 一起被堵），`releasePlayer()` 只摘 `player` 引用、把 `stop()+release()` 交给它；`VlcEngine` 的 `ensureLibVlc()` 失败从静默改为 `Log.w` 带堆栈，避免车机上只剩一句「播放失败」
  - 踩坑: ① 该 AVD 手写 config 克隆而来，缺 `hw.audioInput/audioOutput/ncore` 时冷启后 AudioPolicy 没有挂上输出设备，`AudioTrack` 拿不到 sink，播放位置永远停在 0（表现为「状态 PLAYING 但进度不动」）；补齐配置冷启后才恢复正常。② 该 AVD 的系统镜像没有 MP3 解码器，`MediaPlayer` 对任意 mp3 都报 `error (-38, 0)`；用 128kbps mp3 与 m4a 交叉验证确认是镜像缺解码器而非文件问题。③ `-sdcard` 在未开 `hw.sdCard=yes` 时被直接忽略（日志 `Emulated hardware doesn't support SD Cards`），`/sdcard` 会空且 `vdc volume mount` 报 `no media`；开 `hw.sdCard=yes` 后 vold 才把 FAT32 镜像挂成 `/storage/sdcard`。④ 改 `config.ini` 的硬件项会重置 userdata，sdcard 素材要重新灌。⑤ 播放中 `uiautomator dump` 抓不到 `stageControls`（3 秒自动隐藏），必须用 `input tap` 连点或用已知坐标。⑥ 横屏两栏布局里「音乐浏览浅色、视频浏览深色」是 `applyKindChrome()` 的设计，不是缺陷
  - Files: common/manager/AppExecutor.java, common/manager/PlaybackController.java, common/engine/VlcEngine.java, SPEC.md

- [x] Task 65: 主题统一——音乐与视频共用浅色浏览层，深色只留给沉浸内容区
  - Acceptance: 切音乐/视频 tab 不再整屏翻黑；浏览层（顶栏、主 tab、列表、空态、路径条、设置面板、文件夹行）只有一套浅色语义色；播放页与视频画面仍为深色；强调色只有一个，深底变体不另立主题
  - Verify:
    - `res/values/colors.xml` 收敛为 `shell_bg`/`surface`/`text_*`/`accent*` 与 `stage_*` 两组 token；删除 `app_video_bg`/`app_video_text_dim`/`app_video_playing` 及全部明暗双份常量，22 个 Java/XML 文件引用同步改名
    - 车机 AVD（1280×720 / API 21 arm64）横屏实测：音乐页与视频页在 appbar(300,50)、tab(200,101)、列表空白(300,300) 三处像素均为 `rgb(255,255,255)`；右栏舞台仍为深色；切 tab 后列表文字为深色、当前项蓝色
    - 播放页随机按钮选中后实测区域出现 58 个接近 `#7FB2E5` 的像素，精确色值 `(127,178,229)`，深底强调变体生效
    - 原型改为浅色视频浏览页 + 深色画面舞台；`check_prototype.py --json` = PASS / 0 issue；Chrome 截图确认竖屏视频页与横屏 3:2 分栏配色正确
    - `assembleDebug` / `lintDebug`（0 error、0 unused resource）/ `assembleRelease` 全过
  - Result: 通过。`applyKindChrome()` 不再按 `kindVideo` 切深浅，只切列表可见性与路径文案；`TabsBar` 删除 `setDark` 与两套颜色常量；`FolderAdapter`/`VideoAdapter`/`item_video.xml` 全部改用浏览层语义色；`SettingsPanel` 去掉 `dark` 参数；竖屏视频页的画面槽位（内容区）保留 `stage_bg`，列表行改白色。原型的 `appbar--dark`/`ptabs--dark` 与未使用的 `--video-*` 变量一并清掉
  - 踩坑: ① AVD 的 `user_rotation=0` 才是横屏（宽屏设备的自然方向是 landscape），设成 1 会让截图内容旋转 90°；改回 0 后与改前截图只差状态栏时钟。② 颜色改名脚本只替换了 `R.color.*` / `@color/*` 两种写法，`colors.xml` 里的 `name="..."` 定义要单独重写，否则资源名与引用对不上
  - Files: res/values/colors.xml, res/layout/activity_main.xml, res/layout/item_video.xml, res/drawable/*.xml, ui/MainActivity.java, ui/TabsBar.java, ui/FolderAdapter.java, ui/VideoAdapter.java, ui/SettingsPanel.java, docs/prototype/player-lite.html, SPEC.md

- [x] Task 66: 全屏退出按钮移到右下角并补常驻暗底
  - Acceptance: 全屏态退出入口固定在右下角、与底排控制同高；控制层淡隐后仍清晰可见；标题不再为退出口左缩进；点击退出后 Activity 不重建、播放不中断
  - Verify:
    - 车机 AVD（1280×720 / API 21 arm64）全屏 dump：`stageExit` 由 `top|left` 改为 `bottom|right`，右/下边距取 `stage_control_padding_h/v`；截图放大后图标中心约 `(1235,681)`，完整未贴边
    - 标题 `stageTitle` 左上由原全屏 68dp 让位改回 `stage_title_margin_start`，实测 `[18,14][1208,32]`（sw600dp = 18dp）
    - 播放 4 秒后 `stageControls` 从层级消失、`stageExit` 仍在；浅色测试画面下补充暗底前图标不可见，补充后截图为清晰的深灰圆形底 + 白色四角图标
    - 点击退出口：`ActivityRecord 245dbbc6` 前后不变，`browsePage` 恢复可见；播放 `state=3 position=2902 → 3903 → 5900ms` 连续递增
    - 原型 `.fs-exit` 改 `right/bottom` 并加 `rgba(0,0,0,.6)` 圆底；`check_prototype.py --json` = PASS / 0 ERROR / 0 WARN / 0 INFO；Chrome 截图确认退出口在右下、标题无额外空白
    - `assembleDebug` / `lintDebug`（32 warning、0 error、无 unused resource）/ `assembleRelease` 全过
  - Result: 通过。`stageExit` 保持放在控制层外，只改位置与背景；`VideoControls` 删掉 `titleMarginFullPx` 与全屏分支的标题缩进，`refreshMetrics()` 统一按 `stage_title_margin_start` 刷新；`stage_title_margin_fullscreen` 与 `stage_exit_margin` 四档 dimen 一并删除。新增 `res/drawable/bg_exit_button.xml` 常驻 60% 黑底（按压态用 `stage_press`）
  - 踩坑: ① `bg_press_dark` 默认态全透明，退出口挪到右下后没有顶部 scrim 兜底，白色图标压在浅色画面上直接消失——常驻暗底是必需项，不是装饰。② 自动化里暂停后控制层已经常显，再点画面会把控制层关掉，随后点全屏键只会唤回控制层；暂停后直接点全屏键即可。③ 40s 测试片在第一次退出验证时正好播完（`state=1`），换新一轮从 2.9s 起测才证明进度连续
  - Files: res/layout/view_video_stage.xml, res/drawable/bg_exit_button.xml, res/values*/dimens.xml, ui/VideoControls.java, docs/prototype/player-lite.html, docs/UI-UX-DESIGN.md, SPEC.md

- [x] Task 67: 横屏 UI 优化设计稿（已确认，落地见 Task 68）
  - Acceptance: 设计稿覆盖现状诊断、音乐侧栏、视频主区、全屏控制、规格与依据五个视图；每条优化都能对应现状问题与业界参照；不改动现有实现与已定稿原型
  - Verify: `docs/prototype/player-lite-landscape-v2.html` 的 `check_prototype.py --json` = PASS / 0 ERROR / 0 WARN / 0 INFO；`describe_prototype.py --json` = 5 views / 15 actions / 9 acceptance；Chrome 逐视图截图确认现状 60:40、音乐与视频统一 36:64 且浏览层同为 `#10151D`（像素采样两视图左栏均为 `(16,21,29)`），全屏药丸控制、车机 64dp/24dp 模式与折叠窄轨均可点可读；普通/车机模式下右下退出口与下一首不重叠，控制层淡隐后常驻胶囊与退出口也不重叠
  - Result: 设计稿已交付并按用户反馈修订两处，等待确认后再决定是否落地。现状问题：双播放控制源、右栏层级倒置、视频画面仅 40%、导航区拥挤、五个控制键主次不分。方案：横屏隐藏迷你条，右栏改可折叠 Now Playing 侧栏并精简为三块（顶部状态行 / 曲目块含封面·标题·歌手·一行下一首 / 进度+三键），删除“播放中”标签、格式行、下一首卡片与队列展开；音乐与视频统一 36:64 分栏与深色浏览层（以视频样式为准，切 tab 只换数据与右栏形态）；画面占 64% 并保留常驻进度胶囊；控制键按主次分组；车机模式 64dp 触控 / 24dp 边距 / 24sp 标题。退出口冲突修复：全屏 transport 右侧与淡隐胶囊各留 `--ui-touch + 14dp` 通道，进度条保持通栏。**注意：设计稿的深色浏览层与已落地的「浅浏览 + 深舞台」实现约定相反，确认落地时需一并调整实现，不可只改布局**
  - Files: docs/prototype/player-lite-landscape-v2.html, tasks/todo.md, .workbuddy/memory/2026-12-02.md

- [x] Task 68: 横屏设计稿落地——深色浏览层、36:64 分栏、音乐右栏三块、全屏出口让位
  - Acceptance: 横屏音乐与视频共用 36:64 分栏与深色浏览层（`#10151D`）；横屏不出现迷你条；音乐右栏只有「顶部状态行 / 曲目块（封面+标题+歌手+一行下一首）/ 进度+三键」；随机、循环、歌曲信息进「更多」菜单；视频横屏右栏画面全高；全屏控制条完整，右下退出口与「下一集」不重叠，控制层淡隐后保留左下常驻进度胶囊；竖屏在深色 token 下无对比度问题
  - Verify（CarApi19 AVD，1280×720 / API 21 / density 160）:
    - 分栏：`browsePage [0,25][461,672]`、`playerPage [461,25][1280,672]` → 36% : 64%
    - 深色：列表/顶栏/路径条/设置面板全部走 `surface #10151D`，文字 `#F2F2F7`；tab 选中白字+白指示条
    - 音乐右栏：顶部「∨ 正在播放 ⋯」、封面 + 晴天/周杰伦·流行精选/下一首·稻香、进度、三键居中；无「播放中」标签、无格式行、无迷你条
    - 视频：右栏画面从 `y=25` 铺到底，`playerTopBar` 与 `playerPanelBody` 均 GONE；淡隐后 `stageChip [479,606][712,662]` 常驻
    - 全屏：`stageTransport [18,606][1262,662]` 完整 56px 高，`stageNext [680,606][736,662]` 与 `stageExit [1206,606][1262,662]` 相距 470px；退出后 `browsePage` 恢复 461px 宽
    - 竖屏（720×1280）：浏览页/播放页深色可读，播放页为「顶部行 + 封面 + 标题/歌手/下一首 + 进度 + 三键」
    - `assembleDebug` / `lintDebug`（34 warning / **0 error**、无 unused resource）/ `assembleRelease`（R8 + 资源压缩）全过
  - Result: 通过。`colors.xml` 浏览层 token 由浅转深并新增 `surface_2`；`applySplit()` 60:40 → 36:64；`updateMiniBar()` 横屏恒隐藏；`view_player_page.xml` 删除 `playerState`（改为异常才显示）、`playerMetaRow`、`btnShuffle/btnRepeat`，新增 `playerNext` 与 `btnPlayerMore`；`showPlayerMoreMenu()` 用深色 `ContextThemeWrapper` 承载随机/循环/歌曲信息；`VideoControls` 新增 `stageChip` 常驻胶囊与 `setFullscreen` 的传输行让位；`VideoStageHost` 全屏取窗口可见区域高度
  - 踩坑: ① 全屏时根布局 `getHeight()` 含被导航栏覆盖的 48px，舞台按 720 铺、可见只有 672，底部控制条被裁成 18px；正解是 `getWindowVisibleDisplayFrame` 取可见高度，并且**不要**加 `LAYOUT_HIDE_NAVIGATION`（4.4 车机/模拟器收不掉导航栏，加了反而让布局高度与可见高度分叉）。② 系统 `PopupMenu` 继承 `Theme.Holo.Light`，落在深色界面上白底白字，必须 `ContextThemeWrapper` 包一层深色主题并给 `popupBackground`。③ 播放中 `uiautomator dump` 常超时，先 `keyevent 127` 暂停再 dump；视频行的可点区域从 `y=149` 开始，点 145 会落到路径条上。④ 宽屏 AVD 的 `user_rotation=1` 是竖屏但截图画布仍横着，验证前要用 PIL `rotate(90)`。
  - Files: app-phone/res/values/colors.xml, res/values*/dimens.xml, res/values/strings.xml, res/values/styles.xml, res/layout/view_player_page.xml, res/layout/view_video_stage.xml, res/drawable/progress_chip.xml, res/drawable/bg_popup_dark.xml, res/drawable/bg_press_light.xml, ui/MainActivity.java, ui/VideoControls.java, ui/VideoStageHost.java, ui/TabsBar.java, SPEC.md

- [x] Task 69: 修「切视频时闪屏」——占位封面收进画面盒 + 同队列不再拆队列
  - Acceptance: 在视频列表里切换条目时，右侧面板不出现「整块面板变成占位图」、不弹出控制层、不出现「未选择视频」空态；占位图（准备中）只占画面矩形；从音频切到视频仍会亮一次控制层；正常播放/暂停/换队列不受影响
  - Verify（CarApi19 AVD，1280×720 / API 21 / density 160）:
    - 修复前连拍：切条目瞬间 `x=1000` 列非黑范围 **26..670**（整块面板 647px 全是占位图）、控制条弹出（含「正在准备播放…」徽标与整排传输键）；logcat 里每次点条目都能看到 `setOverlayEnabled(false)` → `(true) entering=true`，来源是 `setPlaylist → notifyState(IDLE)`
    - 修复后连拍：`x=1000` 列非黑范围恒定 **118..578**，与 `videoBox` 完全一致；9 帧左栏亮度全为 22.3（无整屏闪白/闪黑）；控制条不再弹出，左下常驻胶囊保持显示
    - 首次播放视频（音频→视频）时仍 `entering=true` 亮一次控制层；音频条目仍正常播放（`state=3`）、舞台隐藏、封面正常
    - 面板几何：`videoBox [461,118][1280,579]`、`stageSlotPanel [461,25][1280,672]`——占位图不再覆盖上下 93px 的黑边区
    - `assembleDebug` / `lintDebug`（34 warning、0 error）/ `assembleRelease`（R8 + 资源压缩，40.8 MB universal）全过
  - Result: 通过。根因两条：① `stageArt` 挂在舞台根节点上（`match_parent`），切视频时占位图铺满整个面板，连视频永远不会用到的上下黑边一起变色，看起来就是"整块闪一下"——移进 `videoBox` 后与画面同矩形；② `playItem()` 每次点击都无条件 `controller.setPlaylist(list)`，而 `setPlaylist` 内部是 `stopInternal + currentIndex=-1 + notifyTrack(null) + notifyState(IDLE)`，于是舞台先回到空态（占位图换成「未选择视频」、控制层被 `setOverlayEnabled(false)` 关掉）再立刻重建，一关一开就是第二下闪——改为 `queuedList != list` 时才重建队列，同队列换条目只 `playIndex(index)`；`playFolderTrack` 同样处理。附带：`VideoControls#setOverlayEnabled` 改为幂等（只在 false→true 时亮相一次），`onState(PREPARING)` 不再强制拉出控制层
  - 踩坑: ① `onState` 末尾的 `else { setControlsVisible(true) }` 会把 PREPARING 也一并弹出来，只删分支里那行没用，必须把 PREPARING 从 else 链里排除；② 定位这类"闪一下"不能靠 `screenrecord`——本机 AVD 镜像没有编码器（`Unable to get encoder err=-38`），只能 `adb shell` 里串行 `screencap` 连拍（约 300ms 一帧）再逐帧量像素；③ 判断"占位图铺了多大"用固定列扫非黑区间比看图可靠（26..670 vs 118..578 一眼就能对上 `videoBox`）；④ 控制层到底谁弹出来的，靠临时 `Log.w(tag, msg, new Throwable())` 打调用栈，比读代码猜快得多（日志验完已删）
  - Files: app-phone/res/layout/view_video_stage.xml, app-phone/ui/VideoControls.java, app-phone/ui/MainActivity.java, SPEC.md

- [x] Task 70: 修「切视频闪好几下」——降级链静默重试 + 换条停帧 + 首帧门控
  - Acceptance: 点一次列表条目，界面只收到一次换曲通知；从旧画面到新画面的过程中不出现灰色占位闪现、不出现黑帧；需要走 `content:// → 文件路径 → libVLC` 三跳的文件同样只看到一次切换；首次播放（无上一帧可停）、从音频切到视频、Surface 重建时仍用占位封面兜底；竖屏内联 / 横屏面板 / 全屏行为一致
  - Verify（CarApi19 AVD，1280×720 / API 21 / density 160）:
    - 修复前事件序列（一次点击，200ms 内）：`bindItem(null)+IDLE`（换队列广播空态）→ 读法① `bindItem+PREPARING+art VISIBLE`→`PLAYING+art GONE` → 读法② 同样一遍 → 读法③ 同样一遍 = ****4 次视觉翻转****
    - 修复后：`bindItem ×1 → PREPARING ×1 → PLAYING ×3（静默重试，不再广播换曲）→ onFirstFrame ×1`，总耗时 71–121ms
    - 连拍像素（crop 画面盒 600..1100 × 200..450）：
      - 绿→蓝：`绿 → 蓝`，无中间态、无黑帧（max(R,G,B) < 12 的帧数 = 0）
      - 蓝→彩条（走三跳降级链）：`蓝×3 帧 → 彩条`，蓝帧原地停住，**无灰占位、无黑帧**
      - 音乐→视频（Surface 新建）：`灰占位 → 蓝`，无黑帧
      - 进全屏：全帧恒为蓝，无黑帧
    - 竖屏（720×1280）内联舞台：`bindItem → PREPARING → PLAYING → onFirstFrame`，画面正常
    - `assembleDebug` / `lintDebug`（34 warning、0 error）/ `assembleRelease`（R8 + 资源压缩，40.8 MB universal）全过
  - Result: 通过。根因是「一次点击里塞了四次界面翻转」：① `playItem` 换队列时 `setPlaylist` 先广播 `notifyTrack(null)+IDLE`；②③④ 降级链每换一种读法都重新 `notifyTrack + notifyState(PREPARING)`。改法三条：`setPlaylist(list, false)` 静默版供「换完就播」的场景用；`play(index, source, retry)` 让内部重试只同步 `state` 不广播；占位图的收放改由「首帧上屏」驱动（`MEDIA_INFO_VIDEO_RENDERING_START` / libVLC `Event.Vout`，1.2s + 进度前进的兜底），并在视频换视频时直接停住上一帧、根本不铺占位
  - 踩坑: ① `onState(PLAYING)` 收占位是错的——`start()` 返回时首帧往往还没渲染，早收一帧就是一次黑屏；② 只用「停帧」不够稳：Surface 被系统重建（切 tab 回视频、进出播放页）后里面那帧就没了，必须由 `surfaceCreated` 把占位补回来；③ 判断「画面有没有跳」不能只看亮度——占位图与彩条视频的亮度可能接近，要按 RGB 分别取值 + 帧间差分；④ 模拟器上 `screenrecord` 没有编码器（`err=-38`），只能 `adb shell` 内串行 `screencap`（约 250ms 一帧）连拍
  - Files: common/manager/PlaybackController.java, common/engine/VlcEngine.java, app-phone/ui/VideoControls.java, app-phone/ui/VideoStageHost.java, app-phone/ui/MainActivity.java, SPEC.md

- [x] Task 71: release keystore 接入 GitHub（Actions secrets + 签名发布流水线）
  - Acceptance: 仓库内不出现证书与口令；本地 `assembleRelease` 行为不变（仍 debug 签名可覆盖安装）；CI 上用正式证书签出 release 包并可用 `apksigner verify` 验到既定指纹；推 `v*` 标签自动产出 GitHub Release 并挂 universal 包
  - Verify（GitHub Actions，ubuntu-latest + JDK 17）:
    - `signingReport` 本地复核：`Variant: release → Store: /Users/marco/.android/debug.keystore, Alias: androiddebugkey`，未配 properties 时兜底逻辑生效
    - 手动 dispatch（run 46922705065）绿：1m56s，`校验签名证书` 输出 `V2 Signer: certificate SHA-256 digest: 9c388f10d5cf491427f8221e35b38e5df9e8392d741d48ac820567efa4cbde6b`，与 keystore 一致；产物 `playerlite-release` 77 MB（3 个 APK）
    - 升级 Action 版本后重跑（run 46923261968）绿：1m0s，无 Node 20 / setup-java v4 弃用告警
    - 标签路径实测（临时标签 `v0.0.0-ci-test`）：`发布到 GitHub Release` 步骤执行成功，Release 挂 `app-phone-universal-release.apk`（38 MB）；验完已 `gh release delete --cleanup-tag` 删除，远端只剩 `v1.0.0`
  - Result: 通过。`app-phone/build.gradle` 的签名配置改为三档解析（环境变量 → `keystore.properties` → debug 兜底），四项齐全才命中；`.github/workflows/release.yml` 负责还原 keystore、构建、校验指纹、上传产物、按标签发 Release；`.gitignore` 排除 `keystore.properties` 与证书文件。四个 secrets 已写入仓库：`KEYSTORE_BASE64` / `KEYSTORE_PASSWORD` / `KEY_ALIAS` / `KEY_PASSWORD`
  - 踩坑: ① `gh secret set` 传 2.7KB 的 base64 要用 stdin（`base64 -i x.jks | tr -d '\n' | gh secret set ...`），命令行参数容易踩上限；② `workflow_dispatch` 能跑不代表标签路径能跑——`发布到 GitHub Release` 步骤有 `if: startsWith(github.ref, 'refs/tags/')`，必须真打一个标签才会执行，用临时标签验证后清理掉最稳；③ `gh release create` 对已存在的 release 会失败，重复推送同一标签时要先 `gh release view` 判断再 `upload --clobber`；④ Actions 的 `actions/*@v4` 已被强制跑在 Node 24 上并告警，升级到 checkout@v7 / setup-java@v6 / upload-artifact@v7 / cache@v6 后告警消失
  - Files: app-phone/build.gradle, .github/workflows/release.yml, .gitignore, SPEC.md

- [x] Task 72: 补 README，并把 v1.0.0 重新打到含 CI 的提交上发布
  - Acceptance: 仓库根有 README，开篇即说明 Android 4.4（API 19）支持并以具体取舍支撑（不是「调低 compileSdk」式的说法）；v1.0.0 指向含 CI 与 README 的最新提交，Release 上挂签名产物
  - Verify:
    - README 结构性核验：目标机型与 minSdk 由来 → 六条 4.4 相关取舍对照表 → 播放/画面/旋转/布局/元信息/车机/主题七块特点 → 构建与产物体积 → 项目结构 → 已知边界 → 第三方
    - `gh api repos/.../readme` 返回 `README.md 8489 字节`，GitHub 已识别
    - 重打标签：`git push origin :refs/tags/v1.0.0` → 本地删除 → 在 `bc67c66` 重建 annotated tag → 推送；`git ls-remote` 显示 `refs/tags/v1.0.0^{}` = `bc67c666…`
    - 发布流水线（run 46924344277）绿：1m2s，`发布到 GitHub Release` 执行；`gh release view v1.0.0` 显示 `draft=false pre=false`、资产 `app-phone-universal-release.apk` 38 MB
    - 仓库 topics 补齐：android / android-4-4 / java / libvlc / music-player / video-player / offline
  - Result: 通过。README 以「为什么它在 4.4 上还能用」为骨架，逐条对上项目里真实存在的实现选择（零 AndroidX、`ToggleSwitch`/`PlayerSeekBar` 自绘、三级降级链、API 守卫、API 19 静态媒体键接收器、传统 mipmap），避免写成泛泛的功能清单
  - Files: README.md, tasks/todo.md

- [x] Task 73: Release 补上 ABI 拆分包
  - Acceptance: `v*` 标签发布时 Release 上同时有 arm64-v8a / armeabi-v7a / universal 三个包，且三个包的签名都经过校验；缺包直接失败而不是静默少发
  - Verify:
    - 根因确认：CI 日志 `With the provided path, there will be 3 files uploaded`——三个包一直有构建、也在 Actions 产物（77 MB）里，只是发布步骤写死 `ls *universal-release*.apk | head -1`
    - 改后重打 `v1.0.0`（run 46926434110，56s 绿）：`待上传` 列出 3 个包；`校验签名证书` 逐个校验三个包并输出「全部包的签名证书与 release keystore 一致」
    - `gh release view v1.0.0`：`app-phone-arm64-v8a-release.apk 20 MB`、`app-phone-armeabi-v7a-release.apk 19 MB`、`app-phone-universal-release.apk 38 MB`
  - Result: 通过。发布步骤改为 `shopt -s nullglob; APKS=(*-release.apk)`，数组长度不等于 3 就 `::error::` 退出，避免将来拆分包配置被改后静默只发一个；已有 release 时走 `gh release upload --clobber`（本次正好验证了该分支）
  - 踩坑: 只验 universal 的指纹不够——拆分包各自独立签名，跳过校验就可能发出 debug 签名的包；`ls | head -1` 这种取一个的写法在多产物场景下会掩盖漏发
  - Files: .github/workflows/release.yml, README.md

- [x] Task 74: 修复 Release 停在草稿态导致「看不到 release 包」
  - Acceptance: 仓库 Releases 页面能直接看到 v1.0.0 与三个 APK；发布步骤自身保证不再产生草稿态残留
  - Verify:
    - 现象定位：`gh release view v1.0.0 --json isDraft` 返回 `true`。草稿 release 不出现在仓库 Releases 列表，只有有写权限的人在后台可见，表现为「没看到包」
    - 资产其实早就在（`gh release view` 已列出 20/19/38 MB 三个包，URL 形如 `releases/download/untagged-b1b42b4e…`，`untagged-` 前缀即草稿态特征）
    - `gh release edit v1.0.0 --draft=false` 后 `isDraft=false`，资产 URL 变为 `releases/download/v1.0.0/…`
    - workflow 追责：`git log -S"--draft"` 无命中，草稿来自更早的手动验证；后续运行走 `gh release upload --clobber` 分支只换资产、不动发布状态，所以一直卡着
    - 改后重打 `v1.0.0`（run 46927717534，1m10s 绿）：`发布到 GitHub Release` 末尾新增 `gh release edit --draft=false`，日志输出「已发布：…/releases/tag/v1.0.0」；`isDraft=false`、三包齐全、签名校验仍为「全部包的签名证书与 release keystore 一致」
    - 发布说明从 `--generate-notes` 的单行 Full Changelog（首个 tag 没有前序可比）改为手写正文，`body` 长度 1709 字符
  - Result: 通过。顺手补了两处「用户找不到东西」的根因：Release 正文只有一行 changelog、README 没有直接下载链接
  - 踩坑: `gh release upload --clobber` 不是幂等的发布动作——它只替换资产，草稿仍是草稿；发布类脚本收尾必须显式置 `--draft=false`，不能依赖「上一次已经发过」
  - Files: .github/workflows/release.yml, README.md, tasks/todo.md

- [x] Task 75: 仓库转公开，补 MIT 许可
  - Acceptance: 未登录状态可访问仓库页、Releases 页与 APK 下载；仓库有明确许可证
  - Verify:
    - 公开前扫描：`git ls-files` 与 `git log --diff-filter=A` 均无 keystore / `.jks` / `local.properties` / `.env` / `secret`；明文口令扫描只命中 `${{ secrets.* }}` 引用（值不随代码公开）
    - 邮箱、`/Users/xxx` 绝对路径、内网 IP 扫描：仅 `tasks/todo.md` 一处历史路径，无凭据
    - `gh repo edit --visibility public` 后 `gh api` 返回 `visibility=PUBLIC`
    - 匿名访问（`env -u GITHUB_TOKEN curl`）：仓库页 200、Release 页 200、Release API 返回 `draft=false` 且三个资产齐全
    - 匿名下载 APK：`curl -r 0-1023` 返回 206、`xxd` 首 4 字节 `504b 0304`（PK 头），确认是真实可下载的 APK
    - 补 `LICENSE`（MIT，2026 lovexiaov）+ README「许可」小节后，`gh api repos/... --jq .license.spdx_id` 返回 `MIT`；raw 匿名可读（README 9541 B）
  - Result: 通过。公开前先做凭据扫描再改可见性——可见性变更不可逆，提交历史里的东西一旦公开就收不回
  - Files: LICENSE, README.md, tasks/todo.md

- [x] Task 76: 补全 GitHub 社区模板与仓库配置
  - Acceptance: 仓库有 issue 表单、PR 模板、贡献指南、安全策略、行为准则、CHANGELOG、dependabot 与 .gitattributes；GitHub 社区健康度达 100%；所有 YAML 通过语法与 schema 校验
  - Verify:
    - 新增 10 个文件：`.github/ISSUE_TEMPLATE/{bug_report.yml,feature_request.yml,config.yml}`、`PULL_REQUEST_TEMPLATE.md`、`CONTRIBUTING.md`、`SECURITY.md`、`CODE_OF_CONDUCT.md`、`dependabot.yml`、根目录 `CHANGELOG.md`、`.gitattributes`
    - `python3 yaml.safe_load` 五个 YAML 全通过；`release.yml` 的 `on:` 被解析成 `True` 属 YAML 1.1 正常行为，不影响 Actions
    - 按 issue forms 规则逐项校验：元素类型白名单、id 唯一且匹配 `^[A-Za-z0-9_-]+$`、label/options/validations 合法性、元素数 ≤30——两个表单 PASS（bug 11 元素 / 必填 7 项；feature 6 元素 / 必填 4 项）
    - `.gitattributes` 提交后 `git diff --cached --stat` 显示仅新增 10 文件、无既有文件被换行符改写，证明原仓库文件本就是 LF
    - `gh api .../community/profile` 返回 `health_percentage: 100`，识别到 code_of_conduct / contributing / license(MIT) / pull_request_template / readme
    - 开启私密漏洞报告：`PUT /private-vulnerability-reporting` 后查询返回 `{"enabled":true}`；补建 `ci` / `dependencies` 两个 label（dependabot 与 PR 模板引用）
    - `issue_template` 字段返回 null——该 API 字段只识别旧的单文件 `.github/ISSUE_TEMPLATE.md`，不认多模板目录，不是配置错误；`/issues/new/choose` 匿名访问需登录，无法直接截图验证
  - Result: 通过。模板不是占位符：bug 表单强制填设备型号 / Android 版本 / 设备类型 / 安装包 ABI / 问题区域，并额外要求填「是否只在特定文件复现」（解码兼容问题几乎都与片源相关）；SECURITY 以「不申请 INTERNET 权限」这一可核验事实界定边界，并给出证书指纹校验方法
  - 踩坑: dependabot 对 gradle 会尝试升 AGP 8 / Gradle 8，而这两者要求更高 JDK 且不再支持本项目用到的配置，必须在 `ignore` 里锁住 `version-update:semver-major`
  - Files: .github/**, CHANGELOG.md, .gitattributes, README.md

- [x] Task 77: README「参与」小节做实并移位
  - Acceptance: 「参与」作为 README 最后一节，内容能指导他人实际提 issue / 提 PR，而不只是四个链接
  - Verify:
    - 该小节在 Task 76 已存在（位于「许可」之前），本轮是内容增强 + 移到末尾；`grep -nE '^#{2,3} '` 确认末节为 `## 参与`（报问题 / 改代码 / 其他三组）
    - 相对链接校验：7 个本地链接全部命中实际文件，无失效
    - 远端核验：`gh api .../contents/README.md | base64 -d | tail` 显示末尾为「### 其他」三组（`raw.githubusercontent.com` 当前网络不通，curl 报 HTTP2 framing / empty reply，改用 API 通道验证）
  - Result: 通过。内容补上「为什么这些字段决定能不能定位」——片源编码格式、出现频率；以及「验证方式要可复现证据」，对应本项目「点了有反应漏掉看不见但点得到」的教训
  - Files: README.md

- [x] Task 78: Android 4.4 低资源设备性能与资源占用优化
  - Acceptance: 不牺牲功能、不破坏 UI 契约的前提下，消除每帧/每次滚动/每次状态通知上的重复分配与同步调用；构建与回归全绿
  - 审计方式: 四路并行只读审计（内存与缓存链路 / 主线程与线程模型 / 绘制与布局层级 / 资源包体与启动），再逐条读源码核实。结论：位图采样、LruCache 按字节计数、负缓存 TTL、ViewHolder、切歌 generation 作废、Surface 常驻等已有设计写得好，不重复改
  - 改动（12 项）:
    - `LyricsView`: 文本省略结果与宽度按「歌词实例 + 宽度 + inset + 字号 + 模式」缓存，滚动逼近不再每帧 2×可见行数次 JNI 测量；inset 不再每行查资源表
    - `MotifDrawable`: clip/stroke/ring 三条 Path 只在 bounds 变化时重建
    - `MainActivity.updatePlayIcons`: 8 枚图标按实例缓存 + playing 去重（原本一次状态通知里调用三次、每次 new 4~6 个 Drawable）
    - `VideoControls.updatePlayIcon`: PLAY/PAUSE 两枚缓存
    - `CarMediaSession.update`: metaKey 用 StringBuilder 字段复用，省掉每 500ms 的 6 段拼接
    - `MainActivity.onProgressChanged`: 时间文本格式化 3→1 次；总时长不变不 setText；新增 `updateCarSession(int,int)` 复用已取到的 position/duration，省两次同步 binder
    - `VideoControls`: 首帧兜底轮询上限 30 次（12s）；hideBadge / fadeOut Runnable 提为字段
    - `MainActivity.onDestroy`: 移除匿名全局布局监听；`controller.clearListener(this)` 无条件调用（新增条件摘除 API，避免旧页面误清新页面）
    - `PlaybackController`: 三处 ERROR 从 `setState + 手动 onStateChanged` 改成一次 `notifyState`，修掉重复 Toast 与重复 UI 刷新
    - `MediaScanner.deliverResult`: 去掉两份全量 ArrayList 复制，改 `unmodifiableList` 包装
    - `LyricsLoader.readBytes`: ByteArrayOutputStream 按文件实际长度预分配
    - `MediaItem`: 时长文本与分辨率标签按需缓存；三个 Adapter 改读缓存
  - Verify:
    - 构建：`assembleDebug` / `assembleRelease` / `lintVitalRelease` / `lintDebug` 全绿
    - 包体：release arm64-v8a 从 21,019,299 → 21,020,142 字节（+843 B）；debug 包 +142KB 属未压缩 dex 差异，不进发布产物
    - 冷启动：优化前 5 次 TotalTime 631/439/637/865/586ms，优化后 628/680/533/654/854ms，均值基本持平——本轮改的是滚动与状态更新开销，不是启动路径
    - 像素对比：列表左栏差异 811/297,620 像素（0.27%，仅顶部计数文本区域）；播放页右栏上半（排除动态进度区）差异 2 像素
    - 功能回归：注入同名 `.lrc` 后长行省略号与高亮正常；暂停/播放图标正确；`dumpsys media_session` 显示 state=2、position=15630、metadata=晴天/周杰伦；视频切 green→blue 连拍 6 帧 RGB 全为 (0,0,255)，无黑帧
    - 失效路径：旋转与 `wm size 720x1280` 变更宽度后布局与歌词均正常；`LyricsView` 缓存键含 inset，覆盖 sw 档位变化但 Activity 不重建的情况
  - Result: 通过。效果是「稳态运行时少分配」而非启动更快，已在 SPEC.md 写清约束与刻意不做的项
  - 刻意不做（收益不抵风险）: inBitmap 复用 / 封面缓存调参 / setDataSource 与 VLC native 移 IO / 扫描分页 / HRTF assets 排除（AGP 7.4 对 AAR assets 无效）/ 降低标签 4MB 上限 / ViewStub 化 include（破坏 Surface 常驻契约）
  - Files: LyricsView.java, MotifDrawable.java, MainActivity.java, VideoControls.java, CarMediaSession.java, PlaybackController.java, MediaScanner.java, LyricsLoader.java, MediaItem.java, MediaAdapter.java, VideoAdapter.java, FolderAdapter.java, SPEC.md
