#!/usr/bin/env bash
# 1 条件分の消費電力を XIG05 で計測する。
#
# 使い方:
#   scripts/power/measure.sh <label> <renderer: gl|canvas|none> <rate> [duration_s=300] [warmup_s=60]
#
# オプション:
#   --serial <adb serial>   XIG05 のシリアルを明示指定 (24d12b4c を含むもののみ)
#   環境変数 POWER_SERIAL でも指定可。未指定なら `adb devices` から XIG05 を選び、
#   ワイヤレス (adb-24d12b4c-...) を USB (24d12b4c) より優先する。
#
# 環境変数:
#   POWER_PRESET=<performance|balance|battery|custom>
#                             電力プリセットを指定する (`--es preset`。省略時は保存値のまま)。
#   POWER_FPS=<fps>           オーバーレイの描画 fps を指定する (`--ei fps`。省略時は指定しない)。
#                             指定した場合は装置の選択肢のうち最も近い fps の約数をカスタムプリセットに保存する
#                             (例: 120Hz で 60 → divisor 2)。POWER_PRESET と併用するとカスタムになる。
#   POWER_LOWRES=<true|false> 低解像度描画を指定する (`--ez lowres`。省略時は保存値のまま)。
#                             指定した場合はカスタムプリセットになる。
#   POWER_ADPF=<true|false>   ADPF ヒントの有効/無効を指定する (`--ez adpf`。省略時は保存値のまま)。
#                             指定した場合はカスタムプリセットになる。
#   POWER_PACING=<choreographer|present>
#                             フレームタイミング方式を指定する (`--es pacing`。設定には保存しない)。
#   POWER_APK=<path>          未インストール時に自動インストールする APK
#                             (既定: app/build/outputs/apk/debug/app-debug.apk)。
# 終了時 (エラー時も含む) に保存設定をバランス (ADPF on / lowres off) に戻し、アプリを停止する。
#
# 出力:
#   scripts/power/results/<日時>_<label>.json
#   scripts/power/results/<日時>_<label>.pftrace
# 最後に標準出力へ `RESULT_JSON=<path>` を出す。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
RESULT_DIR="$SCRIPT_DIR/results"
ADB_BIN="${ADB:-adb}"
PKG="io.github.zaochuan5854.twitchoverlay"
ACT="$PKG/io.github.zaochuan5854.twitchoverlay.overlay.OverlayDebugActivity"
XIG05_SERIAL_ID="24d12b4c"
FIXED_BRIGHTNESS="${POWER_BRIGHTNESS:-128}"
MAX_SCREEN_OFF_TIMEOUT=2147483647

usage() {
  cat <<'EOF'
Usage: measure.sh <label> <renderer: gl|canvas|none> <rate> [duration_s=300] [warmup_s=60]
Options:
  --serial <serial>   XIG05 の adb シリアル (24d12b4c を含むもののみ。環境変数 POWER_SERIAL でも可)
  -h, --help          このヘルプ
Environment:
  POWER_PRESET=<performance|balance|battery|custom> 電力プリセット (省略時は保存値のまま)
  POWER_FPS=<fps>           描画 fps (最も近い選択肢の約数をカスタムに保存。省略時は指定しない)
  POWER_LOWRES=<true|false> 低解像度描画 (省略時は保存値のまま)
  POWER_ADPF=<true|false>   ADPF ヒント (省略時は保存値のまま)
  POWER_PACING=<choreographer|present> フレームタイミング方式 (省略時は既定の present)
  POWER_APK=<path>          未インストール時に自動インストールする APK (既定: debug APK)
EOF
}

SERIAL_ARG="${POWER_SERIAL:-}"
POSITIONAL=()
while [ $# -gt 0 ]; do
  case "$1" in
    --serial)
      [ $# -ge 2 ] || { echo "error: --serial requires an argument" >&2; exit 2; }
      SERIAL_ARG="$2"
      shift 2
      ;;
    --serial=*)
      SERIAL_ARG="${1#*=}"
      shift
      ;;
    -h|--help)
      usage
      exit 0
      ;;
    --)
      shift
      while [ $# -gt 0 ]; do POSITIONAL+=("$1"); shift; done
      ;;
    -*)
      echo "error: unknown option: $1" >&2
      usage >&2
      exit 2
      ;;
    *)
      POSITIONAL+=("$1")
      shift
      ;;
  esac
done

if [ "${#POSITIONAL[@]}" -lt 3 ] || [ "${#POSITIONAL[@]}" -gt 5 ]; then
  usage >&2
  exit 2
fi

LABEL="${POSITIONAL[0]}"
RENDERER="$(printf '%s' "${POSITIONAL[1]}" | tr '[:upper:]' '[:lower:]')"
RATE="${POSITIONAL[2]}"
DURATION_S="${POSITIONAL[3]:-300}"
WARMUP_S="${POSITIONAL[4]:-60}"

case "$RENDERER" in
  gl|canvas) ;;
  none) RATE="0" ;;
  *)
    echo "error: renderer must be gl, canvas, or none (got '${POSITIONAL[1]}')" >&2
    exit 2
    ;;
esac

if ! printf '%s' "$RATE" | grep -Eq '^[0-9]+([.][0-9]+)?$'; then
  echo "error: rate must be a non-negative number (got '$RATE')" >&2
  exit 2
