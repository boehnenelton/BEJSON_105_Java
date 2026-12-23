/*
 * File Name:       LegacyValidator.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/LegacyValidator.java
 * Description:     Port of lib_bejson_Core_legacy_validator.py: deprecated 104db validation and nested-cell validation.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   a608b5a0-8082-40bc-b210-2e004a7af0bb
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Logger;

public final class LegacyValidator {
    private LegacyValidator() { }

    public static final String VERSION = "1.0.0";
    private static final Logger LOG = Logger.getLogger("lib_bejson_Core_legacy_validator");

    public static final String LEGACY_104DB_DEPRECATION_NOTICE =
            "BEJSON 104db is officially DEPRECATED for new projects. It remains debugged and "
            + "maintained here for legacy projects only. Use BEJSON 105SF (single-file) or "
            + "MFDB 1.40 (multi-file) for all new development.";

    static final Set<String> ALLOWED_104DB_TYPES = new HashSet<String>(Arrays.asList("string", "integer", "number", "boolean"));
    private static final Set<String> IN_MEMORY_KEYS = new HashSet<String>(Arrays.asList("_bejson_field_map", "_bejson_field_map_fp"));
    private static final Set<String> NESTED_VALID_VERSIONS = new HashSet<String>(Arrays.asList("105", "105a", "105SF"));

    public static final class LegacyValidationException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public final int code;
        public LegacyValidationException(String message) { this(message, BejsonErrors.E_INVALID_FORMAT); }
        public LegacyValidationException(String message, int code) { super("[" + code + "] " + message); this.code = code; }
    }

    public static final class LegacyValidationResult {
        public boolean valid = true;
        public String formatVersion;
        public final List<String> errors = new ArrayList<String>();
        public final List<String> warnings = new ArrayList<String>();
        LegacyValidationResult(String fv) { this.formatVersion = fv; }
        public boolean isValid() { return valid; }
        public void addError(String m) { valid = false; errors.add(m); }
        public void addWarning(String m) { warnings.add(m); }
    }

    private static String bracket(int code) { return "[" + code + "] "; }

    /** Strict 104db scalar check (bool never accepted as integer/number); null when OK. */
    static String checkScalarType(Object val, String expected) {
        if (val == null) return null;
        if ("string".equals(expected)) {
            if (!(val instanceof String)) return "expected string, got " + PyOps.typeName(val);
        } else if ("boolean".equals(expected)) {
            if (!(val instanceof Boolean)) return "expected boolean, got " + PyOps.typeName(val);
        } else if ("integer".equals(expected)) {
            if (!Json.isInt(val)) return "expected integer, got " + PyOps.typeName(val);
        } else if ("number".equals(expected)) {
            if (!Json.isNumber(val)) return "expected number, got " + PyOps.typeName(val);
            if (Json.isFloat(val)) {
                double d = ((Number) val).doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) return "non-finite float (NaN/Infinity) is prohibited";
            }
        } else {
            return "unsupported 104db field type " + Json.pyRepr(expected);
        }
        return null;
    }

    public static LegacyValidationResult validate104db(Object docObj, boolean emitDeprecationWarning, boolean persisted) {
        LegacyValidationResult res = new LegacyValidationResult("104db");
        if (emitDeprecationWarning) {
            res.addWarning(LEGACY_104DB_DEPRECATION_NOTICE);
            LOG.warning(LEGACY_104DB_DEPRECATION_NOTICE);
        }
        if (!(docObj instanceof Map)) {
            res.addError(bracket(BejsonErrors.E_INVALID_FORMAT) + "104db document must be a JSON object");
            return res;
        }
        Map<String, Object> doc = Json.asMap(docObj);
        if (persisted) {
            for (String k : new TreeSet<String>(IN_MEMORY_KEYS)) {
                if (doc.containsKey(k)) {
                    res.addError(bracket(BejsonErrors.E_INVALID_FORMAT) + "Persisted 104db document must not contain in-memory key " + Json.pyRepr(k));
                }
            }
        }
        if (!Json.pyEquals(doc.get("Format"), "BEJSON")) {
            res.addError(bracket(BejsonErrors.E_INVALID_FORMAT) + "Format must be 'BEJSON', got " + Json.pyRepr(doc.get("Format")));
        }
        if (!Json.pyEquals(doc.get("Format_Version"), "104db")) {
            res.addError(bracket(BejsonErrors.E_INVALID_VERSION) + "Format_Version must be '104db', got " + Json.pyRepr(doc.get("Format_Version")));
        }
        Object creator = doc.get("Format_Creator");
        if (!(creator instanceof String) || PyOps.strip((String) creator).isEmpty()) {
            res.addError(bracket(BejsonErrors.E_INVALID_FORMAT_CREATOR) + "Format_Creator must be a non-empty string");
        }

        Object rtObj = doc.get("Records_Type");
        Set<String> validTypes = new HashSet<String>();
        if (!(rtObj instanceof List) || ((List<?>) rtObj).size() < 2) {
            res.addError(bracket(BejsonErrors.E_INVALID_RECORDS_TYPE) + "104db Records_Type must be a list of at least 2 entity names");
        } else {
            for (Object rt : (List<?>) rtObj) {
                if (!(rt instanceof String) || PyOps.strip((String) rt).isEmpty()) {
                    res.addError(bracket(BejsonErrors.E_INVALID_RECORDS_TYPE) + "Records_Type entries must be non-empty strings, got " + Json.pyRepr(rt));
                } else if (validTypes.contains(rt)) {
                    res.addError(bracket(BejsonErrors.E_INVALID_RECORDS_TYPE) + "Duplicate Records_Type entry " + Json.pyRepr(rt));
                } else {
                    validTypes.add((String) rt);
                }
            }
        }

        Object fObj = doc.get("Fields");
        if (!(fObj instanceof List) || ((List<?>) fObj).size() < 1) {
            res.addError(bracket(BejsonErrors.E_INVALID_FIELDS) + "104db Fields must be a non-empty list");
            return res;
        }
        List<Object> fields = Json.asList(fObj);
        Object f0 = fields.get(0);
        if (!(f0 instanceof Map) || !Json.pyEquals(Json.asMap(f0).get("name"), "Record_Type_Parent")
                || !Json.pyEquals(Json.asMap(f0).get("type"), "string")) {
            res.addError(bracket(BejsonErrors.E_INVALID_RECORD_TYPE_PARENT)
                    + "104db Fields[0] must be {'name': 'Record_Type_Parent', 'type': 'string'}");
        }

        Map<String, Set<String>> perParent = new LinkedHashMap<String, Set<String>>();
        List<String[]> specs = new ArrayList<String[]>(); // name, type, parent(null->null)
        specs.add(new String[] {"Record_Type_Parent", "string", null});
        for (int ci = 1; ci < fields.size(); ci++) {
            Object fd = fields.get(ci);
            if (!(fd instanceof Map)) {
                res.addError(bracket(BejsonErrors.E_INVALID_FIELDS) + "Fields[" + ci + "] must be an object");
                specs.add(new String[] {"", "", null});
                continue;
            }
            Map<String, Object> m = Json.asMap(fd);
            Object fname = m.get("name");
            Object ftype = m.get("type");
            Object fparent = m.get("Record_Type_Parent");
            if (!(fname instanceof String) || PyOps.strip((String) fname).isEmpty()) {
                res.addError(bracket(BejsonErrors.E_INVALID_FIELDS) + "Fields[" + ci + "].name must be a non-empty string");
            } else if ("Record_Type_Parent".equals(fname)) {
                res.addError(bracket(BejsonErrors.E_DUPLICATE_FIELD_NAME) + "Fields[" + ci + "] cannot reuse reserved name 'Record_Type_Parent'");
            }
            if (!(ftype instanceof String) || !ALLOWED_104DB_TYPES.contains(ftype)) {
                res.addError(bracket(BejsonErrors.E_INVALID_FIELDS) + "Fields[" + ci + "] (" + Json.pyRepr(fname) + ") has invalid type "
                        + Json.pyRepr(ftype) + "; allowed: ['boolean', 'integer', 'number', 'string']");
            }
            if (!(fparent instanceof String) || !validTypes.contains(fparent)) {
                res.addError(bracket(BejsonErrors.E_INVALID_RECORD_TYPE_PARENT) + "Fields[" + ci + "] (" + Json.pyRepr(fname)
                        + ") has invalid Record_Type_Parent " + Json.pyRepr(fparent) + "; must be in " + sortedRepr(validTypes));
            } else {
                Set<String> bucket = perParent.get(fparent);
                if (bucket == null) { bucket = new HashSet<String>(); perParent.put((String) fparent, bucket); }
                if (fname instanceof String && bucket.contains(fname)) {
                    res.addError(bracket(BejsonErrors.E_DUPLICATE_FIELD_NAME) + "Duplicate field name " + Json.pyRepr(fname)
                            + " under Record_Type_Parent " + Json.pyRepr(fparent));
                } else if (fname instanceof String) {
                    bucket.add((String) fname);
                }
            }
            specs.add(new String[] {Json.truthy(fname) ? Json.pyStr(fname) : "", Json.truthy(ftype) ? Json.pyStr(ftype) : "",
                    fparent instanceof String ? (String) fparent : null});
        }

        Object vObj = doc.get("Values");
        if (!(vObj instanceof List)) {
            res.addError(bracket(BejsonErrors.E_INVALID_VALUES) + "104db Values must be a list");
            return res;
        }
        int expected = fields.size();
        List<Object> values = Json.asList(vObj);
        for (int ri = 0; ri < values.size(); ri++) {
            Object rowObj = values.get(ri);
            if (!(rowObj instanceof List)) {
                res.addError(bracket(BejsonErrors.E_INVALID_VALUES) + "Values[" + ri + "] must be a list");
                continue;
            }
            List<Object> row = Json.asList(rowObj);
            if (row.size() != expected) {
                res.addError(bracket(BejsonErrors.E_RECORD_LENGTH_MISMATCH) + "Values[" + ri + "] length " + row.size() + " != expected " + expected);
                continue;
            }
            Object rowParent = row.get(0);
            if (!(rowParent instanceof String) || !validTypes.contains(rowParent)) {
                res.addError(bracket(BejsonErrors.E_INVALID_RECORD_TYPE_PARENT) + "Values[" + ri + "][0] (" + Json.pyRepr(rowParent)
                        + ") is not a declared Records_Type entry");
                continue;
            }
            for (int ci = 1; ci < expected; ci++) {
                String[] sp = specs.get(ci);
                Object val = row.get(ci);
                if (!rowParent.equals(sp[2])) {
                    if (val != null) {
                        res.addError(bracket(BejsonErrors.E_INVALID_RECORD_TYPE_PARENT) + "Null-padding violation at row " + ri + ", col " + ci
                                + " (" + Json.pyRepr(sp[0]) + " owned by " + (sp[2] == null ? "None" : Json.pyRepr(sp[2])) + ", row is "
                                + Json.pyRepr(rowParent) + "): expected null, got " + Json.pyRepr(val));
                    }
                } else if (ALLOWED_104DB_TYPES.contains(sp[1])) {
                    String problem = checkScalarType(val, sp[1]);
                    if (problem != null) {
                        res.addError(bracket(BejsonErrors.E_TYPE_MISMATCH) + "Type mismatch at row " + ri + ", col " + ci + " ("
                                + Json.pyRepr(sp[0]) + "): " + problem);
                    }
                }
            }
        }
        return res;
    }

    private static String sortedRepr(Set<String> s) {
        StringBuilder sb = new StringBuilder("[");
        boolean first = true;
        for (String x : new TreeSet<String>(s)) {
            if (!first) sb.append(", ");
            sb.append(Json.pyRepr(x));
            first = false;
        }
        return sb.append(']').toString();
    }

    public static LegacyValidationResult validate104dbString(String jsonStr, boolean emitDeprecationWarning) {
        LegacyValidationResult res = new LegacyValidationResult("104db");
        Object doc;
        try {
            doc = Json.loads(jsonStr);
        } catch (RuntimeException e) {
            res.addError(bracket(BejsonErrors.E_INVALID_JSON) + "Invalid JSON: " + e.getMessage());
            return res;
        }
        return validate104db(doc, emitDeprecationWarning, true);
    }

    public static LegacyValidationResult validate104dbFile(String filePath, boolean emitDeprecationWarning) {
        LegacyValidationResult res = new LegacyValidationResult("104db");
        if (!PyFs.exists(filePath)) {
            res.addError(bracket(BejsonErrors.E_INVALID_JSON) + "File not found: " + filePath);
            return res;
        }
        String raw;
        try {
            raw = PyFs.readText(filePath);
        } catch (RuntimeException e) {
            res.addError(bracket(BejsonErrors.E_INVALID_JSON) + "Failed to read file: " + e.getMessage());
            return res;
        }
        return validate104dbString(raw, emitDeprecationWarning);
    }

    // ------------------------------------------------------------------ nested cell validation

    static List<String> quickValidateNested(Object docObj, boolean[] okOut) {
        List<String> errs = new ArrayList<String>();
        if (!(docObj instanceof Map)) {
            errs.add("Inner value is not a JSON object");
            okOut[0] = false;
            return errs;
        }
        Map<String, Object> doc = Json.asMap(docObj);
        if (!Json.pyEquals(doc.get("Format"), "BEJSON")) errs.add("Format must be 'BEJSON'");
        Object fv = doc.get("Format_Version");
        if (!(fv instanceof String) || !NESTED_VALID_VERSIONS.contains(fv)) {
            errs.add("Format_Version must be one of ['105', '105SF', '105a'], got " + Json.pyRepr(fv));
        }
        Object c = doc.get("Format_Creator");
        if (!(c instanceof String) || PyOps.strip((String) c).isEmpty()) errs.add("Format_Creator must be a non-empty string");
        if ("105SF".equals(fv)) {
            okOut[0] = errs.isEmpty();
            return errs;
        }
        Object fields = doc.get("Fields");
        if (!(fields instanceof List)) errs.add("Fields must be a list");
        Object values = doc.get("Values");
        if (!(values instanceof List)) errs.add("Values must be a list");
        if (fields instanceof List && values instanceof List) {
            int exp = ((List<?>) fields).size() + 1;
            List<?> vs = (List<?>) values;
            for (int i = 0; i < vs.size(); i++) {
                if (!(vs.get(i) instanceof List)) errs.add("Values[" + i + "] is not a list");
                else if (((List<?>) vs.get(i)).size() != exp) errs.add("Values[" + i + "] length " + ((List<?>) vs.get(i)).size() + " != expected " + exp);
            }
        }
        okOut[0] = errs.isEmpty();
        return errs;
    }

    static String checkRecordsTypeConvention(Map<String, Object> inner) {
        Object rt = inner.get("Records_Type");
        if (rt == null) return null;
        if (!(rt instanceof List) || ((List<?>) rt).isEmpty()) {
            return "Inner Records_Type should be a non-empty list, got " + Json.pyRepr(rt);
        }
        return null;
    }

    public static LegacyValidationResult validateNestedCell(Object raw, String outerFieldName) {
        LegacyValidationResult res = new LegacyValidationResult("Nested");
        if (!(raw instanceof String)) {
            res.addError(bracket(BejsonErrors.E_NESTING_INVALID_CELL) + "Nested cell value must be a JSON string");
            return res;
        }
        Object inner;
        try {
            inner = Json.loads((String) raw);
        } catch (RuntimeException e) {
            res.addError(bracket(BejsonErrors.E_NESTING_INVALID_CELL) + "Nested cell is not valid JSON: " + e.getMessage());
            return res;
        }
        boolean[] ok = new boolean[1];
        for (String e : quickValidateNested(inner, ok)) res.addError(bracket(BejsonErrors.E_NESTING_INVALID_CELL) + e);
        if (ok[0] && inner instanceof Map) {
            res.formatVersion = (String) Json.asMap(inner).get("Format_Version");
            String adv = checkRecordsTypeConvention(Json.asMap(inner));
            if (adv != null) res.addWarning(adv);
        }
        return res;
    }
}
