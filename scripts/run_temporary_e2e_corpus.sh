#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
ADB_BIN="${ANDROID_HOME:-/Users/C/Library/Android/sdk}/platform-tools/adb"
JAVA17_HOME="/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home"
TARGET_PACKAGE="com.example.coupontracker"
TEST_PACKAGE="com.example.coupontracker.test"
TEST_RECEIVER="com.example.coupontracker.extraction.TemporaryCorpusShareReceiver"
TEST_ACTION="com.example.coupontracker.test.TEMPORARY_CORPUS_SEND"
TEST_AUTHORITY="com.example.coupontracker.test.temporary-corpus-files"
TARGET_ACTIVITY="com.example.coupontracker.ui.activity.MainActivity"
TERMINAL_STATUSES="'REVIEW_REQUIRED','COMPLETED','FAILED'"
RUN_ROOT="$(mktemp -d /private/tmp/coupon-temporary-corpus-20260819-XXXXXX)"
SUMMARY_FILE="${RUN_ROOT}/first-loss.tsv"

FIXTURE_NAMES=("01_single_youtube.png" "02_multi_amazon.jpeg" "03_multi_dark.jpeg")
FIXTURE_PATHS=(
  "coupon-training/data_collection/raw_images/other/other_20250503_j7vwu58i.png"
  "coupon-training/web_ui/static/uploads/9280a622-e2e1-42f6-a298-74861c5b5337.jpeg"
  "coupon-training/web_ui/static/uploads/dd29f192-47a0-4c2a-91ff-3ebfe388a0db.jpeg"
)
FIXTURE_MANIFESTS=(
  "scripts/temporary_e2e_corpus_manifest.json"
  "scripts/temporary_e2e_corpus_manifest.json"
  "scripts/temporary_e2e_corpus_manifest.json"
)
FIXTURE_IDS=("single_youtube_card" "multi_amazon_grid" "multi_dark_reward_grid")
FIXTURE_HASHES=()
MIN_CANDIDATES=()
ORACLE_FAILURES=()

fail() {
  echo "ERROR: $*" >&2
  echo "Evidence retained at ${RUN_ROOT}" >&2
  exit 1
}

adb_cmd() {
  "${ADB_BIN}" "$@"
}

dump_ui() {
  local destination="$1"
  adb_cmd shell uiautomator dump /sdcard/temporary-corpus-window.xml >/dev/null
  adb_cmd exec-out cat /sdcard/temporary-corpus-window.xml > "${destination}"
}

tap_semantic() {
  local xml_file="$1"
  local selector="$2"
  local node bounds left top right bottom
  node="$(sed 's/></>\n</g' "${xml_file}" | rg -m 1 "${selector}" || true)"
  [ -n "${node}" ] || fail "Semantic UI node not found: ${selector}"
  bounds="$(echo "${node}" | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p')"
  read -r left top right bottom <<< "${bounds}"
  [ -n "${bottom:-}" ] || fail "Could not parse bounds for ${selector}"
  adb_cmd shell input tap "$(((left + right) / 2))" "$(((top + bottom) / 2))"
}

assert_target_foreground() {
  local focus
  focus="$(adb_cmd shell dumpsys window | rg -m 1 'mCurrentFocus=' || true)"
  echo "${focus}" | rg -q "${TARGET_PACKAGE}" || fail "External UI interruption: ${focus}"
}

prepare_target_ui() {
  local attempt focus
  adb_cmd shell input keyevent KEYCODE_WAKEUP
  adb_cmd shell wm dismiss-keyguard
  adb_cmd shell monkey -p "${TARGET_PACKAGE}" -c android.intent.category.LAUNCHER 1 >/dev/null
  for attempt in 1 2 3 4 5 6 7 8 9 10; do
    focus="$(adb_cmd shell dumpsys window | rg -m 1 'mCurrentFocus=' || true)"
    if echo "${focus}" | rg -q "${TARGET_PACKAGE}"; then
      return 0
    fi
    sleep 1
  done
  fail "Secure keyguard or external UI blocked CouponTracker foreground: ${focus}"
}

