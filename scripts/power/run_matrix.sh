#!/usr/bin/env bash
# 描画方式の比較マトリクスを計測し、Markdown の表を出力する。
#
# 使い方:
#   scripts/power/run_matrix.sh [duration_s=300] [warmup_s=60]
#
# 条件: none (ベースライン), gl/canvas × rate 1/10/30 の 7 条件を各 2 回。
# 電池の残量・温度の変化による偏りを減らすため、前半は順方向、後半は逆方向で回す:
#   none, gl1, gl10, gl30, canvas1, canvas10, canvas30,
#   canvas30, canvas10, canvas1, gl30, gl10, gl1, none
#
# 環境変数 MATRIX_RENDERERS で対象を絞れる (既定 "none gl canvas")。例: MATRIX_RENDERERS="none gl"
# 環境変数 MATRIX_FPS で描画 fps を指定できる (例 "60 120"。省略時は指定なし = 従来の動作)。
#   gl/canvas の各 rate を fps ごとに測る。ラベルは `gl_10_fps60_r1` のようになる。
#   例: MATRIX_RENDERERS="none gl" MATRIX_FPS="60 120" bash scripts/power/run_matrix.sh 180 60
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RESULT_DIR="$SCRIPT_DIR/results"
DURATION_S="${1:-300}"
WARMUP_S="${2:-60}"

usage() {
  cat <<'EOF'
Usage: run_matrix.sh [duration_s=300] [warmup_s=60]
Measure none, gl/canvas at rates 1/10/30, twice each in counterbalanced order,
then print and save a Markdown summary table.
Environment:
  MATRIX_RENDERERS="none gl canvas"  対象の描画方式 (既定: すべて)
  MATRIX_FPS="60 120"                描画 fps (省略時は指定しない = 保存値のまま)
EOF
}

case "${1:-}" in
  -h|--help)
    usage
    exit 0
    ;;
esac

if ! printf '%s' "$DURATION_S" | grep -Eq '^[0-9]+$' || [ "$DURATION_S" -lt 1 ]; then
  echo "error: duration_s must be a positive integer (got '$DURATION_S')" >&2
  exit 2
fi
if ! printf '%s' "$WARMUP_S" | grep -Eq '^[0-9]+$'; then
  echo "error: warmup_s must be a non-negative integer (got '$WARMUP_S')" >&2
  exit 2
fi

mkdir -p "$RESULT_DIR"
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/power_matrix.XXXXXX")"
cleanup() {
  local rc=$?
  trap - EXIT INT TERM
  rm -rf "$TMP_DIR"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

FPS_VALUES=()
for f in ${MATRIX_FPS:-}; do
  case "$f" in
    30|60|90|120) FPS_VALUES+=("$f") ;;
    *) echo "error: MATRIX_FPS must contain only 30, 60, 90, 120 (got '$f')" >&2; exit 2 ;;
  esac
done
if [ "${#FPS_VALUES[@]}" -eq 0 ]; then
  FPS_VALUES=("")
fi

RENDERERS=()
RATES=()
FPSES=()
for r in ${MATRIX_RENDERERS:-none gl canvas}; do
  case "$r" in
    none)
      # ベースライン (オーバーレイ停止) は fps に依らないので 1 条件だけ。
      RENDERERS+=(none)
      RATES+=(0)
      FPSES+=("")
      ;;
    gl|canvas)
      for rate in 1 10 30; do
        for f in "${FPS_VALUES[@]}"; do
          RENDERERS+=("$r")
          RATES+=("$rate")
          FPSES+=("$f")
        done
      done
      ;;
    *) echo "error: unknown renderer in MATRIX_RENDERERS: $r" >&2; exit 2 ;;
  esac
