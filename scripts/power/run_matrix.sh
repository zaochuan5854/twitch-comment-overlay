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
# 環境変数 MATRIX_RATES でレートを指定できる (既定 "1 10 30")。例: MATRIX_RATES="10"
# 環境変数 MATRIX_PRESETS で電力プリセットを指定できる (performance/balance/battery/custom)。
#   例: MATRIX_PRESETS="balance performance battery"。ラベルは `gl_10_balance_r1` のようになる。
# 環境変数 MATRIX_FPS で描画 fps を指定できる (例 "60 120"。省略時は指定なし = 従来の動作)。
#   fps は最も近い選択肢の約数を持つカスタムプリセットとして保存される。
#   ラベルは `gl_10_fps60_r1` のようになる。
# 環境変数 MATRIX_LOWRES (true/false)、MATRIX_ADPF (true/false)、
# MATRIX_PACING (choreographer/present) も空白区切りの複数値を指定できる。
#   ラベルは `gl_10_fps60_lowres_r1`、`gl_10_fps60_choreo_r1` のようになる。
#   例: MATRIX_RENDERERS="none gl" MATRIX_PRESETS="performance balance battery" \
#       MATRIX_RATES="10 30" bash scripts/power/run_matrix.sh 180 60
#   matrix 終了時 (エラー時も含む) に保存設定をバランス (ADPF on / lowres off) に戻す。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
RESULT_DIR="$SCRIPT_DIR/results"
DURATION_S="${1:-300}"
WARMUP_S="${2:-60}"
ADB_BIN="${ADB:-adb}"
PKG="io.github.zaochuan5854.twitchoverlay"
ACT="$PKG/io.github.zaochuan5854.twitchoverlay.overlay.OverlayDebugActivity"
XIG05_SERIAL_ID="24d12b4c"

usage() {
  cat <<'EOF'
Usage: run_matrix.sh [duration_s=300] [warmup_s=60]
Measure none, gl/canvas at rates 1/10/30, twice each in counterbalanced order,
then print and save a Markdown summary table.
Environment:
  MATRIX_RENDERERS="none gl canvas"  対象の描画方式 (既定: すべて)
  MATRIX_RATES="1 10 30"             対象のレート (既定: 1 10 30)
  MATRIX_PRESETS="performance balance battery" 電力プリセット (省略時は指定しない = 保存値のまま)
  MATRIX_FPS="60 120"                描画 fps (省略時は指定しない = 保存値のまま)
  MATRIX_LOWRES="true false"         低解像度描画 (省略時は指定しない = 保存値のまま)
  MATRIX_ADPF="true false"           ADPF ヒント (省略時は指定しない = 保存値のまま)
  MATRIX_PACING="choreographer present" フレームタイミング方式 (省略時は指定しない)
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

# --- XIG05 のシリアル選択 (他の端末は絶対に使わない) -------------------------
resolve_serial() {
  local explicit="$1"
  local devices matches wireless usb chosen

  devices="$("$ADB_BIN" devices 2>/dev/null | awk 'NR > 1 && $2 == "device" {print $1}')"

  if [ -n "$explicit" ]; then
    case "$explicit" in
      *"$XIG05_SERIAL_ID"*)
        if ! printf '%s\n' "$devices" | grep -qxF "$explicit"; then
          echo "error: specified XIG05 serial is not connected/online: $explicit" >&2
          return 1
        fi
        printf '%s\n' "$explicit"
        return 0
        ;;
      *)
        echo "error: refusing non-XIG05 serial '$explicit' (must contain $XIG05_SERIAL_ID)" >&2
        return 1
        ;;
    esac
  fi

  matches="$(printf '%s\n' "$devices" | grep -F "$XIG05_SERIAL_ID" || true)"
  if [ -z "$matches" ]; then
    echo "error: XIG05 (adb serial containing $XIG05_SERIAL_ID) is not connected" >&2
    return 1
  fi
  wireless="$(printf '%s\n' "$matches" | grep -vxF "$XIG05_SERIAL_ID" | grep -E '^(adb-|.*_adb-tls-connect)' | head -n 1 || true)"
  if [ -n "$wireless" ]; then
    chosen="$wireless"
  else
    usb="$(printf '%s\n' "$matches" | grep -xF "$XIG05_SERIAL_ID" | head -n 1 || true)"
    if [ -z "$usb" ]; then
      echo "error: could not determine XIG05 adb serial" >&2
      return 1
    fi
    chosen="$usb"
  fi
  printf '%s\n' "$chosen"
}

