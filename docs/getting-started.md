# Getting Started with BEJSON 105 Java Core

**Domains:** `[global, document, libraries_105, data_bejson]`
**RELATIONAL_ID:** `94b2d8e1-7a40-4c93-b815-2f19d0c6a105`

This guide walks through building `libraries_105_java_core`, integrating it into a Java or Android (API 26+) project, and using its core APIs for BEJSON `105` / `105a` / `105SF` documents, validation, Multi-File Databases (MFDB `1.40`), legacy `104db`, chunking/archives, and concurrency locking.

**Author:** Elton Boehnen · boehnenelton2024@gmail.com · [boehnenelton2024.pages.dev](https://boehnenelton2024.pages.dev) · [github.com/boehnenelton](https://github.com/boehnenelton)

---

## Table of Contents

1. [Requirements](#1-requirements)
2. [Building & Installing](#2-building--installing)
3. [Android Integration (API 26+)](#3-android-integration-api-26)
4. [Working with BEJSON 105 / 105a (`BejsonCore` & `BejsonValidator`)](#4-working-with-bejson-105--105a-bejsoncore--bejsonvalidator)
5. [Working with 105SF Single-File Stores (`SfCore` & `SfValidator`)](#5-working-with-105sf-single-file-stores-sfcore--sfvalidator)
6. [Working with MFDB 1.40 (`MfdbCore` & `MfdbValidator`)](#6-working-with-mfdb-140-mfdbcore--mfdbvalidator)
7. [Chunking & Portable Archives (`BejsonChunking`, `MfdbArchive`, `Mfdb140Archive`)](#7-chunking--portable-archives-bejsonchunking-mfdbarchive-mfdb140archive)
8. [Concurrency Locking & Path Safety (`ResilientPidLock`, `BejsonPathGuard`)](#8-concurrency-locking--path-safety-resilientpidlock-bejsonpathguard)
9. [Running Tests](#9-running-tests)

---

## 1. Requirements

- **Java Development Kit (JDK):** Java 8 or newer (compiled with `--release 8`).
- **Android:** API level 26 (Android 8.0) or higher, or core-library desugaring for `java.nio.file` and `java.util.Base64`.
- **Dependencies:** Zero third-party libraries. Logging uses `java.util.logging`.

---

## 2. Building & Installing

### Clone and Build a JAR

```bash
git clone https://github.com/boehnenelton/BEJSON_105_Java.git
cd BEJSON_105_Java
gradle jar
```

The output JAR is generated at:

```text
build/libs/libraries_105_java_core-1.0.2.jar
```

### Compile Without Gradle

```bash
mkdir -p build/classes
javac --release 8 -Xlint:all,-options,-serial -d build/classes $(find src/main -name '*.java')
jar cf libraries_105_java_core-1.0.2.jar -C build/classes .
```

### Add to Your Project

- **JAR dependency:** Copy `libraries_105_java_core-1.0.2.jar` into `libs/` and add:
  ```groovy
  dependencies {
      implementation files('libs/libraries_105_java_core-1.0.2.jar')
  }
  ```
- **Gradle subproject:**
  ```groovy
  // settings.gradle
  include ':bejson-core-java-105'
  project(':bejson-core-java-105').projectDir = file('../BEJSON_105_Java')

  // build.gradle
  dependencies {
      implementation project(':bejson-core-java-105')
  }
  ```

---

## 3. Android Integration (API 26+)

`libraries_105_java_core` contains no `android.*`, `javax.*`, or `java.awt` imports. To use it safely on Android:

1. Ensure `minSdk 26` (or enable `coreLibraryDesugaring` in your Android module if targeting a lower API level).
2. Pass app-private directories (for example `context.getFilesDir().getAbsolutePath()`) to `BejsonCore`, `MfdbCore`, and `MfdbArchive`.
3. `ResilientPidLock` automatically resolves the process ID via `ProcessHandle`, `android.os.Process` (reflection), or `/proc/self`.

```java
File appDataDir = new File(context.getFilesDir(), "bejson_105_store");
String manifestPath = MfdbCore.createDatabase(appDataDir.getAbsolutePath(), "AppStore", entities);
```

---

## 4. Working with BEJSON 105 / 105a (`BejsonCore` & `BejsonValidator`)

In Format `105` / `105a`, `record_uuid` is implicit at column `0` of every row. Do not declare `record_uuid` in `Fields` and do not pass it into `addRecord105`.

### Create, Mutate, Query, and Persist

```java
import com.boehnenelton.bejson.core105.BejsonCore;
import com.boehnenelton.bejson.core105.BejsonValidator;
import com.boehnenelton.bejson.core105.Json;

import java.util.List;
import java.util.Map;

public class DocumentExample {
    public static void main(String[] args) {
        // 1. Create an empty BEJSON 105a document and stamp fields with field_uuid
        Map<String, Object> doc = BejsonCore.create105a("Checklist", Json.arr(), Json.arr());
        BejsonCore.defineField(doc, "title", "string");
        BejsonCore.defineField(doc, "done", "boolean");

        // 2. Add records (record_uuid is automatically minted at column 0)
        String firstUuid = BejsonCore.addRecord105(doc, Json.arr("Write documentation", Boolean.FALSE));
        BejsonCore.addRecord105(doc, Json.arr("Run parity suite", Boolean.TRUE));

        // 3. Update, filter, and sort
        BejsonCore.updateField(doc, 0, "done", Boolean.TRUE);
        List<Object> pending = BejsonCore.filterRows(doc, "done", Boolean.FALSE);
        System.out.println("Pending count: " + pending.size() + ", first UUID: " + firstUuid);
        BejsonCore.sortByField(doc, "title", false);

        // 4. Verify 105 integrity and validate before writing
        Map<String, Object> integrity = BejsonCore.verify105Integrity(doc);
        BejsonValidator.ValidationResult res = BejsonValidator.validateBejson(doc);
        if (!res.valid) {
            for (String err : res.errors) {
                System.err.println("Validation error: " + err);
            }
            return;
        }

        // 5. Atomic write (strips transient _bejson_field_map cache automatically)
        BejsonCore.atomicWrite("checklist.105a.bejson", doc);

        // 6. Load from disk and use O(1) field map (returns row positions with offset applied)
        Map<String, Object> loaded = BejsonCore.loadFile("checklist.105a.bejson");
        Map<String, Integer> fm = BejsonCore.getFieldMap(loaded);
        int titleCol = fm.get("title");
        System.out.println("First row title: " + Json.asList(Json.asList(loaded.get("Values")).get(0)).get(titleCol));
    }
}
```

### Validating Strings and Files

```java
// Validate a JSON string
BejsonValidator.ValidationResult strRes = BejsonValidator.validateBejson(jsonText);

// Validate a file on disk (pass isFile = true)
BejsonValidator.ValidationResult fileRes = BejsonValidator.validateBejson("checklist.105a.bejson", true);
```

---

## 5. Working with 105SF Single-File Stores (`SfCore` & `SfValidator`)

`105SF` stores multiple UUID-tracked entities inside a single document. Always use `SfCore.sfCoreGetFieldMap(doc)` rather than `BejsonCore.getFieldMap(doc)` (which throws `E_FORMAT_UNSUPPORTED` for `105SF`).

```java
import com.boehnenelton.bejson.core105.SfCore;

import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class SfExample {
    public static void main(String[] args) {
        Map<String, List<Map<String, Object>>> entities = new LinkedHashMap<>();
        entities.put("Notes", Arrays.asList(
                SfCore.sfCoreDefineField("title", "string"),
                SfCore.sfCoreDefineField("body", "string")
        ));

        Map<String, Object> doc = SfCore.sfCoreCreateDocument(entities);

        Map<String, Object> record = new HashMap<>();
        record.put("title", "Release Checklist");
        record.put("body", "Verify parity suite before tagging.");
        String uuid = SfCore.sfCoreAddRecord(doc, "Notes", record);

        Map<String, Object> fetched = SfCore.sfCoreGetByUuid(doc, "Notes", uuid);
        System.out.println("Loaded note: " + fetched.get("title"));

        SfCore.sfCoreAtomicWrite("notes.105sf.bejson", doc, true);
    }
}
```

---

## 6. Working with MFDB 1.40 (`MfdbCore` & `MfdbValidator`)

An MFDB `1.40` database consists of a root manifest (`105a.mfdb.bejson`) and one BEJSON `105` entity file per table.

```java
import com.boehnenelton.bejson.core105.Json;
import com.boehnenelton.bejson.core105.MfdbCore;
import com.boehnenelton.bejson.core105.MfdbValidator;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public class MfdbExample {
    public static void main(String[] args) {
        // 1. Define entity schemas
        List<Map<String, Object>> entities = new ArrayList<>();

        Map<String, Object> users = Json.obj();
        users.put("name", "Users");
        users.put("fields", Json.arr(
                field("username", "string")
        ));
        entities.add(users);

        Map<String, Object> orders = Json.obj();
        orders.put("name", "Orders");
        orders.put("fields", Json.arr(
                fkField("user_uuid_fk", "string", "Users", "restrict"),
                field("total", "number")
        ));
        entities.add(orders);

        // 2. Create database on disk (returns path to 105a.mfdb.bejson)
        String manifest = MfdbCore.createDatabase("./shop_db", "Shop", entities);
        MfdbCore.enableRefIntegrity(manifest);

        // 3. Insert records (locks internally; do not wrap in an extra lock)
        Map<String, Object> userDoc = MfdbCore.addEntityRecord(manifest, "Users", Json.arr("alice"));
        List<Object> userRows = Json.asList(userDoc.get("Values"));
        String aliceUuid = (String) Json.asList(userRows.get(userRows.size() - 1)).get(0);

        MfdbCore.addEntityRecord(manifest, "Orders", Json.arr(aliceUuid, 49.95));

        // 4. Validate entire database (manifest + all entity files + FK integrity)
        MfdbValidator.MfdbValidationResult check = MfdbValidator.validateMfdbDatabase(manifest, true);
        if (!check.valid) {
            throw new IllegalStateException(String.join("; ", check.errors));
        }

        // 5. Deep integrity verification
        List<Map<String, Object>> issues = MfdbCore.deepVerify(manifest);
        System.out.println("Deep verify issues: " + issues.size());
    }

    private static Map<String, Object> field(String name, String type) {
        Map<String, Object> m = Json.obj();
        m.put("name", name);
        m.put("type", type);
        return m;
    }

    private static Map<String, Object> fkField(String name, String type, String targetEntity, String onDelete) {
        Map<String, Object> m = field(name, type);
        m.put("fk_target_entity", targetEntity);
        m.put("fk_on_delete", onDelete);
        return m;
    }
}
```

---

## 7. Chunking & Portable Archives (`BejsonChunking`, `MfdbArchive`, `Mfdb140Archive`)

### Pack and Unpack a Directory (`Chunked-105a`)

```java
Map<String, Object> chunkDoc = BejsonChunking.createChunked105a("./my_project");
BejsonCore.atomicWrite("my_project.chunked.bejson", chunkDoc);

int restoredFiles = BejsonChunking.unchunkChunked105a(chunkDoc, "./restored_project");
```

### Mount and Commit `.mfdb` ZIP Archives (`MfdbArchive`)

```java
String manifestPath = MfdbArchive.mount("shop_backup.mfdb", "./mount_dir");
MfdbCore.addEntityRecord(manifestPath, "Users", Json.arr("bob"));
MfdbArchive.commit("./mount_dir");
MfdbArchive.unmount("./mount_dir");
```

### Mount and Commit `mfdb140` Single-File Containers (`Mfdb140Archive`)

```java
String mountedManifest = Mfdb140Archive.mount("shop.mfdb140.bejson", "./mount_140");
Mfdb140Archive.commit("./mount_140");
Mfdb140Archive.unmount("./mount_140");
```

---

## 8. Concurrency Locking & Path Safety (`ResilientPidLock`, `BejsonPathGuard`)

### Cross-Process Locking

`MfdbCore` acquires locks automatically on writes. For custom multi-step atomic operations, use `ResilientPidLock` in a `try`-with-resources block:

```java
try (ResilientPidLock lock = ResilientPidLock.enter("data/inventory.bejson", 10)) {
    Map<String, Object> doc = BejsonCore.loadFile("data/inventory.bejson");
    BejsonCore.updateField(doc, 0, "stock", 42L);
    BejsonCore.atomicWrite("data/inventory.bejson", doc);
}
```

### Path Traversal & Extraction Limits

```java
// Throws SecurityException / BejsonValidationException if path escapes baseDir
String safeTarget = BejsonPathGuard.safeJoin("/app/data", userRelativePath);

// Configure maximum total extracted bytes for zip/archive operations (default 2 GiB)
BejsonPathGuard.setMaxExtractBytes(64L * 1024L * 1024L);
```

---

## 9. Running Tests

### Hardening Tests (Standalone)

```bash
mkdir -p build/classes build/test
javac --release 8 -Xlint:all,-options,-serial -d build/classes $(find src/main -name '*.java')
javac --release 8 -Xlint:-options -cp build/classes -d build/test $(find src/test -name '*.java')
java -cp build/classes:build/test com.boehnenelton.bejson.core105.HardeningTests
```

### Full Parity Suite (With Python PKG165 Reference)

```bash
./dev/parity/run_parity.sh /path/to/libraries_105/Lib_PY/Core
```

Or via Gradle:

```bash
gradle parityTests -PlibPyCore=/path/to/libraries_105/Lib_PY/Core
```

---

**Author:** Elton Boehnen · boehnenelton2024@gmail.com · [boehnenelton2024.pages.dev](https://boehnenelton2024.pages.dev) · [github.com/boehnenelton](https://github.com/boehnenelton)
