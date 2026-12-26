"""只读采集并比较 Shiori 的 Majiro/CS2 Android 实测；不启动或停止应用。"""
from __future__ import annotations

import argparse
import csv
import json
import math
from pathlib import Path
import re
import statistics
import subprocess
import sys
import time

SCHEMA = "shiori.android.measurement.v1"
PACKAGE = "io.jingyue.shiori"
ENGINES = {
    "majiro": (PACKAGE + ":game", "org.majiro.player.GameActivity"),
    "cs2": (PACKAGE + ":cs2", "org.catsystem2.player.PlayerActivity"),
}
SCENARIOS = ("cold_launch", "static_reading", "skip_transition", "save_restore")
COUNTERS = ("presented", "host_ticks", "gles_swaps", "tick_wall_us", "egl_swap_us")
PROPS = ("ro.build.fingerprint", "ro.product.model", "ro.build.version.sdk", "ro.product.cpu.abi")
LOG = re.compile(
    r"^(?:\d\d-\d\d\s+[\d:.]+|\d+\.\d+)\s+(?P<pid>\d+)\s+\d+\s+"
    r"[VDIWEF]\s+(?P<tag>[^:]+):\s*(?P<message>.*)$"
)


class MeasurementError(ValueError):
    pass


def metric(source, unit, samples, **details):
    result = {"source": source, "unit": unit, "samples": list(samples)}
    result.update(details)
    return result


def percentile(values, fraction=0.95):
    if not values:
        raise MeasurementError("不能对空样本计算百分位数")
    ordered = sorted(values)
    return ordered[math.ceil(fraction * len(ordered)) - 1]


def intervals(values, scale=1.0):
    result = []
    rejected = 0
    for before, after in zip(values, values[1:]):
        if after > before:
            result.append((after - before) / scale)
        else:
            rejected += 1
    return result, rejected


def parse_meminfo(text, process):
    header = re.search(r"MEMINFO in pid\s+(\d+)\s+\[([^]]+)\]", text)
    if not header or header.group(2) != process:
        return None
    pss = re.search(r"^\s*TOTAL\s+(\d+)(?:\s+\d+){3,}", text, re.MULTILINE)
    rss = re.search(r"^\s*TOTAL RSS:\s*(\d+)", text, re.MULTILINE)
    if not pss:
        return None
    return {
        "pid": int(header.group(1)),
        "pss_kib": int(pss.group(1)),
        "rss_kib": int(rss.group(1)) if rss else None,
    }


def _parse_gfxinfo_blocks(text, engine):
    component = PACKAGE + "/" + ENGINES[engine][1]
    process = ENGINES[engine][0]
    current_process = None
    current_pid = None
    matching = False
    profile = False
    columns = None
    block = None
    blocks = []
    rejected = 0
    for raw in text.splitlines():
        line = raw.strip()
        if line.startswith("** Graphics info for pid "):
            header = re.fullmatch(r"\*\* Graphics info for pid (\d+) \[([^]]+)\] \*\*", line)
            current_pid = int(header.group(1)) if header else None
            current_process = header.group(2) if header else ""
            matching = False
            profile = False
            columns = None
            block = None
        elif line.startswith("Window:"):
            matching = line == "Window: " + component and current_process in (None, process)
            profile = False
            columns = None
            block = None
        elif line == "---PROFILEDATA---":
            if profile and block is not None:
                blocks.append(block)
            profile = not profile
            columns = None
            block = None
        elif profile and matching and line:
            if columns is None:
                columns = [name.strip() for name in line.split(",") if name.strip()]
                if {"Flags", "FrameCompleted"}.issubset(columns):
                    block = {"pid": current_pid, "timestamps": []}
                else:
                    columns = []
                continue
            if block is None:
                continue
            try:
                row = next(csv.reader([line]))
                values = dict(zip(columns, (value.strip() for value in row)))
                flags = int(values["Flags"], 0)
                completed = int(values["FrameCompleted"])
                if flags != 0 or completed <= 0:
                    continue
                block["timestamps"].append(completed)
            except (KeyError, TypeError, ValueError):
                rejected += 1
    return blocks, rejected


