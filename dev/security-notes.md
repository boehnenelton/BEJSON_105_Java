# Security Notes

- No secrets in code or config; env store paths are constants for resolution only (`BejsonEnv`, `BejsonPathGuard`).
- Zip-slip guarded (`safeExtractZip`, mount paths); Chunked-104 unchunk rejects `..` relative paths and verifies SHA-256 hashes.
- `.py` env files parsed with a restricted literal parser (never executed).
- `MfdbCore.federationPollDropzone` trusts files in the drop directory only as JSON data.

## V1.0.1-PKG101
- Deep-nesting DoS: parse/write/deepCopy capped at depth 256 (Python allows ~9998; documented deviation).
- Zip bombs / entry floods: 2 GiB extracted-bytes and 100000-entry caps; configurable via BejsonPathGuard.setMaxExtractBytes.
- Zip-slip and symlink guards covered by HardeningTests.
- Nesting cache is a process-global map; accessors now synchronized.
- Residual: error wording for some type-confusion inputs differs from CPython (10 cases, both sides reject); OS-error wording approximated.

## V1.0.2-PKG102 (independent review findings)
Fixed: symlink following, manifest path escape, mount entry cap, 64 MiB in-memory read cap, atomic lock/commit, storage prefix boundary, lock-cleanup race.
Accepted / Python-parity, documented (not changed): unlocked manifest record_count read-modify-write across entities (#5); createEntityFile overwrites existing entity (#8); mount/unmount wipe target dir and sticky-path skips owner check (#2,#3); `expandvars` on archive entry names (#11); shared-storage env overlay may override *_ROOT (#7, host must treat shared storage as untrusted); temp files are mode 0600 (#9); no home dir on Android requires host setenv (#13).

## V1.0.3-PKG103 — external audit triage (Gemini report, 12 items + 3 minor)
Fixed: #2 manifest lock, #4 dot-name traversal, #6 sort, #11 constant.
Python-parity, kept on purpose (verified in frozen Lib_PY/Core): #3 O(1) field-map freshness guard (documented trade-off), #5 atomic_write does not expand placeholders, #7 "expected number, got bool" wording, #8 sort_keys on mixed keys raises in Python too, #9 distill_logs takes the entity file path (Python signature), minor updateField/checkFieldMapCache errors.
Documented, not changed: #1 requires Android API 26+ (java.nio.file, java.util.Base64; use desugaring below that); #10 same-process leaked locks are not reclaimable and /proc/<pid> may be hidden for other UIDs under Android hidepid (locks are not designed for cross-app use); #12 README examples quoted in the report are not in this package's README.

## V1.0.0-PKG100 (105 fork) — security notes
- Inherited hardening kept: Json depth cap 256, zip-bomb limits (2 GiB / 100k entries, 64 MiB in-memory reads), symlink-safe walks, entity path-escape rejection (`BejsonPathGuard.isWithinRoot`), manifest lock, atomic commits.
- New: `SecureZip.validate` rejects zip-slip entries ([E_ZIP_SLIP]); `BejsonPathGuard.resolveConfined` raises [E_PATH_ESCAPE]; MFDB rollback journal (`.mfdb_tx_journal.json`) restores files on a failed cascade and is replayed by `recoverJournal`.
- `BejsonEnv.sourceEnv` (105): env_file is parsed as DATA only (UPPER_SNAKE names, scalar values, JSON/BEJSON Values or `NAME = literal`); whole file refused on any violation; nothing is executed. Values go to the in-process env overlay.
- Inherited from Python, NOT changed: search path `/storage/emulated/0/env_file.py` is hardcoded in BejsonEnv (Python parity). Host should treat shared storage as untrusted; override via `ENV_FILE_PATH`/argument. Policy §2 forbids hardcoded absolute paths in application logic — this is library parity, flagged for the owner.
- Policy §6.1 template flag: the system-policy `config.json` template declares `"type": "any"` for `setting_value`. `"any"` is not a valid BEJSON type (valid: string, integer, number, boolean, array, object). Not reproduced anywhere in this package; use string (JSON-encoded) or typed columns.
- 105SF: unhashable-type inputs and non-finite JSON constants are rejected by tree scan (wording differs from Python on type-confusion input only). `sfCoreAtomicWrite` throws on write failure (Python ignores the return value).
- Test hygiene rule (after an earlier sandbox wipe): tests never create symlinks outside a fresh temp dir and cleanup never follows symlinks.

## V1.0.1-PKG101 — {now}
- ParityChunk confirms zip-slip / path traversal / absolute-path / dot-dot entries in Chunked-105a and mfdb140 documents are rejected before any write, same as Python; partial extraction before the failing row is order-dependent on both sides (not a regression).
- ParityG: Python strict-FK audit crashes on malformed docs; Java degrades to an invalid result (no crash). Prefer Java behaviour; kept.
- `BejsonChunking.isBinary` no longer reports a missing file / directory as "binary" (would have chunked it as base64 of nothing); it now raises like Python.
- Test hygiene unchanged: HardeningTests creates symlinks only inside its fresh temp dir; PyFs.rmtree deletes links without following them.
- Policy §6.1 flag still open: `"type": "any"` in the config.json template is not a valid BEJSON type; not reproduced.

## V1.0.2-PKG102 — red-team audit (2026-12-23T11:30:10Z)
Scope: black-box + in-process attacks listed in change-log V1.0.2. Result: 39 attacks, 0 breaches (no write outside the sandbox, no canary change, no Error/hang).
Findings:
- FIXED (low): integer literal digit cap missing (DoS / Python-parity). See change-log.
- ACCEPTED (inherent, needs write access to the DB dir): a planted lock dir naming a live pid (e.g. 1) blocks writers for the 10 s timeout, then raises E_MFDB_CORE_LOCK_FAILED. Bounded, not a hang. Stale/dead-pid locks are reclaimed in ms.
- ACCEPTED (Python parity, flagged before as #11): entry names get env-var expansion (`$HOME/x` becomes `/root/x`); the path guard then rejects the escape, so no write results. Backslash, `C:/`, `~`, `%2e%2e` entries are inert literal names on POSIX/Android and stay inside the destination.
- OBSERVED: a symlinked lock dir is treated as held, waited out (~5 s staleness window) and reclaimed; nothing was written through the link.
- LIMITS of this audit: TOCTOU test is a probabilistic race (15 extractions x 400 files against a swapping thread, all guarded); it is evidence, not proof. Not covered: Android-specific storage permissions, multi-process contention beyond the lock tests, federation helpers (no oracle), time-of-check races in MfdbArchive.commit, side channels.