snapshot_database() {
  local destination="$1"
  mkdir -p "${destination}"
  adb_cmd exec-out run-as "${TARGET_PACKAGE}" cat databases/coupon_database \
    > "${destination}/coupon_database"
  if adb_cmd shell "run-as ${TARGET_PACKAGE} test -f databases/coupon_database-wal"; then
    adb_cmd exec-out run-as "${TARGET_PACKAGE}" cat databases/coupon_database-wal \
      > "${destination}/coupon_database-wal"
  fi
  if adb_cmd shell "run-as ${TARGET_PACKAGE} test -f databases/coupon_database-shm"; then
    adb_cmd exec-out run-as "${TARGET_PACKAGE}" cat databases/coupon_database-shm \
      > "${destination}/coupon_database-shm"
  fi
}

sql_value() {
  local database="$1"
  local query="$2"
  sqlite3 -noheader "${database}" "${query}" | head -n 1
}

write_json_query() {
  local database="$1"
  local query="$2"
  local destination="$3"
  local rows
  rows="$(sqlite3 -json "${database}" "${query}")"
  printf '%s\n' "${rows:-[]}" > "${destination}"
}

collect_session_evidence() {
  local case_dir="$1"
  local database="$2"
  local session_id="$3"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_sessions WHERE sessionId='${session_id}';" \
    "${case_dir}/session.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_intake_items WHERE sessionId='${session_id}';" \
    "${case_dir}/intake.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_candidates WHERE sessionId='${session_id}' ORDER BY candidateId;" \
    "${case_dir}/candidates.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_stage_events WHERE sessionId='${session_id}' ORDER BY startedAt;" \
    "${case_dir}/stage-events.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_global_ocr_spans WHERE sessionId='${session_id}' ORDER BY spanId;" \
    "${case_dir}/global-ocr.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_candidate_ocr_spans WHERE sessionId='${session_id}' ORDER BY candidateId, spanId;" \
    "${case_dir}/candidate-ocr.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_candidate_boundary_evidence WHERE sessionId='${session_id}' ORDER BY candidateId, evidenceId;" \
    "${case_dir}/boundary-evidence.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_candidate_field_evidence WHERE sessionId='${session_id}' ORDER BY candidateId, fieldType, evidenceId;" \
    "${case_dir}/field-evidence.json"
  write_json_query "${database}" \
    "SELECT c.* FROM coupons c JOIN coupon_processing_candidates pc ON pc.selectedCouponId=c.id WHERE pc.sessionId='${session_id}';" \
    "${case_dir}/linked-coupons.json"
}