def parse_gfxinfo(text, engine):
    """Return (FrameCompleted timestamps, rejected rows, matching profile blocks)."""
    blocks, rejected = _parse_gfxinfo_blocks(text, engine)
    return ([stamp for block in blocks for stamp in block["timestamps"]], rejected, len(blocks))


class _GfxinfoHistory:
    def __init__(self, baseline, engine):
        self.engine = engine
        self.rejected_rows = 0
        self.profile_blocks = 0
        self.ambiguous = False
        self.available = False
        self.baseline_frames = 0
        self.previous_pid = None
        self.previous_frames = []
        self.cutoff = 0
        self.fresh = set()
        self.frame_pairs = set()
        self.rejected_pairs = set()
        blocks = self._read(baseline)
        if self.ambiguous or not blocks:
            return
        if len(blocks) != 1 or not self._valid_pid(blocks[0]["pid"]):
            self.ambiguous = True
            return
        frames = blocks[0]["timestamps"]
        if not self._monotonic(frames):
            self.ambiguous = True
            return
        self.available = True
        self.previous_pid = blocks[0]["pid"]
        self.previous_frames = frames
        self.baseline_frames = len(frames)
        self.cutoff = frames[-1] if frames else 0

    @staticmethod
    def _valid_pid(pid):
        return not isinstance(pid, bool) and isinstance(pid, int) and pid > 0

    @staticmethod
    def _monotonic(frames):
        return all(before < after for before, after in zip(frames, frames[1:]))

    def _read(self, text):
        blocks, rejected = _parse_gfxinfo_blocks(text, self.engine)
        self.profile_blocks += len(blocks)
        self.rejected_rows += rejected
        if rejected:
            self.ambiguous = True
        return blocks

    def update(self, text):
        if self.ambiguous:
            return
        blocks = self._read(text)
        if self.ambiguous:
            return
        if not self.available:
            if blocks:
                self.ambiguous = True
            return
        if len(blocks) != 1 or not self._valid_pid(blocks[0]["pid"]):
            self.ambiguous = True
            return
        block = blocks[0]
        frames = block["timestamps"]
        if block["pid"] != self.previous_pid or not self._monotonic(frames):
            self.ambiguous = True
            return
        previous = self.previous_frames
        if previous:
            if not frames:
                self.ambiguous = True
                return
            retained = [stamp for stamp in frames if stamp <= previous[-1]]
            if not retained or len(retained) > len(previous) or \
                    retained != previous[len(previous) - len(retained):]:
                self.ambiguous = True
                return
        self.fresh.update(stamp for stamp in frames if stamp > self.cutoff)
        for before, after in zip(frames, frames[1:]):
            if before > self.cutoff:
                self.frame_pairs.add((before, after))
            elif after > self.cutoff:
                self.rejected_pairs.add((before, after))
        self.previous_frames = frames

    def metrics(self):
        if not self.available or self.ambiguous or not self.fresh:
            return {}
        result = {}
        if self.frame_pairs:
            result["gfx_frame_interval_ms"] = metric(
                "android.dumpsys_gfxinfo.frame_completed", "ms",
                [(after - before) / 1_000_000 for before, after in sorted(self.frame_pairs)],
                series_count=1, rejected_rows=self.rejected_rows,
                rejected_intervals=len(self.rejected_pairs))
        result["gfx_observed_frames"] = metric(
            "android.dumpsys_gfxinfo.frame_completed", "frames", [len(self.fresh)],
            aggregation="total", series_count=1, profile_blocks=self.profile_blocks,
            baseline_frames=self.baseline_frames, rejected_rows=self.rejected_rows)
        return result


def _duration_ms(value):
    match = re.fullmatch(r"(?:(\d+)s)?(?:(\d+)ms)?", value)
    if not match or not any(match.groups()):
        raise ValueError(value)
    return int(match.group(1) or 0) * 1000 + int(match.group(2) or 0)


def _validate_timing(seconds, interval):
    values = (seconds, interval)
    if any(isinstance(value, bool) or not isinstance(value, (int, float)) or
           not math.isfinite(value) or value <= 0 for value in values):
        raise MeasurementError("seconds/interval 必须是大于零的有限数")