restore_persisted_settings() {
  [ "${RESTORE_NEEDED:-0}" = "1" ] || return 0
  RESTORE_NEEDED=0
  local serial model i
  if ! serial="$(resolve_serial "${POWER_SERIAL:-}")"; then
    echo "[matrix] WARNING: could not resolve XIG05 serial for settings restore" >&2
    return 0
  fi
  model="$("$ADB_BIN" -s "$serial" shell getprop ro.product.model 2>/dev/null | tr -d '\r\n ' || true)"
  if [ "$model" != "XIG05" ]; then
    echo "[matrix] WARNING: refusing to restore settings on non-XIG05 device (model='$model')" >&2
    return 0
  fi
  echo "[matrix] restoring persisted settings: preset=balance (ADPF on, lowres off)" >&2
  "$ADB_BIN" -s "$serial" shell am start -n "$ACT" \
    --es cmd preset --es preset balance >/dev/null 2>&1 || true
  sleep 1
  "$ADB_BIN" -s "$serial" shell am force-stop "$PKG" >/dev/null 2>&1 || true
}

cleanup() {
  local rc=$?
  trap - EXIT INT TERM
  set +e
  restore_persisted_settings
  rm -rf "$TMP_DIR"
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

PRESET_VALUES=()
for p in ${MATRIX_PRESETS:-}; do
  case "$p" in
    performance|balance|battery|custom) PRESET_VALUES+=("$p") ;;
    *)
      echo "error: MATRIX_PRESETS must contain only performance, balance, battery, custom (got '$p')" >&2
      exit 2
      ;;
  esac
done
if [ "${#PRESET_VALUES[@]}" -eq 0 ]; then
  PRESET_VALUES=("")
fi

FPS_VALUES=()
for f in ${MATRIX_FPS:-}; do
  if ! printf '%s' "$f" | grep -Eq '^[0-9]+$' || [ "$f" -lt 1 ]; then
    echo "error: MATRIX_FPS must contain only positive integers (got '$f')" >&2
    exit 2
  fi
  FPS_VALUES+=("$f")
done
if [ "${#FPS_VALUES[@]}" -eq 0 ]; then
  FPS_VALUES=("")
fi

LOWRES_VALUES=()
for v in ${MATRIX_LOWRES:-}; do
  case "$v" in
    true|false) LOWRES_VALUES+=("$v") ;;
    *) echo "error: MATRIX_LOWRES must contain only true, false (got '$v')" >&2; exit 2 ;;
  esac
done
if [ "${#LOWRES_VALUES[@]}" -eq 0 ]; then
  LOWRES_VALUES=("")
fi

ADPF_VALUES=()
for v in ${MATRIX_ADPF:-}; do
  case "$v" in
    true|false) ADPF_VALUES+=("$v") ;;
    *) echo "error: MATRIX_ADPF must contain only true, false (got '$v')" >&2; exit 2 ;;
  esac
done
if [ "${#ADPF_VALUES[@]}" -eq 0 ]; then
  ADPF_VALUES=("")
fi

PACING_VALUES=()
for v in ${MATRIX_PACING:-}; do
  case "$v" in
    choreographer|present) PACING_VALUES+=("$v") ;;
    *) echo "error: MATRIX_PACING must contain only choreographer, present (got '$v')" >&2; exit 2 ;;
  esac
done
if [ "${#PACING_VALUES[@]}" -eq 0 ]; then
  PACING_VALUES=("")
fi

RATE_VALUES=()
for rate in ${MATRIX_RATES:-}; do
  case "$rate" in
    1|10|30) RATE_VALUES+=("$rate") ;;
    *) echo "error: MATRIX_RATES must contain only 1, 10, 30 (got '$rate')" >&2; exit 2 ;;
  esac
done
if [ "${#RATE_VALUES[@]}" -eq 0 ]; then
  RATE_VALUES=(1 10 30)
fi

RENDERERS=()
RATES=()
PRESETS=()
FPSES=()
LOWRESES=()
ADPFES=()
PACINGS=()
for r in ${MATRIX_RENDERERS:-none gl canvas}; do
  case "$r" in
    none)
      # ベースライン (オーバーレイ停止) は描画条件に依らないので 1 条件だけ。
      RENDERERS+=(none)
      RATES+=(0)
      PRESETS+=("")
      FPSES+=("")
      LOWRESES+=("")
      ADPFES+=("")
      PACINGS+=("")
      ;;
    gl|canvas)
      for rate in "${RATE_VALUES[@]}"; do
        for preset in "${PRESET_VALUES[@]}"; do
          for f in "${FPS_VALUES[@]}"; do
            for lowres in "${LOWRES_VALUES[@]}"; do
              for adpf in "${ADPF_VALUES[@]}"; do
                for pacing in "${PACING_VALUES[@]}"; do
                  RENDERERS+=("$r")
                  RATES+=("$rate")
                  PRESETS+=("$preset")
                  FPSES+=("$f")
                  LOWRESES+=("$lowres")
                  ADPFES+=("$adpf")
                  PACINGS+=("$pacing")
                done
              done
            done
          done
        done
      done
      ;;
    *) echo "error: unknown renderer in MATRIX_RENDERERS: $r" >&2; exit 2 ;;
  esac
