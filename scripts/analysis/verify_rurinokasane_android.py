"""Verify the installed Chinese standalone game without advancing its story."""
from __future__ import annotations

import argparse
from datetime import datetime
import hashlib
import json
from pathlib import Path
import subprocess
import time
from zoneinfo import ZoneInfo
from PIL import Image
import io

from verify_android_resume import debug

ROOT = Path(__file__).resolve().parents[2]
WORKSPACE = ROOT.parent
PACKAGE = "io.jingyue.rurinokasane"
COMPONENT = PACKAGE + "/.RurinokasaneActivity"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", type=Path, default=Path("D:/AndroidSDK-recovered/platform-tools/adb.exe"))
    args = parser.parse_args()
    stamp = datetime.now(ZoneInfo("Asia/Shanghai"))
    evidence = WORKSPACE / "archive" / stamp.strftime("%Y-%m/%Y%m%d_%H%M%S_rurinokasane_android")
    evidence.mkdir(parents=True)
    report = {"status": "running", "application_id": PACKAGE, "serial": args.serial,
              "created_at": stamp.isoformat(), "evidence": str(evidence),
              "full_story_tested": False, "in_game_input_events": 0}

    def adb(*values, timeout=60):
        return subprocess.check_output([str(args.adb), "-s", args.serial, *map(str, values)], timeout=timeout)

    port = None
    try:
        receipt = json.loads(args.apk.with_suffix(".build.json").read_text(encoding="utf8"))
        with args.apk.open("rb") as stream:
            digest = hashlib.file_digest(stream, "sha256").hexdigest()
        if receipt.get("status") != "passed" or receipt["sha256"] != digest or not receipt["text_mode_locked"]:
            raise ValueError("The selected APK has no matching verified Chinese build receipt")
        installed = adb("shell", "pm", "path", PACKAGE).decode().strip().removeprefix("package:")
        if not installed.startswith("/"):
            raise ValueError("Standalone game is not installed")
        if adb("shell", "sha256sum", installed).decode().split()[0] != digest:
            raise ValueError("Installed APK differs from the verified build")
        report.update(apk=str(args.apk.resolve()), apk_sha256=digest, installed_apk_hash_matches=True,
                      game_files_checked=receipt["game_files_checked"], version_name=receipt["version_name"])
        port = int(adb("forward", "tcp:0", "localabstract:majiro-debug-" + PACKAGE).decode().strip())
        adb("shell", "input", "keyevent", "224")
        adb("shell", "wm", "dismiss-keyguard")
        save_identity = None
        for label in ("cold", "warm"):
            adb("shell", "am", "force-stop", PACKAGE)
            began = time.monotonic()
            adb("shell", "am", "start", "-W", "-n", COMPONENT,
                "--es", "override_text_mode", "original", "--es", "diagnostic_mode", "original")
            deadline = began + 180
            while True:
                if time.monotonic() > deadline:
                    raise TimeoutError("Game startup timed out: " + label)
                try:
                    status = debug(port, "STATUS")
                    render = debug(port, "RENDER_STATS")
                    if status.get("problem") or status.get("status") in ("failed", "error"):
                        raise ValueError("Game startup failed: " + json.dumps(status, ensure_ascii=True))
                    # GPU display lists do not require a CPU screen texture;
                    # inspect the real screenshot after a successful present.
                    if status.get("status") == "running" and render.get("output_ok") and render.get("presented", 0) > 0:
                        break
                except (OSError, json.JSONDecodeError):
                    pass
                time.sleep(1)
            # Let startup logos settle naturally, without touching game views.
            time.sleep(8 if label == "cold" else 2)
            status = debug(port, "STATUS")
            render = debug(port, "RENDER_STATS")
            if status.get("status") != "running" or status.get("problem"):
                raise ValueError("Game stopped after startup")
            pid = adb("shell", "pidof", PACKAGE + ":game").decode().strip()
            log = adb("logcat", "-d", "--pid=" + pid, "-s", "MajiroPlayer:I", "AndroidRuntime:E").decode("utf8", "replace")
            (evidence / (label + "-logcat.txt")).write_text(log, encoding="utf8")
            if "requested=local text=local" not in log or "FATAL EXCEPTION" in log:
                raise ValueError("Chinese text mode was not fixed at startup or the process crashed")
            if save_identity is not None and status["save_identity"] != save_identity:
                raise ValueError("Save identity changed on cold restart")
            save_identity = status["save_identity"]
            files = adb("shell", "run-as", PACKAGE, "find", "files", "-type", "f").decode().splitlines()
            if any(path.startswith("files/bundled/") or path.endswith((".arc", ".wmv", ".mp4")) for path in files):
                raise ValueError("Game resources were extracted to a second private copy")
            descriptors = adb("shell", "run-as", PACKAGE, "ls", "-l", "/proc/" + pid + "/fd").decode()
            (evidence / (label + "-fd.txt")).write_text(descriptors, encoding="utf8")
            if descriptors.count(installed) < 8:
                raise ValueError("Original archives are not held directly in the installed APK")
            screenshot = adb("exec-out", "screencap", "-p")
            (evidence / (label + ".png")).write_bytes(screenshot)
            picture = Image.open(io.BytesIO(screenshot)).convert("RGB")
            width, height = picture.size
            center = picture.crop((width // 4, height // 3, width * 3 // 4, height * 2 // 3)).resize((160, 90))
            if len(center.getcolors(160 * 90) or []) < 32:
                raise ValueError("Actual game screen is blank or uniform")
            report[label] = {"seconds_to_check": round(time.monotonic() - began, 3), "status": status,
                             "render": render, "text_mode": "local", "apk_descriptors": descriptors.count(installed)}
        before = debug(port, "RENDER_STATS")
        adb("shell", "input", "keyevent", "3")
        time.sleep(1)
        (evidence / "desktop-icon.png").write_bytes(adb("exec-out", "screencap", "-p"))
        adb("shell", "am", "start", "-W", "-n", COMPONENT)
        time.sleep(2)
        resumed = debug(port, "STATUS")
        after = debug(port, "RENDER_STATS")
        same_pid = adb("shell", "pidof", PACKAGE + ":game").decode().strip() == pid
        if not same_pid or resumed["save_identity"] != save_identity or resumed.get("status") != "running" or resumed.get("problem"):
            raise ValueError("Desktop relaunch did not retain the running game and save identity")
        if after["failures"] != before["failures"] or after["presented"] <= before["presented"] or not after.get("output_ok"):
            raise ValueError("Foreground did not restore the game renderer")
        report["foreground_resume"] = {"same_process": same_pid, "same_save_identity": True,
                                        "presented_delta": after["presented"] - before["presented"],
                                        "new_render_failures": after["failures"] - before["failures"]}
        (evidence / "ready-to-test.png").write_bytes(adb("exec-out", "screencap", "-p"))
        report.update(status="passed", text_mode_locked=True, caller_language_override_ignored=True,
                      save_identity=save_identity, resources_extracted=False, ready_for_user_test=True)
    except Exception as error:
        report.update(status="failed", error=str(error))
        raise
    finally:
        (evidence / "report.json").write_text(json.dumps(report, ensure_ascii=True, indent=2) + "\n", encoding="utf8")
        if port is not None:
            adb("forward", "--remove", "tcp:" + str(port))
    (WORKSPACE / "reports/rurinokasane_standalone_20261205.json").write_text(
        json.dumps(report, ensure_ascii=True, indent=2) + "\n", encoding="utf8")
    print(json.dumps({key: value for key, value in report.items() if key not in ("cold", "warm", "foreground_resume")}, ensure_ascii=True))


if __name__ == "__main__":
    main()
