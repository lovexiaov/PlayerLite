# Spec: PlayerLite 本地音乐与视频播放器

## Objective

在空白的 `PlayerLite` 目录中实现一个可直接编译安装、兼容 Android 4.4（API 19）的本地媒体播放器。用户打开应用后即可看到本机已索引的音乐与视频，点击任意条目开始播放，并可暂停/继续、切上一条/下一条、拖动进度、获得明确的播放状态反馈。界面保持单 Activity、极简、横竖屏自适应。

成功标准：

- 冷启动不请求网络，不依赖账号、后端或在线服务；唯一的第三方运行时依赖是软解引擎 libVLC（见「解码策略」）。
- 本地音频/视频通过 `MediaStore` 只读扫描，列表展示标题、副标题与时长。
- 点击列表项播放；播放/暂停、上一条/下一条、进度拖动可用。
- 视频在应用内 `SurfaceView` 播放；旋转、进出全屏**不重建 Activity、不重建 Surface**，画面连续（只做尺寸变化），进度不丢。
- 权限被拒绝、空库、播放失败均有可见反馈，不崩溃。
- 界面与已定稿的 `docs/prototype/player-lite.html`（V2）一致，见下方「UI 规格」；不以“工程化面板”形态交付。
- 文件夹视图已落地（设计稿 `docs/prototype/folder-browse.html`，v1）：主 tab 仍是「音乐 / 视频」两个集合，顶栏「列表 / 文件夹」切换浏览方式。文件夹视图里，扫描结果按**文件父目录的公共祖先**求 anchor，取其下第一段相对路径作为「一级目录」，其余段只作为曲目来源；展开一级目录就直接铺平显示它和它所有子目录的曲目（不生成子目录行），副标题标出来源子目录；目录行左侧箭头只做展开/折叠，右侧「▶」把该目录（含铺平子目录）设为队列并播放，音频与视频各自成队不混排；顶部「全部曲目（N）」是整个集合的平铺队列。展开状态随 `onSaveInstanceState` 保存，旋转重建后恢复。已知边界：① 直接放在存储根（如 `/storage/emulated/0/Music`）下的文件会归入「根目录」；② 文件夹视图**关闭快速滚动**——ColorOS 的快速滚动拇指触摸热区会覆盖行右端约 75dp，目录行的「▶」会完全点不动（详见「交互规则」）。

## Capability Map

| Module id | Responsibility | Depends on |
| --- | --- | --- |
| media-scan | 从 MediaStore 读取音频/视频元数据，按时间倒序输出不可变列表 | — |
| metadata | 解析歌曲标签与技术参数：ID3v2.2/2.3/2.4、ID3v1、FLAC、Ogg、MP4；只解析当前播放的那首 | media-scan |
| lyrics | 解析同级目录 `.lrc` 时间轴，回退内嵌歌词；只加载当前播放的那首 | media-scan |
| playback | 管理单队列、播放状态、进度、焦点与错误恢复；系统 MediaPlayer 优先，libVLC 兜底软解 | media-scan |
| artwork | 读取音频内嵌封面与视频首帧缩略图，带位图缓存、负缓存冷却与「显示封面」开关 | media-scan |
| car-keys | 把车机/方向盘/线控的物理媒体键映射到当前队列的上一项/下一项/播放暂停/快进快退；同步 MediaSession 元数据与播放状态 | playback, artwork |
| folder-browse | 把扫描结果按一级目录分组（公共祖先求 anchor）并递归铺平子目录，提供「展开/折叠」与「按目录播放」两套队列范围 | media-scan, playback |
| browse-ui | 单 Activity 极简界面、列表、文件夹视图、播放面板、横竖屏与状态反馈 | media-scan, playback, artwork, metadata, lyrics, car-keys, folder-browse |

构建顺序：media-scan → playback → artwork → metadata → lyrics → car-keys → browse-ui。模块共用一个 `common` 库模块与一个 `app-phone` 应用模块，不设循环依赖；UI 只通过 `MediaScanner`、`PlaybackController`、`ArtworkLoader`、`SongMetaStore`、`LyricsLoader`、`CarMediaKeys`、`CarMediaSession` 与 `Settings` 的公开接口访问下层。

**元信息与歌词的边界**：两者都只作用于「当前播放的那一首」，不对整库做文件 IO。`SongMetaStore` 与 `LyricsLoader` 各自持有独立守护线程与 LRU 缓存，切歌时旧结果按「类型 + id」键作废，防止串歌。

**车机按键的边界**：`CarMediaKeys` 只做「按键 → 播放动作」的翻译，不持有队列、不直接操作 MediaPlayer；上一项/下一项复用 `PlaybackController.playPrev/playNext`，因此音乐切歌与视频切集天然一致。

## Tech Stack

- Language: Java 8
- Build: Gradle 7.5.1 + Android Gradle Plugin 7.4.2（与 MusicLite 现有缓存一致）
- compileSdk: 33，minSdk: 19，targetSdk: 33
- UI: Android Framework View 系统 + `ListView` + ViewHolder 复用（框架内置，不引入 AndroidX/支持库）
- Player: `android.media.MediaPlayer` + `SurfaceView` 为主；`org.videolan.libvlc:libvlc-all:3.6.5` 作软解兜底（LGPLv2.1，`minSdk 17`）
- Dependencies: AGP 构建插件 + libVLC（传递依赖被 `transitive = false` 短路，不引入 AndroidX / Kotlin）
- Packaging: `splits.abi` 按 `armeabi-v7a` / `arm64-v8a` 各打一个包，另留一份 universal 包；
  各包 versionCode 相同，保证全量包与拆分包可互相 `-r` 覆盖安装。release 构建开启 R8 + 资源压缩 +
  `resConfigs 'zh'`。签名凭据按「环境变量 `PLAYERLITE_KEYSTORE_*` → 根目录 `keystore.properties` →
  本机 debug keystore」顺序解析：本地什么都不配时沿用 debug 签名（V1+V2，minSdk 19 可装），与已装的
  debug 包同签名可 `-r` 覆盖；CI 走 Actions secrets 注入正式证书。
  libVLC AAR 里 arm64 的 `libc++_shared.so` 带 debug_info，用 `llvm-strip --strip-unneeded` 后的版本
  在 `app-phone/src/main/jniLibs` 中覆盖，升级 libVLC 时需重新生成

**API 19 约束**：不使用 Compose、AndroidX、Material Components、自适应图标、运行时权限兼容库、Notification Channel、`AudioFocusRequest` 等 API 21+ 能力；`MediaSession` 是唯一例外，但只在 `SDK_INT >= 21` 守卫内创建，API 19/20 走静态媒体键接收器。所有高版本 API 必须在 `Build.VERSION.SDK_INT` 守卫后调用。Manifest 可声明 API 33 的媒体权限常量，但仅在高版本分支请求，API 19 完全走「安装时权限 + 无运行时申请」路径。主题继承 `Theme.Holo.Light.NoActionBar`，保证 4.4 原生可用。

## Commands

```bash
# 首次构建 / 常规构建
./gradlew assembleDebug

# 全量重建
./gradlew clean assembleDebug

# 安装到已连接设备
./gradlew installDebug

# release 包（R8 混淆 + 资源压缩；签名按下面的凭据顺序解析）
./gradlew assembleRelease

# 输出 APK（按 ABI 拆包）
app-phone/build/outputs/apk/debug/app-phone-arm64-v8a-debug.apk     # 23 MB
app-phone/build/outputs/apk/debug/app-phone-armeabi-v7a-debug.apk   # 20 MB
app-phone/build/outputs/apk/debug/app-phone-universal-debug.apk     # 43 MB，两个 ABI 都在
app-phone/build/outputs/apk/release/app-phone-arm64-v8a-release.apk # 20 MB
app-phone/build/outputs/apk/release/app-phone-armeabi-v7a-release.apk # 19 MB
app-phone/build/outputs/apk/release/app-phone-universal-release.apk # 39 MB，两个 ABI 都在
```

