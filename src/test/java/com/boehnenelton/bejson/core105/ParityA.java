/*
 * File Name:       ParityA.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/ParityA.java
 * Description:     Parity driver A (105): validator dispatch + 105/105a strict integrity, direct validator helpers, document factories, field maps, generic list helpers, atomic write / load, simple dir lock vs. the Python oracle (dev/parity/parity_py_a.py).
 * VERSION:         2.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   a4eb0c67-fc22-43fc-985a-b6ad8b445c7a
 */
package com.boehnenelton.bejson.core105;

import java.io.File;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

public final class ParityA {
    private static Map<String, Object> resMap(BejsonValidator.ValidationResult r) {
        Map<String, Object> m = Json.obj();
        m.put("valid", Boolean.valueOf(r.valid));
        m.put("errors", new ArrayList<Object>(r.errors));
        m.put("warnings", new ArrayList<Object>(r.warnings));
        return m;
    }

    private static String u(long n) { return String.format("%08x-0000-4000-8000-%012x", Long.valueOf(n), Long.valueOf(n)); }

    private static List<Object> fields(Object... nt) {
        List<Object> l = new ArrayList<Object>();
        for (int i = 0; i < nt.length; i += 2) { Map<String, Object> f = Json.obj(); f.put("name", nt[i]); f.put("type", nt[i + 1]); l.add(f); }
        return l;
    }

    /** F(...) of the oracle: fields with the fixed field_uuid 0xF00 + i. */
    private static List<Object> fieldsU(Object... nt) {
        List<Object> l = fields(nt);
        for (int i = 0; i < l.size(); i++) Json.asMap(l.get(i)).put("field_uuid", u(0xF00 + i));
        return l;
    }

    private static List<Object> row(Object... v) { return new ArrayList<Object>(Arrays.asList(v)); }

    private static List<Object> rows(Object... r) { return new ArrayList<Object>(Arrays.asList(r)); }

    private static Object excCore(Runnable r) {
        try { r.run(); return "NO ERROR"; }
        catch (BejsonCoreException e) { return Json.arr("EXC", e.code == null ? null : Long.valueOf(e.code.longValue()), e.getMessage()); }
    }

    private static Map<String, Object> noCache(Map<String, Object> d) {
        Map<String, Object> m = Json.obj();
        for (Map.Entry<String, Object> e : d.entrySet()) if (!e.getKey().equals("_bejson_field_map")) m.put(e.getKey(), e.getValue());
        return m;
    }

    private static Object cls(Object o) {
        if (o instanceof BejsonCore.FieldMap || o instanceof BejsonCore.FieldMap105) return "_FieldMap";
        return PyOps.typeName(o);
    }

    private static Map<String, Object> toObj(Map<String, Integer> fm) {
        Map<String, Object> m = Json.obj();
        for (Map.Entry<String, Integer> e : fm.entrySet()) m.put(e.getKey(), Long.valueOf(e.getValue()));
        return m;
    }

