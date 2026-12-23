# Change Log — libraries_105_java_core
## V1.0.2-PKG102 — 2026-12-23
- Red-team audit: new `RedTeam` harness (src/test), 39 attacks, 0 breaches. Vectors: Chunked-105a / mfdb140 / zip extraction with traversal (`..`, nested `..`, absolute, backslash, NUL, `~`, `$HOME`, `%2e%2e`, drive letter), pre-planted symlinks (dir + file) in the destination, symlink-loop source trees, manifest `file_path` escape (relative, absolute, nested), zip bomb and entry-count bomb, resurrect traversal, env-file code execution / name injection, pre-planted live-pid and stale lock dirs, symlinked lock dir, symlinked entity file, TOCTOU swap of a destination subdirectory to a symlink during extraction, parser bombs (200k-deep JSON, 100k-digit integer, 1e999999999, NaN/Infinity, lone surrogate, duplicate keys, 3M-element array, 100k-deep and self-referential build-then-dump). Quick mode (no parser bombs) runs in run_parity.sh 2.3.0.
- Fix (red-team finding): `Json.loads` accepted integer literals of any length. CPython >= 3.11 rejects more than 4300 digits (ValueError); Java now does the same with the CPython message (boundary verified: 4300 ok, 4301 rejected). Also bounds BigInteger parse cost on hostile input.
## V1.0.1-PKG101 — 2026-12-22
- Verification closed (all vs frozen PKG165 oracle, 0 failures): ParityCore105Ops 3000 (seeded op sequences over 105/105a/104a: add/write_cell/define/add_field/remove_field/delete/transaction/coerce), ParityLegacy 700 (legacy 104db CRUD/validator 400 + nesting 300), ParityMfdb 300 in suite / 800 stress (create/CRUD/105 uuid CRUD/join/index/query/sync/deep_verify/self_heal/discover/register/unregister/Ref_Integrity/debug/recover/corrupt, whole-tree snapshot after every step), ParityE 110 (path guard, env resolve, SecureZip), ParityG 3500 (MFDB validator mutation fuzz, 700 cases x 5 checks), ParityChunk 110 (Chunked-105a create/unchunk + 10 corruption cases, mfdb140 package, schema detection, Mfdb140Archive and zip MfdbArchive mount/commit/resurrect/unmount), HardeningTests 23 (rebuilt for 105 API).
- Fix: `MfdbCore.enableDebug` now follows 105: meta entity is Format_Version 105 with per-field field_uuid, manifest row carries a leading record uuid. (Python's meta log rows are written without record_uuid; behaviour reproduced as-is, see parity.)
- Fix: `MfdbCore.registerEntity` / `unregisterEntity` added (105 additions).
- Fix: `LegacyCore.mutate` stamps field_uuid on nested fields appended by a mutation.
- Fix: `BejsonCore.getFieldIndexOrThrow` wording for null field name ("None").
- Fix: `BejsonChunking.isBinary` raises (BejsonOSError) for a missing path or a directory like Python's open(); previously returned true.
- Harness: run_parity.sh 2.2.0 runs HardeningTests, ParityJson/A/F/Sf/Core105Ops/Legacy/Mfdb/E/G/Chunk plus both interop smokes. Non-deterministic fields (pid, duration, slowest-ops ordering, os.walk order, uuid-bearing hashes) are normalised on both sides.
- Documented deviation (ParityG, 40 of 3500 db_strict checks): frozen Python strict-FK audit raises AttributeError on malformed entity docs (non-dict Fields/Values/Records_Type); Java returns valid=false with an error instead of crashing.
- Removed dev/parity_pending/ (ParityB/C/D superseded by ParityMfdb/ParityLegacy/ParityChunk).
- Still without a differential driver: federation helpers (push_config / poll_dropzone / distill_logs) in MfdbCore, covered by compile and code review only.

## V1.0.0-PKG100 — 2026-12-20
- Fork of bejson-core-java V1.0.4-PKG104 retargeted to the 105 Core family (oracle: libraries_105 PKG165, Core 3.6.0 / RELEASE_VERSION 320, MFDB 1.40). Package `com.boehnenelton.bejson.core105`.
- 105 / 105a core: record_uuid at row[0] (+1 field offset), per-field field_uuid, fingerprint-based self-maintaining field map (BejsonCore 3.6.0, BejsonValidator).
- 105SF: new `SfCore` / `SfValidator` (two-level field map, transactions, define_field, create_document, record CRUD, FK restrict/cascade/null with cycle detection, load/atomic write).
- MFDB 1.40: `105a.mfdb.bejson` manifest, 105 entity files, Ref_Integrity flag, FK validation (codes 39, 43–47), cascade planning + write-ahead rollback journal, uuid CRUD (`add/update/updateBatch/deleteEntityRecord105`), strict-FK audit in `MfdbValidator`.
- Chunked-105a / mfdb140 (`BejsonChunking` 1.9.1, `Mfdb140Archive`): 9-column rows with leading uuid. Replaces Chunked-104a / MFDB-132.
- `LegacyCore` (nesting + legacy 104db CRUD) and `LegacyValidator` replace BejsonCoreNesting; nesting depth 10, nested 105 documents, field_uuid stamped on appended nested fields.
- `SecureZip`, `BejsonPathGuard` 1.4.0 (`isWithinRoot`, `resolveConfined`), `BejsonEnv.sourceEnv` rewritten to 105 data-only semantics (strict env_file parsing, no code execution).
- Verification: ParityJson 152, ParityA 301, ParityF 8000 (validator fuzz), ParitySf 84 — all vs PKG165 oracle, 0 failures. Cross-language smokes: MFDB 1.40 (Java<->Python build, FK reject, cascade) and Chunked-105a/mfdb140 (byte-exact both ways) pass.
- Known gaps (see dev/PORT_STATUS.md): no differential driver yet for core-105 record ops (add/write_cell/define/add_field/remove_field/delete/transaction), MfdbCore deepVerify/selfHeal/archive paths, legacy 104db CRUD/validator, nesting; HardeningTests and drivers B–E,G of the 104 line are quarantined in dev/parity_pending/ (104-era API).

## V1.0.4-PKG104 — 2026-11-25
- Docs only: README states the API 26+ requirement accurately (nio.file I/O and Base64, not just ATOMIC_MOVE); usage example matches real signatures. No code change.
## V1.0.3-PKG103 — 2026-11-25
- Fix (external audit #4): BejsonParse project name "." / ".." / all-dots is replaced by My_Project; overwrite target resolved via BejsonPathGuard.safeJoin (no parent-dir escape).
- Fix (#2): MfdbCore.updateManifestRecordCount takes a ResilientPidLock on the manifest (order entity -> manifest) so concurrent writers on different entities cannot lose record_count updates.
- Fix (#6): BejsonCore.sortByField uses one stable sort with swapped operands for reverse (same result as Python, half the work, no negation overflow).
- Add (#11): BejsonCore.RELEASE_VERSION = 300.
- Tests: HardeningTests 23 checks.
## V1.0.2-PKG102 — 2026-11-24
- Hardening: copytree, MFDB archive commit and chunk walk no longer follow symlinks (cycle / outside-file exfiltration).
- Hardening: entity `file_path` that escapes the MFDB root is rejected in getEntityPath ([E_MFDB_PATH_ESCAPE]); deviation from Python, which does not check.
- Hardening: entry-count limit now enforced in MfdbArchive.mount; in-memory zip reads capped at 64 MiB (OOM on Android heaps).
- Fix: MFDB `.mfdb_lock` written atomically; commit temp file created beside destination with ATOMIC_MOVE; storage-root remap requires a path boundary; ResilientPidLock failure cleanup no longer deletes a lock re-created by another process.
- Tests: HardeningTests 21 checks (link, boundary).

## V1.0.1-PKG101 — 2026-11-23
- Hardening: JSON depth cap (Json.MAX_DEPTH=256) on parse/write/deepCopy with Python-style RecursionError wording; no StackOverflowError on deep input.
- Hardening: zip-bomb limits (2 GiB total extracted, 100000 entries) via BejsonPathGuard.copyBounded in safeExtractZip, MfdbArchive mount/resurrect, MfdbValidator zip read, MfdbCore readAll.
- Fix: BejsonValidator and MfdbValidator.rowsAsDicts now follow Python duck-typing on malformed documents (non-iterable/unhashable/non-subscriptable fields, rows, names) — validator fuzz 8000/8000, MFDB fuzz 3500/3500 hard-parity.
- Fix: BejsonCoreNesting cache accessors synchronized (thread safety).
- Tests: HardeningTests (16), ParityF (validator fuzz), ParityG (MFDB fuzz); total checks 12,688 + 16. ParityG wording-only diffs (10) reported, not failed.


## V1.0.0-PKG100 — 2026-11-22
- Initial pure-Java port of the Core family (21 classes), Gradle java-library, parity harness vs frozen Python reference (1172 checks).
- Fixed during verification: U+007F escaping in `Json`; validator field-map cache equality (Python `==` semantics); malformed-input error text for string `Fields`/`Values` rows and non-container documents.
