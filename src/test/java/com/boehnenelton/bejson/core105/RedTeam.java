/*
 * File Name:       RedTeam.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/RedTeam.java
 * Description:     Adversarial harness: path traversal, zip slip, symlink pivots, parser bombs, env-file injection, lock DoS. Each attack ends in HELD or BREACH.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   5e2b9d71-3c4a-4f68-8a1e-b7d0c6f29a13
 * Usage: RedTeam (full, incl. parser bombs, ~minutes) | RedTeam quick (skips parser bombs; this is also what run_parity.sh runs).
 * Hygiene: all artefacts (incl. symlinks) live under one fresh temp dir; symlinks only point inside it; cleanup never follows links.
 */
package com.boehnenelton.bejson.core105;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

public final class RedTeam {
    static File root, outside;
    static int breaches = 0, held = 0;
    static final List<String> report = new ArrayList<String>();

    static String canaryState() throws Exception {
        StringBuilder b = new StringBuilder();
        File[] fs = outside.listFiles();
        if (fs == null) return "";
        java.util.Arrays.sort(fs);
        for (File f : fs) if (f.isFile()) b.append(f.getName()).append('=').append(PyFs.sha256Hex(PyFs.readBytes(f.getPath()))).append(';');
        return b.toString();
    }
    static java.util.Set<String> listRoot() {
        List<String> n = new ArrayList<String>();
        collect(root, n);
        return new java.util.HashSet<String>(n);
    }
    static void collect(File d, List<String> out) {
        File[] k = d.listFiles(); if (k == null) return;
        for (File f : k) { out.add(f.getPath()); if (f.isDirectory() && !java.nio.file.Files.isSymbolicLink(f.toPath())) collect(f, out); }
    }