fi
PRESET="${POWER_PRESET:-}"
if [ -n "$PRESET" ]; then
  case "$PRESET" in
    performance|balance|battery|custom) ;;
    *)
      echo "error: POWER_PRESET must be one of performance, balance, battery, custom (got '$PRESET')" >&2
      exit 2
      ;;
  esac
fi
FPS="${POWER_FPS:-}"
if [ -n "$FPS" ]; then
  if ! printf '%s' "$FPS" | grep -Eq '^[0-9]+$' || [ "$FPS" -lt 1 ]; then
    echo "error: POWER_FPS must be a positive integer (got '$FPS')" >&2
    exit 2
  fi
fi
LOWRES="${POWER_LOWRES:-}"
if [ -n "$LOWRES" ]; then
  case "$LOWRES" in
    true|false) ;;
    *)
      echo "error: POWER_LOWRES must be true or false (got '$LOWRES')" >&2
      exit 2
      ;;
  esac
fi
ADPF="${POWER_ADPF:-}"
if [ -n "$ADPF" ]; then
  case "$ADPF" in
    true|false) ;;
    *)
      echo "error: POWER_ADPF must be true or false (got '$ADPF')" >&2
      exit 2
      ;;
  esac
fi
PACING="${POWER_PACING:-}"
if [ -n "$PACING" ]; then
  case "$PACING" in
    choreographer|present) ;;
    *)
      echo "error: POWER_PACING must be choreographer or present (got '$PACING')" >&2
      exit 2
      ;;
  esac
fi
if ! printf '%s' "$DURATION_S" | grep -Eq '^[0-9]+$' || [ "$DURATION_S" -lt 1 ]; then
  echo "error: duration_s must be a positive integer (got '$DURATION_S')" >&2
  exit 2
fi
if ! printf '%s' "$WARMUP_S" | grep -Eq '^[0-9]+$'; then
  echo "error: warmup_s must be a non-negative integer (got '$WARMUP_S')" >&2
  exit 2
fi
if ! printf '%s' "$FIXED_BRIGHTNESS" | grep -Eq '^[0-9]+$'; then
  echo "error: POWER_BRIGHTNESS must be a non-negative integer (got '$FIXED_BRIGHTNESS')" >&2
  exit 2
fi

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
    echo "error: XIG05 (adb serial containing $XIG05_SERIAL_ID) is not connected. Connected:" >&2
    printf '%s\n' "$devices" >&2
    return 1
  fi

  # ワイヤレス (adb-24d12b4c-... / *_adb-tls-connect._tcp) を優先
  wireless="$(printf '%s\n' "$matches" | grep -vxF "$XIG05_SERIAL_ID" | grep -E '^(adb-|.*_adb-tls-connect)' | head -n 1 || true)"
  if [ -n "$wireless" ]; then
    chosen="$wireless"
  else
    usb="$(printf '%s\n' "$matches" | grep -xF "$XIG05_SERIAL_ID" | head -n 1 || true)"
    if [ -z "$usb" ]; then
      echo "error: could not determine XIG05 adb serial from: $matches" >&2
      return 1
    fi
    chosen="$usb"
  fi
  printf '%s\n' "$chosen"
}

SERIAL="$(resolve_serial "$SERIAL_ARG")"
if ! "$ADB_BIN" -s "$SERIAL" get-state >/dev/null 2>&1; then
  echo "error: adb device is not ready: $SERIAL" >&2
  exit 1
fi

adb_cmd() {
  "$ADB_BIN" -s "$SERIAL" "$@"
}

sh_out() {
  adb_cmd shell "$1" 2>/dev/null | tr -d '\r'
}

DEVICE_MODEL="$(sh_out 'getprop ro.product.model' | tr -d '\n ')"
if [ "$DEVICE_MODEL" != "XIG05" ]; then
  echo "error: refusing to measure on non-XIG05 device (model='$DEVICE_MODEL', serial='$SERIAL')" >&2
  exit 1
fi
DEVICE_SDK="$(sh_out 'getprop ro.build.version.sdk' | tr -d '\n ')"
if [ "$SERIAL" = "$XIG05_SERIAL_ID" ]; then
  TRANSPORT="usb"
else
  TRANSPORT="wireless"
fi

mkdir -p "$RESULT_DIR"
TMP_DIR="$(mktemp -d "${TMPDIR:-/tmp}/power_measure.XXXXXX")"
WARNINGS_FILE="$TMP_DIR/warnings.txt"
: > "$WARNINGS_FILE"
add_warning() {
  printf '%s\n' "$1" >> "$WARNINGS_FILE"
}

STARTED_AT="$(date '+%Y-%m-%dT%H:%M:%S%z')"
STAMP="$(date '+%Y%m%d-%H%M%S')"
SAFE_LABEL="$(printf '%s' "$LABEL" | tr -c 'A-Za-z0-9._-' '_' | sed 's/_*$//')"
[ -n "$SAFE_LABEL" ] || SAFE_LABEL="label"
STEM="${STAMP}_${SAFE_LABEL}"
collision=2
while [ -e "$RESULT_DIR/$STEM.json" ] || [ -e "$RESULT_DIR/$STEM.pftrace" ]; do
  STEM="${STAMP}_${SAFE_LABEL}_${collision}"
  collision=$((collision + 1))
