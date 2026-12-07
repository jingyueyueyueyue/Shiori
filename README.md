# Shiori · 栞

**Shiori · 栞** 是一款面向 **Android 手机和平板** 的视觉小说统一启动器，同时内置 **Majiro** 与 **CatSystem2** 两套开源引擎。

你只需要安装这一个应用，无需额外下载插件或分别安装多个模拟器，就能用一个统一、美观的书架界面管理并直接游玩两类引擎的视觉小说。**本应用不内置任何游戏，游戏本体需自行准备。**


交流群：1104690801

[下载测试安装包（Releases）](https://github.com/jingyueyueyueyue/Shiori/releases)

## 性能更新

- 更新双引擎运行时集成流程，完整合并 CS2 宿主改进并验证库与源码配套关系。
- 优化 Majiro 大场景存档、紧凑函数目录兼容和画页回收，改善菜单与后台恢复稳定性。
- 优化画面提交与字形绘制，减少重复渲染和无效像素处理。
- 加快剧本热指令、字符串和批量数据操作。
- 减少存读档、历史记录和设置页面的重复工作。
- 优化输入响应与系统音效复用，改善操作流畅度。

## 目录说明

- `engine-cs2/upstream-host/`：保存已集成的 CS2 上游宿主基线及逐文件载荷收据；`scripts/build/sync_cs2_shiori.py` 合并完整宿主并校验对应构建的源码一致性，包含帧调度和生命周期变更。
- `scripts/build/build_shiori_performance.py`：双引擎正式同步与打包入口；`scripts/analysis/test_cs2_sync.py` 检查上游完整合并、冲突拦截和载荷损坏检测。
- 2026-12-07：本批 Majiro 源码完整离线回归 204/204 通过，正式运行时与 Android 库已同步；《琉璃交错》独立包的 202 个游戏文件与原锁定清单一致。Shiori 仍为 1.5.3，内部版本号升为 13。

- 2026-12-07：Majiro 大场景存档改为有界分块导出，同时补齐紧凑函数目录的原版存档导入和旧帧诊断路径，修复共享透明蒙版的漏回收；正式构建核对包内 Lua、原生库及原签名。根工作区 `scripts/build/build_shiori_performance.py` 新增大场景冷读／原版帧回归门禁，并按收据哈希固定已集成的 CS2 宿主和运行库，避免临时构建文件清理后不能重建。详细问题和验证边界见 `D:/MajiroWorkspace/reports/majiro_performance_review_20261207.md`；本次没有改译文或操作平板。

- `scripts/build/build_rurinokasane.py` 已加入双 Lua 运行时的 106 项菜单/跨脚本回调回归。2026-12-06 的《琉璃交错》独立包已在 `D:/MajiroWorkspace/output/rurinokasane/` 原位更新，202 个游戏文件均符合原清单，固定本地汉化模式及原签名保持；包内修复和旧回执归档于 `D:/MajiroWorkspace/archive/2026-12/20261206_rurinokasane_callback_repair/`。平板实测由用户进行。

- 2026-12-06：Majiro 菜单回调和跨脚本调用已改用 VM 的紧凑函数索引，修复 `majiro_input.lua:218` 的空函数表崩溃。对应宿主回归 `test_compact_area_callbacks.py`（106 项）已加入 `D:/MajiroWorkspace/scripts/build/build_shiori_performance.py`，正式构建在同步运行时资源后执行检查。增量 APK 仅替换两份 Lua 文件，交付与应用数据核对记录位于 PSP 工作区的 `archive/2026-12/20261206_area_callback_repair/`。
- `scripts/build/build_narcissu.py` 同样在构建前执行这 106 项回调回归；水仙独立 APK 的两份 Lua 资源已与 Shiori 使用相同修复。2026-12-06 的独立包核对及更新记录位于 PSP 工作区 `archive/2026-12/20261206_standalone_callback_repair/`，正式成品位于该工作区 `output/narcissu-release/`。

- `scripts/analysis/verify_android_resume.py`：从后台恢复已打开的静止场景，核对实际屏幕、帧提交、渲染错误、进程及存档身份；支持桌面入口和 MIUI 最近任务的实际卡片选择，游戏内不发送点击。回归证据按日期归入 `archive/`。

- `launcher/`：启动器界面。
- `engine-majiro/`、`engine-cs2/`、`engine-performance/`：引擎与性能模块。
- `narcissu/`：水仙应用。
- `rurinokasane/`：《琉璃交错～妹物语~》独立汉化版应用；原游戏图标适配 Android 自适应遮罩，包内资源直接读取。构建入口 `scripts/build/build_rurinokasane.py` 核对上层 `localization/rurinokasane/android-package-lock.json` 和已验收的 Shiori 1.5.3 引擎，固定本地汉化并关闭语种切换。
- `scripts/build/`、`scripts/analysis/`：构建与分析脚本。
- `output/`、`archive/`：产物与归档。

《琉璃交错～妹物语~》正式重建命令为 `python -B -X utf8 scripts/build/build_rurinokasane.py`。首次选定资源时使用 `--pin-inputs` 创建锁定清单，已有锁时拒绝覆盖；常规重建逐文件核对汉化资源并沿用已验收引擎。汉化模式由应用清单固定，缺少补丁时直接报错，设置面板隐藏语种切换。`scripts/analysis/verify_rurinokasane_android.py --apk <APK> --serial <设备>` 核对安装哈希、两次启动、固定语种、直接读取 APK、存档身份及桌面恢复；不发送游戏内输入。GPU 启动验收检查实际截图及呈现计数，不依赖仅 CPU 路径才有的屏幕纹理。

2026-12-05：同步修复 Majiro 从后台返回后灰屏、必须点击才显示的问题。`GameActivity` 在 `onResume` 和重新获焦时经 `GameBridge` 提交专用重绘位，原生宿主屏蔽该位的游戏输入含义；共享 EGL 渲染器使用 SDL 窗口当前的表面，避免最近任务恢复后引用已销毁的表面。源码与完整宿主工程同步。正式构建入口为上层 `scripts/build/build_shiori_performance.py`，核对完整原生库收据并验证生命周期接入；Shiori 仍保持 1.5.3 / versionCode 12，仅替换既有发布的 APK 附件。

水仙独立版为 1.0.1 / versionCode 2。成功读取持久化缓冲区后恢复独立存档目录数组，保持原有存档身份；对应移植生成器和 99 槽冷读检查位于 PSP 水仙工作区。`scripts/build/build_narcissu.py` 按实际 APK 元数据记录版本。当前内置脚本使用完整 PSP display/vtimer ABI，必须与完整宿主配套，不可使用精简 RTC 运行库。未修改译文。

本轮最终 APK 已在小米平板验证：两应用各完成 GPU、CPU 各 3 次最近任务恢复，全部保持同进程、同存档身份、同画面且无新增渲染错误，恢复后没有点击游戏区域。独立版实际冷启动显示原存档并加载到原场景。发布及验收回执为上层 `reports/majiro_save_resume_20261205.json`；GitHub v1.5.3 的标题、说明、标签和目标提交保持不变。

## 为什么选择 Shiori？

- **内置双引擎，互不干扰**：直接打包了完整的 [Majiro](https://github.com/jingyueyueyueyue/majiro-emulator) 与 [CatSystem2](https://github.com/jingyueyueyueyue/CatSystem2-emulator) 运行环境，分别运行在独立进程（`:game` 与 `:cs2`）中。游戏存档目录各自独立保存，老玩家原有的存档不会丢失或冲突。
- **自动识别与双模式扫描**：
  - 支持「扫描总目录（含子文件夹）」批量导入，也支持「单独添加游戏文件夹」。
  - 自动识别游戏属于 Majiro 还是 CatSystem2，支持按引擎筛选与按游戏名/目录搜索；识别有偏差时也可长按手动切换引擎。
- **精美海报书架与联网封面**：
  - 采用 Jetpack Compose（Material 3）界面，自动适配手机竖屏/横屏与平板大屏布局，顶部可展示「最近游玩」续玩卡片。
  - 自动读取游戏目录中的 `.exe` 图标、`.ico` 图标与 `startup.xml` 标题，并支持通过 **Bangumi、VNDB、DLsite** 自动或手动匹配高清竖版封面（默认开启敏感封面模糊保护）。
- **细致的单游戏管理与安全移除**：
  - 长按任意游戏卡片即可单独设置显示名称、更换封面、切换文本/语种模式、开启触屏快捷键或性能监控浮窗。
  - 支持「移出游戏库（不删除游戏文件）」，只会清理启动器列表和封面缓存，**绝不会删除设备上的游戏文件夹和存档**。
  - 返回 Shiori、扫描或刷新时，会自动核对已登记的游戏目录。确认文件夹已删除后，自动清理残留游戏卡片、封面和图标；读取权限或文件提供器暂时异常时保留条目。
- **丰富外观与实用工具**：
  - 支持浅色 / 深色 / 跟随系统模式，内置 **12 套主题配色**（经典蓝、靛青、紫罗兰、樱花粉、森林绿等），可切换 3:4 竖版海报或紧凑图标卡片。
  - 双引擎共用**性能监控浮窗**开关（FPS / GPU / CPU / RAM / PWR），支持 Majiro 在线翻译接口加密配置与私有字体导入，并可一键导出双引擎诊断日志 ZIP。

## 使用方法

1. 安装并打开 Shiori，点击右上角 **`+`** 选择：
   - **扫描游戏目录（含子文件夹）**：适合把多个游戏放在同一个总目录下统一导入；
   - **单独添加游戏文件夹**：适合快速导入单个游戏。
2. 如游戏库中包含 CatSystem2 游戏，请按页面提示授予「所有文件访问」权限（用于以本地路径直接读取游戏资源）。
3. 点击封面即可开始游玩；长按游戏卡片可修改封面、标题或单独覆盖设置。
4. 游玩 CatSystem2 游戏时，按 Android 返回键打开「游戏控制」。选择「沉浸全屏」可隐藏状态栏和导航栏，也可在窗口模式下单独切换「隐藏状态栏」。

> 说明：在线翻译功能目前仅在 **Majiro** 引擎游戏中生效；CatSystem2 游戏选择在线翻译时会自动回退为日语原文。

## 已测试游戏汇总（共 37 款）

以下汇总了底层两个模拟器目前已经验证测试过的游戏，供参考兼容情况（不同版本、汉化补丁与设备表现可能存在差异）：

### Majiro 引擎已测试游戏（17 款 · Android 实机测试）

1. Amber Quartz
2. 僕がサダメ 君には翼を
3. Happy Princess
4. Idol ☆ Revolution
5. 痴漢貴族
6. まじかるカナン２
7. おーぱんつ
8. Reconquista
9. ルリのかさね ～いもうと物語り～
10. Switch!! ～ボクがナツに想うこと～
11. White ～blanche comme la lune～
12. Narcissu 姫子篇
13. Narcissu アイリス
14. Narcissu 1st & 2nd
15. Narcissu 菫
16. Narcissu Zero
17. そして煌めく乙女と秘密^5

### CatSystem2 引擎已测试游戏（23 款 · PC 端主测，Android 持续适配中）


1. ネコぱら vol.3（NEKOPARA Vol.3 Steam 版）
2. Happiness！2 樱花盛典
3. ISLAND
4. Yukikoi Melt
5. うたてめぐり
6. ここから夏のイノセンス！
7. カミカゼ☆エクスプローラー!
8. ツナバン らぶみくす
9. 尚有佳蜜伴恋心（恋ニ、甘味ヲソエテ）
10. 戦国天使ジブリール
11. 未来ラジオと人工鳩
12. 果つることなき未来より
13. 灰色的乐园 v1（グリザイアの楽園）
14. 灰色的果实（グリザイアの果実）
15. 灰色的迷宫（グリザイアの迷宮）
16. 牛顿与苹果树
17. 白昼夢の青写真
18. 祝福のカンパネラ（推进测试中）
19. 突然之间发现我已恋上你
20. 秘密游戏：反叛（汉化版 A 线）
21. 灰色的乐园FHD（グリザイア リマスタードボックス スタンダードエディション）
22. 戦国†恋姫X ～乙女絢爛☆戦国絵巻～
23. [战国†恋姬EX一～奥州独眼龙篇](https://www.moyu.moe/galgame/2445?tab=resource)（盒装版，Android 平板序章与后续剧情实测）

> 另包含 CatSystem2 官方引擎示例 `cs2_full_v401`（用于基础功能与存读档测试）。

## 相关项目

- Majiro 引擎：[jingyueyueyueyue/majiro-emulator](https://github.com/jingyueyueyueyue/majiro-emulator)
- CatSystem2 引擎：[jingyueyueyueyue/CatSystem2-emulator](https://github.com/jingyueyueyueyue/CatSystem2-emulator)
