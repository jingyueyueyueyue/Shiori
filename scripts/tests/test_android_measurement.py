"""Offline synthetic checks for the production Android measurement analyzer."""
import copy
import io
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest import mock

sys.path.insert(0, str(Path(__file__).resolve().parents[1] / "analysis"))
import android_measurement as measurement


PACKAGE = measurement.PACKAGE
DEVICE = {name: value for name, value in zip(measurement.PROPS, ("fingerprint", "model", "35", "arm64-v8a"))}


def sample(values=(1, 2, 3), source="test.source", unit="ms", **details):
    return measurement.metric(source, unit, values, **details)


def export(engine="cs2", scenario="skip_transition", **changes):
    data = {
        "schema": measurement.SCHEMA,
        "package": PACKAGE,
        "engine": engine,
        "scenario": scenario,
        "process": measurement.ENGINES[engine][0],
        "workload_id": "synthetic-checkpoint-a",
        "duration_ms": 60_000,
        "build": {"version_code": "24", "version_name": "candidate"},
        "device": copy.deepcopy(DEVICE),
        "samples": {},
        "counters": [],
        "manual": {},
    }
    data.update(changes)
    return data


def counter(stamp, pid, **values):
    return {
        "source": "majiro.render_counters", "session": str(pid), "pid": pid,
        "monotonic_ns": stamp, "values": values,
    }


def log(pid, tag, message, tid=None):
    return f"01-02 03:04:05.006 {pid:5d} {tid or pid:5d} I {tag}: {message}"


GFX_COLUMNS = (
    "Flags", "IntendedVsync", "Vsync", "OldestInputEvent", "NewestInputEvent",
    "HandleInputStart", "AnimationStart", "PerformTraversalsStart", "DrawStart",
    "SyncQueued", "SyncStart", "IssueDrawCommandsStart", "SwapBuffers", "FrameCompleted",
    "DequeueBufferDuration", "QueueBufferDuration", "GpuCompositionTime",
)


def gfx_dump(completed, engine="cs2", pid=42, process=None, component=None):
    rows = []
    for stamp in completed:
        values = {name: "0" for name in GFX_COLUMNS}
        values.update({
            "IntendedVsync": str(stamp - 3_000_000),
            "Vsync": str(stamp - 2_000_000),
            "FrameCompleted": str(stamp),
        })
        rows.append(",".join(values[name] for name in GFX_COLUMNS) + ",")
    process = process or measurement.ENGINES[engine][0]
    component = component or PACKAGE + "/" + measurement.ENGINES[engine][1]
    return "\n".join([
        "Applications Graphics Acceleration Info:",
        f"** Graphics info for pid {pid} [{process}] **",
        "Profile data in ms:",
        f"Window: {component}",
        "---PROFILEDATA---",
        ",".join(GFX_COLUMNS) + ",",
        *rows,
        "---PROFILEDATA---",
        "",
    ])


class StatisticsTests(unittest.TestCase):
    def test_nearest_rank_p95_and_intervals(self):
        values = list(range(1, 101))
        self.assertEqual(measurement.percentile(values), 95)
        self.assertEqual(measurement.percentile([1, 2]), 2)
        self.assertEqual(measurement.intervals([1_000, 1_016, 1_016, 2_000]),
                         ([16, 984], 1))
        with self.assertRaises(measurement.MeasurementError):
            measurement.percentile([])


