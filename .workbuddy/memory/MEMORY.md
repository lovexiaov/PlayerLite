# PlayerLite 项目长期记忆

## 工程约束（硬性，不可违背）

- **零 AndroidX**：纯 Framework View 系统，不引入 AndroidX / Compose / Material / 兼容库。
- **minSdk 19（Android 4.4）**：所有 API 21+ 能力必须 `Build.VERSION.SDK_INT` 守卫；高版本 API 不守卫会直接 lint 报错。
- **Java 8**，AGP 7.4.2 / Gradle 7.5.1 / compileSdk 33。
- **单 Activity**：`MainActivity` 内三层层级（浏览 / 播放页 / 视频全屏）靠 visibility 切换。
- **不引入新依赖**（除非用户明确授权）：标签解析、歌词解析、封面解码全部自研。
- **UI 契约**：`docs/prototype/player-lite.html` 是定稿，实现必须与之一致；原型中标注为「演示」的假控件不得落地。
- **release 构建**：`assembleRelease` 开 R8 + 资源压缩 + `resConfigs 'zh'`，签名沿用本机 debug keystore（侧载可覆盖 debug 包；正式发布须换自有 keystore）。`proguard-rules.pro` 必须 keep `org.videolan.libvlc.**`（JNI 按名字调用）。libVLC AAR 的 arm64 `libc++_shared.so` 带 debug_info，需用 `llvm-strip --strip-unneeded` 后的版本放在 `app-phone/src/main/jniLibs/arm64-v8a/` 覆盖；升级 libVLC 要重做。`packagingOptions.excludes` 对 AAR assets 无效（AGP 7.4）。
- **视觉验证落到像素**：只验证「点了有反应」会漏掉「看不见但点得到」的缺陷（SurfaceView 打洞就是前例）。
- **尺寸只走资源表**：布局 0 处硬编码 dp、Java 不许出现裸 `* density`；自绘 stroke / radius / thumb 也走 `UiDimens.px/dp`。四档 `smallestWidth`：`values/` = 紧凑（sw<360）、`values-sw360dp` = 基准全量、`values-sw400dp` / `-sw600dp` 覆盖差价项。**qualifier 是「≥」语义**，写 `values-sw320dp` 会把 360dp 一起吃掉。`h`/`w` 限定符不用（旋转会翻、优先级低于 sw）。`density` / `fontScale` 不进 `configChanges`——它们改全部 sp 文字，重建更安全。
- **封面尺寸是上限不是定值**：`cover_big`/`cover_land` 要按播放页视觉区实测高度收敛（`可用高度 - 2×inset`），低于 `player_cover_min`(72dp) 整块收起，否则小屏上封面会压住顶栏和歌名。
- **`MediaPlayer` 的 stop/release 永不上主线程**：两者是同步 binder 调用，mediaserver 卡住（车机切音频路由、HAL 掉线）时 `release()` 会一直不返回 → 5 秒 ANR（实测栈 `playNext → play → releasePlayer → MediaPlayer.release → disconnect`）。做法：主线程只摘 `player` 引用，真正释放交给 `AppExecutor#recycle` 的独立单线程；不能复用 IO 线程，否则排队中的 `prepare` 一起被堵，换歌永远停在「准备中」。
- **降级链失效必须留日志**：`VlcEngine.ensureLibVlc()` 早期静默吞 `Throwable`，结果在加载不了 libVLC 的机器上只剩一句「播放失败」，连是解码不支持还是 so 加载失败都分不清。现在 `Log.w` 带堆栈。
- **性能按「每次滚动 / 每次状态通知的分配与 JNI 调用数」衡量**：4.4 车机小堆慢 CPU，Dalvik GC pause 就是可见卡顿。`LyricsView` 文本省略与宽度测量按「歌词实例 + 宽度 + inset + 字号」缓存（声明了 configChanges，sw 档位变化时 Activity 不重建，缓存键**必须含 inset**）；`MotifDrawable` 三条 Path 只随 bounds 重建；传输图标按实例复用；进度链同一对时间文本只格式化一次、总时长不变不 setText；`updateCarSession(int,int)` 复用进度回调已取到的 position/duration（同步 binder）；错误统一一次 `notifyState(ERROR,msg)`，否则两次 Toast。进程级控制器的 listener 用 `clearListener(who)` 条件摘除——旧 Activity 的 onDestroy 可能晚于新 Activity 的 onCreate，无条件置空会误清新页面。刻意不做：inBitmap 复用、扫描分页、setDataSource/VLC native 移 IO、ViewStub 化 include（破坏 Surface 常驻契约）——收益不抵风险，详见 SPEC.md「Performance（低资源设备）」。

