#!/usr/bin/env python3
"""Perfetto トレース (android.power) から電池の電流・電圧・電力を集計する。

トレース内の counter テーブルに記録された以下のトラックを読む:
  - batt.current_ua   (µA)
  - batt.voltage_uv   (µV)
  - batt.power_mw     (mW, Perfetto が |current * voltage| から計算)
  - batt.capacity_pct (%)
  - batt.charge_uah   (µAh)

trace_processor_shell は以下の順で探す:
  1. 環境変数 TRACE_PROCESSOR
  2. scripts/power/.tools/trace_processor{,_shell}
  3. ~/.local/share/perfetto/prebuilts/trace_processor_shell-*
  4. PATH 上の trace_processor_shell / trace_processor

導入手順は scripts/power/README.md を参照。
"""

from __future__ import annotations

import argparse
import csv
import glob
import io
import json
import os
import shutil
import statistics
import subprocess
import sys
from pathlib import Path

BATTERY_COUNTER_NAMES = (
    "batt.current_ua",
    "batt.voltage_uv",
    "batt.power_mw",
    "batt.capacity_pct",
    "batt.charge_uah",
)

SQL = """
SELECT c.ts, t.name, c.value
FROM counter c
JOIN counter_track t ON c.track_id = t.id
WHERE t.name IN (%s)
ORDER BY c.ts, t.name
""" % ", ".join("'%s'" % name for name in BATTERY_COUNTER_NAMES)


def find_trace_processor() -> str | None:
    """trace_processor の実行ファイルを探す。"""
    script_dir = Path(__file__).resolve().parent
    candidates: list[str] = []

    env_path = os.environ.get("TRACE_PROCESSOR")
    if env_path:
        candidates.append(env_path)

    candidates.extend(
        [
            str(script_dir / ".tools" / "trace_processor_shell"),
            str(script_dir / ".tools" / "trace_processor"),
        ]
    )

    prebuilt = sorted(
        glob.glob(os.path.expanduser("~/.local/share/perfetto/prebuilts/trace_processor_shell-*")),
        key=lambda p: os.path.getmtime(p),
        reverse=True,
    )
    candidates.extend(prebuilt)

    for name in ("trace_processor_shell", "trace_processor"):
        found = shutil.which(name)
        if found:
            candidates.append(found)

    for candidate in candidates:
        if os.path.isfile(candidate) and os.access(candidate, os.X_OK):
            return candidate
    return None


def run_query(trace_path: str, sql: str) -> str:
    """trace_processor で SQL を実行して CSV を返す。"""
    tp = find_trace_processor()
    if not tp:
        sys.stderr.write(
            "error: trace_processor が見つかりません。README の手順で "
            "scripts/power/.tools/trace_processor を用意するか、"
            "環境変数 TRACE_PROCESSOR にパスを指定してください。\n"
        )
        raise SystemExit(2)

    # 新しいコマンド体系 (v59 以降) を優先し、古い/別バージョンの flags も試す。
    attempts = [
        [tp, "--no-agent", "--quiet", "query", "--format", "csv", trace_path, sql],
        [tp, "--no-agent", "query", "--format", "csv", trace_path, sql],
        [tp, "query", "--format", "csv", trace_path, sql],
    ]
    last_err = ""
    for cmd in attempts:
        proc = subprocess.run(cmd, capture_output=True, text=True)
        if proc.returncode == 0 and proc.stdout.strip():
            return proc.stdout
        last_err = proc.stderr.strip() or proc.stdout.strip() or f"exit {proc.returncode}"

    raise RuntimeError(f"trace_processor query failed: {last_err}")


def parse_counter_rows(csv_text: str) -> dict[int, dict[str, float]]:
    by_ts: dict[int, dict[str, float]] = {}
    reader = csv.DictReader(io.StringIO(csv_text))
    if not reader.fieldnames or "ts" not in reader.fieldnames:
        raise RuntimeError(f"unexpected trace_processor CSV output: {csv_text[:200]!r}")
    for row in reader:
        try:
            ts = int(float(row["ts"]))
            name = row["name"]
            value = float(row["value"])
        except (TypeError, ValueError, KeyError):
            continue
        by_ts.setdefault(ts, {})[name] = value
    return by_ts


def round_or_none(value: float | None, digits: int = 3) -> float | None:
    return None if value is None else round(float(value), digits)


