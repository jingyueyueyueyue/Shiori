"""Update the verified standalone game without launching it; preserve saved data."""
from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import io
import json
from pathlib import Path
import re
import subprocess
import tarfile
from zoneinfo import ZoneInfo

WORKSPACE = Path(__file__).resolve().parents[3]
PACKAGE = "io.jingyue.rurinokasane"


def sha(path):
    with Path(path).open("rb") as stream:
        return hashlib.file_digest(stream, "sha256").hexdigest()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--apk", type=Path)
    parser.add_argument("--adb", type=Path, default=Path("D:/AndroidSDK-recovered/platform-tools/adb.exe"))
    args = parser.parse_args()
    apk = args.apk or next((WORKSPACE / "output/rurinokasane").glob("*.apk"))
    receipt = json.loads(apk.with_suffix(".build.json").read_text(encoding="utf8"))
    if receipt.get("status") != "passed" or sha(apk) != receipt["sha256"]:
        raise ValueError("The APK does not match its verified build receipt")
    if receipt["application_id"] != PACKAGE or not receipt["text_mode_locked"]:
        raise ValueError("Expected the locked Chinese standalone package")
    stamp = datetime.now(ZoneInfo("Asia/Shanghai"))
    evidence = WORKSPACE / "archive" / stamp.strftime("%Y-%m/%Y%m%d_%H%M%S_rurinokasane_install")
    evidence.mkdir(parents=True)
    report = {"status": "running", "created_at": stamp.isoformat(), "application_id": PACKAGE,
              "serial": args.serial, "apk": str(apk.resolve()), "sha256": receipt["sha256"],
              "version_name": receipt["version_name"], "version_code": receipt["version_code"],
              "game_launched": False, "in_game_input_events": 0, "evidence": str(evidence)}

    def adb(*values, timeout=60):
        return subprocess.check_output([str(args.adb), "-s", args.serial, *map(str, values)], timeout=timeout)

    def package_info():
        text = adb("shell", "dumpsys", "package", PACKAGE).decode("utf8", "replace")
        result = {}
        for key in ("versionCode", "versionName", "userId", "appId", "dataDir"):
            found = re.search(r"\b" + key + r"=([^\s]+)", text)
            if found:
                result[key] = found.group(1)
        if not result.get("versionName") or not result.get("dataDir"):
            raise ValueError("Expected an existing standalone install with saved data")
        return result

    def foreground():
        output = adb("shell", "dumpsys", "activity", "activities").decode("utf8", "replace")
        return [line.strip() for line in output.splitlines()
                if re.search(r"(?:topResumedActivity|mResumedActivity)", line, re.I)]

    def userdata(label):
        available = adb("shell", "run-as", PACKAGE, "ls").decode().splitlines()
        roots = [name for name in ("files", "shared_prefs", "databases", "no_backup") if name in available]
        if "files" not in roots:
            raise ValueError("The existing save directory was not found")
        raw = adb("exec-out", "run-as", PACKAGE, "tar", "-cf", "-", *roots, timeout=180)
        (evidence / (label + ".tar")).write_bytes(raw)
        records = {}
        with tarfile.open(fileobj=io.BytesIO(raw)) as archive:
            for entry in archive:
                if entry.isfile():
                    with archive.extractfile(entry) as stream:
                        records[entry.name] = {"bytes": entry.size,
                                              "sha256": hashlib.file_digest(stream, "sha256").hexdigest()}
        if not records:
            raise ValueError("The save backup is empty")
        return records

    try:
        report["before_package"] = package_info()
        report["before_foreground"] = foreground()
        report["before_userdata"] = userdata(stamp.strftime("%Y%m%d_userdata_before"))
        print("Saved data backed up: " + str(len(report["before_userdata"])) + " files", flush=True)
        result = adb("install", "-r", apk, timeout=600).decode("utf8", "replace")
        report["install_result"] = result.strip()
        if "Success" not in result:
            raise RuntimeError("Android package update failed: " + result)
        print("Package update succeeded; checking installed bytes and saved data", flush=True)
        report["after_package"] = package_info()
        installed = adb("shell", "pm", "path", PACKAGE).decode().strip().removeprefix("package:")
        report["installed_sha256"] = adb("shell", "sha256sum", installed, timeout=180).decode().split()[0]
        if report["installed_sha256"] != report["sha256"]:
            raise ValueError("Installed APK bytes differ from the build")
        report["after_userdata"] = userdata(stamp.strftime("%Y%m%d_userdata_after"))
        report["userdata_identical"] = report["before_userdata"] == report["after_userdata"]
        report["after_foreground"] = foreground()
        report["foreground_identical"] = report["before_foreground"] == report["after_foreground"]
        if not report["userdata_identical"]:
            raise ValueError("Saved data changed during installation; retain both backups for review")
        for key in ("userId", "appId", "dataDir"):
            if report["before_package"].get(key) != report["after_package"].get(key):
                raise ValueError("Application data ownership changed: " + key)
        if (report["after_package"]["versionName"] != receipt["version_name"]
                or int(report["after_package"]["versionCode"]) != receipt["version_code"]):
            raise ValueError("Installed version differs from the verified build")
        report.update(status="passed", saved_files_checked=len(report["after_userdata"]),
                      installed_apk_hash_matches=True)
    except Exception as error:
        report.update(status="failed", error=str(error))
        raise
    finally:
        text = json.dumps(report, ensure_ascii=True, indent=2) + "\n"
        (evidence / "report.json").write_text(text, encoding="utf8")
        (WORKSPACE / "reports/rurinokasane_install.json").write_text(text, encoding="utf8")
    apk.with_suffix(".installed.json").write_text(text, encoding="utf8")
    print(json.dumps({key: report[key] for key in ("status", "version_name", "saved_files_checked",
        "userdata_identical", "installed_apk_hash_matches", "foreground_identical", "game_launched")}))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