## 架构要点

| 模块 | 位置 | 职责 |
| --- | --- | --- |
| `MediaScanner` | common/core/data | MediaStore 只读扫描，投影含 `DATA` 列 |
| `PlaybackController` | common/core/manager | 单队列状态机；降级链 MediaPlayer(uri) → MediaPlayer(path) → libVLC |
| `ArtworkLoader` | common/core/data | 封面读取 + LruCache + 带 TTL 的负缓存 |
| `SongMetaStore` | common/core/data | 标签缓存（只解析当前曲目） |
| `LyricsLoader` | common/core/data | 同级目录 `.lrc` 发现与读取 |
| `meta/*` | common/core/data/meta | 自研标签解析器（ID3 / FLAC / Ogg / MP4） |
| `LyricsView` | app-phone/ui | 自绘歌词视图（TextPaint + GestureDetector + OverScroller） |
| `MetaPanel` | app-phone/ui | 歌曲信息浮层（Dialog + ScrollView） |
| `CarMediaKeys` | common/core/manager | 车机/线控媒体键 → 播放动作（Activity / Session / 广播三入口合一） |
| `CarMediaSession` | common/core/manager | API 21+ 原生会话：元数据、PlaybackState、transport controls；进程级单例 |
| `CarMediaButtonReceiver` | app-phone/ui | 静态 MEDIA_BUTTON 接收器，API 19/20 兜底 |

## 反复踩到的坑

