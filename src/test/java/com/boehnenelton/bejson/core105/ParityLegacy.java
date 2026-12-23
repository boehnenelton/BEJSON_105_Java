/*
 * File Name:       ParityLegacy.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/ParityLegacy.java
 * Description:     Differential driver for legacy 104db CRUD/validator and nesting scan/query/get_path/mutate: replays
 *                  legacy_cases.json / nest_cases.json from dev/parity/parity_py_legacy.py and compares traces.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   2d7e9b04-38c1-4f56-a6d3-90b1e4c8f7a5
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ParityLegacy {
    private ParityLegacy() { }

    static final Pattern EMB = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

    static final class Norm {
        final Map<String, String> seen = new LinkedHashMap<String, String>();

        String s(String t) {
            Matcher m = EMB.matcher(t);
            StringBuffer sb = new StringBuffer();
            while (m.find()) {
                String p = seen.get(m.group());
                if (p == null) { p = "<U" + (seen.size() + 1) + ">"; seen.put(m.group(), p); }
                m.appendReplacement(sb, Matcher.quoteReplacement(p));
            }
            m.appendTail(sb);
            return sb.toString();
        }

        Object apply(Object o) {
            if (o instanceof Map) {
                Map<String, Object> out = new LinkedHashMap<String, Object>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) out.put(String.valueOf(e.getKey()), apply(e.getValue()));
                return out;
            }
            if (o instanceof List) {
                List<Object> out = new ArrayList<Object>();
                for (Object v : (List<?>) o) out.add(apply(v));
                return out;
            }
            if (o instanceof String) return s((String) o);
            return o;
        }
    }

    static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    static Object vres(LegacyValidator.LegacyValidationResult r) {
        return obj("valid", Boolean.valueOf(r.valid), "errors", new ArrayList<Object>(r.errors), "warnings", new ArrayList<Object>(r.warnings));
    }

    static boolean same(Object a, Object b) {
        return Json.dumps(Json.loads(Json.dumps(a)), -1, true, true).equals(Json.dumps(Json.loads(Json.dumps(b)), -1, true, true));
    }

    @SuppressWarnings("unchecked")
    static List<Object> runLegacy(Map<String, Object> c) {
        Norm n = new Norm();
        List<Object> tr = new ArrayList<Object>();
        Map<String, Object> doc;
        try {
            doc = LegacyCore.legacy104dbCreate((Map<String, List<Object>>) (Map<?, ?>) Json.deepCopy(c.get("schemas")), "Elton Boehnen", false);
        } catch (LegacyCore.LegacyCoreException e) {
            tr.add(obj("create_err", e.getMessage(), "code", Long.valueOf(e.code)));
            return tr;
        }
        tr.add(n.apply(doc));
        tr.add(vres(LegacyValidator.validate104db(doc, false, false)));
        for (Object so : (List<Object>) c.get("steps")) {
            Map<String, Object> st = (Map<String, Object>) so;
            String op = (String) st.get("op");
            try {
                Object r;
                if (op.equals("add")) r = LegacyCore.legacy104dbAddRecord(doc, (String) st.get("ent"), new LinkedHashMap<String, Object>((Map<String, Object>) st.get("data")));
                else if (op.equals("get")) r = LegacyCore.legacy104dbGetRecords(doc, (String) st.get("ent"));
                else if (op.equals("update")) r = LegacyCore.legacy104dbUpdateRecord(doc, ((Number) st.get("i")).intValue(), new LinkedHashMap<String, Object>((Map<String, Object>) st.get("data")));
                else if (op.equals("delete")) r = LegacyCore.legacy104dbDeleteRecord(doc, ((Number) st.get("i")).intValue());
                else if (op.equals("fmap")) r = LegacyCore.legacy104dbGetFieldMap(doc, (String) st.get("ent"));
                else if (op.equals("validate")) r = vres(LegacyValidator.validate104db(doc, false, true));
                else {
                    String m = (String) st.get("m");
                    List<Object> vals = (List<Object>) doc.get("Values");
                    List<Object> fields = (List<Object>) doc.get("Fields");
                    if (m.equals("pad") && !vals.isEmpty()) ((List<Object>) vals.get(0)).add(null);
                    else if (m.equals("badtype") && !vals.isEmpty()) { List<Object> r0 = (List<Object>) vals.get(0); r0.set(r0.size() - 1, obj("x", Long.valueOf(1))); }
                    else if (m.equals("badparent")) ((Map<String, Object>) fields.get(fields.size() - 1)).put("Record_Type_Parent", "Zed");
                    else if (m.equals("extra_key")) doc.put("Bogus", Long.valueOf(1));
                    else if (m.equals("short_row") && !vals.isEmpty()) { List<Object> r0 = (List<Object>) vals.get(0); r0.remove(r0.size() - 1); }
                    else if (m.equals("dupname")) fields.add(new LinkedHashMap<String, Object>((Map<String, Object>) fields.get(fields.size() - 1)));
                    else if (m.equals("version")) doc.put("Format_Version", "104a");
                    r = vres(LegacyValidator.validate104db(doc, false, true));
                }
                tr.add(n.apply(obj("ok", r)));
            } catch (LegacyCore.LegacyCoreException e) {
                tr.add(n.apply(obj("err", e.getMessage(), "code", Long.valueOf(e.code))));
            } catch (RuntimeException e) {
                tr.add(obj("err", "OTHER"));
            }
            tr.add(n.apply(doc));
            tr.add(vres(LegacyValidator.validate104db(doc, false, false)));
            try {
                tr.add(n.apply(vres(LegacyValidator.validate104dbString(Json.dumps(doc), false))));
            } catch (RuntimeException e) {
                tr.add("OTHER");
            }
        }
        return tr;
    }

    static Object serCell(LegacyCore.NestedCell c, Norm n) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : c.doc.entrySet()) if (!e.getKey().startsWith("_")) d.put(e.getKey(), e.getValue());
        Object errs = n.apply(new ArrayList<Object>(c.errors));
        Object warns = n.apply(new ArrayList<Object>(c.warnings));
        Object dd = n.apply(d);
        List<Object> ch = new ArrayList<Object>();
        for (LegacyCore.NestedCell x : c.children) ch.add(serCell(x, n));
        return obj("row", Long.valueOf(c.row), "col", Long.valueOf(c.col), "field_name", c.fieldName, "depth", Long.valueOf(c.depth),
                "is_valid", Boolean.valueOf(c.isValid), "errors", errs, "warnings", warns, "doc", dd, "children", ch);
    }

    static Object serResult(LegacyCore.NestingResult r, Norm n) {
        Object errs = n.apply(new ArrayList<Object>(r.errors));
        Object warns = n.apply(new ArrayList<Object>(r.warnings));
        List<Object> cells = new ArrayList<Object>();
        for (LegacyCore.NestedCell c : r.cells) cells.add(serCell(c, n));
        return obj("scanned", Long.valueOf(r.scannedCells), "found", Long.valueOf(r.nestedFound), "valid", Long.valueOf(r.nestedValid),
                "invalid", Long.valueOf(r.nestedInvalid), "max_depth", Long.valueOf(r.maxDepthSeen), "schema_errors", Long.valueOf(r.schemaErrors),
                "errors", errs, "warnings", warns, "cells", cells, "summary", n.s(LegacyCore.summary(r)));
    }

    static final String[] PATHS = {"payload", "payload[*].a", "payload[0].a", "payload[1].b", "payload.a", "payload.inner.a", "payload[*].inner[*].b",
        "note", "", "  ", "bad..path", "payload[x]", "payload[-1].a", "nope.a"};
    static final String[] MUTS = {"add", "add2", "remove", "reorder", "noop", "retype"};

    @SuppressWarnings("unchecked")
    static LegacyCore.Mutation mut(final String m) {
        return new LegacyCore.Mutation() {
            public void apply(Map<String, Object> d) {
                List<Object> f = (List<Object>) d.get("Fields");
                if (m.equals("add")) f.add(obj("name", "extra", "type", "string"));
                else if (m.equals("add2")) {
                    f.add(obj("name", "e1", "type", "string"));
                    f.add(obj("name", "e2", "type", "integer", "field_uuid", "00000000-0000-4000-8000-00000000abcd"));
                } else if (m.equals("remove")) f.remove(f.size() - 1);
                else if (m.equals("reorder")) java.util.Collections.reverse(f);
                else if (m.equals("retype")) ((Map<String, Object>) f.get(0)).put("type", "boolean");
            }
        };
    }

    static Object copy(Object o) { return Json.loads(Json.dumps(o)); }

    @SuppressWarnings("unchecked")
    static List<Object> runNest(Object parent) {
        Norm n = new Norm();
        List<Object> tr = new ArrayList<Object>();
        LegacyCore.cacheClear();
        for (int k = 0; k < 2; k++) {
            try { tr.add(serResult(LegacyCore.scan(copy(parent), k == 1), n)); } catch (RuntimeException e) { tr.add(obj("err", "OTHER")); }
        }
        for (String p : PATHS) {
            for (int k = 0; k < 2; k++) {
                try {
                    List<Object> rows = new ArrayList<Object>();
                    for (LegacyCore.QueryMatch q : LegacyCore.query(copy(parent), p, k == 0 ? null : "x")) {
                        rows.add(Json.arr(q.path, q.value, new ArrayList<Object>(q.fieldChain), longs(q.rowChain), longs(q.colChain)));
                    }
                    tr.add(n.apply(rows));
                } catch (IllegalArgumentException e) {
                    tr.add(obj("verr", e.getMessage()));
                } catch (RuntimeException e) {
                    tr.add(obj("err", "OTHER"));
                }
            }
            tr.add(n.apply(LegacyCore.getPath(copy(parent), p, "DFLT")));
        }
        for (String m : MUTS) {
            Map<String, Object> pd = Json.asMap(copy(parent));
            try {
                LegacyCore.cacheClear();
                LegacyCore.NestingResult res = LegacyCore.scan(pd, false);
                if (res.cells.isEmpty()) { tr.add("nocells"); continue; }
                LegacyCore.mutate(pd, res.cells.get(0), mut(m));
                tr.add(n.apply(obj("ok", Boolean.TRUE, "values", pd.get("Values"))));
            } catch (IllegalArgumentException e) {
                tr.add(n.apply(obj("verr", e.getMessage())));
            } catch (RuntimeException e) {
                tr.add(obj("err", "OTHER"));
            }
        }
        return tr;
    }

    static List<Object> longs(List<Integer> l) {
        List<Object> o = new ArrayList<Object>();
        for (Integer i : l) o.add(Long.valueOf(i));
        return o;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        String out = args[0];
        int pass = 0, fail = 0, shown = 0;
        List<Object> legacy = Json.asList(Json.loads(PyFs.readText(PyFs.join(out, "legacy_cases.json"))));
        for (int ci = 0; ci < legacy.size(); ci++) {
            Map<String, Object> c = Json.asMap(legacy.get(ci));
            List<Object> exp = Json.asList(c.get("trace"));
            List<Object> got = runLegacy(c);
            if (same(exp, got)) { pass++; continue; }
            fail++;
            if (shown++ < 5) report("legacy", ci, exp, got, c.get("steps"));
        }
        List<Object> nest = Json.asList(Json.loads(PyFs.readText(PyFs.join(out, "nest_cases.json"))));
        for (int ci = 0; ci < nest.size(); ci++) {
            Map<String, Object> c = Json.asMap(nest.get(ci));
            List<Object> exp = Json.asList(c.get("trace"));
            List<Object> got = runNest(c.get("parent"));
            if (same(exp, got)) { pass++; continue; }
            fail++;
            if (shown++ < 10) report("nest", ci, exp, got, null);
        }
        System.out.println("ParityLegacy: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    static void report(String kind, int ci, List<Object> exp, List<Object> got, Object steps) {
        for (int i = 0; i < Math.max(exp.size(), got.size()); i++) {
            String x = i < exp.size() ? Json.dumps(exp.get(i), -1, true, true) : "<missing>";
            String y = i < got.size() ? Json.dumps(got.get(i), -1, true, true) : "<missing>";
            if (!x.equals(y)) {
                System.out.println("FAIL " + kind + " case " + ci + " trace[" + i + "]\n  exp=" + cut(x) + "\n  got=" + cut(y));
                return;
            }
        }
    }

    static String cut(String s) { return s.length() > 700 ? s.substring(0, 700) + "..." : s; }
}
