"""Verify direct game entry and that both launches read one APK resource copy."""
from __future__ import annotations
import argparse
from datetime import datetime
import hashlib
import json
from pathlib import Path
import socket
import subprocess
import time
from zoneinfo import ZoneInfo
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[2]
PACKAGE = "io.jingyue.narcissu.psp"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", type=Path, required=True)
    parser.add_argument("--serial", required=True)
    parser.add_argument("--adb", type=Path, default=Path("D:/AndroidSDK-recovered/platform-tools/adb.exe"))
    args = parser.parse_args()
    stamp = datetime.now(ZoneInfo("Asia/Shanghai"))
    evidence = ROOT / "archive" / stamp.strftime("%Y-%m/%Y%m%d_%H%M%S_narcissu_android")
    evidence.mkdir(parents=True)

    def adb(*values, timeout=60):
        return subprocess.check_output([str(args.adb), "-s", args.serial, *map(str, values)], timeout=timeout)

    def debug(port, command):
        with socket.create_connection(("127.0.0.1", port), timeout=3) as stream:
            stream.sendall((command + "\n").encode("ascii"))
            value = bytearray()
            while b"\n" not in value:
                block = stream.recv(65536)
                if not block: raise OSError("Debug socket closed")
                value.extend(block)
                if len(value) > 16 * 1024 * 1024: raise ValueError("Oversize debug reply")
            return json.loads(value)

    with args.apk.open("rb") as stream:
        apk_hash = hashlib.file_digest(stream, "sha256").hexdigest()
    installed = adb("shell", "pm", "path", PACKAGE).decode().strip().removeprefix("package:")
    if not installed.startswith("/"): raise ValueError("Standalone application is not installed")
    if adb("shell", "sha256sum", installed).decode().split()[0] != apk_hash:
        raise ValueError("Installed APK differs from the selected build")
    with ZipFile(args.apk) as archive:
        manifest = json.loads(archive.read("assets/game-manifest.json"))
    port = int(adb("forward", "tcp:0", "localabstract:majiro-debug-" + PACKAGE).decode().strip())
    report = {"apk": str(args.apk.resolve()), "apk_sha256": apk_hash, "serial": args.serial,
              "application_id": PACKAGE, "evidence": str(evidence), "full_story_tested": False}
    try:
        adb("shell", "input", "keyevent", "224")
        adb("shell", "wm", "dismiss-keyguard")
        for label in ("first", "warm"):
            adb("shell", "am", "force-stop", PACKAGE)
            began = time.monotonic()
            adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.NarcissuActivity")
            deadline = began + 240
            while True:
                if time.monotonic() > deadline: raise TimeoutError("Game did not render: " + label)
                try:
                    status = debug(port, "STATUS")
                    render = debug(port, "RENDER_STATS")
                    if status.get("status") == "running" and render.get("output_ok") and render.get("screen_pixels", {}).get("visible_nonblack_pixels", 0) > 0:
                        break
                except (OSError, json.JSONDecodeError):
                    pass
                time.sleep(1)
            foreground = adb("shell", "dumpsys", "activity", "activities").decode("utf8", "replace")
            if PACKAGE + "/org.majiro.player.GameActivity" not in foreground:
                raise ValueError("GameActivity is not the active direct game entry")
            (evidence / (label + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
            resources = adb("shell", "run-as", PACKAGE, "find", "files", "-type", "f").decode().splitlines()
            if any(path.startswith("files/bundled/") or path.endswith((".arc", ".mp4")) for path in resources):
                raise ValueError("A second game resource copy was extracted")
            usage = adb("shell", "run-as", PACKAGE, "du", "-sk", "files", "cache").decode()
            private_bytes = sum(int(line.split()[0]) * 1024 for line in usage.splitlines())
            if private_bytes > 256 * 1024 * 1024:
                raise ValueError("Unexpected private storage size: " + str(private_bytes))
            pid = adb("shell", "pidof", PACKAGE + ":game").decode().strip()
            descriptors = adb("shell", "run-as", PACKAGE, "ls", "-l", "/proc/" + pid + "/fd").decode()
            (evidence / (label + "-fd.txt")).write_text(descriptors, encoding="utf8")
            if descriptors.count(installed) < 3:
                raise ValueError("Game archives are not held directly in the installed APK")
            report[label] = {"seconds_to_render": round(time.monotonic() - began, 3), "status": status,
                             "render": render, "private_bytes": private_bytes,
                             "apk_descriptors": descriptors.count(installed)}
            if label == "first":
                save_identity = status["save_identity"]
            elif status["save_identity"] != save_identity:
                raise ValueError("Save identity changed between launches")
        # A second desktop launch must return to the existing SDL activity.
        adb("shell", "input", "keyevent", "3")
        adb("shell", "am", "start", "-W", "-n", PACKAGE + "/.NarcissuActivity")
        resumed = debug(port, "STATUS")
        if resumed.get("status") != "running" or resumed.get("submitted_frames", 0) < status.get("submitted_frames", 0):
            raise ValueError("Repeated desktop launch restarted the game")
        if adb("shell", "pidof", PACKAGE + ":game").decode().strip() != pid:
            raise ValueError("Repeated desktop launch replaced the game process")
        report.update(status="passed", game_files_in_apk=len(manifest["files"]),
                      resources_extracted=False, warm_start_reuses_resources=True,
                      repeated_desktop_launch_reuses_game=True)
    finally:
        (evidence / "report.json").write_text(json.dumps(report, ensure_ascii=True, indent=2) + "\n", encoding="utf8")
        (evidence / "logcat.txt").write_bytes(adb("logcat", "-d", "-s", "MajiroPlayer:*", "Narcissu:*", "AndroidRuntime:*"))
        adb("forward", "--remove", "tcp:" + str(port))
    print(json.dumps({key: value for key, value in report.items() if key not in ("first", "warm")}, ensure_ascii=True))


if __name__ == "__main__":
    main()
