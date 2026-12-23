# File Name: dev/parity/smoke_chunk_py.py
# Description: Chunked-105a / mfdb140 interop smoke, Python-oracle side. "build": writes packages for Java to unchunk.
#              "verify": unchunks the Java-built packages and compares bytes.
# VERSION: 1.0.0
# Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID: 9a3f6c21-1b84-4d7e-b0a5-62c8e7f1d304
import json, os, sys, filecmp
sys.path.insert(0, sys.argv[1])
import lib_bejson_Core_bejson_chunking as ch
mode, out = sys.argv[2], sys.argv[3]
tree = os.path.join(out, "tree")
dbdir = os.path.join(out, "db2")
if mode == "build":
    os.makedirs(os.path.join(tree, "sub"), exist_ok=True)
    open(os.path.join(tree, "a.txt"), "w").write("hello\nworld\n")
    open(os.path.join(tree, "sub", "b.json"), "w").write('{"k": 1}')
    json.dump(ch.bejson_core_chunking_create_chunked_105a(tree, "1.0"), open(os.path.join(out, "py_chunk.json"), "w"))
    json.dump(ch.bejson_core_chunking_create_mfdb140_package(dbdir, "smoke2"), open(os.path.join(out, "py_pkg.json"), "w"))
else:
    fails = 0
    n = ch.bejson_core_chunking_unchunk_chunked_105a(json.load(open(os.path.join(out, "j_chunk.json"))), os.path.join(out, "py_un_tree"))
    for rel in ("a.txt", os.path.join("sub", "b.json")):
        ok = open(os.path.join(tree, rel), "rb").read() == open(os.path.join(out, "py_un_tree", rel), "rb").read()
        print(("ok   " if ok else "FAIL ") + "java chunk -> python unchunk " + rel); fails += 0 if ok else 1
    pk = json.load(open(os.path.join(out, "j_pkg.json")))
    print("python sees java pkg as mfdb140:", ch.bejson_core_chunking_is_mfdb140_package(pk)); fails += 0 if ch.bejson_core_chunking_is_mfdb140_package(pk) else 1
    print("python validate:", ch.bejson_core_chunking_validate_mfdb140_package(pk))
    cnt, val = ch.bejson_core_chunking_unchunk_mfdb140_package(pk, os.path.join(out, "py_un_db"))
    print("python unchunk java pkg:", cnt, val.get("valid", val))
    sys.exit(1 if fails else 0)
