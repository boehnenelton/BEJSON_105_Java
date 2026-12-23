/*
 * File Name:       BejsonCore.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/BejsonCore.java
 * Description:     Port of lib_bejson_Core_bejson_core.py 3.6.0 (the part before SFCoreError): 105 / 105a "Integrity Era"
 *                  document creation and loading, the self-maintaining fingerprint-based field map (105 series and the
 *                  self-validating 104-style map), record_uuid / field_uuid handling, UUID-addressed mutators
 *                  (addRecord105, writeCell, defineField, addField, removeField, deleteRecord), resolveFieldIndex,
 *                  verify105Integrity, transaction batching, strip-on-serialize, atomic write, plus the PKG162 public
 *                  additions absCol / coerceValue / getFieldIndexOrThrow.
 *                  Documents are Map&lt;String,Object&gt; (see Json); Values rows are List&lt;Object&gt;.
 * Format_Scope:    105 | 105a (generic helpers also accept any Map document)
 * VERSION:         3.6.0 (reference 3.6.0)
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   e2710ff7-c829-4789-973a-2701e0a5020a
 *
 * Deviations from the Python reference (all documented in the report):
 *   - create_104 / create_104a / create_104db no longer exist in the 105 Core and are not ported.
 *   - loadFile / loadString return null for JSON that is not an object (Python returns the list/number as is).
 *   - 105SF documents: getFieldMap / getFieldIndex throw E_FORMAT_UNSUPPORTED here; they belong to the SF worker's SfCore.
 *   - addRecord(doc, [record_uuid + values]) reproduces the Python 3.6.0 defect: it calls add_record_105 with an
 *     unsupported record_uuid keyword and therefore raises TypeError in Python; Java throws IllegalArgumentException
 *     with Python's message (IllegalArgumentException == TypeError).
 *   - transaction() is an AutoCloseable (try-with-resources) instead of a context manager.
 *   - getFieldMap() on a 105 document returns the name -> row-position map keyed by String names only.
 *   - Python type-confusion errors (TypeError / KeyError / AttributeError / IndexError) surface as IllegalStateException
 *     (or IllegalArgumentException for TypeError raised by sort) carrying Python's message where practical.
 */
