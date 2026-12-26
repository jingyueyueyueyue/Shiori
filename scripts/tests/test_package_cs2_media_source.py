"""Unit tests for the verified CS2 media source release packager."""
import contextlib
import copy
import hashlib
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock
from zipfile import ZipFile

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "build"))
import package_cs2_media_source as packager


class PackageCs2MediaSourceTests(unittest.TestCase):
    def setUp(self):
        self.temporary = tempfile.TemporaryDirectory(prefix="shiori-source-package-test-")
        self.addCleanup(self.temporary.cleanup)
        self.root = Path(self.temporary.name)
        self.source = self.root / "raw.zip"
        self.license = self.root / "LICENSE"
        self.output = self.root / "release.zip"
        self.plan_path = self.root / "integrated-plan.json"
        self.receipt_path = self.root / "integration.json"
        self.launcher_path = self.root / "build.gradle.kts"
        self.commit = "0123456789abcdef0123456789abcdef01234567"
        self.archive = "ffmpeg-8.0.2.tar.xz"
        self.files = {
            "COPYING.LGPLv2.1": b"LGPL license\n",
            "LICENSE.md": b"FFmpeg license\n",
            "RELEASE": b"8.0.2\n",
            "SOURCE-AND-LICENSE.txt": b"FFmpeg LGPL-2.1-or-later; adapter MIT\n",
            self.archive: b"unmodified FFmpeg source",
            "cs2_media.c": b"int cs2_media;\n",
            "cs2_media.h": b"extern int cs2_media;\n",
            "build-integration.sh": b"echo D:/private/raw-script\n",
        }
        self.plan = {
            "build_script": "${FFMPEG_WORK}/build-integration.sh",
            "source": "https://ffmpeg.org/releases/ffmpeg-8.0.2.tar.xz",
            "version": "8.0.2",
            "sha256": self.sha256(self.files[self.archive]),
            "license": "FFmpeg LGPL-2.1-or-later shared build; new shim MIT",
            "abi": "arm64-v8a",
            "api": 26,
            "ndk": "${ANDROID_NDK_HOME}",
            "ndk_version": "28.2.13676358",
            "host_c_compiler": "${HOST_CC}",
            "output": "${FFMPEG_WORK}",
            "jobs": 4,
            "configure": ["${FFMPEG_WORK}/ffmpeg-8.0.2/configure", "--disable-gpl", "--enable-shared"],
            "build_directory": "${FFMPEG_WORK}/build/arm64-v8a",
            "shim_command": ["${HOST_CC}", "${FFMPEG_WORK}/adapter/cs2_media.c"],
            "shim_source_sha256": self.sha256(self.files["cs2_media.c"]),
            "shim_header_sha256": self.sha256(self.files["cs2_media.h"]),
            "runtime_libraries": [
                "libcs2_media.so", "libavformat.so", "libavcodec.so",
                "libavutil.so", "libswscale.so", "libswresample.so",
            ],
        }
        self.integrated_plan = (json.dumps(self.plan, indent=2) + "\n").encode()
        self.plan_path.write_bytes(self.integrated_plan)
        self.notice_names = (
            "COPYING.LGPLv2.1", "LICENSE.md", "RELEASE", "SOURCE-AND-LICENSE.txt",
        )
        self.receipt = {
            "build_provenance": {
                "source_commit": self.commit,
                "source_consistent": True,
            },
            "payload_sha256": {
                f"assets/third-party/ffmpeg/{name}": self.sha256(self.files[name])
                for name in self.notice_names
            },
        }
        self.receipt_path.write_text(json.dumps(self.receipt), encoding="utf8")
        self.launcher_path.write_text(
            'android {\n  defaultConfig {\n    versionName = "9.8.7"\n  }\n}\n', encoding="utf8")
        self.license.write_bytes(b"MIT License\nCatSystem2-emulator contributors\n")
        self.raw_plan = self.localize(self.plan)
        self.write_raw()

    @staticmethod
    def sha256(data):
        return hashlib.sha256(data).hexdigest()

    @staticmethod
    def localize(value):
        replacements = {
            "${FFMPEG_WORK}": "D:/private/work",
            "${ANDROID_NDK_HOME}": "D:/private/android/ndk/28.2.13676358",
            "${HOST_CC}": "D:/private/msys/gcc.exe",
        }
        if isinstance(value, list):
            return [PackageCs2MediaSourceTests.localize(item) for item in value]
        if isinstance(value, dict):
            return {key: PackageCs2MediaSourceTests.localize(item) for key, item in value.items()}
        if isinstance(value, str):
            for variable, local in replacements.items():
                value = value.replace(variable, local)
        return value

    def write_raw(self, *, plan=None, **changes):
        files = self.files | changes
        with ZipFile(self.source, "w") as raw:
            raw.writestr("build-plan.json", json.dumps(plan or self.raw_plan))
            for name, data in files.items():
                raw.writestr(name, data)

    def create(self):
        return packager.create_package(
            self.source, self.license, self.output,
            plan_path=self.plan_path, receipt_path=self.receipt_path, launcher_path=self.launcher_path)

    def assert_failed_without_touching_output(self):
        self.output.write_bytes(b"existing output")
        with self.assertRaises(RuntimeError):
            self.create()
        self.assertEqual(self.output.read_bytes(), b"existing output")
        self.assertEqual(list(self.root.glob(".release.zip.*.pending")), [])

    def test_cli_writes_exact_inventory_and_current_metadata(self):
        stdout = io.StringIO()
        with mock.patch.multiple(
                packager, INTEGRATED_PLAN=self.plan_path, INTEGRATION_RECEIPT=self.receipt_path,
                LAUNCHER_BUILD=self.launcher_path):
            with contextlib.redirect_stdout(stdout):
                self.assertEqual(packager.main([
                    "--source", str(self.source), "--license", str(self.license),
                    "--output", str(self.output),
                ]), 0)
        self.assertEqual(json.loads(stdout.getvalue())["files"], 10)
        expected = {name.format(version="8.0.2") for name in packager.ENTRY_NAMES}
        with ZipFile(self.output) as package:
            self.assertEqual(len(package.namelist()), 10)
            self.assertEqual(set(package.namelist()), expected)
            self.assertNotIn("build-integration.sh", package.namelist())
            self.assertEqual(package.read("build-plan.json"), self.integrated_plan)
            self.assertEqual(package.read("adapter/LICENSE"), self.license.read_bytes())
            rebuild = package.read("REBUILD.md").decode("utf8")
            for text in ("Shiori 9.8.7", "FFmpeg 8.0.2", self.commit,
                         "28.2.13676358", "LGPL-2.1-or-later", "replaceable"):
                self.assertIn(text, rebuild)
            self.assertIn(
                "https://github.com/jingyueyueyueyue/CatSystem2-emulator/tree/" + self.commit,
                rebuild)
            for library in self.plan["runtime_libraries"]:
                self.assertIn(library, rebuild)
            for name in expected - {self.archive}:
                self.assertNotIn("D:/private", package.read(name).decode("utf8"))

    def test_raw_plan_must_normalize_to_integrated_bytes(self):
        changed = copy.deepcopy(self.raw_plan)
        changed["jobs"] = 8
        self.write_raw(plan=changed)
        with self.assertRaisesRegex(RuntimeError, "plan differs"):
            self.create()
        self.assertFalse(self.output.exists())

    def test_tar_and_each_shim_hash_are_enforced_atomically(self):
        for name in (self.archive, "cs2_media.c", "cs2_media.h"):
            with self.subTest(name=name):
                self.write_raw(**{name: b"corrupt bytes"})
                self.assert_failed_without_touching_output()

    def test_modified_notices_are_rejected_atomically(self):
        for name in self.notice_names:
            with self.subTest(name=name):
                self.write_raw(**{name: self.files[name] + b"modified notice\n"})
                self.assert_failed_without_touching_output()

    def test_inconsistent_source_is_rejected_atomically(self):
        self.receipt["build_provenance"]["source_consistent"] = False
        self.receipt_path.write_text(json.dumps(self.receipt), encoding="utf8")
        self.output.write_bytes(b"existing output")
        with self.assertRaisesRegex(RuntimeError, "source is not consistent"):
            self.create()
        self.assertEqual(self.output.read_bytes(), b"existing output")
        self.assertEqual(list(self.root.glob(".release.zip.*.pending")), [])

    def test_private_path_in_integrated_text_is_rejected(self):
        self.plan["scope"] = "D:/private/build-receipt.json"
        self.integrated_plan = (json.dumps(self.plan, indent=2) + "\n").encode()
        self.plan_path.write_bytes(self.integrated_plan)
        self.raw_plan = self.localize(self.plan)
        self.write_raw()
        with self.assertRaisesRegex(RuntimeError, "Private local path"):
            self.create()
        self.assertFalse(self.output.exists())

    def test_replace_failure_preserves_output_and_removes_scratch(self):
        self.output.write_bytes(b"existing output")
        with mock.patch.object(packager.os, "replace", side_effect=OSError("simulated")):
            with self.assertRaisesRegex(OSError, "simulated"):
                self.create()
        self.assertEqual(self.output.read_bytes(), b"existing output")
        self.assertEqual(list(self.root.glob(".release.zip.*.pending")), [])


if __name__ == "__main__":
    unittest.main()