done
RESULT_JSON="$RESULT_DIR/$STEM.json"
TRACE_FILE="$RESULT_DIR/$STEM.pftrace"
TRACE_BASE="${STEM}.pftrace"

# --- cleanup (必ず明るさ・画面オフ時間を戻し、アプリを停止する) -------------
SETTINGS_SAVED=0
ORIG_BRIGHTNESS=""
ORIG_BRIGHTNESS_MODE=""
ORIG_SCREEN_OFF_TIMEOUT=""
PERFETTO_PID=""
REMOTE_CFG=""
REMOTE_TRACE=""
APP_PID=""
APP_READY=0

cleanup() {
  local rc=$?
  trap - EXIT INT TERM
  set +e
  if [ -n "${PERFETTO_PID:-}" ] && kill -0 "$PERFETTO_PID" 2>/dev/null; then
    kill "$PERFETTO_PID" 2>/dev/null
  fi
  if [ -n "${SERIAL:-}" ]; then
    if [ "${SETTINGS_SAVED:-0}" = "1" ]; then
      # 自動調整モードを先に戻し、保存した明るさ値を最後に書く
      if [ -n "${ORIG_BRIGHTNESS_MODE:-}" ] && [ "$ORIG_BRIGHTNESS_MODE" != "null" ]; then
        adb_cmd shell settings put system screen_brightness_mode "$ORIG_BRIGHTNESS_MODE" >/dev/null 2>&1
      fi
      if [ -n "${ORIG_BRIGHTNESS:-}" ] && [ "$ORIG_BRIGHTNESS" != "null" ]; then
        adb_cmd shell settings put system screen_brightness "$ORIG_BRIGHTNESS" >/dev/null 2>&1
      fi
      if [ -n "${ORIG_SCREEN_OFF_TIMEOUT:-}" ] && [ "$ORIG_SCREEN_OFF_TIMEOUT" != "null" ]; then
        adb_cmd shell settings put system screen_off_timeout "$ORIG_SCREEN_OFF_TIMEOUT" >/dev/null 2>&1
      fi
    fi
    if [ "${APP_READY:-0}" = "1" ]; then
      # 保存設定をバランス (ADPF on / lowres off) に戻す。保存が終わるまで待ってから止める。
      adb_cmd shell am start -n "$ACT" --es cmd preset --es preset balance >/dev/null 2>&1
      sleep 1
    fi
    adb_cmd shell am force-stop "$PKG" >/dev/null 2>&1
    if [ -n "${REMOTE_CFG:-}" ]; then
      adb_cmd shell rm -f "$REMOTE_CFG" >/dev/null 2>&1
    fi
    if [ -n "${REMOTE_TRACE:-}" ]; then
      adb_cmd shell rm -f "$REMOTE_TRACE" >/dev/null 2>&1
    fi
  fi
  if [ -n "${TMP_DIR:-}" ] && [ -d "${TMP_DIR:-}" ]; then
    rm -rf "$TMP_DIR"
  fi
  exit "$rc"
}
trap cleanup EXIT
trap 'exit 130' INT
trap 'exit 143' TERM

echo "[power] label=$LABEL renderer=$RENDERER rate=$RATE preset=${PRESET:-default} fps=${FPS:-default} lowres=${LOWRES:-default} adpf=${ADPF:-default} pacing=${PACING:-default} duration=${DURATION_S}s warmup=${WARMUP_S}s" >&2
echo "[power] device: $DEVICE_MODEL (sdk $DEVICE_SDK) serial=$SERIAL transport=$TRANSPORT" >&2

# --- 端末の準備 ---------------------------------------------------------------
if ! adb_cmd shell pm path "$PKG" >/dev/null 2>&1; then
  APK="${POWER_APK:-$REPO_ROOT/app/build/outputs/apk/debug/app-debug.apk}"
  if [ -f "$APK" ]; then
    echo "[power] package not installed; installing $APK" >&2
    adb_cmd install -r "$APK" >/dev/null
  else
    echo "error: $PKG is not installed and APK not found at $APK" >&2
    echo "       run ./gradlew assembleDebug or scripts/power/install_benchmark.sh first," >&2
    echo "       then re-run (or set POWER_APK to the APK path)." >&2
    exit 1
  fi
fi
APP_READY=1

# 権限 (冪等)
adb_cmd shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow >/dev/null 2>&1 || true
adb_cmd shell pm grant "$PKG" android.permission.POST_NOTIFICATIONS >/dev/null 2>&1 || true

# 画面設定を保存して固定する
ORIG_BRIGHTNESS="$(adb_cmd shell settings get system screen_brightness 2>/dev/null | tr -d '\r\n' || true)"
ORIG_BRIGHTNESS_MODE="$(adb_cmd shell settings get system screen_brightness_mode 2>/dev/null | tr -d '\r\n' || true)"
ORIG_SCREEN_OFF_TIMEOUT="$(adb_cmd shell settings get system screen_off_timeout 2>/dev/null | tr -d '\r\n' || true)"
SETTINGS_SAVED=1
echo "[power] original settings: brightness=$ORIG_BRIGHTNESS mode=$ORIG_BRIGHTNESS_MODE screen_off_timeout=$ORIG_SCREEN_OFF_TIMEOUT" >&2

