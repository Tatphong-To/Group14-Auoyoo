#!/usr/bin/env bash
# รัน test backend ทั้งหมด แล้วสรุปจำนวน / ตัวที่ fail — bash scripts/recommend-testing/runtests.sh
cd "$(dirname "$0")/../../backend" || exit 1
OUT="${TMPDIR:-/tmp}/mvn_out.txt"
./mvnw -q test > "$OUT" 2>&1; echo "exit=$?"
grep -E "^\[ERROR\] +[A-Za-z].*(Test|expected|Expect|but)" "$OUT" | head -15
grep -E "\[ERROR\] .*COMPILATION|cannot find symbol|\.java:\[[0-9]+" "$OUT" | head -10
cd target/surefire-reports && grep -h "Tests run" com.itproject*.txt | awk '{s+=$3} END {print "total:", s}'
grep -h "Tests run" com.itproject*.txt | grep -v "Failures: 0, Errors: 0, Skipped: 0" || true
