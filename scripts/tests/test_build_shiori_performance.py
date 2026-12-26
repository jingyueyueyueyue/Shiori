"""Regression tests for Majiro core receipts and stripped package bytes."""
import hashlib
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "build"))
import build_shiori_performance as build


class BuildShioriPerformanceTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="shiori-native-test-")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.source = self.root / "source"
        self.reports = self.source / "reports"
        self.reports.mkdir(parents=True)
        self.library = self.source / "libmajiro_core.so"
        self.library.write_bytes(b"verified ARM64 core")
        self.inputs = {"player/core.c": {"sha256": "current"}}
        self.receipt = {
            "status": "passed",
            "android": "cross_compiled",
            "input_sha256": self.inputs,
            "android_library": str(self.library),
            "android_library_sha256": hashlib.sha256(self.library.read_bytes()).hexdigest(),
        }

        self.evidence = self.root / "evidence"
        self.evidence.mkdir()
        self.libraries = []
        for name in ("libmajiro_game.so", "libmajiro_core.so"):
            path = self.root / name
            path.write_bytes(("unstripped " + name).encode())
            self.libraries.append(path)
        self.stripped = {
            "libmajiro_game.so": b"stripped game",
            "libmajiro_core.so": b"stripped core",
        }

    def write_receipt(self, **changes):
        receipt = self.receipt | changes
        (self.reports / "player_core_build.json").write_text(json.dumps(receipt), encoding="utf8")

    def fake_strip(self, command, check, capture_output):
        self.assertTrue(check)
        self.assertTrue(capture_output)
        path = Path(command[-1])
        path.write_bytes(self.stripped[path.name.removeprefix("stripped_")])
        return mock.Mock(returncode=0)

    def package(self, payloads):
        package = mock.Mock()
        package.read.side_effect = lambda entry: payloads[entry]
        return package

    def test_verified_core_accepts_current_receipt_and_bytes(self):
        self.write_receipt()
        self.assertEqual(build.verified_core(self.source, self.inputs), self.library)

    def test_verified_core_rejects_stale_inputs_and_failed_status(self):
        for changes, inputs in (({}, {"stale": True}), ({"status": "failed"}, self.inputs)):
            with self.subTest(changes=changes, inputs=inputs):
                self.write_receipt(**changes)
                with self.assertRaisesRegex(RuntimeError, "needs rebuilding"):
                    build.verified_core(self.source, inputs)

    def test_verified_core_rejects_corrupt_library_bytes(self):
        self.write_receipt()
        original = self.library.read_bytes()
        self.library.write_bytes(bytes([original[0] ^ 1]) + original[1:])
        with self.assertRaisesRegex(RuntimeError, "differs from its build receipt"):
            build.verified_core(self.source, self.inputs)

    def test_verify_majiro_libraries_checks_both_and_removes_scratch(self):
        payloads = {build.ARM64 + name: data for name, data in self.stripped.items()}
        with mock.patch.object(build.subprocess, "run", side_effect=self.fake_strip) as strip:
            verified = build.verify_majiro_libraries(
                self.package(payloads), self.libraries, self.root / "strip", self.evidence)
        self.assertEqual(strip.call_count, 2)
        self.assertEqual(set(verified), set(payloads))
        for entry, data in payloads.items():
            self.assertEqual(verified[entry], hashlib.sha256(data).hexdigest())
        self.assertEqual(list(self.evidence.iterdir()), [])

    def test_verify_majiro_libraries_rejects_each_byte_mismatch_and_cleans_up(self):
        for library in self.libraries:
            with self.subTest(library=library.name):
                payloads = {build.ARM64 + name: data for name, data in self.stripped.items()}
                entry = build.ARM64 + library.name
                payloads[entry] += b" corrupt"
                with mock.patch.object(build.subprocess, "run", side_effect=self.fake_strip):
                    with self.assertRaisesRegex(RuntimeError, entry):
                        build.verify_majiro_libraries(
                            self.package(payloads), self.libraries, self.root / "strip", self.evidence)
                self.assertEqual(list(self.evidence.iterdir()), [])

    def test_verify_majiro_libraries_requires_each_entry_and_cleans_up(self):
        for library in self.libraries:
            with self.subTest(library=library.name):
                payloads = {build.ARM64 + name: data for name, data in self.stripped.items()}
                del payloads[build.ARM64 + library.name]
                with mock.patch.object(build.subprocess, "run", side_effect=self.fake_strip):
                    with self.assertRaises(KeyError):
                        build.verify_majiro_libraries(
                            self.package(payloads), self.libraries, self.root / "strip", self.evidence)
                self.assertEqual(list(self.evidence.iterdir()), [])


if __name__ == "__main__":
    unittest.main()