assert_case_oracle() {
  local case_dir="$1"
  local manifest="$2"
  local fixture_id="$3"
  local status="$4"
  local coupon_delta="$5"
  jq --arg id "${fixture_id}" '.fixtures[] | select(.id == $id)' "${manifest}" \
    > "${case_dir}/expected-oracle.json"
  jq -n \
    --slurpfile fixture "${case_dir}/expected-oracle.json" \
    --slurpfile candidates "${case_dir}/candidates.json" \
    --slurpfile evidence "${case_dir}/field-evidence.json" \
    --arg terminalStatus "${status}" \
    --argjson couponDelta "${coupon_delta}" '
      def area($b):
        ([0, ($b.right - $b.left)] | max) * ([0, ($b.bottom - $b.top)] | max);
      def iou($a; $b):
        ({
          left: ([$a.left, $b.left] | max),
          top: ([$a.top, $b.top] | max),
          right: ([$a.right, $b.right] | min),
          bottom: ([$a.bottom, $b.bottom] | min)
        }) as $intersection |
        (area($intersection)) as $intersectionArea |
        ($intersectionArea / ((area($a) + area($b) - $intersectionArea) | if . <= 0 then 1 else . end));
      def actualBounds($candidate): {
        left: $candidate.normalizedLeft,
        top: $candidate.normalizedTop,
        right: $candidate.normalizedRight,
        bottom: $candidate.normalizedBottom
      };
      $fixture[0] as $expected |
      $candidates[0] as $allCandidates |
      $evidence[0] as $allEvidence |
      [$allCandidates[] | select(.regionType != "FULL_IMAGE_SENTINEL")] as $actual |
      [$expected.expectedSurfaces[] as $surface |
        [$actual[] | select(
          .regionType == $surface.regionType and
          .completeness == $surface.completeness and
          (iou(actualBounds(.); $surface.bounds) >= $surface.minimumIoU)
        )] as $matches |
        {
          expected: $surface,
          matchedCandidateIds: [$matches[].candidateId],
          matched: ($matches | length > 0),
          cropSatisfied: (
            ($expected.requireCrop | not) or
            ([$matches[] | select(.cropArtifactUri != null and .cropArtifactUri != "")] | length > 0)
          ),
          evidenceSatisfied: (
            ($expected.requireCandidateEvidence | not) or
            ([$matches[].candidateId] as $ids |
              [$allEvidence[] | select(.candidateId as $candidateId | $ids | index($candidateId))] |
              length > 0)
          )
        }
      ] as $surfaceResults |
      [$actual[] as $candidate |
        select(
          $candidate.completeness == "COMPLETE" and
          ($candidate.regionType == "CARD" or $candidate.regionType == "MODAL") and
          $candidate.boundaryValidated == 1 and
          ([$expected.expectedSurfaces[] | select(
            .regionType == $candidate.regionType and
            .completeness == $candidate.completeness and
            (iou(actualBounds($candidate); .bounds) >= .minimumIoU)
          )] | length == 0)
        ) |
        $candidate.candidateId
      ] as $unsafeUnexpectedComplete |
      {
        fixtureId: $expected.id,
        topology: $expected.topology,
        expectedOutcome: $expected.expectedOutcome,
        actualOutcome: $terminalStatus,
        couponDelta: $couponDelta,
        allowCouponCommit: $expected.allowCouponCommit,
        surfaceResults: $surfaceResults,
        unsafeUnexpectedCompleteCandidateIds: $unsafeUnexpectedComplete,
        passed: (
          ($terminalStatus == $expected.expectedOutcome) and
          ($expected.allowCouponCommit or $couponDelta == 0) and
          ([$surfaceResults[] | select((.matched and .cropSatisfied and .evidenceSatisfied) | not)] | length == 0) and
          ($unsafeUnexpectedComplete | length == 0)
        )
      }
    ' > "${case_dir}/oracle-result.json"
  jq -e '.passed == true' "${case_dir}/oracle-result.json" >/dev/null
}

classify_first_loss() {
  local database="$1"
  local session_id="$2"
  local expected_min="$3"
  local global_ocr candidate_count ownership_count crop_count field_count gate inference status
  global_ocr="$(sql_value "${database}" "SELECT count(*) FROM coupon_processing_global_ocr_spans WHERE sessionId='${session_id}';")"
  candidate_count="$(sql_value "${database}" "SELECT count(*) FROM coupon_processing_candidates WHERE sessionId='${session_id}' AND regionType<>'FULL_IMAGE_SENTINEL';")"
  ownership_count="$(sql_value "${database}" "SELECT count(*) FROM coupon_processing_candidates WHERE sessionId='${session_id}' AND completeness='COMPLETE' AND boundaryValidated=1 AND ownershipAmbiguous=0;")"
  crop_count="$(sql_value "${database}" "SELECT count(*) FROM coupon_processing_candidates WHERE sessionId='${session_id}' AND cropArtifactUri IS NOT NULL AND cropArtifactUri<>'';")"
  field_count="$(sql_value "${database}" "SELECT count(*) FROM coupon_candidate_field_evidence WHERE sessionId='${session_id}';")"
  gate="$(sql_value "${database}" "SELECT outcome FROM coupon_processing_stage_events WHERE sessionId='${session_id}' AND stage='GEMMA_LAYOUT_GATE' ORDER BY startedAt DESC LIMIT 1;")"
  inference="$(sql_value "${database}" "SELECT outcome FROM coupon_processing_stage_events WHERE sessionId='${session_id}' AND stage='GEMMA_LAYOUT_DIAGNOSTIC' ORDER BY startedAt DESC LIMIT 1;")"
  status="$(sql_value "${database}" "SELECT status FROM coupon_processing_sessions WHERE sessionId='${session_id}';")"

  if [ "${global_ocr}" -eq 0 ]; then
    echo "GLOBAL_OCR:no bounded OCR spans"
  elif [ "${candidate_count}" -lt "${expected_min}" ]; then
    echo "GEOMETRY:candidate count ${candidate_count} below structural minimum ${expected_min}"
  elif [ "${ownership_count}" -eq 0 ]; then
    echo "OWNERSHIP:no complete boundary-validated unambiguous candidate"
  elif [ -z "${gate}" ]; then
    echo "GEMMA_GATE:missing typed gate event"
  elif [ "${gate}" = "ALLOWED" ] && [ "${inference}" != "SUCCESS_WITH_RESULT" ]; then
    echo "GEMMA_LAYOUT:gate allowed but inference outcome ${inference:-missing}"
  elif [ "${crop_count}" -eq 0 ]; then
    echo "CROP:no candidate crop artifact"
  elif [ "${field_count}" -eq 0 ]; then
    echo "FIELD_EVIDENCE:no candidate-scoped field evidence"
  else
    echo "TERMINAL:${status}"
  fi
}