def parse_logcat(text, engine, target_pids):
    samples = {}
    rows = {}
    columns = None
    current = None
    component = PACKAGE + "/" + ENGINES[engine][1]

    def add(name, value, source, unit="ms", **details):
        if name not in samples:
            samples[name] = metric(source, unit, [], **details)
        samples[name]["samples"].append(value)

    for raw in text.splitlines():
        header = LOG.match(raw)
        if header:
            pid = int(header.group("pid"))
            current = (pid, header.group("tag"))
            message = header.group("message")
        elif raw.startswith("---------") or not raw.strip():
            current = None
            continue
        elif current:
            pid, current_tag = current
            message = raw
        else:
            continue
        tag = current[1]
        if tag in ("ActivityManager", "ActivityTaskManager"):
            displayed = re.search(r"\bDisplayed\s+(\S+):\s+\+(\S+)", message)
            if displayed and displayed.group(1) == component:
                try:
                    duration = _duration_ms(displayed.group(2))
                except ValueError:
                    continue
                add("activity_displayed_ms", duration, "android.activity_displayed",
                    minimum_samples=5)
        if pid not in target_pids:
            continue
        if tag == "MajiroPlayer" and engine == "majiro":
            startup = re.search(r"\bstartup phase=java_open elapsed_ms=(\d+)\b", message)
            if startup:
                add("majiro_java_open_ms", int(startup.group(1)),
                    "majiro.diagnostic.java_open", minimum_samples=5)
        if tag != "CS2Perf" or engine != "cs2":
            continue
        if message.startswith("f,session,post,"):
            columns = next(csv.reader([message]))
            continue
        if message.startswith("f,"):
            if not columns:
                continue
            try:
                values = dict(zip(columns, next(csv.reader([message]))))
                row = {name: int(values[name]) for name in
                       ("session", "post", "post_mono_us", "compose_transition_us")}
            except (KeyError, TypeError, ValueError):
                continue
            rows.setdefault(row["session"], []).append(row)
            continue
        fields = dict(re.findall(r"(\w+)=([^\s]+)", message))
        try:
            if message.startswith("first_post "):
                add("cs2_open_to_first_post_ms", int(fields["open_to_post_us"]) / 1000,
                    "cs2perf.first_post.open_to_post_us", minimum_samples=5)
            elif message.startswith("open "):
                add("cs2_native_open_ms", int(fields["native_us"]) / 1000,
                    "cs2perf.open.native_us", minimum_samples=5)
        except (KeyError, ValueError):
            continue

    frame_values = []
    transition_values = []
    observed_counts = []
    rejected = 0
    duplicates = 0
    for session_rows in rows.values():
        previous = None
        seen = set()
        observed = 0
        for row in session_rows:
            identity = (row["post"], row["post_mono_us"])
            if identity in seen:
                duplicates += 1
                continue
            seen.add(identity)
            if row["post"] <= 0 or row["post_mono_us"] <= 0:
                rejected += 1
                previous = None
                continue
            observed += 1
            if row["compose_transition_us"] >= 0:
                transition_values.append(row["compose_transition_us"] / 1000)
            if previous is not None:
                if row["post"] == previous["post"] + 1 and row["post_mono_us"] > previous["post_mono_us"]:
                    frame_values.append((row["post_mono_us"] - previous["post_mono_us"]) / 1000)
                else:
                    rejected += 1
            previous = row
        if observed:
            observed_counts.append(observed)
    if rows:
        samples["cs2_frame_interval_ms"] = metric(
            "cs2perf.post_mono_us", "ms", frame_values,
            series_count=len(rows), rejected_intervals=rejected, duplicate_rows=duplicates)
        samples["cs2_compose_transition_ms"] = metric(
            "cs2perf.compose_transition_us", "ms", transition_values,
            series_count=len(rows))
        samples["cs2_observed_posts"] = metric(
            "cs2perf.post", "frames", observed_counts,
            aggregation="total", series_count=len(rows), duplicate_rows=duplicates)
    return samples