`installDebug` 会按设备 ABI 自动挑对应的拆分包；手动侧载时给 Intel/未知设备用 universal 包。
release 包的 R8 映射表在 `app-phone/build/outputs/mapping/release/mapping.txt`（排查线上堆栈时保留）。

### 签名凭据

`app-phone/build.gradle` 按以下顺序取签名配置，四项（路径 / 库口令 / 别名 / 密钥口令）齐全才算命中，
否则整组回落到下一档：

| 顺序 | 来源 | 用途 |
| --- | --- | --- |
| 1 | 环境变量 `PLAYERLITE_KEYSTORE_PATH`、`PLAYERLITE_KEYSTORE_PASSWORD`、`PLAYERLITE_KEY_ALIAS`、`PLAYERLITE_KEY_PASSWORD` | CI |
| 2 | 根目录 `keystore.properties`（已 gitignore）同名字段 `storeFile` / `storePassword` / `keyAlias` / `keyPassword` | 本机正式签名 |
| 3 | `~/.android/debug.keystore` | 侧载自测兜底 |

**本机默认不配 1、2 两档**，所以 `assembleRelease` 出来的包与 debug 签名相同，能 `-r` 覆盖已装的 debug 包。
一旦本机建了 `keystore.properties`，包会改用正式证书，届时覆盖安装会失败，须先卸载。

### CI 发布

`.github/workflows/release.yml`：推 `v*` 标签或手动 `workflow_dispatch` 触发，ubuntu + JDK 17 上
base64 还原 keystore → `assembleRelease` → `apksigner verify` 校验证书 SHA-256 指纹（不匹配直接失败，
防止口令错误静默退化成 debug 签名）→ 上传产物；标签构建额外创建 GitHub Release 并挂 universal 包。

仓库 secrets：`KEYSTORE_BASE64`（`.jks` 的 base64）、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`。
证书文件与口令**不入库**，`.gitignore` 已排除 `keystore.properties`、`*.jks`、`*.keystore`、`*.p12`。

## Project Structure

```
PlayerLite/
├── SPEC.md                         # 本规格
├── tasks/                           # 实施计划与任务清单
├── docs/prototype/                  # 单文件交互原型
├── gradle/wrapper/                  # Gradle 7.5.1 wrapper
├── common/                          # 纯 Java Android library
│   └── src/main/java/cn/lovexiaov/lite/player/core/
│       ├── data/MediaScanner.java   # MediaStore 只读扫描
│       ├── data/ArtworkLoader.java  # 封面读取：内嵌图 / 首帧缩略图 + 缓存
│       ├── data/Settings.java       # 本地开关持久化（SharedPreferences）
│       ├── data/SongMetaStore.java  # 歌曲元信息缓存（只解析当前曲目）
│       ├── data/LyricsLoader.java   # 同级目录 .lrc 发现与读取
│       ├── data/meta/               # 自研标签解析（零第三方依赖）
│       │   ├── MetadataExtractor.java # 按魔数分派的门面
│       │   ├── TagSource.java         # 单向字节流 + 回退区
│       │   ├── TextCodec.java         # ID3 文本编码（Latin-1/UTF-16/UTF-8/GBK）
│       │   ├── Id3Parser.java          # ID3v2.2/2.3/2.4 + ID3v1 + MPEG 帧头
│       │   ├── FlacParser.java         # STREAMINFO + VORBIS_COMMENT
│       │   ├── OggParser.java          # Vorbis / Opus 分页组包
│       │   ├── Mp4Parser.java          # moov.udta.meta.ilst + mvhd + stsd
│       │   └── VorbisComments.java     # Vorbis 注释包通用解析
│       ├── manager/AppExecutor.java # 单 IO 线程（扫描/prepare）+ 独立回收线程 + 主线程切换
│       ├── manager/PlaybackController.java # 播放状态机与队列
│       ├── manager/CarMediaKeys.java # 物理媒体键 → 播放动作（三入口合一）
│       ├── manager/CarMediaSession.java # API 21+ 原生会话：元数据/状态/transport controls
│       ├── model/MediaItem.java     # 媒体元数据
│       ├── model/SongMeta.java      # 标签字段 + 音频技术参数
│       ├── model/Lyrics.java        # 歌词行 / 头标签 / 时间轴索引
│       ├── util/TimeFormatter.java  # 时长格式化
│       └── util/LrcParser.java      # LRC 文本 → 时间轴
└── app-phone/                       # 应用模块
    └── src/main/
        ├── AndroidManifest.xml
        ├── java/.../ui/MainActivity.java      # 单 Activity：浏览页 / 播放页 / 全屏
        ├── java/.../ui/CarMediaButtonReceiver.java # 静态 MEDIA_BUTTON 接收器（API 19/20 兜底）
        ├── java/.../ui/MediaAdapter.java      # 音乐行：封面 + 标题 + 时长
        ├── java/.../ui/VideoAdapter.java      # 视频行：缩略图 + 标题 + 时长徽标
        ├── java/.../ui/MediaFolder.java       # 一级目录模型：铺平后的曲目 + 来源子目录
        ├── java/.../ui/FolderTreeBuilder.java # 公共祖先求 anchor + 一级目录分组 + 递归铺平
        ├── java/.../ui/FolderAdapter.java     # 文件夹视图：聚合行 / 目录行 / 铺平曲目行
        ├── java/.../ui/VideoControls.java     # 视频控制层：淡出、±10s、错误遮罩
        ├── java/.../ui/PlayerSeekBar.java     # 自绘细轨 + 归位圆点（Holo thumbOffset 在 Android 4 会截两端）
        ├── java/.../ui/MotifDrawable.java     # 8 变体几何封面（纯 Canvas，无 IO）
        ├── java/.../ui/ArtworkDrawable.java   # 真实封面：centerCrop + 圆角 + 描边
        ├── java/.../ui/ToggleSwitch.java      # 自绘开关（系统 Switch 跨版本着色不可控）
        ├── java/.../ui/SettingsPanel.java     # 设置浮层：显示封面开关
        ├── java/.../ui/LyricsView.java        # 自绘歌词视图：滚动 + 高亮 + 跟随
        ├── java/.../ui/MetaPanel.java         # 歌曲信息浮层：标签与技术参数
        ├── java/.../ui/IconDrawable.java      # 24 网格路径图标（无位图资源）
        ├── java/.../ui/TabsBar.java           # 48dp 主 tab + 3dp 指示条
        ├── java/.../ui/AspectFrameLayout.java # 按视频宽高比自适应舞台
        ├── java/.../ui/VideoStageHost.java    # 视频舞台宿主：常驻 Surface + 槽位跟随 + 四种模式
        ├── java/.../ui/UiDimens.java          # 尺寸唯一入口：dimen → px / dp，禁止裸 * density
        ├── res/layout/activity_main.xml       # 单一布局（横竖屏共用）：browsePage / playerPage / 常驻舞台
        ├── res/layout/view_mini_bar.xml       # 64dp 迷你条 + 2dp 进度线
        ├── res/layout/view_player_page.xml    # 深色播放页 / 横屏右侧面板（同一份布局，运行时改宽度）
        ├── res/layout/view_video_stage.xml    # 16:9 舞台 + 控制层（根布局常驻，不随旋转重建）
        ├── res/layout/item_media.xml
        ├── res/layout/item_video.xml
        ├── res/layout/item_folder.xml         # 文件夹视图目录行：箭头 + 标题/副标题 + ▶
        ├── res/layout/item_folder_track.xml   # 文件夹视图曲目行：缩进 52dp + ♪ + 时长
        ├── res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png # 启动图标（48/72/96/144/192）
        ├── res/values/{strings,colors,styles,dimens}.xml        # 默认档 = 紧凑档（sw<360dp）；colors 只有 shell/surface/text/accent 与 stage_* 两组语义 token
        ├── res/values-sw360dp/dimens.xml       # 基准档（≥360dp，与原型对齐的全量尺寸表）
        ├── res/values-sw400dp/dimens.xml       # 大屏手机（≥400dp，覆盖差价项）
        ├── res/values-sw600dp/dimens.xml       # 平板 / 车机（≥600dp）
        └── jniLibs/arm64-v8a/libc++_shared.so # strip 后的 C++ 运行时（1.1 MB，覆盖 AAR 的 8.8 MB 带符号版）
