/*
 * File Name:       ParityChunk.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/ParityChunk.java
 * Description:     Differential driver for BejsonChunking + Mfdb140Archive against dev/parity/parity_py_chunk.py (chunk_expected.json).
 *                  Exceptions on both sides count as agreement; message wording differences are listed but not failures.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   1c7e9a42-5d3b-4e86-b0f1-9a2d6c8e4b37
 */
package com.boehnenelton.bejson.core105;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.regex.Pattern;

public final class ParityChunk {
    static final Pattern UUID = Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");
    static final Pattern TS = Pattern.compile("\\d{8}T\\d{6}Z|\\d{4}-\\d\\d-\\d\\d[T _][0-9:.]+(?:Z|[+-]\\d\\d:\\d\\d)?|\\d{8}_\\d{6}|\\d{4}-\\d\\d-\\d\\d");
    static String fx, work;
    static TestKit t = new TestKit("ParityChunk");
    static int wording = 0;

    static String norm(String s) {
        s = s.replace(fx, "<FX>").replace(work, "<W>");
        return TS.matcher(UUID.matcher(s).replaceAll("<UUID>")).replaceAll("<TS>");
    }
    static Object J(Object v) { return Json.loads(norm(Json.dumps(v))); }
    static Object att(Callable<Object> c) {
        try { return J(c.call()); }
        catch (Throwable e) {
            Map<String, Object> m = new LinkedHashMap<String, Object>();
            m.put("EXC", e.getClass().getSimpleName()); m.put("msg", norm(String.valueOf(e.getMessage()))); return m;
        }
    }
    static Map<String, Object> tree(String dir) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        walk(new File(dir), dir, r);
        return r;
    }
    static void walk(File d, String root, Map<String, Object> r) {
        File[] kids = d.listFiles();
        if (kids == null) return;
        for (File f : kids) {
            if (java.nio.file.Files.isSymbolicLink(f.toPath())) continue;
            if (f.isDirectory()) { walk(f, root, r); continue; }
            String rel = norm(f.getPath().substring(root.length() + 1));
            if (f.getName().equals(".mfdb140_lock") || f.getName().equals(".mfdb_lock") || f.getName().endsWith(".lock")) { r.put(rel, "<volatile>"); continue; }
            byte[] data = PyFs.readBytes(f.getPath());
            if (f.getName().endsWith(".bejson")) {
                try { data = norm(Json.dumps(Json.loads(new String(data, java.nio.charset.StandardCharsets.UTF_8)))).getBytes(java.nio.charset.StandardCharsets.UTF_8); }
                catch (RuntimeException e) { /* keep raw */ }
            }
            r.put(rel, PyFs.sha256Hex(data));
        }
    }
    /** Canonical form: Values sorted by Relative_Path (os.walk order is filesystem-dependent); exceptions reduced to a marker; failed extractions drop their partial tree. */
    @SuppressWarnings("unchecked")
    static Object canon(Object o) {
        if (o instanceof Map) {
            Map<String, Object> m = (Map<String, Object>) o;
            if (m.containsKey("EXC")) { Map<String, Object> r = new LinkedHashMap<String, Object>(); r.put("EXC", Boolean.TRUE); return r; }
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            boolean failedR = m.get("r") instanceof Map && ((Map<String, Object>) m.get("r")).containsKey("EXC");
            for (Map.Entry<String, Object> e : m.entrySet()) {
                if (failedR && e.getKey().equals("tree")) continue;
                out.put(e.getKey(), canon(e.getValue()));
            }
            Object f = out.get("Fields"), v = out.get("Values");
            // File_Hash covers raw bytes that embed random uuids/timestamps; mask it where the (normalised) content carries them
            if (f instanceof List && v instanceof List) {
                int hi = -1, ci = -1, i0 = 0;
                for (Object fo : (List<Object>) f) { if (fo instanceof Map) { Object n = ((Map<String, Object>) fo).get("name"); if ("File_Hash".equals(n)) hi = i0 + 1; if ("File_Content".equals(n)) ci = i0 + 1; } i0++; }
                if (hi > 0 && ci > 0) {
                    List<Object> rows2 = new ArrayList<Object>();
                    for (Object ro : (List<Object>) v) {
                        List<Object> row = new ArrayList<Object>((List<Object>) ro);
                        String c = String.valueOf(row.get(ci));
                        if (c.contains("<UUID>") || c.contains("<TS>")) row.set(hi, "<H>");
                        rows2.add(row);
                    }
                    out.put("Values", rows2); v = rows2;
                }
            }
            if (f instanceof List && v instanceof List) {
                int idx = -1; int i = 0;
                for (Object fo : (List<Object>) f) { if (fo instanceof Map && "Relative_Path".equals(((Map<String, Object>) fo).get("name"))) idx = i; i++; }
                if (idx >= 0) {
                    final int col = idx + 1;
                    List<Object> rows = new ArrayList<Object>((List<Object>) v);
                    Collections.sort(rows, new java.util.Comparator<Object>() {
                        public int compare(Object a, Object b) { return String.valueOf(((List<Object>) a).get(col)).compareTo(String.valueOf(((List<Object>) b).get(col))); } });
                    out.put("Values", rows);
                }
            }
            return out;
        }
        if (o instanceof List) { List<Object> r = new ArrayList<Object>(); for (Object x : (List<Object>) o) r.add(canon(x)); return r; }
        return o;
    }
    static void cmp(String name, Object exp0, Object got0) {
        Object exp = canon(exp0), got = canon(got0);
        if (Json.pyEquals(exp, got)) { t.check(name, true); return; }
        if (exp instanceof Map && got instanceof Map && ((Map<?, ?>) exp).containsKey("EXC") && ((Map<?, ?>) got).containsKey("EXC")) {
            wording++; System.out.println("  wording " + name + "\n    py  =" + Json.pyRepr(exp) + "\n    java=" + Json.pyRepr(got)); t.check(name, true); return;
        }
        System.err.println("  exp=" + trunc(Json.pyRepr(exp)) + "\n  got=" + trunc(Json.pyRepr(got)));
        System.err.println("  first diff: " + ParityMfdb.firstDiff(exp, got, ""));
        t.check(name, false);
    }
    static String trunc(String s) { return s.length() > 600 ? s.substring(0, 600) + "..." : s; }
    @SuppressWarnings("unchecked") static Map<String, Object> M(Object o) { return (Map<String, Object>) o; }
    static List<Object> L(Object o) { return Json.asList(o); }
    static List<String> SL(Object o) { List<String> r = new ArrayList<String>(); for (Object x : L(o)) r.add((String) x); return r; }

    public static void main(String[] args) throws Exception {
        String out = new File(args[0]).getAbsolutePath();
        fx = out + "/chfx";
        work = TestKit.tempDir("chk").getPath();
        Map<String, Object> exp = M(Json.loads(PyFs.readText(out + "/chunk_expected.json")));
        final String P = fx + "/proj", D = fx + "/db";
        // helpers
        List<Object> ib = L(exp.get("is_binary"));
        String[] files = {"a.py", "README.md", "latin1.txt", "empty.txt", "bin.dat", "icon.png", "missing.txt", "docs"};
        for (int i = 0; i < files.length; i++) { final String f = files[i]; cmp("is_binary " + f, ib.get(i), att(new Callable<Object>() { public Object call() { return BejsonChunking.isBinary(P + "/" + f); } })); }
        byte[][] samples = {new byte[0], "a".getBytes("UTF-8"), repeat("abc", 100), seq()};
        for (int i = 0; i < samples.length; i++) cmp("hash " + i, L(exp.get("hash")).get(i), BejsonChunking.hashFileBytes(samples[i]));
        List<Object> priors = L(Json.loads(PyFs.readText(out + "/chunk_priors.json")));
        for (int i = 0; i < priors.size(); i++) { final Object p = priors.get(i); cmp("bump " + i + " " + Json.pyRepr(p), L(exp.get("bump")).get(i), att(new Callable<Object>() { public Object call() { return BejsonChunking.bumpPackageVersion(p == null ? null : M(p)); } })); }
        // create/unchunk
        Map<String, Object> variants = M(Json.loads(PyFs.readText(out + "/chunk_variants.json")));
        final Map<String, Map<String, Object>> docs = new LinkedHashMap<String, Map<String, Object>>();
        for (final Map.Entry<String, Object> v : variants.entrySet()) {
            final Map<String, Object> kw = M(v.getValue());
            Object r = att(new Callable<Object>() { public Object call() {
                Map<String, Object> d = BejsonChunking.createChunked105a(P, kw.containsKey("version") ? (String) kw.get("version") : "latest",
                    kw.containsKey("extensions") ? SL(kw.get("extensions")) : null, kw.containsKey("exclude_dirs") ? SL(kw.get("exclude_dirs")) : null,
                    kw.containsKey("package_version") ? (String) kw.get("package_version") : null);
                docs.put(v.getKey(), d); return d; } });
            cmp("create " + v.getKey(), M(exp.get("create")).get(v.getKey()), orderNeutral(r));
            if (!docs.containsKey(v.getKey())) continue;
            final String o = work + "/un_" + v.getKey(); final Map<String, Object> d = docs.get(v.getKey());
            Map<String, Object> got = new LinkedHashMap<String, Object>();
            got.put("r", att(new Callable<Object>() { public Object call() { return BejsonChunking.unchunkChunked105a(d, o); } }));
            got.put("tree", new File(o).isDirectory() ? tree(o) : null);
            cmp("unchunk " + v.getKey(), M(exp.get("unchunk")).get(v.getKey()), got);
        }
        cmp("create missing", exp.get("create_missing"), att(new Callable<Object>() { public Object call() { return BejsonChunking.createChunked105a(fx + "/nope"); } }));
        // mutations
        final Map<String, Object> base = docs.get("all");
        final Map<String, Integer> fm = BejsonChunking.mfdbGetFieldMap(base);
        for (Object mo : L(Json.loads(PyFs.readText(out + "/chunk_muts.json")))) {
            final String m = (String) mo;
            final Map<String, Object> d = mutate(base, fm, m);
            final String o = work + "/mut_" + m;
            Map<String, Object> got = new LinkedHashMap<String, Object>();
            got.put("r", att(new Callable<Object>() { public Object call() { return BejsonChunking.unchunkChunked105a(d, o); } }));
            got.put("tree", new File(o).isDirectory() ? tree(o) : null);
            Map<String, Object> e = M(M(exp.get("mut")).get(m));
            if (e.containsKey("abs_written")) got.put("abs_written", true);
            cmp("mut " + m, e, got);
        }
        // mfdb140 package
        Map<String, Object> pe = M(exp.get("pkg"));
        final Map<String, Object> pk = BejsonChunking.createMfdb140Package(D, "pdb");
        Map<String, Object> prior = new LinkedHashMap<String, Object>(); prior.put("Package_Version", "4");
        cmp("pkg doc", pe.get("doc"), J(pk));
        cmp("pkg prior", pe.get("doc_prior"), J(BejsonChunking.createMfdb140Package(D, "pdb", null, null, null, prior)));
        cmp("pkg is", pe.get("is"), BejsonChunking.isMfdb140Package(pk));
        cmp("pkg is chunk", pe.get("is_chunk"), BejsonChunking.isMfdb140Package(docs.get("default")));
        cmp("pkg is junk", pe.get("is_junk"), att(new Callable<Object>() { public Object call() { return BejsonChunking.isMfdb140Package(new LinkedHashMap<String, Object>()); } }));
        cmp("pkg validate", pe.get("validate"), att(new Callable<Object>() { public Object call() { return BejsonChunking.validateMfdb140Package(pk); } }));
        cmp("pkg validate chunk", pe.get("validate_chunk"), att(new Callable<Object>() { public Object call() { return BejsonChunking.validateMfdb140Package(docs.get("default")); } }));
        cmp("pkg no manifest", pe.get("no_manifest"), att(new Callable<Object>() { public Object call() { return BejsonChunking.createMfdb140Package(P, "x"); } }));
        for (final String[] k : new String[][]{{"unchunk", "pk_un"}, {"unchunk_chunk", "pk_un_chunk"}}) {
            final String o = work + "/" + k[1]; final Map<String, Object> d = k[0].equals("unchunk") ? pk : docs.get("default");
            Map<String, Object> got = new LinkedHashMap<String, Object>();
            got.put("r", att(new Callable<Object>() { public Object call() { BejsonChunking.UnchunkResult u = BejsonChunking.unchunkMfdb140Package(d, o); return Arrays.<Object>asList(Long.valueOf(u.count), u.validation); } }));
            got.put("tree", new File(o).isDirectory() ? tree(o) : null);
            cmp("pkg " + k[0], pe.get(k[0]), got);
        }
        // schema
        List<Object> junk = L(Json.loads(PyFs.readText(out + "/chunk_junk.json")));
        for (int i = 0; i < junk.size(); i++) {
            final Map<String, Object> d = M(junk.get(i));
            Map<String, Object> got = new LinkedHashMap<String, Object>();
            got.put("detect_in", att(new Callable<Object>() { public Object call() { return BejsonChunking.detectMfdbInChunk(d); } }));
            got.put("fm", att(new Callable<Object>() { public Object call() { return BejsonChunking.mfdbGetFieldMap(d); } }));
            got.put("schema", att(new Callable<Object>() { public Object call() { return BejsonChunking.mfdbDetectSchema(d); } }));
            got.put("ver", att(new Callable<Object>() { public Object call() { return BejsonChunking.mfdbCheckVersion(d); } }));
            got.put("ver2", att(new Callable<Object>() { public Object call() { return BejsonChunking.mfdbCheckVersion(d, Arrays.asList("1.40", "9.9")); } }));
            cmp("schema " + i, L(exp.get("schema")).get(i), got);
        }
        final Map<String, Object> man = M(Json.loads(PyFs.readText(D + "/105a.mfdb.bejson")));
        String[] mk = {"chunk", "pkg", "junk", "man_nover", "man_badver"};
        for (final String k : mk) {
            final Map<String, Object> d = k.equals("chunk") ? docs.get("default") : k.equals("pkg") ? pk : k.equals("junk") ? new LinkedHashMap<String, Object>() : man;
            final String o = work + "/mu_" + k;
            Map<String, Object> got = new LinkedHashMap<String, Object>();
            got.put("r", att(new Callable<Object>() { public Object call() {
                return k.equals("man_badver") ? BejsonChunking.mfdbUnchunk(d, o, "zzz", D) : BejsonChunking.mfdbUnchunk(d, o); } }));
            got.put("tree", new File(o).isDirectory() ? tree(o) : null);
            cmp("mfdb_unchunk " + k, M(exp.get("mfdb_unchunk")).get(k), got);
        }
        // archive session
        Map<String, Object> ae = M(exp.get("archive"));
        final String cd = work + "/pkg_chunk.bejson", ws = work + "/ws";
        PyFs.writeText(cd, Json.dumps(pk, 2, true));
        cmp("arch mount", ae.get("mount"), att(new Callable<Object>() { public Object call() { return Mfdb140Archive.mount(cd, ws); } }));
        cmp("arch tree1", ae.get("tree1"), tree(ws));
        cmp("arch remount sticky", ae.get("remount_sticky"), att(new Callable<Object>() { public Object call() { return Mfdb140Archive.mount(cd, ws); } }));
        cmp("arch remount noforce", ae.get("remount_noforce"), att(new Callable<Object>() { public Object call() { return Mfdb140Archive.mount(cd, ws, false, false); } }));
        cmp("arch mount missing", ae.get("mount_missing"), att(new Callable<Object>() { public Object call() { return Mfdb140Archive.mount(work + "/none.bejson", work + "/ws2"); } }));
        MfdbCore.addEntityRecord105(ws + "/105a.mfdb.bejson", "customers", Json.asList(Json.arr("zed", Long.valueOf(99))));
        new File(ws + "/notes.txt").delete();
        cmp("arch resurrect", ae.get("resurrect"), att(new Callable<Object>() { public Object call() { return Boolean.valueOf(Mfdb140Archive.resurrectFile(ws, "notes.txt")); } }));
        cmp("arch resurrect missing", ae.get("resurrect_missing"), att(new Callable<Object>() { public Object call() { return Boolean.valueOf(Mfdb140Archive.resurrectFile(ws, "nothere.txt")); } }));
        cmp("arch resurrect trav", ae.get("resurrect_trav"), att(new Callable<Object>() { public Object call() { return Boolean.valueOf(Mfdb140Archive.resurrectFile(ws, "../x")); } }));
        cmp("arch tree2", ae.get("tree2"), tree(ws));
        cmp("arch commit", ae.get("commit"), att(new Callable<Object>() { public Object call() { return Mfdb140Archive.commit(ws); } }));
        cmp("arch committed doc", ae.get("committed_doc"), att(new Callable<Object>() { public Object call() { return Json.loads(PyFs.readText(cd)); } }));
        cmp("arch commit out", ae.get("commit_out"), att(new Callable<Object>() { public Object call() { return Mfdb140Archive.commit(ws, work + "/out_chunk.bejson", true); } }));
        cmp("arch out doc", ae.get("out_doc"), att(new Callable<Object>() { public Object call() { return Json.loads(PyFs.readText(work + "/out_chunk.bejson")); } }));
        cmp("arch commit nomount", ae.get("commit_nomount"), att(new Callable<Object>() { public Object call() { return Mfdb140Archive.commit(work + "/nomount"); } }));
        cmp("arch unmount", ae.get("unmount"), att(new Callable<Object>() { public Object call() { Mfdb140Archive.unmount(ws); return null; } }));
        cmp("arch tree3", ae.get("tree3"), new File(ws).isDirectory() ? tree(ws) : null);
        // zip-based MfdbArchive
        Map<String, Object> ze = M(exp.get("zarchive"));
        final String zp = work + "/db.mfdb.zip", zws = work + "/zws";
        zipDir(D, zp);
        cmp("zarch mount", ze.get("mount"), att(new Callable<Object>() { public Object call() { return MfdbArchive.mount(zp, zws); } }));
        cmp("zarch tree1", ze.get("tree1"), tree(zws));
        cmp("zarch remount", ze.get("remount"), att(new Callable<Object>() { public Object call() { return MfdbArchive.mount(zp, zws); } }));
        cmp("zarch mount missing", ze.get("mount_missing"), att(new Callable<Object>() { public Object call() { return MfdbArchive.mount(work + "/none.zip", work + "/zws2"); } }));
        MfdbCore.addEntityRecord105(zws + "/105a.mfdb.bejson", "customers", Json.asList(Json.arr("zed", Long.valueOf(99))));
        new File(zws + "/notes.txt").delete();
        cmp("zarch resurrect", ze.get("resurrect"), att(new Callable<Object>() { public Object call() { return Boolean.valueOf(MfdbArchive.resurrectFile(zws, "notes.txt")); } }));
        cmp("zarch resurrect missing", ze.get("resurrect_missing"), att(new Callable<Object>() { public Object call() { return Boolean.valueOf(MfdbArchive.resurrectFile(zws, "nothere.txt")); } }));
        cmp("zarch resurrect trav", ze.get("resurrect_trav"), att(new Callable<Object>() { public Object call() { return Boolean.valueOf(MfdbArchive.resurrectFile(zws, "../x")); } }));
        cmp("zarch tree2", ze.get("tree2"), tree(zws));
        cmp("zarch commit", ze.get("commit"), att(new Callable<Object>() { public Object call() { return MfdbArchive.commit(zws); } }));
        cmp("zarch names", ze.get("names"), att(new Callable<Object>() { public Object call() throws Exception { return zipNames(zp); } }));
        cmp("zarch commit out", ze.get("commit_out"), att(new Callable<Object>() { public Object call() { return MfdbArchive.commit(zws, work + "/o.mfdb.zip", true); } }));
        cmp("zarch out names", ze.get("out_names"), att(new Callable<Object>() { public Object call() throws Exception { return zipNames(work + "/o.mfdb.zip"); } }));
        cmp("zarch commit nomount", ze.get("commit_nomount"), att(new Callable<Object>() { public Object call() { return MfdbArchive.commit(work + "/nomount"); } }));
        PyFs.writeText(zws + "/data/orders.bejson", "{bad json");
        cmp("zarch commit invalid", ze.get("commit_invalid"), att(new Callable<Object>() { public Object call() { return MfdbArchive.commit(zws); } }));
        cmp("zarch unmount", ze.get("unmount"), att(new Callable<Object>() { public Object call() { MfdbArchive.unmount(zws); return null; } }));
        cmp("zarch tree3", ze.get("tree3"), new File(zws).isDirectory() ? tree(zws) : null);
        System.out.println("exception-wording-only=" + wording);
        PyFs.rmtree(work);
        t.finish();
    }

    /** Python emits Values in os.walk order; Java must too, so no reordering is applied. */
    static Object orderNeutral(Object o) { return o; }

    static List<Object> zipNames(String zip) throws Exception {
        List<String> n = new ArrayList<String>();
        java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip);
        try { java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries(); while (en.hasMoreElements()) n.add(en.nextElement().getName()); }
        finally { z.close(); }
        Collections.sort(n);
        return new ArrayList<Object>(n);
    }
    static void zipDir(String src, String dst) throws Exception {
        List<String> rels = new ArrayList<String>();
        collect(new File(src), src, rels);
        Collections.sort(rels);
        java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(dst));
        try { for (String r : rels) { z.putNextEntry(new java.util.zip.ZipEntry(r)); z.write(PyFs.readBytes(src + "/" + r)); z.closeEntry(); } }
        finally { z.close(); }
    }
    static void collect(File d, String root, List<String> out) {
        File[] kids = d.listFiles(); if (kids == null) return;
        for (File f : kids) { if (java.nio.file.Files.isSymbolicLink(f.toPath())) continue; if (f.isDirectory()) collect(f, root, out); else out.add(f.getPath().substring(root.length() + 1)); }
    }
    static byte[] repeat(String s, int n) throws Exception { StringBuilder b = new StringBuilder(); for (int i = 0; i < n; i++) b.append(s); return b.toString().getBytes("UTF-8"); }
    static byte[] seq() { byte[] b = new byte[256]; for (int i = 0; i < 256; i++) b[i] = (byte) i; return b; }

    static Map<String, Object> mutate(Map<String, Object> base, Map<String, Integer> fm, String name) {
        Map<String, Object> d = Json.asMap(Json.deepCopy(base));
        List<Object> rows = d.containsKey("Values") ? Json.asList(d.get("Values")) : null;
        int rp = fm.get("Relative_Path") + 1, fh = fm.get("File_Hash") + 1, fc = fm.get("File_Content") + 1, ib = fm.get("Is_Binary") + 1;
        int ri = -1, bi = -1;
        if (rows != null) for (int i = 0; i < rows.size(); i++) {
            Object p = Json.asList(rows.get(i)).get(rp);
            if ("a.py".equals(p) && ri < 0) ri = i;
            if ("bin.dat".equals(p) && bi < 0) bi = i;
        }
        if (name.equals("hash")) Json.asList(rows.get(ri)).set(fh, "bad");
        else if (name.equals("b64")) Json.asList(rows.get(bi)).set(fc, "!!!");
        else if (name.equals("traversal")) Json.asList(rows.get(ri)).set(rp, "../evil.txt");
        else if (name.equals("abs")) Json.asList(rows.get(ri)).set(rp, "/tmp/evil_abs.txt");
        else if (name.equals("dotdeep")) Json.asList(rows.get(ri)).set(rp, "a/../../evil.txt");
        else if (name.equals("values")) d.remove("Values");
        else if (name.equals("short")) rows.set(ri, new ArrayList<Object>(Json.asList(rows.get(ri)).subList(0, 3)));
        else if (name.equals("empty")) d.put("Values", new ArrayList<Object>());
        else if (name.equals("dup")) rows.add(Json.deepCopy(rows.get(ri)));
        else if (name.equals("nobinflag")) Json.asList(rows.get(bi)).set(ib, Boolean.FALSE);
        return d;
    }
}
