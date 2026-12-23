/*
 * File Name:       SfCore.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/SfCore.java
 * Description:     Port of the 105SF section of lib_bejson_Core_bejson_core.py (PKG165): two-level self-maintaining field
 *                  map, transactions, define_field, create_document, record CRUD with document-wide uuid index, FK
 *                  restrict/cascade/null enforcement with cycle detection, load/atomic write.
 * Format_Scope:    105SF (104SF is not supported by the 105 lineage)
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   0d7c3f84-6e29-4b15-a8d2-91c4f7b3e5a6
 *
 * Deviations from Python:
 *   - BejsonCore.getFieldMap(doc) cannot return the SF map (typed Map<String,Integer>); use SfCore.sfCoreGetFieldMap.
 *   - sfCoreAtomicWrite throws SfCoreException when the underlying write fails (Python ignores the False return).
 *   - Structural garbage (missing Records_Type etc.) raises SfCoreException instead of KeyError/TypeError.
 *   - sfCoreDeleteRecord returns {"deleted": {entity: sorted uuids}, "nullified": [[entity, uuid, field], ...]}; the key
 *     order of "deleted" follows deletion discovery order (Python's order comes from a set and is arbitrary).
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;

public final class SfCore {
    private SfCore() {}

    private static final Logger LOG = Logger.getLogger("lib_bejson_Core_bejson_core.sf");
    public static final String SF_FIELD_MAP_CACHE_KEY = "_bejson_field_map";

    static {
        SfValidator.register();
        BejsonCore.SF_FIELD_MAP_HOOK = new BejsonCore.SfFieldMapHook() {
            @Override public Map<String, Object> fieldMap(Map<String, Object> doc) { return sfCoreGetFieldMap(doc); }
        };
    }

    // ------------------------------------------------------------ errors

    public static class SfCoreException extends RuntimeException {
        private static final long serialVersionUID = 1L;
        public final int code;

        public SfCoreException(String message, int code) {
            super("[" + code + "] " + message);
            this.code = code;
        }
    }

    public static final class SfCascadeCycleException extends SfCoreException {
        private static final long serialVersionUID = 1L;

        public SfCascadeCycleException(String message) { super(message, BejsonErrors.E_MFDB_FK_CASCADE_CYCLE); }
    }

    private static SfCoreException err(String msg, int code) { return new SfCoreException(msg, code); }

    // ------------------------------------------------------------ field map

    /** Per-entity metadata. */
    public static final class EntityMeta {
        public final Map<String, Integer> byNameRow = new LinkedHashMap<String, Integer>();
        public final Map<Integer, String> byColType = new LinkedHashMap<Integer, String>();
        public final Map<String, Integer> byUuid = new LinkedHashMap<String, Integer>();
        public final Map<Integer, String[]> fkFields = new LinkedHashMap<Integer, String[]>();
        public int rowWidth;
    }

    /** Reverse FK edge: child entity, row column, action, field name. */
    public static final class RevFk {
        public final String childEnt;
        public final int colIdx;
        public final String action;
        public final String fieldName;

        RevFk(String childEnt, int colIdx, String action, String fieldName) {
            this.childEnt = childEnt;
            this.colIdx = colIdx;
            this.action = action;
            this.fieldName = fieldName;
        }
    }

    static final class UuidIndex {
        List<Integer> counts;
        final Map<String, Set<Object>> byEntity = new HashMap<String, Set<Object>>();
        final Set<Object> allUuids = new HashSet<Object>();
    }

    /** The cached map. A deep copy turns it into a plain map, which is then detected as stale and rebuilt. */
    public static final class SfFieldMap extends LinkedHashMap<String, Object> {
        private static final long serialVersionUID = 1L;
        public String formatVersion;
        public final Map<String, EntityMeta> byEntity = new LinkedHashMap<String, EntityMeta>();
        public final Map<String, Object[]> byUuid = new LinkedHashMap<String, Object[]>();
        public final Map<String, List<RevFk>> reverseFks = new LinkedHashMap<String, List<RevFk>>();
        public List<Object> fingerprint;
        UuidIndex uuidIndex;
    }

    private static Object getOr(Map<String, Object> m, String k) { return m.get(k); }

    @SuppressWarnings("unchecked")
    static List<Object> fingerprint(Map<String, Object> doc) {
        List<Object> out = new ArrayList<Object>();
        out.add(doc.get("Format_Version"));
        Object rt = doc.get("Records_Type");
        List<Object> sigs = new ArrayList<Object>();
        if (rt instanceof List) {
            for (Object ent : (List<Object>) rt) {
                List<Object> fl = new ArrayList<Object>();
                Object fo = doc.get("Fields_" + ent);
                if (fo instanceof List) {
                    for (Object f : (List<Object>) fo) {
                        if (!(f instanceof Map)) continue;
                        Map<String, Object> fm = (Map<String, Object>) f;
                        List<Object> t = new ArrayList<Object>();
                        t.add(fm.get("name"));
                        t.add(fm.get("field_uuid"));
                        t.add(fm.get("fk_target_entity"));
                        t.add(fm.get("fk_on_delete"));
                        fl.add(t);
                    }
                }
                List<Object> es = new ArrayList<Object>();
                es.add(ent);
                es.add(fl);
                sigs.add(es);
            }
        }
        out.add(sigs);
        return out;
    }

    private static boolean isValidCache(Object cached) { return cached instanceof SfFieldMap && ((SfFieldMap) cached).fingerprint != null; }

    @SuppressWarnings("unchecked")
    static SfFieldMap buildFieldMap(Map<String, Object> doc) {
        Object version = doc.get("Format_Version");
        if (!(version instanceof String) || !SfValidator.SUPPORTED_SF_VERSIONS.contains(version)) {
            throw err("Expected Format_Version in ['105SF'], got '" + Json.pyStr(version) + "'.", BejsonErrors.E_INVALID_VERSION);
        }
        Object rt = doc.get("Records_Type");
        if (!(rt instanceof List)) throw err("Records_Type missing or not a list.", BejsonErrors.E_INVALID_RECORDS_TYPE);
        List<Object> entities = (List<Object>) rt;
        SfFieldMap fm = new SfFieldMap();
        fm.formatVersion = (String) version;
        for (Object e : entities) fm.reverseFks.put(String.valueOf(e), new ArrayList<RevFk>());

        for (Object entObj : entities) {
            String ent = String.valueOf(entObj);
            Object fo = doc.get("Fields_" + ent);
            if (!(fo instanceof List)) throw err("Fields_" + ent + " missing or not a list.", BejsonErrors.E_INVALID_FIELDS);
            EntityMeta em = new EntityMeta();
            List<Object> fields = (List<Object>) fo;
            for (int idx = 0; idx < fields.size(); idx++) {
                int rowCol = idx + 1;
                if (!(fields.get(idx) instanceof Map)) throw err("Fields_" + ent + "[" + idx + "] must be an object.", BejsonErrors.E_INVALID_FIELDS);
                Map<String, Object> fDef = (Map<String, Object>) fields.get(idx);
                String fName = (String) fDef.get("name");
                if (fName == null) throw err("Field name missing at Fields_" + ent + "[" + idx + "].", BejsonErrors.E_INVALID_FIELDS);
                em.byNameRow.put(fName, Integer.valueOf(rowCol));
                em.byColType.put(Integer.valueOf(rowCol), Json.pyStr(fDef.get("type")));
                String fUuid = (String) fDef.get("field_uuid");
                if (fUuid == null) throw err("field_uuid missing on '" + ent + "." + fName + "'.", BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
                em.byUuid.put(fUuid, Integer.valueOf(rowCol));
                fm.byUuid.put(fUuid, new Object[] {ent, Integer.valueOf(rowCol)});
                Object target = fDef.get("fk_target_entity");
                if (target != null) {
                    Object action = fDef.get("fk_on_delete");
                    if (action == null) throw err("fk_on_delete missing on '" + ent + "." + fName + "'.", BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE);
                    String t = (String) target;
                    em.fkFields.put(Integer.valueOf(rowCol), new String[] {t, (String) action});
                    List<RevFk> rl = fm.reverseFks.get(t);
                    if (rl == null) { rl = new ArrayList<RevFk>(); fm.reverseFks.put(t, rl); }
                    rl.add(new RevFk(ent, rowCol, (String) action, fName));
                }
            }
            em.rowWidth = fields.size() + 1;
            fm.byEntity.put(ent, em);
        }
        fm.fingerprint = fingerprint(doc);
        return fm;
    }

    public static SfFieldMap sfCoreGetFieldMap(Map<String, Object> doc) {
        Object cached = doc.get(SF_FIELD_MAP_CACHE_KEY);
        if (isValidCache(cached) && ((SfFieldMap) cached).fingerprint.equals(fingerprint(doc))) return (SfFieldMap) cached;
        SfFieldMap rebuilt = buildFieldMap(doc);
        doc.put(SF_FIELD_MAP_CACHE_KEY, rebuilt);
        return rebuilt;
    }

    public static boolean sfCoreFieldMapIsFresh(Map<String, Object> doc, Object fieldMap) {
        Object target = fieldMap != null ? fieldMap : doc.get(SF_FIELD_MAP_CACHE_KEY);
        if (!isValidCache(target)) return false;
        return ((SfFieldMap) target).fingerprint.equals(fingerprint(doc));
    }

    private static SfFieldMap ensureFieldMap(Map<String, Object> doc, SfFieldMap fieldMap) {
        if (fieldMap != null && isValidCache(fieldMap) && fieldMap.fingerprint.equals(fingerprint(doc))) return fieldMap;
        return sfCoreGetFieldMap(doc);
    }

    /** Call after a schema mutation: rebuild now, or defer inside a transaction. */
    public static void sfInvalidateCache(Map<String, Object> doc) {
        if (Json.truthy(doc.get("_bejson_txn_active"))) {
            doc.put("_bejson_txn_dirty", Boolean.TRUE);
            return;
        }
        doc.put(SF_FIELD_MAP_CACHE_KEY, buildFieldMap(doc));
    }

    public interface Mutation { void run(Map<String, Object> doc); }

    /** Batches schema mutations into one field-map rebuild on exit. */
    public static void sfCoreTransaction(Map<String, Object> doc, Mutation body) {
        doc.put("_bejson_txn_active", Boolean.TRUE);
        doc.put("_bejson_txn_dirty", Boolean.FALSE);
        try {
            body.run(doc);
        } finally {
            doc.put("_bejson_txn_active", Boolean.FALSE);
            if (Json.truthy(doc.get("_bejson_txn_dirty"))) doc.put(SF_FIELD_MAP_CACHE_KEY, buildFieldMap(doc));
            doc.remove("_bejson_txn_dirty");
            doc.remove("_bejson_txn_active");
        }
    }

    public static Map<String, Object> sfCoreSerialize(Map<String, Object> doc) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : doc.entrySet()) {
            if (!(e.getKey().startsWith("_") || e.getKey().startsWith("*"))) out.put(e.getKey(), e.getValue());
        }
        return out;
    }

    // ------------------------------------------------------------ definitions

    public static Map<String, Object> sfCoreDefineField(String name, String fieldType) {
        return sfCoreDefineField(name, fieldType, "105SF", null, null, null);
    }

    public static Map<String, Object> sfCoreDefineField(String name, String fieldType, String formatVersion, String fieldUuid,
            String fkTargetEntity, String fkOnDelete) {
        if (!SfValidator.SUPPORTED_SF_VERSIONS.contains(formatVersion)) {
            throw err("Unsupported SF format_version '" + formatVersion + "'.", BejsonErrors.E_INVALID_VERSION);
        }
        if (name == null || name.isEmpty() || name.startsWith("_") || ("105SF".equals(formatVersion) && "record_uuid".equals(name))) {
            throw err("Invalid or reserved field name '" + name + "'.", BejsonErrors.E_RESERVED_KEY_COLLISION);
        }
        if (!SfValidator.ALLOWED_TYPES.contains(fieldType)) {
            throw err("Unsupported field type '" + fieldType + "'.", BejsonErrors.E_INVALID_FIELDS);
        }
        Map<String, Object> spec = new LinkedHashMap<String, Object>();
        spec.put("name", name);
        spec.put("type", fieldType);
        if (fieldUuid != null && !SfValidator.isValidUuid4(fieldUuid)) {
            throw err("Invalid UUIDv4 field_uuid '" + fieldUuid + "'.", BejsonErrors.E_FIELD_INTEGRITY_MISMATCH);
        }
        spec.put("field_uuid", fieldUuid != null && !fieldUuid.isEmpty() ? fieldUuid : UUID.randomUUID().toString());
        if (fkTargetEntity != null) {
            if (!"string".equals(fieldType)) {
                throw err("FK field '" + name + "' must have type 'string'.", BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE);
            }
            String action = fkOnDelete != null && !fkOnDelete.isEmpty() ? fkOnDelete : "restrict";
            if (!SfValidator.ALLOWED_FK_ACTIONS.contains(action)) {
                throw err("Invalid fk_on_delete '" + action + "'.", BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE);
            }
            spec.put("fk_target_entity", fkTargetEntity);
            spec.put("fk_on_delete", action);
        } else if (fkOnDelete != null) {
            throw err("Field '" + name + "' declares fk_on_delete without fk_target_entity.", BejsonErrors.E_MFDB_FK_INVALID_ON_DELETE);
        }
        return spec;
    }

    public static Map<String, Object> sfCoreCreateDocument(Map<String, List<Map<String, Object>>> entities) {
        return sfCoreCreateDocument(entities, "105SF", true);
    }

    public static Map<String, Object> sfCoreCreateDocument(Map<String, List<Map<String, Object>>> entities, String formatVersion,
            boolean validate) {
        if (!SfValidator.SUPPORTED_SF_VERSIONS.contains(formatVersion)) {
            throw err("Unsupported SF format_version '" + formatVersion + "'.", BejsonErrors.E_INVALID_VERSION);
        }
        if (entities.size() < 2) {
            throw err(formatVersion + " requires at least 2 entities in Records_Type.", BejsonErrors.E_INVALID_RECORDS_TYPE);
        }
        List<Object> entityNames = new ArrayList<Object>(entities.keySet());
        for (Object ent : entityNames) {
            if (!SfValidator.ENTITY_NAME_RE.matcher((String) ent).find()) {
                throw err("Invalid entity identifier '" + ent + "'.", BejsonErrors.E_SF_INVALID_ENTITY_NAME);
            }
        }
        Map<String, Object> doc = new LinkedHashMap<String, Object>();
        doc.put("Format", "BEJSON");
        doc.put("Format_Version", formatVersion);
        doc.put("Format_Creator", "Elton Boehnen");
        doc.put("Records_Type", entityNames);
        for (Map.Entry<String, List<Map<String, Object>>> e : entities.entrySet()) {
            List<Object> fl = new ArrayList<Object>();
            for (Map<String, Object> f : e.getValue()) fl.add(new LinkedHashMap<String, Object>(f));
            doc.put("Fields_" + e.getKey(), fl);
            doc.put("Values_" + e.getKey(), new ArrayList<Object>());
        }
        if (validate) {
            SfValidator.SfValidationResult res = SfValidator.validateSfDocument(doc, false, true);
            if (!res.valid) {
                StringBuilder sb = new StringBuilder();
                for (SfValidator.SfValidationError x : res.errors) {
                    if (sb.length() > 0) sb.append("; ");
                    sb.append(x.code).append(": ").append(x.message);
                }
                throw err("Invalid " + formatVersion + " document: " + sb, res.errors.get(0).code);
            }
        }
        sfCoreGetFieldMap(doc);
        return doc;
    }

    // ------------------------------------------------------------ uuid index

    @SuppressWarnings("unchecked")
    private static UuidIndex getUuidIndex(Map<String, Object> doc, SfFieldMap fmap) {
        List<Object> entities = (List<Object>) doc.get("Records_Type");
        List<Integer> counts = new ArrayList<Integer>();
        for (Object ent : entities) counts.add(Integer.valueOf(((List<Object>) doc.get("Values_" + ent)).size()));
        UuidIndex idx = fmap.uuidIndex;
        if (idx != null && idx.counts.equals(counts)) return idx;
        idx = new UuidIndex();
        idx.counts = counts;
        for (Object ent : entities) {
            Set<Object> s = new HashSet<Object>();
            for (Object r : (List<Object>) doc.get("Values_" + ent)) {
                List<Object> row = (List<Object>) r;
                if (!row.isEmpty()) s.add(row.get(0));
            }
            idx.byEntity.put((String) ent, s);
            idx.allUuids.addAll(s);
        }
        fmap.uuidIndex = idx;
        return idx;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> values(Map<String, Object> doc, String entity) { return (List<Object>) doc.get("Values_" + entity); }

    private static List<Object> sortedNames(Set<String> s) {
        List<String> l = new ArrayList<String>(s);
        Collections.sort(l);
        return new ArrayList<Object>(l);
    }

    private static EntityMeta requireEntity(SfFieldMap fmap, String entity) {
        EntityMeta em = fmap.byEntity.get(entity);
        if (em == null) throw err("Unknown entity '" + entity + "'.", BejsonErrors.E_INVALID_RECORDS_TYPE);
        return em;
    }

    private static void checkUnknown(EntityMeta em, Set<String> keys, String entity) {
        Set<String> unknown = new HashSet<String>(keys);
        unknown.removeAll(em.byNameRow.keySet());
        if (!unknown.isEmpty()) {
            throw err("Unknown fields for '" + entity + "': " + Json.pyRepr(sortedNames(unknown)), BejsonErrors.E_INVALID_FIELDS);
        }
    }

    private static void checkCell(EntityMeta em, String entity, String k, Object v, UuidIndex uuidIdx, boolean enforceFk) {
        int colIdx = em.byNameRow.get(k).intValue();
        String expected = em.byColType.get(Integer.valueOf(colIdx));
        if (!SfValidator.matchesType(v, expected)) {
            throw err("Type mismatch on '" + entity + "." + k + "': expected " + expected + ", got " + PyOps.typeName(v) + ".",
                    BejsonErrors.E_TYPE_MISMATCH);
        }
        if (enforceFk && em.fkFields.containsKey(Integer.valueOf(colIdx)) && v != null) {
            String targetEnt = em.fkFields.get(Integer.valueOf(colIdx))[0];
            Set<Object> have = uuidIdx.byEntity.get(targetEnt);
            if (have == null || !have.contains(v)) {
                throw err("Dangling FK on '" + entity + "." + k + "': '" + Json.pyStr(v) + "' not found in '" + targetEnt + "'.",
                        BejsonErrors.E_MFDB_FK_UNRESOLVED);
            }
        }
    }

    // ------------------------------------------------------------ record ops

    public static String sfCoreAddRecord(Map<String, Object> doc, String entity, Map<String, Object> record) {
        return sfCoreAddRecord(doc, entity, record, null, null, true);
    }

    @SuppressWarnings("unchecked")
    public static String sfCoreAddRecord(Map<String, Object> doc, String entity, Map<String, Object> record, String recordUuid,
            SfFieldMap fieldMap, boolean enforceFk) {
        SfFieldMap fmap = ensureFieldMap(doc, fieldMap);
        EntityMeta em = requireEntity(fmap, entity);
        checkUnknown(em, record.keySet(), entity);

        List<Object> row = new ArrayList<Object>(Collections.nCopies(em.rowWidth, (Object) null));
        if (recordUuid != null && !SfValidator.isValidUuid4(recordUuid)) {
            throw err("Invalid UUIDv4 record_uuid '" + recordUuid + "'.", BejsonErrors.E_RECORD_NOT_FOUND);
        }
        String recId = recordUuid != null && !recordUuid.isEmpty() ? recordUuid : UUID.randomUUID().toString();
        UuidIndex uuidIdx = getUuidIndex(doc, fmap);
        if (uuidIdx.allUuids.contains(recId)) {
            throw err("Duplicate document-wide record_uuid '" + recId + "'.", BejsonErrors.E_SF_DUPLICATE_RECORD_UUID);
        }
        row.set(0, recId);
        for (Map.Entry<String, Object> e : record.entrySet()) {
            checkCell(em, entity, e.getKey(), e.getValue(), uuidIdx, enforceFk);
            row.set(em.byNameRow.get(e.getKey()).intValue(), e.getValue());
        }
        values(doc, entity).add(row);
        uuidIdx.allUuids.add(recId);
        uuidIdx.byEntity.get(entity).add(recId);
        List<Integer> counts = new ArrayList<Integer>();
        for (Object e : (List<Object>) doc.get("Records_Type")) counts.add(Integer.valueOf(values(doc, (String) e).size()));
        uuidIdx.counts = counts;
        return recId;
    }

    public interface Predicate { boolean test(Map<String, Object> record); }

    public static List<Map<String, Object>> sfCoreGetRecords(Map<String, Object> doc, String entity) {
        return sfCoreGetRecords(doc, entity, null, null);
    }

    @SuppressWarnings("unchecked")
    public static List<Map<String, Object>> sfCoreGetRecords(Map<String, Object> doc, String entity, Predicate predicate,
            SfFieldMap fieldMap) {
        SfFieldMap fmap = ensureFieldMap(doc, fieldMap);
        EntityMeta em = requireEntity(fmap, entity);
        List<Map<String, Object>> results = new ArrayList<Map<String, Object>>();
        for (Object r : values(doc, entity)) {
            List<Object> row = (List<Object>) r;
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put("record_uuid", row.get(0));
            for (Map.Entry<String, Integer> c : em.byNameRow.entrySet()) item.put(c.getKey(), row.get(c.getValue().intValue()));
            if (predicate == null || predicate.test(item)) results.add(item);
        }
        return results;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> sfCoreGetByUuid(Map<String, Object> doc, String entity, String recordUuid) {
        SfFieldMap fmap = ensureFieldMap(doc, null);
        EntityMeta em = requireEntity(fmap, entity);
        for (Object r : values(doc, entity)) {
            List<Object> row = (List<Object>) r;
            if (recordUuid == null ? row.get(0) == null : recordUuid.equals(row.get(0))) {
                Map<String, Object> item = new LinkedHashMap<String, Object>();
                item.put("record_uuid", row.get(0));
                for (Map.Entry<String, Integer> c : em.byNameRow.entrySet()) item.put(c.getKey(), row.get(c.getValue().intValue()));
                return item;
            }
        }
        return null;
    }

    public static boolean sfCoreUpdateRecord(Map<String, Object> doc, String entity, String recordUuid, Map<String, Object> updates) {
        return sfCoreUpdateRecord(doc, entity, recordUuid, updates, null, true);
    }

    @SuppressWarnings("unchecked")
    public static boolean sfCoreUpdateRecord(Map<String, Object> doc, String entity, String recordUuid, Map<String, Object> updates,
            SfFieldMap fieldMap, boolean enforceFk) {
        SfFieldMap fmap = ensureFieldMap(doc, fieldMap);
        EntityMeta em = requireEntity(fmap, entity);
        checkUnknown(em, updates.keySet(), entity);
        UuidIndex uuidIdx = enforceFk ? getUuidIndex(doc, fmap) : null;
        for (Map.Entry<String, Object> e : updates.entrySet()) checkCell(em, entity, e.getKey(), e.getValue(), uuidIdx, enforceFk);
        for (Object r : values(doc, entity)) {
            List<Object> row = (List<Object>) r;
            if (recordUuid == null ? row.get(0) == null : recordUuid.equals(row.get(0))) {
                for (Map.Entry<String, Object> e : updates.entrySet()) row.set(em.byNameRow.get(e.getKey()).intValue(), e.getValue());
                return true;
            }
        }
        return false;
    }

    /** Atomic in-memory delete with FK restrict/cascade/null; the doc is untouched when an error is raised. */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> sfCoreDeleteRecord(Map<String, Object> doc, String entity, String recordUuid) {
        SfFieldMap fmap = ensureFieldMap(doc, null);
        if (!fmap.byEntity.containsKey(entity)) throw err("Unknown entity '" + entity + "'.", BejsonErrors.E_INVALID_RECORDS_TYPE);
        Set<Object> entSet = getUuidIndex(doc, fmap).byEntity.get(entity);
        if (entSet == null || !entSet.contains(recordUuid)) {
            throw err("Record '" + recordUuid + "' not found in '" + entity + "'.", BejsonErrors.E_RECORD_NOT_FOUND);
        }

        Set<List<String>> toDelete = new LinkedHashSet<List<String>>();
        List<Object[]> toNullify = new ArrayList<Object[]>(); // child, uuid, col, fname
        List<String[]> pendingRestricts = new ArrayList<String[]>(); // child, uuid, fname, curEnt, curUuid
        Set<List<String>> visiting = new HashSet<List<String>>();
        Map<String, List<RevFk>> reverseFks = fmap.reverseFks;

        Map<String, Map<String, List<String>>> revRowsByEdge = new HashMap<String, Map<String, List<String>>>();
        for (List<RevFk> edges : reverseFks.values()) {
            for (RevFk ed : edges) {
                String edgeKey = ed.childEnt + "\u0000" + ed.colIdx;
                if (!revRowsByEdge.containsKey(edgeKey)) {
                    Map<String, List<String>> idxMap = new HashMap<String, List<String>>();
                    for (Object cr : values(doc, ed.childEnt)) {
                        List<Object> crow = (List<Object>) cr;
                        Object fk = crow.get(ed.colIdx);
                        if (fk != null) {
                            String key = (String) fk;
                            List<String> l = idxMap.get(key);
                            if (l == null) { l = new ArrayList<String>(); idxMap.put(key, l); }
                            l.add((String) crow.get(0));
                        }
                    }
                    revRowsByEdge.put(edgeKey, idxMap);
                }
            }
        }

        Deque<Object[]> stack = new ArrayDeque<Object[]>(); // phase, ent, uuid
        stack.push(new Object[] {Integer.valueOf(0), entity, recordUuid});
        while (!stack.isEmpty()) {
            Object[] fr = stack.pop();
            int phase = ((Integer) fr[0]).intValue();
            String curEnt = (String) fr[1];
            String curUuid = (String) fr[2];
            List<String> node = java.util.Arrays.asList(curEnt, curUuid);
            if (phase == 1) {
                visiting.remove(node);
                continue;
            }
            if (visiting.contains(node)) {
                throw new SfCascadeCycleException("FK cascade cycle detected involving (" + curEnt + ", " + curUuid + ").");
            }
            if (toDelete.contains(node)) continue;

            visiting.add(node);
            toDelete.add(node);
            stack.push(new Object[] {Integer.valueOf(1), curEnt, curUuid});

            List<String[]> cascadeChildren = new ArrayList<String[]>();
            List<RevFk> edges = reverseFks.get(curEnt);
            if (edges != null) {
                for (RevFk ed : edges) {
                    Map<String, List<String>> m = revRowsByEdge.get(ed.childEnt + "\u0000" + ed.colIdx);
                    List<String> childUuids = m == null ? null : m.get(curUuid);
                    if (childUuids == null) continue;
                    for (String childUuid : childUuids) {
                        if ("restrict".equals(ed.action)) {
                            pendingRestricts.add(new String[] {ed.childEnt, childUuid, ed.fieldName, curEnt, curUuid});
                        } else if ("cascade".equals(ed.action)) {
                            cascadeChildren.add(new String[] {ed.childEnt, childUuid});
                        } else if ("null".equals(ed.action)) {
                            toNullify.add(new Object[] {ed.childEnt, childUuid, Integer.valueOf(ed.colIdx), ed.fieldName});
                        }
                    }
                }
            }
            for (int i = cascadeChildren.size() - 1; i >= 0; i--) {
                stack.push(new Object[] {Integer.valueOf(0), cascadeChildren.get(i)[0], cascadeChildren.get(i)[1]});
            }
        }

        for (String[] pr : pendingRestricts) {
            if (!toDelete.contains(java.util.Arrays.asList(pr[0], pr[1]))) {
                throw err("FK restrict violation: '" + pr[0] + "." + pr[2] + "' on record '" + pr[1] + "' references '" + pr[3]
                        + "' record '" + pr[4] + "'.", BejsonErrors.E_MFDB_FK_RESTRICT_VIOLATION);
            }
        }

        Map<String, Set<String>> deletedByEntity = new LinkedHashMap<String, Set<String>>();
        for (List<String> d : toDelete) {
            Set<String> s = deletedByEntity.get(d.get(0));
            if (s == null) { s = new HashSet<String>(); deletedByEntity.put(d.get(0), s); }
            s.add(d.get(1));
        }
        List<Object> appliedNulls = new ArrayList<Object>();
        Map<List<String>, List<Object[]>> nullIndex = new HashMap<List<String>, List<Object[]>>();
        for (Object[] n : toNullify) {
            List<String> k = java.util.Arrays.asList((String) n[0], (String) n[1]);
            if (!toDelete.contains(k)) {
                List<Object[]> l = nullIndex.get(k);
                if (l == null) { l = new ArrayList<Object[]>(); nullIndex.put(k, l); }
                l.add(new Object[] {n[2], n[3]});
            }
        }
        for (Object entObj : (List<Object>) doc.get("Records_Type")) {
            String ent = (String) entObj;
            Set<String> delSet = deletedByEntity.get(ent);
            List<Object> newRows = new ArrayList<Object>();
            for (Object r : values(doc, ent)) {
                List<Object> row = (List<Object>) r;
                if (delSet != null && delSet.contains(row.get(0))) continue;
                List<Object[]> nullCols = nullIndex.get(java.util.Arrays.asList(ent, (String) row.get(0)));
                if (nullCols != null) {
                    for (Object[] nc : nullCols) {
                        row.set(((Integer) nc[0]).intValue(), null);
                        List<Object> t = new ArrayList<Object>();
                        t.add(ent);
                        t.add(row.get(0));
                        t.add(nc[1]);
                        appliedNulls.add(t);
                    }
                }
                newRows.add(row);
            }
            doc.put("Values_" + ent, newRows);
        }
        fmap.uuidIndex = null;

        Map<String, Object> deleted = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Set<String>> e : deletedByEntity.entrySet()) deleted.put(e.getKey(), sortedNames(e.getValue()));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("deleted", deleted);
        out.put("nullified", appliedNulls);
        return out;
    }

    // ------------------------------------------------------------ files

    private static void rejectNonFinite(Object o, int depth) {
        if (depth > Json.MAX_DEPTH) return;
        if (o instanceof Double && (((Double) o).isNaN() || ((Double) o).isInfinite())) {
            Double d = (Double) o;
            throw new IllegalArgumentException("Non-standard JSON constant forbidden: " + (d.isNaN() ? "NaN" : d > 0 ? "Infinity" : "-Infinity"));
        }
        if (o instanceof List) for (Object x : (List<?>) o) rejectNonFinite(x, depth + 1);
        else if (o instanceof Map) for (Object x : ((Map<?, ?>) o).values()) rejectNonFinite(x, depth + 1);
    }

    private static String summary(SfValidator.SfValidationResult res) {
        StringBuilder sb = new StringBuilder();
        for (SfValidator.SfValidationError x : res.errors) {
            if (sb.length() > 0) sb.append("; ");
            sb.append(x.code).append(": ").append(x.message);
        }
        return sb.toString();
    }

    public static Map<String, Object> sfCoreLoadFile(String path) { return sfCoreLoadFile(path, true); }

    public static Map<String, Object> sfCoreLoadFile(String path, boolean validate) {
        Object doc;
        try {
            doc = Json.loads(PyFs.readText(path));
            rejectNonFinite(doc, 0);
        } catch (RuntimeException exc) {
            throw err("Failed to read/parse SF file: " + exc.getMessage(), BejsonErrors.E_INVALID_JSON);
        }
        if (validate) {
            SfValidator.SfValidationResult res = SfValidator.validateSfDocument(doc, true, true);
            if (!res.valid) throw err("Validation failed: " + summary(res), res.errors.get(0).code);
        }
        Map<String, Object> m = Json.asMap(doc);
        sfCoreGetFieldMap(m);
        return m;
    }

    public static void sfCoreAtomicWrite(String path, Map<String, Object> doc) { sfCoreAtomicWrite(path, doc, true); }

    public static void sfCoreAtomicWrite(String path, Map<String, Object> doc, boolean validate) {
        if (validate) {
            SfValidator.SfValidationResult res = SfValidator.validateSfDocument(doc, false, true);
            if (!res.valid) throw err("Refusing to write invalid SF document: " + summary(res), res.errors.get(0).code);
        }
        if (!BejsonCore.atomicWrite(path, sfCoreSerialize(doc))) {
            throw err("Atomic write failed for " + path, BejsonErrors.E_CORE_INVALID_OPERATION);
        }
    }
}
