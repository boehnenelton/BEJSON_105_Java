#!/usr/bin/env bash
# File Name:       run_parity.sh
# Relative Path:   dev/parity/run_parity.sh
# Description:     Builds the Java 105 core, generates fixtures from the frozen PKG165 Lib_PY/Core oracle, runs every ported
#                  parity driver (ParityJson, ParityA, ParityF, ParitySf, ParityCore105Ops, ParityLegacy, ParityMfdb) and the cross-language smokes (MFDB 1.40, chunking).
# VERSION:         2.3.0
# Release_Version: 320
# Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID:   3f6d1a90-8c42-4e7b-a5d3-1b9e0c7f2a64
# Usage:           dev/parity/run_parity.sh <path-to-libraries_105/Lib_PY/Core>
set -euo pipefail
LIB_PY_CORE="${1:?usage: run_parity.sh <path to libraries_105/Lib_PY/Core>}"
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT="$(cd "$HERE/../.." && pwd)"
OUT="$(mktemp -d)"
export LC_ALL=C.UTF-8
cd "$ROOT"
CP=build/classes:build/test
PKG=com.boehnenelton.bejson.core105
mkdir -p build/classes build/test
javac --release 8 -Xlint:all,-options,-serial -d build/classes $(find src/main -name '*.java')
javac --release 8 -Xlint:-options -cp build/classes -d build/test $(find src/test -name '*.java')
fail=0
step() { echo "== $*"; }
step fixtures
python3 -I "$HERE/parity_py_json.py" "$OUT" >/dev/null
python3 -I "$HERE/parity_py_a.py" "$LIB_PY_CORE" "$OUT" >/dev/null
python3 -I "$HERE/parity_py_f.py" "$LIB_PY_CORE" "$OUT" >/dev/null
python3 -I "$HERE/parity_py_sf.py" "$LIB_PY_CORE" "$OUT" >/dev/null
python3 -I "$HERE/parity_py_core105_ops.py" "$LIB_PY_CORE" "$OUT" 3000 >/dev/null
python3 -I "$HERE/parity_py_mfdb.py" "$LIB_PY_CORE" "$OUT" 300 >/dev/null
python3 -I "$HERE/parity_py_e.py" "$LIB_PY_CORE" "$OUT" >/dev/null
python3 -I "$HERE/parity_py_g.py" "$LIB_PY_CORE" "$OUT" >/dev/null
python3 -I "$HERE/parity_py_chunk.py" "$LIB_PY_CORE" "$OUT" >/dev/null
python3 -I "$HERE/parity_py_legacy.py" "$LIB_PY_CORE" "$OUT" >/dev/null
for t in HardeningTests ParityJson ParityA ParityF ParitySf ParityCore105Ops ParityLegacy ParityMfdb ParityE ParityG ParityChunk; do
  step "$t"; java -cp $CP $PKG.$t "$OUT" 2>&1 | grep -E "FAIL|DIFF|EXTRA|passed" || fail=1
done
step "RedTeam (quick)"; java -cp $CP $PKG.RedTeam quick > "$OUT/redteam.log" 2>&1 || fail=1; grep -E "BREACH|RED TEAM:" "$OUT/redteam.log"
step "MFDB 1.40 interop (java->python)"
mkdir -p "$OUT/m"; java -cp $CP $PKG.SmokeMfdb "$OUT/m" || fail=1
python3 -I "$HERE/smoke_mfdb_py.py" "$LIB_PY_CORE" "$OUT/m" || fail=1
step "MFDB 1.40 interop (python->java)"
python3 -I "$HERE/smoke_mfdb_py_build.py" "$LIB_PY_CORE" "$OUT/m" || fail=1
java -cp $CP $PKG.SmokeMfdb "$OUT/m" read || fail=1
step "Chunked-105a / mfdb140 interop"

python3 -I "$HERE/smoke_chunk_py.py" "$LIB_PY_CORE" build "$OUT/m" || fail=1
java -cp $CP $PKG.SmokeChunk "$OUT/m" || fail=1
python3 -I "$HERE/smoke_chunk_py.py" "$LIB_PY_CORE" verify "$OUT/m" || fail=1
rm -rf "$OUT"
[ "$fail" = 0 ] && echo "ALL PARITY OK" || echo "PARITY FAILURES"
exit $fail