```

## UI 规格（V2，与原型一一对应）

实现时必须逐项对齐下表数值；原型中不存在的控件不得引入，原型中标注为演示的假控件不得落地。

原型内嵌机器契约与 DOM 锚点必须双向对齐（`check_prototype.py` 0 ERROR）；工作台「车机键模拟」的上一项 / 播放暂停 / 下一项三枚按钮与键盘 `Space` / `←` / `→` 共用 `car-key-*` 动作锚点，`Shift+←/→` 仍走快退 / 快进 10 秒，真机映射见 `CarMediaKeys`。

| 模块 | 规格 | 实现方式 |
| --- | --- | --- |
| 启动图标 | 24 网格；品牌蓝 `#0066CC` 圆角方块底（22% 圆角），中央白色圆环（2.2 单位）+ 实心播放三角；纯几何、无渐变无模糊；48/72/96/144/192 五档密度，圆角外透明 | `docs/icons/ic_launcher.svg` 为可编辑源文件，`res/mipmap-*/ic_launcher.png` 为导出产物；`AndroidManifest` 引用 `@mipmap/ic_launcher` |
| 尺寸档位 | **按 `smallestWidth` 分四档**，qualifier 是「≥」语义，因此**默认档就是紧凑档**（sw<360dp），基准值放在 `values-sw360dp`：默认/360/400/600 四档分别对应 320dp 小屏、360dp 基准、411dp 大屏、600dp 平板车机。布局里 0 处硬编码 dp，自绘 stroke / radius / thumb 全走 `UiDimens`。两条硬约束：`touch_target` 不低于 48dp、`seek_thumb_offset` 恒等于 `seek_thumb_size / 2` | `res/values*/dimens.xml` + `UiDimens`（`getDimensionPixelSize` / `getDimension`） |
| 主题分层 | **音乐与视频共用一套深色浏览层**（横屏设计稿确认「以视频样式为准」）：壳底 `#0B0F16`、表面 `#10151D`、次级表面 `#161D26`、三阶文字 `#F2F2F7`/`#A6F2F2F7`/`#73F2F2F7`、唯一强调 `#7FB2E5`；切 tab 只换数据与文案，不翻整屏底色。深色不再是「沉浸区专属」——浏览层与播放页同底，靠层次与留白区分主次 | `res/values/colors.xml` 的 `shell_bg`/`surface`/`surface_2`/`text_*`/`accent`/`divider` 语义 token；`applyKindChrome()` / `TabsBar` / `FolderAdapter` / `VideoAdapter` / `SettingsPanel` 不再持有明暗双份常量 |
| 顶栏 | 56dp 高，标题 20sp/600，右侧数量 12sp `#9AA0A6`，行内垂直居中，左右 16dp | `LinearLayout`，`minHeight=56dp` |
| 主 tab | 48dp 高，两等分，文字 14sp/500，选中 `#F2F2F7`/600 + 3dp 白色指示条（左右各内缩 18%，顶部圆角 2dp）；底边 1dp `rgba(255,255,255,.08)` | `TabsBar`，`onDraw` 画指示条，子 `TextView` 承担点击与无障碍 |
| 列表行 | 64dp 高，封面 48dp（圆角 6dp + 1dp 内描边），标题 15sp、副标题 12.5sp、时长 12sp 右对齐，左 16dp / 封面右 12dp | `item_media.xml` + `MediaAdapter` |
| 当前曲目 | 播放中：底色 `rgba(127,178,229,.16)` + 标题蓝 + 三条播放指示；已暂停的当前项：标题蓝 + 封面 1.5dp 蓝描边 | `MediaAdapter` 按 `state` 分支 |
| 迷你条 | 64dp 高，顶边 2dp 进度线（宽度=已播比例），封面 44dp，标题 13sp，时间 11sp，右侧播放/下一曲 48dp 触摸区；**仅竖屏显示**，横屏右栏已是常驻主控区 | `view_mini_bar.xml`，`View` 宽度用权重模拟进度 |
| 音乐播放页 | 深色 `#10151D`，顶部 56dp 返回条（右侧「更多」入口），封面最大 268dp 居中（圆角 8dp；实测视觉区不足时按可用高度收敛，见「响应式尺寸」），歌名 22sp/600，歌手 13sp，**一行「下一首 · 曲名」**，进度 4dp 轨道 + 14dp 居中圆点（两端不截、圆心对齐轨道端点），主播放键 60dp。传输区**只留上一曲 / 播放 / 下一曲三键居中**；随机、循环、歌曲信息收进右上角「更多」深色 PopupMenu；「准备中 / 播放失败 / 已播完」才在「下一首」右侧补一条状态，正常播放不占位 | `view_player_page.xml` + `PlayerSeekBar` + `MainActivity#showPlayerMoreMenu()`（自绘细轨、按 thumb 实际宽度归位 `thumbOffset`；Holo 默认 16dip 配 32dp 系统 thumb，14dp 小圆点在 Android 4 会被截两端） |
| 歌词视图 | 与封面**共用同一块视觉区**（`playerVisual`），互斥显示，切换不跳版；歌词 16sp、当前行 `#F2F2F7`/600 且字号 16.5sp、其余 `#66F2F2F7`，焦点行落在视觉区 36% 处；可拖动惯性滚动，拖动后暂停自动跟随，4 秒后恢复跟随；轻点歌词回到封面 | `LyricsView`（自绘 `TextPaint` + `GestureDetector` + `OverScroller`，指数逼近 lerp 0.22） |
| 技术信息与歌词入口 | **不再常驻播放页**：格式 · 码率 · 采样率 · 声道收进「更多 → 歌曲信息」浮层；歌词靠**轻点封面**切换（再次轻点歌词回到封面），播放页不占额外一行 | `MetaPanel`（由 `showPlayerMoreMenu()` 打开）；`playerCover.setOnClickListener(toggleLyrics)` |
| 歌曲信息 | **浮层**（不是新页面）：320dp 宽圆角卡片，列出标题、艺术家、专辑、专辑艺术家、年份、流派、作曲、音轨、碟片、注释、格式、码率、采样率、声道、位深、时长、歌词来源、文件路径；**空值不占行** | `MetaPanel`（`Dialog` + `ScrollView`） |
| 歌词来源与权限 | 三态：① 有歌词 → 正常展示；② 同级目录没有 `.lrc` → 提示「把同名 .lrc 文件放在歌曲所在目录，就会自动加载」；③ 缺「所有文件访问」权限（Android 11+ 且 `.lrc` 不走媒体库通道）→ 提示需要权限并给「去授权」按钮，跳系统设置页 | `LyricsLoader` 状态位 + `MainActivity.requestAllFilesAccess()` |
| 视频舞台 | 舞台带固定 16:9，内部「画面盒」按视频真实宽高比取最大并居中（9:16 竖板两侧留黑，**不拉伸**）；画面左上标题、底部 scrim + 时间 + 进度 + `上一个/-10s/播放/+10s/下一个`，右下「进入全屏」**图标**（`IconDrawable.FULLSCREEN`，非文字按钮）；传输键在「去掉全屏后的剩余宽度」里居中，全屏时自然落到屏幕中线；播放 3 秒淡出，暂停常显，点击画面切换；**淡出后在左下保留常驻进度胶囊**（细进度 + 时间，点击唤回控制层，不与右下出口争位）；队列 ≤1 条时隐藏上/下一条。切条目时画面只在**首帧真的上屏**那一刻切换（换视频时上一帧原地停住），准备期间既不铺占位也不黑屏。未选视频时只留占位封面 + 一行提示，**不出现任何控制层**。横屏停靠面板很窄（右栏约 300dp），此时传输行收成 `-10s/播放/+10s/全屏`，上/下一条隐藏（48dp × 6 必然溢出）。**视频只有这一套控制层**：竖屏内联、横屏停靠、全屏都用它，不再有「面板一套 + 画面一套」 | `AspectFrameLayout`（舞台带 + 画面盒）+ `VideoControls` + `VideoStageHost`（位置/显隐） |
| 视频列表 | 缩略图 96×54（圆角 4dp）+ 右下时长徽标，标题 14sp、副标题 12sp | `item_video.xml` + `VideoAdapter` |
| 文件夹视图·目录行 | 64dp 高；左侧 24dp 折叠箭头（`▸`/`▾`，18sp bold，主题色），标题 15sp/600、副标题 12.5sp（`N 首`，或有子目录时 `N 首 · M 个子目录已自动铺平`）；右侧 48dp「▶」播放按钮；分割线左缩进 52dp | `item_folder.xml` + `FolderAdapter`（`ROW_FOLDER`），行根 `descendantFocusability="blocksDescendants"` + 按钮 `focusable=false` 才能让「点行展开」与「点▶播放」并存 |
| 文件夹视图·曲目行 | 左缩进 52dp、`♪` 13sp 引导符，标题 14sp、副标题 12.5sp（来源子目录 + 原副标题，去重拼接）、时长 12sp 右对齐；当前项蓝字 + 播放指示 | `item_folder_track.xml` + `FolderAdapter`（`ROW_TRACK`） |
| 文件夹视图·聚合入口 | 首行「全部曲目（N）」，`≡` 引导符，副标题「整个音乐/视频集合 · 平铺播放」，整行点击 = 播放整个集合 | `FolderAdapter`（`ROW_ALL`） |
| 文件夹视图·路径条 | tab 下方一行 12sp 说明：`音乐 / 一级目录 · 子目录自动铺平`，仅文件夹视图可见 | `activity_main.xml` 的 `folderPath` + `applyViewMode()` |
| 横屏 | **左 36 右 64**：左列复用同一 app bar / tab / 列表；右列为播放面板。**分栏宽度在运行时按根布局实测宽度算**（不再有 `layout-land`）：`browsePage` 占 36%、`playerPage` 左移 36% 占 64%。**横屏不显示迷你条**（右栏已是常驻主控区，再出现就是第二个播放控制源）。视频时舞台铺满右栏、面板顶栏与正文整块收起（标题/进度/传输键都交给画面浮层），音频时封面 + 标题/歌手/下一首 + 进度 + 三键（面板视觉区实测不足 72dp 时封面整块收起，避免压住歌名） | `MainActivity#applySplit()` + `VideoStageHost.MODE_PANEL` + `updateMiniBar()` 的横屏判断 |
| 全屏 | 隐藏左列与面板，舞台**铺满窗口可见区域**（不是根布局的 `getHeight()`：根布局会延伸到系统栏底下，实测 1280×720 屏底部 48px 被导航栏盖住，控制条会被裁），取高见 `VideoStageHost#syncToSlot()` 的 `getWindowVisibleDisplayFrame`；只收状态栏、**不强行隐藏底部导航栏**（Android 4.4 车机/模拟器无法可靠隐藏，`LAYOUT_HIDE_NAVIGATION` 反而让布局高度与可见高度分叉），画面盒按视频比例信箱化；控制层覆盖显示；退出入口为右下角「退出全屏」图标（`IconDrawable.EXIT_FULLSCREEN`，四角向内，**不是返回箭头**），带常驻暗底 `bg_exit_button`；布局上放在控制层之外，**常驻不随控制层淡出**；传输行右侧预留 `touch_target + gap_md` 的独占通道，**「下一集」不再被出口暗底压住**；标题不再为它缩进；底部「进入全屏」图标在全屏时隐藏（全程只有一个出口）。**旋转与全屏都不重建 Activity**：manifest 声明 `configChanges=orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|navigation`，视图树与 Surface 留在原地，切换只是舞台换一次尺寸（实测：无 `onCreate`、无 `surfaceDestroyed`、无 seek 回跳，播放位置连续递增）。代价是靠重建自动完成的事要显式做：`MainActivity#applyChrome()` 一次算清「谁可见、面板多宽、舞台在哪一格」，横竖屏共用一套布局。`rebindPositionMs` / `SEEK_CLOSEST` 那套位置锁仍保留，但只服务于**进程被回收后重建**与「舞台从隐藏恢复」这两种真正重绑 Surface 的场景 | `setRequestedOrientation` + `SYSTEM_UI_FLAG_IMMERSIVE_STICKY` + `applyChrome()` + `VideoStageHost` 槽位跟随 |
| 封面 | **优先真实封面**：音频取内嵌图、视频取首帧缩略图，`centerCrop` 填满 + 圆角 + 1dp 内描边；取不到才回退 8 变体几何拼贴（纯色底 + 两个纯色图形，**禁止渐变与模糊**），变体与配色由媒体 id 派生，同一条目在各处一致；视频舞台用宽画幅改写：底部 38% 压暗成「地面」，避免方形图形被切出怪异断口。真实封面与几何封面占用同一个 `Drawable` 槽位、互斥切换，切换时布局不动 | `ArtworkDrawable` / `MotifDrawable`（`setWide`） |
| 设置 | 顶栏右侧三点入口打开**浮层**（不是新页面），内含「显示封面」开关与一行说明；开关即时生效并持久化，关闭后不再读取任何封面文件 | `SettingsPanel` + `ToggleSwitch` + `Settings` |
| 状态 | 扫描中/空库/无权限（列表区）、准备中/播放中/已暂停/失败（带重试与下一条）/播放完毕 | 文案 + 遮罩 + 可聚焦状态文本 |