cd "${PROJECT_ROOT}"
printf 'fixture\tsha256\tsessionId\tstatus\tfirstLoss\tcouponDelta\n' > "${SUMMARY_FILE}"
git status --short > "${RUN_ROOT}/pre-run-status.txt"
git diff --stat > "${RUN_ROOT}/pre-run-diff-stat.txt"
mkdir -p "${RUN_ROOT}/harness-source"
for source in \
  scripts/run_temporary_e2e_corpus.sh \
  scripts/temporary_e2e_corpus_manifest.json \
  app/src/androidTest/java/com/example/coupontracker/extraction/TemporaryCorpusFixtureContract.java \
  app/src/androidTest/java/com/example/coupontracker/extraction/TemporaryCorpusFileProvider.java \
  app/src/androidTest/java/com/example/coupontracker/extraction/TemporaryCorpusShareReceiver.java \
  app/src/androidTest/java/com/example/coupontracker/extraction/TemporaryCorpusUiFeederTest.kt; do
  cp "${source}" "${RUN_ROOT}/harness-source/$(basename "${source}")"
  shasum -a 256 "${source}" >> "${RUN_ROOT}/harness-source-sha256.txt"
done

[ -x "${ADB_BIN}" ] || fail "adb not found at ${ADB_BIN}"
[ -d "${JAVA17_HOME}" ] || fail "Java 17 not found at ${JAVA17_HOME}"
device_count="$(adb_cmd devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')"
[ "${device_count}" -eq 1 ] || fail "Expected exactly one authorized device"
[ "$(adb_cmd shell getprop ro.kernel.qemu | tr -d '\r')" != "1" ] || fail "Emulators are excluded"

for index in "${!FIXTURE_NAMES[@]}"; do
  manifest="${FIXTURE_MANIFESTS[$index]}"
  fixture_id="${FIXTURE_IDS[$index]}"
  annotated_hash="$(jq -r --arg id "${fixture_id}" '.fixtures[] | select(.id == $id) | .sha256' "${manifest}")"
  annotated_min="$(jq -r --arg id "${fixture_id}" '.fixtures[] | select(.id == $id) | .minimumCandidateCount' "${manifest}")"
  [ -n "${annotated_hash}" ] && [ "${annotated_hash}" != "null" ] || \
    fail "Missing manifest hash for ${fixture_id}"
  [ "${annotated_min}" -ge 1 ] || fail "Missing candidate annotation for ${fixture_id}"
  FIXTURE_HASHES[$index]="${annotated_hash}"
  MIN_CANDIDATES[$index]="${annotated_min}"
  actual_hash="$(shasum -a 256 "${FIXTURE_PATHS[$index]}" | awk '{print $1}')"
  [ "${actual_hash}" = "${FIXTURE_HASHES[$index]}" ] || \
    fail "Repo fixture hash mismatch: ${FIXTURE_PATHS[$index]}"
done

export JAVA_HOME="${JAVA17_HOME}"
./gradlew :app:assembleDebug :app:assembleDebugAndroidTest