adb_cmd shell settings put system screen_brightness_mode 0 >/dev/null
adb_cmd shell settings put system screen_brightness "$FIXED_BRIGHTNESS" >/dev/null
adb_cmd shell settings put system screen_off_timeout "$MAX_SCREEN_OFF_TIMEOUT" >/dev/null
adb_cmd shell input keyevent 224 >/dev/null 2>&1 || true   # KEYCODE_WAKEUP
adb_cmd shell wm dismiss-keyguard >/dev/null 2>&1 || true
sleep 1

wakefulness="$(adb_cmd shell dumpsys power 2>/dev/null | grep -m1 -o 'mWakefulness=[A-Za-z]*' | tr -d '\r' || true)"
if [ "$wakefulness" != "mWakefulness=Awake" ]; then
  echo "[power] WARNING: screen may not be awake ($wakefulness)" >&2
  add_warning "screen may not be awake after setup ($wakefulness)"
fi

CLK_TCK="$(adb_cmd shell getconf CLK_TCK 2>/dev/null | tr -d '\r\n ' || true)"
case "$CLK_TCK" in
  ''|*[!0-9]*) CLK_TCK=100 ;;
esac

# --- オーバーレイの停止・開始 -------------------------------------------------
stop_overlay() {
  adb_cmd shell am force-stop "$PKG" >/dev/null 2>&1 || true
  local i
  for i in $(seq 1 25); do
    if [ -z "$(adb_cmd shell pidof "$PKG" 2>/dev/null | tr -d '\r\n ' || true)" ]; then
      return 0
    fi
    sleep 0.2
  done
  return 0
}

start_overlay() {
  local out i
  # 値は検証済み。空なら対応する extra 自体を渡さない (保存値のまま)。
  local preset_arg="" fps_arg="" lowres_arg="" adpf_arg="" pacing_arg=""
  if [ -n "$PRESET" ]; then
    preset_arg="--es preset $PRESET"
  fi
  if [ -n "$FPS" ]; then
    fps_arg="--ei fps $FPS"
  fi
  if [ -n "$LOWRES" ]; then
    lowres_arg="--ez lowres $LOWRES"
  fi
  if [ -n "$ADPF" ]; then
    adpf_arg="--ez adpf $ADPF"
  fi
  if [ -n "$PACING" ]; then
    pacing_arg="--es pacing $PACING"
  fi
  # shellcheck disable=SC2086
  out="$(adb_cmd shell am start -n "$ACT" --es cmd start --es channel synthetic --es renderer "$RENDERER" --ef rate "$RATE" $preset_arg $fps_arg $lowres_arg $adpf_arg $pacing_arg 2>&1 | tr -d '\r' || true)"
  if printf '%s' "$out" | grep -qiE '(^|[^a-z])error'; then
    echo "error: am start failed: $out" >&2
    return 1
  fi
  APP_PID=""
  for i in $(seq 1 50); do
    APP_PID="$(adb_cmd shell pidof "$PKG" 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
    if [ -n "$APP_PID" ]; then
      break
    fi
    sleep 0.2
  done
  if [ -z "$APP_PID" ]; then
    echo "error: app process did not start" >&2
    return 1
  fi
  # サービスが foreground になるまで少し待つ (最大 5 秒)
  for i in $(seq 1 25); do
    if adb_cmd shell dumpsys activity services "$PKG" 2>/dev/null | grep -q 'OverlayService'; then
      break
    fi
    sleep 0.2
  done
  return 0
}

stop_overlay
if [ "$RENDERER" = "none" ]; then
  APP_PID=""
  echo "[power] baseline: overlay stopped, app force-stopped" >&2
else
  start_overlay
  echo "[power] started overlay renderer=$RENDERER rate=$RATE preset=${PRESET:-default} fps=${FPS:-default} lowres=${LOWRES:-default} adpf=${ADPF:-default} pacing=${PACING:-default} pid=$APP_PID" >&2
fi

echo "[power] warmup ${WARMUP_S}s ..." >&2
sleep "$WARMUP_S"

if [ "$RENDERER" != "none" ]; then
  current_pid="$(adb_cmd shell pidof "$PKG" 2>/dev/null | tr -d '\r' | awk '{print $1}' || true)"
  if [ -z "$APP_PID" ] || [ "$current_pid" != "$APP_PID" ]; then
    echo "error: app process disappeared during warmup (pid=$APP_PID, now='$current_pid')" >&2
    exit 1
  fi
fi

# --- Perfetto 設定 ------------------------------------------------------------
cat > "$TMP_DIR/perfetto_config.pbtxt" <<EOF
buffers: { size_kb: 65536 fill_policy: RING_BUFFER }
data_sources: {
  config {
    name: "android.power"
    target_buffer: 0
    android_power_config {
      battery_poll_ms: 250
      battery_counters: BATTERY_COUNTER_CHARGE
      battery_counters: BATTERY_COUNTER_CAPACITY_PERCENT
      battery_counters: BATTERY_COUNTER_CURRENT
      battery_counters: BATTERY_COUNTER_VOLTAGE
    }
  }
}
data_sources: {
  config {
    name: "linux.process_stats"
    target_buffer: 0
    process_stats_config {
      proc_stats_poll_ms: 1000
    }
  }
}
data_sources: {
  config {
    name: "linux.sys_stats"
    target_buffer: 0
    sys_stats_config {
      stat_period_ms: 250
      stat_counters: STAT_CPU_TIMES
    }
  }
}
duration_ms: $((DURATION_S * 1000))
flush_period_ms: 1000
EOF

