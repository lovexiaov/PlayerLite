# Implementation Plan: PlayerLite

## Approach

按 SPEC.md 的 capability map 顺序落地：`media-scan` → `playback` → `browse-ui`。第一轮已跑通「可编译 + 可播放」；第二轮按已定稿的 V2 设计（`docs/prototype/player-lite.html`）重做 `browse-ui`，把「列表 + 底部面板」换成「app bar + 主 tab + 64dp 列表 + 迷你条 + 深色播放页 + 16:9 舞台 + 横屏 3:2 分栏」。

约束不变：纯 Android Framework、零第三方运行时依赖、minSdk 19、单 Activity。

## Components & Dependencies

1. **Gradle 骨架**（已完成，不改）：`common` 为 library，`app-phone` 依赖 `common`。
2. **media-scan**（增量）：`MediaScanner` 增加 `WIDTH/HEIGHT` 投影，视频副标题改为「1080p · 本地视频」；`MediaItem` 增加 `width/height` 与 `getShortSideLabel()`。
3. **playback**（增量）：`PlaybackController` 增加 `onVideoSizeChanged(w,h)` 回调（`MediaPlayer.OnVideoSizeChangedListener`，API 1 起可用）、`setShuffle/isShuffle`、`setRepeatMode/getRepeatMode`；`playNext` 按「顺序 / 列表循环 / 单曲循环」与随机模式决定下一条。随机用 `java.util.Random`，队列长度小于 2 时退化为顺序。
4. **browse-ui**（重做）：
   - 自绘组件：`MotifDrawable`（封面）、`IconDrawable`（图标）、`TabsBar`（主 tab）、`AspectFrameLayout`（舞台比例）。API 19 无 `VectorDrawable`，图标全部用 `Path` 绘制，不引入 PNG。
   - 布局：竖屏 `activity_main.xml`（FrameLayout：浏览页 + 播放页）；横屏 `layout-land/activity_main.xml`（3:2 分栏，右栏 include 同一份播放页，layout-land 变体更紧凑）。
   - 交互：`MainActivity` 管页面状态机（BROWSE / PLAYER / FULLSCREEN）+ 媒体类型；`VideoControls` 管控制层淡出、±10s、错误遮罩与重试。
   - 状态：控制器是进程级单例，旋转只重建 View；`onSaveInstanceState` 保存页面、类型与全屏标记。

## Implementation Order

1. 规格与计划同步（本文件 + SPEC.md + todo.md）。
2. common 层增量（尺寸、随机、循环），先保证 `assembleDebug` 仍通过。
3. UI 基础件（`IconDrawable` → `MotifDrawable` → `TabsBar` → `AspectFrameLayout`）+ drawable/dimens/colors/strings。
4. 竖屏布局与适配器，`MainActivity` 接入浏览页与迷你条。
5. 播放页（竖屏）与横屏分栏、全屏切换。
6. 视频控制层（淡出、±10s、错误遮罩）。
7. 编译 + lint NewApi + 设备截图走查。

## Risks & Mitigations

| Risk | Mitigation |
| --- | --- |
| 自绘图标在 API 19 上模糊/错位 | 统一 24 网格、按 `min(w,h)/24` 缩放并居中，用 `Path` 一次构建、`Drawable` 内缩放；不走位图。 |
| SurfaceView 与「未播放时封面占位」叠放 | 未播放/准备中把封面 View 置于 Surface 之上，播放后隐藏；SurfaceView 在 API 19 位于窗口之下层，普通 View 可覆盖，不会互相抢层。 |
| 强制横屏进入全屏导致 Activity 重建 | `onSaveInstanceState` 保存 `fullscreen`，重建后按标记隐藏左栏与面板；播放状态由单例控制器保持，Surface 只重绑。 |
| 两套布局 id 不一致导致 `findViewById` 空指针 | 横屏复用同一组 include（`view_player_page`、`view_video_stage`），layout-land 变体保持完全相同 id。 |
| 迷你条进度线用 `ProgressBar` 在 4.4 样式不可控 | 用 1 个 `View` + `LinearLayout` 权重模拟：已播部分权重 = 比例，剩余部分权重 = 1-比例。 |
| 列表封面绘制拖慢滚动 | `MotifDrawable` 无位图、无分配，`onDraw` 里只画 3 个图元；`ListView` 复用 View，`Drawable` 随行复用。 |

## Verification Checkpoints

- **CP1**：common 增量后 `./gradlew assembleDebug` 成功。
- **CP2**：UI 基础件完成后，用一个临时页面渲染 8 种封面与全部图标，截图确认无变形。
- **CP3**：竖屏浏览页完成，截图与原型 `music` 视图对照（顶栏/tab/行高/迷你条）。
- **CP4**：播放页、视频页、横屏、全屏完成，逐视图对照原型。
- **CP5**：`./gradlew clean assembleDebug` 成功，lint 无 NewApi 错误，APK 可安装。

## Parallelization

common 增量与自绘组件互不依赖，可并行；布局必须先定组件类名与 `dimens`，否则会反复改。