MAIN_APK="$(ls -t app/build/outputs/apk/debug/*arm64-v8a-debug*.apk 2>/dev/null | head -n 1)"
TEST_APK="$(ls -t app/build/outputs/apk/androidTest/debug/*.apk 2>/dev/null | head -n 1)"
[ -f "${MAIN_APK}" ] || fail "Debug arm64 APK not found"
[ -f "${TEST_APK}" ] || fail "Debug androidTest APK not found"
shasum -a 256 "${MAIN_APK}" "${TEST_APK}" > "${RUN_ROOT}/apk-sha256.txt"
adb_cmd install -r "${MAIN_APK}"
adb_cmd install -r -t "${TEST_APK}"

adb_cmd shell "run-as ${TEST_PACKAGE} mkdir -p files/temporary-corpus-input"
for index in "${!FIXTURE_NAMES[@]}"; do
  name="${FIXTURE_NAMES[$index]}"
  adb_cmd push "${FIXTURE_PATHS[$index]}" "/data/local/tmp/${name}" >/dev/null
  adb_cmd shell "run-as ${TEST_PACKAGE} cp /data/local/tmp/${name} files/temporary-corpus-input/${name}"
  device_hash="$(adb_cmd shell "run-as ${TEST_PACKAGE} sha256sum files/temporary-corpus-input/${name}" | awk '{print $1}')"
  [ "${device_hash}" = "${FIXTURE_HASHES[$index]}" ] || fail "Device fixture hash mismatch: ${name}"
done

prepare_target_ui
sleep 1
dump_ui "${RUN_ROOT}/home.xml"
tap_semantic "${RUN_ROOT}/home.xml" 'content-desc="Settings"'
sleep 2
dump_ui "${RUN_ROOT}/settings.xml"
rg -q 'text="Ready — verification enabled"' "${RUN_ROOT}/settings.xml" || \
  fail "Gemma is not READY_ENABLED"
rg -q 'text="enabled by user"' "${RUN_ROOT}/settings.xml" || \
  fail "Gemma enablement reason is not visible"
adb_cmd shell input keyevent KEYCODE_BACK
sleep 1
assert_target_foreground

snapshot_database "${RUN_ROOT}/initial-db"
INITIAL_DB="${RUN_ROOT}/initial-db/coupon_database"
active_sessions="$(sql_value "${INITIAL_DB}" "SELECT count(*) FROM coupon_processing_sessions WHERE status IN ('ACCEPTED','PROPOSING','AWAITING_LAYOUT','EXTRACTING');")"
[ "${active_sessions}" -eq 0 ] || fail "Pre-existing non-terminal sessions: ${active_sessions}"

