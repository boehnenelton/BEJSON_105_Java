/*
 * File Name:       BejsonValidator.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/BejsonValidator.java
 * Description:     Port of lib_bejson_Core_bejson_validator.py 3.5.0 (the part before SFValidationError): validation of
 *                  BEJSON 105 / 105a documents (JSON string, in-memory document or file). 105 strict integrity
 *                  (field_uuid / record_uuid / Fail-on-Switch), offset-aware row/value checks, advisory UUIDv4 warnings,
 *                  shared cell-type rule (typeProblem). Format_Version 104 / 104a / 104db are NOT valid versions any more
 *                  (the 105 validator's VALID_VERSIONS is {105, 105a, 105SF}); the 104db logic moved to legacy_validator.
 *                  105SF documents are dispatched to the SF validator through SF_HOOK (set by SfValidator).
 * Format_Scope:    105 | 105a (105SF via hook)
 * VERSION:         3.5.0 (reference 3.5.0)
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   f447567f-6bcb-4653-861a-4fd289be9f6e
 *
 * Deviations from the Python reference:
 *   - validate_bejson() on a 105SF document calls SF_HOOK (the SF worker's SfValidator registers it). Without a hook the
 *     document is rejected with "[21] 105SF validation is not available (no SF validator registered)".
 *   - Python exception wording for type-confusion inputs is reproduced through PyOps where practical (same messages).
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

public final class BejsonValidator {
    private BejsonValidator() { }

    public static final String VERSION = "3.5.0";

    public static final Set<String> VALID_VERSIONS =
            Collections.unmodifiableSet(new HashSet<String>(Arrays.asList("105", "105a", "105SF")));
    public static final Set<String> VALID_FIELD_TYPES = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("string", "integer", "number", "boolean", "array", "object")));
    public static final String[] MANDATORY_KEYS =
            {"Format", "Format_Version", "Format_Creator", "Records_Type", "Fields", "Values"};
    public static final Set<String> IN_MEMORY_ONLY_KEYS = Collections.unmodifiableSet(new HashSet<String>(Arrays.asList(
            "_nesting_field_map", "_bejson_field_map_fp", "_bejson_txn_active", "_bejson_txn_dirty")));
    public static final String FIELD_MAP_CACHE_KEY = "_bejson_field_map";
    /** Cap on row/type findings so a huge broken file cannot flood the result. */
    public static final int MAX_SHAPE_ERRORS = 100;

    /** Python: _UUID_V4_RE (re.match). UNIX_LINES so "$" tolerates only a trailing "\n", exactly like Python. */
    private static final Pattern UUID_V4_RE = Pattern.compile(
            "^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$", Pattern.UNIX_LINES);

    /** Registered by the SF validator: returns "[code] message" strings for a 105SF document (empty = valid). */
    public interface SfValidatorHook {
        List<String> validate(Map<String, Object> doc, boolean persisted);
    }

    /** Set by SfValidator when it is ported; null until then. */
    public static volatile SfValidatorHook SF_HOOK;

    /** Port of ValidationResult. */
    public static final class ValidationResult {
        public boolean valid = true;
        public final List<String> errors = new ArrayList<String>();
        public final List<String> warnings = new ArrayList<String>();
        public String currentFile = "";

        public void addError(String message) { valid = false; errors.add(message); }

        public void addWarning(String message) { warnings.add(message); }

        public boolean isValid() { return valid; }
    }

    private static BejsonValidationException err(String msg, int code) {
        return new BejsonValidationException(msg, code);
    }

    /** Step 1: parse the input (JSON string, document map, or file path when isFile). */
    public static Object checkJsonSyntax(Object input, ValidationResult res, boolean isFile) {
        Object text;
        if (isFile) {
            String path = String.valueOf(input);
            if (!PyFs.exists(path)) throw err("File not found: " + input, BejsonErrors.E_FILE_NOT_FOUND);
            text = PyFs.readText(path);
            res.currentFile = path;
        } else {
            text = input;
        }
        if (text instanceof Map) return text;
        try {
            if (!(text instanceof String)) {
                throw new IllegalArgumentException("the JSON object must be str, bytes or bytearray, not " + PyOps.typeName(text));
            }
            return Json.loads((String) text);
        } catch (RuntimeException e) {
            throw err("Invalid JSON: " + e.getMessage(), BejsonErrors.E_INVALID_JSON);
        }
    }

    /** Step 2: mandatory keys, Format, Format_Creator, Format_Version; returns the version. */
    public static String checkMandatoryKeys(Object docObj) {
        Map<String, Object> doc = Json.asMap(docObj);
        if (doc == null) {
            // Python: `key not in doc` -- list membership, str substring, TypeError for numbers/None/bool
            if (docObj instanceof List) throw err("Missing key: " + MANDATORY_KEYS[0], BejsonErrors.E_MISSING_MANDATORY_KEY);
            if (docObj instanceof String) {
                for (String key : MANDATORY_KEYS) {
                    if (!((String) docObj).contains(key)) throw err("Missing key: " + key, BejsonErrors.E_MISSING_MANDATORY_KEY);
                }
                throw new IllegalStateException("string indices must be integers, not 'str'");
            }
            throw new IllegalStateException("argument of type '" + PyOps.typeName(docObj) + "' is not iterable");
        }
        for (String key : MANDATORY_KEYS) {
            if (!doc.containsKey(key)) throw err("Missing key: " + key, BejsonErrors.E_MISSING_MANDATORY_KEY);
        }
        if (!"BEJSON".equals(doc.get("Format"))) throw err("Invalid Format", BejsonErrors.E_INVALID_FORMAT);
        if (!"Elton Boehnen".equals(doc.get("Format_Creator"))) {
            throw err("Invalid Format_Creator: Must be 'Elton Boehnen'", BejsonErrors.E_INVALID_FORMAT);
        }
        Object version = doc.containsKey("Format_Version") ? doc.get("Format_Version") : "";
        PyOps.hashable(version);
        if (!(version instanceof String) || !VALID_VERSIONS.contains(version)) {
            throw err("Invalid version: " + Json.pyStr(version), BejsonErrors.E_INVALID_VERSION);
        }
        return (String) version;
    }

    /** Step 3: Records_Type must be a list holding exactly one type for 105 / 105a. */
    public static void checkRecordsType(Map<String, Object> doc, String version) {
        Object rt = PyOps.subKey(doc, "Records_Type");
        if (!(rt instanceof List)) throw err("Records_Type must be a list", BejsonErrors.E_INVALID_RECORDS_TYPE);
        int count = ((List<?>) rt).size();
        if (version.equals("105") || version.equals("105a")) {
            if (count != 1) {
                throw err("BEJSON " + version + " must have exactly 1 record type. Found " + count + ".",
                        BejsonErrors.E_INVALID_RECORDS_TYPE);
            }
        }
    }

    /** Step 4: Record_Type_Parent is not part of the 105 line (Python returns True immediately). */
    public static boolean checkRecordTypeParent(Map<String, Object> doc, String version) {
        return true;
    }

    /** Step 5: field names / types; returns the field count. */
    public static int checkFieldsStructure(Map<String, Object> doc, String version) {
        Object fieldsObj = PyOps.subKey(doc, "Fields");
        List<Object> fields = PyOps.iter(fieldsObj);
        for (int i = 0; i < fields.size(); i++) {
            Object f = fields.get(i);
            Object fname = PyOps.get(f, "name");
            Object ftype = PyOps.get(f, "type");
            if (!Json.truthy(fname) || !Json.truthy(ftype)) {
                throw err("Field " + i + " missing name or type", BejsonErrors.E_INVALID_FIELDS);
            }
            if (!(fname instanceof String) || ((String) fname).startsWith("_") || "record_uuid".equals(fname)) {
                throw err("Reserved field name collision: '" + Json.pyStr(fname) + "'", BejsonErrors.E_RESERVED_KEY_COLLISION);
            }
            PyOps.hashable(ftype);
            if (!(ftype instanceof String) || !VALID_FIELD_TYPES.contains(ftype)) {
                throw err("Field '" + Json.pyStr(fname) + "' (index " + i + ") has invalid type '" + Json.pyStr(ftype)
                        + "'. Must be exactly one of " + sortedTypes() + " (lowercase).", BejsonErrors.E_INVALID_FIELDS);
            }
            if (version.equals("105a") && (ftype.equals("array") || ftype.equals("object"))) {
                throw err(version + " forbids complex type: " + ftype, BejsonErrors.E_INVALID_FIELDS);
            }
        }
        return PyOps.len(fieldsObj);
    }

    /** sorted(VALID_FIELD_TYPES) as Python's list repr. */
    public static String sortedTypes() {
        List<String> s = new ArrayList<String>(new TreeSet<String>(VALID_FIELD_TYPES));
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < s.size(); i++) {
            if (i > 0) sb.append(", ");
            sb.append('\'').append(s.get(i)).append('\'');
        }
        return sb.append(']').toString();
    }

    /**
     * Single source of truth for 105-series cell typing (Python _bejson_validator_type_problem): null when val
     * conforms to ftype (None always conforms, as does any unknown ftype); otherwise "expected X[, got bool]".
     */
    public static String typeProblem(Object val, Object ftype) {
        if (val == null) return null;
        if ("string".equals(ftype) && !(val instanceof String)) return "expected string";
        if ("integer".equals(ftype) && !Json.isInt(val)) return "expected integer";
        if ("number".equals(ftype)) {
            if (!Json.isNumber(val)) return val instanceof Boolean ? "expected number, got bool" : "expected number";
            if (Json.isFloat(val)) {
                double d = ((Number) val).doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) return "expected finite number";
            }
        }
        if ("boolean".equals(ftype) && !(val instanceof Boolean)) return "expected boolean";
        if ("array".equals(ftype) && !(val instanceof List)) return "expected array";
        if ("object".equals(ftype) && !(val instanceof Map)) return "expected object";
        return null;
    }

    /** Absolute Values-row column of Fields[fieldIdx]: i+1 for 105/105a (record_uuid at col 0). */
    public static int rowCol(Object version, int fieldIdx) {
        return fieldIdx + ("105".equals(version) || "105a".equals(version) ? 1 : 0);
    }

    /** Legacy positional check (no UUID columns); unreachable from validateBejson in the 105 line but kept like Python. */
    public static void checkValues(Map<String, Object> doc, String version, int fieldsCount) {
        Object fields = PyOps.subKey(doc, "Fields");
        List<Object> values = PyOps.iter(PyOps.subKey(doc, "Values"));
        for (int i = 0; i < values.size(); i++) {
            Object recObj = values.get(i);
            if (PyOps.len(recObj) != fieldsCount) throw err("Length mismatch at row " + i, BejsonErrors.E_RECORD_LENGTH_MISMATCH);
            List<Object> record = PyOps.iter(recObj);
            for (int j = 0; j < record.size(); j++) {
                Object f = PyOps.index(fields, j);
                String problem = typeProblem(record.get(j), PyOps.get(f, "type"));
                if (problem != null) {
                    throw err("Type mismatch at row " + i + ", col " + j + " (" + Json.pyStr(PyOps.subKey(f, "name")) + "): "
                            + problem, BejsonErrors.E_TYPE_MISMATCH);
                }
            }
        }
    }

    /** Every field name in Fields must be unique (E_INVALID_FIELDS). */
    public static void checkFieldNamesUnique(Map<String, Object> doc) {
        Set<String> seen = new HashSet<String>();
        Object fieldsObj = doc.containsKey("Fields") ? doc.get("Fields") : new ArrayList<Object>();
        List<Object> fields = PyOps.iter(fieldsObj);
        for (int i = 0; i < fields.size(); i++) {
            Object f = fields.get(i);
            Object name = f instanceof Map ? ((Map<?, ?>) f).get("name") : Json.pyStr(f);
            if (!seen.add(PyOps.hashKey(name))) {
                throw err("Duplicate field name: '" + Json.pyStr(name) + "'", BejsonErrors.E_INVALID_FIELDS);
            }
        }
    }

    /** Reserved in-memory key _bejson_field_map: forbidden when persisted; must match Fields in memory. */
    public static void checkFieldMapCache(Map<String, Object> doc, boolean persisted) {
        if (!doc.containsKey(FIELD_MAP_CACHE_KEY)) return;
        if (persisted) {
            throw err("Reserved key '" + FIELD_MAP_CACHE_KEY + "' must not be persisted (in-memory cache only)",
                    BejsonErrors.E_RESERVED_KEY_COLLISION);
        }
        Object cached = doc.get(FIELD_MAP_CACHE_KEY);
        List<Object> fields = PyOps.iter(PyOps.subKey(doc, "Fields"));
        Map<Object, Object> expected = new LinkedHashMap<Object, Object>();
        for (int i = 0; i < fields.size(); i++) {
            Object f = fields.get(i);
            Object name = f instanceof Map ? ((Map<?, ?>) f).get("name") : Json.pyStr(f);
            PyOps.hashable(name);
            expected.put(name, Long.valueOf(i));
        }
        boolean ok;
        Object fmt = doc.get("Format_Version");
        if (cached instanceof Map && ((Map<?, ?>) cached).containsKey("by_name")
                && ("105".equals(fmt) || "105a".equals(fmt))) {
            ok = Json.pyEquals(((Map<?, ?>) cached).get("by_name"), expected) && expected.size() == fields.size();
        } else {
            ok = cached instanceof Map && Json.pyEquals(cached, expected) && expected.size() == fields.size();
        }
        if (!ok) {
            throw err("In-memory '" + FIELD_MAP_CACHE_KEY + "' does not match Fields (stale or forged)",
                    BejsonErrors.E_RESERVED_KEY_COLLISION);
        }
    }

    /** Step 7: custom top-level keys. */
    public static void checkCustomHeaders(Map<String, Object> doc, String version, boolean persisted) {
        Set<String> mandatory = new HashSet<String>(Arrays.asList(MANDATORY_KEYS));
        for (String key : doc.keySet()) {
            if (mandatory.contains(key) || key.equals("Parent_Hierarchy") || key.equals(FIELD_MAP_CACHE_KEY)) continue;
            if (key.startsWith("_")) {
                if (persisted || !IN_MEMORY_ONLY_KEYS.contains(key)) {
                    throw err("Reserved key collision: '" + key + "' uses the reserved '_' prefix",
                            BejsonErrors.E_RESERVED_KEY_COLLISION);
                }
                continue;
            }
            if (version.equals("105")) {
                throw err("Custom key '" + key + "' forbidden in " + version, BejsonErrors.E_RESERVED_KEY_COLLISION);
            }
        }
    }

    public static void checkCustomHeaders(Map<String, Object> doc, String version) {
        checkCustomHeaders(doc, version, true);
    }

    private static Map<String, Object> finding(String code, String detail) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("code", code);
        m.put("detail", detail);
        return m;
    }

    /**
     * 105 strict integrity: unique non-empty string field_uuid per field (E_INVALID_FIELDS), unique non-empty string
     * record_uuid at row column 0 (E_INVALID_VALUES), the Fail-on-Switch constraint, then the offset-aware row/type
     * findings of check105Values. Returns a list of {"code", "detail"} maps (empty when sound).
     */
    public static List<Object> check105StrictIntegrity(Map<String, Object> doc) {
        List<Object> errors = new ArrayList<Object>();
        Set<String> seenFieldUuids = new HashSet<String>();
        Object fieldsObj = doc.containsKey("Fields") ? doc.get("Fields") : new ArrayList<Object>();
        for (Object field : PyOps.iter(fieldsObj)) {
            Object fuuid = PyOps.get(field, "field_uuid");
            if (!Json.truthy(fuuid) || !(fuuid instanceof String)) {
                errors.add(finding("E_INVALID_FIELDS",
                        "field " + Json.pyRepr(PyOps.get(field, "name")) + " missing a valid field_uuid key"));
            } else if (seenFieldUuids.contains(fuuid)) {
                errors.add(finding("E_INVALID_FIELDS", "duplicate field_uuid " + Json.pyRepr(fuuid)));
            } else {
                seenFieldUuids.add((String) fuuid);
            }
        }

        Set<String> seenRecordUuids = new HashSet<String>();
        Object valuesObj = doc.containsKey("Values") ? doc.get("Values") : new ArrayList<Object>();
        List<Object> values = PyOps.iter(valuesObj);
        for (int i = 0; i < values.size(); i++) {
            Object row = values.get(i);
            Object ruuid = PyOps.len(row) > 0 ? PyOps.index(row, 0) : null;
            if (!Json.truthy(ruuid) || !(ruuid instanceof String)) {
                errors.add(finding("E_INVALID_VALUES", "row " + i + " missing a valid record_uuid at index 0"));
            } else if (seenRecordUuids.contains(ruuid)) {
                errors.add(finding("E_INVALID_VALUES", "duplicate record_uuid " + Json.pyRepr(ruuid) + " at row " + i));
            } else {
                seenRecordUuids.add((String) ruuid);
            }
        }

        // Fail-on-Switch: a 104 file re-headered to 105 without compiling field_uuids must fail loudly here.
        boolean allHaveUuid = true;
        if (Json.truthy(doc.get("Fields"))) {
            for (Object f : PyOps.iter(PyOps.subKey(doc, "Fields"))) {
                if (!containsKey(f, "field_uuid")) { allHaveUuid = false; break; }
            }
        }
        if (!Json.truthy(doc.get("Fields")) || !allHaveUuid) {
            errors.add(finding("E_INVALID_FIELDS",
                    "Format_Version claims 105-series but Fields were never compiled with field_uuid keys -- every field in "
                            + "BEJSON 105/105a requires a UUIDv4 field_uuid"));
        }

        errors.addAll(check105Values(doc));
        return errors;
    }

    /** Python `key in f` for a Fields entry: dict key, str substring, TypeError otherwise. */
    private static boolean containsKey(Object f, String key) {
        if (f instanceof Map) return ((Map<?, ?>) f).containsKey(key);
        if (f instanceof String) return ((String) f).contains(key);
        if (f instanceof List) {
            for (Object x : (List<?>) f) if (Json.pyEquals(x, key)) return true;
            return false;
        }
        throw new IllegalStateException("argument of type '" + PyOps.typeName(f) + "' is not iterable");
    }

    /**
     * 105-series mirror of checkValues: every row exactly len(Fields)+1 cells (the reserved record_uuid column) and every
     * data cell matching its field type; offset-aware. Reports up to MAX_SHAPE_ERRORS findings.
     */
    public static List<Object> check105Values(Map<String, Object> doc) {
        List<Object> errors = new ArrayList<Object>();
        Object version = doc.get("Format_Version");
        Object fieldsObj = doc.containsKey("Fields") ? doc.get("Fields") : new ArrayList<Object>();
        List<Object> fields = new ArrayList<Object>();
        for (Object f : PyOps.iter(fieldsObj)) if (f instanceof Map) fields.add(f);
        int expectedLen = PyOps.len(fieldsObj) + 1;
        Object valuesObj = doc.containsKey("Values") ? doc.get("Values") : new ArrayList<Object>();
        List<Object> values = PyOps.iter(valuesObj);
        for (int i = 0; i < values.size(); i++) {
            if (errors.size() >= MAX_SHAPE_ERRORS) {
                errors.add(finding("E_RECORD_LENGTH_MISMATCH",
                        "further row/type findings suppressed after " + MAX_SHAPE_ERRORS));
                break;
            }
            Object rowObj = values.get(i);
            if (!(rowObj instanceof List) || ((List<?>) rowObj).size() != expectedLen) {
                String actual = rowObj instanceof List ? String.valueOf(((List<?>) rowObj).size()) : PyOps.typeName(rowObj);
                errors.add(finding("E_RECORD_LENGTH_MISMATCH", "Length mismatch at row " + i + ": expected " + expectedLen
                        + " cells (record_uuid + " + (expectedLen - 1) + " fields), got " + actual));
                continue;
            }
            List<?> row = (List<?>) rowObj;
            for (int j = 0; j < fields.size(); j++) {
                Map<?, ?> f = (Map<?, ?>) fields.get(j);
                int col = rowCol(version, j);
                String problem = typeProblem(row.get(col), f.get("type"));
                if (problem != null) {
                    errors.add(finding("E_TYPE_MISMATCH", "Type mismatch at row " + i + ", col " + col + " ("
                            + Json.pyStr(f.get("name")) + "): " + problem));
                }
            }
        }
        return errors;
    }

    /** Advisory only: field_uuid / record_uuid that are not canonical lowercase UUIDv4 strings (warnings, never errors). */
    public static List<String> check105UuidFormat(Map<String, Object> doc) {
        List<String> warnings = new ArrayList<String>();
        Object fieldsObj = doc.containsKey("Fields") ? doc.get("Fields") : new ArrayList<Object>();
        for (Object f : PyOps.iter(fieldsObj)) {
            Object u = f instanceof Map ? ((Map<?, ?>) f).get("field_uuid") : null;
            if (u instanceof String && !((String) u).isEmpty() && !UUID_V4_RE.matcher((String) u).find()) {
                warnings.add("field_uuid " + Json.pyRepr(u) + " on field " + Json.pyRepr(((Map<?, ?>) f).get("name"))
                        + " is not a UUIDv4");
            }
        }
        Object valuesObj = doc.containsKey("Values") ? doc.get("Values") : new ArrayList<Object>();
        List<Object> values = PyOps.iter(valuesObj);
        for (int i = 0; i < values.size(); i++) {
            Object row = values.get(i);
            if (row instanceof List && !((List<?>) row).isEmpty()) {
                Object u = ((List<?>) row).get(0);
                if (u instanceof String && !((String) u).isEmpty() && !UUID_V4_RE.matcher((String) u).find()) {
                    warnings.add("record_uuid " + Json.pyRepr(u) + " at row " + i + " is not a UUIDv4");
                }
            }
        }
        return warnings;
    }

    /** Runs every step and returns a ValidationResult. */
    public static ValidationResult validateBejson(Object inputData, boolean isFile) {
        ValidationResult res = new ValidationResult();
        try {
            Object docObj = checkJsonSyntax(inputData, res, isFile);
            if (docObj instanceof Map && "105SF".equals(((Map<?, ?>) docObj).get("Format_Version"))) {
                boolean persistedSf = isFile || !(inputData instanceof Map);
                SfValidatorHook hook = SF_HOOK;
                if (hook == null) {
                    res.addError("[" + BejsonErrors.E_CORE_INVALID_OPERATION
                            + "] 105SF validation is not available (no SF validator registered)");
                } else {
                    for (String e : hook.validate(Json.asMap(docObj), persistedSf)) res.addError(e);
                }
                return res;
            }
            String version = checkMandatoryKeys(docObj);
            Map<String, Object> doc = Json.asMap(docObj);
            boolean persisted = isFile || !(inputData instanceof Map);
            checkCustomHeaders(doc, version, persisted);
            checkRecordsType(doc, version);
            checkRecordTypeParent(doc, version);
            int fieldsCount = checkFieldsStructure(doc, version);
            checkFieldNamesUnique(doc);
            checkFieldMapCache(doc, persisted);
            if (version.equals("105") || version.equals("105a")) {
                for (Object e : check105StrictIntegrity(doc)) {
                    Map<?, ?> em = (Map<?, ?>) e;
                    res.addError("[" + em.get("code") + "] " + em.get("detail"));
                }
                for (String w : check105UuidFormat(doc)) res.addWarning(w);
            } else {
                checkValues(doc, version, fieldsCount);
            }
        } catch (BejsonValidationException e) {
            res.addError(e.getMessage());
        } catch (RuntimeException e) {
            res.addError("Unexpected validation error: " + e.getMessage());
        }
        return res;
    }

    public static ValidationResult validateBejson(Object inputData) { return validateBejson(inputData, false); }

    /** Human-readable report. */
    public static String getReport(Object inputData, boolean isFile) {
        ValidationResult res = validateBejson(inputData, isFile);
        List<String> lines = new ArrayList<String>();
        lines.add("BEJSON Validation Report");
        lines.add("  File: " + (res.currentFile.isEmpty() ? "<string>" : res.currentFile));
        lines.add("  Valid: " + (res.valid ? "True" : "False"));
        if (!res.errors.isEmpty()) {
            lines.add("  Errors:");
            for (String e : res.errors) lines.add("    - " + e);
        }
        if (!res.warnings.isEmpty()) {
            lines.add("  Warnings:");
            for (String w : res.warnings) lines.add("    - " + w);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < lines.size(); i++) {
            if (i > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        return sb.toString();
    }

    /** Validates a JSON string; throws BejsonValidationException(E_INVALID_FORMAT) on the first error. */
    public static boolean validateString(String jsonString) {
        ValidationResult res = validateBejson(jsonString, false);
        if (!res.valid) throw err(res.errors.get(0), BejsonErrors.E_INVALID_FORMAT);
        return true;
    }

    /** Validates a file; throws on the first error (Python returns True on success). */
    public static boolean validateFile(String filePath) {
        ValidationResult res = validateBejson(filePath, true);
        if (!res.valid) throw err(res.errors.get(0), BejsonErrors.E_INVALID_FORMAT);
        return true;
    }
}
