/*
 * File Name:       SfValidator.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/SfValidator.java
 * Description:     Port of the 105SF section of lib_bejson_Core_bejson_validator.py (PKG165): validateSfDocument,
 *                  validateSfFile, sfValidatorCheckReferentialIntegrity, isValidUuid4, matchesType. Registers itself as
 *                  BejsonValidator.SF_HOOK so validateBejson() dispatches 105SF documents here.
 * Format_Scope:    105SF
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   5b1e0c52-3a7d-4f1b-9d44-2c6a8f9e7d01
 *
 * Deviations from Python (type-confusion inputs only): unhashable values used as set members (e.g. a list as a field
 * "type") are treated as "not in set" instead of raising TypeError; non-finite JSON constants in files are rejected
 * by a post-parse scan (wording of the parse error differs).
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

public final class SfValidator {
    private SfValidator() {}

    public static final Set<String> HEADER_KEYS = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("Format", "Format_Version", "Format_Creator", "Records_Type")));
    public static final Set<String> IN_MEMORY_SF_KEYS = Collections.unmodifiableSet(new HashSet<String>(
            Arrays.asList("_bejson_field_map", "_bejson_field_map_fp", "_bejson_txn_active", "_bejson_txn_dirty")));
    public static final Set<String> ALLOWED_TYPES = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("string", "integer", "number", "boolean", "array", "object")));
    public static final Set<String> ALLOWED_FK_ACTIONS = Collections.unmodifiableSet(
            new HashSet<String>(Arrays.asList("restrict", "cascade", "null")));
    public static final Set<String> SUPPORTED_SF_VERSIONS =
            Collections.unmodifiableSet(new HashSet<String>(Arrays.asList("105SF")));
    /** re.compile(r"^[A-Za-z][A-Za-z0-9_]*$").match: "$" tolerates one trailing "\n" (UNIX_LINES). */
    public static final Pattern ENTITY_NAME_RE = Pattern.compile("^[A-Za-z][A-Za-z0-9_]*$", Pattern.UNIX_LINES);
    private static final Pattern UUID4 = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}", Pattern.CASE_INSENSITIVE);

    public static final class SfValidationError {
        public final int code;
        public final String message;
        public final String entity;
        public final Integer row;
        public final String fieldName;

        SfValidationError(int code, String message, String entity, Integer row, String fieldName) {
            this.code = code;
            this.message = message;
            this.entity = entity;
            this.row = row;
            this.fieldName = fieldName;
        }

        @Override public String toString() { return "[" + code + "] " + message; }
    }

    public static final class SfValidationResult {
        public final boolean valid;
        public final String formatVersion;
        public final List<SfValidationError> errors;

        SfValidationResult(boolean valid, String formatVersion, List<SfValidationError> errors) {
            this.valid = valid;
            this.formatVersion = formatVersion;
            this.errors = errors;
        }

        public boolean isValid() { return valid; }
    }

    static {
        BejsonValidator.SF_HOOK = new BejsonValidator.SfValidatorHook() {
            @Override public List<String> validate(Map<String, Object> doc, boolean persisted) {
                List<String> out = new ArrayList<String>();
                for (SfValidationError e : validateSfDocument(doc, persisted, true).errors) out.add("[" + e.code + "] " + e.message);
                return out;
            }
        };
    }

    /** Forces class init so the hook is registered. */
    public static void register() {}

    /** Python _is_valid_uuid4: str(uuid.UUID(v, version=4)) == v.lower(). */
    public static boolean isValidUuid4(Object value) {
        return value instanceof String && UUID4.matcher((String) value).matches();
    }

    /** Python _matches_type. */
    public static boolean matchesType(Object value, String expectedType) {
        if (value == null) return true;
        if ("string".equals(expectedType)) return value instanceof String;
        if ("boolean".equals(expectedType)) return value instanceof Boolean;
        if ("integer".equals(expectedType)) return Json.isInt(value);
        if ("number".equals(expectedType)) {
            if (!Json.isNumber(value)) return false;
            if (value instanceof Double || value instanceof Float) {
                double d = ((Number) value).doubleValue();
                return !Double.isNaN(d) && !Double.isInfinite(d);
            }
            return true;
        }
        if ("array".equals(expectedType)) return value instanceof List;
        if ("object".equals(expectedType)) return value instanceof Map;
        return false;
    }

    private static List<Object> sortedStrings(Set<String> s) {
        List<String> l = new ArrayList<String>(s);
        Collections.sort(l);
        return new ArrayList<Object>(l);
    }

    private static String repr(Object o) { return Json.pyRepr(o); }

    private static SfValidationError err(int code, String msg) { return new SfValidationError(code, msg, null, null, null); }

    private static SfValidationError err(int code, String msg, String ent, Integer row, String field) {
        return new SfValidationError(code, msg, ent, row, field);
    }

    public static SfValidationResult validateSfDocument(Object docObj) { return validateSfDocument(docObj, false, true); }

    @SuppressWarnings("unchecked")
    public static SfValidationResult validateSfDocument(Object docObj, boolean persisted, boolean strictFk) {
        List<SfValidationError> errors = new ArrayList<SfValidationError>();
        if (!(docObj instanceof Map)) {
            errors.add(err(BejsonErrors.E_INVALID_JSON, "Root document must be a JSON object."));
            return new SfValidationResult(false, null, errors);
        }
        Map<String, Object> doc = (Map<String, Object>) docObj;

        if (!"BEJSON".equals(doc.get("Format"))) {
            errors.add(err(BejsonErrors.E_INVALID_FORMAT, "Format must strictly equal 'BEJSON'."));
        }
        if (!"Elton Boehnen".equals(doc.get("Format_Creator"))) {
            errors.add(err(BejsonErrors.E_INVALID_FORMAT_CREATOR, "Format_Creator must strictly equal 'Elton Boehnen'."));
        }

        Object versionObj = doc.get("Format_Version");
        if (!(versionObj instanceof String) || !SUPPORTED_SF_VERSIONS.contains(versionObj)) {
            errors.add(err(BejsonErrors.E_INVALID_VERSION, "SF validator requires Format_Version in "
                    + repr(sortedStrings(SUPPORTED_SF_VERSIONS)) + ", got '" + Json.pyStr(versionObj) + "'."));
            return new SfValidationResult(false, Json.pyStr(versionObj), errors);
        }
        String version = (String) versionObj;

        Object rtObj = doc.get("Records_Type");
        if (!(rtObj instanceof List) || ((List<Object>) rtObj).size() < 2) {
            errors.add(err(BejsonErrors.E_INVALID_RECORDS_TYPE, version + " Records_Type must list at least 2 entities."));
            return new SfValidationResult(false, version, errors);
        }
        List<Object> recordsType = (List<Object>) rtObj;

        Set<String> seenEntities = new HashSet<String>();
        for (Object ent : recordsType) {
            if (!(ent instanceof String) || !ENTITY_NAME_RE.matcher((String) ent).find()) {
                errors.add(err(BejsonErrors.E_SF_INVALID_ENTITY_NAME, "Invalid entity identifier '" + Json.pyStr(ent)
                        + "' in Records_Type (must match ^[A-Za-z][A-Za-z0-9_]*$)."));
            } else if (seenEntities.contains(ent)) {
                errors.add(err(BejsonErrors.E_SF_INVALID_ENTITY_NAME, "Duplicate entity '" + ent + "' in Records_Type."));
            } else {
                seenEntities.add((String) ent);
            }
        }
        if (!errors.isEmpty()) return new SfValidationResult(false, version, errors);

        Set<String> expectedKeys = new HashSet<String>(HEADER_KEYS);
        for (Object ent : recordsType) {
            expectedKeys.add("Fields_" + ent);
            expectedKeys.add("Values_" + ent);
        }
        Set<String> actualKeys = new HashSet<String>(doc.keySet());
        if (!persisted) actualKeys.removeAll(IN_MEMORY_SF_KEYS);
        Set<String> missing = new HashSet<String>(expectedKeys);
        missing.removeAll(actualKeys);
        Set<String> extra = new HashSet<String>(actualKeys);
        extra.removeAll(expectedKeys);
        if (!missing.isEmpty()) {
            errors.add(err(BejsonErrors.E_SF_ENTITY_KEY_MISMATCH, "Missing required keys: " + repr(sortedStrings(missing))));
        }
        if (!extra.isEmpty()) {
            errors.add(err(BejsonErrors.E_SF_ENTITY_KEY_MISMATCH,
                    "Unexpected top-level keys forbidden in " + version + ": " + repr(sortedStrings(extra))));
        }
        if (!missing.isEmpty()) return new SfValidationResult(false, version, errors);

        Set<String> seenFieldUuids = new HashSet<String>();
        // entity -> list of {name, type, fkTarget}
        Map<String, List<String[]>> entitySpecs = new HashMap<String, List<String[]>>();

        for (Object entObj : recordsType) {
            String ent = (String) entObj;
            Object rawFieldsObj = doc.get("Fields_" + ent);
            if (!(rawFieldsObj instanceof List) || ((List<Object>) rawFieldsObj).isEmpty()) {
                errors.add(err(BejsonErrors.E_INVALID_FIELDS, "Fields_" + ent + " must be a non-empty list.", ent, null, null));
                continue;
            }
            List<Object> rawFields = (List<Object>) rawFieldsObj;
            Set<String> seenNames = new HashSet<String>();
            List<String[]> specs = new ArrayList<String[]>();

            for (int idx = 0; idx < rawFields.size(); idx++) {
                Object fo = rawFields.get(idx);
                if (!(fo instanceof Map)) {
                    errors.add(err(BejsonErrors.E_INVALID_FIELDS, "Fields_" + ent + "[" + idx + "] must be an object.", ent, null, null));
                    continue;
                }
                Map<String, Object> fDef = (Map<String, Object>) fo;
                Object fNameObj = fDef.get("name");
                Object fType = fDef.get("type");

                if (!(fNameObj instanceof String) || ((String) fNameObj).isEmpty() || ((String) fNameObj).startsWith("_")) {
                    errors.add(err(BejsonErrors.E_RESERVED_KEY_COLLISION,
                            "Invalid or reserved '_' field name at Fields_" + ent + "[" + idx + "].", ent, null, Json.pyStr(fNameObj)));
                    continue;
                }
                String fName = (String) fNameObj;

                if ("record_uuid".equals(fName)) {
                    errors.add(err(BejsonErrors.E_RESERVED_KEY_COLLISION,
                            "Field 'record_uuid' is implicit at row[0] and forbidden in Fields_" + ent + ".", ent, null, fName));
                    continue;
                }

                if (seenNames.contains(fName)) {
                    errors.add(err(BejsonErrors.E_DUPLICATE_FIELD_NAME,
                            "Duplicate field '" + fName + "' in Fields_" + ent + ".", ent, null, fName));
                } else {
                    seenNames.add(fName);
                }

                if (!(fType instanceof String) || !ALLOWED_TYPES.contains(fType)) {
                    errors.add(err(BejsonErrors.E_INVALID_FIELDS,
                            "Unsupported type '" + Json.pyStr(fType) + "' on '" + ent + "." + fName + "'.", ent, null, fName));
                }

                Object fUuid = fDef.get("field_uuid");
                if (!isValidUuid4(fUuid)) {
                    errors.add(err(BejsonErrors.E_FIELD_INTEGRITY_MISMATCH,
                            "Field '" + ent + "." + fName + "' missing valid UUIDv4 field_uuid.", ent, null, fName));
                } else if (seenFieldUuids.contains(fUuid)) {
                    errors.add(err(BejsonErrors.E_DUPLICATE_FIELD_UUID, "Duplicate document-wide field_uuid '" + fUuid
                            + "' on '" + ent + "." + fName + "'.", ent, null, fName));
                } else {
                    seenFieldUuids.add((String) fUuid);
                }

                Object fkTarget = fDef.get("fk_target_entity");
                Object fkAction = fDef.get("fk_on_delete");
                if (fkTarget != null) {
                    if (!(fkTarget instanceof String) || !seenEntities.contains(fkTarget)) {
                        errors.add(err(BejsonErrors.E_MFDB_FK_TARGET_ENTITY_UNKNOWN, "FK target '" + Json.pyStr(fkTarget)
                                + "' on '" + ent + "." + fName + "' not in Records_Type.", ent, null, fName));
                    }
                    if (!"string".equals(fType)) {
                        errors.add(err(BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE,
                                "FK field '" + ent + "." + fName + "' must have type 'string'.", ent, null, fName));
                    }
                    if (!(fkAction instanceof String) || !ALLOWED_FK_ACTIONS.contains(fkAction)) {
                        errors.add(err(BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE, "FK field '" + ent + "." + fName
                                + "' must declare fk_on_delete in " + repr(sortedStrings(ALLOWED_FK_ACTIONS)) + ".", ent, null, fName));
                    }
                } else if (fkAction != null) {
                    errors.add(err(BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE, "Field '" + ent + "." + fName
                            + "' declares fk_on_delete without fk_target_entity.", ent, null, fName));
                }

                specs.add(new String[] {fName, Json.pyStr(fType), fkTarget == null ? null : Json.pyStr(fkTarget)});
            }
            entitySpecs.put(ent, specs);
        }

        Set<String> seenRecordUuids = new HashSet<String>();
        Map<String, Set<String>> recordUuidsByEntity = new HashMap<String, Set<String>>();
        for (Object e : recordsType) recordUuidsByEntity.put((String) e, new HashSet<String>());
        List<Object[]> fkChecks = new ArrayList<Object[]>();

        for (Object entObj : recordsType) {
            String ent = (String) entObj;
            Object rawValuesObj = doc.get("Values_" + ent);
            if (!(rawValuesObj instanceof List)) {
                errors.add(err(BejsonErrors.E_INVALID_VALUES, "Values_" + ent + " must be a 2D list.", ent, null, null));
                continue;
            }
            List<Object> rawValues = (List<Object>) rawValuesObj;
            List<String[]> specs = entitySpecs.containsKey(ent) ? entitySpecs.get(ent) : new ArrayList<String[]>();
            int expectedWidth = specs.size() + 1;

            for (int rowIdx = 0; rowIdx < rawValues.size(); rowIdx++) {
                Object rowObj = rawValues.get(rowIdx);
                if (!(rowObj instanceof List)) {
                    errors.add(err(BejsonErrors.E_INVALID_VALUES, "Values_" + ent + "[" + rowIdx + "] must be a list.", ent, rowIdx, null));
                    continue;
                }
                List<Object> row = (List<Object>) rowObj;
                if (row.size() != expectedWidth) {
                    errors.add(err(BejsonErrors.E_RECORD_LENGTH_MISMATCH, "Values_" + ent + "[" + rowIdx + "] length "
                            + row.size() + " != expected " + expectedWidth + ".", ent, rowIdx, null));
                    continue;
                }

                Object recUuid = row.get(0);
                if (!isValidUuid4(recUuid)) {
                    errors.add(err(BejsonErrors.E_RECORD_NOT_FOUND,
                            "Values_" + ent + "[" + rowIdx + "][0] invalid UUIDv4 record_uuid.", ent, rowIdx, null));
                } else if (seenRecordUuids.contains(recUuid)) {
                    errors.add(err(BejsonErrors.E_SF_DUPLICATE_RECORD_UUID, "Duplicate document-wide record_uuid '" + recUuid
                            + "' at Values_" + ent + "[" + rowIdx + "].", ent, rowIdx, null));
                } else {
                    seenRecordUuids.add((String) recUuid);
                    recordUuidsByEntity.get(ent).add((String) recUuid);
                }

                for (int c = 0; c < specs.size(); c++) {
                    String[] sp = specs.get(c);
                    Object cell = row.get(c + 1);
                    if (!matchesType(cell, sp[1])) {
                        errors.add(err(BejsonErrors.E_TYPE_MISMATCH, "Values_" + ent + "[" + rowIdx + "] field '" + sp[0]
                                + "' expected " + sp[1] + ", got " + PyOps.typeName(cell) + ".", ent, rowIdx, sp[0]));
                    } else if (strictFk && sp[2] != null && cell != null) {
                        fkChecks.add(new Object[] {ent, Integer.valueOf(rowIdx), sp[0], sp[2], cell});
                    }
                }
            }
        }

        if (strictFk) {
            for (Object[] fc : fkChecks) {
                String ent = (String) fc[0];
                Integer rowIdx = (Integer) fc[1];
                String fName = (String) fc[2];
                String targetEnt = (String) fc[3];
                Object targetUuid = fc[4];
                Set<String> have = recordUuidsByEntity.get(targetEnt);
                if (have != null && !(targetUuid instanceof String && have.contains(targetUuid))) {
                    errors.add(err(BejsonErrors.E_MFDB_FK_UNRESOLVED, "Dangling FK at Values_" + ent + "[" + rowIdx + "]." + fName
                            + ": '" + Json.pyStr(targetUuid) + "' not found in '" + targetEnt + "'.", ent, rowIdx, fName));
                }
            }
        }
        return new SfValidationResult(errors.isEmpty(), version, errors);
    }

    private static void rejectNonFinite(Object o, int depth) {
        if (depth > Json.MAX_DEPTH) return;
        if (o instanceof Double && (((Double) o).isNaN() || ((Double) o).isInfinite())) {
            Double d = (Double) o;
            throw new IllegalArgumentException("Non-standard JSON constant forbidden: "
                    + (d.isNaN() ? "NaN" : d > 0 ? "Infinity" : "-Infinity"));
        }
        if (o instanceof List) for (Object x : (List<?>) o) rejectNonFinite(x, depth + 1);
        else if (o instanceof Map) for (Object x : ((Map<?, ?>) o).values()) rejectNonFinite(x, depth + 1);
    }

    public static SfValidationResult validateSfFile(String path) { return validateSfFile(path, true); }

    public static SfValidationResult validateSfFile(String path, boolean strictFk) {
        Object doc;
        try {
            doc = Json.loads(PyFs.readText(path));
            rejectNonFinite(doc, 0);
        } catch (RuntimeException ex) {
            List<SfValidationError> errs = new ArrayList<SfValidationError>();
            errs.add(err(BejsonErrors.E_INVALID_JSON, "Read/parse error: " + ex.getMessage()));
            return new SfValidationResult(false, null, errs);
        }
        return validateSfDocument(doc, true, strictFk);
    }

    /** Only FK referential-integrity errors of a 105SF document (empty for other versions). */
    public static List<SfValidationError> sfValidatorCheckReferentialIntegrity(Object doc) {
        List<SfValidationError> out = new ArrayList<SfValidationError>();
        if (!(doc instanceof Map) || !"105SF".equals(((Map<?, ?>) doc).get("Format_Version"))) return out;
        for (SfValidationError e : validateSfDocument(doc, false, true).errors) {
            if (e.code == BejsonErrors.E_MFDB_FK_TARGET_ENTITY_UNKNOWN || e.code == BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE
                    || e.code == BejsonErrors.E_MFDB_FK_UNRESOLVED) out.add(e);
        }
        return out;
    }
}
