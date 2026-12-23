/*
 * File Name:       SmokeChunk.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/SmokeChunk.java
 * Description:     Java half of the Chunked-105a / mfdb140 interop smoke (see dev/parity/smoke_chunk_py.py).
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 */
package com.boehnenelton.bejson.core105;

import java.util.Map;

public final class SmokeChunk {
    private SmokeChunk() { }

    public static void main(String[] args) {
        String out = args[0];
        int fails = 0;
        Map<String, Object> c = Json.asMap(Json.loads(PyFs.readText(PyFs.join(out, "py_chunk.json"))));
        int n = BejsonChunking.unchunkChunked105a(c, PyFs.join(out, "j_un_tree"));
        boolean ok = n == 2 && PyFs.readText(PyFs.join(PyFs.join(out, "j_un_tree"), "a.txt")).equals("hello\nworld\n");
        System.out.println((ok ? "ok   " : "FAIL ") + "python chunk -> java unchunk (" + n + " files)");
        if (!ok) fails++;
        Map<String, Object> pk = Json.asMap(Json.loads(PyFs.readText(PyFs.join(out, "py_pkg.json"))));
        boolean is = BejsonChunking.isMfdb140Package(pk);
        System.out.println((is ? "ok   " : "FAIL ") + "java recognises python mfdb140 pkg; validate=" + BejsonChunking.validateMfdb140Package(pk));
        if (!is) fails++;
        BejsonChunking.UnchunkResult ur = BejsonChunking.unchunkMfdb140Package(pk, PyFs.join(out, "j_un_db"));
        MfdbValidator.MfdbValidationResult r = MfdbValidator.validateMfdbDatabase(PyFs.join(PyFs.join(out, "j_un_db"), "105a.mfdb.bejson"), true);
        System.out.println((r.valid ? "ok   " : "FAIL ") + "java-unchunked python pkg strict-valid " + r.errors + " count=" + ur.count);
        if (!r.valid) fails++;
        Map<String, Object> jc = BejsonChunking.createChunked105a(PyFs.join(out, "tree"), "1.0");
        PyFs.writeText(PyFs.join(out, "j_chunk.json"), Json.dumps(jc));
        Map<String, Object> jp = BejsonChunking.createMfdb140Package(PyFs.join(out, "db2"), "smoke2");
        PyFs.writeText(PyFs.join(out, "j_pkg.json"), Json.dumps(jp));
        System.exit(fails == 0 ? 0 : 1);
    }
}
