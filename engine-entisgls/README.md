# Shiori 的 EntisGLS 适配

Shiori 在独立的 `:gls` 进程中运行传统 Cotopha 游戏，复用 Majiro 已提供的 SDL3。书架和原版游戏共用同一套触屏与键盘映射，系统返回键和鼠标右键打开 Shiori 面板。

- **游戏目录**　从系统文件选择器取得读取权限，按需打开脚本与资源。目录中有多个 EXE 时，会核对配置中的脚本入口，避免《悠之空》等作品被辅助程序干扰。
- **存档**　默认写入应用内部。选择「游戏文件夹」后使用原目录下的 `savedata`，需要文件访问权限。两种位置使用同一游戏标识。
- **适用范围**　需要 Android 10 或更高版本、ARM64 设备。配置、脚本版本和外部插件会影响兼容性。

## 原生代码

感谢 [EntisGLS-SDL3](https://github.com/nL6DHZc3RhMnC/EntisGLS-SDL3) 的 SDL3 移植和 [AetherEntisGLS](https://github.com/AetherKiri/AetherEntisGLS) 的后续维护。本目录的 [shiori-android.patch](shiori-android.patch) 保存相对 [AetherEntisGLS 的 f14cf09](https://github.com/AetherKiri/AetherEntisGLS/commit/f14cf09b84030d74d08f7d2544ad80c571741c2e) 的原生代码与构建改动。SDK 由上游环境提供，遵循原作者的[许可](src/main/assets/licenses/entisgls/EntisGLS4.txt)。

直接构建 Shiori 时使用仓库内的 Android 模块。需要重建原生适配时，在包含两个相邻目录的工作区中执行以下命令，目标目录应为新检出的上游代码。

```powershell
git clone --branch aether https://github.com/AetherKiri/AetherEntisGLS.git EntisGLS-emulator
git -C EntisGLS-emulator checkout --detach f14cf09b84030d74d08f7d2544ad80c571741c2e
git -C EntisGLS-emulator apply --index ../Shiori/engine-entisgls/shiori-android.patch
```

按上游 Android 构建说明生成 ARM64 APK 和同名 `.build.json`。在 Shiori 根目录运行 `python scripts/build/sync_entisgls_shiori.py --sync --apk <APK路径> --ndk <NDK目录>`，同步原生库、文档树接口、字体与许可。`integration.json` 记录对应文件的摘要和共享 SDL 版本校验信息。

[项目来源与致谢](../ACKNOWLEDGEMENTS.md)

EntisGLS version 4.07<br>
Copyright (C) 1998-2025 理影, Entis soft.
