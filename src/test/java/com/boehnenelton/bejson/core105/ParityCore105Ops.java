/*
 * File Name:       ParityCore105Ops.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/ParityCore105Ops.java
 * Description:     Differential driver for core-105 mutation/query ops: replays the seeded op sequences produced by
 *                  dev/parity/parity_py_core105_ops.py (ops_cases.json) against BejsonCore and compares normalised
 *                  results + document snapshots after every step with the Python reference trace.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   e93a5c17-6f24-4d80-b1a7-3c58d0e2f961
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ParityCore105Ops {
    private ParityCore105Ops() { }

    static final String DEAD = "00000000-0000-4000-8000-00000000dead";

    @SuppressWarnings("unchecked")
    static Object ref(Map<String, Object> doc, String kind, Object i) {
        if (i instanceof String) return i;
        try {
            int ix = ((Number) i).intValue();
            if (kind.equals("rec")) return ((List<Object>) ((List<Object>) doc.get("Values")).get(ix)).get(0);
            Map<String, Object> fm = (Map<String, Object>) ((List<Object>) doc.get("Fields")).get(ix);
            return fm.containsKey("field_uuid") ? fm.get("field_uuid") : DEAD;
        } catch (RuntimeException e) {
            return DEAD;
        }
    }

    static Integer I(Object o) { return o == null ? null : Integer.valueOf(((Number) o).intValue()); }

    @SuppressWarnings("unchecked")
    static Object doStep(Map<String, Object> doc, Map<String, Object> st) {
        String op = (String) st.get("op");
        if (op.equals("add_record") || op.equals("add_record_105")) {
            List<Object> rec = new ArrayList<Object>((List<Object>) st.get("rec"));
            if (op.equals("add_record")) {
                Object wu = st.get("withuuid");
                if (wu != null && ((Number) wu).intValue() != 0) {
                    int w = ((Number) wu).intValue();
                    rec.add(0, w > 0 ? ref(doc, "rec", Long.valueOf(w - 1)) : "00000000-0000-4000-8000-0000000000aa");
                }
                return BejsonCore.addRecord(doc, rec);
            }
            return BejsonCore.addRecord105(doc, rec);
        }
        if (op.equals("remove_record")) return BejsonCore.removeRecord(doc, I(st.get("i")).intValue());
        if (op.equals("update_field")) return BejsonCore.updateField(doc, I(st.get("i")).intValue(), (String) st.get("name"), st.get("v"));
        if (op.equals("filter_rows")) return BejsonCore.filterRows(doc, (String) st.get("name"), st.get("v"));
        if (op.equals("sort")) { BejsonCore.sortByField(doc, (String) st.get("name"), Boolean.TRUE.equals(st.get("rev"))); return null; }
        if (op.equals("write_cell")) {
            return BejsonCore.writeCell(doc, ref(doc, "rec", st.get("r")), ref(doc, "fld", st.get("f")), st.get("v"), I(st.get("er")), I(st.get("ec")));
        }
        if (op.equals("add_field")) return BejsonCore.addField(doc, (String) st.get("name"), (String) st.get("type"));
        if (op.equals("define_field")) return BejsonCore.defineField(doc, (String) st.get("name"), (String) st.get("type"), (String) st.get("fkt"), (String) st.get("fka"));
        if (op.equals("remove_field")) {
            Object t = st.get("t");
            if (t instanceof Number) t = ref(doc, "fld", t);
            BejsonCore.removeField(doc, t);
            return null;
        }
        if (op.equals("delete_record")) { BejsonCore.deleteRecord(doc, ref(doc, "rec", st.get("r"))); return null; }
        if (op.equals("verify")) return BejsonCore.verify105Integrity(doc);
        if (op.equals("stats")) return BejsonCore.getStats(doc);
        if (op.equals("coerce")) return BejsonCore.coerceValue(st.get("v"), st.get("type"));
        if (op.equals("abs_col")) return Long.valueOf(BejsonCore.absCol(doc, I(st.get("i")).intValue()));
        if (op.equals("resolve")) {
            Object t = st.get("t");
            if (t instanceof Number) t = ref(doc, "fld", t);
            else if (t instanceof Map) {
                Map<String, Object> m = new LinkedHashMap<String, Object>((Map<String, Object>) t);
                if (m.get("field_uuid") instanceof Number) m.put("field_uuid", ref(doc, "fld", m.get("field_uuid")));
                t = m;
            }
            return Long.valueOf(BejsonCore.resolveFieldIndex(doc, t));
        }
        if (op.equals("field_index")) return Long.valueOf(BejsonCore.getFieldIndex(doc, (String) st.get("name")));
        if (op.equals("field_index_throw")) return Long.valueOf(BejsonCore.getFieldIndexOrThrow(doc, (String) st.get("name")));
        if (op.equals("field_map")) return BejsonCore.getFieldMap(doc);
        if (op.equals("is_valid")) return Boolean.valueOf(BejsonCore.isValid(doc));
        if (op.equals("version")) return BejsonCore.getVersion(doc);
        if (op.equals("count")) return Long.valueOf(BejsonCore.getRecordCount(doc));
        if (op.equals("fresh")) return Boolean.valueOf(BejsonCore.fieldMapIsFresh(doc));
        if (op.equals("txn")) {
            BejsonCore.Transaction tx = BejsonCore.transaction(doc);
            try {
                for (Object s : (List<Object>) st.get("steps")) doStep(doc, (Map<String, Object>) s);
            } finally {
                tx.close();
            }
            return Boolean.valueOf(BejsonCore.fieldMapIsFresh(doc));
        }
        throw new IllegalArgumentException(op);
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> runStep(Map<String, Object> doc, Map<String, Object> st) {
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        try {
            Object r = doStep(doc, st);
            if (r instanceof Map) {
                Map<String, Object> m = new LinkedHashMap<String, Object>();
                for (Map.Entry<String, Object> x : ((Map<String, Object>) r).entrySet()) {
                    String k = x.getKey();
                    m.put(k, k.contains("hash") || k.equals("field_map_version") ? "<H>" : x.getValue());
                }
                r = m;
            }
            e.put("ok", r);
        } catch (BejsonCoreException ex) {
            e.put("err", ex.getMessage().replaceAll("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}", "<U>"));
            e.put("code", ex.code == null ? null : Long.valueOf(ex.code.longValue()));
        } catch (RuntimeException ex) {
            e.put("err", "OTHER");
        }
        return e;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        String out = args[0];
        List<Object> cases = Json.asList(Json.loads(PyFs.readText(PyFs.join(out, "ops_cases.json"))));
        int pass = 0, fail = 0, shown = 0;
        for (int ci = 0; ci < cases.size(); ci++) {
            Map<String, Object> c = Json.asMap(cases.get(ci));
            Object expTrace = c.get("trace");
            String fmt = (String) c.get("fmt");
            Map<String, Object> doc;
            List<Object> fields = (List<Object>) Json.deepCopy(c.get("fields"));
            List<Object> rows = (List<Object>) Json.deepCopy(c.get("rows"));
            if (fmt.equals("104a")) {
                doc = Json.obj();
                doc.put("Format", "BEJSON");
                doc.put("Format_Version", "104a");
                doc.put("Format_Creator", "Elton Boehnen");
                doc.put("Records_Type", Json.arr("T"));
                doc.put("Fields", fields);
                doc.put("Values", rows);
            } else if (fmt.equals("105")) {
                doc = BejsonCore.create105("T", fields, rows);
            } else {
                Map<String, Object> custom = Json.obj();
                custom.put("Custom_Key", "k");
                doc = BejsonCore.create105a("T", fields, rows, custom);
            }
            UuidNorm n = new UuidNorm();
            List<Object> trace = new ArrayList<Object>();
            trace.add(n.apply(BejsonCore.serialize(doc)));
            for (Object s : (List<Object>) c.get("steps")) {
                trace.add(n.apply(runStep(doc, Json.asMap(s))));
                trace.add(n.apply(BejsonCore.serialize(doc)));
            }
            String a = Json.dumps(Json.loads(Json.dumps(expTrace)), 0, true, true);
            String b = Json.dumps(Json.loads(Json.dumps(trace)), 0, true, true);
            if (a.equals(b)) { pass++; continue; }
            fail++;
            if (shown++ < 6) {
                List<Object> et = Json.asList(expTrace);
                for (int i = 0; i < et.size() && i < trace.size(); i++) {
                    String x = Json.dumps(et.get(i), 0, true, true), y = Json.dumps(trace.get(i), 0, true, true);
                    if (!x.equals(y)) {
                        System.out.println("FAIL case " + ci + " fmt=" + fmt + " trace[" + i + "] step="
                                + (i >= 1 ? Json.dumps(((List<Object>) c.get("steps")).get((i - 1) / 2), 0, true, true) : "init"));
                        System.out.println("  exp=" + x + "\n  got=" + y);
                        break;
                    }
                }
            }
        }
        System.out.println("ParityCore105Ops: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }
}