def read_counter_export(path):
    snapshots = []
    for number, line in enumerate(Path(path).read_text(encoding="utf8").splitlines(), 1):
        if not line.strip():
            continue
        try:
            item = json.loads(line)
            stamp = item["monotonic_ns"]
            pid = item["pid"]
            values = item["counters"]
            if isinstance(stamp, bool) or not isinstance(stamp, int) or stamp <= 0:
                raise ValueError("monotonic_ns")
            if isinstance(pid, bool) or not isinstance(pid, int) or pid <= 0:
                raise ValueError("pid")
            if not isinstance(values, dict):
                raise ValueError("counters")
        except (json.JSONDecodeError, KeyError, TypeError, ValueError) as error:
            raise MeasurementError(f"计数器 JSONL 第 {number} 行无效: {error}") from error
        counters = {}
        for name in COUNTERS:
            if name not in values:
                continue
            value = values[name]
            if isinstance(value, bool) or not isinstance(value, int) or value < 0:
                raise MeasurementError(f"计数器 JSONL 第 {number} 行的 {name} 不是非负整数")
            counters[name] = value
        if not counters:
            raise MeasurementError(f"计数器 JSONL 第 {number} 行没有受支持字段")
        snapshots.append({
            "source": "majiro.render_counters",
            "session": str(item.get("session", pid)),
            "pid": pid,
            "monotonic_ns": stamp,
            "values": counters,
        })
    return snapshots


def counter_metrics(snapshots):
    if not isinstance(snapshots, list):
        raise MeasurementError("counters 必须是数组")
    groups = {}
    for item in snapshots:
        try:
            key = (item["source"], str(item["session"]), item["pid"])
            stamp = item["monotonic_ns"]
            values = item["values"]
            if key[0] != "majiro.render_counters" or not key[1] or \
                    isinstance(key[2], bool) or not isinstance(key[2], int) or key[2] <= 0 or \
                    isinstance(stamp, bool) or not isinstance(stamp, int) or stamp <= 0 or \
                    not isinstance(values, dict):
                raise ValueError
            for name, value in values.items():
                if name in COUNTERS and (isinstance(value, bool) or not isinstance(value, int) or value < 0):
                    raise ValueError
        except (KeyError, TypeError, ValueError) as error:
            raise MeasurementError("counters 含无效快照") from error
        groups.setdefault(key, []).append(item)
    multi_series = len(groups) > 1
    names = {name for item in snapshots for name in item["values"] if name in COUNTERS}
    result = {}
    for name in sorted(names):
        deltas = []
        missing = resets = bad_time = valid_pairs = 0
        complete = True
        for (source, _session, _pid), readings in groups.items():
            if not any(name in reading["values"] for reading in readings):
                continue
            group_delta = 0
            pairs = 0
            for before, after in zip(readings, readings[1:]):
                if after["monotonic_ns"] <= before["monotonic_ns"]:
                    bad_time += 1
                    complete = False
                    continue
                if name not in before["values"] or name not in after["values"]:
                    missing += 1
                    complete = False
                    continue
                pairs += 1
                difference = after["values"][name] - before["values"][name]
                if difference < 0:
                    resets += 1
                    complete = False
                    continue
                valid_pairs += 1
                group_delta += difference
            if pairs:
                deltas.append(group_delta)
            elif len(readings) > 1:
                complete = False
        result["counter." + name] = metric(
            "majiro.render_counters." + name, "us" if name.endswith("_us") else "count",
            deltas, aggregation="total", complete=complete and bool(deltas) and not multi_series,
            valid_pairs=valid_pairs, missing_pairs=missing, reset_pairs=resets,
            nonmonotonic_pairs=bad_time, series_count=len(groups), multi_series=multi_series)
    return result


class Adb:
    def __init__(self, executable="adb", serial=None):
        self.prefix = [executable]
        if serial:
            self.prefix += ["-s", serial]

    def run(self, *arguments):
        result = subprocess.run(
            [*self.prefix, *arguments], check=True, capture_output=True,
            text=True, encoding="utf-8", errors="replace", timeout=60)
        return result.stdout

    def shell(self, *arguments):
        return self.run("shell", *arguments)

    def logcat(self):
        return self.run(
            "logcat", "-d", "-v", "threadtime", "ActivityManager:I",
            "ActivityTaskManager:I", "MajiroPlayer:I", "CS2Perf:I", "*:S")


def appended_logs(before, after):
    if before and not after.startswith(before):
        raise MeasurementError("采集期间 logcat 缓冲区已回卷；请增大设备日志缓冲区后重采，不要清空日志")
    return after[len(before):]


