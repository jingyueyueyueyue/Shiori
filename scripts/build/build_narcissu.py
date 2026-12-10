"""Build and verify the single-game Narcissu APK from a hash-pinned game package.

Game payloads stay in generated assets and output/, outside version control.
The APK starts NarcissuActivity and reads its game assets in place.
"""
from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from zoneinfo import ZoneInfo
from zipfile import ZipFile, ZIP_STORED

ROOT = Path(__file__).resolve().parents[2]
APP_NAME = "\u6c34\u4ed9 \u5982\u679c\u8fd8\u6709\u660e\u5929"
CERT = "685ba27523b5a2b19cae10b7ae7fdaf57e157abda431668c9869273f9dc98ef4"


def sha(path):
    with Path(path).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def run(command, **kwargs):
    return subprocess.run(list(map(str, command)), check=True, **kwargs)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    inputs = parser.add_mutually_exclusive_group(required=True)
    inputs.add_argument("--game", type=Path)
    inputs.add_argument("--reuse-staged-game", action="store_true",
                        help="reuse staged payload only after matching its previous APK manifest")
    parser.add_argument("--overlay", type=Path, help="verified incremental game package manifest and replacements")
    parser.add_argument("--sdk", type=Path, default=Path("D:/AndroidSDK-recovered"))
    parser.add_argument("--java", type=Path, default=Path("C:/Program Files/Eclipse Adoptium/jdk-17.0.18.8-hotspot"))
    parser.add_argument("--output", type=Path, default=ROOT / "output/narcissu" / (APP_NAME + ".apk"))
    parser.add_argument("--host-source", type=Path,
                        default=ROOT.parent / ".workbuddy/majiro-psp-platform",
                        help="Majiro host checkout containing the callback regression")
    args = parser.parse_args()
    stamp = datetime.now(ZoneInfo("Asia/Shanghai"))
    evidence = ROOT / "archive" / stamp.strftime("%Y-%m/%Y%m%d_%H%M%S_narcissu_build")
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
    stage = ROOT / "narcissu/build/generated/gameAssets"
    game = (stage / "game").resolve() if args.reuse_staged_game else args.game.resolve()
    overlay = args.overlay.resolve() if args.overlay else None
    if args.reuse_staged_game and overlay:
        raise ValueError("A staged rebuild cannot change game resources through an overlay")
    source_manifest = stage / "game-manifest.json" if args.reuse_staged_game else (overlay or game) / "package-manifest.json"
    manifest_raw = source_manifest.read_bytes()
    source = json.loads(manifest_raw)
    if source.get("game_id") != "Narcissu_PSP_ULJM05674_2x" or (not args.reuse_staged_game and source.get("variant") != "native2x_original_cri_audio"):
        raise ValueError("Select the verified native2x compact Narcissu game package")
    if args.reuse_staged_game:
        previous = ROOT / "narcissu/build/outputs/apk/debug/narcissu-debug.apk"
        with ZipFile(previous) as package:
            if json.loads(package.read("assets/game-manifest.json")) != source:
                raise ValueError("Staged game differs from the previously packaged manifest")
            for row in source["files"]:
                with package.open("assets/game/" + row["path"]) as stream:
                    if hashlib.file_digest(stream, "sha256").hexdigest() != row["sha256"]:
                        raise ValueError("Previous APK game member differs: " + row["path"])
    stage.mkdir(parents=True, exist_ok=True)
    rows = []
    expected_names = {"game-manifest.json"}
    for row in source["files"]:
        relative = Path(row["path"])
        selected = overlay if overlay and (overlay / relative).is_file() else game
        path = (selected / relative).resolve()
        if relative.is_absolute() or not path.is_relative_to(selected) or not path.is_file():
            raise ValueError("Invalid game member: " + str(relative))
        if path.stat().st_size != row["bytes"] or sha(path) != row["sha256"]:
            raise ValueError("Game member differs from manifest: " + str(path))
        name = "game/" + relative.as_posix()
        expected_names.add(name)
        destination = stage / name
        destination.parent.mkdir(parents=True, exist_ok=True)
        if destination.exists() and (destination.stat().st_size != row["bytes"] or sha(destination) != row["sha256"]):
            destination.unlink()
        if not destination.exists():
            try:
                os.link(path, destination)
            except OSError:
                shutil.copyfile(path, destination)
        rows.append({key: row[key] for key in ("path", "bytes", "sha256")})
    for path in stage.rglob("*"):
        if path.is_file() and path.relative_to(stage).as_posix() not in expected_names:
            raise ValueError("Unexpected generated game asset: " + str(path))
    bundle = {"schema": 1, "game_id": source["game_id"], "title": APP_NAME,
              "bytes": sum(row["bytes"] for row in rows), "files": rows}
    (stage / "game-manifest.json").write_text(json.dumps(bundle, ensure_ascii=True, indent=2) + "\n", encoding="utf8")
    env = os.environ.copy()
    env["JAVA_HOME"] = str(args.java)
    with (evidence / "gradle.log").open("wb") as log:
        run([ROOT / "gradlew.bat", ":narcissu:assembleDebug", "--offline", "--no-daemon",
             "--no-build-cache", "--no-configuration-cache", "--max-workers=2", "--console=plain",
             "-Pkotlin.compiler.execution.strategy=in-process", "-Pkotlin.incremental=false"],
            cwd=ROOT, env=env, stdout=log, stderr=subprocess.STDOUT)
    apk = ROOT / "narcissu/build/outputs/apk/debug/narcissu-debug.apk"
    build_tools = args.sdk / "build-tools/36.0.0"
    signing = run([args.java / "bin/java.exe", "-jar", build_tools / "lib/apksigner.jar",
                   "verify", "--print-certs", apk], capture_output=True)
    if CERT not in signing.stdout.decode("utf8"):
        raise ValueError("Unexpected APK signing identity")
    (evidence / "signature.txt").write_bytes(signing.stdout)
    run([build_tools / "zipalign.exe", "-c", "-P", "16", "4", apk], capture_output=True)
    badging = run([build_tools / "aapt2.exe", "dump", "badging", apk], capture_output=True).stdout.decode("utf8")
    (evidence / "badging.txt").write_text(badging, encoding="utf8")
    if "name='io.jingyue.narcissu.psp'" not in badging or "launchable-activity: name='io.jingyue.narcissu.psp.NarcissuActivity'" not in badging:
        raise ValueError("Standalone application identity or launcher differs")
    if APP_NAME not in badging:
        raise ValueError("Application title differs")
    package_info = re.search(r"package: name='[^']+' versionCode='(\d+)' versionName='([^']+)'", badging)
    if not package_info: raise ValueError("APK version metadata is unavailable")
    with ZipFile(apk) as archive:
        names = archive.namelist()
        packed_game = {name for name in names if name.startswith("assets/game/")}
        if packed_game != {"assets/game/" + row["path"] for row in rows}:
            raise ValueError("Packaged game inventory differs")
        for row in rows:
            if Path(row["path"]).suffix.lower() in (".arc", ".mp4") and archive.getinfo("assets/game/" + row["path"]).compress_type != ZIP_STORED:
                raise ValueError("Game archive or movie must be directly seekable: " + row["path"])
            with archive.open("assets/game/" + row["path"]) as member:
                if hashlib.file_digest(member, "sha256").hexdigest() != row["sha256"]:
                    raise ValueError("Packaged game member differs: " + row["path"])
        if any("libcs2" in name for name in names):
            raise ValueError("Standalone APK unexpectedly contains CS2")
        for path in (ROOT / "engine-majiro/src/main/assets").rglob("*"):
            if path.is_file() and archive.read("assets/" + path.relative_to(ROOT / "engine-majiro/src/main/assets").as_posix()) != path.read_bytes():
                raise ValueError("Packaged runtime asset differs: " + str(path))
        if "lib/arm64-v8a/libmajiro_game.so" not in names or "lib/arm64-v8a/libpsp_original_audio.so" not in names:
            raise ValueError("Standalone APK lacks the game or original-audio decoder")
    if manifest_raw != source_manifest.read_bytes() or any(
        sha((overlay if overlay and (overlay / row["path"]).is_file() else game) / row["path"]) != row["sha256"] for row in rows):
        raise ValueError("Game sources changed during APK construction")
    args.output.parent.mkdir(parents=True, exist_ok=True)
    pending = args.output.with_suffix(".apk.pending")
    shutil.copyfile(apk, pending)
    os.replace(pending, args.output)
    report = {"status": "passed", "created_at": stamp.isoformat(), "apk": str(args.output.resolve()),
              "sha256": sha(args.output), "bytes": args.output.stat().st_size,
              "application_id": "io.jingyue.narcissu.psp", "application_name": APP_NAME,
              "version_name": package_info.group(2), "version_code": int(package_info.group(1)), "certificate_sha256": CERT,
              "game_manifest": str(source_manifest), "game_manifest_sha256": sha(source_manifest),
              "game_payload_bytes": bundle["bytes"], "game_files_checked": len(rows),
              "game_files": rows, "cs2_included": False, "device_verified": False,
              "evidence": str(evidence)}
    (evidence / "report.json").write_text(json.dumps(report, ensure_ascii=True, indent=2) + "\n", encoding="utf8")
    args.output.with_suffix(".sha256").write_text(report["sha256"] + "  " + args.output.name + "\n", encoding="utf8")
    args.output.with_suffix(".build.json").write_text(json.dumps(report, ensure_ascii=True, indent=2) + "\n", encoding="utf8")
    print(json.dumps(report, ensure_ascii=True), flush=True)


if __name__ == "__main__":
    main()
