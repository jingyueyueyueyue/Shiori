"""Build Shiori with synchronized Majiro/CS2/EntisGLS hosts and direct package-byte checks."""
from __future__ import annotations
import argparse
from datetime import datetime
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys
from zoneinfo import ZoneInfo
import zipfile
from sync_entisgls_shiori import checked_payload, verify_package
from sync_cs2_shiori import (
    ARM64, JAVA_ACTIVITY, KOTLIN_ACTIVITY, RECEIPT, apk_sha256,
    host_files, host_source_hashes, payload_path, read_payload, pinned_payload, local_inputs,
)

ROOT = Path(__file__).resolve().parents[3]


def file_metadata(path):
    status=Path(path).stat()
    return {"size":status.st_size,"mtime_ns":status.st_mtime_ns}


def same_bytes(left,right):
    left,right=Path(left),Path(right)
    if not right.is_file() or left.stat().st_size!=right.stat().st_size:return False
    with left.open("rb") as first,right.open("rb") as second:
        while True:
            block=first.read(1024*1024)
            if block!=second.read(1024*1024):return False
            if not block:return True


def verified_core(source, inputs):
    receipt = json.loads((source / "reports/player_core_build.json").read_text(encoding="utf8"))
    if (receipt.get("status") != "passed" or receipt.get("android") != "cross_compiled"
            or receipt.get("input_sha256") != inputs):
        raise RuntimeError("Majiro ARM64 core needs rebuilding from the current sources")
    library = Path(receipt["android_library"])
    if library.name != "libmajiro_core.so" or apk_sha256(library) != receipt.get("android_library_sha256"):
        raise RuntimeError("Majiro core differs from its build receipt")
    return library


def verify_majiro_libraries(package, libraries, strip_tool, evidence):
    verified = {}
    for library in libraries:
        stripped = evidence / ("stripped_" + library.name)
        try:
            shutil.copyfile(library, stripped)
            subprocess.run([str(strip_tool), "--strip-unneeded", str(stripped)], check=True, capture_output=True)
            entry = ARM64 + library.name
            if package.read(entry) != stripped.read_bytes():
                raise RuntimeError("Packaged native library differs from the verified stripped build: " + entry)
            verified[entry] = apk_sha256(stripped)
        finally:
            stripped.unlink(missing_ok=True)
    return verified


