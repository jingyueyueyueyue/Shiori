"""Sync the verified CS2 Android payload and its wire host into Shiori."""
from __future__ import annotations
import argparse
from datetime import datetime
import hashlib
import json
from pathlib import Path
import shutil
import subprocess
import tempfile
from zoneinfo import ZoneInfo
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[3]
BASELINE = ROOT / 'Shiori/engine-cs2/upstream-host'
RECEIPT = BASELINE / 'integration.json'
ARM64 = 'lib/arm64-v8a/'
LICENSES = 'assets/third-party/'
FFMPEG_PLAN = LICENSES + 'ffmpeg/build-plan.json'
HOST_FILES = {
    'java/org/catsystem2/player/HostWire.java': 'android/app/src/main/java/org/catsystem2/player/HostWire.java',
    'cpp/bridge.c': 'android/app/src/main/cpp/bridge.c',
    'cpp/cs2_android_ffi.h': 'android/app/src/main/cpp/cs2_android_ffi.h',
    'cpp/cs2_host_abi.h': 'android/app/src/main/cpp/cs2_host_abi.h',
    'cpp/host_wire_schema.json': 'android/host_wire_schema.json',
    # Upstream-owned host files that Shiori keeps byte-identical. The JNI
    # surface of libcs2_android_bridge.so spans these callers as well.
    'java/org/catsystem2/player/AndroidTweetHost.java': 'android/app/src/main/java/org/catsystem2/player/AndroidTweetHost.java',
    'java/org/catsystem2/player/GameLibrary.java': 'android/app/src/main/java/org/catsystem2/player/GameLibrary.java',
    'java/org/catsystem2/player/TweetActivity.java': 'android/app/src/main/java/org/catsystem2/player/TweetActivity.java',
}
JAVA_ACTIVITY = 'java/org/catsystem2/player/PlayerEngineActivity.java'
KOTLIN_ACTIVITY = 'kotlin/org/catsystem2/player/PlayerActivity.kt'
ANDROID_MAIN = 'android/app/src/main'


def public_receipt(report):
    """Publish reproducible pins. Keep the build machine's paths in its local report."""
    pins = {key: report[key] for key in (
        'status', 'apk_sha256', 'host_source_hashes', 'payload_sha256', 'integrated_host_sha256',
        'libraries', 'external_launch_and_shared_hud_preserved', 'native_payload_direct_byte_equal',
    )}
    pins['build_provenance'] = {key: value for key, value in report['build_provenance'].items()
                                if key != 'build_receipt'}
    return pins


def local_inputs(pins):
    previous = pins
    if 'native_apk' not in previous:
        local = ROOT / 'reports/shiori_cs2_sync.json'
        if not local.is_file():
            raise RuntimeError('Select the verified CS2 source and APK explicitly for the first sync')
        previous = json.loads(local.read_text(encoding='utf8'))
        if previous['apk_sha256'] != pins['apk_sha256']:
            raise RuntimeError('Local CS2 build differs from the pin. Select the source and APK explicitly')
    return Path(previous['source']), Path(previous['native_apk'])


def apk_sha256(apk):
    with apk.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()


def portable_ffmpeg_plan(data):
    """Retain the complete FFmpeg recipe without publishing local build directories."""
    plan = json.loads(data)
    replacements = {}
    for field, variable in (('output', '${FFMPEG_WORK}'), ('ndk', '${ANDROID_NDK_HOME}'),
                            ('host_c_compiler', '${HOST_CC}')):
        local = plan[field].replace('\\', '/')
        if field == 'ndk' and local != variable:
            plan['ndk_version'] = local.rsplit('/', 1)[-1]
        replacements[local] = variable
        if local[1:3] == ':/':
            replacements['/' + local[0].lower() + local[2:]] = variable

    def portable(value):
        if isinstance(value, list):
            return [portable(item) for item in value]
        if not isinstance(value, str):
            return value
        value = value.replace('\\', '/')
        for local, variable in replacements.items():
            value = value.replace(local, variable)
        return value

    recipe = {name: portable(value) for name, value in plan.items()}
    return (json.dumps(recipe, indent=2) + '\n').encode('utf8')


def read_payload(apk):
    with ZipFile(apk) as package:
        payload = {
            entry: package.read(entry) for entry in package.namelist()
            if (entry.startswith(ARM64) and entry.endswith('.so')
                and entry != ARM64 + 'libandroidx.graphics.path.so')
            or (entry.startswith(LICENSES) and not entry.endswith('/'))
        }
    if not {ARM64 + 'libcs2_android.so', ARM64 + 'libcs2_android_bridge.so'}.issubset(payload):
        raise RuntimeError('CS2 APK is missing the ARM64 engine or JNI bridge')
    if FFMPEG_PLAN in payload:
        payload[FFMPEG_PLAN] = portable_ffmpeg_plan(payload[FFMPEG_PLAN])
    return payload