done
COUNT=${#RENDERERS[@]}
RESULT_FILES=()

run_one() {
  local renderer="$1" rate="$2" fps="$3" rep="$4"
  local label
  if [ "$renderer" = "none" ]; then
    label="none_r${rep}"
  elif [ -n "$fps" ]; then
    label="${renderer}_${rate}_fps${fps}_r${rep}"
  else
    label="${renderer}_${rate}_r${rep}"
  fi

  echo
  echo "================================================================" >&2
  echo "[matrix][$((RUN_INDEX + 1))/$((COUNT * 2))] $label (renderer=$renderer rate=$rate fps=${fps:-default})" >&2
  echo "================================================================" >&2

  local log="$TMP_DIR/${label}.log"
  if ! POWER_FPS="$fps" "$SCRIPT_DIR/measure.sh" "$label" "$renderer" "$rate" "$DURATION_S" "$WARMUP_S" 2>&1 | tee "$log"; then
    echo "error: measure.sh failed for label=$label" >&2
    exit 1
  fi
  local result_json
  result_json="$(sed -n 's/^RESULT_JSON=//p' "$log" | tail -n 1)"
  if [ -z "$result_json" ] || [ ! -f "$result_json" ]; then
    echo "error: could not find RESULT_JSON from measure.sh for label=$label" >&2
    exit 1
  fi
  RESULT_FILES+=("$result_json")
  RUN_INDEX=$((RUN_INDEX + 1))
}

RUN_INDEX=0
# 前半 (順方向)
for ((i = 0; i < COUNT; i++)); do
  run_one "${RENDERERS[$i]}" "${RATES[$i]}" "${FPSES[$i]}" 1
done
# 後半 (逆方向)
for ((i = COUNT - 1; i >= 0; i--)); do
  run_one "${RENDERERS[$i]}" "${RATES[$i]}" "${FPSES[$i]}" 2
done

STAMP="$(date '+%Y%m%d-%H%M%S')"
SUMMARY_MD="$RESULT_DIR/${STAMP}_matrix_summary.md"

python3 - "$SUMMARY_MD" "$DURATION_S" "$WARMUP_S" "${RESULT_FILES[@]}" <<'PY'
import json
import statistics
import sys

summary_path = sys.argv[1]
duration_s = sys.argv[2]
warmup_s = sys.argv[3]
result_paths = sys.argv[4:]

results = []
for path in result_paths:
    with open(path, "r", encoding="utf-8") as f:
        results.append(json.load(f))

def condition_key(r):
    c = r["conditions"]
    fps = c.get("fps")
    return (c["renderer"], float(c["rate"]), None if fps is None else int(fps))


def condition_title(key):
    renderer, rate, fps = key
    if renderer == "none":
        return "none (ベースライン)"
    title = "%s rate=%s" % (renderer, ("%g" % rate))
    if fps is not None:
        title += " fps=%d" % fps
    return title


groups = {}
for r in results:
    groups.setdefault(condition_key(r), []).append(r)

renderer_rank = {"none": 0, "gl": 1, "canvas": 2}


def order_key(key):
    renderer, rate, fps = key
    return (renderer_rank.get(renderer, 9), rate, -1 if fps is None else fps)


# MATRIX_RENDERERS / MATRIX_FPS で絞ったときは、計測していない条件を表に出さない。
order = sorted(groups.keys(), key=order_key)


def mean_of(runs, key):
    vals = [r[key] for r in runs if r.get(key) is not None]
    return statistics.fmean(vals) if vals else None


def choose_runs(runs):
    valid = [r for r in runs if r.get("valid")]
    return valid if valid else runs


def fmt_hz(runs):
    vals = sorted({round(float(r["refresh_rate_hz"]), 2) for r in runs if r.get("refresh_rate_hz") is not None})
    if not vals:
        return "—"
    return "/".join(("%g" % v) for v in vals)


def fmt_comp(runs):
    vals = []
    for r in runs:
        c = r.get("composition_mode")
        if c is not None and c not in vals:
            vals.append(c)
    return "/".join(vals) if vals else "—"


def validity_text(runs):
    n = len(runs)
    valid_n = sum(1 for r in runs if r.get("valid"))
    if n > 0 and valid_n == n:
        return "有効 %d/%d" % (valid_n, n)
    reasons = []
    for r in runs:
        for reason in r.get("invalid_reasons", []):
            if reason not in reasons:
                reasons.append(reason)
    reason_text = ", ".join(reasons) if reasons else "unknown"
    return "無効 %d/%d (%s)" % (valid_n, n, reason_text)


summary = {}
for key in order:
    runs = groups.get(key, [])
    used = choose_runs(runs)
    summary[key] = {
        "runs": runs,
        "used": used,
        "avg_power_mw": mean_of(used, "avg_power_mw"),
        "avg_current_ma": mean_of(used, "avg_current_ma"),
        "avg_voltage_mv": mean_of(used, "avg_voltage_mv"),
        "cpu_seconds_per_min": mean_of(used, "cpu_seconds_per_min"),
        "validity": validity_text(runs),
    }

baseline = next(
    (info["avg_power_mw"] for key, info in summary.items() if key[0] == "none"),
    None,
)

fps_values = sorted({key[2] for key in order if key[2] is not None})
condition_line = "- 条件: none (ベースライン), gl/canvas × rate 1/10/30"
if fps_values:
    condition_line += " × fps " + "/".join(str(v) for v in fps_values)
condition_line += " (各 2 回、順方向→逆方向の交互)"

lines = []
lines.append("# 消費電力 計測結果")
lines.append("")
lines.append(condition_line)
lines.append("- warmup: %ss / duration: %ss" % (warmup_s, duration_s))
lines.append("- 試行数: %d" % len(results))
transports = sorted({r["device"]["transport"] for r in results})
serials = sorted({r["device"]["serial"] for r in results})
models = sorted({r["device"]["model"] for r in results})
lines.append("- 端末: %s / serial: %s / transport: %s" % (
    ", ".join(models), ", ".join(serials), ", ".join(transports)))
lines.append("")
lines.append("| 条件 | 平均電力 (mW) | ベースライン差 (mW) | CPU (秒/分) | リフレッシュレート (Hz) | 合成方式 | 有効 |")
lines.append("| --- | ---: | ---: | ---: | ---: | --- | --- |")

any_invalid = False
for key in order:
    renderer, rate, fps = key
    title = condition_title(key)
    info = summary[key]
    runs = info["runs"]
    used = info["used"]
    avg_power = info["avg_power_mw"]
    if avg_power is None:
        power_text = "—"
    else:
        power_text = "%.1f" % avg_power

    if renderer == "none":
        diff_text = "—"
    elif avg_power is None or baseline is None:
        diff_text = "—"
    else:
        diff_text = "%+.1f" % (avg_power - baseline)

    cpu = info["cpu_seconds_per_min"]
    cpu_text = "%.3f" % cpu if cpu is not None else "—"
    if not runs:
        validity = "未計測"
    else:
        validity = info["validity"]
        if not all(r.get("valid") for r in runs):
            any_invalid = True
    lines.append("| %s | %s | %s | %s | %s | %s | %s |" % (
        title, power_text, diff_text, cpu_text,
        fmt_hz(used), fmt_comp(used), validity))

lines.append("")
lines.append("注: ベースライン差は「その条件の平均電力 − none の平均電力」。正の値はベースラインより消費が大きい。")
if any_invalid:
    lines.append("")
    lines.append("**警告: 無効な計測結果が含まれている (充電中など)。数値は参考にしないこと。**")
    reasons = []
    for r in results:
        if not r.get("valid"):
            for reason in r.get("invalid_reasons", []):
                if reason not in reasons:
                    reasons.append(reason)
    if reasons:
        lines.append("")
        lines.append("無効理由: " + ", ".join(reasons))

text = "\n".join(lines) + "\n"
with open(summary_path, "w", encoding="utf-8") as f:
    f.write(text)
sys.stdout.write(text)
PY

echo "SUMMARY_MD=$SUMMARY_MD"