**明确不实现**（避免留下死控件）：原型中演示用的「收藏 / 播放队列 / 倍速 / 画面比例」。倍速需 API 23+，4.4 无法兑现；其余无真实数据来源。顶栏的「更多」入口已落地为**设置浮层**（真实可操作），不是原型里的演示菜单。

### 交互规则（实现期确定，与上表同等约束）

- 一个 `PlaybackController` 同时承载音频与视频，因此「舞台上只能出现视频的进度」：当前条目是音频时，视频舞台只显示占位封面与提示，控制层整体隐藏（不留假控件）。
- 列表行用颜色/竖条表达「已载入」而不是「正在播」：视频行左侧 3dp 竖条 + 标题蓝在暂停、播完后依然保留，否则用户会以为播放器忘了自己放到哪。
- 切换主 tab 时暂停当前播放（另一端没有对应控件：音乐靠迷你条、视频靠舞台），进度不丢，回到原 tab 一次点击即可继续。
- 同一条目再点一次是「暂停/继续」，不是从头重播；错误提示在非播放页以 Toast 补一次，避免只在列表里留一个看不见的状态。
- 播放页顶栏在失败态改为「无法播放」：顶栏写「正在播放」而旁边写「播放失败」会自相矛盾。
- 文件夹视图两个 ListView 都关掉快速滚动（`setFastScrollEnabled(!folderMode)`）。实测 ColorOS 上快速滚动的拇指把行右端约 75dp 变成自己的触摸热区：116 行可滚动时目录行的「▶」连点都点不动，同一行左侧点击、以及退化成 4 行不可滚动时立刻正常。列表视图右端没有控件，保留快速滚动。**别把行内可点控件贴在 ListView 右端**——这是平台级陷阱，与控件自身的 `clickable/focusable` 无关。
- 出错时控制层必须让位给错误遮罩：控制层再浮上来会压住「重试 / 下一条」，两套控件叠在一起谁也点不准。
- **视频舞台是根布局的常驻子节点，永不 remove/add**：SurfaceView 一旦离开窗口（被 remove、或随 Activity 重建），系统就销毁它的 Surface，播放器必须重新 `setSurface` 并 seek，画面必然断几百毫秒。竖屏内联位与横屏面板位各留一个**空槽位**（`stageSlotInline` / `stageSlotPanel`），舞台在每次布局完成后读槽位的屏幕坐标贴上去，只改 `LayoutParams`（尺寸变化只是 resize）。**推论：不要把任何需要跨方向保持的 Surface 放进会随方向切换的父容器里。**
- **视频画面的层级必须让控制层可见**：SurfaceView 默认会在窗口上打洞，洞的范围里普通 View 一律不绘制，控制层于是变成「看不见但点得到」的隐形控件。舞台的 SurfaceView 必须 `setZOrderMediaOverlay(true)` 把 surface 降到媒体层，普通 View（标题、进度条、传输键、错误遮罩、占位封面）才真正画在画面之上。
- **响应式尺寸（不是按像素缩放）**：`dp/sp` 已经把 dpi 处理掉，真正需要跟着变的是**可用 dp**。因此尺寸只分四档 `smallestWidth`（默认紧凑 / 360 基准 / 400 / 600），不做整体 `setScaleX/Y`（文字发虚、触摸坐标与 Surface 贴附都会错）。qualifier 是「≥」语义——写 `values-sw320dp` 会把 360dp 一起吃掉，所以**基准值必须放在 `values-sw360dp`，`values/` 才是紧凑档**。另外 Activity 因 `configChanges` 不重建，**资源切换后已 inflate 的 View 不会自己换 dimen**：`applyChrome()` 里先跑 `applyMetrics()`（按 `smallestWidth + densityDpi` 作 key，变化时重设顶栏 / tab / 迷你条 / 面板 padding 并让四个 adapter 重绑），再由 `applySplit()` 与 `refreshStage()` 按实测坐标收尾。`density` / `fontScale` 刻意**不**进 `configChanges`：这两者会改所有 sp 文字，重建反而更安全。
- **封面尺寸是上限，不是定值**：`cover_big` / `cover_land` 只是设计基准，播放页视觉区实测高度不足时按 `可用高度 - 2 × player_cover_inset` 收敛；收到低于 `player_cover_min`（72dp）就整块收起（横屏矮屏常见，正文本身已占满右栏）。不收敛的后果不是「小一点」而是**封面压到顶栏与歌名上**（320dp 竖屏实测视觉区 164dp、封面 232dp）。
- **占位封面必须和画面盒同矩形**：`stageArt` 要放在 `videoBox` 里（排在 SurfaceView 之后），不能挂在舞台根节点上。挂在根节点时它铺的是整块面板——1280×720 上右栏 647px 高、画面盒只有 461px 高——切视频的那一瞬间会看到「整块面板连上下黑边一起变成一张图」，再变回画面，用户读到的就是"闪屏"。
- **同一队列换条目不要重建队列**：`PlaybackController#setPlaylist()` 会 `stopInternal` + 清 `currentIndex` + 先发一次 `notifyTrack(null)` / `IDLE`，舞台会瞬间回到「未选择视频」空态并把控制层关掉再打开。点列表里同一批条目中的另一条只调 `playIndex(index)`；只有队列真的换了（换 tab、从文件夹换到全库、重新扫描后 `queuedList` 已置空）才重建。判断依据是 `queuedList == list` 这个引用比较。
- **换完马上就要播的队列变更走静默版**：列表点击与文件夹整播都是「换队列 → 立刻 `playIndex`」，此时 `setPlaylist(list, false)` 不广播空态，界面只收最终那一条；否则一次点击会先看到「未选择视频」再看到新条目，是两下翻转。
- **降级链的内部重试不得重复通知界面**：`content://` → `_data 真实路径` → `libVLC` 是「同一首换读法」，三跳各自发一遍 `onTrackChanged + PREPARING` 时，用户看到的就是占位图连闪三下（实测一次点击 200ms 内 4 次视觉翻转）。`play(index, source, retry)` 里 `retry=true` 只同步内部 `state`，不广播；界面保持第一次的 PREPARING 直到出画面或最终报错。
- **`PLAYING` ≠ 有画面**：`start()` 返回时解码器往往还没吐出第一帧，此刻收掉占位图就是一次黑屏。收占位只认首帧信号——`MediaPlayer` 的 `MEDIA_INFO_VIDEO_RENDERING_START`、libVLC 的 `Event.Vout`；另加兜底：`PLAYING` 之后 1.2s 仍未收到时，只要 `getPosition() > 0` 就收掉占位，防止个别机型不回调导致占位永久盖住画面。
- **视频换视频停住上一帧，不铺占位**：Surface 里还留着上一条的最后一帧，让它在原地停到新首帧到达，比铺一张占位封面安静得多——缩略图生成不出来时那块占位就是一片灰底，切一次跳一次。只有「首次播放 / 从音频切过来 / Surface 被系统重建（`surfaceCreated`）」这几种没有画面可停的情况才用占位兜底。
- **主题分层不可翻转**：浏览层（顶栏 / 主 tab / 列表 / 空态 / 路径条 / 设置面板 / 文件夹行）与沉浸内容区（播放页 / 视频画面）共用同一套深色语义色（`shell_bg` `#0B0F16`、`surface` `#10151D`、文字 `#F2F2F7`），`kindVideo` 只能改变显示哪个列表与相关文案，**不得再翻明暗**。`stage_*` 只用于压在视频画面上的控件与错误遮罩。实测 1280×720 车机 AVD 上，音乐页与视频页顶栏 / tab 底 / 列表空白三处像素均取自 `surface`。
- **图标风格（Icon System v2）**：16 枚应用内图标全部线性——24 网格、1.8 线宽、圆头端点与圆角接点，不再混用实心与线性。MORE 竖三点为实心例外（点无空心形态），主播放键保留蓝色圆底、白色图标。语义去重：快退/快进是双三角（脱离原圆弧）、刷新是尖角贴弧的独立圆弧、随机是贯穿折线 + 双折角、循环是双箭头回环、播放中三竖条左矮中高右次。上一首/下一首、快退/快进各由一份基准路径水平镜像生成，禁止两套坐标各写各的。设计稿 `docs/icons/icon-system-v2.html` 是定稿，`IconDrawable.java` 与原型内联 SVG 使用同一路径约定。

