#!/usr/bin/env bash
# 消費電力計測用の benchmark APK をビルドし、XIG05 にインストールして
# ベースラインプロファイル付きで AOT コンパイルする。
#
# 使い方:
#   scripts/power/install_benchmark.sh --serial <adb serial>
#   POWER_SERIAL=<adb serial> scripts/power/install_benchmark.sh
#
# benchmark ビルドは release と同じ最適化 (R8 / shrinkResources / デバッグ不可) を
# かけ、デバッグ署名と計測用の OverlayDebugActivity (擬似コメント)・profileable を
# 含む。実機は XIG05 のみを対象にする。
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/../.." && pwd)"
ADB_BIN="${ADB:-adb}"
PKG="io.github.zaochuan5854.twitchoverlay"
XIG05_SERIAL_ID="24d12b4c"
APK="$REPO_ROOT/app/build/outputs/apk/benchmark/app-benchmark.apk"

usage() {
  cat <<'EOF'
Usage: install_benchmark.sh [--serial <adb serial>]
Build :app:assembleBenchmark, install it on XIG05, install the Baseline Profile
from the APK, and run `cmd package compile -m speed-profile -f` so measurements
start from a profile-compiled steady state.

Options:
  --serial <serial>   XIG05 の adb シリアル (24d12b4c を含むもののみ)
  -h, --help          このヘルプ
Environment:
  POWER_SERIAL        --serial の代わりに指定する XIG05 の adb シリアル (必須)
EOF
}

SERIAL_ARG="${POWER_SERIAL:-}"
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
    -*)
      echo "error: unknown option: $1" >&2
      usage >&2
      exit 2
      ;;
    *)
      if [ -n "$SERIAL_ARG" ]; then
        echo "error: unexpected argument: $1" >&2
        usage >&2
        exit 2
      fi
      SERIAL_ARG="$1"
      shift
      ;;
  esac
done

if [ -z "$SERIAL_ARG" ]; then
  echo "error: adb serial is required (pass --serial <serial> or set POWER_SERIAL)" >&2
  usage >&2
  exit 2
fi

case "$SERIAL_ARG" in
  *"$XIG05_SERIAL_ID"*) ;;
  *)
    echo "error: refusing non-XIG05 serial '$SERIAL_ARG' (must contain $XIG05_SERIAL_ID)" >&2
    exit 1
    ;;
esac

if ! "$ADB_BIN" -s "$SERIAL_ARG" get-state >/dev/null 2>&1; then
  echo "error: adb device is not ready: $SERIAL_ARG" >&2
  exit 1
fi

DEVICE_MODEL="$("$ADB_BIN" -s "$SERIAL_ARG" shell getprop ro.product.model 2>/dev/null | tr -d '\r\n ')"
if [ "$DEVICE_MODEL" != "XIG05" ]; then
  echo "error: refusing to install on non-XIG05 device (model='$DEVICE_MODEL', serial='$SERIAL_ARG')" >&2
  exit 1
fi

if [ -z "${JAVA_HOME:-}" ] && [ -x /home/user/android-sdk/android-studio/jbr/bin/java ]; then
  export JAVA_HOME=/home/user/android-sdk/android-studio/jbr
fi
if [ -z "${ANDROID_HOME:-}" ] && [ -d /home/user/Android/Sdk ]; then
  export ANDROID_HOME=/home/user/Android/Sdk
  export ANDROID_SDK_ROOT="$ANDROID_HOME"
fi

echo "[benchmark] building :app:assembleBenchmark ..." >&2
(cd "$REPO_ROOT" && ./gradlew :app:assembleBenchmark)

if [ ! -f "$APK" ]; then
  echo "error: benchmark APK not found: $APK" >&2
  exit 1
fi

echo "[benchmark] installing $APK on $SERIAL_ARG ($DEVICE_MODEL) ..." >&2
"$ADB_BIN" -s "$SERIAL_ARG" install -r "$APK"

# APK 埋め込みの baseline.prof は、初回起動時の ProfileInstaller またはこの broadcast で
# 端末のプロファイルディレクトリにコピーされる。compile より先に適用しておく。
echo "[benchmark] installing baseline profile into $PKG ..." >&2
PROFILE_OUT="$("$ADB_BIN" -s "$SERIAL_ARG" shell am broadcast \
  -a androidx.profileinstaller.action.INSTALL_PROFILE \
  "$PKG/androidx.profileinstaller.ProfileInstallReceiver" 2>&1 | tr -d '\r' || true)"
printf '%s\n' "$PROFILE_OUT"

echo "[benchmark] compiling $PKG with speed-profile ..." >&2
set +e
COMPILE_OUT="$("$ADB_BIN" -s "$SERIAL_ARG" shell cmd package compile -m speed-profile -f "$PKG" 2>&1)"
COMPILE_RC=$?
set -e
COMPILE_OUT="$(printf '%s' "$COMPILE_OUT" | tr -d '\r')"
printf '%s\n' "$COMPILE_OUT"
if [ "$COMPILE_RC" -ne 0 ] || printf '%s' "$COMPILE_OUT" | grep -qiE '(^|[^a-z])(error|failure|failed)([^a-z]|$)'; then
  echo "error: speed-profile compilation failed for $PKG (exit $COMPILE_RC)" >&2
  exit 1
fi

echo "[benchmark] installed $PKG from $APK"
echo "[benchmark] dexopt status:"
"$ADB_BIN" -s "$SERIAL_ARG" shell dumpsys package dexopt 2>/dev/null \
  | tr -d '\r' \
  | awk -v pkg="[$PKG]" '
      {
        stripped = $0
        sub(/^[ \t]+/, "", stripped)
        if (stripped == pkg) { show = 1; print; next }
        if (show && /^  \[/) { exit }
        if (show) { print }
      }
    ' || true
