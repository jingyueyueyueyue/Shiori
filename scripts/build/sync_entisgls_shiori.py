"""Refresh the in-tree GLS payload from a verified standalone build, or verify the pins."""
import argparse
import hashlib
import json
import os
from pathlib import Path
import subprocess
import tempfile
import zipfile

APP = Path(__file__).resolve().parents[2]
MODULE = APP / "engine-entisgls"
MAIN = MODULE / "src/main"
PIN = MODULE / "integration.json"
ABI = "arm64-v8a"
LIB = f"jniLibs/{ABI}/"
SDL = APP / "engine-majiro/src/main" / LIB / "libSDL3.so"
JAVA = "java/io/entisgls/launcher/sdl/DocumentTreeAccess.java"
ASSETS = ("fonts/NotoSerifCJKtc-Bold.otf", "fonts/provenance.json",
          "compatibility/study-steady-r18.xml", "licenses/FONT-CREDITS.txt",
          "licenses/FreeType-FTL.txt", "licenses/FreeType-LICENSE.txt",
          "licenses/FreeType-THIRD-PARTY.txt", "licenses/NotoSerifCJKtc-OFL.txt")
VENDOR_NOTICES = {
    "Kirikiri.txt": "kirikiroid2/LICENSE",
    "Loquaty.txt": "official-loquaty/LICENSE",
    "TinyGLTF.txt": "official-tinygltf/LICENSE",
    "Oniguruma.txt": "motion-deps/oniguruma/COPYING",
    "Boost.txt": "motion-deps/licenses/boost-locale.txt",
    "fmt.txt": "motion-deps/licenses/fmt.txt",
    "spdlog.txt": "motion-deps/licenses/spdlog.txt",
}


def digest(data):
    return hashlib.sha256(data).hexdigest()


def checked_payload():
    pin = json.loads(PIN.read_text(encoding="utf8"))
    actual = {p.relative_to(MAIN).as_posix() for folder in ("assets", "jniLibs")
              for p in (MAIN / folder).rglob("*") if p.is_file()} | {JAVA}
    if actual != pin["files"].keys():
        raise ValueError("Unexpected EntisGLS file list")
    payload = {}
    for name, expected in pin["files"].items():
        data = (MAIN / name).read_bytes()
        if name == JAVA:
            data = data.replace(b"\r\n", b"\n")
        if digest(data) != expected:
            raise ValueError("EntisGLS pin mismatch: " + name)
        if name != JAVA:
            payload[name.replace("jniLibs/", "lib/")] = data
    if digest(SDL.read_bytes()) != pin["sdl_sha256"]:
        raise ValueError("Check the shared SDL exports again with --sync")
    return pin, payload


def sync(apk, source, ndk):
    receipt = json.loads(apk.with_suffix(".build.json").read_text(encoding="utf8"))
    if (receipt["apk_sha256"] != digest(apk.read_bytes()) or receipt["game_resources_bundled"]
            or not receipt["elf_16k_compatible"] or receipt["package"] != "io.entisgls.launcher"):
        raise ValueError("Invalid EntisGLS build receipt")
    host, = (ndk / "toolchains/llvm/prebuilt").glob("*")
    def tool(name):
        return host / "bin" / ("llvm-" + name + (".exe" if os.name == "nt" else ""))
    def symbols(path, flag):
        lines = subprocess.check_output([tool("nm"), "-D", flag, "--format=just-symbols", path], text=True)
        return {s.replace("@@", "@") for s in lines.splitlines()}
    payload = {JAVA: (source / "apps/android" / JAVA).read_bytes().replace(b"\r\n", b"\n"),
               "assets/licenses/entisgls/EntisGLS4.txt": (source / "EntisGLS/license.txt").read_text(
                   encoding="cp932").encode("utf8")}
    vendor = source / "vendor"
    for name, path in VENDOR_NOTICES.items():
        notice = (vendor / path).read_text(encoding="utf-8-sig")
        payload["assets/licenses/entisgls/" + name] = notice.encode("utf8")
    header = (vendor / "official-tinygltf/json.hpp").read_text(encoding="utf8")
    notice, end, _ = header.partition("*/")
    if not end or "Niels Lohmann" not in notice or "Permission is hereby" not in notice:
        raise ValueError("Check the license in TinyGLTF's bundled json.hpp")
    payload["assets/licenses/entisgls/nlohmann-json.txt"] = (notice.removeprefix("/*").strip() + "\n").encode("utf8")
    with zipfile.ZipFile(apk) as z, tempfile.TemporaryDirectory() as tmp:
        for name in ASSETS:
            payload["assets/" + name.replace("licenses/", "licenses/entisgls/")] = z.read("assets/" + name)
        for lib in receipt["native_libraries"]:
            name = lib["file"]
            if name not in ("libmain.so", "libc++_shared.so"):
                continue
            data = z.read(f"lib/{ABI}/{name}")
            if digest(data) != lib["sha256"] or lib["min_load_alignment"] < 16384:
                raise ValueError("Unverified GLS library " + name)
            path = Path(tmp) / name
            path.write_bytes(data)
            subprocess.run([tool("strip"), "--strip-unneeded", path], check=True)
            payload[LIB + name] = path.read_bytes()
        core = Path(tmp) / "libmain.so"
        exports = symbols(core, "--defined-only")
        if not {"SDL_main", "Java_io_entisgls_launcher_sdl_EntisGameActivity_nativePresentedFrames"} <= exports:
            raise ValueError("Missing EntisGLS entry point or frame counter")
        required = {s for s in symbols(core, "--undefined-only") if s.startswith("SDL_")}
        missing = required - symbols(SDL, "--defined-only")
        if missing or not required or "--local-saves" not in (source / "apps/launcher/main.cpp").read_text(encoding="utf8"):
            raise ValueError(f"Check GLS save support and SDL imports: {sorted(missing)}")
        if LIB + "libc++_shared.so" not in payload:
            raise ValueError("C++ shared library is missing")
    pin = {"apk_sha256": receipt["apk_sha256"], "native_api": receipt["min_sdk"],
           "sdl_sha256": digest(SDL.read_bytes()), "sdl_imports": len(required),
           "files": {name: digest(data) for name, data in sorted(payload.items())}}
    for name, data in payload.items():
        destination = MAIN / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        if not destination.is_file() or destination.read_bytes() != data:
            destination.write_bytes(data)
    PIN.write_text(json.dumps(pin, indent=2) + "\n", encoding="utf8")


def verify_package(package, payload):
    for name, data in payload.items():
        if package.read(name) != data:
            raise ValueError("Packaged GLS file differs from verified input: " + name)
    if package.namelist().count(f"lib/{ABI}/libSDL3.so") != 1:
        raise ValueError("The three hosts must share a single packaged SDL library")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--sync", action="store_true")
    parser.add_argument("--source", type=Path, default=APP.parent / "EntisGLS-emulator")
    parser.add_argument("--apk", type=Path, default=APP.parent / "output/entisgls/EntisGLS-Launcher-arm64-dev.apk")
    parser.add_argument("--ndk", type=Path, default=Path(os.environ.get("ANDROID_HOME", ".")) / "ndk/28.2.13676358")
    args = parser.parse_args()
    if args.sync:
        sync(args.apk, args.source, args.ndk)
    print(json.dumps(checked_payload()[0], indent=2))
