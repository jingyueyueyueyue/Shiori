"""Package verified CatSystem2 media sources and relinking instructions for Shiori."""
from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import tempfile
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

from sync_cs2_shiori import portable_ffmpeg_plan

APP_ROOT = Path(__file__).resolve().parents[2]
INTEGRATED_PLAN = APP_ROOT / "engine-cs2/src/main/assets/third-party/ffmpeg/build-plan.json"
INTEGRATION_RECEIPT = APP_ROOT / "engine-cs2/upstream-host/integration.json"
LAUNCHER_BUILD = APP_ROOT / "launcher/build.gradle.kts"
ENTRY_NAMES = (
    "COPYING.LGPLv2.1",
    "LICENSE.md",
    "RELEASE",
    "SOURCE-AND-LICENSE.txt",
    "build-plan.json",
    "ffmpeg-{version}.tar.xz",
    "adapter/cs2_media.c",
    "adapter/cs2_media.h",
    "adapter/LICENSE",
    "REBUILD.md",
)
PRIVATE_PATH = re.compile(
    r"(?i)(?<![\w])(?:[a-z]:[\\/]|\\\\[\w.-]+\\|/(?:home|users|root|tmp|var|opt|mnt|media)/)"
)


def digest(data):
    return hashlib.sha256(data).hexdigest()


def checked_bytes(name, data, expected):
    if digest(data) != expected:
        raise RuntimeError("SHA-256 mismatch for " + name)
    return data


def shiori_version(launcher_build):
    text = launcher_build.read_text(encoding="utf8")
    match = re.search(r'(?m)^\s*versionName\s*=\s*"([^"\r\n]+)"', text)
    if not match:
        raise RuntimeError("launcher versionName is missing")
    return match.group(1)


def source_commit(receipt_path):
    receipt = json.loads(receipt_path.read_text(encoding="utf8"))
    provenance = receipt.get("build_provenance", {})
    if provenance.get("source_consistent") is not True:
        raise RuntimeError("CS2 integration source is not consistent")
    commit = provenance.get("source_commit", "")
    if not re.fullmatch(r"[0-9a-fA-F]{40}", commit):
        raise RuntimeError("CS2 integration has no full source commit")
    return commit.lower()


def rebuild_instructions(version, plan, commit):
    ffmpeg_version = plan["version"]
    ndk = plan["ndk_version"]
    abi = plan["abi"]
    libraries = "\n".join(f"   - `{name}`" for name in plan["runtime_libraries"])
    return f"""# Shiori {version} - CatSystem2 media sources

FFmpeg {ffmpeg_version} is provided as unmodified upstream source under the GNU
Lesser General Public License, version 2.1 or (at your option) any later version
(LGPL-2.1-or-later). See COPYING.LGPLv2.1, LICENSE.md and SOURCE-AND-LICENSE.txt.
The cs2_media adapter is MIT-licensed. See adapter/LICENSE for its license. Its
CatSystem2 source commit is {commit}.
The bundled build-plan.json contains the exact configure and link arguments.

1. Extract this ZIP, then unpack ffmpeg-{ffmpeg_version}.tar.xz into its top
   directory. Use an MSYS2 shell with GNU make, MinGW GCC and Android NDK {ndk}.
2. Set FFMPEG_WORK to the extracted top directory, HOST_CC to the native GCC,
   and ANDROID_NDK_HOME to the NDK. Expand those placeholders throughout
   build-plan.json with the absolute paths for your environment.
3. In a fresh build_directory, run the configure array as a command, then run
   make -j{plan["jobs"]} and make install. Run shim_command to compile and link
   adapter/cs2_media.c as libcs2_media.so against the shared FFmpeg libraries.
4. Replace the matching files in engine-cs2/src/main/jniLibs/{abi}/ with the
   rebuilt shared libraries:
{libraries}
   Keep every filename and SONAME unchanged. Keep FFmpeg dynamically linked and
   replaceable so modified LGPL libraries can be substituted and relinked.
5. Rebuild Shiori with gradlew.bat :launcher:assembleRelease and sign the APK
   with your own release key.
   Replacing a published version requires the same signing key.

Build recipe and adapter source:
https://github.com/jingyueyueyueyue/CatSystem2-emulator/tree/{commit}
""".encode("utf8")