RUN_ID="$(printf '%s_%s_%s' "$STAMP" "$$" "$SAFE_LABEL" | tr -c 'A-Za-z0-9_' '_')"
REMOTE_CFG="/data/misc/perfetto-configs/twitch_power_${RUN_ID}.pbtxt"
REMOTE_TRACE="/data/misc/perfetto-traces/twitch_power_${RUN_ID}.pftrace"

adb_cmd push "$TMP_DIR/perfetto_config.pbtxt" "$REMOTE_CFG" >/dev/null

# --- 補助情報の取得関数 -------------------------------------------------------
capture_cpu() {
  local pid="$1" out="$2"
  : > "$out"
  if [ -z "$pid" ]; then
    return 0
  fi
  adb_cmd shell "for f in /proc/$pid/task/*/stat; do cat \"\$f\" 2>/dev/null; done" > "$out" 2>/dev/null || true
}

capture_sf() {
  adb_cmd shell dumpsys SurfaceFlinger > "$1" 2>/dev/null || true
}

capture_display() {
  adb_cmd shell "dumpsys display 2>/dev/null | grep -E 'mActiveSfDisplayMode=|mActiveModeId=|mDisplayModeSpecs=' | head -n 5" > "$1" 2>/dev/null || true
}

capture_battery() {
  adb_cmd shell dumpsys battery > "$1" 2>/dev/null || true
}

# --- 計測 ---------------------------------------------------------------------
echo "[power] recording ${DURATION_S}s (perfetto) ..." >&2
adb_cmd shell perfetto --txt -c "$REMOTE_CFG" -o "$REMOTE_TRACE" > "$TMP_DIR/perfetto.log" 2>&1 &
PERFETTO_PID=$!

# トレースが開始するまで少し待ってからスナップショットを取る
sleep 0.6
if ! kill -0 "$PERFETTO_PID" 2>/dev/null; then
  echo "error: perfetto exited early:" >&2
  cat "$TMP_DIR/perfetto.log" >&2 || true
  exit 1
fi

T_BEFORE="$(date +%s.%N)"
capture_cpu "$APP_PID" "$TMP_DIR/cpu_before.txt"
capture_sf "$TMP_DIR/sf_start.txt"
capture_display "$TMP_DIR/display_start.txt"
capture_battery "$TMP_DIR/battery_start.txt"

if ! wait "$PERFETTO_PID"; then
  PERFETTO_PID=""
  echo "error: perfetto failed:" >&2
  cat "$TMP_DIR/perfetto.log" >&2 || true
  exit 1
fi
PERFETTO_PID=""
T_AFTER="$(date +%s.%N)"

capture_cpu "$APP_PID" "$TMP_DIR/cpu_after.txt"
capture_sf "$TMP_DIR/sf_end.txt"
capture_display "$TMP_DIR/display_end.txt"
capture_battery "$TMP_DIR/battery_end.txt"

adb_cmd pull "$REMOTE_TRACE" "$TRACE_FILE" >/dev/null
if [ ! -s "$TRACE_FILE" ]; then
  echo "error: trace file is empty or missing: $TRACE_FILE" >&2
  exit 1
fi
echo "[power] trace saved: $TRACE_FILE ($(wc -c < "$TRACE_FILE" | tr -d ' ') bytes)" >&2

if ! python3 "$SCRIPT_DIR/analyze.py" "$TRACE_FILE" --out "$TMP_DIR/analysis.json" 2> "$TMP_DIR/analyze.err"; then
  echo "error: analyze.py failed:" >&2
  cat "$TMP_DIR/analyze.err" >&2 || true
  exit 1
fi

FINISHED_AT="$(date '+%Y-%m-%dT%H:%M:%S%z')"

# --- 結果 JSON の構築 ---------------------------------------------------------
python3 - \
  "$TMP_DIR/analysis.json" "$TMP_DIR/cpu_before.txt" "$TMP_DIR/cpu_after.txt" \
  "$TMP_DIR/sf_start.txt" "$TMP_DIR/sf_end.txt" \
  "$TMP_DIR/display_start.txt" "$TMP_DIR/display_end.txt" \
  "$TMP_DIR/battery_start.txt" "$TMP_DIR/battery_end.txt" \
  "$WARNINGS_FILE" \
  "$RESULT_JSON" "$STEM" "$TRACE_BASE" "$LABEL" "$RENDERER" "$RATE" "$FPS" "$PRESET" \
  "$LOWRES" "$ADPF" "$PACING" \
  "$DURATION_S" "$WARMUP_S" "$SERIAL" "$TRANSPORT" "$DEVICE_MODEL" "$DEVICE_SDK" \
  "$STARTED_AT" "$FINISHED_AT" "$CLK_TCK" "$FIXED_BRIGHTNESS" "$T_BEFORE" "$T_AFTER" \
  "$APP_PID" \
  > "$TMP_DIR/build_result.log" <<'PY'
import json
import math
import os
import re
import statistics
import sys