package com.boehnenelton.bejson.core105;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public final class BejsonCore {
    private BejsonCore() { }

    public static final String VERSION = "3.6.0";
    /** BEJSON Release_Version of this core family. */
    public static final int RELEASE_VERSION = 320;
    private static final Logger LOG = Logger.getLogger("lib_bejson_Core_bejson_core");

    /** In-memory field-map cache key; never read back from disk or from a string. */
    public static final String FIELD_MAP_CACHE_KEY = "_bejson_field_map";
    private static final String FIELD_MAP_FP_KEY = "_bejson_field_map_fp";

    /** Registered by SfCore: field map of a 105SF document (null until the SF worker ports it). */
    public interface SfFieldMapHook {
        Map<String, Object> fieldMap(Map<String, Object> doc);
    }

    public static volatile SfFieldMapHook SF_FIELD_MAP_HOOK;

    // ------------------------------------------------------------ errors

    private static BejsonCoreException coreErr(String msg, int code) {
        return new BejsonCoreException(msg, Integer.valueOf(code));
    }

    private static boolean is105(Object fmt) {
        return "105".equals(fmt) || "105a".equals(fmt);
    }

    /** Provenance marker for the 104-style (name -> column index) engine-built map. */
    public static final class FieldMap extends LinkedHashMap<String, Integer> {
        private static final long serialVersionUID = 1L;

        public FieldMap() { super(); }

        public FieldMap(Map<String, Integer> src) { super(src); }
    }

    /**
     * Provenance marker and content of the 105-series field-map cache. As a Map it exposes the Python cache keys
     * by_name, by_uuid, by_name_row, content_hash and fingerprint, so validators and serializers see the same shape.
     */
    public static final class FieldMap105 extends LinkedHashMap<String, Object> {
        private static final long serialVersionUID = 1L;
        /** name -> row position, String names only (what getFieldMap returns). */
        final Map<String, Integer> rowByName = new LinkedHashMap<String, Integer>();
        final Map<Object, Object> byName = new LinkedHashMap<Object, Object>();
        final Map<Object, Object> byUuid = new LinkedHashMap<Object, Object>();
        String contentHash;
        List<Object> fingerprint;

        FieldMap105() { super(); }

        public String contentHash() { return contentHash; }
    }

    // ------------------------------------------------------------ helpers (Python dict semantics)

    /** dict key lookup with Python equality (1 == 1.0 == True), TypeError for unhashable keys. */
    private static Object keyOf(Map<Object, Object> m, Object key) {
        PyOps.hashable(key);
        if (key == null || key instanceof String) return key;
        for (Object k : m.keySet()) {
            if (k != null && !(k instanceof String) && Json.pyEquals(k, key)) return k;
        }
        return key;
    }

    private static Integer pyGet(Map<Object, Object> m, Object key) {
        Object v = m.get(keyOf(m, key));
        return v == null ? null : Integer.valueOf(((Number) v).intValue());
    }

    private static void pyPut(Map<Object, Object> m, Object key, int value) {
        m.put(keyOf(m, key), Long.valueOf(value));
    }

    private static boolean pyHas(Map<Object, Object> m, Object key) {
        return m.containsKey(keyOf(m, key));
    }

    private static Object getOrDefault(Map<String, Object> doc, String key, Object dflt) {
        return doc.containsKey(key) ? doc.get(key) : dflt;
    }

    /** doc.setdefault(key, []) returning the list (AttributeError-like failure when it is not a list). */
    private static List<Object> setdefaultList(Map<String, Object> doc, String key) {
        if (!doc.containsKey(key)) {
            List<Object> l = new ArrayList<Object>();
            doc.put(key, l);
            return l;
        }
        Object v = doc.get(key);
        if (v instanceof List) return Json.asList(v);
        throw new IllegalStateException("'" + PyOps.typeName(v) + "' object has no attribute 'append'");
    }

    /** row.append(None) for a Values row. */
    private static void appendCell(Object row, Object cell) {
        if (!(row instanceof List)) {
            throw new IllegalStateException("'" + PyOps.typeName(row) + "' object has no attribute 'append'");
        }
        Json.asList(row).add(cell);
    }

    private static String newUuid() {
        return UUID.randomUUID().toString();
    }

    // ------------------------------------------------------------ load / write / lock

    /** Discards a persisted field-map cache from a freshly loaded document (untrusted input). */
    public static Object stripPersistedCache(Object doc) {
        if (doc instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) doc;
            if (m.containsKey(FIELD_MAP_CACHE_KEY)) {
                Object v = m.remove(FIELD_MAP_CACHE_KEY);
                if (v != null) LOG.log(Level.WARNING, "[BEJSON_CORE] Discarded persisted {0} (untrusted cache)", FIELD_MAP_CACHE_KEY);
            }
            m.remove(FIELD_MAP_FP_KEY);
        }
        return doc;
    }

    /** Strips any persisted cache first, then warms 105-series documents. */
    private static Object warmOnLoad(Object doc) {
        stripPersistedCache(doc);
        if (doc instanceof Map) {
            Map<String, Object> m = Json.asMap(doc);
            if (is105(m.get("Format_Version")) && m.get("Fields") instanceof List) getFieldMapCache(m);
        }
        return doc;
    }

    /**
     * Loads a BEJSON file (resolves path placeholders). Returns null if missing, unreadable, unparseable, not a JSON
     * object (deviation: Python returns the non-dict value), or when warming the 105 field map fails.
     */
    public static Map<String, Object> loadFile(String path) {
        path = BejsonEnv.resolvePath(path);
        if (path == null || path.isEmpty()) return null;
        try {
            Object doc = warmOnLoad(Json.loads(PyFs.readText(path)));
            return Json.asMap(doc);
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "[BEJSON_CORE] Failed to load {0}: {1}", new Object[] {path, e.getMessage()});
            return null;
        }
    }

    /** Parses a JSON string into a document; null on error (logged) or when the JSON is not an object. */
    public static Map<String, Object> loadString(String content) {
        try {
            return Json.asMap(warmOnLoad(Json.loads(content)));
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "[BEJSON_CORE] Failed to load JSON string: {0}", e.getMessage());
            return null;
        }
    }

    /** Writes a document atomically (temp file, fsync, rename); keys starting with '_' are stripped. */
    public static boolean atomicWrite(String path, Map<String, Object> data) {
        String targetDir = PyFs.dirname(PyFs.abspath(path));
        PyFs.makedirs(targetDir);
        Map<String, Object> clean = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : data.entrySet()) {
            if (!e.getKey().startsWith("_")) clean.put(e.getKey(), e.getValue());
        }
        try {
            byte[] bytes = Json.dumps(clean, 2, true).getBytes(StandardCharsets.UTF_8);
            PyFs.atomicWriteBytes(path, bytes, "tmp", ".tmp");
            return true;
        } catch (RuntimeException e) {
            LOG.log(Level.SEVERE, "[BEJSON_CORE] Atomic write failed for {0}: {1}", new Object[] {path, e.getMessage()});
            return false;
        }
    }

    /** Simple directory lock "<path>.lock"; true when acquired within timeout seconds. */
    public static boolean acquireLock(String filePath, int timeout) {
        File lock = new File(filePath + ".lock");
        long start = System.nanoTime();
        while ((System.nanoTime() - start) / 1e9 < timeout) {
            if (lock.mkdir()) return true;
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    public static boolean acquireLock(String filePath) { return acquireLock(filePath, 10); }

    /** Releases the simple directory lock. */
    public static void releaseLock(String filePath) {
        new File(filePath + ".lock").delete();
    }

    // ------------------------------------------------------------ 104-style field map

    /** Name of a Fields entry for the 104-style map: the map's "name" (default ""), or str() of a non-map entry. */
    static String fieldName(Object fieldDef) {
        if (fieldDef instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) fieldDef;
            if (!m.containsKey("name")) return "";
            Object n = m.get("name");
            if (n == null) return null;
            return n instanceof String ? (String) n : Json.pyStr(n);
        }
        return Json.pyStr(fieldDef);
    }

    /** O(1) provenance + shape + boundary probe for an attached 104-style field map. */
    public static boolean fieldMapIsFresh(Map<String, Object> doc) {
        Object cached = doc.get(FIELD_MAP_CACHE_KEY);
        Object fields = doc.get("Fields");
        if (cached == null || cached.getClass() != FieldMap.class || !(fields instanceof List)) return false;
        List<?> f = (List<?>) fields;
        FieldMap cm = (FieldMap) cached;
        int n = f.size();
        if (cm.size() != n) return false;
        if (n == 0) return true;
        int mid = n >> 1;
        return Integer.valueOf(0).equals(cm.get(fieldName(f.get(0))))
                && Integer.valueOf(mid).equals(cm.get(fieldName(f.get(mid))))
                && Integer.valueOf(n - 1).equals(cm.get(fieldName(f.get(n - 1))));
    }

    /**
     * Returns {field_name: column_index}. 105 / 105a: self-maintaining cache, name -> ROW position (record_uuid offset
     * applied). Any other version: self-validating 104-style map built lazily and cached on the document.
     */
    @SuppressWarnings("unchecked")
    public static Map<String, Integer> getFieldMap(Map<String, Object> doc) {
        Object fmt = doc.get("Format_Version");
        if ("105SF".equals(fmt)) {
            throw coreErr("E_FORMAT_UNSUPPORTED: 105SF field maps are provided by SfCore", BejsonErrors.E_FORMAT_UNSUPPORTED);
        }
        if (is105(fmt)) return getFieldMapCache(doc).rowByName;

        if (fieldMapIsFresh(doc)) return (Map<String, Integer>) doc.get(FIELD_MAP_CACHE_KEY);

        Object fieldsObj = getOrDefault(doc, "Fields", new ArrayList<Object>());
        if (!(fieldsObj instanceof List) || ((List<?>) fieldsObj).isEmpty()) {
            doc.remove(FIELD_MAP_CACHE_KEY);
            return new FieldMap();
        }
        List<Object> fields = (List<Object>) fieldsObj;
        FieldMap fm = new FieldMap();
        for (int i = 0; i < fields.size(); i++) fm.put(fieldName(fields.get(i)), Integer.valueOf(i));
        try {
            doc.put(FIELD_MAP_CACHE_KEY, fm);
        } catch (RuntimeException e) {
            LOG.log(Level.FINE, "[Core] Could not attach field-map cache to document: {0}", e.getMessage());
        }
        return fm;
    }

    /** Column index of one field name via the field-map cache; -1 if absent. */
    public static int getFieldIndex(Map<String, Object> doc, String fieldName) {
        Integer i = getFieldMap(doc).get(fieldName);
        return i == null ? -1 : i.intValue();
    }

    /** Throwing variant of getFieldIndex: BejsonCoreException(E_CORE_FIELD_NOT_FOUND) for an unknown field. */
    public static int getFieldIndexOrThrow(Map<String, Object> doc, String fieldName) {
        int idx = getFieldIndex(doc, fieldName);
        if (idx == -1) throw coreErr("Field not found: " + Json.pyStr(fieldName), BejsonErrors.E_CORE_FIELD_NOT_FOUND);
        return idx;
    }

    // ------------------------------------------------------------ 105 field map cache

    /** Absolute Values-row column for Fields[fieldIdx]: fieldIdx + 1 for 105/105a (record_uuid at col 0), else fieldIdx. */
    public static int absCol(Map<String, Object> doc, int fieldIdx) {
        return fieldIdx + (is105(doc.get("Format_Version")) ? 1 : 0);
    }

    /** First 16 hex digits of sha256(json.dumps(Fields, sort_keys=True)). */
    static String contentHash(Map<String, Object> doc) {
        String raw = Json.dumps(getOrDefault(doc, "Fields", new ArrayList<Object>()), -1, true, true);
        return PyFs.sha256Hex(raw.getBytes(StandardCharsets.UTF_8)).substring(0, 16);
    }

    private static List<Object> probe(Object f) {
        if (f instanceof Map) {
            Map<?, ?> m = (Map<?, ?>) f;
            return Json.arr(m.get("name"), m.get("field_uuid"));
        }
        return Json.arr(f);
    }

    /** O(1) boundary probe of the field layout (version, length, first/mid/last name+uuid). Tuples are modelled as lists. */
    static List<Object> fieldsFingerprint(Map<String, Object> doc) {
        Object fmt = doc.get("Format_Version");
        Object fields = doc.get("Fields");
        if (!(fields instanceof List)) return Json.arr(fmt, Long.valueOf(-1));
        List<?> l = (List<?>) fields;
        int n = l.size();
        if (n == 0) return Json.arr(fmt, Long.valueOf(0));
        List<Object> fp = new ArrayList<Object>();
        fp.add(fmt);
        fp.add(Long.valueOf(n));
        fp.add(fingerprintEntry(l.get(0)));
        fp.add(fingerprintEntry(l.get(n >> 1)));
        fp.add(fingerprintEntry(l.get(n - 1)));
        return fp;
    }

    private static Object fingerprintEntry(Object f) {
        // dict -> (name, field_uuid) tuple; anything else is compared as is, wrapped so tuple != raw value stays distinct
        return f instanceof Map ? Json.arr("T", probe(f)) : Json.arr("V", f);
    }

    /** Builds a fresh 105 field map from the live Fields (does not attach it). */
    @SuppressWarnings("unchecked")
    static FieldMap105 buildFieldMap(Map<String, Object> doc) {
        FieldMap105 fm = new FieldMap105();
        List<Object> fields = PyOps.iter(getOrDefault(doc, "Fields", new ArrayList<Object>()));
        for (int idx = 0; idx < fields.size(); idx++) {
            Object field = fields.get(idx);
            pyPut(fm.byName, PyOps.subKey(field, "name"), idx);
            pyPut(fm.byUuid, PyOps.get(field, "field_uuid"), idx);
        }
        Map<Object, Object> byNameRow = new LinkedHashMap<Object, Object>();
        for (Map.Entry<Object, Object> e : fm.byName.entrySet()) {
            int row = absCol(doc, ((Number) e.getValue()).intValue());
            byNameRow.put(e.getKey(), Long.valueOf(row));
            if (e.getKey() instanceof String) fm.rowByName.put((String) e.getKey(), Integer.valueOf(row));
        }
        fm.contentHash = contentHash(doc);
        fm.fingerprint = fieldsFingerprint(doc);
        fm.put("by_name", fm.byName);
        fm.put("by_uuid", fm.byUuid);
        fm.put("by_name_row", byNameRow);
        fm.put("content_hash", fm.contentHash);
        fm.put("fingerprint", fm.fingerprint);
        return fm;
    }

    /** Rebuilds the cache unless inside an open transaction (then only flags dirty). */
    private static void invalidateCache(Map<String, Object> doc) {
        if (Json.truthy(doc.get("_bejson_txn_active"))) {
            doc.put("_bejson_txn_dirty", Boolean.TRUE);
            return;
        }
        doc.put(FIELD_MAP_CACHE_KEY, buildFieldMap(doc));
    }

    /** 105 field-map cache, rebuilt whenever missing, foreign (not engine-built) or fingerprint-stale. */
    static FieldMap105 getFieldMapCache(Map<String, Object> doc) {
        Object cached = doc.get(FIELD_MAP_CACHE_KEY);
        if (!(cached instanceof FieldMap105) || !Json.pyEquals(((FieldMap105) cached).fingerprint, fieldsFingerprint(doc))) {
            FieldMap105 fresh = buildFieldMap(doc);
            doc.put(FIELD_MAP_CACHE_KEY, fresh);
            return fresh;
        }
        return (FieldMap105) cached;
    }

    /** Open transaction handle: batches N mutations into one field-map rebuild at close(). */
    public static final class Transaction implements AutoCloseable {
        private final Map<String, Object> doc;

        Transaction(Map<String, Object> doc) {
            this.doc = doc;
            doc.put("_bejson_txn_active", Boolean.TRUE);
            doc.put("_bejson_txn_dirty", Boolean.FALSE);
        }

        public Map<String, Object> doc() { return doc; }

        @Override
        public void close() {
            try {
                doc.put("_bejson_txn_active", Boolean.FALSE);
                if (Json.truthy(doc.get("_bejson_txn_dirty"))) doc.put(FIELD_MAP_CACHE_KEY, buildFieldMap(doc));
            } finally {
                doc.remove("_bejson_txn_dirty");
            }
        }
    }

    /** try (BejsonCore.Transaction tx = BejsonCore.transaction(doc)) { ...many mutations... } */
    public static Transaction transaction(Map<String, Object> doc) {
        return new Transaction(doc);
    }

    /** Strip-on-serialize: a shallow copy without runtime keys ('_' and '*' prefix). */
    public static Map<String, Object> serialize(Map<String, Object> doc) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : doc.entrySet()) {
            String k = e.getKey();
            if (!(k.startsWith("_") || k.startsWith("*"))) out.put(k, e.getValue());
        }
        return out;
    }

    static Integer findRowByUuid(Map<String, Object> doc, Object recordUuid) {
        List<Object> values = PyOps.iter(getOrDefault(doc, "Values", new ArrayList<Object>()));
        for (int i = 0; i < values.size(); i++) {
            Object row = values.get(i);
            if (PyOps.len(row) > 0 && Json.pyEquals(PyOps.index(row, 0), recordUuid)) return Integer.valueOf(i);
        }
        return null;
    }

    // ------------------------------------------------------------ factories

    private static List<Object> ensureFields(List<Object> fields) {
        List<Object> out = new ArrayList<Object>();
        for (Object f : fields) {
            if (!(f instanceof Map)) {
                throw new IllegalArgumentException("cannot convert dictionary update sequence element to a sequence");
            }
            Map<String, Object> nf = new LinkedHashMap<String, Object>(Json.asMap(f));
            if (!Json.truthy(nf.get("field_uuid"))) nf.put("field_uuid", newUuid());
            out.add(nf);
        }
        return out;
    }

    private static List<Object> ensureValues(List<Object> values, int fieldCount) {
        List<Object> out = new ArrayList<Object>();
        if (values == null) return out;
        for (Object row : values) {
            List<Object> r = new ArrayList<Object>(PyOps.iter(row));
            if (r.size() == fieldCount) r.add(0, newUuid());
            out.add(r);
        }
        return out;
    }

    private static Map<String, Object> baseDoc(String version, String recordType, List<Object> fields, List<Object> values) {
        List<Object> stamped = ensureFields(fields);
        Map<String, Object> doc = new LinkedHashMap<String, Object>();
        doc.put("Format", "BEJSON");
        doc.put("Format_Version", version);
        doc.put("Format_Creator", "Elton Boehnen");
        doc.put("Records_Type", Json.arr(recordType));
        doc.put("Fields", stamped);
        doc.put("Values", ensureValues(values, stamped.size()));
        return doc;
    }

    /** New BEJSON 105 document; fields get a field_uuid, value rows that omit the record_uuid get one. */
    public static Map<String, Object> create105(String recordType, List<Object> fields, List<Object> values) {
        return Json.asMap(warmOnLoad(baseDoc("105", recordType, fields, values)));
    }

    public static Map<String, Object> create105(String recordType, List<Object> fields) {
        return create105(recordType, fields, null);
    }

    /** New BEJSON 105a document with optional custom top-level header keys (which may override any key, like Python). */
    public static Map<String, Object> create105a(String recordType, List<Object> fields, List<Object> values,
                                                 Map<String, Object> custom) {
        Map<String, Object> doc = baseDoc("105a", recordType, fields, values);
        if (custom != null) doc.putAll(custom);
        return Json.asMap(warmOnLoad(doc));
    }

    public static Map<String, Object> create105a(String recordType, List<Object> fields, List<Object> values) {
        return create105a(recordType, fields, values, null);
    }

    // ------------------------------------------------------------ generic helpers

    public static int getRecordCount(Map<String, Object> doc) {
        return PyOps.len(getOrDefault(doc, "Values", new ArrayList<Object>()));
    }

    /**
     * Appends a row (105-series only). A row of len(Fields) cells goes through addRecord105; a row of len(Fields)+1 cells
     * whose first cell is a non-empty string reproduces the Python defect (TypeError); any other length returns false.
     */
    public static boolean addRecord(Map<String, Object> doc, List<Object> record) {
        Object fmt = doc.get("Format_Version");
        if (!is105(fmt)) {
            throw coreErr("E_FORMAT_UNSUPPORTED: unsupported Format_Version " + Json.pyRepr(fmt) + " (expected '105' or '105a').",
                    BejsonErrors.E_FORMAT_UNSUPPORTED);
        }
        int fc = PyOps.len(getOrDefault(doc, "Fields", new ArrayList<Object>()));
        if (record.size() == fc) {
            addRecord105(doc, new ArrayList<Object>(record));
            return true;
        }
        if (record.size() == fc + 1 && record.get(0) instanceof String && !((String) record.get(0)).isEmpty()) {
            throw new IllegalArgumentException(
                    "bejson_core_add_record_105() got an unexpected keyword argument 'record_uuid'");
        }
        return false;
    }

    /** Removes the row at index; false when out of range. */
    public static boolean removeRecord(Map<String, Object> doc, int index) {
        Object values = getOrDefault(doc, "Values", new ArrayList<Object>());
        int n = PyOps.len(values);
        if (index >= 0 && index < n) {
            if (values instanceof List) {
                Json.asList(values).remove(index);
                return true;
            }
            if (values instanceof Map) throw new IllegalStateException(String.valueOf(index));
            throw new IllegalStateException("'" + PyOps.typeName(values) + "' object has no attribute 'pop'");
        }
        return false;
    }

    /** Sets one cell by (row_index, field_name) at the field map's column (row position on 105). */
    public static boolean updateField(Map<String, Object> doc, int rowIndex, String fieldName, Object value) {
        int idx = getFieldIndex(doc, fieldName);
        if (idx == -1) return false;
        Object values = getOrDefault(doc, "Values", new ArrayList<Object>());
        if (rowIndex >= 0 && rowIndex < PyOps.len(values)) {
            Object row = PyOps.index(values, rowIndex);
            if (!(row instanceof List)) {
                throw new IllegalStateException("'" + PyOps.typeName(row) + "' object does not support item assignment");
            }
            List<Object> r = Json.asList(row);
            if (idx >= r.size()) throw new IllegalStateException("list assignment index out of range");
            r.set(idx, value);
            return true;
        }
        return false;
    }

    /** Rows where field_name equals value (Python == semantics); empty list if the field is unknown. */
    public static List<Object> filterRows(Map<String, Object> doc, String fieldName, Object value) {
        List<Object> out = new ArrayList<Object>();
        int idx = getFieldIndex(doc, fieldName);
        if (idx == -1) return out;
        for (Object row : PyOps.iter(getOrDefault(doc, "Values", new ArrayList<Object>()))) {
            if (Json.pyEquals(PyOps.index(row, idx), value)) out.add(row);
        }
        return out;
    }

    /** Sorts Values in place by one field (null sorts as empty string); stable. */
    public static void sortByField(Map<String, Object> doc, String fieldName, boolean reverse) {
        final int idx = getFieldIndex(doc, fieldName);
        if (idx == -1) return;
        Object valuesObj = PyOps.subKey(doc, "Values");
        if (!(valuesObj instanceof List)) {
            throw new IllegalStateException("'" + PyOps.typeName(valuesObj) + "' object has no attribute 'sort'");
        }
        List<Object> values = Json.asList(valuesObj);
        final Comparator<Object> cmp = PyOps.comparator();
        final boolean rev = reverse;
        // One stable sort; swapping the operands (not negating) matches Python reverse=True, which keeps equal rows in original order.
        Collections.sort(values, new Comparator<Object>() {
            @Override
            public int compare(Object a, Object b) {
                Object x = PyOps.index(a, idx);
                Object y = PyOps.index(b, idx);
                if (x == null) x = "";
                if (y == null) y = "";
                return rev ? cmp.compare(y, x) : cmp.compare(x, y);
            }
        });
    }

    public static void sortByField(Map<String, Object> doc, String fieldName) { sortByField(doc, fieldName, false); }

    /** Cheap presence check: all six mandatory top-level keys exist. */
    public static boolean isValid(Map<String, Object> doc) {
        String[] req = {"Format", "Format_Version", "Format_Creator", "Records_Type", "Fields", "Values"};
        for (String k : req) if (!doc.containsKey(k)) return false;
        return true;
    }

    /** Format_Version (any JSON value) or "unknown". */
    public static Object getVersion(Map<String, Object> doc) {
        return getOrDefault(doc, "Format_Version", "unknown");
    }

    /** {record_count, field_count, version}. */
    public static Map<String, Object> getStats(Map<String, Object> doc) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("record_count", Long.valueOf(getRecordCount(doc)));
        m.put("field_count", Long.valueOf(PyOps.len(getOrDefault(doc, "Fields", new ArrayList<Object>()))));
        m.put("version", getVersion(doc));
        return m;
    }

    // ------------------------------------------------------------ cell typing

    /**
     * Strict cell type check (P4 canonical contract). null passes through; a non-conforming value (including bool as
     * integer, NaN/Inf, strings in numeric columns) raises E_TYPE_MISMATCH (8). Unknown field types are not checked.
     */
    public static Object coerceValue(Object value, Object fieldType) {
        if (value == null) return null;
        String problem = BejsonValidator.typeProblem(value, fieldType);
        if (problem != null) {
            throw coreErr("E_TYPE_MISMATCH: coerce (" + Json.pyStr(fieldType) + "): " + problem, BejsonErrors.E_TYPE_MISMATCH);
        }
        return value;
    }

    private static void checkValueType(Object field, Object value, String where) {
        String problem = BejsonValidator.typeProblem(value, PyOps.get(field, "type"));
        if (problem != null) {
            throw coreErr("E_TYPE_MISMATCH: " + where + " (" + Json.pyStr(PyOps.get(field, "name")) + "): " + problem,
                    BejsonErrors.E_TYPE_MISMATCH);
        }
    }

    // ------------------------------------------------------------ 2.1 hybrid index resolver

    /**
     * Resolves a field's absolute row column by field_uuid, by name, or by a {name, field_uuid} map (both must agree).
     */
    public static int resolveFieldIndex(Map<String, Object> doc, Object fieldTarget) {
        Object fmt = doc.get("Format_Version");
        if (!is105(fmt)) {
            throw coreErr("E_FORMAT_UNSUPPORTED: resolve_field_index requires a 105-series document, got " + Json.pyRepr(fmt),
                    BejsonErrors.E_FORMAT_UNSUPPORTED);
        }
        FieldMap105 fm = getFieldMapCache(doc);
        if (fieldTarget instanceof Map) {
            Map<?, ?> t = (Map<?, ?>) fieldTarget;
            Object name = t.get("name");
            Object fuuid = t.get("field_uuid");
            Integer byName = pyGet(fm.byName, name);
            Integer byUuid = pyGet(fm.byUuid, fuuid);
            if (byName == null || byUuid == null || !byName.equals(byUuid)) {
                throw coreErr("E_FIELD_INTEGRITY_MISMATCH: name=" + Json.pyRepr(name) + " resolves to "
                        + (byName == null ? "None" : byName.toString()) + ", field_uuid=" + Json.pyRepr(fuuid) + " resolves to "
                        + (byUuid == null ? "None" : byUuid.toString()), BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
            }
            return absCol(doc, byName.intValue());
        }
        if (pyHas(fm.byUuid, fieldTarget)) return absCol(doc, pyGet(fm.byUuid, fieldTarget).intValue());
        if (pyHas(fm.byName, fieldTarget)) return absCol(doc, pyGet(fm.byName, fieldTarget).intValue());
        throw coreErr("E_FIELD_INTEGRITY_MISMATCH: unresolvable target " + Json.pyRepr(fieldTarget),
                BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
    }

    // ------------------------------------------------------------ 2.2 dual-key write

    /**
     * Writes newValue into the cell identified by (recordUuid, fieldUuid). expectedRow / expectedCol (nullable) are the
     * caller's last-known coordinates; a mismatch heals instead of failing and sets healed=true.
     * Returns {row, col, healed, field_map_version}.
     */
    public static Map<String, Object> writeCell(Map<String, Object> doc, Object recordUuid, Object fieldUuid, Object newValue,
                                                Integer expectedRow, Integer expectedCol) {
        Object fmt = doc.get("Format_Version");
        if (!is105(fmt)) {
            throw coreErr("E_FORMAT_UNSUPPORTED: write_cell requires a 105-series document, got " + Json.pyRepr(fmt)
                    + ". Use bejson_core_update_field() for 104-series.", BejsonErrors.E_FORMAT_UNSUPPORTED);
        }
        FieldMap105 fm = getFieldMapCache(doc);
        Integer col = pyGet(fm.byUuid, fieldUuid);
        if (col == null) {
            throw coreErr("E_FIELD_INTEGRITY_MISMATCH: unknown field_uuid " + Json.pyRepr(fieldUuid),
                    BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
        }
        Integer row = findRowByUuid(doc, recordUuid);
        if (row == null) {
            throw coreErr("E_RECORD_NOT_FOUND: unknown record_uuid " + Json.pyRepr(recordUuid), BejsonErrors.E_RECORD_NOT_FOUND);
        }
        int absCol = absCol(doc, col.intValue());
        checkValueType(PyOps.index(PyOps.subKey(doc, "Fields"), col.intValue()), newValue,
                "write_cell record " + Json.pyStr(recordUuid));

        boolean healed = false;
        if (expectedRow != null && expectedRow.intValue() != row.intValue()) healed = true;
        if (expectedCol != null && expectedCol.intValue() != absCol) healed = true;

        Object rowObj = PyOps.index(PyOps.subKey(doc, "Values"), row.intValue());
        if (!(rowObj instanceof List)) {
            throw new IllegalStateException("'" + PyOps.typeName(rowObj) + "' object does not support item assignment");
        }
        List<Object> r = Json.asList(rowObj);
        if (absCol >= r.size()) throw new IllegalStateException("list assignment index out of range");
        r.set(absCol, newValue);
        invalidateCache(doc);

        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("row", Long.valueOf(row));
        out.put("col", Long.valueOf(absCol));
        out.put("healed", Boolean.valueOf(healed));
        out.put("field_map_version", ((FieldMap105) doc.get(FIELD_MAP_CACHE_KEY)).contentHash);
        return out;
    }

    public static Map<String, Object> writeCell(Map<String, Object> doc, Object recordUuid, Object fieldUuid, Object newValue) {
        return writeCell(doc, recordUuid, fieldUuid, newValue, null, null);
    }

    // ------------------------------------------------------------ 2.3 field / record adders

    private static void addFieldLegacy104(Map<String, Object> doc, String name, String fieldType) {
        Map<String, Object> f = new LinkedHashMap<String, Object>();
        f.put("name", name);
        f.put("type", fieldType);
        setdefaultList(doc, "Fields").add(f);
        for (Object row : PyOps.iter(getOrDefault(doc, "Values", new ArrayList<Object>()))) appendCell(row, null);
        getFieldMap(doc); // self-validating: fingerprint changed -> rebuilt now
    }

    private static Set<String> keySet(Object fieldsObj, boolean byUuid) {
        Set<String> s = new HashSet<String>();
        for (Object f : PyOps.iter(fieldsObj)) {
            s.add(PyOps.hashKey(byUuid ? PyOps.get(f, "field_uuid") : PyOps.subKey(f, "name")));
        }
        return s;
    }

    private static void checkFieldType(Object fieldType) {
        PyOps.hashable(fieldType);
        if (!(fieldType instanceof String) || !BejsonValidator.VALID_FIELD_TYPES.contains(fieldType)) {
            throw coreErr("E_FIELD_INTEGRITY_MISMATCH: field_type must be one of " + BejsonValidator.sortedTypes() + ", got "
                    + Json.pyRepr(fieldType), BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
        }
    }

    /** Version-dispatched field adder: 104-style appends and pads rows (returns null); 105-series returns the new field_uuid. */
    public static String addField(Map<String, Object> doc, String name, String fieldType) {
        if (!is105(doc.get("Format_Version"))) {
            addFieldLegacy104(doc, name, fieldType);
            return null;
        }
        checkFieldType(fieldType);
        Object fieldsObj = getOrDefault(doc, "Fields", new ArrayList<Object>());
        Set<String> existingNames = keySet(fieldsObj, false);
        Set<String> existingUuids = keySet(fieldsObj, true);
        if (existingNames.contains(PyOps.hashKey(name))) {
            throw coreErr("E_DUPLICATE_FIELD_NAME: " + Json.pyRepr(name) + " already exists", BejsonErrors.E_DUPLICATE_FIELD_NAME);
        }
        String newUuid = newUuid();
        while (existingUuids.contains(PyOps.hashKey(newUuid))) newUuid = newUuid();

        Map<String, Object> f = new LinkedHashMap<String, Object>();
        f.put("name", name);
        f.put("type", fieldType);
        f.put("field_uuid", newUuid);
        setdefaultList(doc, "Fields").add(f);
        for (Object row : PyOps.iter(getOrDefault(doc, "Values", new ArrayList<Object>()))) appendCell(row, null);
        invalidateCache(doc);
        return newUuid;
    }

    /** 105-series record adder (UUID-addressed): values WITHOUT record_uuid; returns the new record_uuid. */
    public static String addRecord105(Map<String, Object> doc, List<Object> values) {
        Object fmt = doc.get("Format_Version");
        if (!is105(fmt)) {
            throw coreErr("E_FORMAT_UNSUPPORTED: add_record_105 requires a 105-series document, got " + Json.pyRepr(fmt)
                    + ". Use bejson_core_add_record() for 104-series.", BejsonErrors.E_FORMAT_UNSUPPORTED);
        }
        Object fieldsObj = getOrDefault(doc, "Fields", new ArrayList<Object>());
        int fc = PyOps.len(fieldsObj);
        if (values.size() != fc) {
            throw coreErr("E_RECORD_LENGTH_MISMATCH: add_record_105 expects " + fc + " values (one per field, WITHOUT record_uuid), got "
                    + values.size(), BejsonErrors.E_RECORD_LENGTH_MISMATCH);
        }
        List<Object> fields = PyOps.iter(fieldsObj);
        for (int j = 0; j < fields.size(); j++) checkValueType(fields.get(j), values.get(j), "add_record_105 value");
        String recordUuid = newUuid();
        List<Object> row = new ArrayList<Object>(values.size() + 1);
        row.add(recordUuid);
        row.addAll(values);
        setdefaultList(doc, "Values").add(row);
        invalidateCache(doc);
        return recordUuid;
    }

    // ------------------------------------------------------------ 2.5 remove_field / delete_record

    /** Version-dispatched field remover (by field_uuid or name on 105-series, by name on 104-style documents). */
    public static void removeField(Map<String, Object> doc, Object fieldTarget) {
        if (!is105(doc.get("Format_Version"))) {
            List<Object> fields = PyOps.iter(getOrDefault(doc, "Fields", new ArrayList<Object>()));
            int col = -1;
            for (int i = 0; i < fields.size(); i++) {
                if (Json.pyEquals(PyOps.get(fields.get(i), "name"), fieldTarget)) { col = i; break; }
            }
            if (col < 0) {
                throw coreErr("E_FIELD_INTEGRITY_MISMATCH: unknown field " + Json.pyRepr(fieldTarget),
                        BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
            }
            fields.remove(col);
            for (Object row : PyOps.iter(getOrDefault(doc, "Values", new ArrayList<Object>()))) {
                if (PyOps.len(row) > col) {
                    if (!(row instanceof List)) throw new IllegalStateException("'" + PyOps.typeName(row) + "' object doesn't support item deletion");
                    Json.asList(row).remove(col);
                }
            }
            return;
        }

        FieldMap105 fm = getFieldMapCache(doc);
        Integer col = pyGet(fm.byUuid, fieldTarget);
        if (col == null) col = pyGet(fm.byName, fieldTarget);
        if (col == null) {
            throw coreErr("E_FIELD_INTEGRITY_MISMATCH: unknown field " + Json.pyRepr(fieldTarget),
                    BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
        }
        int abs = absCol(doc, col.intValue());
        Json.asList(PyOps.subKey(doc, "Fields")).remove(col.intValue());
        for (Object row : PyOps.iter(PyOps.subKey(doc, "Values"))) {
            if (!(row instanceof List)) throw new IllegalStateException("'" + PyOps.typeName(row) + "' object doesn't support item deletion");
            List<Object> r = Json.asList(row);
            if (abs >= r.size()) throw new IllegalStateException("list assignment index out of range");
            r.remove(abs);
        }
        invalidateCache(doc);
    }

    /** 105-series only: removes the row whose record_uuid matches (never by offset). */
    public static void deleteRecord(Map<String, Object> doc, Object recordUuid) {
        Object fmt = doc.get("Format_Version");
        if (!is105(fmt)) {
            throw coreErr("E_FORMAT_UNSUPPORTED: delete_record requires a 105-series document, got " + Json.pyRepr(fmt)
                    + ". Use bejson_core_remove_record() for 104-series.", BejsonErrors.E_FORMAT_UNSUPPORTED);
        }
        Integer row = findRowByUuid(doc, recordUuid);
        if (row == null) {
            throw coreErr("E_RECORD_NOT_FOUND: unknown record_uuid " + Json.pyRepr(recordUuid), BejsonErrors.E_RECORD_NOT_FOUND);
        }
        Json.asList(PyOps.subKey(doc, "Values")).remove(row.intValue());
        invalidateCache(doc);
    }

    // ------------------------------------------------------------ 2.6 read-only integrity verification

    /** Read-only health check for a 105-series document (never writes, never mutates doc). */
    public static Map<String, Object> verify105Integrity(Map<String, Object> doc) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (!is105(doc.get("Format_Version"))) {
            out.put("ok", Boolean.FALSE);
            out.put("reason", "E_FORMAT_UNSUPPORTED");
            out.put("errors", new ArrayList<Object>());
            return out;
        }
        List<Object> errors = BejsonValidator.check105StrictIntegrity(doc);
        FieldMap105 fm = buildFieldMap(doc); // built fresh, cache untouched
        out.put("ok", Boolean.valueOf(errors.isEmpty()));
        out.put("field_count", Long.valueOf(PyOps.len(getOrDefault(doc, "Fields", new ArrayList<Object>()))));
        out.put("record_count", Long.valueOf(PyOps.len(getOrDefault(doc, "Values", new ArrayList<Object>()))));
        out.put("field_map_content_hash", fm.contentHash);
        out.put("errors", errors);
        return out;
    }

    // ------------------------------------------------------------ phase 8: define_field

    /**
     * The sanctioned way to add a field to a 105-series document under construction. Validates eagerly (nothing is
     * appended on failure); returns the generated field_uuid.
     */
    public static String defineField(Map<String, Object> doc, String name, String fieldType, String fkTargetEntity,
                                     String fkOnDelete) {
        Object fmt = doc.get("Format_Version");
        if (!is105(fmt)) {
            throw coreErr("E_FORMAT_UNSUPPORTED: define_field requires a 105-series document, got " + Json.pyRepr(fmt),
                    BejsonErrors.E_FORMAT_UNSUPPORTED);
        }
        checkFieldType(fieldType);
        Object fieldsObj = getOrDefault(doc, "Fields", new ArrayList<Object>());
        Set<String> existingNames = keySet(fieldsObj, false);
        if (existingNames.contains(PyOps.hashKey(name))) {
            throw coreErr("E_DUPLICATE_FIELD_NAME: " + Json.pyRepr(name) + " already exists", BejsonErrors.E_DUPLICATE_FIELD_NAME);
        }
        if (fkOnDelete != null) {
            if (fkTargetEntity == null) {
                throw coreErr("E_FIELD_INTEGRITY_MISMATCH: fk_on_delete requires fk_target_entity to also be set",
                        BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
            }
            if (!fkOnDelete.equals("restrict") && !fkOnDelete.equals("cascade") && !fkOnDelete.equals("null")) {
                throw coreErr("E_FIELD_INTEGRITY_MISMATCH: fk_on_delete must be restrict/cascade/null, got " + Json.pyRepr(fkOnDelete),
                        BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
            }
        }
        String newUuid = newUuid();
        while (keySet(fieldsObj, true).contains(PyOps.hashKey(newUuid))) newUuid = newUuid();

        Map<String, Object> f = new LinkedHashMap<String, Object>();
        f.put("name", name);
        f.put("type", fieldType);
        f.put("field_uuid", newUuid);
        if (fkTargetEntity != null) f.put("fk_target_entity", fkTargetEntity);
        if (fkOnDelete != null) f.put("fk_on_delete", fkOnDelete);
        setdefaultList(doc, "Fields").add(f);
        for (Object row : PyOps.iter(getOrDefault(doc, "Values", new ArrayList<Object>()))) appendCell(row, null);
        invalidateCache(doc);
        return newUuid;
    }

    public static String defineField(Map<String, Object> doc, String name, String fieldType) {
        return defineField(doc, name, fieldType, null, null);
    }
}