def collect_measurement(adb, engine, scenario, workload, seconds, interval, counters_path=None):
    _validate_timing(seconds, interval)
    process = ENGINES[engine][0]
    package_dump = adb.shell("dumpsys", "package", PACKAGE)
    code = re.search(r"^\s*versionCode=(\d+)", package_dump, re.MULTILINE)
    name = re.search(r"^\s*versionName=(\S+)", package_dump, re.MULTILINE)
    if not code or not name:
        raise MeasurementError("dumpsys package 缺少 Shiori 版本标识")
    device = {prop: adb.shell("getprop", prop).strip() for prop in PROPS}
    if any(not value for value in device.values()):
        raise MeasurementError("设备属性不完整，无法保证兼容性")
    before_log = adb.logcat()
    gfx_history = _GfxinfoHistory(
        adb.shell("dumpsys", "gfxinfo", PACKAGE, "framestats"), engine)
    started = time.monotonic()
    print("只读采集已开始；请按协议手工操作游戏。工具不会启动、停止或保存游戏。", file=sys.stderr)
    deadline = started + seconds
    pids = set()
    pss_values = []
    rss_values = []
    attempts = 0
    while True:
        memory = parse_meminfo(adb.shell("dumpsys", "meminfo", process), process)
        attempts += 1
        if memory:
            pids.add(memory["pid"])
            pss_values.append(memory["pss_kib"])
            if memory["rss_kib"] is not None:
                rss_values.append(memory["rss_kib"])
        gfx_history.update(adb.shell("dumpsys", "gfxinfo", PACKAGE, "framestats"))
        remaining = deadline - time.monotonic()
        if remaining <= 0:
            break
        time.sleep(min(interval, remaining))
    recent = appended_logs(before_log, adb.logcat())
    samples = parse_logcat(recent, engine, pids)
    samples["meminfo_pss_kib"] = metric(
        "android.dumpsys_meminfo.total_pss", "KiB", pss_values,
        attempts=attempts, missing_samples=attempts - len(pss_values))
    samples["meminfo_rss_kib"] = metric(
        "android.dumpsys_meminfo.total_rss", "KiB", rss_values,
        attempts=attempts, missing_samples=attempts - len(rss_values))
    samples.update(gfx_history.metrics())
    snapshots = read_counter_export(counters_path) if counters_path else []
    return {
        "schema": SCHEMA,
        "package": PACKAGE,
        "engine": engine,
        "scenario": scenario,
        "process": process,
        "workload_id": workload,
        "duration_ms": round(seconds * 1000),
        "build": {"version_code": code.group(1), "version_name": name.group(1)},
        "device": device,
        "samples": samples,
        "counters": snapshots,
        "manual": {},
        "collection": {
            "read_only": True,
            "meminfo_attempts": attempts,
            "gfx_profile_blocks": gfx_history.profile_blocks,
            "gfx_baseline_frames": gfx_history.baseline_frames,
            "gfx_ambiguous_history": gfx_history.ambiguous,
            "target_pids": sorted(pids),
            "logcat_records_scope": "only appended, filtered tags; raw logs not exported",
        },
    }


def validate_measurement(data):
    if not isinstance(data, dict) or data.get("schema") != SCHEMA:
        raise MeasurementError("测量文件 schema 不兼容")
    for key in ("package", "engine", "scenario", "process", "workload_id", "build", "device"):
        if key not in data:
            raise MeasurementError(f"测量文件缺少 {key}")
    if data["package"] != PACKAGE:
        raise MeasurementError("测量文件不属于 io.jingyue.shiori")
    if data["engine"] not in ENGINES or data["scenario"] not in SCENARIOS:
        raise MeasurementError("未知引擎或场景")
    if data["process"] != ENGINES[data["engine"]][0]:
        raise MeasurementError("进程与引擎不匹配")
    if not isinstance(data["workload_id"], str) or not data["workload_id"].strip():
        raise MeasurementError("workload_id 必须是非私密的固定场景标识")
    if not isinstance(data["duration_ms"], int) or data["duration_ms"] <= 0:
        raise MeasurementError("duration_ms 必须为正整数")
    for key, fields in (("build", ("version_code", "version_name")), ("device", PROPS)):
        if not isinstance(data[key], dict) or any(not str(data[key].get(field, "")) for field in fields):
            raise MeasurementError(f"{key} 元数据不完整")
    if not isinstance(data.get("samples"), dict) or not isinstance(data.get("manual"), dict):
        raise MeasurementError("samples/manual 必须是对象")
    if data["scenario"] == "static_reading" and data["duration_ms"] < 60_000:
        raise MeasurementError("静读测量必须至少持续 60000 ms")
    return data


