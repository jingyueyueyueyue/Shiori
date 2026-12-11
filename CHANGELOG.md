# 开发记录

按日期记录 Shiori 启动器与内置双引擎的修复与优化，新的在前。路径以当前仓库布局为准；
`archive/`、`reports/` 是仅存在于本机的证据目录，「私有工作台」指不属于公开仓库的分析脚本和报告。

## 未发布（1.5.7 之后）

## 1.5.7（versionCode 20，2026-12-11；2026-12-12 同号更新 APK）

- 2026-12-12：Majiro 系统档取消每 2 秒全量处理，改为真实变更标脏，在稳定等待边界、至少间隔 30 秒时增量提交；显式保存、切后台和正常退出及时提交。正文已读遵循原版脚本行位图，有原生行号时不再重复保存每条文本指令偏移；旧档按当前源哈希安全去重，不确定的标记保留。保存只编码变化字段和有界位图叶，多个叶合并为小批次，索引原子发布，失败可重试。诊断增加按阶段 tick 计时并修正分段采样时间轴；普通状态查询不再永久开启系统调用采集。正式构建增加原版已读、增量保存调度及输入对照门禁。平板五分钟性能验收尚未执行。

- 2026-12-12：按原版补齐 Majiro 的 PageUp／PageDown／键 147 读取、按住和等待语义，修复 `$mk_unwait` 未等待释放，以及区域默认回调与 SDL 宿主遗漏中键。SUMIRE 自动阅读的 PageDown 取消路径恢复；原脚本 Auto 按钮仍只负责开启，右键取消。离线真实脚本覆盖保存、读取、历史、设置、快进、隐藏／恢复对话框和中键推进；不是所有菜单功能的真机验收。

- 2026-12-11：修复 Majiro 菜单方向键松开后仍循环触发、按钮高亮与预览来回跳动的问题。方向键边沿现在由菜单消费；键盘选中目标跨离开／进入回调保留，新的指针移动或点击才接管。指针活动计数保存在会话闭包内，避免旧存档恢复输入表后出现 `pointer_generation` 空值错误。Lua 5.1／LuaJIT 的菜单回归由现有 `test_compact_area_callbacks.py` 构建门禁执行，SUMIRE 真实菜单回归追加松键后连续 40 次空闲取样以及读档后触摸／导航验收。

- 2026-12-11：修复《水仙》PSP 2× 在启动音乐时停止的问题。播放前检查音频条目的头部，以便把使用 WAV 或 OGG 文件名的原版 CRI 音频交给 CRI 解码器。构建回归覆盖归档内的 ADX、松散 AHX 和普通 OGG 直读。

- 2026-12-11：**Majiro 正文等待和动画呈现**。已确认的 SUMIRE 正文等待循环由输入和语音完成事件唤醒，并保留定时检查；读档、自动阅读与其他脚本的计时另行处理。普通画面在 Android 显示回调中呈现，可以与下一次逻辑更新并行。回调来临前连续产生的普通画面保留最新一帧，脚本显式等待呈现时仍按顺序发回成功回执。

- 2026-12-11：**Majiro 正文翻页延迟存档画面编码**。`$save_point` 在内存保留正文位置及页快照，复用逐字节相同的页。保存或导出时先比对绘图日志重建结果，必要时才写像素。例行 Lua 回收移到逻辑线程。离线验证覆盖 SUMIRE 原生菜单保存和恢复、旧像素格式、页句柄复用及读档失败回滚。正式构建入口重新生成 APK 容器，避免原生库更新后留下闲置空间。