### 解码能力与失败处理

播放链路是**系统优先、软解兜底**：常规文件走 `MediaPlayer`（硬件解码，省电、与系统行为一致），只有在探测确认本机没有对应解码器、或换过读法仍失败时，才把同一条目交给 libVLC 的 FFmpeg 模块。软解只为「本来完全打不开」的文件付代价，代价是体积——两套 so 合计 43 MB。按 ABI 拆包后单机安装量为 23 MB（arm64-v8a）/ 20 MB（armeabi-v7a），全量包 43 MB 仅用于侧载与 Intel 设备。

降级顺序固定为：`MediaPlayer(content://)` → `MediaPlayer(_data 真实路径)` → `libVLC 软解`。切软解时起点取失败前最后一次进度，用户不必把看了一半的片子从头再拖一遍。

软解选型约束（都是可复核的事实，不是印象）：libVLC 3.x 的 `minSdk` 是 17，能保住 API 19；3.6.5 的 so 已确认为 `0x4000` 页对齐，可在 16KB 页设备加载；3.7.x 起 AAR 元数据要求编译期 API 36，与本工程的 AGP 7.4 / compileSdk 33 冲突，故停在 3.6.5。它的传递依赖（`androidx.legacy`、`kotlin-stdlib`）本项目一处都用不到，直接短路。

