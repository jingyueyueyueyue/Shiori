# Shiori · 栞

在 Android 手机或平板上用同一个书架管理 Majiro 和 CatSystem2 游戏。应用内置两套 ARM64 运行环境，游戏文件由玩家自行准备。

[下载安装包](https://github.com/jingyueyueyueyue/Shiori/releases) · [更新记录](CHANGELOG.md) · 交流群 1104690801

## 开始游玩

1. 点击游戏库右上角的 **＋**。选总目录可扫描子文件夹，选单个游戏可直接导入。
2. 点击封面启动。CatSystem2 需要本地存储路径，首次启动时按提示授予文件访问权限。
3. 长按封面可改名、修正引擎、选择语种、更换封面或单独设置触屏按键和性能浮窗。点击 **保存单游戏设置** 应用。
4. 在游戏中按系统返回键或鼠标右键打开控制面板。要给游戏发送原版右键，选择 **游戏内返回（右键）**。退出当前游戏前会再次确认。

## 书架与游戏内操作

**Shiori 1.5.9（versionCode 22）** 支持从 1.5.8 直接覆盖安装。新版优化了书架滚动时的封面加载，修复了《琉璃交错》反复选章后图像内存持续增长的问题。在 **设置 → 诊断与关于** 查看版本。进入游戏后，按返回键打开面板，选择 **显示性能监控**，轻点浮窗查看引擎耗时和内存详情。

- **书架**　按标题或路径搜索，按引擎和收藏组合筛选。点击排序按钮在名称和最近游玩之间切换。长按卡片进入收藏设置。移出游戏库会清除该项的封面和图标，保留游戏文件与存档。用 **＋** 再次扫描可重新加入。
- **封面与外观**　支持从游戏目录提取、手动选择图片，或通过 Bangumi、VNDB 和 DLsite 搜索。可切换海报和图标、浅色和深色、12 套配色。手动封面优先。
- **控制**　两个引擎共用右键、Enter、Esc、Page Up、Page Down、按住或松开 Ctrl、触屏按键、性能浮窗和系统栏操作。按键含义由游戏脚本决定。非全屏时可以单独隐藏状态栏。
- **游戏功能**　Majiro 提供脚本存读档、设置和翻译，特定 PSP 适配提供专用按键。CatSystem2 提供软键盘，按原版菜单当前可用命令显示设置和消息列表。子页按返回键回到主面板。
- **性能浮窗**　拖动改位置，轻点展开或收起。CPU 是游戏进程占全部逻辑核心的比例，RAM 是系统内存使用率，RSS 是进程驻留内存。功率取放电电流与电压估算的整机值。外接供电单独标记，缺失读数显示 `—`，`~` 表示最近一次有效 GPU 读数。
- **帧率**　CS2 优先显示有实际显示时间戳的 FPS，缺少时间戳时显示提交 FPS。详情中的提交间隔 P95 取最近最多 120 个连续间隔，超过 500 ms 重新积累，满 20 个样本开始显示。Majiro 依据引擎呈现计数显示提交 FPS，详情展示图像缓存和可用的逻辑、交换耗时。

## 文本与存档

两套引擎使用独立的进程和存档目录。Majiro 支持原文、本地汉化和在线翻译。设置中可以配置在线翻译服务和导入私有字体。使用 FONTCHANGER 补丁时，将 ARC、`hook.ini` 与配套 TTF 放在游戏目录，选择自动或本地汉化。CatSystem2 支持自动、日语原文与本地汉化，全局在线翻译在该引擎下读取日语原文。

### 在应用和 PC 存档目录之间切换

长按封面，在 **存档 → 读写位置** 选择 **应用内部**（默认）或 **游戏文件夹**，保存后重新启动游戏。外部读写需要本地存储目录和文件访问权限。隔离测试启动使用独立目录。

- **切换位置**　新选项只决定下次从哪里读写。选择游戏文件夹时，Shiori 直接使用已有的 `save`、`savedata` 或 `save_chs`。多个目录同时存在时，CS2 优先 `save`，Majiro 优先 `savedata`，明确选择本地汉化时 Majiro 优先 `save_chs`。首次创建时分别使用 `save` 和 `savedata`。
- **迁移已有存档**　退出游戏后，点击 **应用 → 游戏** 或 **游戏 → 应用**。核对方向、文件数量与同名冲突后确认。源文件保留，目标目录的同名旧文件归入 `.shiori-backup-*`。迁移完成后按需选择读写位置。
- **CatSystem2**　游戏直接访问 `saveNNNN.dat` 和 `savegen.dat`。鉴赏与全局进度由原版游戏解释。CSG 扩展状态与 `.cs2save` 需要相应的模拟器支持。图片导入使用当前存档位置的图片库，默认为 `imglib`。切换位置时需单独复制图片库。
- **Majiro**　在 **游戏功能 → 读取 PC 原版存档** 选择 `majiro_NNNN.sav`，使用相同脚本版本和补丁。启动时读取 `majiro_system.mss` 的鉴赏标记与 `majiro_readmark.mss` 的匹配行记录。原版剧情恢复需要对应 EXE 和游戏的场景重建回调。
- **Majiro 写回**　游戏目录模式先保存 `Shiori/` 下的完整检查点，再尝试按当前 EXE 的 V1.102–V1.105 版本写回普通槽和系统、已读文件。首次覆盖的旧文件放在 `.shiori-pc-original-*`。不支持的宿主回调、缺失或有歧义的 EXE 会阻止原版写回。原版槽以剧情续读为目标，缩略图和模拟器专属状态保存在 Shiori 检查点内。

单游戏设置按检测到的补丁显示清单版本、资源数量或缺项。Majiro 的 `patches/manifest.json` 优先于 `hook.ini`。CS2 的 `cs2-patches.json` 优先于旧清单 `cs2-localization.json`，剧情编码字段使用 `cp932`、`gbk` 或 `utf8`。

## 构建

在仓库根目录使用 JDK 17、Android SDK 36 和随仓库提供的 Gradle Wrapper。配置 `ANDROID_HOME` 或 `local.properties` 中的 `sdk.dir`。

```powershell
.\gradlew.bat :launcher:assembleDebug :launcher:lintDebug
python -B -X utf8 scripts/tests/test_cs2_sync.py
```

安装包位于 `launcher/build/outputs/apk/debug/launcher-debug.apk`。直接组装使用仓库内的宿主和原生库。维护者从上游更新引擎时，`scripts/build/build_shiori_performance.py` 还需要两个引擎检出、原生工具链、测试样本和构建收据。首次同步 CS2 使用 `--cs2-source` 指定 `simulator/`，用 `--cs2-apk` 指定带配套构建收据的 APK。

## 目录说明

| 目录 | 职责 |
| --- | --- |
| `launcher/` | Compose 书架、扫描、封面、权限、启动与设置 |
| `engine-performance/src/main/java/org/galplayer/controls/` | 双引擎共用的游戏控制面板、触屏按键和鼠标事件处理 |
| `engine-performance/src/main/java/org/galplayer/performance/` | 系统采样、帧率计算和性能浮窗 |
| `engine-majiro/` | [Majiro](https://github.com/jingyueyueyueyue/majiro-emulator) 宿主、Lua、SDL 与原生库 |
| `engine-cs2/` | [CatSystem2](https://github.com/jingyueyueyueyue/CatSystem2-emulator) 宿主、原生库与同步基线 |
| `scripts/build/`、`scripts/tests/`、`scripts/tools/` | 引擎同步与构建、回归测试、设备恢复检查 |

## 兼容性记录

列表涵盖不同版本、平台和测试阶段。Majiro 含 Android 测试，CatSystem2 主要在 Windows 验证，部分条目另有 Android 记录。不同版本、补丁和设备可能影响结果。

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
18. 祝福のカンパネラ（推进测试中）
19. 突然之间发现我已恋上你
20. 秘密游戏：反叛（汉化版 A 线）
21. 灰色的乐园FHD（グリザイア リマスタードボックス スタンダードエディション）
22. 戦国†恋姫X ～乙女絢爛☆戦国絵巻～
23. 战国†恋姬EX一～奥州独眼龙篇
24. 尚有佳蜜伴恋心2（恋ニ、甘味ヲソエテ2）

> 另包含 CatSystem2 官方引擎示例 `cs2_full_v401`（用于基础功能与存读档测试）。
