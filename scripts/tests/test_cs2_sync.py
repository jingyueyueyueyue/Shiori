"""Exercise complete upstream merges and fail-closed CS2 payload pinning."""
from pathlib import Path
import hashlib
import sys
import tempfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / 'build'))
import sync_cs2_shiori as sync


def main():
    original_baseline = sync.BASELINE
    with tempfile.TemporaryDirectory(prefix='shiori-sync-test-') as folder:
        root = Path(folder)
        source, target = root / 'source', root / 'target'
        sync.BASELINE = root / 'baseline'
        sync.BASELINE.mkdir()
        for name, upstream in sync.HOST_FILES.items():
            path = source / upstream
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b'wire\n')
        java = ('class Host {\nvoid pacing() { oldPacing(); }\n'
                '// separator\nvoid launch() { originalLaunch(); }\n'
                'String[] extras = {"EXTRA_GAME_PATH", "externalLaunch", "EXTRA_LANGUAGE", "EXTRA_HUD_ENABLED"};\n}\n')
        kotlin = ('class Player {\n// SystemPerformanceSampler EXTRA_HUD_ENABLED\n'
                  '// nativeWireSignature() == HostWire.SIGNATURE\n}\n')
        for name, base in ((sync.JAVA_ACTIVITY, java), (sync.KOTLIN_ACTIVITY, kotlin)):
            upstream, local = source / sync.ANDROID_MAIN / name, target / name
            upstream.parent.mkdir(parents=True, exist_ok=True)
            local.parent.mkdir(parents=True, exist_ok=True)
            (sync.BASELINE / Path(name).name).write_text(base, encoding='utf8')
            upstream.write_text(base.replace('oldPacing()', 'newPacing()'), encoding='utf8')
            local.write_text(base.replace('originalLaunch()', 'shioriLaunch()'), encoding='utf8')
        merged = sync.host_files(source, target)
        assert b'newPacing()' in merged[sync.JAVA_ACTIVITY]
        assert b'shioriLaunch()' in merged[sync.JAVA_ACTIVITY]
        # A conflicting edit must fail before touching any integrated file.
        local = target / sync.JAVA_ACTIVITY
        local.write_text(java.replace('oldPacing()', 'conflictingPacing()'), encoding='utf8')
        before = local.read_bytes()
        try:
            sync.host_files(source, target)
        except RuntimeError as error:
            assert 'conflict' in str(error)
        else:
            raise AssertionError('Conflicting host was accepted')
        assert local.read_bytes() == before
        for name in sync.HOST_FILES:
            path = target / name
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(b'wire\n')
        payload = {'lib/arm64-v8a/libcs2_android.so': b'engine',
                   'assets/third-party/LICENSE.txt': b'license'}
        for name, data in payload.items():
            path = target / sync.payload_path(name)
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(data)
        receipt = {'integrated_host_sha256': sync.integrated_host_hashes(target),
                   'payload_sha256': {name: hashlib.sha256(data).hexdigest() for name, data in payload.items()}}
        assert sync.pinned_payload(receipt, target) == payload
        (target / sync.payload_path('lib/arm64-v8a/libcs2_android.so')).write_bytes(b'broken')
        try:
            sync.pinned_payload(receipt, target)
        except RuntimeError as error:
            assert 'payload changed' in str(error)
        else:
            raise AssertionError('Same-length corrupt library was accepted')
    sync.BASELINE = original_baseline
    if sync.RECEIPT.is_file():
        import json
        pins = json.loads(sync.RECEIPT.read_text(encoding='utf8'))
        public = sync.public_receipt(pins)
        assert not {'source', 'native_apk', 'evidence', 'changed'}.intersection(public)
        assert 'build_receipt' not in public['build_provenance']
        assert sync.public_receipt(public) == public
        sync.verify_baseline(pins)
    print('CS2 complete host merge, conflict preservation and payload pin checks passed')


if __name__ == '__main__':
    main()