def payload_path(entry):
    return 'jniLibs/' + entry.removeprefix('lib/') if entry.startswith(ARM64) else entry


def integrated_host_hashes(target):
    return {name: hashlib.sha256((target / name).read_bytes().replace(b'\r\n', b'\n')).hexdigest()
            for name in (*HOST_FILES, JAVA_ACTIVITY, KOTLIN_ACTIVITY)}


def pinned_payload(receipt, target):
    """Rebuild the accepted integration without depending on disposable APKs."""
    if integrated_host_hashes(target) != receipt['integrated_host_sha256']:
        raise RuntimeError('Pinned CS2 integrated host changed; resync a verified source/APK pair')
    expected = receipt['payload_sha256']
    names = {ARM64 + path.name for path in (target / 'jniLibs/arm64-v8a').glob('*.so')}
    names.update(LICENSES + path.relative_to(target / LICENSES).as_posix()
                 for path in (target / LICENSES).rglob('*') if path.is_file())
    if names != set(expected):
        raise RuntimeError('Pinned CS2 payload inventory changed')
    payload = {}
    for name in sorted(names):
        data = (target / payload_path(name)).read_bytes()
        if hashlib.sha256(data).hexdigest() != expected[name]:
            raise RuntimeError('Pinned CS2 payload changed: ' + name)
        payload[name] = data
    return payload


def host_source_hashes(source):
    paths = (*HOST_FILES.values(), f'{ANDROID_MAIN}/{JAVA_ACTIVITY}', f'{ANDROID_MAIN}/{KOTLIN_ACTIVITY}')
    return {path: hashlib.sha256((source / path).read_bytes().replace(b'\r\n', b'\n')).hexdigest()
            for path in paths}


def verify_baseline(receipt):
    for name in (JAVA_ACTIVITY, KOTLIN_ACTIVITY):
        data = (BASELINE / Path(name).name).read_bytes().replace(b'\r\n', b'\n')
        if hashlib.sha256(data).hexdigest() != receipt['host_source_hashes'][ANDROID_MAIN + '/' + name]:
            raise RuntimeError('CS2 upstream merge baseline changed: ' + name)


def host_files(source, target):
    files = {name: (source / original).read_bytes() for name, original in HOST_FILES.items()}
    host = source / ANDROID_MAIN
    # Merge the complete host so upstream lifecycle/frame scheduling changes
    # outside the JNI/wire sections are included as well.
    for name in (JAVA_ACTIVITY, KOTLIN_ACTIVITY):
        base = BASELINE / Path(name).name
        if not base.is_file():
            raise RuntimeError('Missing CS2 upstream merge baseline: ' + str(base))
        with tempfile.TemporaryDirectory(prefix='shiori-cs2-merge-') as folder:
            paths = [Path(folder) / part for part in ('local', 'base', 'upstream')]
            for path, data in zip(paths, ((target / name).read_bytes(), base.read_bytes(), (host / name).read_bytes())):
                path.write_bytes(data.replace(b'\r\n', b'\n'))
            result = subprocess.run(['git', 'merge-file', '-p', *(str(path) for path in paths)], capture_output=True)
            if result.returncode:
                raise RuntimeError('CS2 host merge needs conflict resolution: ' + name)
            files[name] = result.stdout
    current = files[JAVA_ACTIVITY].decode('utf8')
    for token in ('EXTRA_GAME_PATH', 'externalLaunch', 'EXTRA_LANGUAGE', 'EXTRA_HUD_ENABLED'):
        if token not in current:
            raise RuntimeError('Shiori external launch integration missing: ' + token)
    current = files[KOTLIN_ACTIVITY].decode('utf8')
    for token in ('SystemPerformanceSampler', 'EXTRA_HUD_ENABLED', 'nativeWireSignature() == HostWire.SIGNATURE'):
        if token not in current:
            raise RuntimeError('Shiori HUD/wire integration missing: ' + token)
    return files


