# Shiori · 项目来源与致谢

感谢把脚本指令、封包格式和存档结构一点点整理出来的作者，也感谢长期维护脚本运行时、字体、音视频与图形库的开发者。Shiori 能在同一个书架里启动三种引擎的游戏，离不开这些工作。

## Majiro

[majiro-emulator](https://github.com/jingyueyueyueyue/majiro-emulator) 提供 Android 宿主、脚本解释和存读档支持。

| 项目 | 在 Shiori 中的用途 |
| --- | --- |
| [Lua](https://github.com/lua/lua) · [LuaJIT](https://github.com/LuaJIT/LuaJIT/tree/b82d612fe6d4d9901e63cb9fb9d7ddd201b03180) | 运行播放器的 Lua 脚本。Android 游戏宿主使用 LuaJIT 2.1 ARM64 GC64。 |
| [SDL 3](https://github.com/libsdl-org/SDL/releases/tag/release-3.4.20) | 提供 Android 窗口、输入、音频和显示接口，Majiro 和 EntisGLS 共用这一份 SDL。 |
| [bilibili/ijkplayer](https://github.com/bilibili/ijkplayer) · [Tyranor-Next](https://github.com/SIRENA-Core/Tyranor-Next/tree/42c4fc80ee3d8b94e1a1e60752a882371698ef43/engine/src/main/jniLibs/arm64-v8a) | 影片播放。Java 接口来自 ijkplayer，`libijkplayer.so`、`libijksdl.so` 和 `libijkffmpeg.so` 来自 Tyranor-Next 提供的 ARM64 构建。 |
| [vgmstream](https://github.com/vgmstream/vgmstream) · [mpg123](https://www.mpg123.de/) | 适配部分 PSP 作品的原始音频。 |

感谢 [trigger-segfault/majiro-py](https://github.com/trigger-segfault/majiro-py) 整理 MJO 指令、标志和已知名称。这些材料用于理解脚本格式。

[Majiro 随附许可](engine-majiro/src/main/assets/licenses/) · [脚本参考清单](https://github.com/jingyueyueyueyue/majiro-emulator/blob/main/config/references.lock.json)

## CatSystem2

[CatSystem2-emulator](https://github.com/jingyueyueyueyue/CatSystem2-emulator) 提供 Rust 运行时和 Android 宿主。

| 项目 | 在 Shiori 中的用途 |
| --- | --- |
| [Boa](https://github.com/boa-dev/boa) | 执行游戏中的 JavaScript。 |
| [wgpu](https://github.com/gfx-rs/wgpu) · [ash](https://github.com/ash-rs/ash) · [pollster](https://github.com/zesterer/pollster) | 图形渲染与 Android Vulkan 后端。 |
| [fontdue](https://github.com/mooman219/fontdue) · [ttf-parser](https://github.com/harfbuzz/ttf-parser) | 解析字体轮廓并绘制文字。 |
| [image](https://github.com/image-rs/image) · [Lewton](https://github.com/RustAudio/lewton) · [ogg](https://github.com/RustAudio/ogg) | 读取图像与 Ogg Vorbis 音频。 |
| [FFmpeg](https://github.com/FFmpeg/FFmpeg) | Android 影片解码、画面转换和音频重采样。CS2 使用 [8.0.2](https://ffmpeg.org/releases/ffmpeg-8.0.2.tar.xz) 的独立动态库，与 Majiro 的 IJK 媒体库分开。 |
| [encoding_rs](https://github.com/hsivonen/encoding_rs) · [byteorder](https://github.com/BurntSushi/byteorder) · [flate2](https://github.com/rust-lang/flate2-rs) · [RustCrypto](https://github.com/RustCrypto/block-ciphers) | 文本编码和资源读写。 |
| [Serde](https://github.com/serde-rs/serde) · [serde_json](https://github.com/serde-rs/json) · [Rayon](https://github.com/rayon-rs/rayon) · [libc](https://github.com/rust-lang/libc) · [anyhow](https://github.com/dtolnay/anyhow) · [thiserror](https://github.com/dtolnay/thiserror) | 数据序列化、并行处理、系统接口和错误处理。 |

以下项目提供格式和行为参考，未链接进播放器。感谢 [KatzeSystem2](https://github.com/Alphaly2K/KatzeSystem2)、[FelineSystem2](https://github.com/kokseen1/FelineSystem2)、[TriggersTools.CatSystem2](https://github.com/trigger-segfault/TriggersTools.CatSystem2)、[catsystem-py](https://github.com/trigger-segfault/catsystem-py)、[CatSceneEditor](https://github.com/marcussacana/CatSceneEditor)、[FuckGalEngine](https://github.com/Inori/FuckGalEngine)、[chinesize](https://github.com/regomne/chinesize)、[CatSystem2 Simple Translating Tools](https://github.com/Wolverator/CatSystem2-Simple-Translating-Tools) 和 [FreeMote](https://github.com/UlyssesWu/FreeMote) 的作者与贡献者。

[CS2 随附许可](engine-cs2/src/main/assets/third-party/) · [Rust 依赖版本](https://github.com/jingyueyueyueyue/CatSystem2-emulator/blob/main/simulator/Cargo.lock) · [第三方代码说明](https://github.com/jingyueyueyueyue/CatSystem2-emulator/blob/main/simulator/THIRD_PARTY.md)

## EntisGLS / Cotopha

特别感谢 **理影（Leshade Entis）与 Entis soft.** 开发 EntisGLS 和 Cotopha。感谢 [nL6DHZc3RhMnC/EntisGLS-SDL3](https://github.com/nL6DHZc3RhMnC/EntisGLS-SDL3) 提供 SDL3 启动器和移植基础，感谢 [AetherKiri/AetherEntisGLS](https://github.com/AetherKiri/AetherEntisGLS/tree/f14cf09b84030d74d08f7d2544ad80c571741c2e) 继续完善游戏兼容性。Shiori 在此基础上接入书架、目录访问、存档位置和统一控制面板。[查看本项目的适配代码](engine-entisgls/)。

| 项目 | 在 Shiori 中的用途 |
| --- | --- |
| [Loquaty](https://github.com/leshade/loquaty) · [TinyGLTF](https://github.com/syoyo/tinygltf) · [JSON for Modern C++](https://github.com/nlohmann/json) | SDK 构建依赖、模型格式和 JSON 解析。游戏入口以传统 Cotopha CSX 为主。 |
| [Kirikiri / TJS2 与 Motion 组件](https://github.com/pingpingjinping/kirikiri-web/tree/13dda190f8370d02b6cf59286a088529b355658c) · [Oniguruma](https://github.com/kkos/oniguruma) | 上游移植中用于动态立绘的脚本、正则表达式和动画支持。感谢 W.Dee、Kirikiri Z 和相关移植项目的贡献者。 |
| [Boost](https://github.com/boostorg/boost) · [fmt](https://github.com/fmtlib/fmt) · [spdlog](https://github.com/gabime/spdlog) · [zlib](https://github.com/madler/zlib) | C++ 支持库、文本格式化、日志与压缩数据处理。 |
| [FreeType](https://github.com/freetype/freetype) · [Noto CJK](https://github.com/notofonts/noto-cjk) | 字形绘制与中文字体回退。随附字体是 Noto Serif CJK TC Bold，按 SIL OFL 1.1 分发。 |

EntisGLS SDK 有独立的[使用许可](engine-entisgls/src/main/assets/licenses/entisgls/EntisGLS4.txt)。[其他组件与字体许可](engine-entisgls/src/main/assets/licenses/entisgls/)

EntisGLS version 4.07<br>
Copyright (C) 1998-2025 理影, Entis soft.

Portions of this software are copyright © 2026 The FreeType Project (https://freetype.org). All rights reserved.

## Shiori 书架

感谢 [Kotlin](https://github.com/JetBrains/kotlin)、[kotlinx.coroutines](https://github.com/Kotlin/kotlinx.coroutines) 与 [AndroidX](https://github.com/androidx/androidx) 的开发者。书架使用 Jetpack Compose 和 Material 3，目录访问和生命周期管理使用 AndroidX 组件。[查看依赖版本](gradle/libs.versions.toml)。

感谢为游戏资料和封面检索提供服务的 Bangumi、VNDB 与 DLsite，也谢谢每一位反馈兼容性问题、分享使用经验的玩家。