class ParserTests(unittest.TestCase):
    def test_meminfo_requires_exact_process_and_reads_observed_totals(self):
        text = """Applications Memory Usage (in Kilobytes):
** MEMINFO in pid 42 [io.jingyue.shiori:game] **
                   Pss Private Private SwapPss Heap Heap Heap
               TOTAL   1234   1000      0      0 2000 1500  500
            TOTAL RSS: 2345
"""
        self.assertEqual(measurement.parse_meminfo(text, PACKAGE + ":game"),
                         {"pid": 42, "pss_kib": 1234, "rss_kib": 2345})
        self.assertIsNone(measurement.parse_meminfo(text, PACKAGE + ":cs2"))
        self.assertIsNone(measurement.parse_meminfo(text.replace("TOTAL   1234", "OTHER   1234"),
                                                    PACKAGE + ":game"))

    def test_gfxinfo_selects_window_valid_frames_and_real_header(self):
        target = PACKAGE + "/org.catsystem2.player.PlayerActivity"
        header = ("Flags,IntendedVsync,Vsync,OldestInputEvent,NewestInputEvent,HandleInputStart,"
                  "AnimationStart,PerformTraversalsStart,DrawStart,SyncQueued,SyncStart,"
                  "IssueDrawCommandsStart,SwapBuffers,FrameCompleted,DequeueBufferDuration,"
                  "QueueBufferDuration,GpuCompositionTime,")
        row = "0," + ",".join(["1"] * 12)
        text = f"""Window: another.package/Activity
---PROFILEDATA---
{header}
{row},1000000000,0,0,0
---PROFILEDATA---
Window: {target}
---PROFILEDATA---
{header}
{row},1000000000,0,0,0
1,1,1,1,1,1,1,1,1,1,1,1,1,1500000000,0,0,0
{row},2000000000,0,0,0
bad,row
---PROFILEDATA---
"""
        timestamps, rejected, blocks = measurement.parse_gfxinfo(text, "cs2")
        self.assertEqual(timestamps, [1_000_000_000, 2_000_000_000])
        self.assertEqual((rejected, blocks), (1, 1))
        self.assertEqual(measurement.intervals(sorted(timestamps), 1_000_000), ([1000.0], 0))

    def test_unknown_gfxinfo_schema_is_missing_not_zero_frames(self):
        target = PACKAGE + "/org.majiro.player.GameActivity"
        text = f"""Window: {target}
---PROFILEDATA---
Unknown,Header
0,0
---PROFILEDATA---
"""
        self.assertEqual(measurement.parse_gfxinfo(text, "majiro"), ([], 0, 0))

    def test_gfxinfo_android_process_header_requires_exact_process_and_window(self):
        wrong_process = gfx_dump([900_000_000], process=PACKAGE + ":game")
        wrong_window = gfx_dump([950_000_000], component=PACKAGE + "/other.Activity")
        target = gfx_dump([1_000_000_000, 1_016_000_000])
        timestamps, rejected, blocks = measurement.parse_gfxinfo(
            wrong_process + wrong_window + target, "cs2")
        self.assertEqual(timestamps, [1_000_000_000, 1_016_000_000])
        self.assertEqual((rejected, blocks), (0, 1))

    def test_cs2_batch_frames_first_post_gaps_duplicates_and_pid_scope(self):
        columns = "f,session,post,post_mono_us,compose_transition_us"
        lines = [
            log(42, "CS2Perf", "open session=7 native_us=100000"),
            log(42, "CS2Perf", "first_post session=7 open_to_post_us=250000"),
            log(42, "CS2Perf", columns),
            log(42, "CS2Perf", "f,7,1,1000000,1000"),
            "f,7,2,1016000,2000",
            "f,7,2,1016000,2000",
            "f,7,3,1033000,3000",
            "f,7,5,1051000,4000",
            log(99, "CS2Perf", "f,8,1,9999999,9000"),
        ]
        result = measurement.parse_logcat("\n".join(lines), "cs2", {42})
        self.assertEqual(result["cs2_native_open_ms"]["samples"], [100.0])
        self.assertEqual(result["cs2_open_to_first_post_ms"]["samples"], [250.0])
        self.assertEqual(result["cs2_frame_interval_ms"]["samples"], [16.0, 17.0])
        self.assertEqual(result["cs2_frame_interval_ms"]["rejected_intervals"], 1)
        self.assertEqual(result["cs2_frame_interval_ms"]["duplicate_rows"], 1)
        self.assertEqual(result["cs2_compose_transition_ms"]["samples"], [1.0, 2.0, 3.0, 4.0])
        self.assertEqual(result["cs2_observed_posts"]["samples"], [4])
        excluded = measurement.parse_logcat("\n".join(lines), "cs2", set())
        self.assertNotIn("cs2_frame_interval_ms", excluded)

    def test_activity_displayed_and_majiro_startup_keep_their_own_semantics(self):
        component = PACKAGE + "/org.majiro.player.GameActivity"
        lines = [
            log(1000, "ActivityTaskManager", f"Displayed {component}: +1s023ms"),
            log(1000, "ActivityManager", "Displayed another.package/.Activity: +5ms"),
            log(42, "MajiroPlayer", "runtime: startup phase=java_open elapsed_ms=37"),
        ]
        result = measurement.parse_logcat("\n".join(lines), "majiro", {42})
        self.assertEqual(result["activity_displayed_ms"]["samples"], [1023])
        self.assertEqual(result["activity_displayed_ms"]["source"], "android.activity_displayed")
        self.assertEqual(result["majiro_java_open_ms"]["samples"], [37])

    def test_appended_logs_rejects_wrapped_buffer(self):
        self.assertEqual(measurement.appended_logs("a\nb\n", "a\nb\nc\n"), "c\n")
        with self.assertRaisesRegex(measurement.MeasurementError, "回卷"):
            measurement.appended_logs("old\n", "new\n")


