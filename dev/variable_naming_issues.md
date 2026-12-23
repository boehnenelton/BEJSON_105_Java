# Variable Naming Issues

- Ported identifiers deliberately mirror Python names (e.g. `fMap`, `exts`, `excl`) to keep side-by-side review simple; candidates for long-form renames in a later pass.

## V1.0.0-PKG100
- Python-parity short names kept in SF code (`ent`, `fm`, `em`, `idx`, `rowCol`) and in the parity drivers (`d`, `x`, `y`, `res`); no behavioural ambiguity, left for a later rename pass.
- `absCol` (BejsonCore) is package-private but used by MfdbCore; consider public.