    private static Map<String, Object> plainMap(Object... kv) {
        Map<String, Object> m = Json.obj();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    private static List<Object> sortedKeys(Object map) {
        return new ArrayList<Object>(new TreeSet<Object>(((Map<?, ?>) map).keySet()));
    }

    public static void main(String[] args) {
        final String dir = args[0];
        TestKit t = new TestKit("ParityA");
        Map<String, Object> in = Json.asMap(Json.loads(PyFs.readText(dir + "/a_inputs.json")));
        Map<String, Object> ex = Json.asMap(Json.loads(PyFs.readText(dir + "/a_expected.json")));

        Map<String, Object> strs = Json.asMap(in.get("strings"));
        Map<String, Object> exs = Json.asMap(ex.get("string"));
        for (Map.Entry<String, Object> e : strs.entrySet()) {
            t.eq("string:" + e.getKey(), exs.get(e.getKey()), resMap(BejsonValidator.validateBejson(e.getValue())));
        }
        Map<String, Object> dicts = Json.asMap(in.get("dicts"));
        Map<String, Object> exd = Json.asMap(ex.get("dict"));
        for (Map.Entry<String, Object> e : dicts.entrySet()) {
            t.eq("dict:" + e.getKey(), exd.get(e.getKey()), resMap(BejsonValidator.validateBejson(Json.deepCopy(e.getValue()))));
        }

        Map<String, Object> rep = Json.asMap(ex.get("report"));
        t.eq("report ok", rep.get("ok"), BejsonValidator.getReport(strs.get("ok105"), false));
        t.eq("report bad", rep.get("bad"), BejsonValidator.getReport(strs.get("row_short"), false));
        t.eq("report warn", rep.get("warn"), BejsonValidator.getReport(strs.get("record_uuid_not_v4"), false));
        t.eq("report v104", rep.get("v104"), BejsonValidator.getReport(strs.get("v104"), false));
        Map<String, Object> vs = Json.asMap(ex.get("validate_string"));
        for (final String k : new String[] {"ok105", "row_short", "str_invalid", "v104"}) {
            final String s = (String) strs.get(k);
            Object got;
            try { got = Boolean.valueOf(BejsonValidator.validateString(s)); }
            catch (BejsonValidationException e) { got = Json.arr("EXC", Long.valueOf(e.code), e.getMessage()); }
            t.eq("validate_string " + k, vs.get(k), got);
        }

        // ---- direct validator helpers
        Map<String, Object> vc = Json.asMap(ex.get("val_calls"));
        Object[] vals = {null, Boolean.TRUE, Boolean.FALSE, Long.valueOf(0), Long.valueOf(1), Long.valueOf(-1), Double.valueOf(1.5),
            Double.valueOf(Double.NaN), Double.valueOf(Double.POSITIVE_INFINITY), "", "x", row(), row(1L), Json.obj(), plainMap("a", 1L),
            BigInteger.ONE.shiftLeft(70)};
        Object[] types = {"string", "integer", "number", "boolean", "array", "object", "any", "String", null, "date"};
        Map<String, Object> tp = Json.asMap(vc.get("type_problem"));
        for (Object ty : types) {
            List<Object> got = new ArrayList<Object>();
            for (Object v : vals) got.add(BejsonValidator.typeProblem(v, ty));
            t.eq("type_problem " + ty, tp.get(ty == null ? "None" : String.valueOf(ty)), got);
        }
        Object[] rcv = {"105", "105a", "104", "105SF", "", null};
        List<Object> rc = new ArrayList<Object>();
        for (Object v : rcv) rc.add(Long.valueOf(BejsonValidator.rowCol(v, 3)));
        t.eq("row_col", vc.get("row_col"), rc);
        t.eq("strict_ok", vc.get("strict_ok"), BejsonValidator.check105StrictIntegrity(Json.asMap(Json.deepCopy(dicts.get("ok105")))));
        t.eq("strict_bad", vc.get("strict_bad"), BejsonValidator.check105StrictIntegrity(Json.asMap(Json.deepCopy(dicts.get("record_uuid_dup")))));
        Map<String, Object> nf = Json.obj(); nf.put("Fields", new ArrayList<Object>()); nf.put("Values", new ArrayList<Object>());
        t.eq("strict_nofields", vc.get("strict_nofields"), BejsonValidator.check105StrictIntegrity(nf));
        t.eq("strict_nouuid", vc.get("strict_nouuid"), BejsonValidator.check105StrictIntegrity(Json.asMap(Json.deepCopy(dicts.get("field_uuid_missing")))));
        t.eq("values_105", vc.get("values_105"), BejsonValidator.check105Values(Json.asMap(Json.deepCopy(dicts.get("t_many")))));
        t.eq("values_105_capped", vc.get("values_105_capped"), BejsonValidator.check105Values(Json.asMap(Json.deepCopy(dicts.get("t_findings_capped")))));
        t.eq("uuid_format", vc.get("uuid_format"), BejsonValidator.check105UuidFormat(Json.asMap(Json.deepCopy(dicts.get("record_uuid_not_v4_multi")))));
        t.eq("uuid_format_fields", vc.get("uuid_format_fields"), BejsonValidator.check105UuidFormat(Json.asMap(Json.deepCopy(dicts.get("field_uuid_not_v4")))));
        Map<String, Object> nl = Json.obj();
        Map<String, Object> nlf = Json.obj(); nlf.put("name", "a"); nlf.put("field_uuid", u(1) + "\n");
        nl.put("Fields", rows(nlf)); nl.put("Values", rows(row(u(2) + "\n")));
        t.eq("uuid_format_trailing_nl", vc.get("uuid_format_trailing_nl"), BejsonValidator.check105UuidFormat(nl));

        // ---- core
        Map<String, Object> c = Json.asMap(ex.get("core"));
        UuidNorm m = new UuidNorm();
        List<Object> fl = fields("id", "integer", "name", "string");
        Map<String, Object> d = BejsonCore.create105("T", fl, rows(row(1L, "a"), row(2L, "b")));
        t.eq("create105", c.get("create105"), m.apply(Json.deepCopy(noCache(d))));
        t.eq("create105_cache_keys", c.get("create105_cache_keys"), sortedKeys(d.get("_bejson_field_map")));
        t.eq("create105_nocache_cls", c.get("create105_nocache_cls"), cls(d.get("_bejson_field_map")));
        t.eq("create105_input_untouched", c.get("create105_input_untouched"), fl);
        t.eq("create105_row_with_uuid", c.get("create105_row_with_uuid"),
            m.apply(noCache(BejsonCore.create105("T", fl, rows(row(u(5), 1L, "a"), row(1L, "b"), row(1L))))));
        UuidNorm keep5 = null;
        Map<String, Object> rf = noCache(BejsonCore.create105("T", fieldsU("a", "string"), rows(row(u(5), "x"))));
        t.eq("create105_row_fixed", c.get("create105_row_fixed"), new UuidNormKeep(m, u(5)).apply(rf));
        t.eq("create105_none_values", c.get("create105_none_values"), m.apply(noCache(BejsonCore.create105("T", fl, null))));
        t.eq("create105_fixed_uuid_kept", c.get("create105_fixed_uuid_kept"), BejsonCore.create105("T", fieldsU("a", "string"), new ArrayList<Object>()).get("Fields"));
        List<Object> emptyUuid = fields("a", "string"); Json.asMap(emptyUuid.get(0)).put("field_uuid", "");
        t.eq("create105_empty_uuid_replaced", c.get("create105_empty_uuid_replaced"),
            m.apply(noCache(BejsonCore.create105("T", emptyUuid, new ArrayList<Object>()))));
        t.eq("create105a", c.get("create105a"), m.apply(noCache(BejsonCore.create105a("T", fl, rows(row(1L, "a")), plainMap("Custom_Key", "v", "Other", 2L)))));
        t.eq("create105a_override", c.get("create105a_override"), m.apply(noCache(BejsonCore.create105a("T", fl, new ArrayList<Object>(),
            plainMap("Format_Version", "X", "Records_Type", Json.arr("Q"), "Fields", new ArrayList<Object>())))));
        Map<String, Integer> fm = BejsonCore.getFieldMap(d);
        t.eq("field_map", c.get("field_map"), toObj(fm));
        t.eq("field_map_type", c.get("field_map_type"), fm instanceof BejsonCore.FieldMap ? "_FieldMap" : "dict");
        t.eq("field_index", c.get("field_index"), Json.arr(Long.valueOf(BejsonCore.getFieldIndex(d, "id")), Long.valueOf(BejsonCore.getFieldIndex(d, "name")), Long.valueOf(BejsonCore.getFieldIndex(d, "zzz"))));
        Map<String, Object> v104 = plainMap("Format_Version", "104"), v105a = plainMap("Format_Version", "105a");
        t.eq("abs_col", c.get("abs_col"), Json.arr(Long.valueOf(BejsonCore.absCol(d, 0)), Long.valueOf(BejsonCore.absCol(d, 3)), Long.valueOf(BejsonCore.absCol(v104, 3)),
            Long.valueOf(BejsonCore.absCol(v105a, 0)), Long.valueOf(BejsonCore.absCol(Json.obj(), 2))));
        t.eq("index_or_throw_ok", c.get("index_or_throw_ok"), Long.valueOf(BejsonCore.getFieldIndexOrThrow(d, "name")));
        final Map<String, Object> dd0 = d;
        t.eq("index_or_throw_bad", c.get("index_or_throw_bad"), excCore(new Runnable() { public void run() { BejsonCore.getFieldIndexOrThrow(dd0, "zz"); } }));

        // 104-style self-validating map on a non-105 document
        Map<String, Object> d104 = plainMap("Format_Version", "104");
        d104.put("Fields", fields("a", "string", "b", "string", "c", "string")); d104.put("Values", new ArrayList<Object>());
        t.eq("m104", c.get("m104"), toObj(BejsonCore.getFieldMap(d104)));
        t.eq("m104_type", c.get("m104_type"), cls(d104.get("_bejson_field_map")));
        t.eq("m104_fresh", c.get("m104_fresh"), Boolean.valueOf(BejsonCore.fieldMapIsFresh(d104)));
        Json.asList(d104.get("Fields")).add(fields("d", "string").get(0));
        t.eq("m104_fresh_after_append", c.get("m104_fresh_after_append"), Boolean.valueOf(BejsonCore.fieldMapIsFresh(d104)));
        t.eq("m104_after_append", c.get("m104_after_append"), toObj(BejsonCore.getFieldMap(d104)));
        d104.put("_bejson_field_map", plainMap("a", 0L, "b", 1L, "c", 2L, "d", 3L));
        t.eq("m104_forged_fresh", c.get("m104_forged_fresh"), Boolean.valueOf(BejsonCore.fieldMapIsFresh(d104)));
        t.eq("m104_forged_rebuilt", c.get("m104_forged_rebuilt"), toObj(BejsonCore.getFieldMap(d104)));
        t.eq("m104_forged_type", c.get("m104_forged_type"), cls(d104.get("_bejson_field_map")));
        Map<String, Object> e1 = Json.obj(); e1.put("Fields", new ArrayList<Object>());
        Map<String, Object> e3 = Json.obj(); e3.put("Fields", "x");
        t.eq("m104_empty", c.get("m104_empty"), Json.arr(toObj(BejsonCore.getFieldMap(e1)), toObj(BejsonCore.getFieldMap(Json.obj())), toObj(BejsonCore.getFieldMap(e3))));
        Map<String, Object> de = Json.obj(); de.put("Fields", new ArrayList<Object>()); de.put("_bejson_field_map", BejsonCore.getFieldMap(d104));
        BejsonCore.getFieldMap(de);
        t.eq("m104_empty_pops_cache", c.get("m104_empty_pops_cache"), Boolean.valueOf(!de.containsKey("_bejson_field_map")));
        Map<String, Object> sf = Json.obj(); sf.put("Fields", Json.arr("p", "q", plainMap("x", 1L), plainMap("name", "z")));
        t.eq("m104_str_fields", c.get("m104_str_fields"), toObj(BejsonCore.getFieldMap(sf)));

        Map<String, Object> d2 = Json.asMap(Json.deepCopy(noCache(d)));
        d2.put("_bejson_field_map", plainMap("by_name", plainMap("id", 99L), "fingerprint", 1L));
        t.eq("forged105", c.get("forged105"), toObj(BejsonCore.getFieldMap(d2)));
        t.eq("forged105_cls", c.get("forged105_cls"), cls(d2.get("_bejson_field_map")));
        Map<String, Object> d3 = BejsonCore.create105("T", fieldsU("a", "string", "b", "string", "c", "string"), new ArrayList<Object>());
        Map<String, Object> nf4 = fields("d", "string").size() == 1 ? Json.asMap(fields("d", "string").get(0)) : null;
        nf4.put("field_uuid", u(77));
        Json.asList(d3.get("Fields")).add(nf4);
        t.eq("stale105_after_append", c.get("stale105_after_append"), toObj(BejsonCore.getFieldMap(d3)));

        t.eq("add_ok", c.get("add_ok"), Boolean.valueOf(BejsonCore.addRecord(d, row(3L, "c"))));
        t.eq("add_bad", c.get("add_bad"), Boolean.valueOf(BejsonCore.addRecord(d, row(3L))));
        Object awu;
        try { BejsonCore.addRecord(d, row(u(9), 4L, "x")); awu = "NO ERROR"; } catch (IllegalArgumentException x) { awu = Json.arr("TypeError"); }
        t.eq("add_with_uuid", c.get("add_with_uuid"), awu);
        BejsonCore.addRecord(d, row(Boolean.TRUE, 4L, "x"));
        t.eq("add_len_plus1_nonstr", c.get("add_len_plus1_nonstr"), "NO ERROR");
        t.eq("add_len_plus1_empty_str", c.get("add_len_plus1_empty_str"), Boolean.valueOf(BejsonCore.addRecord(d, row("", 4L, "x"))));
        final Map<String, Object> a104 = plainMap("Format_Version", "104"); a104.put("Fields", new ArrayList<Object>()); a104.put("Values", new ArrayList<Object>());
        final Map<String, Object> aNone = Json.obj(); aNone.put("Fields", new ArrayList<Object>());
        t.eq("add_104", c.get("add_104"), excCore(new Runnable() { public void run() { BejsonCore.addRecord(a104, new ArrayList<Object>()); } }));
        t.eq("add_nover", c.get("add_nover"), excCore(new Runnable() { public void run() { BejsonCore.addRecord(aNone, new ArrayList<Object>()); } }));
        t.eq("count", c.get("count"), Long.valueOf(BejsonCore.getRecordCount(d)));
        t.eq("after_adds", c.get("after_adds"), m.apply(Json.deepCopy(d.get("Values"))));
        t.eq("update_ok", c.get("update_ok"), Boolean.valueOf(BejsonCore.updateField(d, 0, "name", "A")));
        t.eq("update_nofield", c.get("update_nofield"), Boolean.valueOf(BejsonCore.updateField(d, 0, "zz", 1L)));
        t.eq("update_badrow", c.get("update_badrow"), Boolean.valueOf(BejsonCore.updateField(d, 9, "name", 1L)));
        t.eq("update_negrow", c.get("update_negrow"), Boolean.valueOf(BejsonCore.updateField(d, -1, "name", 1L)));
        t.eq("update_uuid_col", c.get("update_uuid_col"), Json.arr(Long.valueOf(BejsonCore.getFieldIndex(d, "id"))));
        t.eq("after_update", c.get("after_update"), m.apply(Json.deepCopy(d.get("Values"))));
        t.eq("filter", c.get("filter"), m.apply(BejsonCore.filterRows(d, "name", "b")));
        t.eq("filter_nofield", c.get("filter_nofield"), BejsonCore.filterRows(d, "q", 1L));
        Map<String, Object> dd = BejsonCore.create105("T", fieldsU("v", "integer"), rows(row(1L), row(Boolean.TRUE), row(1.0), row(2L)));
        t.eq("filter_pyeq", c.get("filter_pyeq"), m.apply(BejsonCore.filterRows(dd, "v", 1L)));
        t.eq("remove_ok", c.get("remove_ok"), Boolean.valueOf(BejsonCore.removeRecord(d, 0)));
        t.eq("remove_bad", c.get("remove_bad"), Boolean.valueOf(BejsonCore.removeRecord(d, 10)));
        t.eq("remove_neg", c.get("remove_neg"), Boolean.valueOf(BejsonCore.removeRecord(d, -1)));
        Map<String, Object> ds = BejsonCore.create105("T", fieldsU("n", "string", "k", "integer"),
            rows(row("b", 2L), row(null, 1L), row("a", 2L), row("c", 1L)));
        BejsonCore.sortByField(ds, "k");
        t.eq("sort_k", c.get("sort_k"), m.apply(Json.deepCopy(ds.get("Values"))));
        BejsonCore.sortByField(ds, "k", true);
        t.eq("sort_k_rev", c.get("sort_k_rev"), m.apply(Json.deepCopy(ds.get("Values"))));
        BejsonCore.sortByField(ds, "n");
        t.eq("sort_n", c.get("sort_n"), m.apply(Json.deepCopy(ds.get("Values"))));
        BejsonCore.sortByField(ds, "nope");
        Map<String, Object> bad = Json.obj(); bad.put("Format", 1L);
        t.eq("is_valid", c.get("is_valid"), Json.arr(Boolean.valueOf(BejsonCore.isValid(Json.asMap(dicts.get("ok105")))), Boolean.valueOf(BejsonCore.isValid(bad))));
        t.eq("version", c.get("version"), Json.arr(BejsonCore.getVersion(Json.asMap(dicts.get("ok105a"))), BejsonCore.getVersion(Json.obj())));
        t.eq("stats", c.get("stats"), BejsonCore.getStats(Json.asMap(dicts.get("ok105"))));
        Map<String, Object> sIn = plainMap("a", 1L, "_b", 2L, "*c", 3L, "d_", 4L, "Fields", new ArrayList<Object>(), "_bejson_field_map", Json.obj());
        t.eq("serialize", c.get("serialize"), BejsonCore.serialize(sIn));
        t.eq("strip_cache", c.get("strip_cache"), Json.arr(
            BejsonCore.stripPersistedCache(plainMap("a", 1L, "_bejson_field_map", plainMap("x", 1L), "_bejson_field_map_fp", 2L)),
            BejsonCore.stripPersistedCache(Json.arr(1L)), BejsonCore.stripPersistedCache(Long.valueOf(5))));
        Object[][] co = {{null, "integer"}, {1L, "integer"}, {"x", "string"}, {1.5, "number"}, {Boolean.TRUE, "boolean"}, {Json.arr(1L), "array"},
            {plainMap("a", 1L), "object"}, {"x", "weird"}};
        List<Object> cg = new ArrayList<Object>();
        for (Object[] p : co) cg.add(BejsonCore.coerceValue(p[0], p[1]));
        t.eq("coerce", c.get("coerce"), cg);
        Object[][] ce = {{"coerce_bool_int", Boolean.TRUE, "integer"}, {"coerce_str_num", "1", "number"}, {"coerce_bool_num", Boolean.FALSE, "number"},
            {"coerce_nan", Double.valueOf(Double.NaN), "number"}, {"coerce_inf", Double.valueOf(Double.NEGATIVE_INFINITY), "number"},
            {"coerce_float_int", Double.valueOf(1.0), "integer"}, {"coerce_int_str", 1L, "string"}, {"coerce_list_obj", Json.arr(1L), "object"},
            {"coerce_dict_arr", Json.obj(), "array"}, {"coerce_int_bool", 1L, "boolean"}};
        for (final Object[] p : ce) {
            t.eq((String) p[0], c.get((String) p[0]), excCore(new Runnable() { public void run() { BejsonCore.coerceValue(p[1], p[2]); } }));
        }

        // ---- files
        File td = TestKit.tempDir("parityA");
        String p = td.getPath() + "/sub/x.bejson";
        Map<String, Object> doc = Json.asMap(Json.deepCopy(dicts.get("ok105")));
        Json.asList(doc.get("Values")).add(row(u(0xA04), 4L, "é😀\u007f", 0.1, Boolean.TRUE));
        BejsonCore.getFieldMap(doc);
        doc.put("_other", 5L);
        doc.put("*star", 1L);
        t.eq("atomic_write_ok", ex.get("atomic_write_ok"), Boolean.valueOf(BejsonCore.atomicWrite(p, doc)));
        t.eq("atomic_write_bytes", ex.get("atomic_write_bytes"), PyFs.readText(p));
        t.eq("atomic_write_listing", ex.get("atomic_write_listing"), Json.asList(PyFs.listdir(new File(p).getParent())));
        Map<String, Object> unser = Json.obj(); unser.put("a", new java.util.HashSet<Object>(Arrays.asList(1, 2)));
        t.eq("atomic_write_unserializable", ex.get("atomic_write_unserializable"), Boolean.valueOf(safeWrite(td.getPath() + "/y.bejson", unser)));
        t.eq("atomic_write_leftovers", ex.get("atomic_write_leftovers"), Json.asList(PyFs.listdir(td.getPath())));
        String w = td.getPath() + "/cache.bejson";
        Map<String, Object> wd = Json.asMap(Json.deepCopy(dicts.get("ok105"))); wd.put("_bejson_field_map", plainMap("id", 0L)); wd.put("_bejson_field_map_fp", Json.arr(1L));
        writeRaw(w, Json.dumps(wd));
        Map<String, Object> ld = BejsonCore.loadFile(w);
        t.check("load non-null", ld != null);
        t.eq("load_strips_cache", ex.get("load_strips_cache"), Json.arr(Boolean.valueOf(!ld.containsKey("_bejson_field_map")), Boolean.valueOf(!ld.containsKey("_bejson_field_map_fp"))));
        t.eq("load_warms", ex.get("load_warms"), Json.arr(cls(ld.get("_bejson_field_map")), sortedKeys(ld.get("_bejson_field_map"))));
        String w104 = td.getPath() + "/v104.bejson";
        writeRaw(w104, Json.dumps(Json.asMap(Json.deepCopy(dicts.get("v104")))));
        Map<String, Object> l104 = BejsonCore.loadFile(w104);
        t.eq("load_104_not_warmed", ex.get("load_104_not_warmed"), Boolean.valueOf(l104 != null && !l104.containsKey("_bejson_field_map")));
        t.check("load_missing", BejsonCore.loadFile(td.getPath() + "/nope.json") == null);
        writeRaw(td.getPath() + "/bad.json", "{");
        t.check("load_bad", BejsonCore.loadFile(td.getPath() + "/bad.json") == null);
        t.check("load_empty_path", BejsonCore.loadFile("") == null);
        List<Object> lsx = Json.asList(ex.get("load_string"));
        t.eq("load_string", lsx, Json.arr(BejsonCore.loadString("{\"a\":1}"), BejsonCore.loadString("{"),
            BejsonCore.loadString(Json.dumps(Json.asMap(Json.deepCopy(dicts.get("ok105"))))).get("Format_Version")));
        Map<String, Object> lsd = Json.asMap(Json.deepCopy(dicts.get("ok105"))); lsd.put("_bejson_field_map", plainMap("x", 1L));
        t.eq("load_string_warm", ex.get("load_string_warm"), sortedKeys(BejsonCore.loadString(Json.dumps(lsd)).get("_bejson_field_map")));
        t.eq("validate_file_ok", ex.get("validate_file_ok"), Boolean.valueOf(BejsonValidator.validateBejson(p, true).valid));
        t.eq("validate_file_cache_persisted", ex.get("validate_file_cache_persisted"), resMap(BejsonValidator.validateBejson(w, true)));
        BejsonValidator.ValidationResult mr = BejsonValidator.validateBejson(td.getPath() + "/none.json", true);
        Map<String, Object> exm = Json.asMap(ex.get("validate_file_missing"));
        t.eq("validate_file_missing valid", exm.get("valid"), Boolean.valueOf(mr.valid));
        t.eq("validate_file_missing msg", Json.asList(exm.get("errors")).get(0).toString().replaceAll("^File not found: .*/", "File not found: "),
            mr.errors.get(0).replaceAll("^File not found: .*/", "File not found: "));
        t.eq("validate_file_roundtrip_errors", ex.get("validate_file_roundtrip_errors"), new ArrayList<Object>(BejsonValidator.validateBejson(p, true).errors));
        String lk = td.getPath() + "/lockme";
        t.eq("simple_lock", ex.get("simple_lock"), Json.arr(Boolean.valueOf(BejsonCore.acquireLock(lk, 1)), Boolean.valueOf(BejsonCore.acquireLock(lk, 0)),
            Boolean.valueOf(new File(lk + ".lock").isDirectory())));
        BejsonCore.releaseLock(lk); BejsonCore.releaseLock(lk);
        t.eq("simple_lock_released", ex.get("simple_lock_released"), Boolean.valueOf(!new File(lk + ".lock").exists()));
        PyFs.rmtree(td.getPath());
        t.finish();
    }

    /** UuidNorm that shares the mapping of another one but keeps one fixed identifier literal. */
    private static final class UuidNormKeep {
        private final UuidNorm base;
        private final String keep;

        UuidNormKeep(UuidNorm base, String keep) { this.base = base; this.keep = keep; }

        Object apply(Object o) {
            if (o instanceof Map) {
                Map<String, Object> out = new java.util.LinkedHashMap<String, Object>();
                for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) out.put(String.valueOf(e.getKey()), apply(e.getValue()));
                return out;
            }
            if (o instanceof List) {
                List<Object> out = new ArrayList<Object>();
                for (Object v : (List<?>) o) out.add(apply(v));
                return out;
            }
            if (keep.equals(o)) return o;
            return base.apply(o);
        }
    }

    private static void writeRaw(String path, String text) {
        try {
            File parent = new File(path).getParentFile();
            if (parent != null) parent.mkdirs();
            java.nio.file.Files.write(new File(path).toPath(), text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } catch (java.io.IOException e) { throw new RuntimeException(e); }
    }

    private static boolean safeWrite(String path, Map<String, Object> m) {
        try { return BejsonCore.atomicWrite(path, m); } catch (RuntimeException e) { return false; }
    }
}
