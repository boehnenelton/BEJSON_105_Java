/*
 * File Name:       ParitySf.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/ParitySf.java
 * Description:     105SF differential driver: replays the scenarios of dev/parity/parity_py_sf.py against SfCore /
 *                  SfValidator and compares with the Python expected results (sf_expected.json).
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   c4a8e1d6-92b7-4f03-8e5a-6d1b3f7a9c20
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;

public final class ParitySf {
    private ParitySf() { }

    static int pass, fail;
    static Map<String, Object> res = new LinkedHashMap<String, Object>();
    static Map<String, Object> base;

    static String u(int n) { return String.format("00000000-0000-4000-8000-%012d", n); }

    static Map<String, Object> F(String name, String t, int n, String fkT, String fkA) {
        return SfCore.sfCoreDefineField(name, t, "105SF", u(n), fkT, fkA);
    }

    static Map<String, Object> obj(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i < kv.length; i += 2) m.put((String) kv[i], kv[i + 1]);
        return m;
    }

    static List<Map<String, Object>> fl(Map<String, Object>... f) {
        List<Map<String, Object>> l = new ArrayList<Map<String, Object>>();
        Collections.addAll(l, f);
        return l;
    }

    static Object fresh() { return Json.loads(Json.dumps(SfCore.sfCoreSerialize(base))); }

    static Map<String, Object> freshMap() { return Json.asMap(fresh()); }

    @SuppressWarnings("unchecked")
    static Map<String, Object> build() {
        Map<String, List<Map<String, Object>>> ents = new LinkedHashMap<String, List<Map<String, Object>>>();
        ents.put("Customer", fl(F("name", "string", 1, null, null), F("age", "integer", 2, null, null)));
        ents.put("Order", fl(F("cust", "string", 3, "Customer", "cascade"), F("total", "number", 4, null, null)));
        ents.put("Item", fl(F("ord", "string", 5, "Order", "cascade"), F("sku", "string", 6, null, null)));
        ents.put("Note", fl(F("cust", "string", 7, "Customer", "null"), F("txt", "string", 8, null, null)));
        ents.put("Pin", fl(F("cust", "string", 9, "Customer", "restrict")));
        ents.put("Node", fl(F("parent", "string", 10, "Node", "cascade"), F("tag", "object", 11, null, null)));
        Map<String, Object> d = SfCore.sfCoreCreateDocument(ents);
        add(d, "Customer", obj("name", "a", "age", 1L), 201);
        add(d, "Customer", obj("name", "b", "age", 2L), 202);
        add(d, "Customer", obj("name", "c"), 203);
        add(d, "Order", obj("cust", u(201), "total", 1.5), 211);
        add(d, "Order", obj("cust", u(201), "total", 2L), 212);
        add(d, "Order", obj("cust", u(202)), 213);
        add(d, "Item", obj("ord", u(211), "sku", "x"), 221);
        add(d, "Item", obj("ord", u(213), "sku", "y"), 222);
        add(d, "Note", obj("cust", u(201), "txt", "n1"), 231);
        add(d, "Note", obj("cust", u(203), "txt", "n3"), 232);
        add(d, "Pin", obj("cust", u(202)), 241);
        add(d, "Node", obj("tag", obj("a", Json.arr(1L, 2L))), 251);
        add(d, "Node", obj("parent", u(251)), 252);
        SfCore.sfCoreUpdateRecord(d, "Node", u(251), obj("parent", u(252)));
        return d;
    }

    static String add(Map<String, Object> d, String ent, Map<String, Object> rec, int n) {
        return SfCore.sfCoreAddRecord(d, ent, rec, u(n), null, true);
    }

    static void run(String name, Callable<Object> fn) {
        try {
            res.put(name, obj("ok", fn.call()));
        } catch (SfCore.SfCoreException e) {
            res.put(name, obj("err", e.getMessage(), "code", Long.valueOf(e.code)));
        } catch (Exception e) {
            res.put(name, obj("err", "JAVA " + e, "code", null));
        }
    }

    static List<Object> errs(List<SfValidator.SfValidationError> l) {
        List<Object> o = new ArrayList<Object>();
        for (SfValidator.SfValidationError e : l) o.add(Json.arr(Long.valueOf(e.code), e.message));
        return o;
    }

    static void delete(String ent, String rid) {
        final Map<String, Object> d = freshMap();
        SfCore.sfCoreGetFieldMap(d);
        final String e2 = ent, r2 = rid;
        run("delete_" + ent + "_" + rid.substring(rid.length() - 3), new Callable<Object>() {
            @SuppressWarnings("unchecked")
            public Object call() {
                Map<String, Object> r = SfCore.sfCoreDeleteRecord(d, e2, r2);
                List<Object> nl = new ArrayList<Object>((List<Object>) r.get("nullified"));
                Collections.sort(nl, PyOps.comparator());
                Map<String, Object> counts = new LinkedHashMap<String, Object>();
                for (Object e : (List<Object>) d.get("Records_Type")) counts.put((String) e, Long.valueOf(((List<Object>) d.get("Values_" + e)).size()));
                return obj("deleted", r.get("deleted"), "nullified", nl, "valid", Boolean.valueOf(SfValidator.validateSfDocument(d).valid), "counts", counts);
            }
        });
    }

    interface Mut { void apply(Map<String, Object> x); }

    @SuppressWarnings("unchecked")
    static List<Object> L(Map<String, Object> x, String k) { return (List<Object>) x.get(k); }

    static Map<String, Object> fd(String name, String type, int n, String fkT, String fkA) {
        Map<String, Object> m = obj("name", name, "type", type);
        if (n >= 0) m.put("field_uuid", u(n));
        if (fkT != null) m.put("fk_target_entity", fkT);
        if (fkA != null) m.put("fk_on_delete", fkA);
        return m;
    }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        String out = args[0];
        base = build();
        res.put("base_valid", Boolean.valueOf(SfValidator.validateSfDocument(base).valid));
        res.put("base_strict_errors", errs(SfValidator.validateSfDocument(base).errors));
        Object[][] dels = {{"Customer", 201}, {"Customer", 202}, {"Customer", 203}, {"Order", 211}, {"Item", 221}, {"Node", 251}, {"Customer", 999}};
        for (Object[] x : dels) delete((String) x[0], u((Integer) x[1]));
        delete("Nope", u(1));
        {
            Map<String, Object> d = freshMap();
            SfCore.sfCoreGetFieldMap(d);
            String before = Json.dumps(SfCore.sfCoreSerialize(d));
            try { SfCore.sfCoreDeleteRecord(d, "Customer", u(202)); } catch (SfCore.SfCoreException e) { /* expected */ }
            res.put("delete_restrict_untouched", Boolean.valueOf(Json.dumps(SfCore.sfCoreSerialize(d)).equals(before)));
        }
        final Map<String, Object> d = freshMap();
        run("add_dangling", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Order", obj("cust", u(999))); } });
        run("add_dangling_noenforce", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Order", obj("cust", u(999)), u(300), null, false); } });
        run("add_type", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Customer", obj("age", "x")); } });
        run("add_bool_int", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Customer", obj("age", Boolean.TRUE)); } });
        run("add_float_int", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Customer", obj("age", Double.valueOf(1.0))); } });
        run("add_dup", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Customer", obj("name", "z"), u(201), null, true); } });
        run("add_baduuid", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Customer", obj("name", "z"), "nope", null, true); } });
        run("add_unknown_field", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Customer", obj("zzz", 1L, "aaa", 2L)); } });
        run("add_unknown_ent", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Zed", obj()); } });
        run("add_ok", new Callable<Object>() { public Object call() { return SfCore.sfCoreAddRecord(d, "Customer", obj("name", "ok", "age", null), u(400), null, true); } });
        run("get_records", new Callable<Object>() { public Object call() { return SfCore.sfCoreGetRecords(d, "Customer"); } });
        run("get_records_pred", new Callable<Object>() { public Object call() {
            return SfCore.sfCoreGetRecords(d, "Customer", new SfCore.Predicate() { public boolean test(Map<String, Object> r) { return r.get("age") != null; } }, null); } });
        run("get_by_uuid", new Callable<Object>() { public Object call() { return SfCore.sfCoreGetByUuid(d, "Order", u(213)); } });
        run("get_by_uuid_missing", new Callable<Object>() { public Object call() { return SfCore.sfCoreGetByUuid(d, "Order", u(9)); } });
        run("update_ok", new Callable<Object>() { public Object call() { return SfCore.sfCoreUpdateRecord(d, "Customer", u(201), obj("age", 7L)); } });
        run("update_missing", new Callable<Object>() { public Object call() { return SfCore.sfCoreUpdateRecord(d, "Customer", u(9), obj("age", 7L)); } });
        run("update_dangling", new Callable<Object>() { public Object call() { return SfCore.sfCoreUpdateRecord(d, "Order", u(211), obj("cust", u(9))); } });
        run("update_type", new Callable<Object>() { public Object call() { return SfCore.sfCoreUpdateRecord(d, "Order", u(211), obj("total", "q")); } });
        run("after_valid", new Callable<Object>() { public Object call() { return SfValidator.validateSfDocument(d).valid; } });
        run("fresh_after_mutation", new Callable<Object>() { public Object call() { return SfCore.sfCoreFieldMapIsFresh(d, null); } });
        L(d, "Fields_Customer").add(fd("extra", "string", 500, null, null));
        run("fresh_after_schema_change", new Callable<Object>() { public Object call() { return SfCore.sfCoreFieldMapIsFresh(d, null); } });
        L(d, "Fields_Customer").remove(L(d, "Fields_Customer").size() - 1);
        final Map<String, Object> d2 = freshMap();
        run("transaction", new Callable<Object>() { public Object call() {
            SfCore.sfCoreTransaction(d2, new SfCore.Mutation() { public void run(Map<String, Object> x) {
                L(x, "Fields_Customer").add(fd("extra", "string", 500, null, null));
                for (Object r : L(x, "Values_Customer")) ((List<Object>) r).add(null);
                SfCore.sfInvalidateCache(x);
            } });
            return Json.arr(SfCore.sfCoreFieldMapIsFresh(d2, null), d2.containsKey("_bejson_txn_active"), SfValidator.validateSfDocument(d2).valid);
        } });

        run("def_reserved", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("_x", "string"); } });
        run("def_recuuid", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("record_uuid", "string"); } });
        run("def_empty", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("", "string"); } });
        run("def_badtype", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("a", "any"); } });
        run("def_badver", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("a", "string", "104SF", null, null, null); } });
        run("def_baduuid", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("a", "string", "105SF", "x", null, null); } });
        run("def_fk_nonstr", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("a", "integer", "105SF", null, "E", null); } });
        run("def_fk_badact", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("a", "string", "105SF", null, "E", "zap"); } });
        run("def_act_no_target", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("a", "string", "105SF", null, null, "cascade"); } });
        run("def_fk_default", new Callable<Object>() { public Object call() { return SfCore.sfCoreDefineField("a", "string", "105SF", u(1), "E", null); } });
        run("create_one", new Callable<Object>() { public Object call() {
            Map<String, List<Map<String, Object>>> e = new LinkedHashMap<String, List<Map<String, Object>>>();
            e.put("A", fl(F("x", "string", 1, null, null)));
            return SfCore.sfCoreCreateDocument(e); } });
        run("create_badname", new Callable<Object>() { public Object call() {
            Map<String, List<Map<String, Object>>> e = new LinkedHashMap<String, List<Map<String, Object>>>();
            e.put("A", fl(F("x", "string", 1, null, null)));
            e.put("1B", fl(F("y", "string", 2, null, null)));
            return SfCore.sfCoreCreateDocument(e); } });
        run("create_dupuuid", new Callable<Object>() { public Object call() {
            Map<String, List<Map<String, Object>>> e = new LinkedHashMap<String, List<Map<String, Object>>>();
            e.put("A", fl(F("x", "string", 1, null, null)));
            e.put("B", fl(F("y", "string", 1, null, null)));
            return SfCore.sfCoreCreateDocument(e); } });
        run("create_badfk", new Callable<Object>() { public Object call() {
            Map<String, List<Map<String, Object>>> e = new LinkedHashMap<String, List<Map<String, Object>>>();
            e.put("A", fl(F("x", "string", 1, "Q", null)));
            e.put("B", fl(F("y", "string", 2, null, null)));
            return SfCore.sfCoreCreateDocument(e); } });

        Map<String, Mut> muts = new LinkedHashMap<String, Mut>();
        muts.put("creator", new Mut() { public void apply(Map<String, Object> x) { x.put("Format_Creator", "x"); } });
        muts.put("format", new Mut() { public void apply(Map<String, Object> x) { x.put("Format", "X"); } });
        muts.put("version", new Mut() { public void apply(Map<String, Object> x) { x.put("Format_Version", "105"); } });
        muts.put("rt_short", new Mut() { public void apply(Map<String, Object> x) { x.put("Records_Type", Json.arr("Customer")); } });
        muts.put("rt_dup", new Mut() { public void apply(Map<String, Object> x) { x.put("Records_Type", Json.arr("Customer", "Customer")); } });
        muts.put("rt_bad", new Mut() { public void apply(Map<String, Object> x) { x.put("Records_Type", Json.arr("Customer", "9x")); } });
        muts.put("missing_key", new Mut() { public void apply(Map<String, Object> x) { x.remove("Values_Pin"); } });
        muts.put("extra_key", new Mut() { public void apply(Map<String, Object> x) { x.put("Bogus", 1L); } });
        muts.put("fields_empty", new Mut() { public void apply(Map<String, Object> x) { x.put("Fields_Pin", new ArrayList<Object>()); } });
        muts.put("field_not_obj", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Pin").add(5L); } });
        muts.put("field_underscore", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Pin").add(fd("_a", "string", 600, null, null)); } });
        muts.put("field_recuuid", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Pin").add(fd("record_uuid", "string", 600, null, null)); } });
        muts.put("field_dup", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Customer").add(fd("name", "string", 600, null, null)); } });
        muts.put("field_type", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Customer").add(fd("q", "any", 600, null, null)); } });
        muts.put("field_nouuid", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Customer").add(fd("q", "string", -1, null, null)); } });
        muts.put("field_dupuuid", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Customer").add(fd("q", "string", 1, null, null)); } });
        muts.put("fk_unknown", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Pin").add(fd("q", "string", 600, "Zed", "null")); } });
        muts.put("fk_nonstring", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Pin").add(fd("q", "integer", 600, "Customer", "null")); } });
        muts.put("fk_badaction", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Pin").add(fd("q", "string", 600, "Customer", null)); } });
        muts.put("fk_action_only", new Mut() { public void apply(Map<String, Object> x) { L(x, "Fields_Pin").add(fd("q", "string", 600, null, "null")); } });
        muts.put("values_notlist", new Mut() { public void apply(Map<String, Object> x) { x.put("Values_Pin", "x"); } });
        muts.put("row_notlist", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Pin").add(5L); } });
        muts.put("row_len", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Pin").add(Json.arr(u(700))); } });
        muts.put("row_baduuid", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Pin").add(Json.arr("zz", null)); } });
        muts.put("row_dupuuid", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Pin").add(Json.arr(u(241), null)); } });
        muts.put("cell_type", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Customer").add(Json.arr(u(701), 5L, null)); } });
        muts.put("cell_bool", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Customer").add(Json.arr(u(701), "a", Boolean.TRUE)); } });
        muts.put("cell_float_int", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Customer").add(Json.arr(u(701), "a", Double.valueOf(1.5))); } });
        muts.put("dangling", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Pin").add(Json.arr(u(702), u(777))); } });
        muts.put("upper_uuid", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Pin").add(Json.arr(u(703).toUpperCase(), null)); } });
        muts.put("obj_cell_bad", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Node").add(Json.arr(u(704), null, Json.arr(1L))); } });
        muts.put("number_ok_int", new Mut() { public void apply(Map<String, Object> x) { L(x, "Values_Order").add(Json.arr(u(705), u(201), 3L)); } });
        Map<String, Object> vm = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Mut> m : muts.entrySet()) {
            Map<String, Object> x = freshMap();
            m.getValue().apply(x);
            SfValidator.SfValidationResult r = SfValidator.validateSfDocument(x, true, true);
            SfValidator.SfValidationResult r2 = SfValidator.validateSfDocument(x, true, false);
            vm.put(m.getKey(), obj("valid", r.valid, "errors", errs(r.errors), "nostrict", errs(r2.errors)));
        }
        res.put("validator", vm);
        Map<String, Object> x = freshMap();
        x.put("_bejson_field_map", obj());
        res.put("inmem_keys_nonpersisted", SfValidator.validateSfDocument(x).valid);
        List<Object> codes = new ArrayList<Object>();
        for (SfValidator.SfValidationError e : SfValidator.validateSfDocument(x, true, true).errors) codes.add(Long.valueOf(e.code));
        res.put("inmem_keys_persisted", codes);
        res.put("nondict", errs(SfValidator.validateSfDocument(new ArrayList<Object>()).errors));
        Map<String, Object> y = freshMap();
        L(y, "Values_Pin").add(Json.arr(u(702), u(777)));
        res.put("refint", errs(SfValidator.sfValidatorCheckReferentialIntegrity(y)));
        BejsonValidator.ValidationResult vb = BejsonValidator.validateBejson(freshMap(), false);
        res.put("validate_bejson_dispatch", Json.arr(vb.valid, new ArrayList<Object>(vb.errors)));

        Map<String, Object> exp = Json.asMap(Json.loads(PyFs.readText(PyFs.join(out, "sf_expected.json"))));
        Map<String, Object> got = Json.asMap(Json.loads(Json.dumps(res)));
        for (Map.Entry<String, Object> e : exp.entrySet()) {
            if (e.getKey().equals("validator")) {
                Map<String, Object> ev = Json.asMap(e.getValue()), gv = Json.asMap(got.get("validator"));
                for (Map.Entry<String, Object> v : ev.entrySet()) check("validator." + v.getKey(), v.getValue(), gv.get(v.getKey()));
            } else {
                check(e.getKey(), e.getValue(), got.get(e.getKey()));
            }
        }
        for (String k : got.keySet()) if (!exp.containsKey(k)) { fail++; System.out.println("EXTRA " + k); }
        System.out.println("ParitySf: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    static void check(String name, Object exp, Object got) {
        if (Json.pyEquals(exp, got) && Json.dumps(exp, 0, true, true).equals(Json.dumps(got, 0, true, true))) { pass++; return; }
        fail++;
        System.out.println("FAIL " + name + "\n  exp=" + Json.dumps(exp, 0, true, true) + "\n  got=" + Json.dumps(got, 0, true, true));
    }
}