在此之上是四件可验证的事：

1. **能力探测**（`CodecSupport`）：用 `MediaMetadataRetriever` 取容器 MIME、用 `MediaExtractor` 取每条轨的 MIME，与 `MediaCodecList` 的解码器清单对照，得出「本机有没有这条轨的解码器」。探测只在**出错时**执行一次，正常播放链路零开销；任何一步失败都退回「不知道」，绝不因为探测失败而拦住播放。
2. **精确归因**：`MediaPlayer` 的 `what/extra` 翻成具体原因——缺解码器 / 文件损坏 / 读取失败 / 解码超时 / 媒体服务异常。探测已经确知「本机解不了」时以探测结论为准，不再用 `extra` 猜「文件可能损坏」。
3. **数据源降级**：先按 `content://` 打开，失败且探测显示「文件本身可解」时，退回 `_data` 真实路径再试一次；只有 `MEDIA_ERROR_IO`、超时、未知错误这类与读法相关的失败才值得重试，`UNSUPPORTED`/`MALFORMED` 不浪费一次重试，直接进软解。
4. **说清楚**：错误遮罩除通用提示外补一行真实封装/编码（如「MKV 容器 · HEVC 视频（本机无 HEVC 解码器）」）；`Toast` 与播放页状态同步显示原因，避免「播放失败」四个字下面没有任何可行动信息。
5. **兜底不静默、不闪退**：软解也失败时报「软件解码失败，文件编码可能不受支持」，并带上探测到的真实封装/编码；so 加载不了（ABI 不匹配、系统限制）时退回原有错误路径。软解首帧 15 秒未就绪按超时处理，不给用户一个无限转圈。

### 音视频封面与功能开关

封面优先用**真实**的：音频读内嵌图（ID3 APIC），视频取首帧缩略图；取不到才回退几何拼贴。真实封面与几何封面占用同一个 `Drawable` 槽位互斥切换，所以「有封面 / 没封面 / 关掉封面」三种状态下布局都不跳。

三条读取路径，都是为了在 API 19 上也能跑：

| 场景 | 取法 | 说明 |
| --- | --- | --- |
| API 29+ 音频 | `ContentResolver.loadThumbnail` | 由 MediaProvider 生成并缓存，返回专辑封面 |
| API 29+ 音频兜底 | `MediaMetadataRetriever.getEmbeddedPicture` | 媒体库还没收录封面字段时兜底，防止误判「没有封面」 |
| API 29+ 视频 | `ContentResolver.loadThumbnail` | 大尺寸请求失败时退回 256px 再试一次（MediaProvider 现场转码容易超时） |
| API 19–28 视频 | `MediaStore.Video.Thumbnails.getThumbnail` | 32 位时代的标准做法 |
| API 19–28 音频 | `MediaMetadataRetriever.getEmbeddedPicture` | 对 4.4 有效，不依赖媒体库字段 |

工程约束五条：

1. **探测只在需要时发生**：封面读取全部在独立低优先级线程上，扫描与 prepare 不被阻塞；解码前先量尺寸再降采样，避免把 3000px 的内嵌图整张解进内存。
2. **两级缓存**：位图走 `LruCache`（按字节计数，4–16 MB 自适应），「确定没有封面」走**带冷却期的负缓存**（默认 60 秒）。负缓存不能永久——媒体库刚收录时缩略图还没生成、MediaProvider 正在转码，都会让这一次请求失败；永久记下就等于判这个条目永远没有封面。冷却期一过自动重试。
3. **迟到结果要作废**：滚动复用时行已经绑到别的条目，迟到的位图必须丢弃，否则会出现「封面串行」。
4. **开关要真的省事**：关掉之后不再读任何封面文件（`ArtworkLoader.load` 直接返回），只清位图缓存、不清负缓存，避免开关来回切就把上百个条目重读一遍。
5. **平台控件不可信**：系统 `Switch` 在 Holo 主题下是 4.4 样式、在新系统上又变 Material，thumb/track 着色跨版本不一致（实测在白色面板上关掉态糊成一块纯色），因此自绘 `ToggleSwitch`，两套配色都精确可控。`SeekBar` 同理：`Widget.Holo.SeekBar` 的 `thumbOffset=16dip` 配的是系统 32dp thumb，换成 14dp 圆点后 Android 4 会把两端各截掉 9dp；layer-list 轨道还会被拉伸成触摸区高度。因此用 `PlayerSeekBar` 归位圆点并自绘固定高度细轨，交互仍走原生 `SeekBar`。

范围说明：视频缩略图取的是**系统解得出的**文件首帧。ProRes 这类本机解不了的，`loadThumbnail` 返回空，回退几何封面——这不是缺陷，是「解不了就没有首帧」的必然结果，此时几何封面反而比空白更诚实。

### 元信息解析与同级目录歌词

歌曲的标题、歌手、专辑不再只依赖媒体库那几列——媒体库的 `TITLE`/`ARTIST` 常常是空或文件名，标签里才是真话。做法是**自研标签解析，零第三方依赖**（`MediaMetadataRetriever` 能读标签但拿不到码率、采样率、声道，也读不了 FLAC/Ogg 的全部字段）。

| 容器 | 解析内容 |
| --- | --- |
| MP3 | ID3v2.2/2.3/2.4（TIT2/TPE1/TALB/TPE2/TYER/TDRC/TCON/TRCK/TPOS/COMM/USLT/TXXX，含扩展头、unsynchronisation、4 种文本编码）+ 酷我非标准 `TEXT` 歌词帧 + ID3v1 尾标 + MPEG 帧头（码率/采样率/声道） |
| FLAC | STREAMINFO 位域（采样率 20 位 / 声道 3 位 / 位深 5 位 / 总时长 36 位）+ VORBIS_COMMENT |
| Ogg | Vorbis / Opus 分页组包 + 注释包 |
| MP4/M4A | `moov.udta.meta.ilst`（`©nam`/`©ART`/`©alb`/`aART`/`©day`/`©gen`/`trkn`/`disk`/`©cmt`/`©wrt`/`©lyr`）+ `mvhd` 时长 + `stsd` 音频参数 |

三个工程约束：