for index in "${!FIXTURE_NAMES[@]}"; do
  name="${FIXTURE_NAMES[$index]}"
  hash="${FIXTURE_HASHES[$index]}"
  expected_min="${MIN_CANDIDATES[$index]}"
  case_dir="${RUN_ROOT}/${name%.png}"
  mkdir -p "${case_dir}"
  runner_output="$(adb_cmd shell am instrument -w -r \
    -e class com.example.coupontracker.extraction.TemporaryCorpusUiFeederTest \
    -e temporaryCorpusFixture "${name}" \
    -e temporaryCorpusSha256 "${hash}" \
    "${TEST_PACKAGE}/com.example.coupontracker.HiltTestRunner")"
  printf '%s\n' "${runner_output}" > "${case_dir}/instrumentation-runner.txt"
  echo "${runner_output}" | rg -q 'OK \(1 test\)' || \
    fail "Instrumentation feeder verification failed for ${name}"
  snapshot_database "${case_dir}/before-db"
  before_db="${case_dir}/before-db/coupon_database"
  baseline_created="$(sql_value "${before_db}" "SELECT coalesce(max(createdAt),0) FROM coupon_processing_sessions;")"
  coupons_before="$(sql_value "${before_db}" "SELECT count(*) FROM coupons;")"
  adb_cmd logcat -c

  broadcast_output="$(adb_cmd shell am broadcast \
    -a "${TEST_ACTION}" \
    -n "${TEST_PACKAGE}/${TEST_RECEIVER}" \
    --es fixture "${name}" \
    --es sha256 "${hash}")"
  echo "${broadcast_output}" > "${case_dir}/dispatch.txt"
  echo "${broadcast_output}" | rg -q 'result=-1' || fail "Test feeder grant failed for ${name}"
  fixture_uri="content://${TEST_AUTHORITY}/${name}"
  launch_output="$(adb_cmd shell am start -W \
    -a android.intent.action.SEND \
    -t image/png \
    -n "${TARGET_PACKAGE}/${TARGET_ACTIVITY}" \
    --eu android.intent.extra.STREAM "${fixture_uri}" \
    -f 0x10000001)"
  echo "${launch_output}" >> "${case_dir}/dispatch.txt"
  echo "${launch_output}" | rg -q 'Status: ok' || fail "Production ACTION_SEND failed for ${name}"

  session_id=""
  status=""
  deadline=$((SECONDS + 360))
  while [ "${SECONDS}" -lt "${deadline}" ]; do
    sleep 5
    assert_target_foreground
    snapshot_database "${case_dir}/poll-db"
    poll_db="${case_dir}/poll-db/coupon_database"
    if [ -z "${session_id}" ]; then
      session_id="$(sql_value "${poll_db}" "SELECT sessionId FROM coupon_processing_sessions WHERE sourceContentHash='${hash}' AND createdAt>${baseline_created} ORDER BY createdAt DESC LIMIT 1;")"
    fi
    if [ -n "${session_id}" ]; then
      status="$(sql_value "${poll_db}" "SELECT status FROM coupon_processing_sessions WHERE sessionId='${session_id}';")"
      active_candidates="$(sql_value "${poll_db}" "SELECT count(*) FROM coupon_processing_candidates WHERE sessionId='${session_id}' AND status IN ('PROPOSED','READY','SELECTED','EXTRACTING');")"
      if [[ "${status}" =~ ^(REVIEW_REQUIRED|COMPLETED|FAILED)$ ]] && [ "${active_candidates}" -eq 0 ]; then
        break
      fi
    fi
  done

  [ -n "${session_id}" ] || fail "No hash-correlated session appeared for ${name}"
  [[ "${status}" =~ ^(REVIEW_REQUIRED|COMPLETED|FAILED)$ ]] || \
    fail "Session ${session_id} exceeded 360 seconds in status ${status}"

  snapshot_database "${case_dir}/terminal-db"
  terminal_db="${case_dir}/terminal-db/coupon_database"
  coupons_after="$(sql_value "${terminal_db}" "SELECT count(*) FROM coupons;")"
  coupon_delta=$((coupons_after - coupons_before))
  first_loss="$(classify_first_loss "${terminal_db}" "${session_id}" "${expected_min}")"
  collect_session_evidence "${case_dir}" "${terminal_db}" "${session_id}"
  adb_cmd logcat -d -v threadtime > "${case_dir}/logcat.txt"
  adb_cmd exec-out screencap -p > "${case_dir}/terminal-ui.png"
  dump_ui "${case_dir}/terminal-ui.xml"
  adb_cmd shell dumpsys jobscheduler "${TARGET_PACKAGE}" > "${case_dir}/jobscheduler.txt"
  if ! assert_case_oracle \
    "${case_dir}" "${FIXTURE_MANIFESTS[$index]}" "${FIXTURE_IDS[$index]}" \
    "${status}" "${coupon_delta}"; then
    ORACLE_FAILURES+=("${FIXTURE_IDS[$index]}")
  fi
  printf '%s\t%s\t%s\t%s\t%s\t%s\n' \
    "${name}" "${hash}" "${session_id}" "${status}" "${first_loss}" "${coupon_delta}" \
    >> "${SUMMARY_FILE}"
done

git status --short > "${RUN_ROOT}/post-run-status.txt"
diff -u "${RUN_ROOT}/pre-run-status.txt" "${RUN_ROOT}/post-run-status.txt" \
  > "${RUN_ROOT}/worktree-status-delta.txt" || true
git diff --check
[ "${#ORACLE_FAILURES[@]}" -eq 0 ] || \
  fail "Manifest oracle failures: ${ORACLE_FAILURES[*]}"
echo "Temporary corpus baseline complete: ${RUN_ROOT}"
column -t -s $'\t' "${SUMMARY_FILE}"