def load_measurement(path):
    try:
        data = json.loads(Path(path).read_text(encoding="utf8"))
    except (OSError, json.JSONDecodeError) as error:
        raise MeasurementError(f"无法读取 {path}: {error}") from error
    return validate_measurement(data)


def summary(definition):
    values = definition["samples"]
    result = {"n": len(values)}
    for key, value in definition.items():
        if key not in ("samples", "source", "unit", "minimum_samples", "protocol", "aggregation"):
            result[key] = value
    if not values:
        return result
    if definition.get("aggregation") == "total":
        result["total"] = sum(values)
        return result
    result.update({
        "mean": statistics.fmean(values),
        "median": statistics.median(values),
        "p95": percentile(values),
        "min": min(values),
        "max": max(values),
    })
    return result


def checked_metrics(data, section):
    result = {}
    for name, definition in data.get(section, {}).items():
        if not isinstance(definition, dict):
            raise MeasurementError(f"{section}.{name} 必须是对象")
        source = definition.get("source")
        unit = definition.get("unit")
        values = definition.get("samples")
        if not isinstance(source, str) or not source or not isinstance(unit, str) or not unit:
            raise MeasurementError(f"{section}.{name} 缺少 source/unit")
        if not isinstance(values, list):
            raise MeasurementError(f"{section}.{name}.samples 必须是数组")
        checked = []
        for value in values:
            if isinstance(value, bool) or not isinstance(value, (int, float)) or not math.isfinite(value) or value < 0:
                raise MeasurementError(f"{section}.{name} 含无效样本")
            checked.append(value)
        normalized = dict(definition)
        normalized["samples"] = checked
        minimum = definition.get("minimum_samples", 1)
        if isinstance(minimum, bool) or not isinstance(minimum, int) or minimum <= 0:
            raise MeasurementError(f"{section}.{name}.minimum_samples 必须为正整数")
        if definition.get("aggregation", "samples") not in ("samples", "total"):
            raise MeasurementError(f"{section}.{name}.aggregation 无效")
        if not isinstance(definition.get("complete", True), bool):
            raise MeasurementError(f"{section}.{name}.complete 必须是布尔值")
        if section == "manual":
            if not definition.get("protocol") or isinstance(definition.get("video_fps"), bool) \
                    or not isinstance(definition.get("video_fps"), int) or definition["video_fps"] <= 0:
                raise MeasurementError(f"手工指标 {name} 必须声明 protocol 和正整数 video_fps")
            normalized["manual"] = True
            normalized.setdefault("minimum_samples", 5)
        result[name] = normalized
    return result


