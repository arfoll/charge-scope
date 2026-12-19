#!/usr/bin/env bash
set -euo pipefail

# Build the debug APK in GitHub Actions (or reuse the latest published build)
# and install it on the USB-connected Android device.
#
# Usage:
#   scripts/install-latest.sh           # install the latest published CI APK
#   scripts/install-latest.sh --build   # trigger a fresh CI build, wait, then install

REPO="${GH_REPO:-arfoll/charge-scope}"
WORKFLOW="android.yml"
BRANCH="main"
RELEASE_TAG="ci-latest"
ASSET="charge-scope-latest.apk"
BUILD=0

for arg in "$@"; do
  case "$arg" in
    --build) BUILD=1 ;;
    -h|--help)
      sed -n '2,10p' "$0" | sed 's/^# \{0,1\}//'
      exit 0
      ;;
    *)
      echo "Unknown option: $arg" >&2
      exit 2
      ;;
  esac
done

find_adb() {
  if command -v adb >/dev/null 2>&1; then
    command -v adb
    return
  fi
  for candidate in \
    "${ANDROID_HOME:-}/platform-tools/adb" \
    "${ANDROID_SDK_ROOT:-}/platform-tools/adb" \
    "$HOME/Android/Sdk/platform-tools/adb"; do
    if [ -n "$candidate" ] && [ -x "$candidate" ]; then
      echo "$candidate"
      return
    fi
  done
  echo "error: adb not found. Set ANDROID_HOME or add platform-tools to PATH." >&2
  exit 1
}

ADB="$(find_adb)"

if ! command -v gh >/dev/null 2>&1; then
  echo "error: gh CLI not found." >&2
  exit 1
fi

mapfile -t DEVICES < <("$ADB" devices | awk 'NR > 1 && $2 == "device" { print $1 }')
if [ "${#DEVICES[@]}" -eq 0 ]; then
  echo "error: no authorized Android device connected (check 'adb devices')." >&2
  exit 1
fi
if [ -n "${ANDROID_SERIAL:-}" ]; then
  SERIAL="$ANDROID_SERIAL"
elif [ "${#DEVICES[@]}" -eq 1 ]; then
  SERIAL="${DEVICES[0]}"
else
  echo "error: multiple devices connected (${DEVICES[*]}); set ANDROID_SERIAL." >&2
  exit 1
fi

if [ "$BUILD" -eq 1 ]; then
  echo "Triggering $WORKFLOW on $REPO@$BRANCH..."
  BEFORE="$(gh run list --repo "$REPO" --workflow "$WORKFLOW" --branch "$BRANCH" --limit 1 --json databaseId --jq '.[0].databaseId // 0')"
  gh workflow run "$WORKFLOW" --repo "$REPO" --ref "$BRANCH"
  RUN_ID=""
  for _ in $(seq 1 30); do
    RUN_ID="$(gh run list --repo "$REPO" --workflow "$WORKFLOW" --branch "$BRANCH" --event workflow_dispatch --limit 1 --json databaseId --jq '.[0].databaseId // 0')"
    if [ -n "$RUN_ID" ] && [ "$RUN_ID" != "0" ] && [ "$RUN_ID" != "$BEFORE" ]; then
      break
    fi
    sleep 2
  done
  if [ -z "$RUN_ID" ] || [ "$RUN_ID" = "0" ] || [ "$RUN_ID" = "$BEFORE" ]; then
    echo "error: could not find the triggered workflow run." >&2
    exit 1
  fi
  echo "Waiting for workflow run $RUN_ID..."
  gh run watch "$RUN_ID" --repo "$REPO" --exit-status >/dev/null
fi

TMP_DIR="$(mktemp -d)"
trap 'rm -rf "$TMP_DIR"' EXIT

echo "Downloading latest APK from release '$RELEASE_TAG'..."
gh release download "$RELEASE_TAG" --repo "$REPO" --pattern "$ASSET" --dir "$TMP_DIR" --clobber

APK="$TMP_DIR/$ASSET"
if [ ! -f "$APK" ]; then
  echo "error: downloaded APK not found." >&2
  exit 1
fi

echo "Installing on $SERIAL..."
"$ADB" -s "$SERIAL" install -r "$APK"
"$ADB" -s "$SERIAL" shell am force-stop dev.chargescope.app
"$ADB" -s "$SERIAL" shell monkey -p dev.chargescope.app -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1 || true
echo "Installed and launched Charge Scope on $SERIAL."