(
    analysis_path, cpu_before_path, cpu_after_path,
    sf_start_path, sf_end_path, display_start_path, display_end_path,
    battery_start_path, battery_end_path, warnings_path,
) = sys.argv[1:11]
(
    result_path, stem, trace_base, label, renderer, rate, fps, preset_raw,
    lowres_raw, adpf_raw, pacing_raw, duration_s, warmup_s,
    serial, transport, device_model, device_sdk, started_at, finished_at,
    clk_tck, brightness, t_before, t_after, app_pid,
) = sys.argv[11:35]


def read_text(path):
    try:
        with open(path, "r", encoding="utf-8", errors="replace") as f:
            return f.read()
    except OSError:
        return ""


def parse_threads(text):
    threads = {}
    for line in text.splitlines():
        m = re.match(r"^(\d+)\s+\((.*)\)\s+(.*)$", line.strip())
        if not m:
            continue
        tid = int(m.group(1))
        name = m.group(2)
        rest = m.group(3).split()
        if len(rest) < 13:
            continue
        try:
            utime = int(rest[11])
            stime = int(rest[12])
        except ValueError:
            continue
        threads[tid] = {"name": name, "ticks": utime + stime}
    return threads


def parse_sf(text, pid):
    refresh = None
    m = re.search(r"activeMode=\{[^}]*?vsyncRate=([0-9.]+)\s*Hz", text)
    if not m:
        m = re.search(r"mDisplayModePtr=\{[^}]*?vsyncRate=([0-9.]+)\s*Hz", text)
    if m:
        refresh = float(m.group(1))

    app_ids = set()
    requested_fps = set()
    if pid:
        pid_s = str(pid)
        for line in text.splitlines():
            if ("pid=" + pid_s) not in line:
                continue
            m_id = re.search(r"#(\d+)\b", line)
            if not m_id:
                continue
            if not re.search(r"\bpid=" + re.escape(pid_s) + r"\b", line):
                continue
            app_ids.add(int(m_id.group(1)))
            m_fps = re.search(r"requestedFrameRate:\s*\{([0-9.]+)\s*Hz", line)
            if m_fps:
                requested_fps.add(float(m_fps.group(1)))

    all_layers = []
    in_comp = False
    cur = None
    for line in text.splitlines():
        if line.startswith("Composition list"):
            in_comp = True
            continue
        if not in_comp:
            continue
        if line and not line[0].isspace():
            if line.startswith("Current time:") or line.startswith("LayerStack="):
                continue
            if cur is not None:
                all_layers.append(cur)
                cur = None
            break
        m_layer = re.match(r"^\s+Layer \[(\d+)\] (.*)$", line)
        if m_layer:
            if cur is not None:
                all_layers.append(cur)
            cur = {
                "id": int(m_layer.group(1)),
                "name": m_layer.group(2).strip(),
                "composition": None,
            }
            continue
        if cur is not None and cur["composition"] is None:
            m_comp = re.search(r"composition type=([A-Z_]+)", line)
            if m_comp:
                cur["composition"] = m_comp.group(1)
    if cur is not None:
        all_layers.append(cur)

    layers = []
    seen = set()
    if pid:
        for layer in all_layers:
            if layer["id"] not in app_ids:
                continue
            if layer.get("composition") is None:
                continue
            key = (layer["id"], layer["name"], layer["composition"])
            if key in seen:
                continue
            seen.add(key)
            layers.append(layer)

    comps = sorted({l["composition"] for l in layers if l.get("composition")})
    if not comps:
        composition_mode = "none"
    elif len(comps) == 1:
        composition_mode = comps[0]
    else:
        composition_mode = "+".join(comps)

    return {
        "refresh_rate_hz": refresh,
        "app_requested_fps": sorted(requested_fps),
        "composition_mode": composition_mode,
        "layers": layers,
    }


def parse_display_refresh(text):
    m = re.search(r"mActiveSfDisplayMode=DisplayMode\{[^}]*?vsyncRate=([0-9.]+)", text)
    if not m:
        m = re.search(r"mActiveSfDisplayMode=DisplayMode\{[^}]*?peakRefreshRate=([0-9.]+)", text)
    if not m:
        m = re.search(r"renderFrameRate\s+([0-9.]+)", text)
    return float(m.group(1)) if m else None


def parse_battery(text):
    def get_num(pattern):
        m = re.search(pattern, text, re.MULTILINE)
        return int(m.group(1)) if m else None

    def get_bool(name):
        m = re.search(r"^\s*" + re.escape(name) + r":\s*(true|false)", text, re.MULTILINE)
        return (m.group(1) == "true") if m else None

    status = get_num(r"^\s*status:\s*(-?\d+)")
    status_names = {
        1: "unknown",
        2: "charging",
        3: "discharging",
        4: "not charging",
        5: "full",
    }
    ac = get_bool("AC powered")
    usb = get_bool("USB powered")
    wireless = get_bool("Wireless powered")
    powered = bool(ac) or bool(usb) or bool(wireless)
    temp_tenths = get_num(r"^\s*temperature:\s*(-?\d+)")
    charging = powered or status == 2
    return {
        "ac_powered": ac,
        "usb_powered": usb,
        "wireless_powered": wireless,
        "powered": powered,
        "status": status,
        "status_text": status_names.get(status) if status is not None else None,
        "charging": charging,
        "level_pct": get_num(r"^\s*level:\s*(-?\d+)"),
        "voltage_mv": get_num(r"^\s*voltage:\s*(-?\d+)"),
        "charge_counter": get_num(r"^\s*Charge counter:\s*(-?\d+)"),
        "temperature_tenths_c": temp_tenths,
        "temperature_c": round(temp_tenths / 10.0, 1) if temp_tenths is not None else None,
    }