def collect_entries(source, license_file, plan_path, receipt_path, launcher_path):
    integrated_plan = plan_path.read_bytes()
    plan = json.loads(integrated_plan)
    receipt = json.loads(receipt_path.read_text(encoding="utf8"))
    payload_sha256 = receipt.get("payload_sha256", {})
    version = str(plan["version"])
    if not re.fullmatch(r"[0-9A-Za-z][0-9A-Za-z.+_-]*", version):
        raise RuntimeError("Invalid FFmpeg version in the integrated plan")
    archive = f"ffmpeg-{version}.tar.xz"
    with ZipFile(source) as raw:
        if portable_ffmpeg_plan(raw.read("build-plan.json")) != integrated_plan:
            raise RuntimeError("Raw build plan differs from the integrated portable plan")
        entries = {name: raw.read(name) for name in ENTRY_NAMES[:4]}
        for name in ENTRY_NAMES[:4]:
            entries[name] = checked_bytes(
                name, entries[name],
                payload_sha256["assets/third-party/ffmpeg/" + name])
        entries["build-plan.json"] = integrated_plan
        entries[archive] = checked_bytes(archive, raw.read(archive), plan["sha256"])
        entries["adapter/cs2_media.c"] = checked_bytes(
            "cs2_media.c", raw.read("cs2_media.c"), plan["shim_source_sha256"])
        entries["adapter/cs2_media.h"] = checked_bytes(
            "cs2_media.h", raw.read("cs2_media.h"), plan["shim_header_sha256"])
    if entries["RELEASE"].decode("utf8").strip() != version:
        raise RuntimeError("FFmpeg RELEASE differs from the integrated plan")
    entries["adapter/LICENSE"] = license_file.read_bytes()
    entries["REBUILD.md"] = rebuild_instructions(
        shiori_version(launcher_path), plan, source_commit(receipt_path))
    expected = {name.format(version=version) for name in ENTRY_NAMES}
    if set(entries) != expected or len(entries) != 10:
        raise RuntimeError("Internal source package inventory error")
    for name, data in entries.items():
        if name == archive:
            continue
        if PRIVATE_PATH.search(data.decode("utf8")):
            raise RuntimeError("Private local path would be packaged: " + name)
    return entries, archive


def write_atomic(output, entries):
    output = output.resolve()
    output.parent.mkdir(parents=True, exist_ok=True)
    descriptor, pending_name = tempfile.mkstemp(
        prefix="." + output.name + ".", suffix=".pending", dir=output.parent)
    os.close(descriptor)
    pending = Path(pending_name)
    try:
        with ZipFile(pending, "w", compression=ZIP_DEFLATED, compresslevel=9) as package:
            for name, data in entries.items():
                info = ZipInfo(name, date_time=(1980, 1, 1, 0, 0, 0))
                info.compress_type = ZIP_DEFLATED
                info.create_system = 3
                info.external_attr = 0o100644 << 16
                package.writestr(info, data)
        os.replace(pending, output)
    except BaseException:
        pending.unlink(missing_ok=True)
        raise
    return output


def create_package(source, license_file, output, *, plan_path=None, receipt_path=None, launcher_path=None):
    entries, archive = collect_entries(
        source,
        license_file,
        plan_path or INTEGRATED_PLAN,
        receipt_path or INTEGRATION_RECEIPT,
        launcher_path or LAUNCHER_BUILD,
    )
    output = write_atomic(output, entries)
    return {"output": output, "files": len(entries), "ffmpeg_source": archive}


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True, help="raw cs2-player-media-source.zip")
    parser.add_argument("--license", type=Path, required=True, help="CatSystem2-emulator LICENSE")
    parser.add_argument("--output", type=Path, required=True, help="release source ZIP to create")
    args = parser.parse_args(argv)
    result = create_package(args.source, args.license, args.output)
    print(json.dumps({
        "status": "written",
        "output": str(result["output"]),
        "files": result["files"],
        "ffmpeg_source": result["ffmpeg_source"],
    }, indent=2))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