def verify_build_pair(source, apk):
    """Reject mixed-source builds and source edits after the accepted build."""
    build = json.loads((apk.parent / 'build.json').read_text(encoding='utf8'))
    before, after = build['source_before'], build['source_after']
    if build['status'] != 'built' or build.get('source_consistent') is not True or before['sha256'] != after['sha256']:
        raise RuntimeError('CS2 APK does not have a consistent successful build receipt')
    artifact = build['artifacts'].get(str(apk))
    if not artifact or artifact['sha256'] != apk_sha256(apk):
        raise RuntimeError('CS2 APK differs from its build receipt')
    ignored = {'build', '.gradle', '.idea', '.cxx', '.externalNativeBuild', '.kotlin',
               'local.properties', 'gradle-daemon-jvm.properties', 'target', '.git', '__pycache__'}
    names = {path.relative_to(source.parent).as_posix()
             for folder in (source / 'crates', source / 'android', source / 'vendor')
             for path in folder.rglob('*')
             if path.is_file() and not any(part in ignored for part in path.relative_to(folder).parts)}
    names.update('simulator/' + name for name in (
        'Cargo.toml', 'Cargo.lock', 'THIRD_PARTY.md', 'rust-toolchain', 'rust-toolchain.toml',
        '.cargo/config', '.cargo/config.toml') if (source / name).is_file())
    if names != set(before['files']):
        raise RuntimeError('CS2 source inventory changed since its APK build')
    for name, expected in before['files'].items():
        path = source.parent / name
        if not path.is_file() or apk_sha256(path) != expected['sha256']:
            raise RuntimeError('CS2 source changed since its APK build: ' + name)
    commit = subprocess.check_output(['git', '-C', str(source.parent), 'rev-parse', 'HEAD'], text=True).strip()
    return {'source_sha256': before['sha256'], 'source_commit': commit,
            'build_receipt': str(apk.parent / 'build.json'), 'source_consistent': True}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--source', type=Path, help='CS2 source used to build the APK')
    parser.add_argument('--apk', type=Path, help='matching verified CS2 APK')
    args = parser.parse_args()
    if (args.source is None) != (args.apk is None):
        parser.error('--source and --apk must be supplied together')
    if args.source is None:
        previous = json.loads(RECEIPT.read_text(encoding='utf8'))
        source, apk = local_inputs(previous)
        if previous.get('apk_sha256') and apk_sha256(apk) != previous['apk_sha256']:
            raise RuntimeError('Pinned CS2 APK changed; select the source and verified APK explicitly')
        if previous.get('host_source_hashes') and host_source_hashes(source) != previous['host_source_hashes']:
            raise RuntimeError('Pinned CS2 host source changed; select the source and verified APK explicitly')
    else:
        source, apk = args.source.resolve(), args.apk.resolve()

    build_provenance = verify_build_pair(source, apk)
    verify_baseline(json.loads(RECEIPT.read_text(encoding='utf8')))

    target = ROOT / 'Shiori/engine-cs2/src/main'
    files = host_files(source, target)
    payload = read_payload(apk)
    source_hashes = host_source_hashes(source)
    stamp = datetime.now(ZoneInfo('Asia/Shanghai'))
    evidence = ROOT / 'archive' / stamp.strftime('%Y-%m') / stamp.strftime('%Y%m%d_%H%M%S_shiori_cs2_sync')
    evidence.mkdir(parents=True)
    changed = []

    def write(path, data):
        if path.is_file() and path.read_bytes() == data:
            return
        relative = path.relative_to(target)
        if path.is_file():
            backup = evidence / 'before' / relative
            backup.parent.mkdir(parents=True, exist_ok=True)
            # Native payloads are reproducible from the previous package.
            if path.suffix != '.so':
                shutil.copy2(path, backup)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data)
        changed.append(relative.as_posix())

    for name, data in files.items():
        write(target / name, data)
    for name, data in payload.items():
        write(target / payload_path(name), data)
    for name in (JAVA_ACTIVITY, KOTLIN_ACTIVITY):
        (BASELINE / Path(name).name).write_bytes((source / ANDROID_MAIN / name).read_bytes().replace(b'\r\n', b'\n'))
    libs = [{'name': Path(name).name, 'bytes': len(data)}
            for name, data in payload.items() if name.startswith(ARM64)]
    report = {'status': 'synced', 'source': str(source), 'native_apk': str(apk),
              'apk_sha256': apk_sha256(apk), 'host_source_hashes': source_hashes,
              'payload_sha256': {name: hashlib.sha256(data).hexdigest() for name, data in payload.items()},
              'integrated_host_sha256': integrated_host_hashes(target),
              'changed': changed, 'libraries': libs, 'external_launch_and_shared_hud_preserved': True,
              'native_payload_direct_byte_equal': True, 'evidence': str(evidence)}
    report['build_provenance'] = build_provenance
    (evidence / stamp.strftime('%Y%m%d_sync.json')).write_text(json.dumps(report, indent=2), encoding='utf8')
    RECEIPT.write_text(json.dumps(public_receipt(report), indent=2) + '\n', encoding='utf8')
    (ROOT / 'reports').mkdir(exist_ok=True)
    (ROOT / 'reports/shiori_cs2_sync.json').write_text(json.dumps(report, indent=2), encoding='utf8')
    print(json.dumps(report, indent=2))


if __name__ == '__main__':
    main()
