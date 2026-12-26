# Shiori · 栞

Shiori 是一款 Android 视觉小说启动器，内置 **Majiro、CatSystem2 和 EntisGLS** 三个引擎。选择本地游戏目录即可导入，无需把整份游戏复制到应用里。请自行准备游戏文件。

[下载 Shiori 1.6.2](https://github.com/jingyueyueyueyue/Shiori/releases/download/v1.6.2/Shiori-1.6.2.apk) · [更新记录](CHANGELOG.md) · [优化审计](OPTIMIZATION_AUDIT.md) · [项目来源与致谢](ACKNOWLEDGEMENTS.md) · 交流群 1104690801

## 从书架开始

1. 在游戏库点 **＋**。选择总目录可扫描其中的游戏，也可以直接选一个游戏文件夹。
2. 轻点封面启动。长按封面可以改名、更换封面、指定引擎，或单独设置触屏按键、性能浮窗和存档位置。修改后点 **保存单游戏设置**。
3. 在游戏中按系统返回键或鼠标右键打开控制面板。要打开游戏自己的右键菜单，选择 **游戏内返回（右键）**。面板还提供 Enter、Esc、Page Up、Page Down 和按住或松开 Ctrl，具体行为由游戏决定。

## 选择引擎

安装包适用于 **ARM64** 设备，可从 1.6.1 覆盖安装。安装前请保存进度并退出游戏。

| 引擎 | 最低系统 | 使用提示 |
| --- | --- | --- |
| [Majiro](https://github.com/jingyueyueyueyue/majiro-emulator) | Android 8.0 | 支持原文、本地汉化和在线翻译，可导入字体和读取兼容的 PC 存档。 |
| [CatSystem2](https://github.com/jingyueyueyueyue/CatSystem2-emulator) | Android 8.0 | 选择本地存储目录，按提示授予文件访问权限。支持原文、本地汉化、软键盘和原版菜单命令。 |
| [EntisGLS](engine-entisgls/) | Android 10 | 适用于传统 Cotopha 游戏。语言和字体由游戏管理。可直接读取已授权的游戏目录。 |

### 用 EntisGLS 启动游戏

Shiori 1.6.0 已内置 EntisGLS，无需另装启动器。导入时选择包含主程序和资源的游戏根目录，保留原有子目录结构。书架支持按 **EntisGLS** 筛选。若引擎识别有误，长按封面选择 **强制 EntisGLS**。

以《悠之空》为例，选择包含 `haruka.exe`、`system` 和 `.noa` 资源包的文件夹。Shiori 会从 EXE 里读取配置并核对剧情入口，不执行 Windows 程序。多个启动程序共存时，优先使用能找到脚本的入口。

## 书架与显示

- 按标题或路径搜索，按引擎和收藏筛选，按名称或最近游玩排序。移出书架会保留游戏文件与存档，之后可用 **＋** 重新加入。
- 可从游戏目录提取封面、手动选图，或通过 Bangumi、VNDB 和 DLsite 搜索。手选封面优先。书架支持海报和图标两种布局、浅色和深色模式，以及 12 套配色。
- 在控制面板中选择 **显示性能监控**，拖动浮窗调整位置，轻点查看帧率、内存和引擎耗时。可切换沉浸全屏，也可在窗口模式下单独隐藏状态栏。

## 存档与汉化

长按封面，在 **存档 → 读写位置** 选择 **应用内部**（默认）或 **游戏文件夹**。保存后重新启动游戏。切换位置不会自动搬移文件，外部读写需要可写的本地目录和文件访问权限。

- **EntisGLS**　要接着独立版的进度玩，请选择 **游戏文件夹**，使用原有的 `savedata`。暂不支持从面板迁移存档。
- **Majiro 与 CatSystem2**　游戏目录模式会查找已有的 `save`、`savedata` 或 `save_chs`。CS2 优先使用 `save`，Majiro 优先使用 `savedata`，选择本地汉化时优先使用 `save_chs`。
- **迁移 Majiro 或 CatSystem2 存档**　退出游戏后，点击 **应用 → 游戏** 或 **游戏 → 应用**。核对方向、文件数量与同名冲突后确认。源文件保留，目标目录的同名旧文件归入 `.shiori-backup-*`。迁移完成后按需选择读写位置。
- **CatSystem2**　游戏直接访问 `saveNNNN.dat` 和 `savegen.dat`。鉴赏与全局进度由原版游戏解释。CSG 扩展状态与 `.cs2save` 需要相应的模拟器支持。图片导入使用当前存档位置的图片库，默认为 `imglib`。切换位置时需单独复制图片库。
- **Majiro**　在 **游戏功能 → 读取 PC 原版存档** 选择 `majiro_NNNN.sav`，使用相同脚本版本和补丁。启动时读取 `majiro_system.mss` 的鉴赏标记与 `majiro_readmark.mss` 的匹配行记录。原版剧情恢复需要对应 EXE 和游戏的场景重建回调。
- **Majiro 写回**　游戏目录模式先保存 `Shiori/` 下的完整检查点，再尝试按当前 EXE 的 V1.102–V1.105 版本写回普通槽和系统、已读文件。首次覆盖的旧文件放在 `.shiori-pc-original-*`。不支持的宿主回调、缺失或有歧义的 EXE 会阻止原版写回。原版槽以剧情续读为目标，缩略图和模拟器专属状态保存在 Shiori 检查点内。

单游戏设置按检测到的补丁显示清单版本、资源数量或缺项。Majiro 的 `patches/manifest.json` 优先于 `hook.ini`。CS2 的 `cs2-patches.json` 优先于旧清单 `cs2-localization.json`，剧情编码字段使用 `cp932`、`gbk` 或 `utf8`。

使用 Majiro 的 FONTCHANGER 补丁时，将 ARC、`hook.ini` 与配套 TTF 放在游戏目录，选择自动或本地汉化。在线翻译仅用于 Majiro。

## 构建与目录说明

使用 JDK 17、Android SDK 36 和仓库内的 Gradle Wrapper。配置 `ANDROID_HOME` 或在 `local.properties` 中设置 `sdk.dir`，然后运行 `.\gradlew.bat :launcher:assembleDebug`。APK 位于 `launcher/build/outputs/apk/debug/`。

开发者可运行 `python -B -X utf8 scripts/analysis/android_measurement.py protocol` 查看 Android 只读采集与基线比较协议。

| 目录 | 内容 |
| --- | --- |
| `launcher/` | 书架、扫描、封面、权限与启动设置 |
| `engine-performance/` | 三个引擎共用的控制面板、触屏按键和性能浮窗 |
| `engine-majiro/` | Majiro 宿主、Lua 脚本、SDL 和原生库 |
| `engine-cs2/` | CatSystem2 宿主、媒体组件和原生库 |
| [`engine-entisgls/`](engine-entisgls/) | EntisGLS 宿主、原生适配补丁、字体和许可 |
| `scripts/build/`、`scripts/analysis/` | 引擎同步、构建与集成检查 |

## 游戏兼容性记录

同一作品的发行版、补丁和脚本版本可能不同。下列记录按引擎整理。

### Majiro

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
18. 片羽 ―An' call Belle―
19. すみれ（堇色）
20. 雨的边缘
21. ねこねこファンディスク
22. ねこねこファンディスク４

### CatSystem2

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
18. 祝福のカンパネラ
19. 突然之间发现我已恋上你
20. 秘密游戏：反叛（汉化版 A 线）
21. 灰色的乐园FHD（グリザイア リマスタードボックス スタンダードエディション）
22. 戦国†恋姫X ～乙女絢爛☆戦国絵巻～
23. 战国†恋姬EX一～奥州独眼龙篇
24. 尚有佳蜜伴恋心2（恋ニ、甘味ヲソエテ2）

### EntisGLS

以下作品的目录可由书架识别。实际游玩范围取决于脚本版本、资源包和原作使用的插件。依赖特定 Windows 插件的功能可能不可用。

1. 悠之空（ハルカナソラ）
2. 哥哥，禁止使用右手！
3. 哥哥，禁止使用右手！2
4. 哥哥共享
5. 亲吻魔王与红茶
6. 恋色マリアージュ
7. 圣诞全☆夏天（请选择 `Galette/santaful` 目录）
8. お家に帰るまでがましまろです
9. Study § Steady
10. 见习恋人 2

## 致谢

感谢 [EntisGLS-SDL3](https://github.com/nL6DHZc3RhMnC/EntisGLS-SDL3) 和 [AetherEntisGLS](https://github.com/AetherKiri/AetherEntisGLS) 的作者及贡献者，为 Shiori 接入第三套引擎打下基础。也感谢为脚本、字体、音视频和图形渲染提供实现与格式资料的开发者。[查看各引擎使用的开源库与参考项目](ACKNOWLEDGEMENTS.md)。

EntisGLS version 4.07<br>
Copyright (C) 1998-2025 理影, Entis soft.
