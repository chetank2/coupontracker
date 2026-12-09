#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
ORACLE="${PROJECT_ROOT}/app/src/androidTest/assets/oracle/original_coupon_corpus.json"
SOURCE_ROOT="${PROJECT_ROOT}/Coupons "
ADB_BIN="${ANDROID_HOME:-/Users/C/Library/Android/sdk}/platform-tools/adb"
JAVA17_HOME="/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home"
TARGET_PACKAGE="com.example.coupontracker"
TARGET_ACTIVITY="com.example.coupontracker.ui.activity.MainActivity"
TARGET_AUTHORITY="${TARGET_PACKAGE}.fileprovider"
TARGET_FIXTURE_DIRECTORY="original-corpus-input"
EXPECTED_MODE="AUTHORITATIVE_REVIEW_ONLY"
EXPECTED_PIPELINE_VERSION="$(sed -nE 's/^const val CANDIDATE_PIPELINE_VERSION = "([^"]+)"/\1/p' \
  "${PROJECT_ROOT}/app/src/main/kotlin/com/example/coupontracker/domain/processing/CouponProcessingModels.kt")"
RUN_ROOT="$(mktemp -d /private/tmp/coupon-original-corpus-XXXXXXXX)"
CASE_LIST="${RUN_ROOT}/case-files.txt"
REPORT="${RUN_ROOT}/original-coupon-corpus-report.json"
RUN_STARTED_MS="$(( $(date +%s) * 1000 ))"

fail() {
  echo "ERROR: $*" >&2
  echo "Evidence retained at ${RUN_ROOT}" >&2
  exit 1
}

adb_cmd() {
  "${ADB_BIN}" "$@"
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

write_json_query() {
  local database="$1"
  local query="$2"
  local destination="$3"
  local rows
  rows="$(sqlite3 -json "${database}" "${query}")"
  printf '%s\n' "${rows:-[]}" > "${destination}"
}

sql_value() {
  sqlite3 -noheader "$1" "$2" | head -n 1
}

installed_apk_sha256() {
  local package_name="$1" destination="$2" installed_path
  installed_path="$(adb_cmd shell pm path "${package_name}" | tr -d '\r' | sed -n '1s/^package://p')"
  [ -n "${installed_path}" ] || fail "Installed APK path missing: ${package_name}"
  adb_cmd exec-out cat "${installed_path}" > "${destination}"
  shasum -a 256 "${destination}" | awk '{print $1}'
}

collect_case() {
  local case_dir="$1"
  local database="$2"
  local session_id="$3"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_sessions WHERE sessionId='${session_id}';" \
    "${case_dir}/session.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_candidates WHERE sessionId='${session_id}' ORDER BY candidateId;" \
    "${case_dir}/candidates.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_stage_events WHERE sessionId='${session_id}' ORDER BY startedAt,eventId;" \
    "${case_dir}/stage-events.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_stage_leases WHERE sessionId='${session_id}' ORDER BY layoutRevision,stage;" \
    "${case_dir}/stage-leases.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_processing_global_ocr_spans WHERE sessionId='${session_id}' ORDER BY layoutRevision,spanId;" \
    "${case_dir}/global-ocr.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_candidate_ocr_spans WHERE sessionId='${session_id}' ORDER BY candidateId,spanId;" \
    "${case_dir}/candidate-ocr.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_candidate_boundary_evidence WHERE sessionId='${session_id}' ORDER BY candidateId,evidenceId;" \
    "${case_dir}/boundary-evidence.json"
  write_json_query "${database}" \
    "SELECT * FROM coupon_candidate_field_evidence WHERE sessionId='${session_id}' ORDER BY candidateId,fieldType,evidenceId;" \
    "${case_dir}/field-evidence.json"
}

cd "${PROJECT_ROOT}"
[ -x "${ADB_BIN}" ] || fail "adb not found at ${ADB_BIN}"
[ -d "${JAVA17_HOME}" ] || fail "Java 17 not found at ${JAVA17_HOME}"
command -v jq >/dev/null || fail "jq is required"
command -v sqlite3 >/dev/null || fail "sqlite3 is required"
python3 scripts/check_original_coupon_corpus.py --oracle "${ORACLE}" --source-root "${SOURCE_ROOT}"

device_count="$(adb_cmd devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')"
[ "${device_count}" -eq 1 ] || fail "Expected exactly one authorized device"
[ "$(adb_cmd shell getprop ro.kernel.qemu | tr -d '\r')" != "1" ] || fail "Physical-device proof excludes emulators"

git branch --show-current > "${RUN_ROOT}/branch.txt"
git rev-parse HEAD > "${RUN_ROOT}/head.txt"
git status --short > "${RUN_ROOT}/pre-run-status.txt"
git diff --binary > "${RUN_ROOT}/pre-run.diff"
git diff --cached --binary > "${RUN_ROOT}/pre-run-staged.diff"
python3 scripts/corpus_acceptance_helpers.py capture-worktree \
  --repository "${PROJECT_ROOT}" --output "${RUN_ROOT}/worktree-before.json" \
  --patch-output "${RUN_ROOT}/tested-tree.patch"

export JAVA_HOME="${JAVA17_HOME}"
./gradlew :app:assembleDebug
MAIN_APK="$(find app/build/outputs/apk/debug -type f -name '*arm64-v8a-debug*.apk' -print | sort | tail -n 1)"
[ -f "${MAIN_APK}" ] || fail "arm64 debug APK not found"
shasum -a 256 "${MAIN_APK}" > "${RUN_ROOT}/apk-sha256.txt"
adb_cmd install -r "${MAIN_APK}"
adb_cmd shell dumpsys package "${TARGET_PACKAGE}" > "${RUN_ROOT}/installed-package.txt"
INSTALLED_VERSION_NAME="$(rg -m 1 'versionName=' "${RUN_ROOT}/installed-package.txt" | sed 's/.*versionName=//')"
INSTALLED_VERSION_CODE="$(rg -m 1 'versionCode=' "${RUN_ROOT}/installed-package.txt" | sed -E 's/.*versionCode=([0-9]+).*/\1/')"
INSTALLED_AT="$(rg -m 1 'lastUpdateTime=' "${RUN_ROOT}/installed-package.txt" | sed 's/.*lastUpdateTime=//')"
INSTALLED_MAIN_APK_SHA256="$(installed_apk_sha256 "${TARGET_PACKAGE}" "${RUN_ROOT}/installed-main.apk")"

adb_cmd shell input keyevent KEYCODE_WAKEUP
adb_cmd shell wm dismiss-keyguard
adb_cmd shell monkey -p "${TARGET_PACKAGE}" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 2
adb_cmd shell "run-as ${TARGET_PACKAGE} mkdir -p 'files/${TARGET_FIXTURE_DIRECTORY}'"

jq -r '.cases[] | [.file,.sha256] | @tsv' "${ORACLE}" > "${CASE_LIST}"
while IFS=$'\t' read -r file expected_hash; do
  actual_hash="$(shasum -a 256 "${SOURCE_ROOT}/${file}" | awk '{print $1}')"
  [ "${actual_hash}" = "${expected_hash}" ] || fail "Host SHA mismatch: ${file}"
  adb_cmd push "${SOURCE_ROOT}/${file}" "/data/local/tmp/${file}" >/dev/null
  adb_cmd shell "run-as ${TARGET_PACKAGE} cp '/data/local/tmp/${file}' 'files/${TARGET_FIXTURE_DIRECTORY}/${file}'"
  device_hash="$(adb_cmd shell "run-as ${TARGET_PACKAGE} sha256sum 'files/${TARGET_FIXTURE_DIRECTORY}/${file}'" | awk '{print $1}')"
  [ "${device_hash}" = "${expected_hash}" ] || fail "Device SHA mismatch: ${file}"
done < "${CASE_LIST}"

snapshot_database "${RUN_ROOT}/run-before-db"
RUN_BEFORE_DB="${RUN_ROOT}/run-before-db/coupon_database"
write_json_query "${RUN_BEFORE_DB}" "SELECT * FROM coupons ORDER BY id;" "${RUN_ROOT}/coupon-rows-before.json"
active_sessions="$(sql_value "${RUN_BEFORE_DB}" "SELECT count(*) FROM coupon_processing_sessions WHERE status IN ('ACCEPTED','PROPOSING','AWAITING_LAYOUT','EXTRACTING');")"
[ "${active_sessions}" -eq 0 ] || fail "Pre-existing active sessions: ${active_sessions}"

case_number=0
while IFS=$'\t' read -r file expected_hash; do
  case_number=$((case_number + 1))
  case_dir="${RUN_ROOT}/case-$(printf '%02d' "${case_number}")"
  mkdir -p "${case_dir}"
  snapshot_database "${case_dir}/before-db"
  before_db="${case_dir}/before-db/coupon_database"
  write_json_query "${before_db}" "SELECT * FROM coupons ORDER BY id;" "${case_dir}/coupon-rows-before.json"
  write_json_query "${before_db}" \
    "SELECT sessionId,sourceContentHash,pipelineVersion,effectiveMode,status,createdAt,updatedAt FROM coupon_processing_sessions WHERE sourceContentHash='${expected_hash}' AND pipelineVersion='${EXPECTED_PIPELINE_VERSION}' AND effectiveMode='${EXPECTED_MODE}' ORDER BY updatedAt DESC,createdAt DESC;" \
    "${case_dir}/matching-sessions-before.json"
  adb_cmd logcat -c

  mime="image/png"
  [[ "${file}" == *.jpg || "${file}" == *.jpeg ]] && mime="image/jpeg"
  fixture_uri="content://${TARGET_AUTHORITY}/files/${TARGET_FIXTURE_DIRECTORY}/${file}"
  upload_started_at="$(python3 -c 'import time; print(time.time_ns() // 1000000)')"
  launch_output="$(adb_cmd shell am start -W \
    -a android.intent.action.SEND -t "${mime}" \
    -n "${TARGET_PACKAGE}/${TARGET_ACTIVITY}" \
    --eu android.intent.extra.STREAM "${fixture_uri}" -f 0x10000001)"
  printf '%s\n' "${launch_output}" > "${case_dir}/dispatch.txt"
  echo "${launch_output}" | rg -q 'Status: ok' || fail "Production ACTION_SEND failed: ${file}"

  session_id=""
  session_reused="false"
  status=""
  deadline=$((SECONDS + 900))
  while [ "${SECONDS}" -lt "${deadline}" ]; do
    sleep 3
    snapshot_database "${case_dir}/poll-db"
    poll_db="${case_dir}/poll-db/coupon_database"
    if [ -z "${session_id}" ]; then
      correlation="$(python3 scripts/corpus_acceptance_helpers.py correlate-session \
        --before-db "${before_db}" --after-db "${poll_db}" \
        --content-hash "${expected_hash}" --pipeline "${EXPECTED_PIPELINE_VERSION}" \
        --mode "${EXPECTED_MODE}")"
      if [ -n "${correlation}" ]; then
        IFS=$'\t' read -r session_id session_reused <<< "${correlation}"
      fi
    fi
    if [ -n "${session_id}" ]; then
      status="$(sql_value "${poll_db}" "SELECT status FROM coupon_processing_sessions WHERE sessionId='${session_id}';")"
      active_candidates="$(sql_value "${poll_db}" "SELECT count(*) FROM coupon_processing_candidates WHERE sessionId='${session_id}' AND status IN ('PROPOSED','READY','SELECTED','EXTRACTING');")"
      if [[ "${status}" =~ ^(REVIEW_REQUIRED|COMPLETED|FAILED)$ ]] && [ "${active_candidates}" -eq 0 ]; then
        break
      fi
    fi
  done
  [ -n "${session_id}" ] || fail "No SHA-correlated session appeared: ${file}"
  [[ "${status}" =~ ^(REVIEW_REQUIRED|COMPLETED|FAILED)$ ]] || \
    fail "Session ${session_id} exceeded 900 seconds in ${status}"

  snapshot_database "${case_dir}/after-db"
  after_db="${case_dir}/after-db/coupon_database"
  write_json_query "${after_db}" "SELECT * FROM coupons ORDER BY id;" "${case_dir}/coupon-rows-after.json"
  collect_case "${case_dir}" "${after_db}" "${session_id}"
  jq -n --arg selectedSessionId "${session_id}" --arg reused "${session_reused}" \
    --argjson uploadStartedAt "${upload_started_at}" \
    --slurpfile matchingBefore "${case_dir}/matching-sessions-before.json" \
    --slurpfile session "${case_dir}/session.json" \
    --slurpfile events "${case_dir}/stage-events.json" \
    --slurpfile leases "${case_dir}/stage-leases.json" \
    '{selectedSessionId:$selectedSessionId,reused:($reused=="true"),
      layoutRevision:$session[0][0].layoutRevision,
      uploadStartedAt:$uploadStartedAt,matchingSessionsBefore:$matchingBefore[0],
      freshRuntimeEvidence:(if $reused!="true" then
        (($session[0][0].createdAt // 0) >= $uploadStartedAt)
      else any($events[0][]; .sessionId==$selectedSessionId and
        .layoutRevision==$session[0][0].layoutRevision and
        (.startedAt // 0)>=$uploadStartedAt) or
        any($leases[0][]; .sessionId==$selectedSessionId and
          .layoutRevision==$session[0][0].layoutRevision and
          ([.leaseStartedAt // 0,.updatedAt // 0]|max)>=$uploadStartedAt)
      end)}' > "${case_dir}/session-correlation.json"
  adb_cmd logcat -d -v threadtime > "${case_dir}/logcat.txt"
  adb_cmd exec-out screencap -p > "${case_dir}/terminal-ui.png"

  jq -n \
    --arg file "${file}" --arg sha "${expected_hash}" \
    --slurpfile session "${case_dir}/session.json" \
    --slurpfile candidates "${case_dir}/candidates.json" \
    --slurpfile events "${case_dir}/stage-events.json" \
    --slurpfile leases "${case_dir}/stage-leases.json" \
    --slurpfile globalOcr "${case_dir}/global-ocr.json" \
    --slurpfile candidateOcr "${case_dir}/candidate-ocr.json" \
    --slurpfile boundary "${case_dir}/boundary-evidence.json" \
    --slurpfile fields "${case_dir}/field-evidence.json" \
    --slurpfile correlation "${case_dir}/session-correlation.json" \
    --slurpfile couponsBefore "${case_dir}/coupon-rows-before.json" \
    --slurpfile couponsAfter "${case_dir}/coupon-rows-after.json" \
    '{file:$file,sourceSha256:$sha,session:$session[0][0],sessionCorrelation:$correlation[0],
      evidenceIdentity:{configuredMode:$session[0][0].configuredMode,
        effectiveMode:$session[0][0].effectiveMode,layoutRevision:$session[0][0].layoutRevision,
        requestKinds:[$events[0][] | select(.stage=="LAYOUT_FULL_IMAGE_GEMMA") |
          .inputArtifactIdentity] | unique,
        modelIdentities:[$events[0][] | select((.stage|startswith("GEMMA_")) and
          .engineIdentity!=null) | .engineIdentity] | unique},candidates:$candidates[0],
      stageEvents:$events[0],stageLeases:$leases[0],globalOcr:$globalOcr[0],
      candidateOcr:$candidateOcr[0],boundaryEvidence:$boundary[0],fieldEvidence:$fields[0],
      couponRowsBefore:$couponsBefore[0],couponRowsAfter:$couponsAfter[0]}' \
    > "${case_dir}/case-report.json"
done < "${CASE_LIST}"

snapshot_database "${RUN_ROOT}/run-after-db"
RUN_AFTER_DB="${RUN_ROOT}/run-after-db/coupon_database"
write_json_query "${RUN_AFTER_DB}" "SELECT * FROM coupons ORDER BY id;" "${RUN_ROOT}/coupon-rows-after.json"
python3 scripts/corpus_acceptance_helpers.py capture-worktree \
  --repository "${PROJECT_ROOT}" --output "${RUN_ROOT}/worktree-after.json"
[ "$(jq -r .testedTreeSha256 "${RUN_ROOT}/worktree-before.json")" = \
  "$(jq -r .testedTreeSha256 "${RUN_ROOT}/worktree-after.json")" ] || \
  fail "Worktree changed while APK/device evidence was collected"
jq -s '.' "${RUN_ROOT}"/case-*/case-report.json > "${RUN_ROOT}/cases.json"
jq -n \
  --arg runId "$(basename "${RUN_ROOT}")" \
  --arg branch "$(cat "${RUN_ROOT}/branch.txt")" \
  --arg head "$(cat "${RUN_ROOT}/head.txt")" \
  --arg serial "$(adb_cmd get-serialno | tr -d '\r')" \
  --arg model "$(adb_cmd shell getprop ro.product.model | tr -d '\r')" \
  --arg api "$(adb_cmd shell getprop ro.build.version.sdk | tr -d '\r')" \
  --arg expectedMode "${EXPECTED_MODE}" \
  --arg mainApk "${MAIN_APK}" \
  --arg mainApkSha256 "$(awk 'NR==1 {print $1}' "${RUN_ROOT}/apk-sha256.txt")" \
  --arg versionName "${INSTALLED_VERSION_NAME}" \
  --arg versionCode "${INSTALLED_VERSION_CODE}" \
  --arg installedAt "${INSTALLED_AT}" \
  --arg installedMainApkSha256 "${INSTALLED_MAIN_APK_SHA256}" \
  --arg installedPackageName "${TARGET_PACKAGE}" \
  --argjson startedAt "${RUN_STARTED_MS}" \
  --slurpfile worktree "${RUN_ROOT}/worktree-before.json" \
  --slurpfile before "${RUN_ROOT}/coupon-rows-before.json" \
  --slurpfile after "${RUN_ROOT}/coupon-rows-after.json" \
  --slurpfile cases "${RUN_ROOT}/cases.json" \
  '{schemaVersion:1,run:{id:$runId,startedAt:$startedAt,branch:$branch,head:$head,
    deviceSerial:$serial,deviceModel:$model,deviceApi:$api,expectedMode:$expectedMode,
    mainApk:$mainApk,mainApkSha256:$mainApkSha256,
    versionName:$versionName,versionCode:$versionCode,
    installedAt:$installedAt,installedMainApkSha256:$installedMainApkSha256,
    installedPackageName:$installedPackageName,testApkRequired:false,
    worktree:$worktree[0],apkBuiltFromTestedTreeSha256:$worktree[0].testedTreeSha256,
    releaseGradeRequired:true,modelRequired:true},couponRowsBefore:$before[0],
    couponRowsAfter:$after[0],cases:$cases[0]}' \
  > "${REPORT}"

python3 scripts/check_original_coupon_corpus.py \
  --oracle "${ORACLE}" --source-root "${SOURCE_ROOT}" --report "${REPORT}"
git status --short > "${RUN_ROOT}/post-run-status.txt"
diff -u "${RUN_ROOT}/pre-run-status.txt" "${RUN_ROOT}/post-run-status.txt" \
  > "${RUN_ROOT}/worktree-status-delta.txt" || true
git diff --check
echo "Original corpus acceptance passed: ${REPORT}"
