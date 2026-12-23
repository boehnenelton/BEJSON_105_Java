/*
 * File Name:       SmokeMfdb.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/SmokeMfdb.java
 * Description:     Java half of the MFDB 1.40 interop smoke test: builds a DB with an FK + cascade, exercises FK rejection,
 *                  validates strictly, and leaves the DB in <outdir>/db for the Python oracle to validate and keep mutating.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class SmokeMfdb {
    private SmokeMfdb() { }

    private static int fails = 0;
    private static int passes = 0;

    private static void check(boolean ok, String what) {
        if (ok) passes++; else { fails++; System.out.println("FAIL " + what); }
    }

    private static Map<String, Object> f(String n, String t) {
        Map<String, Object> m = new LinkedHashMap<String, Object>();
        m.put("name", n);
        m.put("type", t);
        return m;
    }

    private static void readMode(String out) {
        String manifest = PyFs.join(PyFs.join(out, "db2"), "105a.mfdb.bejson");
        Object cu = Json.asMap(Json.loads(PyFs.readText(PyFs.join(out, "smoke_meta2.json")))).get("customer_uuid");
        MfdbValidator.MfdbValidationResult r = MfdbValidator.validateMfdbDatabase(manifest, true);
        check(r.valid, "python-built db valid (strict): " + r.errors);
        boolean restricted = false;
        check(MfdbCore.checkEntityDroppable(manifest, "customers").size() == 1, "droppable check sees 1 ref");
        MfdbCore.deleteEntityRecord105(manifest, "customers", cu);
        Map<String, Object> od = Json.asMap(Json.loads(PyFs.readText(PyFs.join(PyFs.join(PyFs.join(out, "db2"), "data"), "orders.bejson"))));
        check(Json.asList(od.get("Values")).isEmpty(), "java cascade removed python-built order");
        r = MfdbValidator.validateMfdbDatabase(manifest, true);
        check(r.valid, "post-cascade valid: " + r.errors);
        System.out.println("SmokeMfdb(read): " + passes + " passed, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }

    public static void main(String[] args) {
        String out = args[0];
        if (args.length > 1 && "read".equals(args[1])) { readMode(out); return; }
        String root = PyFs.join(out, "db");
        List<Map<String, Object>> ents = new ArrayList<Map<String, Object>>();
        Map<String, Object> c = new LinkedHashMap<String, Object>();
        c.put("name", "customers");
        List<Object> cf = new ArrayList<Object>();
        cf.add(f("name", "string"));
        c.put("fields", cf);
        ents.add(c);
        Map<String, Object> o = new LinkedHashMap<String, Object>();
        o.put("name", "orders");
        List<Object> of = new ArrayList<Object>();
        Map<String, Object> fk = f("customer_id", "string");
        fk.put("fk_target_entity", "customers");
        fk.put("fk_on_delete", "cascade");
        of.add(fk);
        of.add(f("total", "number"));
        o.put("fields", of);
        ents.add(o);

        String manifest = MfdbCore.createDatabase(root, "smoke", ents);
        check(MfdbValidator.validateMfdbDatabase(manifest).valid, "fresh db valid");
        MfdbCore.enableRefIntegrity(manifest);

        List<Object> v = new ArrayList<Object>();
        v.add("Alice");
        Map<String, Object> doc = MfdbCore.addEntityRecord105(manifest, "customers", v);
        List<Object> rows = Json.asList(doc.get("Values"));
        Object cuuid = Json.asList(rows.get(rows.size() - 1)).get(0);

        List<Object> ov = new ArrayList<Object>();
        ov.add(cuuid);
        ov.add(Double.valueOf(10.5));
        MfdbCore.addEntityRecord105(manifest, "orders", ov);

        List<Object> bad = new ArrayList<Object>();
        bad.add("00000000-0000-4000-8000-000000000000");
        bad.add(Double.valueOf(1.0));
        boolean rejected = false;
        try {
            MfdbCore.addEntityRecord105(manifest, "orders", bad);
        } catch (MfdbCoreException e) {
            rejected = e.code == BejsonErrors.E_MFDB_FK_UNRESOLVED;
        }
        check(rejected, "dangling FK rejected");

        MfdbValidator.MfdbValidationResult r = MfdbValidator.validateMfdbDatabase(manifest, true);
        check(r.valid, "strict db valid: " + r.errors);
        check(MfdbCore.checkEntityDroppable(manifest, "customers").size() == 1, "customers not droppable (1 ref)");

        Map<String, Object> meta = new LinkedHashMap<String, Object>();
        meta.put("customer_uuid", cuuid);
        PyFs.writeText(PyFs.join(out, "smoke_meta.json"), Json.dumps(meta));
        System.out.println("SmokeMfdb: " + passes + " passed, " + fails + " failed");
        System.exit(fails == 0 ? 0 : 1);
    }
}
