# 参与贡献

这个项目的定位很窄：**在 Android 4.4 的老手机和老车机上，把本机的音视频稳稳放出来**。所有取舍都围绕这句话，所以有些看起来"过时"的写法是刻意的，先看完下面再动手比较省事。

## 环境

| 项 | 版本 |
| --- | --- |
| JDK | 17 |
| Gradle | 7.5.1（用仓库里的 wrapper，别用本机全局版本） |
| Android Gradle Plugin | 7.4.2 |
| compileSdk / targetSdk | 33 |
| **minSdk** | **19** |

需要装好 Android SDK Platform 33 与 Build-Tools。

```bash
git clone https://github.com/lovexiaov/PlayerLite.git
cd PlayerLite
./gradlew :app-phone:assembleDebug
```

产物在 `app-phone/build/outputs/apk/debug/`，按 ABI 拆成三个包（armeabi-v7a / arm64-v8a / universal）。

签名说明见 [README](README.md#构建与安装)：本地默认用 debug keystore，方便在车上反复覆盖安装。

## 硬约束

下面每一条都对应过真实故障，不是风格偏好。提 PR 前逐条对一下：

| 约束 | 原因 |
| --- | --- |
| **不引入 AndroidX / Compose / Material / Kotlin** | 方法数翻倍、启动变慢，4.4 上还要 multidex；纯框架 View 已经够用 |
| **不提高 minSdk** | 目标机型是 2018 款吉利帝豪 GL 车机（Android 4.4），这也是项目存在的理由 |
| **不新增第三方依赖** | 运行时唯一例外是 libVLC；标签解析、歌词解析、封面解码全部自研 |
| **API 21+ 必须 `Build.VERSION.SDK_INT` 守卫** | 不守卫在 4.4 上直接 `NoSuchMethodError` |
| **尺寸只走资源表** | 布局 0 处硬编码 dp；四档 `smallestWidth` 是「≥」语义，别写 `-sw320dp` |
| **`MediaPlayer.release()` 不上主线程** | 同步 binder 调用，mediaserver 卡住就是 5 秒 ANR |
| **视频 Surface 不离开窗口** | `remove/add` 或随 Activity 重建都会销毁 Surface，画面必断几百毫秒 |

`SPEC.md` 里有完整的硬约束与能力地图，改动涉及播放控制、Surface 生命周期、媒体会话时**务必先读**。

## 代码风格

- Java 8，4 空格缩进，不用通配符 import
- 注释写「为什么」，不写「做了什么」——尤其是绕坑的写法，说明踩的是什么坑，否则下一个人会"顺手优化"回去
- 用户可见文案走 `strings.xml`，只保留中文（`resConfigs 'zh'`）
- 自绘控件不用 `Paint` 硬编码像素，走 `UiDimens.dp()/px()`

## 提交信息

沿用 Conventional Commits，描述用中文：

```
fix(video): 切集时不再闪黑，改为停住上一帧
feat(browse): 文件夹视图支持返回上级
docs: 补 Task 74 记录
```

scope 用模块名或区域：`video` / `browse` / `player` / `lyrics` / `ci` / `release`。

## 文档同步

改了功能就必须同步三处，否则下次会话会按旧契约理解代码：

1. `SPEC.md` — 能力地图、结构、UI 规格表
2. `tasks/todo.md` — 追加 Task N，写清 Acceptance / Verify / Result
3. `docs/prototype/player-lite.html` — 视图与动作契约（契约里每个 action 要有 DOM/JS 锚点）

## 提 PR

1. 先开 issue 讨论方向，避免写完才发现方案不被接受
2. Fork → 分支 → 改动 → 自测
3. PR 描述里写清设备、Android 版本、复现路径和验证方式

**不会合并的改动**：引入 AndroidX、提高 minSdk、加依赖、把自绘控件换回系统控件、为了"看起来现代"而重写已经稳定的模块。
