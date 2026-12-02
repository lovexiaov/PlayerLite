<!--
  这个模板会作为 PR 正文。不适用的小节可以删，但「检查清单」建议保留——
  那几条是这个项目踩过坑才总结出来的硬约束，不是形式主义。
-->

## 改了什么

<!-- 一两句说清动机和做法。只列文件名的描述帮不上 reviewing。 -->

## 怎么验证的

- [ ] 真机 / 车机实测：<!-- 写明设备、Android 版本、具体操作路径 -->
- [ ] AVD（API 19 / API 21+）：
- [ ] 只做了编译通过：

<!-- 如果是视觉或播放行为改动，说明是怎么确认「真的对了」的：
     截图逐帧比、logcat 时序、dumpsys media_session 状态等。 -->

## 检查清单

- [ ] 没有引入 AndroidX / Compose / Kotlin / 新的第三方依赖
- [ ] 新增的 API 21+ 调用都有 `Build.VERSION.SDK_INT` 守卫（minSdk 19）
- [ ] 布局里没有硬编码 dp，尺寸走资源表（`values` / `-sw360dp` / `-sw400dp` / `-sw600dp`）
- [ ] 自绘控件的 stroke / radius / thumb 尺寸走 `UiDimens`
- [ ] 改了 UI 的话，与 `docs/prototype/player-lite.html` 保持一致
- [ ] 文档同步：`SPEC.md` / `tasks/todo.md` / 原型契约 JSON 需要更新的已更新
- [ ] 没有新增「只在 5.0+ 才正确」的假设

## 影响面

<!-- 是否触及这些高风险区域：播放状态机、Surface 生命周期、MediaSession、
     签名配置、CI 发布流程。动了就说明怎么回归的。 -->