def source_snapshot(app):
    return {path.relative_to(app).as_posix():file_metadata(path)
            for module in ("launcher","engine-majiro","engine-cs2","engine-entisgls","engine-performance")
            for path in (app/module/"src").rglob("*") if path.is_file()}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, default=ROOT / ".workbuddy/majiro-psp-platform")
    parser.add_argument("--output", type=Path, help="override output/shiori/Shiori-<version>-verified-debug.apk")
    parser.add_argument("--reuse-native", action="store_true", help="require matching path/size/mtime snapshots and library metadata; skip recompilation")
    parser.add_argument("--sync-cs2", action="store_true", help="resync the CS2 APK and source pinned in the receipt")
    parser.add_argument("--cs2-source", type=Path, help="CS2 source used to build the verified APK")
    parser.add_argument("--cs2-apk", type=Path, help="matching verified CS2 APK")
    args = parser.parse_args()
    if (args.cs2_source is None) != (args.cs2_apk is None):
        parser.error("--cs2-source and --cs2-apk must be supplied together")
    source = args.source.resolve()
    app = ROOT / "Shiori"
    stamp = datetime.now(ZoneInfo("Asia/Shanghai"))
    evidence = ROOT / "archive" / stamp.strftime("%Y-%m") / (stamp.strftime("%Y%m%d_%H%M%S_") + "shiori_performance")
    evidence.mkdir(parents=True)
    (ROOT / "reports").mkdir(exist_ok=True)
    report = {"status": "running", "timestamp": stamp.isoformat(timespec="seconds"),
              "source": str(source), "device_accessed": False,
              "gradle_build_cache": False, "gradle_configuration_cache": False, "kotlin_incremental": False,
              "evidence": str(evidence), "synced": []}
    def publish():
        text = json.dumps(report, ensure_ascii=False, indent=2) + "\n"
        (evidence / "report.json").write_text(text, encoding="utf8")
        (ROOT / "reports/shiori_performance_build.json").write_text(text, encoding="utf8")
    try:
        for regression in ('test_cs2_sync.py', 'test_build_shiori_performance.py'):
            subprocess.run([sys.executable, '-B', '-X', 'utf8',
                            str(app / 'scripts/tests' / regression)], check=True)
        if args.sync_cs2 or args.cs2_source:
            transition_source = args.cs2_source.resolve().parent if args.cs2_source else local_inputs(
                json.loads(RECEIPT.read_text(encoding="utf8")))[0].parent
            transition_check = transition_source / "scripts/tests/test_transition_regression.py"
            if not transition_check.is_file():
                raise RuntimeError("CS2 source is missing the shared transition regression gate")
            with (evidence / "cs2_transition_regression.log").open("wb") as stream:
                subprocess.run([sys.executable, "-B", "-X", "utf8", str(transition_check),
                                "--output", str(evidence / "cs2_transition_regression.json")],
                               cwd=transition_source, stdout=stream, stderr=subprocess.STDOUT, check=True)
            report["cs2_transition_regression"] = json.loads(
                (evidence / "cs2_transition_regression.json").read_text(encoding="utf8"))
            command = [sys.executable, "-B", "-X", "utf8", str(app / "scripts/build/sync_cs2_shiori.py")]
            if args.cs2_source:
                command += ["--source", str(args.cs2_source.resolve()), "--apk", str(args.cs2_apk.resolve())]
            with (evidence / "cs2_sync.log").open("wb") as stream:
                subprocess.run(command, cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT, check=True)
        cs2_receipt = json.loads(RECEIPT.read_text(encoding="utf8"))
        cs2_target = app / 'engine-cs2/src/main'
        if not cs2_receipt.get('apk_sha256') or not cs2_receipt.get('host_source_hashes'):
            raise RuntimeError('CS2 receipt predates input pinning; run --sync-cs2')
        if cs2_receipt.get('payload_sha256') and cs2_receipt.get('integrated_host_sha256'):
            cs2_payload = pinned_payload(cs2_receipt, cs2_target)
        else:
            cs2_source, cs2_apk = local_inputs(cs2_receipt)
            if (cs2_receipt['apk_sha256'] != apk_sha256(cs2_apk) or
                    cs2_receipt['host_source_hashes'] != host_source_hashes(cs2_source)):
                raise RuntimeError('Pinned CS2 inputs changed; supply --cs2-source and --cs2-apk for the verified pair')
            for name, expected in host_files(cs2_source, cs2_target).items():
                path = cs2_target / name
                actual = path.read_text(encoding="utf8").encode("utf8") if name in (JAVA_ACTIVITY, KOTLIN_ACTIVITY) else path.read_bytes()
                if actual != expected:
                    raise RuntimeError('CS2 host source differs from sync source; run --sync-cs2: ' + name)
            cs2_payload = read_payload(cs2_apk)
        cs2_libraries = {name for name in cs2_payload if name.startswith(ARM64)}
        local_cs2_libraries = {ARM64 + path.name for path in (cs2_target / 'jniLibs/arm64-v8a').glob('*.so')}
        if cs2_libraries != local_cs2_libraries:
            raise RuntimeError('CS2 library set differs from pinned APK: ' + ', '.join(sorted(cs2_libraries ^ local_cs2_libraries)))
        for name, expected in cs2_payload.items():
            if (cs2_target / payload_path(name)).read_bytes() != expected:
                raise RuntimeError('CS2 payload differs from pinned APK; run --sync-cs2: ' + name)
        report['cs2_sync_receipt'] = cs2_receipt
        report['entisgls'], gls_payload = checked_payload()
        sys.path.insert(0, str(source / "scripts/build"))
        from build_android_game import native_inputs
        from build_player_core import core_inputs
        if not args.reuse_native:
            with (evidence / "native.log").open("wb") as stream:
                subprocess.run([sys.executable, "-B", "-X", "utf8", "scripts/build/build_player_core.py", "--android"],
                               cwd=source, stdout=stream, stderr=subprocess.STDOUT, check=True)
                subprocess.run([sys.executable, "-B", "-X", "utf8", "scripts/build/build_android_game.py"],
                               cwd=source, stdout=stream, stderr=subprocess.STDOUT, check=True)
        receipt = json.loads((source / "reports/android_game_build.json").read_text(encoding="utf8"))
        library = Path(receipt["library"])
        if (receipt.get("status") != "cross_compiled" or library.name != "libmajiro_game.so" or
                receipt.get("input_snapshot")!=native_inputs() or
                receipt.get("library_metadata")!=file_metadata(library)):
            raise RuntimeError("Native library inputs differ from its build receipt")
        core_snapshot = core_inputs()
        libraries = (library, verified_core(source, core_snapshot))
        pairs = [(path, app / "engine-majiro/src/main/jniLibs/arm64-v8a" / path.name) for path in libraries]
        report["majiro_native_sha256"] = {path.name: apk_sha256(path) for path in libraries}
        desktop_runtime = {"majiro_engine_identity.lua", "player_native_library.lua"}
        runtime_sources = sorted(path for path in (source / "player/runtime").glob("*.lua")
                                 if path.name not in desktop_runtime)
        if not {"player_boot.lua", "majiro_psp_display.lua"}.issubset(path.name for path in runtime_sources):
            raise RuntimeError("Majiro Android runtime sources are incomplete")
        pairs += [(path,app/"engine-majiro/src/main/assets/runtime"/path.name) for path in runtime_sources]
        pairs += [(source / "player/android/src/org/majiro/player" / name,
                   app / "engine-majiro/src/main/java/org/majiro/player" / name)
                  for name in ("RenderMemoryPolicy.java", "GlyphCache.java", "GlyphScratch.java", "GlyphCell.java",
                               "GlyphRasterizer.java", "EngineFeatures.java",
                               "SaveObjectCatalog.java", "SaveChunkIO.java", "SaveMigration.java", "PspSavedataStore.java", "PcFontPatch.java", "PcFontCodec.java", "PcFontTypography.java", "PatchManifest.java",
                               "MovieTextures.java", "MovieReceipts.java", "MovieFrame.java", "MovieFramePool.java", "MovieFramePixels.java",
                               "PspDisplayClock.java", "PspDisplaySamples.java",
                               "VideoSharedTexture.java", "MediaSessionOwner.java", "MediaSliceInputStream.java",
                               "MediaCache.java", "MediaSourceRegistry.java", "MovieShaderCache.java", "TranslationService.java",
                               "TranslationCacheKeys.java", "VirtualGamepadView.java", "TouchInputRouter.java")]
        # GameBridge has target-specific Android compatibility guards. Verify
        # its integration without replacing it with the standalone variant.
        bridge = (app / "engine-majiro/src/main/java/org/majiro/player/GameBridge.java").read_text(encoding="utf8")
        for token in ("imageCacheBudgetBytes(int width,int height)", "GlyphRasterizer.render", "RenderMemoryPolicy.glyphEntries",
                      "PcFontPatch.parse(readRootFile(\"hook.ini\"))", "pcFont.codec.convert",
                      "message=displayPcFontText(message)", "resolvedFace=resolvePcFontFace(resolvedFace)",
                      "movieSharedFrame()", "movieCpuFrame()", "int[] pspDisplaySnapshot()",
                      "PspDisplayClock.active(true)", "PspDisplayClock.active(false)",
                      "requestPresentationRedraw()", "slot_load_failed", "save_gc_indexes", "saveObjectCatalog.changed(name)",
                      "MediaSourceRegistry", "AudioRequest", "prepareAsync()", "audioFadeExecutor",
                      "PspOriginalAudio.setDataSource", "PspOriginalAudio.duration", "PspOriginalAudio.sampleRate",
                      "PspOriginalAudio.release", "PspOriginalAudio.trim", "retireAudio(String id, MediaPlayer player)",
                      "audioCachePins", "reusableSystemSounds", "completedSystemSounds", "assetMode", "lockedTextMode",
                      "override_isolated", "MovieTextures.stopAndWait()", "volatile String launchTextMode"):
            if token not in bridge:
                raise RuntimeError("Shiori GameBridge is missing " + token)
        activity = (app / "engine-majiro/src/main/java/org/majiro/player/GameActivity.java").read_text(encoding="utf8")
        if activity.count("GameBridge.requestPresentationRedraw();") != 2:
            raise RuntimeError("Shiori must request presentation on resume and window focus")
        monitor = (app / "engine-majiro/src/main/java/org/majiro/player/GamePerformanceMonitor.java").read_text(encoding="utf8")
        if '"RENDER_COUNTERS\\n"' not in monitor or '"RENDER_STATS\\n"' in monitor:
            raise RuntimeError("HUD must query lightweight counters")
        # Shiori owns monitor lifecycle and launch-time touch overrides in its
        # overlay variant. Keep those APIs while checking the local layout fix.
        overlay=(app/"engine-majiro/src/main/java/org/majiro/player/GameSettingsOverlay.java").read_text(encoding="utf8")
        for token in ("new GamePerformanceMonitor(activity, layer)", "new GameControls(",
                      "new GameKeyPad(", "activity::sendTouchKey", "activity::openOriginalMenu",
                      "void pausePerformanceMonitor()", "void resumePerformanceMonitor()",
                      "performanceMonitor.close()", 'hasExtra("override_touch_keys")'):
            if token not in overlay:raise RuntimeError("Shiori GameSettingsOverlay is missing "+token)
        for original, target in pairs:
            if not same_bytes(original,target):
                target.parent.mkdir(parents=True, exist_ok=True)
                shutil.copyfile(original, target)
                if not same_bytes(original,target):raise RuntimeError("Runtime synchronization failed: "+str(target))
            report["synced"].append({"source": str(original), "target": str(target), "bytes":target.stat().st_size})
        subprocess.run([sys.executable, '-B', '-X', 'utf8',
                        str(source / 'scripts/tests/test_compact_area_callbacks.py'),
                        '--runtime', str(app / 'engine-majiro/src/main/assets/runtime'),
                        '--output', str(evidence / 'area_callbacks.json')], check=True)
        with (evidence / 'save_maintenance.log').open('wb') as stream:
            subprocess.run([sys.executable, '-B', '-X', 'utf8',
                            str(source / 'scripts/tests/test_save_maintenance.py'),
                            '--runtime', str(app / 'engine-majiro/src/main/assets/runtime'),
                            '--output', str(evidence / 'save_maintenance.json')],
                           cwd=source, stdout=stream, stderr=subprocess.STDOUT, check=True)
        report['save_maintenance_preflight'] = json.loads(
            (evidence / 'save_maintenance.json').read_text(encoding='utf8'))
        with (evidence / 'pc_font_patch.log').open('wb') as stream:
            subprocess.run([sys.executable, '-B', '-X', 'utf8',
                            str(source / 'scripts/tests/test_pc_font_patch.py')],
                           cwd=source, stdout=stream, stderr=subprocess.STDOUT, check=True)
        report['pc_font_patch_preflight'] = json.loads(
            (source / 'reports/pc_font_patch_tests.json').read_text(encoding='utf8'))
        with (evidence / 'movie_wait_skip.log').open('wb') as stream:
            subprocess.run([sys.executable, '-B', '-X', 'utf8',
                            str(source / 'scripts/tests/test_movie_wait_skip.py'),
                            '--runtime', str(app / 'engine-majiro/src/main/assets/runtime')],
                           cwd=source, stdout=stream, stderr=subprocess.STDOUT, check=True)
        report['movie_wait_skip_preflight'] = json.loads(
            (source / 'reports/movie_wait_skip_tests.json').read_text(encoding='utf8'))
        with (evidence / 'legacy_menu_function.log').open('wb') as stream:
            subprocess.run([sys.executable, '-B', '-X', 'utf8',
                            str(source / 'scripts/tests/test_legacy_menu_function.py')],
                           cwd=source, stdout=stream, stderr=subprocess.STDOUT, check=True)
        report['legacy_menu_function_preflight'] = json.loads(
            (source / 'reports/legacy_menu_function_tests.json').read_text(encoding='utf8'))
        with (evidence / 'shiori_stage2_media.log').open('wb') as stream:
            subprocess.run([sys.executable, '-B', '-X', 'utf8',
                            str(app / 'scripts/tests/test_shiori_stage2_media_integration.py')],
                           cwd=app, stdout=stream, stderr=subprocess.STDOUT, check=True)
        report['shiori_stage2_media_preflight'] = json.loads(
            (ROOT / 'reports/shiori_stage2_media_integration_tests.json').read_text(encoding='utf8'))
        for name in ('test_shiori_runtime_boot', 'test_emulator_glyph_contract',
                     'test_pixel_checkpoint_stream', 'test_host_load_atomicity',
                     'test_player_readmark_owners', 'test_lua_vm_save_scheduling_20261210',
                     'test_area_keyboard_defaults', 'test_emulator_sdl_input',
                     'test_runtime_performance', 'test_android_event_wait', 'test_present_pipeline',
                     'test_native_frame_resume', 'test_save_slot_compaction',
                     'test_sprite_negative_transparency', 'test_page_dimension_normalization',
                     'test_sumire_checkpoint_positions', 'test_modify_inplace'):
            with (evidence / (name + '.log')).open('wb') as stream:
                subprocess.run([sys.executable, '-B', '-X', 'utf8',
                                str(source / 'scripts/tests' / (name + '.py'))],
                               cwd=source, stdout=stream, stderr=subprocess.STDOUT, check=True)
        with (evidence / 'sumire_save_menu.log').open('wb') as stream:
            subprocess.run([sys.executable, '-B', '-X', 'utf8',
                            str(ROOT / 'localization/sumire/scripts/analysis/verify_sumire_save_menu.py')],
                           cwd=ROOT, stdout=stream, stderr=subprocess.STDOUT, check=True)
        report['sumire_save_menu_preflight'] = json.loads(
            (ROOT / 'reports/sumire_save_menu_20261210.json').read_text(encoding='utf8'))
        tracked=source_snapshot(app)
        tools = json.loads((source / "reports/android_toolchain.json").read_text(encoding="utf8"))
        environment = os.environ.copy()
        environment["JAVA_HOME"] = tools["java"]
        environment["PYTHONDONTWRITEBYTECODE"] = "1"
        apk_folder = app / "launcher/build/outputs/apk/debug"
        # Packaging an update into the previous debug APK can leave the old
        # uncompressed native library as unused space. Recreate the container.
        (apk_folder / "launcher-debug.apk").unlink(missing_ok=True)
        command = [str(app / "gradlew.bat"), ":launcher:assembleDebug", "--offline", "--no-daemon",
                   "--no-build-cache", "--no-configuration-cache", "--max-workers=1", "--console=plain", "--stacktrace",
                   "-Pkotlin.compiler.execution.strategy=in-process", "-Pkotlin.incremental=false"]
        report["command"] = command
        publish()
        with (evidence / "gradle.log").open("wb") as stream:
            subprocess.run(command, cwd=app, env=environment, stdout=stream, stderr=subprocess.STDOUT, check=True)
        with (evidence / "entisgls_host.log").open("wb") as stream:
            subprocess.run([sys.executable, "-B", "-X", "utf8",
                            str(app / "scripts/analysis/verify_entisgls_shiori.py"),
                            "--jdk", tools["java"], "--sdk", tools["sdk"]],
                           cwd=app, stdout=stream, stderr=subprocess.STDOUT, check=True)
        report["entisgls_host_checks"] = (evidence / "entisgls_host.log").read_text("utf8").strip()
        if (native_inputs() != receipt["input_snapshot"] or core_inputs() != core_snapshot
                or any(apk_sha256(path) != report["majiro_native_sha256"][path.name] for path in libraries)):
            raise RuntimeError("Native sources changed during packaging")
        if source_snapshot(app)!=tracked:
            raise RuntimeError("Shiori engine sources changed during packaging")
        metadata = json.loads((apk_folder / "output-metadata.json").read_text(encoding="utf8"))
        artifact, = metadata["elements"]
        apk = apk_folder / artifact["outputFile"]
        strip_tool = Path(tools["sdk"]) / "ndk/28.2.13676358/toolchains/llvm/prebuilt/windows-x86_64/bin/llvm-strip.exe"
        with zipfile.ZipFile(apk) as package:
            verify_package(package, gls_payload)
            report["entisgls_packaged_files_byte_equal"] = sorted(gls_payload)
            report["majiro_packaged_sha256"] = verify_majiro_libraries(package, libraries, strip_tool, evidence)
            expected = sorted("assets/runtime/" + path.name for path in runtime_sources)
            packaged = sorted(name for name in package.namelist()
                              if name.startswith("assets/runtime/") and name.endswith(".lua"))
            if packaged != expected:
                raise RuntimeError("Majiro runtime list differs from the source manifest: "
                                   + repr(sorted(set(packaged) ^ set(expected))))
            for path in runtime_sources:
                if package.read("assets/runtime/"+path.name)!=path.read_bytes():
                    raise RuntimeError("Packaged runtime differs: "+path.name)
            for name, data in cs2_payload.items():
                if package.read(name) != data:
                    raise RuntimeError('Packaged CS2 payload differs from the pinned APK: ' + name)
            report['cs2_packaged_libraries_byte_equal'] = sorted(cs2_libraries)
            report['cs2_packaged_license_files_byte_equal'] = sorted(cs2_payload.keys() - cs2_libraries)
        output = args.output.resolve() if args.output else ROOT / "output/shiori" / f"Shiori-{artifact['versionName']}-verified-debug.apk"
        signer = Path(tools["sdk"]) / "build-tools/36.0.0/apksigner.bat"
        verification = subprocess.run([str(signer), "verify", "--print-certs", str(apk)],
                                      env=environment, capture_output=True, check=True)
        (evidence / "signature.txt").write_bytes(verification.stdout + verification.stderr)
        certificate = re.search(r"certificate SHA-256 digest: ([0-9a-fA-F]+)", verification.stdout.decode("utf8", "replace"))
        if not certificate:
            raise RuntimeError("APK signing certificate was not reported")
        report["signature"] = certificate.group(1).lower()
        aligner = Path(tools['sdk']) / 'build-tools/36.0.0/zipalign.exe'
        subprocess.run([str(aligner), '-c', '-P', '16', '4', str(apk)], check=True, capture_output=True)
        output.parent.mkdir(parents=True,exist_ok=True)
        pending = output.with_suffix('.apk.pending')
        shutil.copyfile(apk, pending)
        digest = apk_sha256(pending)
        os.replace(pending, output)
        output.with_suffix('.sha256').write_text(digest + '  ' + output.name + '\n', encoding='utf8')
        if not args.output:
            canonical=output.parent/f"Shiori-{artifact['versionName']}.apk"
            alias_pending=canonical.with_suffix('.apk.pending')
            alias_pending.unlink(missing_ok=True)
            try:os.link(output,alias_pending)
            except OSError:shutil.copyfile(output,alias_pending)
            os.replace(alias_pending,canonical)
            canonical.with_suffix('.sha256').write_text(digest+'  '+canonical.name+'\n',encoding='utf8')
            report['canonical_apk']=str(canonical)
            report['canonical_apk_sha256']=apk_sha256(canonical)
            if report['canonical_apk_sha256']!=digest:raise RuntimeError('Canonical APK differs from verified package')
        report.update(status="passed", apk=str(output), bytes=output.stat().st_size,
                      apk_sha256=digest,
                      version_name=artifact["versionName"], version_code=artifact["versionCode"],
                      native_library_metadata=receipt["library_metadata"],
                      native_package_byte_equal=True,source_inputs=receipt["input_snapshot"],
                      source_tracking="path, size and modification time in nanoseconds",
                      verified_packaged_runtime=True,packaged_runtime_files=len(runtime_sources),
                      sha256_files_written=True,alignment_16k_verified=True)
        print(json.dumps({key: report[key] for key in ("status", "apk", "bytes")}))
        return 0
    except Exception as error:
        report.update(status="failed", error=str(error))
        raise
    finally:
        publish()


if __name__ == "__main__":
    raise SystemExit(main())