def compare_measurements(baseline, candidate):
    validate_measurement(baseline)
    validate_measurement(candidate)
    for key in ("package", "engine", "scenario", "process", "workload_id", "duration_ms", "device"):
        if baseline[key] != candidate[key]:
            raise MeasurementError(f"基线与候选的 {key} 不兼容")
    baseline_metrics = checked_metrics(baseline, "samples")
    candidate_metrics = checked_metrics(candidate, "samples")
    for data, target in ((baseline, baseline_metrics), (candidate, candidate_metrics)):
        target.update(counter_metrics(data.get("counters", [])))
        for name, definition in checked_metrics(data, "manual").items():
            if name in target:
                raise MeasurementError(f"手工指标与自动指标重名: {name}")
            target[name] = definition
    comparisons = {}
    for name in sorted(set(baseline_metrics) | set(candidate_metrics)):
        before = baseline_metrics.get(name)
        after = candidate_metrics.get(name)
        if before is None or after is None:
            comparisons[name] = {"status": "missing", "side": "baseline" if before is None else "candidate"}
            continue
        left = summary(before)
        right = summary(after)
        row = {"baseline": left, "candidate": right, "unit": before["unit"],
               "source": before["source"]}
        incompatible_fields = [
            key for key in ("source", "unit", "aggregation", "protocol", "video_fps")
            if before.get(key) != after.get(key)
        ]
        if incompatible_fields:
            row["status"] = "rejected_incompatible_metric"
            row["incompatible_fields"] = incompatible_fields
            row["candidate_source"] = after["source"]
            row["candidate_unit"] = after["unit"]
        elif not left["n"] or not right["n"]:
            row["status"] = "no_samples"
        elif not before.get("complete", True) or not after.get("complete", True):
            row["status"] = "incomplete_counter_delta"
        elif left["n"] < before.get("minimum_samples", 1) or right["n"] < after.get("minimum_samples", 1):
            row["status"] = "insufficient_samples"
        else:
            row["status"] = "ok"
            if before.get("aggregation") == "total":
                row["delta_total"] = right["total"] - left["total"]
            else:
                row["delta"] = {key: right[key] - left[key] for key in ("mean", "median", "p95", "max")}
        comparisons[name] = row
    return {
        "schema": "shiori.android.comparison.v1",
        "package": PACKAGE,
        "engine": baseline["engine"],
        "scenario": baseline["scenario"],
        "workload_id": baseline["workload_id"],
        "baseline_build": baseline["build"],
        "candidate_build": candidate["build"],
        "status": "ok" if comparisons and all(row["status"] == "ok" for row in comparisons.values()) else "incomplete",
        "metrics": comparisons,
    }


PROTOCOL = r"""
设备要求（Windows PowerShell）
- Python 3.9+、adb 在 PATH；真机 Android 8.0+ / ARM64，USB 调试已授权。只支持
  io.jingyue.shiori，Majiro 进程 :game，CS2 进程 :cs2。无需 root。
- 基线/候选须在同一设备、相同系统指纹/型号/SDK/ABI、相同显示模式与刷新率下测量。
  固定游戏目录、脚本检查点、存档副本、操作路线和时长；workload_id 填非私密标识。
- CS2Perf 必须在游戏 nativeOpen 前已配置为 DEBUG，否则 CS2Perf 指标缺失；工具不改属性。
  保留足够大的 logcat 缓冲区；若回卷，本次采集失败。不要清日志。
- 静读至少 60 秒；冷启动通过正常 UI 准备进程未运行状态并手工启动，至少 5 次。
  工具只读 dumpsys/getprop/logcat -d，不安装、不 force-stop、不 input、不改存档或设备文件。

采集（先启动命令，再立即手工操作；示例采集 60 秒）
python -B -X utf8 scripts/analysis/android_measurement.py collect --engine cs2 --scenario skip_transition --workload-id checkpoint-a --seconds 60 --output candidate.cs2.json
python -B -X utf8 scripts/analysis/android_measurement.py collect --engine majiro --scenario static_reading --workload-id checkpoint-a --seconds 60 --output baseline.majiro.json
可选 --serial 设备序列号、--interval 轮询秒数、--adb adb.exe 路径。默认 1 秒轮询；
内存 max 是这些观测点的峰值，不声称捕获不可见的瞬时峰值。gfxinfo 在计时前只读建立精确
进程/窗口基线，仅统计基线后新完成且 Flags=0 的 FrameCompleted 纳秒时间戳；不跨基线边界
计算帧间隔。进程/窗口重启、滚动历史不连续或行解析失败时省略 gfx 指标，不跨运行汇总或填零；
高刷新率下仍可能漏帧。CS2Perf 有序列号，会拒绝跨缺口/重置的帧间隔。

Majiro 可选计数器：--counters counters.jsonl。每行格式：
{"monotonic_ns":123456789,"pid":1234,"session":"optional-id","counters":{"presented":10,"host_ticks":20,"gles_swaps":3,"tick_wall_us":1000,"egl_swap_us":500}}
由现有 majiro-debug-io.jingyue.shiori socket 的 RENDER_COUNTERS 只读响应生成；monotonic_ns
是每次收到响应时主机 time.monotonic_ns()，pid 是该次 :game 进程。约每秒采样，进程未运行
时不伪造零值。工具不读取私有响应字段，只保留上述五个计数器。缺失、倒退、PID/会话变化
分别处理；有缺失或重置的累计段标为 incomplete，不输出负增量或猜测总量。

比较（基线、候选顺序固定）
python -B -X utf8 scripts/analysis/android_measurement.py compare baseline.json candidate.json --output comparison.json
设备/引擎/场景/进程/workload_id/时长不一致会拒绝整份比较；来源、单位或手工协议不一致
会拒绝对应指标。JSON 中 n 是实际样本数，frames 指标的 total 是实际观测事件数；
P95 使用 nearest-rank（排序后 ceil(0.95*n)）。delta = candidate - baseline；不设无实测阈值。

不支持指标的手工协议
- 当前没有 Majiro 引擎首帧耗时，也没有两引擎通用的存/读完成耗时、累计文件打开数或
  唤醒计数。activity_displayed 与 cs2_open_to_first_post 各自保留原语义，不冒充完整
  “点击至游戏首帧”。无法取得真实计数时保持缺失，不填估算。
- 冷启动点击至首帧、存/读延迟可用同一台外置摄像机（固定 >=240 fps）测量：从首帧可见
  手指接触/点击开始；冷启动到首个完整游戏画面，存档到游戏自己的保存完成提示，读档到
  确认读取后的首个完整恢复画面。每轮记录起止视频帧号，时长=(止-起)*1000/video_fps；
  至少 5 轮，使用专用存档副本和相同检查点。若游戏没有明确完成提示，则该延迟不可测量。
- 将逐轮实测值放入导出 JSON 的 manual 节（自动采集不会修改存档）：
"manual": {"save_latency_ms": {"source":"external-video", "protocol":"shiori.external-video.v1", "video_fps":240, "unit":"ms", "samples":[], "minimum_samples":5}}
  restore_latency_ms / cold_tap_to_first_frame_ms 使用同一协议。两侧 video_fps 必须相同。
  存读档还须逐轮人工核对句子、已读状态、语音结束点和画面；这些结论不能由耗时替代。
""".strip()