def analyze(trace_path: str) -> dict:
    csv_text = run_query(trace_path, SQL)
    by_ts = parse_counter_rows(csv_text)

    samples = []
    for ts, values in sorted(by_ts.items()):
        current_ua = values.get("batt.current_ua")
        voltage_uv = values.get("batt.voltage_uv")
        if current_ua is None or voltage_uv is None:
            continue
        power_mw = values.get("batt.power_mw")
        if power_mw is None:
            # µA * µV = 1e-9 mW
            power_mw = abs(current_ua * voltage_uv) / 1e9
        samples.append(
            {
                "ts": ts,
                "current_ua": current_ua,
                "voltage_uv": voltage_uv,
                "power_mw": power_mw,
                "capacity_pct": values.get("batt.capacity_pct"),
                "charge_uah": values.get("batt.charge_uah"),
            }
        )

    if not samples:
        raise RuntimeError(
            "トレースに電池カウンタ (batt.current_ua / batt.voltage_uv) がありません。"
            " android.power データソースの設定と充電カウンタの対応を確認してください。"
        )

    abs_current_ma = [abs(s["current_ua"]) / 1000.0 for s in samples]
    signed_current_ma = [s["current_ua"] / 1000.0 for s in samples]
    voltage_mv = [s["voltage_uv"] / 1000.0 for s in samples]
    power_mw = [s["power_mw"] for s in samples]

    first_ts = samples[0]["ts"]
    last_ts = samples[-1]["ts"]
    span_s = (last_ts - first_ts) / 1e9 if len(samples) > 1 else 0.0

    capacities = [s["capacity_pct"] for s in samples if s["capacity_pct"] is not None]
    charges = [s["charge_uah"] for s in samples if s["charge_uah"] is not None]

    result = {
        "source": "perfetto.android.power",
        "samples": len(samples),
        "span_s": round_or_none(span_s, 3),
        "sample_interval_ms_avg": (
            round_or_none(span_s * 1000.0 / (len(samples) - 1), 1) if len(samples) > 1 else None
        ),
        "avg_current_ma": round_or_none(statistics.fmean(abs_current_ma), 3),
        "avg_signed_current_ma": round_or_none(statistics.fmean(signed_current_ma), 3),
        "avg_voltage_mv": round_or_none(statistics.fmean(voltage_mv), 3),
        "avg_power_mw": round_or_none(statistics.fmean(power_mw), 3),
        "min_current_ma": round_or_none(min(abs_current_ma), 3),
        "max_current_ma": round_or_none(max(abs_current_ma), 3),
        "std_current_ma": round_or_none(statistics.pstdev(abs_current_ma), 3),
        "min_voltage_mv": round_or_none(min(voltage_mv), 3),
        "max_voltage_mv": round_or_none(max(voltage_mv), 3),
        "std_voltage_mv": round_or_none(statistics.pstdev(voltage_mv), 3),
        "min_power_mw": round_or_none(min(power_mw), 3),
        "max_power_mw": round_or_none(max(power_mw), 3),
        "std_power_mw": round_or_none(statistics.pstdev(power_mw), 3),
        "capacity_start_pct": round_or_none(capacities[0], 2) if capacities else None,
        "capacity_end_pct": round_or_none(capacities[-1], 2) if capacities else None,
        "charge_start_uah": round_or_none(charges[0], 1) if charges else None,
        "charge_end_uah": round_or_none(charges[-1], 1) if charges else None,
        "first_ts_ns": int(first_ts),
        "last_ts_ns": int(last_ts),
    }
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    parser.add_argument("trace", help="Perfetto のトレースファイル (.pftrace)")
    parser.add_argument("--out", help="結果 JSON をファイルに書く (省略時は標準出力)")
    args = parser.parse_args()

    if not os.path.isfile(args.trace):
        sys.stderr.write(f"error: trace file not found: {args.trace}\n")
        return 1

    try:
        result = analyze(args.trace)
    except SystemExit:
        raise
    except Exception as exc:  # noqa: BLE001 - CLI なのでエラーメッセージを簡潔に出す
        sys.stderr.write(f"error: {exc}\n")
        return 1

    text = json.dumps(result, ensure_ascii=False, indent=2) + "\n"
    if args.out:
        Path(args.out).write_text(text, encoding="utf-8")
    else:
        sys.stdout.write(text)
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
