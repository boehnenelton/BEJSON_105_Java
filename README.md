# BEJSON 105 Java Core (`libraries_105_java_core`)

**Domains:** `[global, document, libraries_105, data_bejson]`
**RELATIONAL_ID:** `f2c9b410-81e3-4d72-95a4-6d8e3b105a02`

![License](https://img.shields.io/badge/License-PolyForm--Noncommercial--1.0.0-black)
![Java](https://img.shields.io/badge/Java-8%2B-black)
![Android](https://img.shields.io/badge/Android-API%2026%2B-black)
![Dependencies](https://img.shields.io/badge/Dependencies-0-black)

Pure-Java (Java 8 language level, zero third-party dependencies) implementation of the BEJSON **105 / 105a / 105SF**, **MFDB 1.40**, **Chunked-105a**, and legacy **104db** Core library family, behaviourally matched against the frozen `libraries_105/Lib_PY/Core` (PKG165, Core `3.6.0`, Release `320`) reference. Designed for desktop JVM and Android (API 26+) with no `android.*`, `javax.*`, or `java.awt` dependencies.

> **New to the library?** Start with the step-by-step **[Getting Started Guide](docs/getting-started.md)**.

![Figure 1: BEJSON 105 Java Core System Architecture & Overview](images/banner_420.png)
*_Figure 1: BEJSON 105 Java Core System Architecture & Overview_*

## Table of Contents

- [Prerequisites & Setup](#prerequisites--setup)
- [Installation & Quick Start](#installation--quick-start)
- [Core Features & Usage](#core-features--usage)
- [Module Reference](#module-reference)
- [System Architecture](#system-architecture)
- [Technical Specifications & Error Codes](#technical-specifications--error-codes)
- [Testing & Verification](#testing--verification)
- [Documentation & License](#documentation--license)

---

## Prerequisites & Setup

| Requirement | Minimum Version | Notes |
|---|---|---|
| **Java** | Java 8 (`1.8`) | Compiles with `--release 8`; tested on OpenJDK 21 |
| **Android** | API 26 (Android 8.0) | Uses `java.nio.file` and `java.util.Base64` (or core-library desugaring below API 26) |
| **Gradle** | Optional | Standard `java-library` build (`build.gradle`); `javac` works standalone |
| **Runtime Dependencies** | None (`0`) | Uses only the Java standard library and `java.util.logging` |

For Android apps, pass app-private storage directories (such as `context.getFilesDir().getAbsolutePath()`) into the library. No storage permissions are required beyond the directory you supply, and the library never prompts for paths.

---

## Installation & Quick Start

### Option 1: Build a JAR with Gradle

```bash
git clone https://github.com/boehnenelton/BEJSON_105_Java.git
cd BEJSON_105_Java
gradle jar
```

The compiled artifact is written to `build/libs/libraries_105_java_core-1.0.2.jar`. Copy it into your application's `libs/` directory and add it to your Gradle dependencies:

```groovy
dependencies {
    implementation files('libs/libraries_105_java_core-1.0.2.jar')
}
```

### Option 2: Include as a Gradle Subproject

Reference the repository as a Gradle subproject in `settings.gradle` and `build.gradle`:

```groovy
// settings.gradle
include ':bejson-core-java-105'
project(':bejson-core-java-105').projectDir = file('path/to/BEJSON_105_Java')

// app/build.gradle
dependencies {
    implementation project(':bejson-core-java-105')
}
```

### Minimal Example

```java
import com.boehnenelton.bejson.core105.BejsonCore;
import com.boehnenelton.bejson.core105.BejsonValidator;
import com.boehnenelton.bejson.core105.Json;

import java.util.List;
import java.util.Map;

public class QuickStart {
    public static void main(String[] args) {
        Map<String, Object> doc = BejsonCore.create105a("Task", Json.arr(), Json.arr());
        BejsonCore.defineField(doc, "title", "string");

        // record_uuid is implicit at column 0 in Format 105/105a
        String recordUuid = BejsonCore.addRecord105(doc, Json.arr("Initial Entry"));

        BejsonValidator.ValidationResult result = BejsonValidator.validateBejson(doc);
        if (!result.valid) {
            throw new IllegalStateException(String.join("; ", result.errors));
        }

        BejsonCore.atomicWrite("tasks.105a.bejson", doc);
        Map<String, Object> loaded = BejsonCore.loadFile("tasks.105a.bejson");
        Map<String, Integer> fieldMap = BejsonCore.getFieldMap(loaded);
        System.out.println("UUID: " + recordUuid + ", title column index: " + fieldMap.get("title"));
    }
}
```

---

## Core Features & Usage

- **Integrity Era BEJSON 105 / 105a CRUD (`BejsonCore`)**: Implicit column-0 `record_uuid` rows, `field_uuid`-stamped field definitions (`defineField`), `writeCell`, `verify105Integrity`, transactions, cached `_bejson_field_map` resolution (offset applied, stripped before disk writes), and atomic persistence.
- **Single-File Multi-Entity `105SF` (`SfCore`, `SfValidator`)**: Create, query, update, and delete multiple UUID-tracked entities inside a single `.105sf.bejson` store with typed `SfCore.SfFieldMap` caching and validate-before-write atomic persistence.
- **Strict Structural Validation (`BejsonValidator`, `BejsonSchema`, `BejsonParse`)**: Validate JSON syntax, mandatory envelope keys, `field_uuid` headers, row lengths, custom headers, and schema definitions.
- **Multi-File Databases (`MfdbCore`, `MfdbValidator`)**: Create and query `105a.mfdb.bejson` manifests and Format `105` entity files with explicit FK integrity (`enableRefIntegrity`), cascade handling, in-memory indexes, joins, `deepVerify`, and `smartRepair`.
- **Legacy `104db` & Nesting (`LegacyCore`, `LegacyValidator`)**: Read/write support for legacy `104db` documents and recursive nested sub-table operations.
- **Chunking & Portable Archives (`BejsonChunking`, `MfdbArchive`, `Mfdb140Archive`, `SecureZip`)**: Pack/unpack `Chunked-105a` directories and mount, resurrect, validate, or commit `.mfdb` ZIP and `mfdb140` single-file containers.
- **Concurrency & Path Safety (`ResilientPidLock`, `BejsonPathGuard`, `BejsonEnv`)**: Cross-process `mkdir` PID locking with stale-lock recovery, zip-slip protection, symlink-safe directory walks, and bounded archive extraction (`2 GiB` / `100,000` entries by default).

See **[docs/getting-started.md](docs/getting-started.md)** for full runnable walkthroughs of each subsystem.

---

## Module Reference

All classes reside in package `com.boehnenelton.bejson.core105`:

| Java Class | Python Counterpart | Responsibility |
|---|---|---|
| `Json`, `PyFs`, `PyOps` | Python `json`, `os`, builtins | Byte-identical JSON serialization/errors, atomic file I/O, Python comparison/hash semantics |
| `BejsonErrors`, `BejsonCoreException`, `BejsonValidationException`, `BejsonOSError` | `bejson_errors` | Numeric error codes (`E_*`) and exception hierarchy |
| `BejsonCore`, `ResilientPidLock` | `bejson_core` (`3.6.0`) | Format `105`/`105a` CRUD, `field_uuid` stamping, field map cache, atomic write, PID directory locking |
| `SfCore`, `SfValidator` | `bejson_core` / `bejson_validator` (`105SF`) | Multi-entity single-file `105SF` store CRUD, typed `SfFieldMap`, validation, atomic write |
| `BejsonValidator`, `BejsonSchema`, `BejsonParse` | `bejson_validator`, `bejson_schema`, `bejson_parse` | Structural/105 integrity validation, schema helpers, and text-to-BEJSON extraction |
| `BejsonEnv`, `BejsonPathGuard`, `SecureZip` | `bejson_env`, `bejson_path_guard`, `secure_zip` | Environment overlay (`getenv`/`setenv`), path traversal guards, extraction budgets, safe ZIP handling |
| `LegacyCore`, `LegacyValidator` | `legacy_core`, `legacy_validator` | Legacy `104db` CRUD and recursive nested sub-table validation/operations |
| `BejsonChunking`, `Mfdb140Archive` | `bejson_chunking` (`1.9.1`) | `Chunked-105a` packing/unpacking, `mfdb140` container validation, sticky mount/commit |
| `MfdbCore`, `MfdbArchive`, `MfdbCoreException` | `mfdb_core` (`3.1.0`) | MFDB `1.40` CRUD, FK integrity (`restrict`/`cascade`/`null`), indexing, joins, ZIP archive mount/commit |
| `MfdbValidator` | `mfdb_validator` (`2.4.1`) | Manifest (`105a.mfdb.bejson`), entity, FK, and `mfdb140` archive validation |

Out of scope (Python-only tooling not ported): `md_to_html`, `provider`, `static_backend`, `state_management`, `list_validator`, `104db_parser`, and `cli/`.

---

## System Architecture

```text
+-------------------------------------------------------------------+
|                   Application / Android Layer                     |
+-------------------------------------------------------------------+
        |                       |                       |
        v                       v                       v
+---------------+     +-------------------+     +-------------------+
|  BejsonCore   |     |     MfdbCore      |     |  BejsonChunking   |
|  SfCore       |     |   MfdbValidator   |     |   MfdbArchive     |
|BejsonValidator|     |    LegacyCore     |     |  Mfdb140Archive   |
+---------------+     +-------------------+     +-------------------+
        |                       |                       |
        +-----------------------+-----------------------+
                                |
                                v
+-------------------------------------------------------------------+
|        Support, Concurrency & Path Safety Layer                   |
|  Json  |  PyFs  |  PyOps  |  ResilientPidLock  |  BejsonPathGuard |
|  SecureZip  |  BejsonEnv  |  BejsonErrors  |  BejsonParse         |
+-------------------------------------------------------------------+
```

1. **Deterministic JSON Layer (`Json`)**: Reproduces Python's `json.dumps(..., indent=2, ensure_ascii=True)` escaping (including `U+007F`), float representation, arbitrary-size integers, and `JsonParseException` line/column messages, with a `MAX_DEPTH = 256` recursion guard.
2. **Atomic Persistence & Locking (`PyFs`, `ResilientPidLock`)**: Writes go to an adjacent temporary file and commit via `Files.move(..., ATOMIC_MOVE, REPLACE_EXISTING)`. Concurrent mutations acquire a `mkdir`-based lock directory containing `lock_meta.json` (`{pid, timestamp, token}`) with stale-lock recovery.
3. **Path & Archive Hardening (`BejsonPathGuard`, `SecureZip`)**: Enforces `safeJoin` root containment, rejects `file_path` escapes, skips symlinks during walks/copies, and caps archive extraction bytes (`2 GiB`) and entry counts (`100,000`).

---

## Technical Specifications & Error Codes

### Canonical BEJSON 105a Envelope

```json
{
  "Format": "BEJSON",
  "Format_Version": "105a",
  "Format_Creator": "Elton Boehnen",
  "Records_Type": ["Task"],
  "Fields": [
    {"name": "title", "type": "string", "field_uuid": "<uuid-v4>"}
  ],
  "Values": [
    ["<record-uuid-v4>", "Initial Entry"]
  ]
}
```

### Error Code Ranges (`BejsonErrors`)

| Range | Domain | Notes |
|---|---|---|
| `1` – `29` | Core Format, Validation & Runtime | Syntax, envelope keys, type checks, field lookup, atomic write failures |
| `30` – `49` | MFDB Validation | Manifest, entity, bidirectional links, FK validation |
| `50` – `79` | MFDB Core & Archives | Manifest/entity CRUD, locking, archive mount/commit errors |
| `110` – `114` | Format `105` Schema Constraints | Integrity Era `105`/`105a` schema enforcement |
| `130` – `139` | Nested Sub-Tables (`LegacyCore`) | Nesting depth, circular ref, invalid query path |

---

## Testing & Verification

### 1. Standalone Hardening Tests (23 Checks)

Compile and run `HardeningTests` without any external Python reference:

```bash
mkdir -p build/classes build/test
javac --release 8 -Xlint:all,-options,-serial -d build/classes $(find src/main -name '*.java')
javac --release 8 -Xlint:-options -cp build/classes -d build/test $(find src/test -name '*.java')
java -cp build/classes:build/test com.boehnenelton.bejson.core105.HardeningTests
```

### 2. Full Python-Oracle Parity Suite

Run the full parity harness against `libraries_105/Lib_PY/Core` (requires UTF-8 locale; `run_parity.sh` sets `LC_ALL=C.UTF-8`):

```bash
./dev/parity/run_parity.sh /path/to/libraries_105/Lib_PY/Core
```

Or via Gradle:

```bash
gradle parityTests -PlibPyCore=/path/to/libraries_105/Lib_PY/Core
```

Verified oracle suites (`dev/PORT_STATUS.md`): `HardeningTests` (23), `ParityJson` (152), `ParityA` (301), `ParityF` (8,000), `ParitySf` (84), `ParityCore105Ops` (3,000), `ParityLegacy` (700), `ParityMfdb` (300 / 800 stress), `ParityE` (110), `ParityG` (3,500), `ParityChunk` (110), plus MFDB `1.40` and `Chunked-105a` / `mfdb140` cross-language smokes.

---

## Documentation & License

- **[Getting Started Guide](docs/getting-started.md)** — Installation, Gradle/Android integration, and runnable API walkthroughs
- **[Technical Overview](docs/technical_overview.md)** — Design notes, parity coverage breakdown, and documented deviations from Python
- **[Port Status](dev/PORT_STATUS.md)** — Module coverage, verified oracle counts, and open gaps
- **[Change Log](dev/change-log.md)** — Version history
- **[License](LICENSE)** — Licensed under **PolyForm Noncommercial License 1.0.0** (`PolyForm-Noncommercial-1.0.0`)

**Author:** Elton Boehnen · boehnenelton2024@gmail.com · [boehnenelton2024.pages.dev](https://boehnenelton2024.pages.dev) · [github.com/boehnenelton](https://github.com/boehnenelton)