class CounterTests(unittest.TestCase):
    def test_counter_delta_and_missing_or_reset_are_explicit(self):
        valid = measurement.counter_metrics([
            counter(1, 42, host_ticks=10, presented=5),
            counter(2, 42, host_ticks=15, presented=8),
            counter(3, 42, host_ticks=21, presented=11),
        ])
        self.assertEqual(valid["counter.host_ticks"]["samples"], [11])
        self.assertTrue(valid["counter.host_ticks"]["complete"])
        self.assertEqual(valid["counter.host_ticks"]["valid_pairs"], 2)

        missing = measurement.counter_metrics([
            counter(1, 42, presented=5), counter(2, 42, presented=8),
            counter(3, 42, host_ticks=1),
        ])["counter.presented"]
        self.assertEqual((missing["missing_pairs"], missing["complete"]), (1, False))
        self.assertEqual(missing["samples"], [3])

        reset = measurement.counter_metrics([
            counter(1, 42, presented=100), counter(2, 42, presented=2),
            counter(3, 42, presented=5),
        ])["counter.presented"]
        self.assertEqual((reset["reset_pairs"], reset["complete"]), (1, False))
        self.assertEqual(reset["valid_pairs"], 1)
        self.assertEqual(reset["samples"], [3])
        self.assertGreaterEqual(reset["samples"][0], 0)

    def test_nonmonotonic_and_process_restart_cannot_be_compared_as_complete(self):
        nonmonotonic = measurement.counter_metrics([
            counter(2, 42, presented=1), counter(1, 42, presented=3),
        ])["counter.presented"]
        self.assertEqual(nonmonotonic["nonmonotonic_pairs"], 1)
        self.assertFalse(nonmonotonic["complete"])
        restarted = measurement.counter_metrics([
            counter(1, 42, presented=1), counter(2, 42, presented=3),
            counter(3, 43, presented=1), counter(4, 43, presented=4),
        ])["counter.presented"]
        self.assertTrue(restarted["multi_series"])
        self.assertFalse(restarted["complete"])
        self.assertEqual(restarted["samples"], [2, 3])
        baseline = export("majiro", "static_reading", counters=[
            counter(1, 42, presented=1), counter(2, 42, presented=3)])
        candidate = export("majiro", "static_reading", counters=[
            counter(1, 42, presented=1), counter(2, 42, presented=3),
            counter(3, 43, presented=1), counter(4, 43, presented=4)])
        row = measurement.compare_measurements(baseline, candidate)["metrics"]["counter.presented"]
        self.assertEqual(row["status"], "incomplete_counter_delta")
        self.assertNotIn("delta_total", row)

    def test_jsonl_counter_import_keeps_only_supported_numbers(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "counters.jsonl"
            path.write_text(json.dumps({
                "monotonic_ns": 10, "pid": 42, "session": "run-a",
                "counters": {"presented": 4, "host_ticks": 8, "private_field": "excluded"},
                "unexported": "excluded",
            }) + "\n", encoding="utf8")
            result = measurement.read_counter_export(path)
        self.assertEqual(result[0]["values"], {"presented": 4, "host_ticks": 8})
        self.assertNotIn("unexported", result[0])


class ComparisonTests(unittest.TestCase):
    def compare(self, baseline, candidate):
        return measurement.compare_measurements(baseline, candidate)

    def test_cold_launch_five_runs_and_candidate_minus_baseline(self):
        baseline = export(scenario="cold_launch", samples={
            "activity_displayed_ms": sample([100, 110, 120, 130, 140],
                "android.activity_displayed", minimum_samples=5),
        })
        candidate = export(scenario="cold_launch", samples={
            "activity_displayed_ms": sample([90, 100, 110, 120, 130],
                "android.activity_displayed", minimum_samples=5),
        })
        result = self.compare(baseline, candidate)["metrics"]["activity_displayed_ms"]
        self.assertEqual(result["status"], "ok")
        self.assertEqual((result["baseline"]["n"], result["candidate"]["n"]), (5, 5))
        self.assertEqual((result["baseline"]["p95"], result["candidate"]["p95"]), (140, 130))
        self.assertEqual(result["delta"]["median"], -10)
        self.assertEqual(result["delta"]["p95"], -10)

    def test_static_reading_uses_counter_deltas(self):
        baseline = export("majiro", "static_reading", counters=[
            counter(1, 42, presented=10, host_ticks=100),
            counter(2, 42, presented=12, host_ticks=160),
        ])
        candidate = export("majiro", "static_reading", counters=[
            counter(1, 42, presented=10, host_ticks=100),
            counter(2, 42, presented=15, host_ticks=130),
        ])
        result = self.compare(baseline, candidate)
        self.assertEqual(result["metrics"]["counter.presented"]["delta_total"], 3)
        self.assertEqual(result["metrics"]["counter.host_ticks"]["delta_total"], -30)
        self.assertEqual(result["metrics"]["counter.presented"]["baseline"]["n"], 1)

    def test_skip_transition_compares_frame_median_and_p95(self):
        baseline = export(samples={"cs2_frame_interval_ms": sample([10, 20, 30], "cs2perf.post_mono_us")})
        candidate = export(samples={"cs2_frame_interval_ms": sample([5, 15, 25], "cs2perf.post_mono_us")})
        row = self.compare(baseline, candidate)["metrics"]["cs2_frame_interval_ms"]
        self.assertEqual((row["baseline"]["n"], row["candidate"]["n"]), (3, 3))
        self.assertEqual(row["delta"], {"mean": -5.0, "median": -5.0, "p95": -5.0, "max": -5.0})

    def test_save_restore_manual_samples_require_same_protocol(self):
        def manual(values):
            return {"save_latency_ms": sample(values, "external-video",
                protocol="shiori.external-video.v1", video_fps=240, minimum_samples=5)}
        baseline = export(scenario="save_restore", manual=manual([100, 100, 100, 100, 100]))
        candidate = export(scenario="save_restore", manual=manual([80, 80, 80, 80, 80]))
        row = self.compare(baseline, candidate)["metrics"]["save_latency_ms"]
        self.assertEqual(row["status"], "ok")
        self.assertEqual(row["delta"]["median"], -20)
        self.assertEqual(row["candidate"]["n"], 5)
        candidate["manual"]["save_latency_ms"]["video_fps"] = 120
        row = self.compare(baseline, candidate)["metrics"]["save_latency_ms"]
        self.assertEqual(row["status"], "rejected_incompatible_metric")
        self.assertIn("video_fps", row["incompatible_fields"])

    def test_rejects_incompatible_measurements_and_static_under_one_minute(self):
        baseline = export()
        for key, value in (("package", "other.package"), ("engine", "majiro"),
                           ("scenario", "cold_launch"), ("workload_id", "other"),
                           ("duration_ms", 30_000)):
            with self.subTest(key=key):
                candidate = export(**{key: value})
                with self.assertRaises(measurement.MeasurementError):
                    self.compare(baseline, candidate)
        candidate = export()
        candidate["device"]["ro.product.model"] = "different"
        with self.assertRaisesRegex(measurement.MeasurementError, "device"):
            self.compare(baseline, candidate)
        with self.assertRaisesRegex(measurement.MeasurementError, "60000"):
            measurement.validate_measurement(export("majiro", "static_reading", duration_ms=59_999))

    def test_missing_insufficient_and_incomplete_never_get_delta(self):
        baseline = export(samples={"a": sample([1], minimum_samples=2), "b": sample([1])})
        candidate = export(samples={"a": sample([2, 3], minimum_samples=2)})
        result = self.compare(baseline, candidate)
        self.assertEqual(result["status"], "incomplete")
        self.assertEqual(result["metrics"]["a"]["status"], "insufficient_samples")
        self.assertNotIn("delta", result["metrics"]["a"])
        self.assertEqual(result["metrics"]["b"]["status"], "missing")
        baseline = export("majiro", "static_reading", counters=[
            counter(1, 42, presented=2), counter(2, 42, presented=1)])
        candidate = export("majiro", "static_reading", counters=[
            counter(1, 42, presented=2), counter(2, 42, presented=3)])
        row = self.compare(baseline, candidate)["metrics"]["counter.presented"]
        self.assertEqual(row["status"], "incomplete_counter_delta")
        self.assertNotIn("delta_total", row)

    def test_invalid_samples_and_manual_metadata_fail_closed(self):
        baseline = export(samples={"bad": sample([1])})
        candidate = export(samples={"bad": sample([float("nan")])})
        with self.assertRaisesRegex(measurement.MeasurementError, "无效样本"):
            self.compare(baseline, candidate)
        baseline = export(manual={"save": sample([1], "external-video")})
        with self.assertRaisesRegex(measurement.MeasurementError, "video_fps"):
            measurement.compare_measurements(baseline, copy.deepcopy(baseline))

    def test_cli_compares_real_export_files(self):
        baseline = export(samples={"cs2_frame_interval_ms": sample([10, 20], "cs2perf.post_mono_us")})
        candidate = export(samples={"cs2_frame_interval_ms": sample([5, 10], "cs2perf.post_mono_us")})
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for name, data in (("baseline.json", baseline), ("candidate.json", candidate)):
                (root / name).write_text(json.dumps(data), encoding="utf8")
            self.assertEqual(measurement.main([
                "compare", str(root / "baseline.json"), str(root / "candidate.json"),
                "--output", str(root / "comparison.json")]), 0)
            result = json.loads((root / "comparison.json").read_text(encoding="utf8"))
        self.assertEqual(result["metrics"]["cs2_frame_interval_ms"]["delta"]["p95"], -10)

    def test_cli_rejects_nonpositive_and_nonfinite_timing_before_collection(self):
        base = [
            "collect", "--engine", "cs2", "--scenario", "skip_transition",
            "--workload-id", "synthetic-checkpoint-a", "--seconds", "60",
            "--interval", "1", "--output", "unused.json",
        ]
        for option in ("--seconds", "--interval"):
            for value in ("0", "-1", "nan", "inf", "-inf"):
                with self.subTest(option=option, value=value), \
                        mock.patch.object(measurement, "collect_measurement") as collect, \
                        mock.patch("sys.stderr", new=io.StringIO()) as stderr:
                    arguments = list(base)
                    index = arguments.index(option)
                    arguments[index:index + 2] = [option + "=" + value]
                    with self.assertRaises(SystemExit) as raised:
                        measurement.main(arguments)
                    self.assertEqual(raised.exception.code, 2)
                    self.assertIn("有限数", stderr.getvalue())
                    collect.assert_not_called()


class CollectorTests(unittest.TestCase):
    def test_real_collector_with_fake_adb_is_read_only_and_normalizes_samples(self):
        baseline_gfx = gfx_dump([1_000_000_000])
        gfx = gfx_dump([1_000_000_000, 1_016_000_000, 1_032_000_000])
        meminfo = """** MEMINFO in pid 42 [io.jingyue.shiori:cs2] **
TOTAL 100 90 0 0
TOTAL RSS: 120
"""
        final_log = "\n".join([
            log(42, "CS2Perf", "first_post session=7 open_to_post_us=250000"),
            log(42, "CS2Perf", "f,session,post,post_mono_us,compose_transition_us"),
            log(42, "CS2Perf", "f,7,1,1000000,1000"),
            "f,7,2,1016000,2000",
        ])

        class FakeAdb:
            def __init__(self):
                self.calls = []
                self.logs = 0
                self.gfx_reads = 0

            def shell(self, *arguments):
                self.calls.append(arguments)
                if arguments[:2] == ("dumpsys", "package"):
                    return "versionCode=24 minSdk=26\nversionName=1.6.1\n"
                if arguments[0] == "getprop":
                    return DEVICE[arguments[1]] + "\n"
                if arguments[:2] == ("dumpsys", "meminfo"):
                    return meminfo
                if arguments[:2] == ("dumpsys", "gfxinfo"):
                    self.gfx_reads += 1
                    return baseline_gfx if self.gfx_reads == 1 else gfx
                raise AssertionError(arguments)

            def logcat(self):
                self.logs += 1
                return "" if self.logs == 1 else final_log

        class Clock:
            now = 0.0
            def monotonic(self):
                return self.now
            def sleep(self, seconds):
                self.now += seconds

        fake = FakeAdb()
        clock = Clock()
        with mock.patch.object(measurement.time, "monotonic", clock.monotonic), \
                mock.patch.object(measurement.time, "sleep", clock.sleep), \
                mock.patch("sys.stderr", new=io.StringIO()):
            result = measurement.collect_measurement(fake, "cs2", "skip_transition",
                "synthetic-checkpoint-a", 1.0, 1.0)
        self.assertTrue(all(call[0] in ("dumpsys", "getprop") for call in fake.calls))
        self.assertTrue(all(call[:2] != ("dumpsys", "batterystats") for call in fake.calls))
        self.assertEqual(result["samples"]["meminfo_pss_kib"]["samples"], [100, 100])
        self.assertEqual(result["samples"]["gfx_frame_interval_ms"]["samples"], [16.0])
        self.assertEqual(result["samples"]["cs2_open_to_first_post_ms"]["samples"], [250.0])
        self.assertEqual(result["collection"]["target_pids"], [42])
        self.assertTrue(result["collection"]["read_only"])
        self.assertEqual(result["build"], {"version_code": "24", "version_name": "1.6.1"})

    def collect_gfx(self, dumps, scenario="skip_transition", seconds=1.0):
        meminfo = """** MEMINFO in pid 42 [io.jingyue.shiori:cs2] **
TOTAL 100 90 0 0
TOTAL RSS: 120
"""

        class FakeAdb:
            def __init__(self):
                self.calls = []
                self.gfx_reads = 0

            def shell(self, *arguments):
                self.calls.append(arguments)
                if arguments[:2] == ("dumpsys", "package"):
                    return "versionCode=24 minSdk=26\nversionName=1.6.1\n"
                if arguments[0] == "getprop":
                    return DEVICE[arguments[1]] + "\n"
                if arguments[:2] == ("dumpsys", "meminfo"):
                    return meminfo
                if arguments[:2] == ("dumpsys", "gfxinfo"):
                    index = min(self.gfx_reads, len(dumps) - 1)
                    self.gfx_reads += 1
                    return dumps[index]
                raise AssertionError(arguments)

            def logcat(self):
                return ""

        class Clock:
            now = 0.0

            def monotonic(self):
                return self.now

            def sleep(self, seconds):
                self.now += seconds

        fake = FakeAdb()
        clock = Clock()
        with mock.patch.object(measurement.time, "monotonic", clock.monotonic), \
                mock.patch.object(measurement.time, "sleep", clock.sleep), \
                mock.patch("sys.stderr", new=io.StringIO()):
            result = measurement.collect_measurement(fake, "cs2", scenario,
                "synthetic-checkpoint-a", seconds, seconds)
        self.assertTrue(all(call[0] in ("dumpsys", "getprop") for call in fake.calls))
        return result, fake

    def test_unchanged_preloaded_static_history_emits_no_frame_metric(self):
        preloaded = gfx_dump([1_000_000_000, 1_016_000_000])
        result, fake = self.collect_gfx(
            [preloaded, preloaded, preloaded], scenario="static_reading", seconds=60.0)
        self.assertEqual(fake.gfx_reads, 3)
        self.assertEqual(result["collection"]["gfx_baseline_frames"], 2)
        self.assertFalse(result["collection"]["gfx_ambiguous_history"])
        self.assertNotIn("gfx_observed_frames", result["samples"])
        self.assertNotIn("gfx_frame_interval_ms", result["samples"])

    def test_only_fresh_frames_and_nonboundary_intervals_are_retained(self):
        result, _ = self.collect_gfx([
            gfx_dump([1_000_000_000, 1_016_000_000]),
            gfx_dump([1_000_000_000, 1_016_000_000, 1_032_000_000, 1_048_000_000]),
            gfx_dump([1_016_000_000, 1_032_000_000, 1_048_000_000, 1_064_000_000]),
        ])
        self.assertEqual(result["samples"]["gfx_observed_frames"]["samples"], [3])
        self.assertEqual(result["samples"]["gfx_frame_interval_ms"]["samples"], [16.0, 16.0])
        self.assertEqual(result["samples"]["gfx_frame_interval_ms"]["rejected_intervals"], 1)
        self.assertFalse(result["collection"]["gfx_ambiguous_history"])

    def test_single_fresh_frame_does_not_invent_a_baseline_crossing_interval(self):
        baseline = gfx_dump([1_000_000_000])
        current = gfx_dump([1_000_000_000, 1_016_000_000])
        result, _ = self.collect_gfx([baseline, current, current])
        self.assertEqual(result["samples"]["gfx_observed_frames"]["samples"], [1])
        self.assertNotIn("gfx_frame_interval_ms", result["samples"])

    def test_process_and_discontinuous_window_restarts_reject_gfx_metrics(self):
        cases = {
            "process": gfx_dump([2_000_000_000, 2_016_000_000], pid=43),
            "window": gfx_dump([2_000_000_000, 2_016_000_000]),
        }
        for name, restarted in cases.items():
            with self.subTest(name=name):
                result, _ = self.collect_gfx([
                    gfx_dump([1_000_000_000, 1_016_000_000]),
                    gfx_dump([1_000_000_000, 1_016_000_000, 1_032_000_000]),
                    restarted,
                ])
                self.assertTrue(result["collection"]["gfx_ambiguous_history"])
                self.assertNotIn("gfx_observed_frames", result["samples"])
                self.assertNotIn("gfx_frame_interval_ms", result["samples"])

    def test_unavailable_gfxinfo_is_missing_not_zero(self):
        result, _ = self.collect_gfx(["dumpsys gfxinfo unavailable"] * 3)
        self.assertEqual(result["collection"]["gfx_baseline_frames"], 0)
        self.assertFalse(result["collection"]["gfx_ambiguous_history"])
        self.assertNotIn("gfx_observed_frames", result["samples"])
        self.assertNotIn("gfx_frame_interval_ms", result["samples"])


if __name__ == "__main__":
    unittest.main()
