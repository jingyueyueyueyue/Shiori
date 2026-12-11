# Shiori · 栞

**Shiori · 栞** 是一款面向 **Android 手机和平板** 的视觉小说统一启动器，同时内置 **Majiro** 与 **CatSystem2** 两套开源引擎。

你只需要安装这一个应用，无需额外下载插件或分别安装多个模拟器，就能用一个统一、美观的书架界面管理并直接游玩两类引擎的视觉小说。**本应用不内置任何游戏，游戏本体需自行准备。**


交流群：1104690801

[下载测试安装包（Releases）](https://github.com/jingyueyueyueyue/Shiori/releases)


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

Majiro 引擎可直接读取 SUMIRE／煌乙女所用的 FONTCHANGER 替字汉化：保留原 PC 补丁的 ARC、hook.ini 和配套 TTF，选择“自动”或“本地汉化”即可读取，无需转换脚本或安装 Windows 字体。首批支持日文代码页（CHARSET=128）的常见配置；已有模拟器专用补丁优先。本项自 1.5.5 起随安装包提供。

1.5.6（versionCode 19）汇总三项 SUMIRE 修复：存档／读档菜单缩略图允许原版透明度 `-1`；隐藏菜单项的 `0×0` 画页按原 EXE 提升为 `1×1`；读档前重建紧凑脚本丢失的 `positions` 惰性索引，避免 `checkpoint source position missing`。正式打包保留原 EXE 像素对照、双 Lua 重放、42 组画页尺寸对照和真实菜单导航回放。

本轮同时优化转场与场景整理：Majiro 对同页、同坐标、1:1 原尺寸、无旋转且无蒙版的 32 位 `modify` 跳过整页快照，GPU 分派避免因此物化待合成页；对 SUMIRE 实际使用的跨页、非等比、零旋转仿射拷贝，将纵向采样与源行检查提升到行外，保留原除法、`floor` 和混合顺序。CS2 在深度索引完整后复用平面注册关系，不再为每次场景捕获重建集合。专项以旧算法逐像素／逐顺序对拍，并记录桌面优化前后中位数与 P95；这些数据不代替 Android 真机转场采样。CS2 更新继续核验完整宿主、原生库、签名及 16 KiB 对齐。

工作区 `scripts/build/install_shiori_verified.py` 可依据成功构建收据覆盖安装，安装前备份指定游戏数据，安装后逐文件确认存档与设置未变；安装证据保存至工作区日期归档。

1.5.7 同号更新（2026-12-12，versionCode 仍为 20）：Majiro 已读标记按原版的脚本行位图保存，有原生行号时不再重复记录每条文本偏移；系统档在有变化、画面稳定时增量提交，定时提交至少间隔 30 秒，保存、切后台及正常退出及时提交。兼容旧档并安全去除已证明重复的标记，未变字段与位图对象继续复用。输入补齐原版 PageUp／PageDown、按键释放等待与中键，恢复 SUMIRE 自动播放的 PageDown 取消路径。SUMIRE 原脚本的 Auto 按钮只开启自动阅读；需要取消时可按系统返回键打开侧栏，再选“返回上一层（右键）”，更新后也可用侧栏 PageDown。该轮通过电脑端原版对照及真实脚本回放，Android 卡顿改善幅度仍需实机采样确认。

1.5.7（versionCode 20）同步两个引擎的优化，并统一启动器与游戏内界面。Majiro 取自引擎仓库 `3d86900`：GLES 复用驻留纹理，内容不变时跳过上传、局部差异只更新对应矩形；翻页时的存档点只在内存保留页快照，保存或导出时先比对绘图日志、必要时才写出像素，例行 Lua 回收移到逻辑线程；SUMIRE 的正文等待由输入和语音完成事件唤醒，普通画面在 Android 显示回调中呈现并与下一次逻辑更新并行；菜单消费方向键边沿，松开后不再连续切换；使用 WAV／OGG 文件名的原版 CRI 音频按头部识别后交给 CRI 解码器，修复《水仙》PSP 2× 的启动音乐。CatSystem2 取自引擎仓库 `2843174` 的 release 构建：在完成帧复用、E-mote 合批、脏瓦片上传、共享文件路由和后台存档压缩之上，剧情历史改为分段附件增量追加，E-mote 冷模型与预载接入共享优先级队列，原生文字与 Movie Plane 复用纹理槽，电影暂停、恢复和音频焦点切换等待后台回执。启动器统一按钮、间距与圆角，修正深色模式下卡片文字不可读，Majiro 的悬浮球改为返回键或右键划出的侧边设置栏。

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
18. 片羽
19. 片羽 ―An' call Belle―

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

## 源码结构

公开仓库只包含启动器、内置的两套引擎和通用构建脚本。

| 目录 | 说明 |
| --- | --- |
| `launcher/` | Compose 书架界面、游戏库、封面与设置 |
| `engine-majiro/`、`engine-cs2/` | 内置的双引擎（Java 宿主、Lua 运行时和 ARM64 原生库），由 `scripts/build/` 从两个引擎仓库同步 |
| `engine-performance/` | 双引擎共用的性能监控组件 |
| `scripts/build/` | `sync_cs2_shiori.py`（同步 CS2 宿主与库）和 `build_shiori_performance.py`（正式构建入口） |
| `scripts/tests/`、`scripts/tools/` | 引擎同步校验与真机检查 |
| `CHANGELOG.md` | 按日期记录启动器与内置引擎的改动 |

单游戏独立包（例如《水仙》《琉璃交错》）属于工作区里的游戏工程，不是 Shiori 源码。它们作为本地 Gradle 模块存在时，由不进仓库的 `standalone.settings.gradle.kts` 挂载：

```kotlin
include(":narcissu", ":rurinokasane")
project(":narcissu").projectDir = file("../workbench/standalone/narcissu/module")
project(":rurinokasane").projectDir = file("../workbench/standalone/rurinokasane/module")
```

`build_shiori_performance.py` 按 `D:\MajiroWorkspace` 的布局查找同级目录：本仓库位于 `Shiori\`，Majiro 源码位于 `.workbuddy\majiro-psp-platform\`，CS2 源码位置记录在 `engine-cs2/upstream-host/integration.json`。
## 存档空间优化（2026-12-09）

- `player/runtime/majiro_store_gc.lua`（Shiori 位于 `engine-majiro/src/main/assets/runtime/`）按全部存档身份索引验证引用，再分批回收失效块与缩略图。损坏／缺失对象会停止清理；不会清空用户有效槽位。
- Android `SaveChunkIO.java` 在磁盘透明压缩新块并逐批压缩旧有效块，保持 Lua 字节和 SHA-256 内容地址，兼容旧明文块；旧版应用不支持读取新压缩块。
- Majiro `storage_format=3` 只保留可验证的资源／绘制候选及必要 VM 状态，写槽前比较完整页面指纹，失败保留像素；旧槽自动原子迁移。进度使用独立稀疏位图对象，图形按页面边界分块；外部导存档使用 schema 2 并兼容 schema 1。
- 2026-12-10 源码继续更新为 `storage_format=4`：剧情槽移除当前系统变量／注册表的无效副本，以及系统档中已有的已读标记；微小图形对象合并写入，降低 Android 文件分配与索引开销。旧槽独有标记、完整回看、动态像素回退和外部档自包含行为保留，格式 3 逐槽自动迁移。`test_save_slot_compaction.py` 已纳入 Shiori、琉璃及水仙构建门禁，本项尚未重打 APK。
- CS2 通用 `.cs2save` 使用带长度和校验值的 zlib 封装，读取或列出旧 JSON 档时自动原子迁移；只读目录保留旧档并在后续读取重试。原生 CSS／CSG 继续使用原有记录和压缩语义。
- 引擎 `scripts/tests/test_save_maintenance.py`、`SaveChunkIOChecks.java` 和 `test_save_upgrade.py` 进入集中验收；Shiori／琉璃直装构建执行相同门禁。调试和验证输出直接归入当月 `archive/`。

## 界面与交互优化（2026-12-10）

本轮只调整界面层与游戏内抽屉的呈现，功能逻辑、扫描／封面／存档／翻译等行为均未改动。改动尚未随版本发布，完整记录见 `CHANGELOG.md`。

- **启动器设计 token**：新增 `launcher/src/main/java/org/galplayer/launcher/ui/DesignTokens.kt`，把间距（`Space`）、圆角（`Radius`）、最小触控高度（`MinTouchTarget`）和卡片／描边／强调色（`ShioriTones`）收口为单一来源。此前各页面各自硬编码 dp 值，同一个「卡片」角色在书架、设置和单游戏面板里并不一致。
- **层次与可读性**：`LauncherTheme.kt` 增加统一的 `Shapes` 与 `Typography`（收紧中文长标题行高），并导出 `SectionTitleStyle` / `SupportingTextStyle`；`SectionCard` 增加副标题与标题行右侧动作位，设置分类在平板双栏下带摘要行并高亮选中项。
- **交互反馈**：游戏卡片与「最近游玩」横幅加入按压缩放反馈；封面批量任务从一行小字改为进度条；`SettingSwitchRow` 改为整行可点（原先只有开关本身是热区）；`ChoiceRow` 的下拉触发器改为带容器的按钮并在菜单中标出当前项；封面搜索补充空状态。
- **间距与一致性**：书架网格、搜索框、筛选 chip、单游戏面板的封面按钮（改为 2×2 等权网格）、导航栏与卡片圆角全部改用 token，不再出现同角色不同尺寸。
- **双引擎右键按钮统一**：Majiro（`Ui.java`、`GameSettingsOverlay.java`）与 CS2（`PlayerEngineActivity.java`）的游戏内抽屉改用同一套行规格——14dp 圆角、52dp 最小高度、18dp 侧边距、起始对齐、标签最多两行加省略号。「游戏内返回（右键）」在两个引擎中都是面板里唯一的强调填充行；按压 ripple 在强调行上加强，因为抽屉点击后立即关闭。
- **分辨率稳定性**：抽屉／侧栏宽度上限由固定值改为可用宽度的 86%，窄屏上仍保留一条可点击关闭的遮罩；侧边距随宽度在 12–20dp 间自适应；标签限两行省略，长文案不会撑乱行高。
- **CS2 收据同步**：`PlayerEngineActivity.java` 受 `engine-cs2/upstream-host/integration.json` 的 `integrated_host_sha256` 钉住，本次已同步更新该文件哈希，`pinned_payload()` 与三方合并 `host_files()` 均通过；下次 CS2 上游重新出包时建议执行一次完整 `--sync-cs2` 重新生成收据。
- **验证范围**：`:launcher:assembleDebug --offline` 构建通过，`scripts/tests/test_cs2_sync.py` 通过；本轮未做真机验证，界面观感与各分辨率实际表现需装机确认。