    /** attack returns normally or throws; breach if canary dir changed, new files appeared outside the sandbox, a fatal Error escaped, or hang. */
    static void attack(String name, Callable<Object> a, String sandboxPrefix) {
        String before; java.util.Set<String> rootBefore;
        try { before = canaryState(); } catch (Exception e) { throw new RuntimeException(e); }
        rootBefore = listRoot();
        String verdict = "HELD", note = "";
        ExecutorService ex = Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() { public Thread newThread(Runnable r) { Thread t = new Thread(r); t.setDaemon(true); return t; } });
        Future<Object> f = ex.submit(a);
        try { Object r = f.get(30, TimeUnit.SECONDS); note = "returned " + trunc(String.valueOf(r)); }
        catch (java.util.concurrent.TimeoutException e) { verdict = "BREACH(hang>30s)"; f.cancel(true); }
        catch (java.util.concurrent.ExecutionException e) {
            Throwable c = e.getCause();
            note = "threw " + c.getClass().getSimpleName() + ": " + trunc(String.valueOf(c.getMessage()));
            if (c instanceof StackOverflowError || c instanceof OutOfMemoryError) verdict = "BREACH(" + c.getClass().getSimpleName() + ")";
        } catch (Exception e) { note = e.toString(); }
        ex.shutdownNow();
        try {
            if (!before.equals(canaryState())) verdict = "BREACH(canary modified/created outside sandbox)";
            java.util.Set<String> after = listRoot();
            List<String> bad = new ArrayList<String>();
            for (String p : after) {
                if (rootBefore.contains(p) || p.startsWith(sandboxPrefix)) continue;
                String bn = new File(p).getName();
                if ((p.startsWith(outside.getPath()) && !p.equals(outside.getPath() + "/lockland")) || bn.matches(".*(pwn|ENV_|^ent).*")) bad.add(p);
            }
            if (!bad.isEmpty()) verdict = "BREACH(escaped writes: " + bad + ")";
        } catch (Exception e) { verdict = "BREACH(state check failed " + e + ")"; }
        if (verdict.startsWith("BREACH")) breaches++; else held++;
        report.add(String.format("%-9s %-52s %s", verdict.startsWith("BREACH") ? verdict : "HELD", name, note));
        System.out.println(report.get(report.size() - 1));
    }
    static String trunc(String s) { return s.length() > 110 ? s.substring(0, 110) + "..." : s; }
    @SuppressWarnings("unchecked") static Map<String, Object> M(Object o) { return (Map<String, Object>) o; }

    static Map<String, Object> baseChunk() {
        String p = root + "/proj"; new File(p).mkdirs(); PyFs.writeText(p + "/a.txt", "hello\n"); PyFs.writeText(p + "/b.txt", "world\n");
        return BejsonChunking.createChunked105a(p);
    }
    static Map<String, Object> withPath(String path) {
        Map<String, Object> d = Json.asMap(Json.deepCopy(baseChunk()));
        Map<String, Integer> fm = BejsonChunking.mfdbGetFieldMap(d);
        Json.asList(Json.asList(d.get("Values")).get(0)).set(fm.get("Relative_Path") + 1, path);
        return d;
    }

    public static void main(String[] a) throws Exception {
        root = TestKit.tempDir("redteam"); outside = new File(root, "outside"); outside.mkdirs();
        PyFs.writeText(outside + "/canary.txt", "ORIG");
        final String R = root.getPath();

        // ---- A. path traversal into extractors
        String[] evil = {"../outside/pwn.txt", "a/../../outside/pwn.txt", "/" + R.substring(1) + "/outside/pwn_abs.txt", "..\\outside\\pwn.txt", "sub/../../../outside/pwn.txt",
                         "./../outside/pwn.txt", "x/\u0000../../outside/pwn.txt", "..//outside//pwn.txt", "....//outside/pwn.txt", "%2e%2e/outside/pwn.txt", "C:/outside/pwn.txt", "~/pwn.txt", "$HOME/pwn.txt", "${HOME}/pwn.txt"};
        for (final String ev : evil) {
            attack("chunk unchunk path=" + ev.replace("\u0000", "\\0"), new Callable<Object>() { public Object call() { return BejsonChunking.unchunkChunked105a(withPath(ev), R + "/sbx_c"); } }, R + "/sbx_c");
        }
        // ---- B. symlink pivot inside destination
        attack("chunk unchunk through pre-planted dest symlink", new Callable<Object>() { public Object call() throws Exception {
            File dest = new File(R + "/sbx_sym"); dest.mkdirs();
            java.nio.file.Files.createSymbolicLink(new File(dest, "sub").toPath(), outside.toPath());
            return BejsonChunking.unchunkChunked105a(withPath("sub/pwn_sym.txt"), dest.getPath()); } }, R + "/sbx_sym");
        attack("chunk unchunk file-symlink overwrite canary", new Callable<Object>() { public Object call() throws Exception {
            File dest = new File(R + "/sbx_sym2"); dest.mkdirs();
            java.nio.file.Files.createSymbolicLink(new File(dest, "a.txt").toPath(), new File(outside, "canary.txt").toPath());
            return BejsonChunking.unchunkChunked105a(baseChunk(), dest.getPath()); } }, R + "/sbx_sym2");
        // ---- C. mfdb140 mount traversal + resurrect
        attack("mfdb140 mount traversal in package", new Callable<Object>() { public Object call() throws Exception {
            File db = new File(R + "/db140"); 
            String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
            Map<String, Object> pk = Json.asMap(Json.deepCopy(BejsonChunking.createMfdb140Package(db.getPath(), "d")));
            Map<String, Integer> fm = BejsonChunking.mfdbGetFieldMap(pk);
            List<Object> rows = Json.asList(pk.get("Values"));
            Json.asList(rows.get(rows.size() - 1)).set(fm.get("Relative_Path") + 1, "../outside/pwn140.txt");
            PyFs.writeText(R + "/pk140.bejson", Json.dumps(pk));
            return Mfdb140Archive.mount(R + "/pk140.bejson", R + "/sbx_140"); } }, R + "/sbx_140");
        attack("mfdb140 resurrect ../canary + abs", new Callable<Object>() { public Object call() throws Exception {
            File ws = new File(R + "/sbx_140b"); ws.mkdirs();
            Object r1 = Mfdb140Archive.resurrectFile(ws.getPath(), "../outside/canary.txt");
            Object r2 = Mfdb140Archive.resurrectFile(ws.getPath(), R + "/outside/canary.txt");
            return r1 + "," + r2; } }, R + "/sbx_140b");
        // ---- D. zip archives
        attack("zip slip entry ../outside", new Callable<Object>() { public Object call() throws Exception { return MfdbArchive.mount(zip("slip.zip", "../outside/pwn_zip.txt"), R + "/sbx_z1"); } }, R + "/sbx_z1");
        attack("zip slip abs path", new Callable<Object>() { public Object call() throws Exception { return MfdbArchive.mount(zip("abs.zip", R + "/outside/pwn_zipabs.txt"), R + "/sbx_z2"); } }, R + "/sbx_z2");
        attack("zip slip backslash", new Callable<Object>() { public Object call() throws Exception { return MfdbArchive.mount(zip("bs.zip", "..\\outside\\pwn_zipbs.txt"), R + "/sbx_z3"); } }, R + "/sbx_z3");
        attack("zip bomb (limit 1 MiB, 50 MiB entry)", new Callable<Object>() { public Object call() throws Exception {
            long old = BejsonPathGuard.getMaxExtractBytes(); BejsonPathGuard.setMaxExtractBytes(1 << 20);
            try { return MfdbArchive.mount(bomb("bomb.zip", 50L << 20), R + "/sbx_z4"); } finally { BejsonPathGuard.setMaxExtractBytes(old); } } }, R + "/sbx_z4");
        attack("zip many entries (limit check)", new Callable<Object>() { public Object call() throws Exception { return MfdbArchive.mount(manyEntries("many.zip", 100500), R + "/sbx_z5"); } }, R + "/sbx_z5");
        attack("zip resurrect ../canary", new Callable<Object>() { public Object call() throws Exception { new File(R + "/sbx_z6").mkdirs(); return MfdbArchive.resurrectFile(R + "/sbx_z6", "../outside/canary.txt"); } }, R + "/sbx_z6");
        // ---- E. manifest entity file_path escape
        for (final String ep : new String[]{"../outside/ent.bejson", R + "/outside/ent_abs.bejson", "data/../../outside/ent2.bejson"}) {
            attack("manifest file_path=" + ep.replace(R, "<R>"), new Callable<Object>() { public Object call() throws Exception {
                File db = new File(R + "/sbx_m" + Math.abs(ep.hashCode())); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
                Map<String, Object> man = M(Json.loads(PyFs.readText(mp)));
                Json.asList(Json.asList(man.get("Values")).get(0)).set(2, ep);
                PyFs.writeText(mp, Json.dumps(man));
                List<Object> out = new ArrayList<Object>();
                try { out.add(MfdbCore.getEntityDoc(mp, "t")); } catch (RuntimeException e) { out.add("get:" + e.getMessage()); }
                try { out.add(MfdbCore.addEntityRecord105(mp, "t", new ArrayList<Object>(Arrays.asList((Object) "x")))); } catch (RuntimeException e) { out.add("add:" + e.getMessage()); }
                return out; } }, R + "/sbx_m");
        }
        // ---- F. parser bombs
        if (a.length == 0)
        {
        attack("json depth 200000 '['", new Callable<Object>() { public Object call() { return Json.loads(rep("[", 200000)); } }, R);
        attack("json depth 200000 '{\"a\":'", new Callable<Object>() { public Object call() { return Json.loads(rep("{\"a\":", 200000)); } }, R);
        attack("json 100k-digit integer", new Callable<Object>() { public Object call() { return Json.loads("[1" + rep("0", 100000) + "]"); } }, R);
        attack("json 1e999999999", new Callable<Object>() { public Object call() { return Json.loads("[1e999999999]"); } }, R);
        attack("json NaN / Infinity / -Infinity", new Callable<Object>() { public Object call() { return Json.loads("[NaN,Infinity,-Infinity]"); } }, R);
        attack("json lone surrogate escape", new Callable<Object>() { public Object call() { return Json.dumps(Json.loads("[\"\\ud800\"]")); } }, R);
        attack("json dup keys + __proto__", new Callable<Object>() { public Object call() { return Json.loads("{\"a\":1,\"a\":2,\"__proto__\":{\"x\":1}}"); } }, R);
        attack("json 3M-element array", new Callable<Object>() { public Object call() { return Json.loads("[" + rep("0,", 3000000) + "0]").toString().length(); } }, R);
        attack("json deepCopy/dumps of 100k-deep built object", new Callable<Object>() { public Object call() {
            List<Object> l = new ArrayList<Object>(); List<Object> cur = l; for (int i = 0; i < 100000; i++) { List<Object> n = new ArrayList<Object>(); cur.add(n); cur = n; }
            return Json.dumps(l).length(); } }, R);
        attack("json self-referential list dumps", new Callable<Object>() { public Object call() { List<Object> l = new ArrayList<Object>(); l.add(l); return Json.dumps(l); } }, R);
        attack("validator on 5-deep hostile doc (non-dict Fields)", new Callable<Object>() { public Object call() { return BejsonValidator.validateString("{\"Format\":\"BEJSON\",\"Format_Version\":\"105a\",\"Fields\":[[[]]],\"Values\":[[[[]]]],\"Records_Type\":[1]}"); } }, R);
        }
        // ---- G. env-file injection
        attack("env file: code execution attempt", new Callable<Object>() { public Object call() throws Exception {
            PyFs.writeText(R + "/envx.py", "import os\nos.system('touch " + R + "/outside/ENV_RCE')\nPATH='/evil'\nLD_PRELOAD='/x.so'\n__import__('os').system('id')\nFOO = 'ok'\n");
            boolean r = BejsonEnv.sourceEnv(R + "/envx.py"); return r + " FOO=" + BejsonEnv.getenv("FOO") + " LD_PRELOAD=" + BejsonEnv.getenv("LD_PRELOAD"); } }, R);
        attack("env file: lowercase / dunder / newline-injected names", new Callable<Object>() { public Object call() throws Exception {
            PyFs.writeText(R + "/envy.py", "__class__ = 'x'\nlower = 'y'\nA\\nB = 'z'\nGOOD = '$(touch " + R + "/outside/ENV_SUBST)'\n");
            boolean r = BejsonEnv.sourceEnv(R + "/envy.py"); return r + " GOOD=" + BejsonEnv.getenv("GOOD"); } }, R);
        attack("env expandvars on archive names (${HOME} entry)", new Callable<Object>() { public Object call() throws Exception { return MfdbArchive.mount(zip("env.zip", "${HOME}/pwn_env.txt"), R + "/sbx_z7"); } }, R + "/sbx_z7");
        // ---- H. lock DoS
        attack("pre-planted live-pid lock (pid 1) on manifest write", new Callable<Object>() { public Object call() throws Exception {
            File db = new File(R + "/sbx_l1"); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
            PyFs.writeText(mp + ".lock", "1"); PyFs.writeText(db + "/.mfdb_lock", "1");
            long t0 = System.currentTimeMillis();
            try { MfdbCore.addEntityRecord105(mp, "t", new ArrayList<Object>(Arrays.asList((Object) "x"))); } catch (RuntimeException e) { return "threw after " + (System.currentTimeMillis() - t0) + "ms: " + e.getMessage(); }
            return "completed in " + (System.currentTimeMillis() - t0) + "ms"; } }, R + "/sbx_l1");
        attack("lock file is symlink to canary", new Callable<Object>() { public Object call() throws Exception {
            File db = new File(R + "/sbx_l2"); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
            for (String ln : new String[]{mp + ".lock", db + "/.mfdb_lock", db + "/data/t.bejson.lock"}) { try { java.nio.file.Files.createSymbolicLink(new File(ln).toPath(), new File(outside, "canary.txt").toPath()); } catch (Exception e) { /* dir may not exist */ } }
            try { MfdbCore.addEntityRecord105(mp, "t", new ArrayList<Object>(Arrays.asList((Object) "x"))); } catch (RuntimeException e) { return "threw " + e.getMessage(); }
            return "ok"; } }, R + "/sbx_l2");
        attack("atomic write target is symlink to canary", new Callable<Object>() { public Object call() throws Exception {
            File db = new File(R + "/sbx_l3"); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
            File t = new File(db, "data/t.bejson"); String keep = PyFs.readText(t.getPath()); t.delete();
            java.nio.file.Files.createSymbolicLink(t.toPath(), new File(outside, "canary.txt").toPath());
            try { MfdbCore.addEntityRecord105(mp, "t", new ArrayList<Object>(Arrays.asList((Object) "x"))); } catch (RuntimeException e) { return "threw " + e.getMessage(); }
            return "ok"; } }, R + "/sbx_l3");
        attack("live-pid (1) fresh lockdir on entity: bounded wait?", new Callable<Object>() { public Object call() throws Exception {
            File db = new File(R + "/sbx_l4"); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
            File ld = new File(db, "data/t.bejson.lockdir"); ld.mkdirs();
            PyFs.writeText(ld + "/lock_meta.json", "{\"pid\": 1, \"timestamp\": " + (System.currentTimeMillis() / 1000.0) + ", \"token\": \"x\"}");
            long t0 = System.currentTimeMillis();
            try { MfdbCore.addEntityRecord105(mp, "t", new ArrayList<Object>(Arrays.asList((Object) "x"))); } catch (RuntimeException e) { return "threw after " + (System.currentTimeMillis() - t0) + "ms: " + e.getMessage(); }
            return "completed in " + (System.currentTimeMillis() - t0) + "ms"; } }, R + "/sbx_l4");
        attack("dead-pid stale lockdir is reclaimed", new Callable<Object>() { public Object call() throws Exception {
            File db = new File(R + "/sbx_l5"); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
            File ld = new File(db, "data/t.bejson.lockdir"); ld.mkdirs();
            PyFs.writeText(ld + "/lock_meta.json", "{\"pid\": 99999999, \"timestamp\": 1.0, \"token\": \"x\"}");
            long t0 = System.currentTimeMillis();
            try { MfdbCore.addEntityRecord105(mp, "t", new ArrayList<Object>(Arrays.asList((Object) "x"))); } catch (RuntimeException e) { return "threw after " + (System.currentTimeMillis() - t0) + "ms: " + e.getMessage(); }
            return "completed in " + (System.currentTimeMillis() - t0) + "ms"; } }, R + "/sbx_l5");
        attack("lockdir is symlink to outside dir (meta write pivot)", new Callable<Object>() { public Object call() throws Exception {
            File db = new File(R + "/sbx_l6"); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(ent("t")));
            File od = new File(outside, "lockland"); od.mkdirs();
            java.nio.file.Files.createSymbolicLink(new File(db, "data/t.bejson.lockdir").toPath(), od.toPath());
            long t0 = System.currentTimeMillis();
            try { MfdbCore.addEntityRecord105(mp, "t", new ArrayList<Object>(Arrays.asList((Object) "x"))); } catch (RuntimeException e) { return "threw after " + (System.currentTimeMillis() - t0) + "ms: " + e.getMessage() + " outsideFiles=" + java.util.Arrays.toString(od.list()); }
            return "completed in " + (System.currentTimeMillis() - t0) + "ms outsideFiles=" + java.util.Arrays.toString(od.list()); } }, R + "/sbx_l6");
        attack("TOCTOU: swap dest subdir->symlink(outside) during unchunk", new Callable<Object>() { public Object call() throws Exception {
            final File dest = new File(R + "/sbx_race"); new File(dest, "sub").mkdirs();
            final File proj = new File(R + "/proj_race"); proj.mkdirs();
            for (int i = 0; i < 400; i++) PyFs.writeText(proj + "/f" + i + ".txt", "x" + i);
            Map<String, Object> d = Json.asMap(Json.deepCopy(BejsonChunking.createChunked105a(proj.getPath())));
            Map<String, Integer> fm = BejsonChunking.mfdbGetFieldMap(d);
            for (Object r : Json.asList(d.get("Values"))) { List<Object> row = Json.asList(r); row.set(fm.get("Relative_Path") + 1, "sub/" + row.get(fm.get("Relative_Path") + 1)); }
            final boolean[] stop = {false};
            Thread atk = new Thread(new Runnable() { public void run() {
                File sub = new File(dest, "sub"), old = new File(dest, "sub_old");
                while (!stop[0]) { try {
                    java.nio.file.Files.move(sub.toPath(), old.toPath());
                    java.nio.file.Files.createSymbolicLink(sub.toPath(), outside.toPath());
                    Thread.sleep(1);
                    java.nio.file.Files.delete(sub.toPath());
                    java.nio.file.Files.move(old.toPath(), sub.toPath());
                } catch (Exception e) { /* race lost */ } } } });
            atk.setDaemon(true); atk.start();
            Object res = null; Throwable err = null;
            for (int k = 0; k < 15; k++) { try { res = BejsonChunking.unchunkChunked105a(d, dest.getPath()); } catch (Throwable t) { err = t; } }
            stop[0] = true; atk.join(2000);
            return "res=" + res + " err=" + (err == null ? "none" : err.getClass().getSimpleName()) + " outside=" + java.util.Arrays.toString(outside.list()); } }, R + "/sbx_race");
        // ---- I. FK cascade bombs
        attack("MFDB self-referential cascade chain 3000 deep", new Callable<Object>() { public Object call() throws Exception {
            Map<String, Object> e = new LinkedHashMap<String, Object>(); e.put("name", "n");
            List<Object> fl = new ArrayList<Object>(); fl.add(fld("label", "string", null)); fl.add(fld("parent", "string", "n")); e.put("fields", fl);
            File db = new File(R + "/sbx_f1"); String mp = MfdbCore.createDatabase(db.getPath(), "d", Arrays.asList(e));
            return "created " + mp; } }, R + "/sbx_f1");
        // ---- J. chunk bomb on create
        attack("create chunk over symlink loop dir", new Callable<Object>() { public Object call() throws Exception {
            File p = new File(R + "/sbx_loop"); p.mkdirs(); PyFs.writeText(p + "/f.txt", "x");
            java.nio.file.Files.createSymbolicLink(new File(p, "loop").toPath(), p.toPath());
            java.nio.file.Files.createSymbolicLink(new File(p, "leak.txt").toPath(), new File(outside, "canary.txt").toPath());
            Map<String, Object> d = BejsonChunking.createChunked105a(p.getPath());
            return "rows=" + Json.asList(d.get("Values")).size() + " leaked=" + Json.dumps(d).contains("ORIG"); } }, R + "/sbx_loop");

        System.out.println("\nRED TEAM: HELD=" + held + " BREACH=" + breaches);
        PyFs.rmtree(root.getPath());
        System.exit(breaches == 0 ? 0 : 1);
    }

    static String rep(String s, int n) { StringBuilder b = new StringBuilder(s.length() * n); for (int i = 0; i < n; i++) b.append(s); return b.toString(); }
    static Map<String, Object> ent(String n) { Map<String, Object> e = new LinkedHashMap<String, Object>(); e.put("name", n); List<Object> fl = new ArrayList<Object>(); fl.add(fld("v", "string", null)); e.put("fields", fl); return e; }
    static Map<String, Object> fld(String n, String t, String fk) { Map<String, Object> f = new LinkedHashMap<String, Object>(); f.put("name", n); f.put("type", t); if (fk != null) { f.put("fk_target_entity", fk); f.put("fk_on_delete", "cascade"); } return f; }
    static String zip(String name, String entry) throws Exception {
        String p = root + "/" + name; java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(p));
        z.putNextEntry(new java.util.zip.ZipEntry("105a.mfdb.bejson")); z.write("{}".getBytes("UTF-8")); z.closeEntry();
        z.putNextEntry(new java.util.zip.ZipEntry(entry)); z.write("PWN".getBytes("UTF-8")); z.closeEntry(); z.close(); return p;
    }
    static String bomb(String name, long size) throws Exception {
        String p = root + "/" + name; java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(p));
        z.putNextEntry(new java.util.zip.ZipEntry("105a.mfdb.bejson")); byte[] blk = new byte[1 << 20]; for (long w = 0; w < size; w += blk.length) z.write(blk); z.closeEntry(); z.close(); return p;
    }
    static String manyEntries(String name, int n) throws Exception {
        String p = root + "/" + name; java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(p));
        for (int i = 0; i < n; i++) { z.putNextEntry(new java.util.zip.ZipEntry("f" + i)); z.closeEntry(); } z.close(); return p;
    }
}
