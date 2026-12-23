# Dead Code Ledger

None removed in V1.0.0 (new codebase).

- V1.0.1: removed `MfdbValidator.strOf` field-name coercion use and `BejsonValidator.fieldAt` (superseded by PyOps duck-typing helpers).

## V1.0.0-PKG100
- Removed (not applicable to 105 lineage): Chunked-104a / MFDB-132 entry points (`createChunked104`, `unchunkChunked104`, `createMfdb132Package`, `Mfdb132Archive`), `BejsonCoreNesting` (replaced by `LegacyCore`), 104a MFDB manifest naming, `selfHeal` for 104 entity files (105-series are skipped with a note).
- Quarantined in dev/parity_pending/ (104-era API, not compiled): ParityB–E, ParityG, HardeningTests and their Python oracles parity_py_{b,c,d,e,g}.py.

## V1.0.1-PKG101
- Removed dev/parity_pending/ (ParityB, ParityC, ParityD and parity_py_{b,c,d}.py): superseded by ParityMfdb, ParityLegacy, ParityChunk. ParityE/ParityG/HardeningTests were ported and live in dev/parity + src/test.