- 2026-12-11：**双引擎同步后的构建与真机验证**。`Shiori-1.5.6-unreleased-20261211.apk`（75.4 MB，255 个条目，无死空间，16 KiB 对齐）由 `build_shiori_performance.py --cs2-source … --cs2-apk …` 出包：CS2 载荷与引擎仓库的集成包逐字节相同，Majiro 原生库与剥离符号后的验证产物一致，52 个运行时文件与源码一致。同签名覆盖安装到平板后，设备上的 APK 哈希与构建收据一致，所选游戏的 3,482 个数据文件和全部偏好在安装前后逐文件相同。真机上启动器正常进入游戏库（36 个游戏），SUMIRE 在隔离命名空间里 11.6 秒到达标题菜单，返回键可以划出并收起设置栏，全程无崩溃。CS2 引擎没有在 Shiori 中实际启动：它的 Activity 不导出，只能从启动器界面进入并使用真实存档；已静态核对 dex 中的 `HostWire.SIGNATURE`、JNI 桥和引擎库来自同一次构建且签名一致。已知问题：性能监控悬浮条压在 Majiro 设置栏第一行的文字上。收据见本机 `reports/shiori_performance_build.json` 和 `reports/shiori_install_20261211.json`。

- 2026-12-11：**同步 CatSystem2 全量优化**。`libcs2_android.so` 等原生载荷改由引擎仓库最新源码（`c7ab1c9`）以 `release` 配置重新出包，此前 Shiori 钉的是 2026-12-10 上午的组件。引擎侧：像素身份、几何、层序、混合和裁剪都相同时直接复用完成帧；E-mote 复用光栅与祖先数据，同一 producer 最多四个姿态合批；GPU 只上传脏瓦片和矩形并合批兼容绘制；资源读取共用同一次文件路由，预读与解码共享编码字节，大包并行解密；存档后台压缩并合批落盘；可重建缓存的容量随可用内存调整。宿主侧：十一类宿主事件由十几次 `nativeXxx` 调用合并为一次 `nativePollHostEvents`，原生库延迟到开局前加载，Tweet 无任务时轮询退避，游戏库遮挡时暂停呈现，收到 `onTrimMemory` 时回收缓存。两个 Activity 经三方合并同步，Shiori 的外部启动、HUD 与入口按钮改动保留。引擎仓库在昨夜第四批独立测试包上的真机对照：NEKOPARA 平均帧率 56.996 → 57.364 FPS，逻辑步进 P99 28.598 → 23.120 ms；ISLAND 合成 P95 2.758 → 1.682 ms，逻辑步进 P95 15.976 → 17.796 ms。持续 60 FPS 的门槛仍未达到，ISLAND 的逻辑步进与 List 栅格 P95 略有回升。上述数字测于引擎仓库自己的测试宿主，Shiori 集成后的表现未单独测量。

- 2026-12-11：**同步 Majiro 引擎性能优化**。`libmajiro_game.so`、运行时 Lua 和媒体 Java 同步自引擎仓库 `e0dc80d`。GLES 复用驻留纹理并逐字节比较相邻快照，内容不变时跳过上传，局部差异走 `glTexSubImage2D`，CPU 合成共用上一帧镜像；归档音频按描述符和区段直读，异步准备并共用淡变调度器，回退提取改用独立临时路径和原子发布，可重建缓存不再计算 SHA-256 或 `fsync`；自动保存只重新散列变动的进度字段，新场景配方只回放一次；修复 Android 启动时 JNI 缓存的初始化顺序。引擎仓库在平板上以 SUMIRE 存档 3 完整播放开场影片的配对实测：GPU 后端累计纹理上传 26.379 GB → 297 MB，影片区间外超过 100 ms 的阅读 tick 31 → 19，单页最大 tick 中位数 169 ms → 117 ms；CPU 后端累计上传 15.522 GB → 1.619 GB，上传路径累计耗时多约 0.51 秒。读档后首个正文的长尾（约 645 ms）仍在。