def write_json(path, value):
    text = json.dumps(value, ensure_ascii=False, indent=2, allow_nan=False) + "\n"
    if path:
        Path(path).write_text(text, encoding="utf8")
    else:
        sys.stdout.write(text)


def main(argv=None):
    parser = argparse.ArgumentParser(
        description=__doc__, epilog="用 protocol 子命令查看中文设备要求、采集和手工测量协议。")
    commands = parser.add_subparsers(dest="command", required=True)
    collect = commands.add_parser("collect", help="只读采集并导出规范化 JSON")
    collect.add_argument("--engine", choices=ENGINES, required=True)
    collect.add_argument("--scenario", choices=SCENARIOS, required=True)
    collect.add_argument("--workload-id", required=True)
    collect.add_argument("--seconds", type=float, default=60.0)
    collect.add_argument("--interval", type=float, default=1.0)
    collect.add_argument("--counters", type=Path, help="Majiro RENDER_COUNTERS 元数据 JSONL")
    collect.add_argument("--adb", default="adb")
    collect.add_argument("--serial")
    collect.add_argument("--output", type=Path, required=True)
    compare = commands.add_parser("compare", help="比较基线与候选导出")
    compare.add_argument("baseline", type=Path)
    compare.add_argument("candidate", type=Path)
    compare.add_argument("--output", type=Path)
    commands.add_parser("protocol", help="显示中文设备要求和完整协议")
    args = parser.parse_args(argv)
    try:
        if args.command == "protocol":
            print(PROTOCOL)
        elif args.command == "compare":
            result = compare_measurements(load_measurement(args.baseline), load_measurement(args.candidate))
            write_json(args.output, result)
        else:
            _validate_timing(args.seconds, args.interval)
            if args.scenario == "static_reading" and args.seconds < 60:
                raise MeasurementError("静读采集 --seconds 必须至少为 60")
            if args.counters and args.engine != "majiro":
                raise MeasurementError("--counters 仅用于 Majiro")
            result = collect_measurement(
                Adb(args.adb, args.serial), args.engine, args.scenario, args.workload_id,
                args.seconds, args.interval, args.counters)
            write_json(args.output, result)
    except (MeasurementError, OSError, subprocess.SubprocessError) as error:
        parser.exit(2, f"错误: {error}\n")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
