/*
 * File Name:       ParityMfdb.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/ParityMfdb.java
 * Description:     Differential driver for MfdbCore: replays the op sequences from dev/parity/parity_py_mfdb.py
 *                  (mfdb_cases.json) in a fresh temp dir per case and compares normalised results plus a snapshot of all
 *                  database files after every step with the Python reference trace.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   9b52e8a1-4d37-4c06-b7f9-1e08a3d5c642
 */
package com.boehnenelton.bejson.core105;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class ParityMfdb {
    private ParityMfdb() { }

    static final Pattern EMB = Pattern.compile("[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");
    static final Pattern TS = Pattern.compile("\\d{4}-\\d\\d-\\d\\dT\\d\\d:\\d\\d:\\d\\d(?:\\.\\d+)?(?:Z|[+-]\\d\\d:?\\d\\d)?");
    static final String DEAD = "00000000-0000-4000-8000-00000000dead";

    static final class Norm {
        final Map<String, String> seen = new LinkedHashMap<String, String>();
        String root = "";

        String s(String t) {
            if (!root.isEmpty()) t = t.replace(root, "<ROOT>");
            t = TS.matcher(t).replaceAll("<TS>");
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
                for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) {
                    if (String.valueOf(e.getKey()).startsWith("_bejson_")) continue;
                    String ks = String.valueOf(e.getKey());
                    out.put(s(ks), ("pid".equals(ks) || "duration_ms".equals(ks)) ? "<N>"
                            : ("top_3_slowest".equals(ks) && e.getValue() instanceof List) ? (Object) Long.valueOf(((List<?>) e.getValue()).size())
                            : apply(e.getValue()));
                }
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

    @SuppressWarnings("unchecked")
    static Object ref(String m, String ent, int i) {
        try {
            List<Object> rows = (List<Object>) MfdbCore.getEntityDoc(m, ent).get("Values");
            return ((List<Object>) rows.get(i)).get(0);
        } catch (RuntimeException e) {
            return DEAD;
        }
    }

    @SuppressWarnings("unchecked")
    static List<Object> resolve(String m, List<Object> vals) {
        List<Object> out = new ArrayList<Object>();
        for (Object v : vals) {
            if (v instanceof String && ((String) v).startsWith("ref:")) {
                String[] p = ((String) v).split(":");
                out.add(ref(m, p[1], Integer.parseInt(p[2])));
            } else out.add(v);
        }
        return out;
    }

    static void snapshotInto(File dir, String rel, Map<String, Object> snap, Norm n) {
        File[] fs = dir.listFiles();
        if (fs == null) return;
        Arrays.sort(fs);
        // os.walk order: this directory's files first, then each sub-directory.
        for (int pass = 0; pass < 2; pass++) {
            for (File f : fs) {
                String r = rel.isEmpty() ? f.getName() : rel + "/" + f.getName();
                boolean isDir = f.isDirectory() && !Files.isSymbolicLink(f.toPath());
                if (pass == 0 && isDir) continue;
                if (pass == 1) { if (isDir) snapshotInto(f, r, snap, n); continue; }
                if (f.isDirectory()) continue;
                if (r.contains(".lock") || f.getName().startsWith(".mfdb_tx")) continue;
                String nrel = n.s(r);
                try {
                    Object v = n.apply(Json.loads(PyFs.readText(f.getPath())));
                    if (f.getName().startsWith("meta-") && v instanceof Map) {
                        Object vals = ((Map<?, ?>) v).get("Values");
                        if (vals instanceof List) {
                            for (Object row : (List<?>) vals) {
                                if (row instanceof List && ((List<?>) row).size() > 8) {
                                    @SuppressWarnings("unchecked") List<Object> rl = (List<Object>) row;
                                    rl.set(7, "<N>"); rl.set(8, "<PID>");
                                }
                            }
                        }
                    }
                    snap.put(nrel, v);
                } catch (RuntimeException e) {
                    snap.put(nrel, "<nonjson>");
                }
            }
        }
    }

    static Object snapshot(String root, Norm n) {
        Map<String, Object> snap = new LinkedHashMap<String, Object>();
        snapshotInto(new File(root), "", snap, n);
        return snap;
    }

    @SuppressWarnings("unchecked")
    static Object doStep(String m, String root, Map<String, Object> st) {
        String op = (String) st.get("op");
        String e = (String) st.get("ent");
        if (op.equals("add105")) return MfdbCore.addEntityRecord105(m, e, resolve(m, (List<Object>) st.get("vals")));
        if (op.equals("upd105")) return MfdbCore.updateEntityRecord105(m, e, ref(m, e, ((Number) st.get("i")).intValue()), (String) st.get("field"), resolve(m, Arrays.asList(st.get("v"))).get(0));
        if (op.equals("del105")) return MfdbCore.deleteEntityRecord105(m, e, ref(m, e, ((Number) st.get("i")).intValue()));
        if (op.equals("add")) return MfdbCore.addEntityRecord(m, e, resolve(m, (List<Object>) st.get("vals")));
        if (op.equals("remove")) return MfdbCore.removeEntityRecord(m, e, ((Number) st.get("i")).intValue());
        if (op.equals("update")) return MfdbCore.updateEntityRecord(m, e, ((Number) st.get("i")).intValue(), (String) st.get("field"), st.get("v"));
        if (op.equals("bulk")) return MfdbCore.updateEntityRecordBulk(m, e, ((Number) st.get("i")).intValue(), (Map<String, Object>) st.get("updates"));
        if (op.equals("sync")) return Long.valueOf(MfdbCore.syncManifestCount(m, e));
        if (op.equals("sync_all")) return MfdbCore.syncAllCounts(m);
        if (op.equals("stats")) return MfdbCore.getStats(m);
        if (op.equals("load_manifest")) return MfdbCore.loadManifest(m);
        if (op.equals("load_entity")) return MfdbCore.loadEntity(m, e);
        if (op.equals("entity_doc")) return MfdbCore.getEntityDoc(m, e);
        if (op.equals("query")) {
            final String field = (String) st.get("field");
            final Object v = st.get("v");
            return MfdbCore.queryEntity(m, e, new MfdbCore.RowPredicate() {
                public boolean test(Map<String, Object> r) { return Json.pyEquals(r.get(field), v); }
            });
        }
        if (op.equals("index")) return MfdbCore.buildIndex(m, e, (String) st.get("field"));
        if (op.equals("join")) return MfdbCore.join(m, (String) st.get("from"), (String) st.get("to"), (String) st.get("fk"), (String) st.get("pk"));
        if (op.equals("discover")) {
            String w = (String) st.get("which");
            String p = w.equals("manifest") ? m : w.equals("entity") ? PyFs.join(PyFs.join(root, "data"), st.get("ent") + ".bejson") : PyFs.join(root, "nope.bejson");
            return MfdbCore.discover(p);
        }
        if (op.equals("deep_verify")) return MfdbCore.deepVerify(m);
        if (op.equals("self_heal")) return MfdbCore.selfHeal(m);
        if (op.equals("enable_ref")) { MfdbCore.enableRefIntegrity(m); return null; }
        if (op.equals("disable_ref")) { MfdbCore.disableRefIntegrity(m); return null; }
        if (op.equals("droppable")) return MfdbCore.checkEntityDroppable(m, e);
        if (op.equals("register")) return Boolean.valueOf(MfdbCore.registerEntity(m, (Map<String, Object>) st.get("record")));
        if (op.equals("unregister")) return Boolean.valueOf(MfdbCore.unregisterEntity(m, (String) st.get("name")));
        if (op.equals("create_entity")) return MfdbCore.createEntityFile(m, (String) st.get("name"), (List<Object>) Json.deepCopy(st.get("fields")));
        if (op.equals("debug_on")) {
            int cap = st.get("cap") == null ? 500 : ((Number) st.get("cap")).intValue();
            return MfdbCore.enableDebug(m, cap, Boolean.TRUE.equals(st.get("reads")));
        }
        if (op.equals("debug_off")) { MfdbCore.disableDebug(m); return null; }
        if (op.equals("debug_log")) return MfdbCore.getDebugLog(m);
        if (op.equals("failed_ops")) return MfdbCore.getFailedOps(m);
        if (op.equals("debug_summary")) return MfdbCore.debugSummary(m);
        if (op.equals("debug_clear")) return Long.valueOf(MfdbCore.clearDebugLog(m));
        if (op.equals("drift")) return MfdbCore.detectSchemaDrift(m);
        if (op.equals("recover")) return Boolean.valueOf(MfdbCore.recoverJournal(m));
        if (op.equals("corrupt")) { corrupt(m, root, st); return null; }
        throw new IllegalArgumentException(op);
    }

    @SuppressWarnings("unchecked")
    static void corrupt(String m, String root, Map<String, Object> st) {
        String k = (String) st.get("kind");
        Map<String, Object> doc = Json.asMap(Json.loads(PyFs.readText(m)));
        String ep = PyFs.join(PyFs.join(root, "data"), st.get("ent") + ".bejson");
        if (k.equals("count_off")) {
            List<Object> fields = (List<Object>) doc.get("Fields");
            int ci = -1;
            for (int i = 0; i < fields.size(); i++) if ("record_count".equals(((Map<String, Object>) fields.get(i)).get("name"))) ci = i;
            for (Object r : (List<Object>) doc.get("Values")) ((List<Object>) r).set(ci + 1, Long.valueOf(99));
        } else if (k.equals("drop_file")) {
            new File(ep).delete();
        } else if (k.equals("drop_manifest_row")) {
            List<Object> v = (List<Object>) doc.get("Values");
            doc.put("Values", new ArrayList<Object>(v.subList(Math.min(1, v.size()), v.size())));
        } else if (k.equals("manifest_hierarchy")) {
            doc.put("Records_Type", Json.arr("wrong"));
        } else if (k.equals("entity_hierarchy") && new File(ep).exists()) {
            Map<String, Object> d = Json.asMap(Json.loads(PyFs.readText(ep)));
            d.put("Records_Type", Json.arr("Wrong"));
            PyFs.writeText(ep, Json.dumps(d));
        } else if (k.equals("entity_short_row") && new File(ep).exists()) {
            Map<String, Object> d = Json.asMap(Json.loads(PyFs.readText(ep)));
            List<Object> v = (List<Object>) d.get("Values");
            if (!v.isEmpty()) { List<Object> r0 = (List<Object>) v.get(0); r0.remove(r0.size() - 1); }
            PyFs.writeText(ep, Json.dumps(d));
        }
        PyFs.writeText(m, Json.dumps(doc));
    }

    static void deleteTree(File f) {
        // Never follow symlinks: delete the link itself.
        if (Files.isSymbolicLink(f.toPath())) { f.delete(); return; }
        File[] c = f.listFiles();
        if (c != null) for (File x : c) deleteTree(x);
        f.delete();
    }

    @SuppressWarnings("unchecked")
    static List<Object> run(Map<String, Object> c, List<Object> seed, List<Object> ents) throws IOException {
        Path tmp = Files.createTempDirectory("mfdbj_");
        try {
            Norm n = new Norm();
            List<Object> tr = new ArrayList<Object>();
            String droot = PyFs.join(tmp.toString(), "db");
            List<Map<String, Object>> entities = (List<Map<String, Object>>) (List<?>) Json.deepCopy(ents);
            String m = MfdbCore.createDatabase(droot, "pdb", entities, "", "1.0.0", "Elton Boehnen", "1.40", "Master",
                    Boolean.TRUE.equals(c.get("debug")), 500, false);
            n.root = droot;
            if (Boolean.TRUE.equals(c.get("ref_integrity"))) MfdbCore.enableRefIntegrity(m);
            for (Object sd : seed) doStep(m, droot, (Map<String, Object>) sd);
            tr.add(snapshot(droot, n));
            for (Object so : (List<Object>) c.get("steps")) {
                Map<String, Object> e;
                try {
                    Object r = doStep(m, droot, (Map<String, Object>) so);
                    e = obj("ok", n.apply(r));
                } catch (MfdbCoreException ex) {
                    e = obj("err", n.s(ex.getMessage()), "code", Long.valueOf(ex.code));
                } catch (RuntimeException ex) {
                    e = obj("err", "OTHER");
                }
                tr.add(e);
                tr.add(snapshot(droot, n));
            }
            return tr;
        } finally {
            deleteTree(tmp.toFile());
        }
    }

    static String sig(Object o) { return Json.dumps(Json.loads(Json.dumps(o)), -1, true, true); }

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws IOException {
        Map<String, Object> top = Json.asMap(Json.loads(PyFs.readText(PyFs.join(args[0], "mfdb_cases.json"))));
        List<Object> seed = (List<Object>) top.get("seed");
        List<Object> ents = (List<Object>) top.get("entities");
        List<Object> cases = (List<Object>) top.get("cases");
        int pass = 0, fail = 0, shown = 0;
        for (int ci = 0; ci < cases.size(); ci++) {
            Map<String, Object> c = Json.asMap(cases.get(ci));
            List<Object> exp = (List<Object>) c.get("trace");
            List<Object> got = run(c, seed, ents);
            boolean ok = exp.size() == got.size();
            for (int i = 0; ok && i < exp.size(); i++) ok = sig(exp.get(i)).equals(sig(got.get(i)));
            if (ok) { pass++; continue; }
            fail++;
            if (shown++ < 8) {
                for (int i = 0; i < Math.max(exp.size(), got.size()); i++) {
                    String x = i < exp.size() ? sig(exp.get(i)) : "<missing>", y = i < got.size() ? sig(got.get(i)) : "<missing>";
                    if (!x.equals(y)) {
                        int step = (i - 1) / 2;
                        List<Object> steps = (List<Object>) c.get("steps");
                        System.out.println("FAIL case " + ci + " trace[" + i + "] step=" + (i >= 1 && step < steps.size() ? sig(steps.get(step)) : "init"));
                        System.out.println("  " + firstDiff(Json.loads(x), Json.loads(y), ""));
                        break;
                    }
                }
            }
        }
        System.out.println("ParityMfdb: " + pass + " passed, " + fail + " failed");
        System.exit(fail == 0 ? 0 : 1);
    }

    static String firstDiff(Object a, Object b, String path) {
        if (a instanceof Map && b instanceof Map) {
            Map<?, ?> ma = (Map<?, ?>) a, mb = (Map<?, ?>) b;
            for (Object k : ma.keySet()) {
                if (!mb.containsKey(k)) return path + "/" + k + " missing in got";
                String d = firstDiff(ma.get(k), mb.get(k), path + "/" + k);
                if (d != null) return d;
            }
            for (Object k : mb.keySet()) if (!ma.containsKey(k)) return path + "/" + k + " extra in got";
            return null;
        }
        if (a instanceof List && b instanceof List) {
            List<?> la = (List<?>) a, lb = (List<?>) b;
            for (int i = 0; i < Math.min(la.size(), lb.size()); i++) {
                String d = firstDiff(la.get(i), lb.get(i), path + "[" + i + "]");
                if (d != null) return d;
            }
            return la.size() == lb.size() ? null : path + " size " + la.size() + " vs " + lb.size();
        }
        return sig(a).equals(sig(b)) ? null : path + ": exp=" + cut(sig(a)) + " got=" + cut(sig(b));
    }

    static String cut(String s) { return s.length() > 900 ? s.substring(0, 900) + "..." : s; }
}