1. **标签优先于媒体库**：解析出非空标签时用它覆盖媒体库的 `TITLE`/`ARTIST`，媒体库只作兜底。中文标签的编码必须按帧声明解码（ID3v1 用 GBK），ffmpeg 写的注释常落在 `TXXX` 而不是 `COMM`，两种都要认。酷我音乐把整段 LRC 写进**非标准四字母帧 `TEXT`**（声明 Latin-1、实为 GBK），只在文本确实含 LRC 时间轴/头标签时才收作歌词，避免误判。
   **编码判定按「解不出的字符数」择优**，不是「有没有解不出」：真实酷我歌词里常有一两个 GBK 也解不出的生僻字节，旧逻辑因此回落到 Latin-1 整段乱码；改为比较 UTF-8 与 GBK 的替换字符数量后，661 : 2 的差距能被正确判为 GBK。同级目录 `.lrc` 的读取走同一策略。
2. **只解析当前播放的那一首**：给整库做一次标签解析等于几百次文件 IO。`SongMetaStore` 只在切歌时解析当前条目，LRU 缓存 64 条。
3. **技术参数是文件事实，不是猜测**：只有 ID3v1 的老文件没有码率字段，退而扫 MPEG 帧同步字（校验层与码率索引）拿真实码率；读不到就留空，绝不编一个数。

歌词从**歌曲同级目录**找 `.lrc`：

- **发现**双通道并行：先 `File.listFiles()`（拿得到真实路径时最直接），再查 `MediaStore.Files` 的 `DISPLAY_NAME LIKE '%.lrc'` 并按父目录过滤——`.lrc` 不是媒体文件，现代 Android 上只有后一条走得通。
- **命名打分**决定用哪一份：同名 100 分 → 去掉音轨号 90 分 → 纯歌名 80 分 → 「歌手 - 歌名」76/74 分 → 仅包含 40 分；目录里只有一个候选时直接用；一个都匹配不上就**不猜**，显示「未找到歌词」。
- **读取**优先用 content Uri，失败退回文件流；仍拿不到则回退**内嵌歌词**（ID3 `USLT` / 酷我 `TEXT` / MP4 `©lyr`），并在歌曲信息里标出来源。
- **解析**支持 `[mm:ss]`、`[mm:ss.xx]`、`[mm:ss:xx]`、一行多时间戳、`[ti:]`/`[ar:]`/`[al:]`/`[by:]`/`[offset:]` 头标签，以及无时间轴的纯文本。

### 现代 Android 的文件访问与歌词权限

`.lrc` 不在媒体库里，Android 11+ 又有分区存储，因此「能不能读到同级目录」分三档：

| 通道 | 生效范围 | 说明 |
| --- | --- | --- |
| 直接 `File` 读写 | API 19–29；Android 10 靠 `requestLegacyExternalStorage="true"` 覆盖 | 最省事的一条路 |
| `MediaStore.Files` content Uri | Android 12 及以下 | `.lrc` 不算媒体文件，Android 13+ 该表已不再暴露给普通应用 |
| `MANAGE_EXTERNAL_STORAGE` | Android 11+ | 需用户在系统设置里显式授权；是**兜底**而非前提 |

因此正常路径不打扰用户：绝大多数设备上歌词靠媒体库通道就能读到。只有当两条路都失败时才显示「需要「所有文件访问」权限」，并给一个「去授权」按钮跳系统设置页。Manifest 里声明 `MANAGE_EXTERNAL_STORAGE` 但**不主动弹窗索要**，授权入口只在歌词确实缺失时才出现。

### 车机 / 线控物理媒体键

方向盘按键、蓝牙耳机线控和车机 HUD 最终都发 Android 标准媒体键。三条入口汇入同一个分发器 `CarMediaKeys`，避免「前台能切、后台没反应」或「车机屏幕的按钮是死的」：

| 入口 | 生效场景 | 实现 |
| --- | --- | --- |
| Activity `dispatchKeyEvent` | 应用在前台、按键直接投递给窗口 | `MainActivity` 拦截后交给 `CarMediaKeys.handleKeyEvent` |
| `MediaSession.Callback` | API 21+，系统优先把媒体键/transport controls 发给活跃会话 | `onMediaButtonEvent` 与 `onPlay/onPause/onSkipToNext/onSkipToPrevious/onFastForward/onRewind/onSeekTo` 全部接上 |
| `ACTION_MEDIA_BUTTON` 静态接收器 | API 19/20 唯一通道；高版本在 Session 未激活时兜底 | Manifest 注册 `CarMediaButtonReceiver`；API 19/20 另用 `AudioManager.registerMediaButtonEventReceiver` 提优先级 |

按键映射（音乐切歌、视频切集，共用当前队列）：

| 物理键 | 动作 |
| --- | --- |
| `MEDIA_NEXT` | 下一首 / 下一集（`PlaybackController.playNext()`） |
| `MEDIA_PREVIOUS` | 上一首 / 上一集（`playPrev()`） |
| `MEDIA_PLAY` / `MEDIA_PAUSE` / `MEDIA_PLAY_PAUSE` | 继续 / 暂停 / 切换；`PLAY`、`PAUSE` 各自幂等，不会把已暂停误切为播放 |
| `MEDIA_FAST_FORWARD` / `MEDIA_REWIND` | ±10 秒；允许长按连发 |
| `MEDIA_STOP` | 按暂停处理，保留队列与进度，再按播放即可继续 |
| `HEADSETHOOK` | Activity 不拦截，交给系统识别单击/双击/三击；系统转成媒体按钮事件后由 Session 处理 |

工程约束：

1. **Session 是进程级单例**：旋转屏幕、切换页面都不释放，车机连接不会因为转屏断一下；只有 `isFinishing()` 才 `close()`。
2. **车机屏幕有真实信息**：`MediaSession.setMetadata` 写入标题/歌手/专辑/时长/封面（标题优先用文件标签，与播放页一致），`setPlaybackState` 写入状态、进度和可用按钮。元数据按内容键缓存、进度按 1 秒节流，避免每 500ms 刷新一次车机屏幕。
3. **按键不抢系统语义**：只消费媒体键；返回键、音量键、方向键保持系统行为。`HEADSETHOOK` 特意不拦截，否则双击/三击会被吃掉。
4. **长按连发只有快进快退生效**：切集连发会一次跳十几集，因此 `repeatCount > 0` 对切集/播放暂停直接忽略。
5. **范围**：这是给「物理媒体键 / 线控 / 方向盘控制」的支持，不是 Android Auto 车载投影——后者要求 `MediaBrowserService` 与车载专用界面，本工程不涉及。进程被系统回收后内存队列不存在，此时媒体键不会误动作。
6. **播放器释放绝不上主线程**：`MediaPlayer.release()` / `stop()` 是同步 binder 调用，mediaserver 卡住时（车机切音频路由、HAL 掉线、模拟器音频后端没起来）会一直不返回。释放统一丢给 `AppExecutor#recycle` 的独立线程，主线程只做「摘引用」；也不能压在 IO 线程上，否则后面排队的 `prepare` 全被堵死。实测栈：方向盘按 NEXT → `playNext → play → releasePlayer → MediaPlayer.release → disconnect` 卡在 binder，5 秒后 ANR。

## Code Style

沿用两个参考项目的风格：包名小写、类名 PascalCase、方法/变量 camelCase；管理器类使用 `getInstance(Context)` 单例；跨线程回调统一切回主线程；注释解释「为什么」而非「做了什么」。

```java
public final class MediaScanner {
    public interface ScanCallback {
        void onScanResult(List<MediaItem> audio, List<MediaItem> video);
    }

    /** MediaStore 查询放到 IO 线程，回调固定在主线程，避免列表首帧阻塞。 */
    public void scan(ScanCallback callback) {
        executor.execute(new Runnable() {
            @Override public void run() {
                final List<MediaItem> audio = queryAudio();
                final List<MediaItem> video = queryVideo();
                mainHandler.post(new Runnable() {
                    @Override public void run() {
                        if (callback != null) callback.onScanResult(audio, video);
                    }
                });
            }
        });
    }
}
```