- **文件访问三通道**：`File` 直读（API ≤29）/ `MediaStore.Files` content Uri（Android ≤12）/ `MANAGE_EXTERNAL_STORAGE`（Android 11+，兜底）。`.lrc` 不是媒体文件，Android 13+ `MediaStore.Files` 已不暴露。
- **低版本 MediaStore 投影必须按类型分开**：API 19/21 的 audio 表**没有 width/height 列**，audio/video 共用含 `MediaColumns.WIDTH/HEIGHT` 的投影会抛 `SQLiteException: no such column: width`。别把扫描异常一律归为「权限被拒」——API 19 无运行时权限，弹「授予权限」本身就是误报。区分 `SecurityException`（真权限）与其它异常（可重试）。
- **视频 Surface 必须活在「永不离开窗口」的视图里**：`remove/add`、随 Activity 重建、或放进会随方向切换的父容器，都会让系统销毁 Surface，重绑就要 `setSurface` + seek，画面必断几百毫秒（实测 348ms，其中 236ms 无输出）。做法：舞台是根布局常驻子节点，布局里只留空槽位（竖屏 `stageSlotInline` / 横屏 `stageSlotPanel`），每次 `OnGlobalLayout` 读槽位屏幕坐标贴上去，只改 `LayoutParams`。**别用「重建 + 精确 seek」去补，补不回那 300ms。**
- **系统控件不可信**：`Switch` 在 Holo 与 Material 下着色不一致，4.4 的关掉态在白面板上糊成纯色 → 自绘 `ToggleSwitch`。
- **ListView 右端是死区**：可滚动时快速滚动/滚动条拇指的触摸热区吃掉右侧约 75dp（PJE110 实测 x≥900 全死，x=850 正常）。行内可点控件（如目录行的 ▶）贴右端会**完全不响应**，且坐标、`clickable`、`focusable` 全都正常，光看代码查不出。排查手法：同一行左右两点对照 + 让列表退化成不可滚动（少于屏高）再看是否恢复。本项目的做法是文件夹视图 `setFastScrollEnabled(!folderMode)`。
- **SurfaceView 打洞**：必须在 `setZOrderMediaOverlay(true)` 后普通 View 才画在画面之上。
- **切全屏「从头播放」的根在 `seekTo` 的关键帧吸附**：`setRequestedOrientation` 无 configChanges 必重建 Activity；Surface 重绑后要恢复位置，但 `MediaPlayer.seekTo(ms)` 默认 **SEEK_PREVIOUS_SYNC** 会吸附到前一个关键帧——关键帧稀疏的录屏/Long-GOP 视频会退回数秒甚至 0:00，看起来就是"从头播放"。正解：`seekTo(ms, SEEK_CLOSEST)`（API 26+，低版本回退）；位置锁定在 `detachSurface`（解绑前取真实位置），`progressRunnable` 在解绑窗口跳过归零读数，同一 Surface 只变尺寸时不重复 `setSurface`，换条目清残留。**v3 起改为「不重建」**：`configChanges=orientation|screenSize|screenLayout|smallestScreenSize|keyboardHidden|navigation` + 单一布局（已删 `layout-land/`，分栏运行时算）+ 舞台常驻根布局跟槽位，旋转/全屏只发生一次 surface resize。前提是不再有方向专属布局——如果哪天又要 `layout-land/`，这条会立刻失效，得回到「重建 + 位置锁」那套。`getCurrentPosition()` 在 seekTo 后立即返回目标值是假象，不能作为恢复成功的证据，要用连续采样曲线验证。ColorOS 过滤第三方 logcat，诊断写应用私有目录再 `run-as cat`。
- **Holo SeekBar 圆点**：`Widget.Holo.SeekBar` 的 `thumbOffset=16dip` 配系统 32dp thumb；项目用 14dp 圆点 + 7dp padding 时 Android 4 会把两端各截 9dp，layer-list 轨道还会被拉伸成触摸区高度。正解是 `PlayerSeekBar`：offset 归位为半径、轨道自绘固定 4dp、thumb 画布高度撑到控件高度（否则 `AbsSeekBar` 把 thumb 上沿固定在 0，圆点会贴在细轨上方）。只改 offset 不够。
- **图标风格定稿**：同一排传输控制（随机/上一首/播放/下一首/循环/更多）全部实心；导航/设置（返回/刷新/快进快退/全屏）线性，统一 `STROKE = 1.8f`（圆头 + 圆角接点）；实心只描 1.3f 磨圆尖角。全实心方案曾被否是因为随机/循环画得太细会读成 X / 方框——后来改用宽折带 + 大箭头 + 交叉口留缺口才解决。上一首/下一首必须同源：一份基准路径 + 水平镜像（`Matrix(-1,1)` + 平移 24），禁止两套坐标各写各的。
- **TextView 样式别带 `singleLine`**：提示类多行文本会被截成一行加省略号，需要单独的 `Text.PlayerHint`。
- **别用 margin-top:auto 抢剩余空间**：播放页元信息区用了它，视觉区就被压成窄带；应让视觉区 `flex:1`（对应 Android 的 `layout_weight=1`）。
- **标签解析**：ffmpeg 的注释写进 `TXXX` 不是 `COMM`；酷我的歌词写进非标准帧 `TEXT`（声明 Latin-1 实为 GBK），要在确认是 LRC 后才收；M4A 的 mp4a 采样条目 vendor 只有 4 字节，字段偏移差 2 字节。
- **中文编码判定**：别用「有没有替换字符」判断 UTF-8/GBK——真实歌词常有一两个 GBK 也解不出的生僻字。要**比较替换字符数量择优**（酷我样本 UTF-8 661 vs GBK 2）；`TextCodec` 与 `LyricsLoader` 已统一此策略。
- **异步结果防串歌**：切歌时旧任务的结果要按「类型 + id」作废。
- **自建 AVD 的 sdcard**：arm64 镜像默认 `/sdcard` 只读；`mount -t tmpfs` 可写但 SELinux 标签不对，应用 `lstat` 直接 Permission denied。要给 AVD 配 FAT32 镜像并用 `-sdcard` 传入；同一镜像不能被两台模拟器同时挂载（文件会消失）。`avdmanager` 只认有 metadata 的镜像，本机只认 android-19 armeabi-v7a，android-21 arm64 要手写 ini + config.ini 克隆。
- **`MediaMetadata` 包名**：`android.media.MediaMetadata`（不是 `android.media.session.MediaMetadata`）。
- **媒体键两条路径**：前台 `adb input keyevent` 直接到 Activity 的 `dispatchKeyEvent`；HOME 到后台后走 `MediaSession.Callback.onMediaButtonEvent`。`HEADSETHOOK` 不能抢，双击判定在系统层。
- **主题只有一套深色，不按 kind 翻转**（2026-12-02 横屏设计稿确认，推翻此前的「浅浏览 + 深舞台」）：浏览层（顶栏/tab/列表/空态/路径条/设置面板/文件夹行）与播放页/视频画面统一走深色语义 token `shell_bg`(#0B0F16)/`surface`(#10151D)/`surface_2`(#161D26)/`text_*`(#F2F2F7/`A6F2F2F7`/`73F2F2F7`)/`accent`(#7FB2E5)/`divider`(白 8%)/`press_light`(白 10%)/`switch_off`(白 24%)。切音乐/视频 tab 只换数据与文案，禁止再写明暗双份常量或 `setDark`。`stage_*` 仍用于画面/播放页的文字与 scrim，但底色与浏览层同值。系统 `PopupMenu` 继承 `Theme.Holo.Light`，深色界面里必须用 `ContextThemeWrapper` 包一层深色主题，否则白底白字。
- **全屏舞台取高只能用「窗口可见区域」**：`root.getHeight()` 在沉浸全屏下会含被底部导航栏盖住的 48px（1280×720 实测 root=720、可见=672），舞台按 720 铺会让底部控制条被裁成 18px、退出口贴到屏幕外。正解 `root.getWindowVisibleDisplayFrame(rect)`；并且**不要**加 `SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION`/`HIDE_NAVIGATION`——4.4 车机/模拟器收不掉导航栏，加了只会让布局高度与可见高度分叉。全屏控制条还要给右下退出口留 `touch_target + gap_md` 的独占通道，否则「下一集」被暗底压住。
- **横屏不显示迷你条**：右栏是常驻主控区，迷你条再出现就是第二个播放控制源。`updateMiniBar()` 里 `show` 条件带 `!isLandscape()`，旋转后在 `applyChrome()` 末尾补一次重算。
- **音乐播放页只留三块**：顶部状态行 / 曲目块（封面 + 标题 + 歌手 + 一行「下一首」）/ 进度 + 三键。随机、循环、歌曲信息进右上角「更多」深色 PopupMenu；格式信息收进 `MetaPanel`；歌词靠轻点封面切换。正常播放不显示「播放中」文字（主键字形已表达），只有准备中/失败/播完才补状态。
- **切视频不许有多次视觉翻转**：①换队列后立刻要播的场景用 `setPlaylist(list, false)`，别让 `notifyTrack(null)+IDLE` 先闪一次空态；②降级链（content uri → 文件路径 → libVLC）的内部重试用 `play(index, source, true)`，`retry` 只同步内部 `state`、不广播——否则一次点击 200ms 内会闪 4 下；③占位图的收放只认「首帧上屏」（`MEDIA_INFO_VIDEO_RENDERING_START` / libVLC `Event.Vout`），`PLAYING` 时首帧往往还没到，早收就是黑屏；④视频换视频直接停住上一帧、不铺占位（缩略图生成不出来时占位就是灰块，切一次跳一次），只有首次播放 / 音频切视频 / `surfaceCreated` 才补占位。
- **`applySplit()` 是 36:64**（`browsePage` 36%、`playerPage` 64%，运行时按根布局实测宽度算），不再是 60:40。
- **舞台占位封面必须放在 `videoBox` 里**（排在 SurfaceView 之后），不能挂舞台根节点。挂根节点时它铺满整块面板（1280×720 下面板 647px、画面盒只有 461px），切视频瞬间「整块面板连上下黑边一起变图」＝用户说的闪屏。挂在盒里之后 `x=1000` 列的占位范围与画面完全一致（118..578）。
- **同一队列换条目不要 `setPlaylist()`**：它会 `stopInternal + currentIndex=-1 + notifyTrack(null) + notifyState(IDLE)`，舞台先回空态（占位图 + 控制层关闭）再重建，一关一开就是第二下闪。`playItem` / `playFolderTrack` 用 `queuedList == list` 引用比较判断是否真的换队列，只在换了时重建；重新扫描会把 `queuedList` 置空。`VideoControls#setOverlayEnabled` 也要幂等——只在 false→true 亮相一次，否则「切条目弹控制条再淡出」又是一闪。
- **`onState` 的 else 链会把 PREPARING 一起弹出来**：想让准备中不弹控制层，光删分支里的 `setControlsVisible(true)` 无效，必须把 PREPARING 从末尾 `else` 里排除。
- **AndroidX 短路**：`implementation('org.videolan.android:libvlc-all:3.6.5') { transitive = false }`。
- **ABI 拆包**：不给 ABI 加 versionCode 偏移，同号才能与全量包互相 `-r` 覆盖。
- **全屏退出口在右下且必须自带暗底**：`stageExit` 放在控制层外常驻；白色 `EXIT_FULLSCREEN` 图标在浅色画面上会消失，`bg_press_dark` 默认态全透明不够，专用 `bg_exit_button` 给 60% 黑底；标题不再用 `stage_title_margin_fullscreen` 让位（该 dimen 与 `stage_exit_margin` 已删）。

## 目标设备

- **车机实测环境**：吉利帝豪 GL 2018 款，Android 4.4（API 19），用户通过手机热点让车机联网。minSdk 19 正是为此机型。
- 帝豪 GL 装第三方 APK：FAT32 U 盘建 `appsinstall` 文件夹放 APK → 拨号盘输 `95279527` 进工程模式安装；备用入口 `#*32279` + 密码 `95272046` + 车机时间后两位。切换系统会清空已装应用/账号。

## 验证工具

- `bsk` CLI 本机不可用；验证 HTML 原型用 `"/Applications/Google Chrome.app/Contents/MacOS/Google Chrome" --headless=new --disable-gpu --no-sandbox --user-data-dir=/tmp/xxx --screenshot=out.png --virtual-time-budget=6000 file://...`，配合注入脚本自动点击/拖动。
- adb 点坐标用 `uiautomator dump` 读 bounds，别按截图缩放比换算。
- 验证媒体键/车机能力用 `adb shell dumpsys media_session`：active、actions、metadata、state、position 一屏看全；`adb shell input keyevent KEYCODE_MEDIA_NEXT` 用符号名（NEXT=87、PREV=88、PLAY_PAUSE=85、FF=90、RW=89）。**取 state 必须按 `package=cn.lovexiaov.lite.player` 分块**，直接 `grep -m1 state=PlaybackState` 会读到 telecom 的空 session（position 恒 0）造成误判。
- 验证播放位置连续性要用 >60s 片源（3s 样片会自动切下一条污染曲线）。宽屏车机 AVD 的自然方向是 landscape：`settings put system user_rotation 0` 才是横屏，1 会变成竖屏（截图内容整体转 90°，看着像布局坏了）；rotation 变更后留 >3s 稳定期再截图。只想改可用 dp 时用 `wm size 720x1280 ↔ 1280x720`。
- JVM 上验证纯 Java 解析器：临时 harness 直接跑，绕开 Android 依赖，比装机快得多。

## 文档同步约定

每轮改动都要同步三处：`SPEC.md`（Capability Map / Project Structure / UI 规格表）、`tasks/todo.md`（Task N + Acceptance/Verify/Result）、`docs/prototype/player-lite.html`（视图 + 动作契约 JSON + 验收清单）。
- 原型契约里的每个 action 必须有 DOM/JS 锚点（`data-action` / `dataset.action`）；纯键盘映射不要只写 `window:keydown`，否则 `check_prototype.py` 会报「契约有、实现无」，应补真实按钮锚点或移到说明字段。
- 候选/未确认的设计稿单独放 `docs/prototype/player-lite-landscape-v2.html` 这类新文件；用户确认前不改 `docs/prototype/player-lite.html` 定稿，也不动 Android 实现。
