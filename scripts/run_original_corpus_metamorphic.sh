#!/usr/bin/env bash
set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_ROOT="$(cd "${SCRIPT_DIR}/.." && pwd)"
SOURCE_ROOT="${PROJECT_ROOT}/Coupons "
ADB_BIN="${ANDROID_HOME:-/Users/C/Library/Android/sdk}/platform-tools/adb"
JAVA17_HOME="/Library/Java/JavaVirtualMachines/temurin-17.jdk/Contents/Home"
TARGET_PACKAGE="com.example.coupontracker"
TEST_PACKAGE="com.example.coupontracker.test"
TARGET_ACTIVITY="com.example.coupontracker.ui.activity.MainActivity"
TEST_RECEIVER="com.example.coupontracker.extraction.TemporaryCorpusShareReceiver"
TEST_ACTION="com.example.coupontracker.test.TEMPORARY_CORPUS_SEND"
TEST_AUTHORITY="com.example.coupontracker.test.temporary-corpus-files"
EXPECTED_MODE="AUTHORITATIVE_REVIEW_ONLY"
EXPECTED_PIPELINE_VERSION="$(sed -nE 's/^const val CANDIDATE_PIPELINE_VERSION = "([^"]+)"/\1/p' \
  "${PROJECT_ROOT}/app/src/main/kotlin/com/example/coupontracker/domain/processing/CouponProcessingModels.kt")"
CASE_TIMEOUT_SECONDS="${CASE_TIMEOUT_SECONDS:-420}"
RUN_ROOT="$(mktemp -d /private/tmp/coupon-metamorphic-device-XXXXXXXX)"
DERIVATIVE_ROOT="${RUN_ROOT}/generated"
MANIFEST="${DERIVATIVE_ROOT}/device-manifest.json"
REPORT="${RUN_ROOT}/metamorphic-device-report.json"
ORIGINAL_ROWS="${RUN_ROOT}/original-rows.jsonl"
DERIVATIVE_ROWS="${RUN_ROOT}/derivative-rows.jsonl"
RUN_STARTED_MS="$(( $(date +%s) * 1000 ))"

fail() {
  echo "ERROR: $*" >&2
  echo "Evidence retained at ${RUN_ROOT}" >&2
  exit 1
}

adb_cmd() { "${ADB_BIN}" "$@"; }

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

sql_value() { sqlite3 -noheader "$1" "$2" | head -n 1; }

installed_apk_sha256() {
  local package_name="$1" destination="$2" installed_path
  installed_path="$(adb_cmd shell pm path "${package_name}" | tr -d '\r' | sed -n '1s/^package://p')"
  [ -n "${installed_path}" ] || fail "Installed APK path missing: ${package_name}"
  adb_cmd exec-out cat "${installed_path}" > "${destination}"
  shasum -a 256 "${destination}" | awk '{print $1}'
}

write_json_query() {
  local database="$1" query="$2" destination="$3" rows
  rows="$(sqlite3 -json "${database}" "${query}")"
  printf '%s\n' "${rows:-[]}" > "${destination}"
}

collect_case() {
  local kind="$1" id="$2" catalog="$3" transform="$4" hash="$5"
  local case_dir="$6" database="$7" session_id="$8" coupon_delta="$9"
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
  write_json_query "${database}" \
    "SELECT c.* FROM coupons c JOIN coupon_processing_candidates pc ON pc.selectedCouponId=c.id WHERE pc.sessionId='${session_id}';" \
    "${case_dir}/linked-coupons.json"
  jq -cn \
    --arg kind "${kind}" --arg id "${id}" --argjson catalog "${catalog}" \
    --arg transform "${transform}" --arg sourceSha256 "${hash}" \
    --argjson couponDelta "${coupon_delta}" \
    --slurpfile session "${case_dir}/session.json" \
    --slurpfile candidates "${case_dir}/candidates.json" \
    --slurpfile events "${case_dir}/stage-events.json" \
    --slurpfile leases "${case_dir}/stage-leases.json" \
    --slurpfile globalOcr "${case_dir}/global-ocr.json" \
    --slurpfile candidateOcr "${case_dir}/candidate-ocr.json" \
    --slurpfile boundary "${case_dir}/boundary-evidence.json" \
    --slurpfile fields "${case_dir}/field-evidence.json" \
    --slurpfile correlation "${case_dir}/session-correlation.json" \
    --slurpfile linked "${case_dir}/linked-coupons.json" \
    --slurpfile couponsBefore "${case_dir}/coupon-rows-before.json" \
    --slurpfile couponsAfter "${case_dir}/coupon-rows-after.json" \
    '{kind:$kind,id:$id,catalogNumber:$catalog,
      transform:($transform | if length > 0 then . else null end),sourceSha256:$sourceSha256,
      couponDelta:$couponDelta,session:$session[0][0],
      sessionCorrelation:($correlation[0] + {freshRuntimeEvidence:
        (if ($correlation[0].reused|not) then
          (($session[0][0].createdAt // 0) >= $correlation[0].uploadStartedAt)
        else any($events[0][]; .sessionId==$correlation[0].selectedSessionId and
          .layoutRevision==$session[0][0].layoutRevision and
          (.startedAt // 0)>=$correlation[0].uploadStartedAt) or
          any($leases[0][]; .sessionId==$correlation[0].selectedSessionId and
            .layoutRevision==$session[0][0].layoutRevision and
            ([.leaseStartedAt // 0,.updatedAt // 0]|max)>=$correlation[0].uploadStartedAt)
        end)}),
      evidenceIdentity:{configuredMode:$session[0][0].configuredMode,
        effectiveMode:$session[0][0].effectiveMode,layoutRevision:$session[0][0].layoutRevision,
        requestKinds:[$events[0][] | select(.stage=="LAYOUT_FULL_IMAGE_GEMMA") |
          .inputArtifactIdentity] | unique,
        modelIdentities:[$events[0][] | select((.stage|startswith("GEMMA_")) and
          .engineIdentity!=null) | .engineIdentity] | unique},candidates:$candidates[0],
      stageEvents:$events[0],stageLeases:$leases[0],globalOcr:$globalOcr[0],
      candidateOcr:$candidateOcr[0],boundaryEvidence:$boundary[0],
      fieldEvidence:$fields[0],linkedCoupons:$linked[0],
      currentBundles:[$candidates[0][] as $candidate |
        select($candidate.layoutRevision==$session[0][0].layoutRevision and
          $candidate.supersededByCandidateId==null and
          (($correlation[0].reused|not) or
            (($candidate.updatedAt // $candidate.createdAt // 0) >=
              $correlation[0].uploadStartedAt))) |
        {candidateId:$candidate.candidateId,layoutRevision:$candidate.layoutRevision,
          bundleValidationDecision:$candidate.bundleValidationDecision,
          bundleValidationReason:$candidate.bundleValidationReason,
          bundleValidationVersion:$candidate.bundleValidationVersion,
          candidateOcr:[$candidateOcr[0][] |
            select(.candidateId==$candidate.candidateId and
              (($correlation[0].reused|not) or
                ((.updatedAt // .createdAt // 0)>=$correlation[0].uploadStartedAt)))],
          acceptedFieldEvidence:[$fields[0][] |
            select(.candidateId==$candidate.candidateId and .status=="ACCEPTED" and
              (($correlation[0].reused|not) or
                ((.updatedAt // .createdAt // 0)>=$correlation[0].uploadStartedAt)))]}],
      couponRowsBefore:$couponsBefore[0],couponRowsAfter:$couponsAfter[0]}'
}

run_case() {
  local kind="$1" id="$2" catalog="$3" transform="$4" file="$5" hash="$6"
  local case_dir="${RUN_ROOT}/${kind}-${id}" before_db after_db baseline coupons_before
  local output fixture_uri session_id="" status="" active_candidates deadline coupons_after row
  mkdir -p "${case_dir}"
  snapshot_database "${case_dir}/before-db"
  before_db="${case_dir}/before-db/coupon_database"
  baseline="$(sql_value "${before_db}" "SELECT coalesce(max(createdAt),0) FROM coupon_processing_sessions;")"
  coupons_before="$(sql_value "${before_db}" "SELECT count(*) FROM coupons;")"
  write_json_query "${before_db}" "SELECT * FROM coupons ORDER BY id;" \
    "${case_dir}/coupon-rows-before.json"
  write_json_query "${before_db}" \
    "SELECT sessionId,sourceContentHash,pipelineVersion,effectiveMode,status,createdAt,updatedAt FROM coupon_processing_sessions WHERE sourceContentHash='${hash}' AND pipelineVersion='${EXPECTED_PIPELINE_VERSION}' AND effectiveMode='${EXPECTED_MODE}' ORDER BY updatedAt DESC,createdAt DESC;" \
    "${case_dir}/matching-sessions-before.json"
  adb_cmd logcat -c

  output="$(adb_cmd shell am instrument -w -r \
    -e class com.example.coupontracker.extraction.TemporaryCorpusUiFeederTest \
    -e temporaryCorpusFixture "${file}" -e temporaryCorpusSha256 "${hash}" \
    "${TEST_PACKAGE}/com.example.coupontracker.HiltTestRunner")"
  printf '%s\n' "${output}" > "${case_dir}/provider-verification.txt"
  echo "${output}" | rg -q 'OK \(1 test\)' || fail "Provider verification failed: ${id}"

  output="$(adb_cmd shell am broadcast -a "${TEST_ACTION}" \
    -n "${TEST_PACKAGE}/${TEST_RECEIVER}" --es fixture "${file}" --es sha256 "${hash}")"
  printf '%s\n' "${output}" > "${case_dir}/dispatch.txt"
  echo "${output}" | rg -q 'result=-1' || fail "Provider grant failed: ${id}"
  fixture_uri="content://${TEST_AUTHORITY}/${file}"
  upload_started_at="$(python3 -c 'import time; print(time.time_ns() // 1000000)')"
  output="$(adb_cmd shell am start -W -a android.intent.action.SEND -t image/png \
    -n "${TARGET_PACKAGE}/${TARGET_ACTIVITY}" \
    --eu android.intent.extra.STREAM "${fixture_uri}" -f 0x10000001)"
  printf '%s\n' "${output}" >> "${case_dir}/dispatch.txt"
  echo "${output}" | rg -q 'Status: ok' || fail "Production ACTION_SEND failed: ${id}"

  session_reused="false"
  deadline=$((SECONDS + CASE_TIMEOUT_SECONDS))
  while [ "${SECONDS}" -lt "${deadline}" ]; do
    sleep 3
    snapshot_database "${case_dir}/poll-db"
    after_db="${case_dir}/poll-db/coupon_database"
    if [ -z "${session_id}" ]; then
      correlation="$(python3 scripts/corpus_acceptance_helpers.py correlate-session \
        --before-db "${before_db}" --after-db "${after_db}" \
        --content-hash "${hash}" --pipeline "${EXPECTED_PIPELINE_VERSION}" \
        --mode "${EXPECTED_MODE}")"
      if [ -n "${correlation}" ]; then
        IFS=$'\t' read -r session_id session_reused <<< "${correlation}"
      fi
    fi
    if [ -n "${session_id}" ]; then
      status="$(sql_value "${after_db}" "SELECT status FROM coupon_processing_sessions WHERE sessionId='${session_id}';")"
      active_candidates="$(sql_value "${after_db}" "SELECT count(*) FROM coupon_processing_candidates WHERE sessionId='${session_id}' AND status IN ('PROPOSED','READY','SELECTED','EXTRACTING');")"
      if [[ "${status}" =~ ^(REVIEW_REQUIRED|COMPLETED|FAILED)$ ]] && [ "${active_candidates}" -eq 0 ]; then
        break
      fi
    fi
  done
  [ -n "${session_id}" ] || fail "No content-hash-correlated session: ${id}"
  [[ "${status}" =~ ^(REVIEW_REQUIRED|COMPLETED|FAILED)$ ]] || \
    fail "Case ${id} exceeded ${CASE_TIMEOUT_SECONDS}s in ${status}"

  snapshot_database "${case_dir}/after-db"
  after_db="${case_dir}/after-db/coupon_database"
  coupons_after="$(sql_value "${after_db}" "SELECT count(*) FROM coupons;")"
  write_json_query "${after_db}" "SELECT * FROM coupons ORDER BY id;" \
    "${case_dir}/coupon-rows-after.json"
  adb_cmd logcat -d -v threadtime > "${case_dir}/logcat.txt"
  selected_layout_revision="$(sql_value "${after_db}" \
    "SELECT layoutRevision FROM coupon_processing_sessions WHERE sessionId='${session_id}';")"
  jq -n --arg selectedSessionId "${session_id}" --arg reused "${session_reused}" \
    --argjson uploadStartedAt "${upload_started_at}" \
    --argjson layoutRevision "${selected_layout_revision}" \
    --slurpfile matchingBefore "${case_dir}/matching-sessions-before.json" \
    '{selectedSessionId:$selectedSessionId,reused:($reused=="true"),
      layoutRevision:$layoutRevision,uploadStartedAt:$uploadStartedAt,
      matchingSessionsBefore:$matchingBefore[0]}' > "${case_dir}/session-correlation.json"
  row="$(collect_case "${kind}" "${id}" "${catalog}" "${transform}" "${hash}" \
    "${case_dir}" "${after_db}" "${session_id}" "$((coupons_after - coupons_before))")"
  if [ "${kind}" = "original" ]; then
    printf '%s\n' "${row}" >> "${ORIGINAL_ROWS}"
  else
    printf '%s\n' "${row}" >> "${DERIVATIVE_ROWS}"
  fi
}

cd "${PROJECT_ROOT}"
[ "${CASE_TIMEOUT_SECONDS}" -ge 60 ] && [ "${CASE_TIMEOUT_SECONDS}" -le 900 ] || \
  fail "CASE_TIMEOUT_SECONDS must be within 60..900"
[ -x "${ADB_BIN}" ] || fail "adb not found at ${ADB_BIN}"
[ -d "${JAVA17_HOME}" ] || fail "Java 17 not found"
command -v jq >/dev/null || fail "jq is required"
command -v sqlite3 >/dev/null || fail "sqlite3 is required"
[ "$(adb_cmd devices | awk 'NR>1 && $2=="device" {count++} END {print count+0}')" -eq 1 ] || \
  fail "Expected exactly one authorized device"
[ "$(adb_cmd shell getprop ro.kernel.qemu | tr -d '\r')" != "1" ] || \
  fail "Physical-device proof excludes emulators"

git branch --show-current > "${RUN_ROOT}/branch.txt"
git rev-parse HEAD > "${RUN_ROOT}/head.txt"
git status --short > "${RUN_ROOT}/pre-run-status.txt"
git diff --binary > "${RUN_ROOT}/pre-run.diff"
git diff --cached --binary > "${RUN_ROOT}/pre-run-staged.diff"
python3 scripts/corpus_acceptance_helpers.py capture-worktree \
  --repository "${PROJECT_ROOT}" --output "${RUN_ROOT}/worktree-before.json" \
  --patch-output "${RUN_ROOT}/tested-tree.patch"

mkdir -p "${DERIVATIVE_ROOT}"
export JAVA_HOME="${JAVA17_HOME}"
COUPON_METAMORPHIC_OUTPUT="${DERIVATIVE_ROOT}" ./gradlew :app:testDebugUnitTest \
  --tests 'com.example.coupontracker.extraction.corpus.OriginalCorpusMetamorphicTest' --rerun-tasks
python3 scripts/check_original_corpus_metamorphic_report.py \
  --manifest "${MANIFEST}" --derivative-root "${DERIVATIVE_ROOT}" --source-root "${SOURCE_ROOT}"

./gradlew :app:assembleDebug :app:assembleDebugAndroidTest
MAIN_APK="$(find app/build/outputs/apk/debug -type f -name '*arm64-v8a-debug*.apk' -print | sort | tail -n 1)"
[ -f "${MAIN_APK}" ] || MAIN_APK="$(find app/build/outputs/apk/debug -type f -name '*debug*.apk' -print | sort | tail -n 1)"
TEST_APK="$(find app/build/outputs/apk/androidTest/debug -type f -name '*.apk' -print | sort | tail -n 1)"
[ -f "${MAIN_APK}" ] && [ -f "${TEST_APK}" ] || fail "Debug APKs are missing"
shasum -a 256 "${MAIN_APK}" "${TEST_APK}" > "${RUN_ROOT}/apk-sha256.txt"
adb_cmd install -r "${MAIN_APK}"
adb_cmd install -r -t "${TEST_APK}"
adb_cmd shell dumpsys package "${TARGET_PACKAGE}" > "${RUN_ROOT}/installed-package.txt"
INSTALLED_VERSION_NAME="$(rg -m 1 'versionName=' "${RUN_ROOT}/installed-package.txt" | sed 's/.*versionName=//')"
INSTALLED_VERSION_CODE="$(rg -m 1 'versionCode=' "${RUN_ROOT}/installed-package.txt" | sed -E 's/.*versionCode=([0-9]+).*/\1/')"
INSTALLED_AT="$(rg -m 1 'lastUpdateTime=' "${RUN_ROOT}/installed-package.txt" | sed 's/.*lastUpdateTime=//')"
INSTALLED_MAIN_APK_SHA256="$(installed_apk_sha256 "${TARGET_PACKAGE}" "${RUN_ROOT}/installed-main.apk")"
INSTALLED_TEST_APK_SHA256="$(installed_apk_sha256 "${TEST_PACKAGE}" "${RUN_ROOT}/installed-test.apk")"
adb_cmd shell input keyevent KEYCODE_WAKEUP
adb_cmd shell wm dismiss-keyguard
adb_cmd shell monkey -p "${TARGET_PACKAGE}" -c android.intent.category.LAUNCHER 1 >/dev/null
sleep 2
adb_cmd shell "run-as ${TEST_PACKAGE} mkdir -p files/temporary-corpus-input"

adb_cmd push "${MANIFEST}" /data/local/tmp/metamorphic-device-manifest.json >/dev/null
adb_cmd shell "run-as ${TEST_PACKAGE} cp /data/local/tmp/metamorphic-device-manifest.json files/temporary-corpus-input/metamorphic-device-manifest.json"

jq -r '.originals[] | ["original",.id,(.catalogNumber|tostring),"",.file,.sha256] | @tsv' \
  "${MANIFEST}" > "${RUN_ROOT}/cases.tsv"
jq -r '.derivatives[] | ["derivative",.id,(.originalCatalogNumber|tostring),.transform,.file,.sha256] | @tsv' \
  "${MANIFEST}" >> "${RUN_ROOT}/cases.tsv"

while IFS=$'\t' read -r kind id catalog transform file hash; do
  if [ "${kind}" = "original" ]; then
    host_file="${SOURCE_ROOT}/${file}"
  else
    host_file="${DERIVATIVE_ROOT}/${file}"
  fi
  adb_cmd push "${host_file}" "/data/local/tmp/${file}" >/dev/null
  adb_cmd shell "run-as ${TEST_PACKAGE} cp '/data/local/tmp/${file}' 'files/temporary-corpus-input/${file}'"
  device_hash="$(adb_cmd shell "run-as ${TEST_PACKAGE} sha256sum 'files/temporary-corpus-input/${file}'" | awk '{print $1}')"
  [ "${device_hash}" = "${hash}" ] || fail "Device hash mismatch: ${id}"
done < "${RUN_ROOT}/cases.tsv"

snapshot_database "${RUN_ROOT}/before-run-db"
active="$(sql_value "${RUN_ROOT}/before-run-db/coupon_database" "SELECT count(*) FROM coupon_processing_sessions WHERE status IN ('ACCEPTED','PROPOSING','AWAITING_LAYOUT','EXTRACTING');")"
[ "${active}" -eq 0 ] || fail "Pre-existing active processing sessions: ${active}"
write_json_query "${RUN_ROOT}/before-run-db/coupon_database" "SELECT * FROM coupons ORDER BY id;" \
  "${RUN_ROOT}/coupon-rows-before.json"
: > "${ORIGINAL_ROWS}"
: > "${DERIVATIVE_ROWS}"
while IFS=$'\t' read -r kind id catalog transform file hash; do
  run_case "${kind}" "${id}" "${catalog}" "${transform}" "${file}" "${hash}"
done < "${RUN_ROOT}/cases.tsv"

snapshot_database "${RUN_ROOT}/after-run-db"
write_json_query "${RUN_ROOT}/after-run-db/coupon_database" "SELECT * FROM coupons ORDER BY id;" \
  "${RUN_ROOT}/coupon-rows-after.json"
python3 scripts/corpus_acceptance_helpers.py capture-worktree \
  --repository "${PROJECT_ROOT}" --output "${RUN_ROOT}/worktree-after.json"
[ "$(jq -r .testedTreeSha256 "${RUN_ROOT}/worktree-before.json")" = \
  "$(jq -r .testedTreeSha256 "${RUN_ROOT}/worktree-after.json")" ] || \
  fail "Worktree changed while APK/device evidence was collected"
jq -s '.' "${ORIGINAL_ROWS}" > "${RUN_ROOT}/originals.json"
jq -s '.' "${DERIVATIVE_ROWS}" > "${RUN_ROOT}/derivatives.json"
jq -n --slurpfile originals "${RUN_ROOT}/originals.json" \
  --slurpfile derivatives "${RUN_ROOT}/derivatives.json" \
  --slurpfile couponsBefore "${RUN_ROOT}/coupon-rows-before.json" \
  --slurpfile couponsAfter "${RUN_ROOT}/coupon-rows-after.json" \
  --arg runRoot "${RUN_ROOT}" \
  --arg branch "$(cat "${RUN_ROOT}/branch.txt")" \
  --arg head "$(cat "${RUN_ROOT}/head.txt")" \
  --arg serial "$(adb_cmd get-serialno | tr -d '\r')" \
  --arg model "$(adb_cmd shell getprop ro.product.model | tr -d '\r')" \
  --arg api "$(adb_cmd shell getprop ro.build.version.sdk | tr -d '\r')" \
  --arg expectedMode "${EXPECTED_MODE}" \
  --arg mainApk "${MAIN_APK}" \
  --arg mainApkSha256 "$(awk 'NR==1 {print $1}' "${RUN_ROOT}/apk-sha256.txt")" \
  --arg testApk "${TEST_APK}" \
  --arg testApkSha256 "$(awk 'NR==2 {print $1}' "${RUN_ROOT}/apk-sha256.txt")" \
  --arg versionName "${INSTALLED_VERSION_NAME}" \
  --arg versionCode "${INSTALLED_VERSION_CODE}" \
  --arg installedAt "${INSTALLED_AT}" \
  --arg installedMainApkSha256 "${INSTALLED_MAIN_APK_SHA256}" \
  --arg installedTestApkSha256 "${INSTALLED_TEST_APK_SHA256}" \
  --arg installedPackageName "${TARGET_PACKAGE}" \
  --arg installedTestPackageName "${TEST_PACKAGE}" \
  --argjson startedAt "${RUN_STARTED_MS}" \
  --slurpfile worktree "${RUN_ROOT}/worktree-before.json" \
  '{schemaVersion:1,run:{mode:$expectedMode,expectedMode:$expectedMode,evidenceRoot:$runRoot,
      startedAt:$startedAt,branch:$branch,head:$head,deviceSerial:$serial,
      deviceModel:$model,deviceApi:$api,mainApk:$mainApk,mainApkSha256:$mainApkSha256,
      testApk:$testApk,testApkSha256:$testApkSha256,versionName:$versionName,
      versionCode:$versionCode,installedAt:$installedAt,
      installedMainApkSha256:$installedMainApkSha256,
      installedTestApkSha256:$installedTestApkSha256,
      installedPackageName:$installedPackageName,installedTestPackageName:$installedTestPackageName,
      worktree:$worktree[0],apkBuiltFromTestedTreeSha256:$worktree[0].testedTreeSha256,
      releaseGradeRequired:true,modelRequired:true},
    couponRowsBefore:$couponsBefore[0],couponRowsAfter:$couponsAfter[0],
    originals:$originals[0],derivatives:$derivatives[0]}' > "${REPORT}"
python3 scripts/check_original_corpus_metamorphic_report.py \
  --manifest "${MANIFEST}" --derivative-root "${DERIVATIVE_ROOT}" \
  --source-root "${SOURCE_ROOT}" --report "${REPORT}"
git status --short > "${RUN_ROOT}/post-run-status.txt"
diff -u "${RUN_ROOT}/pre-run-status.txt" "${RUN_ROOT}/post-run-status.txt" \
  > "${RUN_ROOT}/worktree-status-delta.txt" || true
git diff --check
echo "Metamorphic production-pipeline device run passed: ${REPORT}"