## Performance（低资源设备）

minSdk 19 的目标机型是 2018 款车机（小堆、慢 CPU、4.4 的 Dalvik/早期 ART）。下面的约束按「一次滚动 / 一次状态变化会产生多少次分配与 JNI 调用」来衡量，而不是只看功能是否跑通。

| 区域 | 约束 | 实现 |
| --- | --- | --- |
| 歌词绘制 | 滚动逼近期间 `onDraw` 每帧都会进来；文本省略与宽度测量**不得**每行重算。缓存键必须包含歌词实例、View 宽度、inset、字号与是否纯文本——声明了 `configChanges`，sw 档位变化时 Activity 不重建 | `LyricsView#ensureTextCache()` |
| 自绘封面 | `Path.reset()/addRoundRect()` 不得在 `draw()` 每帧执行；只在 bounds 变化时重建 | `MotifDrawable#rebuildPaths()` |
| 状态图标 | 一次状态通知里 `updatePlayIcons` 会被三处调用；传输图标按实例缓存，只在播放/暂停翻转时换图 | `MainActivity` 的 `icon*` 字段 |
| 进度回调 | 500ms 一次，同一对时间文本只格式化一次；总时长不变不 `setText`；已取得的 position/duration 不再向控制器重复查询（同步 binder） | `MainActivity#onProgressChanged()` / `updateCarSession(int,int)` |
| 车机 Session | 元数据键用可复用 `StringBuilder` 拼装，避免每个 tick 产生 6 段短命字符串；900ms 进度节流保持不变 | `CarMediaSession#metaKeyBuilder` |
| 错误通知 | `setState(ERROR)` 后再手动 `onStateChanged(msg)` 会产生两次 UI 刷新与两次 Toast；统一走一次 `notifyState(ERROR, msg)` | `PlaybackController` 三处错误分支 |
| 生命周期 | 注册进父 View 的全局布局监听必须对称移除；进程级控制器的 listener 用 `clearListener(who)` 条件摘除，避免旧 Activity 的 `onDestroy` 晚于新 Activity 的 `onCreate` 时误清新页面 | `MainActivity#onDestroy()` |
| 扫描交付 | 扫描结果不再全量复制两份 `ArrayList` 给调用方，用 `unmodifiableList` 包一层防止污染缓存 | `MediaScanner#deliverResult()` |
| 列表绑定 | `TimeFormatter.format(duration)` 与分辨率标签由不可变字段派生，在 `MediaItem` 上按需缓存；无障碍文案仍每次按当前语言生成 | `MediaItem#getDurationText()` / `getResolutionLabel()` |
| 延时任务 | 控制层的徽标隐藏、淡出结束用复用 Runnable；首帧兜底轮询上限 30 次（12s），避免异常片源永久 400ms 一次 binder 查询 | `VideoControls` |

**刻意不做**（收益不抵风险，改动前需重新论证）：

- `inBitmap` 复用与封面缓存调参：现有 `inJustDecodeBounds` + `inSampleSize` + 按字节计数的 LruCache + 负缓存已覆盖主要收益；4.4 上 `inBitmap` 的尺寸匹配复杂，调低上限会增加回滚时的重复解码
- 把 `MediaPlayer.setDataSource` / libVLC native 调用搬进 IO 线程：涉及 Surface 绑定竞争与 `ParcelFileDescriptor` 生命周期，风险高于收益
- 扫描分页 / 流式加载：会破坏随机播放、fast scroll 与文件夹公共祖先计算
- `packagingOptions.exclude 'assets/hrtfs/**'`：AGP 7.4 下对 AAR assets 无效（已验证）
- 降低标签解析器的 4MB 上限：可能吞掉超长内嵌歌词
- 把 `<include>` 换成 `ViewStub`：会破坏 SurfaceView 常驻窗口的契约，切全屏必然重新 seek

## Testing Strategy

- 主验证：`./gradlew clean assembleDebug` 必须成功产出 APK。
- 静态验证：全仓搜索确认无 Compose/AndroidX/高版本 API 未守卫调用；Manifest `minSdkVersion=19`。
- 人工验证清单：空列表、权限拒绝、点播音频、点播视频、暂停/继续、上/下一条、拖动进度、旋转屏幕、播放损坏文件。
- 元信息与歌词验证清单：ID3v2.3 中文标签、ID3v2.4、仅 ID3v1、FLAC、M4A 五种样本分别核对标题/歌手/专辑/格式/码率/采样率/声道；同名 `.lrc`、异名 `.lrc`、无 `.lrc` 三种情况分别核对歌词加载与提示文案；歌词在 0:06 / 0:24 等时间点核对高亮行与滚动位置。
- 车机按键验证清单：`adb shell input keyevent KEYCODE_MEDIA_NEXT/PREVIOUS` 在音乐与视频队列上各切一次；`KEYCODE_MEDIA_PLAY_PAUSE` 暂停/继续；`KEYCODE_MEDIA_FAST_FORWARD/REWIND` 核对 ±10 秒；按 HOME 后重复上述操作确认后台仍响应；`dumpsys media_session` 核对标题、状态与可用 action。
- 不新增测试依赖：用户明确要求避免不必要依赖；逻辑尽量保持在可用构建验证和人工走入覆盖的粒度。

## Boundaries

- Always: 只读访问 MediaStore；播放状态切换回主线程；旋转后保留当前条目与进度；失败时给出中文提示。
- Ask first: 新增任何第三方依赖、引入 Service/通知/后台续播、增加设置页或网络能力。
- Never: 使用 API 20+ 未守卫特性；申请 WRITE_EXTERNAL_STORAGE；在 UI 线程执行 Cursor 查询或 MediaPlayer.prepare()；把媒体文件拷入应用私有目录。

## Success Criteria

1. `./gradlew clean assembleDebug` 从零构建成功，APK 可直接安装到 API 19 设备。
2. 冷启动首屏在展示空/加载态后 1 秒内出现列表（以本地 MediaStore 查询完成为准）。
3. 每次扫描只对音频/视频各执行一次 Cursor 查询，列表使用 `ListView` + ViewHolder 复用；封面由代码绘制，不读取磁盘、不发网络请求。
4. 播放器同时只持有一个 `MediaPlayer` 实例，切歌前释放旧资源；进度更新每秒不超过 2 次。
5. 横屏/竖屏切换后当前媒体、播放/暂停状态、进度保持不变；视频画面重新附着后继续播放。
6. 无媒体、无权限、播放错误、未知时长四种情况均有明确文案且不崩溃。
7. 竖屏主 tab、迷你条、播放页、视频控制层与横屏分栏的尺寸与「UI 规格（V2）」表一致；不出现无实际行为的按钮。
8. 播放页显示的标题/歌手来自文件标签而非媒体库；技术信息行给出真实的格式、码率、采样率与声道，读不到的字段留空而不是填假值。
9. 歌曲所在目录存在同名 `.lrc` 时，歌词自动加载并随播放滚动、高亮当前行；不存在时显示明确提示；Android 11+ 缺权限时给出「去授权」入口。
10. 车机/线控按下一项/上一项时，音乐与视频都按当前队列切换并可继续播放；播放/暂停与 ±10 秒键在前台和后台都生效；车机屏幕能看到当前标题与播放状态。

## Open Questions

- 无。用户已明确本地媒体、`MediaStore` 数据源、极简界面与 API 19 兼容边界；其余按本文件假设执行。
