"""Build the pinned Chinese Rurinokasane standalone APK without resource extraction.

Use --pin-inputs once to record the selected game. Later builds reject changed
game files instead of silently accepting a different patch or language.
"""
from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import io
import json
import os
from pathlib import Path
import re
import shutil
import struct
import subprocess
import sys
from xml.sax.saxutils import escape
from zoneinfo import ZoneInfo
from zipfile import ZipFile, ZIP_STORED

ROOT = Path(__file__).resolve().parents[2]
WORKSPACE = ROOT.parent
LOCALIZATION = WORKSPACE / "localization/rurinokasane"
LOCK = LOCALIZATION / "android-package-lock.json"
PACKAGE = "io.jingyue.rurinokasane"
CERT = "685ba27523b5a2b19cae10b7ae7fdaf57e157abda431668c9869273f9dc98ef4"


def sha(path):
    with Path(path).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def dump(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(data, ensure_ascii=True, indent=2) + "\n", encoding="utf8")


def inventory(game):
    descriptor = json.loads((game / "majiro-game.json").read_text(encoding="utf8"))
    if descriptor.get("id") != "RURINOKASANE":
        raise ValueError("Wrong game descriptor")
    patch = json.loads((game / "patches/manifest.json").read_text(encoding="utf8"))
    if patch.get("raw_metadata") != "patches/majiro_metadata.lua" or patch.get("script_layers") != [
        {"directory": "patches/scenario", "kind": "pinned_raw_patch"}
    ]:
        raise ValueError("The selected game is not the expected Chinese raw patch")
    source_lock = json.loads((game / "patches/patch.lock.json").read_text(encoding="utf8"))
    for row in source_lock["overrides"]:
        path = game / "patches/scenario" / row["name"]
        if path.stat().st_size != row["bytes"] or sha(path) != row["sha256"]:
            raise ValueError("Chinese patch script differs from its existing lock: " + row["name"])
    required = ["majiro-game.json", "movie/Ruri_OP.wmv", "patches/fonts/SourceHanSansSC-Regular.otf"]
    for name in required:
        if not (game / name).is_file():
            raise ValueError("Required game member missing: " + name)
    paths = list(game.glob("*.arc")) + [game / "majiro-game.json"]
    paths += [path for directory in ("patches", "movie") for path in (game / directory).rglob("*") if path.is_file()]
    if len(list(game.glob("*.arc"))) != 8:
        raise ValueError("Expected all eight original game archives")
    rows = []
    for path in sorted(paths):
        rows.append({"path": path.relative_to(game).as_posix(), "bytes": path.stat().st_size, "sha256": sha(path)})
    return rows


def generate_icon(executable, output):
    """Reuse the game's own Windows icon, including its original transparency."""
    import pefile
    from PIL import Image
    pe = pefile.PE(str(executable), fast_load=True)
    try:
        pe.parse_data_directories(directories=[pefile.DIRECTORY_ENTRY["IMAGE_DIRECTORY_ENTRY_RESOURCE"]])
        icons, groups = {}, []
        for kind in pe.DIRECTORY_ENTRY_RESOURCE.entries:
            if kind.id not in (3, 14):
                continue
            for entry in kind.directory.entries:
                data = entry.directory.entries[0].data.struct
                raw = pe.get_data(data.OffsetToData, data.Size)
                if kind.id == 3:
                    icons[entry.id] = raw
                else:
                    groups.append(raw)
        candidates = []
        for group in groups:
            count = struct.unpack_from("<H", group, 4)[0]
            offset = 6 + 16 * count
            entries, images = [], []
            for index in range(count):
                w, h, colors, reserved, planes, bits, size, resource = struct.unpack_from("<BBBBHHIH", group, 6 + 14 * index)
                data = icons[resource]
                entries.append(struct.pack("<BBBBHHII", w, h, colors, reserved, planes, bits, len(data), offset))
                images.append(data)
                offset += len(data)
            ico = struct.pack("<HHH", 0, 1, count) + b"".join(entries + images)
            with Image.open(io.BytesIO(ico)) as image:
                candidates.append(image.convert("RGBA").copy())
        if not candidates:
            raise ValueError("Game executable has no icon")
        image = max(candidates, key=lambda item: item.width * item.height)
        output.parent.mkdir(parents=True, exist_ok=True)
        image.resize((192, 192), Image.Resampling.LANCZOS).save(output)
        return {"source": str(executable), "source_sha256": sha(executable), "original_size": list(image.size)}
    finally:
        pe.close()