- 2026-12-11：**CS2 宿主同步范围补全**。`scripts/build/sync_cs2_shiori.py` 的 `HOST_FILES` 增加 `AndroidTweetHost.java`、`GameLibrary.java`、`TweetActivity.java`。这三个文件在 Shiori 中始终与上游逐字节相同，却不在原先的搬运清单里，上游的改动不会进入启动器——本轮的 Tweet 空闲退避和游戏库按文档 URI 去重就会落在旧版本上。同步后它们与 JNI 桥、wire 协议一样由收据钉住。

- 2026-12-11：**CS2 Activity 接管更多配置变更**。`engine-cs2/src/main/AndroidManifest.xml` 的 `configChanges` 对齐上游，增加 `smallestScreenSize|screenLayout|uiMode|density|keyboard`。配合宿主新增的 `onConfigurationChanged` 调用 `resizeSurface()`，深色模式切换、密度变化和折叠／分屏调整改为原地缩放，不再重建 Activity 并中断游戏。尚未在 Shiori 中真机确认。

- 2026-12-11：**统一按钮样式系统**。`Components.kt` 新增 `ButtonShape`（`Radius.card`）与四个共享按钮：`ShioriButton`（主操作，强调填充）、`ShioriTonalButton`（次级强调，`primaryContainer` 着色）、`ShioriOutlinedButton`（次级操作，发丝描边，可传 `contentColor` 做危险态）、`ShioriTextButton`（三级操作）。四者共用 `MinTouchTarget` 高度、同一圆角、同一内边距与按压缩放反馈（`pressScale`，0.97），并提供 `icon` 槽位以固定 `Space.sm` 间距排布图标与文字，使带图标与纯文字按钮左右对齐。原先各页面直接用 Material 默认 `Button` / `OutlinedButton` / `TextButton`，同一个按钮角色在不同页面圆角、高度、描边各不相同。设置页、单游戏管理、书架页与封面搜索的页面内按钮已全部换用共享组件；`AlertDialog` 的 `confirmButton` / `dismissButton` 槽位保留 Material 默认，避免破坏对话框自身的按钮行布局。

- 2026-12-11：**主界面布局对齐与主题一致性**。`DesignTokens.kt` 新增 `PageGutter`，书架页原先有三条不同的左边线（标题与搜索框 20dp、筛选芯片与网格 16dp），现全部统一到 `PageGutter`，设置页外边距同步对齐。`LauncherApp.kt` 的 `NavigationRail` 与 `NavigationBar` 补上显式 item 配色，选中指示器由默认的 `secondaryContainer`（多数配色下是无关色相）改为 `primaryContainer`。`LibraryScreen.RecentGameCard` 的底色由写死的蓝灰 `0xFF243346` / `0xFF101A28` 改为由强调色压暗派生，暖色主题下不再发灰。`GameArtwork` 的封面占位渐变由 primary／secondary／tertiary 三色相改为单色相明度渐变（锚定在压暗的强调色上），并保证深色模式下白色引擎标签仍可读。`SettingsScreen` 的主题色板预览改为按当前模式显示对应的主色（原先深色模式下仍显示浅色主色），芯片配色与书架筛选芯片统一。`CoverSearchDialog` 的「敏感内容」标签由半透明 surface 改为不透明（半透明色无法解析 contentColor，标签文字此前渲染成黑色，在深色模糊封面上不可见）。