done
COUNT=${#RENDERERS[@]}
RESULT_FILES=()
RESTORE_NEEDED=1

label_for() {
  local renderer="$1" rate="$2" preset="$3" fps="$4" lowres="$5" adpf="$6" pacing="$7" rep="$8"
  local label
  if [ "$renderer" = "none" ]; then
    label="none_r${rep}"
  else
    label="${renderer}_${rate}"
    if [ -n "$preset" ]; then
      label="${label}_${preset}"
    fi
    if [ -n "$fps" ]; then
      label="${label}_fps${fps}"
    fi
    if [ "$lowres" = "true" ]; then
      label="${label}_lowres"
    fi
    if [ "$adpf" = "false" ]; then
      label="${label}_noadpf"
    fi
    if [ "$pacing" = "choreographer" ]; then
      label="${label}_choreo"
    fi
    label="${label}_r${rep}"
  fi
  printf '%s' "$label"
}

run_one() {
  local renderer="$1" rate="$2" preset="$3" fps="$4" lowres="$5" adpf="$6" pacing="$7" rep="$8"
  local label
  label="$(label_for "$renderer" "$rate" "$preset" "$fps" "$lowres" "$adpf" "$pacing" "$rep")"

  echo
  echo "================================================================" >&2
  echo "[matrix][$((RUN_INDEX + 1))/$((COUNT * 2))] $label (renderer=$renderer rate=$rate preset=${preset:-default} fps=${fps:-default} lowres=${lowres:-default} adpf=${adpf:-default} pacing=${pacing:-default})" >&2
  echo "================================================================" >&2

  local log="$TMP_DIR/${label}.log"
  if ! POWER_PRESET="$preset" POWER_FPS="$fps" POWER_LOWRES="$lowres" POWER_ADPF="$adpf" POWER_PACING="$pacing" \
      "$SCRIPT_DIR/measure.sh" "$label" "$renderer" "$rate" "$DURATION_S" "$WARMUP_S" 2>&1 | tee "$log"; then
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
  run_one "${RENDERERS[$i]}" "${RATES[$i]}" "${PRESETS[$i]}" "${FPSES[$i]}" "${LOWRESES[$i]}" "${ADPFES[$i]}" "${PACINGS[$i]}" 1
done
# 後半 (逆方向)
for ((i = COUNT - 1; i >= 0; i--)); do
  run_one "${RENDERERS[$i]}" "${RATES[$i]}" "${PRESETS[$i]}" "${FPSES[$i]}" "${LOWRESES[$i]}" "${ADPFES[$i]}" "${PACINGS[$i]}" 2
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
    preset = c.get("preset")
    fps = c.get("fps")
    return (
        c["renderer"],
        float(c["rate"]),
        preset,
        None if fps is None else int(fps),
        c.get("lowres"),
        c.get("adpf"),
        c.get("pacing"),
    )


def condition_title(key):
    renderer, rate, preset, fps, lowres, adpf, pacing = key
    if renderer == "none":
        return "none (ベースライン)"
    title = "%s rate=%s" % (renderer, ("%g" % rate))
    if preset is not None:
        title += " preset=%s" % preset
    if fps is not None:
        title += " fps=%d" % fps
    if lowres is not None:
        title += " lowres=%s" % ("true" if lowres else "false")
    if adpf is not None:
        title += " adpf=%s" % ("true" if adpf else "false")
    if pacing is not None:
        title += " pacing=%s" % pacing
    return title


groups = {}
for r in results:
    groups.setdefault(condition_key(r), []).append(r)

renderer_rank = {"none": 0, "gl": 1, "canvas": 2}
preset_rank = {"performance": 0, "balance": 1, "battery": 2, "custom": 3}


def order_key(key):
    renderer, rate, preset, fps, lowres, adpf, pacing = key
    return (
        renderer_rank.get(renderer, 9),
        rate,
        -1 if preset is None else preset_rank.get(preset, 9),
        -1 if fps is None else fps,
        0 if lowres is False else 1 if lowres is True else 2,
        0 if adpf is False else 1 if adpf is True else 2,
        "" if pacing is None else pacing,
    )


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

preset_values = [p for p in ["performance", "balance", "battery", "custom"]
                 if any(key[2] == p for key in order)]
fps_values = sorted({key[3] for key in order if key[3] is not None})
condition_line = "- 条件: none (ベースライン), gl/canvas × rate 1/10/30"
if preset_values:
    condition_line += " × preset " + "/".join(preset_values)
if fps_values:
    condition_line += " × fps " + "/".join(str(v) for v in fps_values)
lowres_values = sorted({"true" if key[4] else "false" for key in order if key[4] is not None})
if lowres_values:
    condition_line += " × lowres " + "/".join(lowres_values)
adpf_values = sorted({"true" if key[5] else "false" for key in order if key[5] is not None})
if adpf_values:
    condition_line += " × adpf " + "/".join(adpf_values)
pacing_values = sorted({key[6] for key in order if key[6] is not None})
if pacing_values:
    condition_line += " × pacing " + "/".join(pacing_values)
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
    renderer, rate, preset, fps, lowres, adpf, pacing = key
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