with open(analysis_path, "r", encoding="utf-8") as f:
    analysis = json.load(f)

clk_tck = float(clk_tck) if float(clk_tck) > 0 else 100.0
window_s = max(0.001, float(t_after) - float(t_before))

before = parse_threads(read_text(cpu_before_path))
after = parse_threads(read_text(cpu_after_path))
threads = []
for tid in sorted(set(before) | set(after)):
    name = (after.get(tid) or before.get(tid))["name"]
    if tid in before and tid in after:
        delta_ticks = max(0, after[tid]["ticks"] - before[tid]["ticks"])
    elif tid in after:
        delta_ticks = max(0, after[tid]["ticks"])
    else:
        delta_ticks = 0
    cpu_s = delta_ticks / clk_tck
    threads.append(
        {
            "tid": tid,
            "name": name,
            "ticks": delta_ticks,
            "cpu_seconds": round(cpu_s, 4),
            "cpu_seconds_per_min": round(cpu_s * 60.0 / window_s, 4),
        }
    )
threads.sort(key=lambda t: (-t["cpu_seconds"], t["tid"]))
total_cpu_s = sum(t["cpu_seconds"] for t in threads)
total_cpu_per_min = total_cpu_s * 60.0 / window_s if app_pid else 0.0

battery_start = parse_battery(read_text(battery_start_path))
battery_end = parse_battery(read_text(battery_end_path))
charging_at_start = bool(battery_start.get("charging"))
charging_at_end = bool(battery_end.get("charging"))
charging = charging_at_start or charging_at_end

display_samples = []
for when, sf_path, disp_path in (
    ("start", sf_start_path, display_start_path),
    ("end", sf_end_path, display_end_path),
):
    sf = parse_sf(read_text(sf_path), app_pid)
    refresh = sf["refresh_rate_hz"]
    if refresh is None:
        refresh = parse_display_refresh(read_text(disp_path))
    display_samples.append(
        {
            "when": when,
            "refresh_rate_hz": refresh,
            "app_requested_fps": sf["app_requested_fps"],
            "composition_mode": sf["composition_mode"],
            "layers": sf["layers"],
        }
    )

refresh_rates = [s["refresh_rate_hz"] for s in display_samples if s["refresh_rate_hz"] is not None]
if refresh_rates:
    if all(abs(r - refresh_rates[0]) < 0.01 for r in refresh_rates):
        refresh_rate_hz = refresh_rates[0]
    else:
        refresh_rate_hz = round(statistics.fmean(refresh_rates), 2)
else:
    refresh_rate_hz = None

app_requested_fps = sorted(
    {fps for s in display_samples for fps in s["app_requested_fps"]}
)

comp_modes = []
for s in display_samples:
    if s["composition_mode"] not in comp_modes:
        comp_modes.append(s["composition_mode"])
composition_mode = comp_modes[0] if len(comp_modes) == 1 else "->".join(comp_modes)

warnings = [line.strip() for line in read_text(warnings_path).splitlines() if line.strip()]
invalid_reasons = []

if charging:
    invalid_reasons.append("charging")
    warnings.append(
        "device is charging (AC/USB/Wireless powered or status=charging); "
        "result is marked INVALID"
    )

if renderer != "none" and not app_pid:
    invalid_reasons.append("app_not_running")
    warnings.append("overlay app process was not running")

if renderer != "none" and app_pid:
    thread_names = {t["name"] for t in threads}
    if renderer == "gl" and "CommentOverlayE" not in thread_names:
        warnings.append("expected GL engine thread 'CommentOverlayE' was not found in /proc/<pid>/task")
    if renderer == "canvas" and "RenderThread" not in thread_names:
        warnings.append("expected Canvas RenderThread was not found in /proc/<pid>/task")
    if all(s["composition_mode"] == "none" for s in display_samples):
        invalid_reasons.append("overlay_layer_not_found")
        warnings.append("overlay layer was not found in SurfaceFlinger composition list")

expected_samples = max(2, int(duration_s) * 2)
if analysis.get("samples", 0) < expected_samples:
    warnings.append(
        "few battery counter samples (%s; expected about %s at 250ms polling)"
        % (analysis.get("samples"), int(duration_s) * 4)
    )

valid = len(invalid_reasons) == 0

lowres = True if lowres_raw == "true" else False if lowres_raw == "false" else None
adpf = True if adpf_raw == "true" else False if adpf_raw == "false" else None
pacing = pacing_raw if pacing_raw else None
preset = preset_raw if preset_raw else None