- 2026-12-11：**默认配色修正（深色模式文字不可读）**。`DesignTokens.kt` 的 `ShioriTones` 此前用 `surface.copy(alpha = 0.88f)` / `0.66f` 作为卡片填充，而 Material 3 的 `contentColorFor()` 按**精确色值**匹配，带 alpha 的颜色匹配不到任何角色，`contentColor` 回落为 `Color.Unspecified`，卡片内所有未显式指定颜色的 `Text` 因此渲染成**黑色**——深色模式下即黑字压深色卡片。`card` / `inset` / `accentSoft` 现改为不透明且等于 scheme 角色（`surface` / `surfaceVariant` / `primaryContainer`），层次改由阴影提供；`hairline` 改用 `outlineVariant`。`LauncherTheme.kt` 的中性色由固定蓝灰改为**跟随主题色相**（`lerp` 到 primary 3.5–7%），补齐此前缺失的 `onSurfaceVariant` / `outline` / `outlineVariant` / `surfaceContainer` / `onBackground`（原先未指定时回落 Material 默认紫灰，与暖色主题互相打架）。`AmbientBackground` 此前把 primary／secondary／tertiary 三种色相低透明度叠加，琥珀金（橄榄）+ 蓝灰 + 棕混成一片脏灰，现改为单一色相的低强度氛围光。`SettingsScreen` 分类选中态与 `ChoiceRow` 下拉触发器补描边并改用 `onPrimaryContainer`；`LibraryScreen` 筛选芯片选中态改用 `primaryContainer`。功能逻辑未改动。

- 2026-12-11：**Majiro 悬浮球改为右键划出式菜单**。`GameSettingsOverlay.java` 移除 `ball` 悬浮球及其拖动／贴边吸附／位置持久化逻辑（原 `right` / `position` 偏好不再读取），抽屉由 `Dialog` 改为在 overlay layer 内构建的侧栏：鼠标右键在游戏画面任意位置按下即从右边缘滑出，点遮罩、右键再按一次或 Android 返回键关闭。`GameActivity.java` 新增 `toggleSettingsRail()`，`dispatchGenericMotionEvent` 与 `dispatchTouchEvent` 两条右键链路都接到它（原先只在 generic motion 生效）；返回键行为与 CS2 对齐——侧栏已开则关闭，未开则打开侧栏（悬浮球移除后，这是触屏进入菜单的入口），侧栏内「返回上一层（右键）」仍执行原有的游戏内返回动作，原返回键能力未丢失。`Ui.java` 新增 `animateRailIn()` / `animateRailOut()`，侧栏从屏幕边缘滑入、遮罩淡入，收起时反向播放并在动画结束后再移除容器；`dismiss()` 在关闭动画期间重入直接返回 true，避免重复关闭。

- 2026-12-11：**双引擎入口按钮统一**。`Ui.java` 新增 `ENTRY_*` 常量与 `entryButton()` / `entryBackground()`，CS2 `PlayerEngineActivity.java` 新增同名 `ENTRY_*` 常量与 `entryButtonBackground()`：48dp 尺寸、24dp 全圆角、1dp 描边、6dp 阴影、居中图标且关闭 font padding，按压 ripple 增强。CS2 的 `gameMenuButton` 由默认主题 `Button`（56×56 像素、未随密度缩放）改为按共享规格构建的 `TextView`，并补 `contentDescription` 与外边距；两侧栏的展开／收起动画统一为 220ms 滑入 + 160ms 遮罩淡入。CS2 收据 `engine-cs2/upstream-host/integration.json` 的 `integrated_host_sha256` 已同步（`5cc4676a…` → `e93e8646…`）。

- 2026-12-10：**启动器界面统一设计 token**。新增 `launcher/src/main/java/org/galplayer/launcher/ui/DesignTokens.kt`，把间距（`Space`：xs 4 / sm 8 / md 12 / lg 16 / xl 20 / xxl 24）、圆角（`Radius`：chip / artwork / card / hero / pill）、最小触控高度（`MinTouchTarget` = 48dp）和由主题派生的表面色（`ShioriTones`：card / inset / hairline / hairlineStrong / accentSoft）收口为单一来源。此前书架、设置、单游戏面板各自硬编码 dp 与 alpha，同一个「卡片」角色在不同页面并不一致；现在填充、发丝描边和圆角都由 token 提供，深浅色自动跟随。`LauncherTheme.kt` 同步增加统一的 `Shapes` 与 `Typography`（只覆盖实际用到的字阶，收紧中文长标题行高），并导出 `SectionTitleStyle` / `SupportingTextStyle` 供各页共用。改动不涉及扫描、封面、存档、翻译等任何功能逻辑。

