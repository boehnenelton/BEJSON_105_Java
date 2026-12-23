# libraries_105_java_core (bejson-core-java-105)

![BEJSON 105 Java Core Banner](images/banner_420.png)

Pure-Java (Java 8 language level, zero third-party dependencies) port of the BEJSON / MFDB **Core family**,
behaviourally matched against the frozen `libraries_105/Lib_PY/Core` (PKG165, Core 3.6.0, MFDB 1.40) reference. Android-safe: no `android.*`
imports, no `javax.*`, no `java.awt`, logging through `java.util.logging`.
**Requires Android API 26+** (or core-library desugaring below that): file I/O uses `java.nio.file` (`Files.readAllBytes`,
`Files.copy`/`move`, `ATOMIC_MOVE`, symlink checks) and `java.util.Base64`.

Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton

## Modules (package `com.boehnenelton.bejson.core105`)

| Java class | Python counterpart |
|---|---|
| `Json`, `PyFs`, `PyOps` | Python `json` / `os` / builtin semantics (support layer) |
| `BejsonErrors`, `BejsonCoreException`, `BejsonValidationException`, `BejsonOSError` | `bejson_errors` |
| `BejsonCore`, `ResilientPidLock` | `bejson_core` 105/105a (field map cache, atomic write, PID lock) |
| `SfCore`, `SfValidator` | `bejson_core` / `bejson_validator` 105SF section |
| `BejsonValidator`, `BejsonSchema`, `BejsonParse` | `bejson_validator`, `bejson_schema`, `bejson_parse` |
| `BejsonEnv`, `BejsonPathGuard`, `SecureZip` | `bejson_env`, `bejson_path_guard`, `secure_zip` |
| `LegacyCore`, `LegacyValidator` | `legacy_core` (nesting + 104db CRUD), `legacy_validator` |
| `BejsonChunking`, `Mfdb140Archive` | `bejson_chunking` (Chunked-105a, mfdb140) |
| `MfdbCore`, `MfdbArchive`, `MfdbValidator` | `mfdb_core` MFDB 1.40 (FK integrity, cascade journal), archive, validator |

Out of scope (Python-only extras): md_to_html, provider, static_backend, state_management, list_validator, 104db_parser, cli/.

## Use

```java
Map<String, Object> doc = BejsonCore.loadFile(path);                       // null if missing/invalid
BejsonValidator.ValidationResult r = BejsonValidator.validateBejson(doc);  // Map, JSON text, or (obj, true) for a file path
if (!r.valid) for (String e : r.errors) { /* r.errors / r.warnings are public fields, no getters */ }
Map<String, Integer> fm = BejsonCore.getFieldMap(doc);                     // field name -> column index
List<Map<String, Object>> entities = new ArrayList<>();                    // each: {"name": "...", "fields": [...]}
String manifest = MfdbCore.createDatabase(dir, "Shop", entities);          // path of 105a.mfdb.bejson
```

Android: copy the sources or the jar into a module; no permissions are required beyond whatever storage you pass in.
Pass app-private directories (e.g. `context.getFilesDir()`); the library never prompts for paths.

## Verification

`dev/parity/run_parity.sh <path-to-libraries_105/Lib_PY/Core>` regenerates fixtures with the Python reference and runs
ParityJson (152), ParityA (301), ParityF (8000 validator fuzz), ParitySf (84) plus MFDB 1.40 and Chunked-105a/mfdb140
cross-language smokes: all passing. Use a UTF-8 locale (the script sets `LC_ALL=C.UTF-8`).
Open verification gaps and quarantined 104-era drivers: `dev/PORT_STATUS.md`. Deviations: `docs/technical_overview.md`.