result = {
    "label": label,
    "started_at": started_at,
    "finished_at": finished_at,
    "device": {
        "serial": serial,
        "transport": transport,
        "model": device_model,
        "sdk": device_sdk,
    },
    "conditions": {
        "renderer": renderer,
        "rate": float(rate),
        "preset": preset,
        "fps": int(fps) if fps else None,
        "lowres": lowres,
        "adpf": adpf,
        "pacing": pacing,
        "duration_s": int(duration_s),
        "warmup_s": int(warmup_s),
        "brightness": int(brightness),
        "screen_brightness_mode": 0,
        "screen_off_timeout_ms": 2147483647,
    },
    "valid": valid,
    "invalid_reasons": invalid_reasons,
    "warnings": warnings,
    "charging": charging,
    "avg_current_ma": analysis["avg_current_ma"],
    "avg_voltage_mv": analysis["avg_voltage_mv"],
    "avg_power_mw": analysis["avg_power_mw"],
    "cpu_seconds_per_min": round(total_cpu_per_min, 4),
    "refresh_rate_hz": refresh_rate_hz,
    "composition_mode": composition_mode,
    "power": analysis,
    "app_cpu": {
        "pid": int(app_pid) if app_pid else None,
        "window_s": round(window_s, 3),
        "clk_tck": int(clk_tck),
        "total_cpu_seconds": round(total_cpu_s, 4),
        "total_cpu_seconds_per_min": round(total_cpu_per_min, 4),
        "threads": threads,
    },
    "display": {
        "refresh_rate_hz": refresh_rate_hz,
        "refresh_rates_hz": refresh_rates,
        "app_requested_fps": app_requested_fps,
        "composition_mode": composition_mode,
        "samples": display_samples,
    },
    "battery_state": {
        "charging": charging,
        "charging_at_start": charging_at_start,
        "charging_at_end": charging_at_end,
        "start": battery_start,
        "end": battery_end,
    },
    "trace_file": trace_base,
    "perfetto_config": {
        "data_sources": ["android.power", "linux.process_stats", "linux.sys_stats"],
        "battery_poll_ms": 250,
        "proc_stats_poll_ms": 1000,
        "stat_period_ms": 250,
        "duration_ms": int(duration_s) * 1000,
    },
    "script": "scripts/power/measure.sh",
}

with open(result_path, "w", encoding="utf-8") as f:
    json.dump(result, f, ensure_ascii=False, indent=2)
    f.write("\n")
PY

if [ ! -s "$RESULT_JSON" ]; then
  echo "error: failed to write result JSON" >&2
  cat "$TMP_DIR/build_result.log" >&2 || true
  exit 1
fi

# --- サマリー表示 -------------------------------------------------------------
python3 - "$RESULT_JSON" <<'PY'
import json
import sys

with open(sys.argv[1], "r", encoding="utf-8") as f:
    r = json.load(f)

c = r["conditions"]
print("=== Power measurement: %s ===" % r["label"])
print("condition : renderer=%s rate=%s preset=%s fps=%s lowres=%s adpf=%s pacing=%s duration=%ss warmup=%ss" % (
    c["renderer"], c["rate"],
    c.get("preset") if c.get("preset") is not None else "default",
    c.get("fps") if c.get("fps") is not None else "default",
    c.get("lowres") if c.get("lowres") is not None else "default",
    c.get("adpf") if c.get("adpf") is not None else "default",
    c.get("pacing") if c.get("pacing") is not None else "default",
    c["duration_s"], c["warmup_s"]))
print("device    : %s (sdk %s) serial=%s (%s)" % (
    r["device"]["model"], r["device"]["sdk"], r["device"]["serial"], r["device"]["transport"]))
print("power     : avg %.1f mA, %.1f mV, %.1f mW (%d samples, span %.1fs)" % (
    r["avg_current_ma"], r["avg_voltage_mv"], r["avg_power_mw"],
    r["power"]["samples"], r["power"]["span_s"] or 0.0))
print("app CPU   : %.3f s/min (total %.3f s over %.2fs, pid=%s)" % (
    r["cpu_seconds_per_min"], r["app_cpu"]["total_cpu_seconds"],
    r["app_cpu"]["window_s"], r["app_cpu"]["pid"]))
top = [t for t in r["app_cpu"]["threads"] if t["cpu_seconds"] > 0][:5]
if top:
    print("threads   : " + ", ".join(
        "%s(tid %d)=%.3fs/min" % (t["name"], t["tid"], t["cpu_seconds_per_min"]) for t in top))
print("display   : refresh=%s Hz (app requested=%s) composition=%s" % (
    r["refresh_rate_hz"], r["display"]["app_requested_fps"], r["composition_mode"]))
print("battery   : charging=%s (start=%s, end=%s)" % (
    r["charging"], r["battery_state"]["charging_at_start"], r["battery_state"]["charging_at_end"]))
if not r["valid"]:
    print("RESULT: INVALID (%s)" % ", ".join(r["invalid_reasons"]))
else:
    print("RESULT: VALID")
for w in r["warnings"]:
    print("WARNING: %s" % w)
print("trace     : %s" % r["trace_file"])
PY

if ! python3 - "$RESULT_JSON" <<'PY'
import json, sys
with open(sys.argv[1], "r", encoding="utf-8") as f:
    r = json.load(f)
sys.exit(0 if r.get("valid") else 3)
PY
then
  echo "[power] WARNING: result is INVALID (charging or setup issue); see $RESULT_JSON" >&2
fi

echo "RESULT_JSON=$RESULT_JSON"