- 2026-12-10：**书架、设置与单游戏面板的层次、间距与交互反馈**。`Components.kt` 中 `GlassCard` 统一填充／描边／圆角并新增 `contentPadding`；`SectionCard` 增加 `subtitle`（二级层次）与 `trailing`（标题行右侧动作位）；`SettingSwitchRow` 由「只有开关是热区」改为整行可点且不小于 48dp；`ChoiceRow` 的下拉触发器改为带容器的 Surface，并在菜单中加粗、高亮当前选中项；新增 `EmptyState` 统一空状态。`LibraryScreen.kt` 把标题区与右侧三个操作图标分组成一个胶囊容器，搜索框改胶囊形，封面批量任务由一行小字改为 `LinearProgressIndicator`，游戏卡片与「最近游玩」横幅加入按压缩放反馈（`animateFloatAsState` + `ripple()`）以区分单击与长按，网格间距全部改用 token。`SettingsScreen.kt` 为分类补摘要行与选中描边；`GameManagement.kt` 的封面操作改为 2×2 等权按钮网格；`CoverSearchDialog.kt` 补空状态并扩大候选卡点击区；`GameArtwork.kt` 与 `LauncherApp.kt` 的圆角和表面色改用 token。

- 2026-12-10：**Majiro 与 CS2 游戏内右键按钮统一**。Majiro 侧在 `Ui.java` 新增 `actionRow()`、`actionBackground()`、`withAlpha()`、`panelPadding()`、`drawerWidth()`，`GameSettingsOverlay.java` 的抽屉行改用 `row(..., emphasized)`；CS2 侧在 `PlayerEngineActivity.java` 新增 `ACTION_ROW_*` 常量与 `addPlaybackAction(..., emphasized)`、`playbackActionBackground()`。两个引擎现在共用同一套行规格：14dp 圆角、52dp 最小高度（原先 Majiro 为 48dp 且文字居中，CS2 为主题默认 `Button`）、18dp 侧边距、起始对齐、标签最多两行加省略号。「游戏内返回（右键）」在两边都是面板里唯一的强调填充行，其余行保持发丝描边，避免两个填充按钮互相抢焦点；强调行的按压 ripple 加强，因为抽屉点击后立即关闭，反馈必须在面板消失前读得到。分辨率稳定性方面，抽屉／侧栏宽度上限由固定值改为可用宽度的 86%，窄屏上仍保留一条可点击关闭的遮罩；侧边距随宽度在 12–20dp 间自适应；标签限两行省略，长文案不会把行高撑乱。右键触发链路（`openOriginalMenu()` / `tapGameInput(handle, 1, 2, 1)`）与按键时序均未改动。

- 2026-12-10：**CS2 集成收据同步**。`engine-cs2/src/main/java/org/catsystem2/player/PlayerEngineActivity.java` 受 `engine-cs2/upstream-host/integration.json` 的 `integrated_host_sha256` 钉住，修改后若不同步收据，`scripts/build/build_shiori_performance.py` 会直接 fail-closed。本次已把该文件的 sha256 更新为新值（`abbc1895…` → `5cc4676a…`），并验证 `pinned_payload()` 与三方合并 `host_files()` 均通过、本地 UI 改动在合并后保留，`scripts/tests/test_cs2_sync.py` 通过。上游 `host_source_hashes` 与 `upstream-host/` 基线未改动。下次 CS2 上游重新出包时，建议执行一次完整 `--sync-cs2` 重新生成收据。

- 2026-12-10：**验证范围**。`:launcher:assembleDebug --offline` 构建通过，两个引擎模块的 Java 编译通过，`scripts/tests/test_cs2_sync.py` 通过。本轮未做真机验证，界面观感与各分辨率下的实际表现需装机确认；未改动游戏资源、译文与存档格式。