def run(command, **kwargs):
    return subprocess.run(list(map(str, command)), check=True, **kwargs)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--game", type=Path, default=WORKSPACE / "games/MajiroGames/RURINOKASANE")
    parser.add_argument("--pin-inputs", action="store_true", help="create the initial game lock; never overwrite an existing lock")
    parser.add_argument("--sdk", type=Path, default=Path("D:/AndroidSDK-recovered"))
    parser.add_argument("--java", type=Path, default=Path("C:/Program Files/Eclipse Adoptium/jdk-17.0.18.8-hotspot"))
    parser.add_argument("--engine-reference", type=Path, default=WORKSPACE / "output/shiori/Shiori-1.5.3.apk")
    parser.add_argument("--output", type=Path)
    parser.add_argument("--host-source", type=Path,
                        default=WORKSPACE / ".workbuddy/majiro-psp-platform",
                        help="Majiro host checkout containing the callback regression")
    args = parser.parse_args()
    stamp = datetime.now(ZoneInfo("Asia/Shanghai"))
    evidence = WORKSPACE / "archive" / stamp.strftime("%Y-%m/%Y%m%d_%H%M%S_rurinokasane_build")
    evidence.mkdir(parents=True)
    run([sys.executable, '-B', '-X', 'utf8',
         args.host_source / 'scripts/analysis/test_save_maintenance.py',
         '--runtime', ROOT / 'engine-majiro/src/main/assets/runtime',
         '--output', evidence / 'save_maintenance.json'])
    run([sys.executable, '-B', '-X', 'utf8',
         args.host_source / 'scripts/analysis/test_save_slot_compaction.py',
         '--runtime', ROOT / 'engine-majiro/src/main/assets/runtime',
         '--output', evidence / 'save_slot_compaction.json'])
    run([sys.executable, '-B', '-X', 'utf8',
         args.host_source / 'scripts/analysis/test_compact_area_callbacks.py',
         '--runtime', ROOT / 'engine-majiro/src/main/assets/runtime',
         '--output', evidence / 'area_callbacks.json'])
    report = {"status": "running", "created_at": stamp.isoformat(), "application_id": PACKAGE,
              "text_mode": "local", "text_mode_locked": True, "evidence": str(evidence)}
    try:
        game = args.game.resolve()
        rows = inventory(game)
        if args.pin_inputs:
            if LOCK.exists():
                raise ValueError("The game lock already exists; rebuild without --pin-inputs")
            dump(LOCK, {"schema": 1, "game_id": "RURINOKASANE", "text_mode": "local", "files": rows})
        pinned = json.loads(LOCK.read_text(encoding="utf8"))
        if pinned.get("game_id") != "RURINOKASANE" or pinned.get("text_mode") != "local" or pinned["files"] != rows:
            raise ValueError("Game resources differ from the pinned Chinese package")
        strings = json.loads((LOCALIZATION / "android_zh_CN.json").read_text(encoding="utf8"))
        stage = ROOT / "rurinokasane/build/generated/gameAssets"
        resources = ROOT / "rurinokasane/build/generated/appResources"
        expected = {"game-manifest.json"} | {"game/" + row["path"] for row in rows}
        for row in rows:
            source = game / row["path"]
            target = stage / "game" / row["path"]
            target.parent.mkdir(parents=True, exist_ok=True)
            if target.exists() and (target.stat().st_size != row["bytes"] or sha(target) != row["sha256"]):
                target.unlink()
            if not target.exists():
                try:
                    os.link(source, target)
                except OSError:
                    shutil.copyfile(source, target)
        for path in stage.rglob("*"):
            if path.is_file() and path.relative_to(stage).as_posix() not in expected:
                raise ValueError("Unexpected staged member: " + str(path))
        bundle = {"schema": 1, "game_id": "RURINOKASANE", "title": strings["app_name"], "text_mode": "local",
                  "bytes": sum(row["bytes"] for row in rows), "files": rows}
        dump(stage / "game-manifest.json", bundle)
        values = resources / "values/strings.xml"
        values.parent.mkdir(parents=True, exist_ok=True)
        values.write_text('<?xml version="1.0" encoding="utf-8"?>\n<resources>\n' +
                          "".join('    <string name="' + key + '">' + escape(value) + '</string>\n' for key, value in strings.items()) +
                          '</resources>\n', encoding="utf8")
        executable, = [path for path in (game / "bin").glob("*.exe") if path.name.lower() != "uninst.exe"]
        report["icon"] = generate_icon(executable, resources / "mipmap-nodpi/ic_launcher.png")
        # Adaptive icons use a full image background so launcher masks never
        # expose an empty/black padding band around the original game artwork.
        adaptive = resources / "mipmap-anydpi-v26/ic_launcher.xml"
        adaptive.parent.mkdir(parents=True, exist_ok=True)
        picture = resources / "drawable-nodpi/game_icon.png"
        picture.parent.mkdir(parents=True, exist_ok=True)
        shutil.copyfile(resources / "mipmap-nodpi/ic_launcher.png", picture)
        adaptive.write_text('<?xml version="1.0" encoding="utf-8"?>\n'
                            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
                            '    <background android:drawable="@drawable/game_icon" />\n'
                            '    <foreground android:drawable="@android:color/transparent" />\n'
                            '</adaptive-icon>\n', encoding="utf8")
        report["icon"]["adaptive_full_bleed"] = True
        # The native library and Lua must be the same accepted runtime, not a
        # different cached host. Java-only launch policy is built from source.
        engine = ROOT / "engine-majiro/src/main"
        engine_assets = sorted(path for path in (engine / "assets").rglob("*") if path.is_file())
        libraries = sorted((engine / "jniLibs/arm64-v8a").glob("*.so"))
        with ZipFile(args.engine_reference) as reference:
            for path in engine_assets:
                if reference.read("assets/" + path.relative_to(engine / "assets").as_posix()) != path.read_bytes():
                    raise ValueError("Runtime asset differs from the accepted engine: " + path.name)
            # Gradle strips ELF files, so compare the final APK libraries below.
        tracked = {str(path): sha(path) for module in ("rurinokasane", "engine-majiro", "engine-performance")
                   for path in (ROOT / module / "src").rglob("*") if path.is_file()}
        tracked.update({str(path): sha(path) for path in libraries})
        environment = os.environ.copy()
        environment["JAVA_HOME"] = str(args.java)
        command = [ROOT / "gradlew.bat", ":rurinokasane:assembleDebug", "--offline", "--no-daemon", "--no-build-cache",
                   "--no-configuration-cache", "--max-workers=2", "--console=plain",
                   "-Pkotlin.compiler.execution.strategy=in-process", "-Pkotlin.incremental=false"]
        report["command"] = list(map(str, command))
        dump(evidence / "report.json", report)
        with (evidence / "gradle.log").open("wb") as log:
            run(command, cwd=ROOT, env=environment, stdout=log, stderr=subprocess.STDOUT)
        apk = ROOT / "rurinokasane/build/outputs/apk/debug/rurinokasane-debug.apk"
        build_tools = args.sdk / "build-tools/36.0.0"
        signing = run([args.java / "bin/java.exe", "-jar", build_tools / "lib/apksigner.jar",
                       "verify", "--print-certs", apk], capture_output=True).stdout
        (evidence / "signature.txt").write_bytes(signing)
        if CERT not in signing.decode("utf8"):
            raise ValueError("Unexpected APK signing identity")
        run([build_tools / "zipalign.exe", "-c", "-P", "16", "4", apk], capture_output=True)
        badging = run([build_tools / "aapt2.exe", "dump", "badging", apk], capture_output=True).stdout.decode("utf8")
        (evidence / "badging.txt").write_text(badging, encoding="utf8")
        version = re.search(r"package: name='" + PACKAGE + r"' versionCode='(\d+)' versionName='([^']+)'", badging)
        if not version or strings["app_name"] not in badging or "launchable-activity: name='" + PACKAGE + ".RurinokasaneActivity'" not in badging:
            raise ValueError("APK identity, version, title or launcher differs")
        tree = run([build_tools / "aapt2.exe", "dump", "xmltree", apk, "--file", "AndroidManifest.xml"], capture_output=True).stdout
        (evidence / "manifest.txt").write_bytes(tree)
        if b"org.majiro.player.LOCKED_TEXT_MODE" not in tree or b'"local"' not in tree:
            raise ValueError("APK lacks its fixed Chinese mode")
        # AGP stores Android asset names as UTF-8 even when bit 11 is unset.
        # Android's AssetManager reads those UTF-8 bytes directly; Python's
        # CP437 default would misidentify the existing Japanese script names.
        with ZipFile(apk, metadata_encoding="utf8") as archive, ZipFile(args.engine_reference) as reference:
            packed = {name for name in archive.namelist() if name.startswith("assets/game/")}
            if packed != {"assets/game/" + row["path"] for row in rows}:
                raise ValueError("Packaged game inventory differs")
            if json.loads(archive.read("assets/game-manifest.json")) != bundle:
                raise ValueError("Packaged game manifest differs")
            for row in rows:
                name = "assets/game/" + row["path"]
                if Path(row["path"]).suffix.lower() in (".arc", ".wmv", ".mp4") and archive.getinfo(name).compress_type != ZIP_STORED:
                    raise ValueError("Game archive or movie is not directly seekable: " + row["path"])
                with archive.open(name) as stream:
                    if hashlib.file_digest(stream, "sha256").hexdigest() != row["sha256"]:
                        raise ValueError("Packaged resource differs: " + row["path"])
            for path in engine_assets:
                if archive.read("assets/" + path.relative_to(engine / "assets").as_posix()) != path.read_bytes():
                    raise ValueError("Packaged runtime differs: " + path.name)
            engine_libs = sorted("lib/arm64-v8a/" + path.name for path in libraries)
            for name in engine_libs:
                if archive.read(name) != reference.read(name):
                    raise ValueError("Packaged native library differs from accepted engine: " + name)
            if any("libcs2" in name for name in archive.namelist()):
                raise ValueError("Unexpected CS2 payload")
        if inventory(game) != rows or any(sha(Path(path)) != expected_hash for path, expected_hash in tracked.items()):
            raise ValueError("Game or engine sources changed during construction")
        output = args.output or WORKSPACE / "output/rurinokasane" / (strings["app_name"] + ".apk")
        output = output.resolve()
        output.parent.mkdir(parents=True, exist_ok=True)
        pending = output.with_suffix(".apk.pending")
        shutil.copyfile(apk, pending)
        digest = sha(pending)
        os.replace(pending, output)
        output.with_suffix(".sha256").write_text(digest + "  " + output.name + "\n", encoding="utf8")
        report.update(status="passed", apk=str(output), sha256=digest, bytes=output.stat().st_size,
                      application_name=strings["app_name"], version_code=int(version.group(1)), version_name=version.group(2),
                      certificate_sha256=CERT, game_lock=str(LOCK), game_lock_sha256=sha(LOCK),
                      game_payload_bytes=bundle["bytes"], game_files_checked=len(rows), game_files=rows,
                      native_libraries_match_reference=engine_libs, runtime_assets_checked=len(engine_assets),
                      engine_reference=str(args.engine_reference), engine_reference_sha256=sha(args.engine_reference),
                      build_source_hashes=tracked, device_verified=False, full_story_tested=False)
        dump(output.with_suffix(".build.json"), report)
        print(json.dumps({key: value for key, value in report.items() if key not in ("game_files", "build_source_hashes")}, ensure_ascii=True), flush=True)
    except Exception as error:
        report.update(status="failed", error=str(error))
        raise
    finally:
        dump(evidence / "report.json", report)


if __name__ == "__main__":
    main()
