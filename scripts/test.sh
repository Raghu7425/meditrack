#!/usr/bin/env bash
# Builds MediTrack, runs TestRunner, then tests the real CLI end-to-end in separate JVM processes
# (session 1 creates data and exits; session 2 restarts with --loadData). Exit code 0 = all passed.
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
cd "$ROOT"
./scripts/build.sh

echo
echo "### Stage 1/2: TestRunner"
java -cp out com.airtribe.meditrack.test.TestRunner

echo
echo "### Stage 2/2: CLI end-to-end (real JVM processes, piped input, restart with --loadData)"
DATA_DIR="$(mktemp -d)"
trap 'rm -rf "$DATA_DIR"' EXIT
DAY="$(date -d '+2 days' +%F 2>/dev/null || date -v+2d +%F)"   # GNU date, else BSD/macOS date
FAILURES=0
check() {
  if grep -qF -- "$2" <<<"$1"; then echo "  [PASS] $2"; else echo "  [FAIL] missing: $2"; FAILURES=$((FAILURES + 1)); fi
}

OUT1="$(printf '%s\n' \
  2 1 "Dr. Script Heart" 45 9100000001 "" 2 600 12 0 \
  1 1 "Script Patient" 36 9100000002 "" Migraine 0 \
  3 1 P001 D001 "$DAY 11:00" "Headache review" \
  8 A001 y 0 \
  4 2 B001 CASH 0 \
  0 | java -cp out com.airtribe.meditrack.Main --dataDir "$DATA_DIR")"
check "$OUT1" "Doctor registered successfully: D001 - Dr. Script Heart (Cardiology)"
check "$OUT1" "Patient registered successfully: P001 - Script Patient"
check "$OUT1" "Appointment booked successfully: A001 on $DAY 11:00 with Dr. Script Heart"
check "$OUT1" "INVOICE B001"
check "$OUT1" "Payment of INR 630.00 received for bill B001 via CASH."
for f in patients.csv doctors.csv appointments.csv bills.csv; do
  if [ -f "$DATA_DIR/$f" ]; then echo "  [PASS] $f written"; else echo "  [FAIL] $f missing"; FAILURES=$((FAILURES + 1)); fi
done

OUT2="$(printf '%s\n' 3 2 0 4 5 0 6 0 | java -cp out com.airtribe.meditrack.Main --loadData --dataDir "$DATA_DIR")"
check "$OUT2" "Loaded 1 patient(s), 1 doctor(s), 1 appointment(s), 1 bill(s)"
check "$OUT2" "COMPLETED | Headache review"
check "$OUT2" "PAID"
check "$OUT2" "Revenue collected   : INR 630.00"

check "$(java -cp out com.airtribe.meditrack.Main --help)" "Usage: java -cp out com.airtribe.meditrack.Main [options]"
set +e
java -cp out com.airtribe.meditrack.Main --bogus >/dev/null 2>&1
BAD_EXIT=$?
set -e
if [ "$BAD_EXIT" -eq 2 ]; then echo "  [PASS] unknown option exits with code 2"; else echo "  [FAIL] unknown option exit code $BAD_EXIT"; FAILURES=$((FAILURES + 1)); fi

if [ "$FAILURES" -gt 0 ]; then echo; echo "CLI END-TO-END: $FAILURES FAILURE(S)"; exit 1; fi
echo
echo "CLI END-TO-END: ALL CHECKS PASSED"
