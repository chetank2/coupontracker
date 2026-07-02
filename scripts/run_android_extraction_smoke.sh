#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
REPORT_DEST="${PROJECT_ROOT}/build/extraction-eval/android_smoke_report.json"
REPORT_DEVICE="/sdcard/Android/data/com.example.coupontracker/files/extraction_smoke_report.json"
TEST_CLASS="com.example.coupontracker.extraction.ExtractionSmokeTest"
REPORT_CHUNK_PREFIX="EXTRACTION_SMOKE_REPORT_CHUNK"

if [ -z "${JAVA_HOME:-}" ] && [ -d "/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home" ]; then
  export JAVA_HOME="/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home"
fi

if ! command -v adb >/dev/null 2>&1; then
  echo "ERROR: adb is not available on PATH." >&2
  exit 1
fi

cd "$PROJECT_ROOT"
mkdir -p "$(dirname "$REPORT_DEST")"

./gradlew :app:connectedDebugAndroidTest \
  -Pandroid.testInstrumentationRunnerArguments.class="$TEST_CLASS"

if adb pull "$REPORT_DEVICE" "$REPORT_DEST"; then
  echo "Pulled Android extraction smoke report to $REPORT_DEST"
else
  LOGCAT_REPORT="$(find "${PROJECT_ROOT}/app/build/outputs/androidTest-results/connected" \
    -type f \
    -name "logcat-${TEST_CLASS}-*.txt" \
    -print0 2>/dev/null \
    | xargs -0 ls -t 2>/dev/null \
    | head -n 1 || true)"

  if [ -n "$LOGCAT_REPORT" ]; then
    if python3 - "$LOGCAT_REPORT" "$REPORT_DEST" "$REPORT_CHUNK_PREFIX" <<'PY'
import json
import re
import sys
from pathlib import Path

logcat_path = Path(sys.argv[1])
dest_path = Path(sys.argv[2])
prefix = re.escape(sys.argv[3])
pattern = re.compile(rf"{prefix} (\d+)/(\d+):(.*)$")
chunks = {}
expected_total = None

for line in logcat_path.read_text(encoding="utf-8", errors="replace").splitlines():
    match = pattern.search(line)
    if not match:
        continue
    index = int(match.group(1))
    total = int(match.group(2))
    expected_total = total
    chunks[index] = match.group(3)

if expected_total is None:
    raise SystemExit("report chunks not found in logcat")
missing = [index for index in range(1, expected_total + 1) if index not in chunks]
if missing:
    raise SystemExit(f"missing report chunk(s): {missing}")

report = json.loads("".join(chunks[index] for index in range(1, expected_total + 1)))
dest_path.parent.mkdir(parents=True, exist_ok=True)
dest_path.write_text(json.dumps(report, indent=2) + "\n", encoding="utf-8")
PY
    then
      echo "Recovered Android extraction smoke report from logcat to $REPORT_DEST"
    else
      echo "WARN: Connected smoke test passed, but report was not available at $REPORT_DEVICE and logcat recovery failed." >&2
    fi
  else
    echo "WARN: Connected smoke test passed, but report was not available at $REPORT_DEVICE and no logcat report was found." >&2
  fi
fi
