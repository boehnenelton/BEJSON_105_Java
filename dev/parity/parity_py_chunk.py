# File Name:       parity_py_chunk.py
# Relative Path:   dev/parity/parity_py_chunk.py
# Description:     Python-oracle for BejsonChunking + Mfdb140Archive (Chunked-105a, mfdb140 packages, schema detection, mount/commit/resurrect/unmount).
# VERSION:         1.0.0
# Release_Version: 320
# Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID:   8a3c5e17-6b2d-4f09-a1c4-7d9e0b3f5a62
"""Usage: python3 -I parity_py_chunk.py <Lib_PY/Core> <outdir> -> <outdir>/chfx/{proj,db}, chunk_expected.json"""
import sys, os, json, re, shutil, hashlib, logging, copy
lib, out = sys.argv[1], sys.argv[2]
sys.path.insert(0, lib); logging.disable(logging.CRITICAL)
import lib_bejson_Core_bejson_chunking as CH
import lib_bejson_Core_mfdb_core as M

FX = os.path.join(os.path.abspath(out), "chfx"); shutil.rmtree(FX, ignore_errors=True); os.makedirs(FX)
WORK = os.path.join(os.path.abspath(out), "chwork_py"); shutil.rmtree(WORK, ignore_errors=True); os.makedirs(WORK)
UUID = re.compile(r"[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")
TS = re.compile(r"\d{8}T\d{6}Z|\d{4}-\d\d-\d\d[T _][0-9:.]+(?:Z|[+-]\d\d:\d\d)?|\d{8}_\d{6}|\d{4}-\d\d-\d\d")
def norm(t):
    t = t.replace(FX, "<FX>").replace(WORK, "<W>")
    return TS.sub("<TS>", UUID.sub("<UUID>", t))
def J(v): return json.loads(norm(json.dumps(v, default=str)))
def att(fn):
    try: return J(fn())
    except Exception as e: return {"EXC": type(e).__name__, "msg": norm(str(e))}
def tree(d):
    r = {}
    for dp, _, fs in os.walk(d):
        for f in fs:
            p = os.path.join(dp, f)
            if f in (".mfdb140_lock", ".mfdb_lock") or f.endswith(".lock"): r[norm(os.path.relpath(p, d))] = "<volatile>"; continue
            data = open(p, "rb").read()
            if f.endswith(".bejson"):
                try: data = norm(json.dumps(json.loads(data))).encode()
                except Exception: pass
            r[norm(os.path.relpath(p, d))] = hashlib.sha256(data).hexdigest()
    return r
def wr(path, data):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    open(path, "wb").write(data if isinstance(data, bytes) else data.encode("utf-8"))

P = os.path.join(FX, "proj")
wr(P + "/a.py", "print('hi')\n"); wr(P + "/README.md", "# t\n\u00e9\u4e2d\n"); wr(P + "/docs/x.md", "doc\n")
wr(P + "/node_modules/z.js", "x"); wr(P + "/data.json", '{"a": 1}'); wr(P + "/sub/deep/n.txt", "deep\n")
wr(P + "/latin1.txt", b"caf\xe9\n" * 5); wr(P + "/empty.txt", b""); wr(P + "/bin.dat", bytes(range(256)))
wr(P + "/icon.png", b"\x89PNG\r\n\x1a\n\x00\xff\xfe" * 20); wr(P + "/.hidden.txt", "h\n"); wr(P + "/big.txt", "x" * 5000 + "\n")
D = os.path.join(FX, "db")
ents = [{"name": "customers", "fields": [{"name": "name", "type": "string"}, {"name": "age", "type": "integer"}]},
        {"name": "orders", "fields": [{"name": "cust", "type": "string", "fk_target_entity": "customers", "fk_on_delete": "cascade"}, {"name": "total", "type": "number"}]}]
mp = M.mfdb_core_create_database(D, "pdb", ents)
M.mfdb_core_add_entity_record_105(mp, "customers", ["a", 1])
c0 = M.mfdb_core_get_entity_doc(mp, "customers")["Values"][0][0]
M.mfdb_core_add_entity_record_105(mp, "orders", [c0, 2.5])
wr(D + "/notes.txt", "n\n")

exp = {}
# ---- helpers
files = ["a.py", "README.md", "latin1.txt", "empty.txt", "bin.dat", "icon.png", "missing.txt", "docs"]
exp["is_binary"] = [att(lambda f=f: CH.bejson_core_chunking_is_binary(os.path.join(P, f))) for f in files]
samples = [b"", b"a", b"abc" * 100, bytes(range(256))]
exp["hash"] = [CH.bejson_core_chunking_hash_file_bytes(b) for b in samples]
priors = [None, {}, {"Package_Version": "3"}, {"Package_Version": "x"}, {"Package_Version": 5}, {"Package_Version": "-1"}, {"Package_Version": " 7 "}, {"Package_Version": None}, {"Package_Version": "9999999999999999999999"}, {"Package_Version": "1.5"}, {"Package_Version": True}]
exp["bump"] = [att(lambda p=p: CH.bejson_core_chunking_bump_package_version(p)) for p in priors]
json.dump(priors, open(os.path.join(out, "chunk_priors.json"), "w"))
# ---- create variants
variants = {"default": {}, "ver": {"version": "2.0"}, "ext": {"extensions": [".py", ".md"]}, "excl": {"exclude_dirs": ["docs", "sub"]}, "pkg": {"package_version": "9"},
            "all": {"version": "v", "extensions": [".py", ".bin", ".dat", ".png", ".json", ".txt", ".md"], "package_version": "5"}, "noext": {"extensions": []}, "noexcl": {"exclude_dirs": []}}
json.dump(variants, open(os.path.join(out, "chunk_variants.json"), "w"))
docs = {}
exp["create"] = {}; exp["unchunk"] = {}
for k, kw in variants.items():
    try: d = CH.bejson_core_chunking_create_chunked_105a(P, **kw); docs[k] = d
    except Exception as e: exp["create"][k] = {"EXC": type(e).__name__, "msg": norm(str(e))}; continue
    exp["create"][k] = J(d)
    o = os.path.join(WORK, "un_" + k)
    r = att(lambda: CH.bejson_core_chunking_unchunk_chunked_105a(d, o))
    exp["unchunk"][k] = {"r": r, "tree": tree(o) if os.path.isdir(o) else None}
exp["create_missing"] = att(lambda: CH.bejson_core_chunking_create_chunked_105a(os.path.join(FX, "nope")))
# ---- corrupted unchunk
base = docs["all"]; fm = CH.bejson_core_chunking_mfdb_get_field_map(base)
def mutate(name):
    d = copy.deepcopy(base)
    rows = d["Values"]
    ri = next(i for i, r in enumerate(rows) if r[(fm["Relative_Path"] + 1)] == "a.py")
    bi = next(i for i, r in enumerate(rows) if r[(fm["Relative_Path"] + 1)] == "bin.dat")
    if name == "hash": rows[ri][(fm["File_Hash"] + 1)] = "bad"
    elif name == "b64": rows[bi][(fm["File_Content"] + 1)] = "!!!"
    elif name == "traversal": rows[ri][(fm["Relative_Path"] + 1)] = "../evil.txt"
    elif name == "abs": rows[ri][(fm["Relative_Path"] + 1)] = "/tmp/evil_abs.txt"
    elif name == "dotdeep": rows[ri][(fm["Relative_Path"] + 1)] = "a/../../evil.txt"
    elif name == "values": del d["Values"]
    elif name == "short": rows[ri] = rows[ri][:3]
    elif name == "empty": d["Values"] = []
    elif name == "dup": rows.append(copy.deepcopy(rows[ri]))
    elif name == "nobinflag": rows[bi][(fm["Is_Binary"] + 1)] = False
    return d
muts = ["hash", "b64", "traversal", "abs", "dotdeep", "values", "short", "empty", "dup", "nobinflag"]
json.dump(muts, open(os.path.join(out, "chunk_muts.json"), "w"))
exp["mut"] = {}
for m in muts:
    d = mutate(m); o = os.path.join(WORK, "mut_" + m)
    r = att(lambda: CH.bejson_core_chunking_unchunk_chunked_105a(d, o))
    exp["mut"][m] = {"r": r, "tree": tree(o) if os.path.isdir(o) else None}
    if os.path.exists("/tmp/evil_abs.txt"): os.remove("/tmp/evil_abs.txt"); exp["mut"][m]["abs_written"] = True
# ---- mfdb140 package
pk = CH.bejson_core_chunking_create_mfdb140_package(D, "pdb")
pk2 = CH.bejson_core_chunking_create_mfdb140_package(D, "pdb", package_version=None, prior_package_doc={"Package_Version": "4"})
exp["pkg"] = {"doc": J(pk), "doc_prior": J(pk2), "is": CH.bejson_core_chunking_is_mfdb140_package(pk), "is_chunk": CH.bejson_core_chunking_is_mfdb140_package(docs["default"]),
              "is_junk": att(lambda: CH.bejson_core_chunking_is_mfdb140_package({})), "validate": att(lambda: CH.bejson_core_chunking_validate_mfdb140_package(pk)),
              "validate_chunk": att(lambda: CH.bejson_core_chunking_validate_mfdb140_package(docs["default"])), "no_manifest": att(lambda: CH.bejson_core_chunking_create_mfdb140_package(P, "x"))}
o = os.path.join(WORK, "pk_un"); r = att(lambda: list(CH.bejson_core_chunking_unchunk_mfdb140_package(pk, o)))
exp["pkg"]["unchunk"] = {"r": r, "tree": tree(o)}
o = os.path.join(WORK, "pk_un_chunk"); r = att(lambda: list(CH.bejson_core_chunking_unchunk_mfdb140_package(docs["default"], o)))
exp["pkg"]["unchunk_chunk"] = {"r": r, "tree": tree(o) if os.path.isdir(o) else None}
# ---- schema detection + check_version + mfdb_unchunk
man = json.load(open(os.path.join(D, "105a.mfdb.bejson"))); ent = json.load(open(os.path.join(D, "data", "customers.bejson")))
junk = [{}, {"Fields": []}, {"Fields": "x"}, {"Fields": [{"name": "a"}], "Values": []}, man, ent, docs["default"], pk, {"MFDB_Version": "9.9"}, {"MFDB_Version": 1.4}, {"MFDB_Version": "1.40"},
        {"Fields": [{"name": "entity_name"}, {"name": "file_path"}], "Values": []}, {"Fields": [{"name": " x "}, {"name": "y"}]}]
json.dump(junk, open(os.path.join(out, "chunk_junk.json"), "w"))
exp["schema"] = [{"detect_in": att(lambda d=d: CH.bejson_core_chunking_detect_mfdb_in_chunk(d)), "fm": att(lambda d=d: CH.bejson_core_chunking_mfdb_get_field_map(d)),
                  "schema": att(lambda d=d: CH.bejson_core_chunking_mfdb_detect_schema(d)), "ver": att(lambda d=d: CH.bejson_core_chunking_mfdb_check_version(d)),
                  "ver2": att(lambda d=d: CH.bejson_core_chunking_mfdb_check_version(d, ("1.40", "9.9")))} for d in junk]
exp["mfdb_unchunk"] = {}
for k, d in [("chunk", docs["default"]), ("pkg", pk), ("junk", {}), ("man_nover", man), ("man_badver", man)]:
    o = os.path.join(WORK, "mu_" + k)
    kw = {}
    if k == "man_badver": kw = {"version": "zzz", "manifest_dir": __import__("pathlib").Path(D)}
    r = att(lambda: CH.bejson_core_chunking_mfdb_unchunk(d, o, **kw))
    exp["mfdb_unchunk"][k] = {"r": r, "tree": tree(o) if os.path.isdir(o) else None}
# ---- archive session
exp["archive"] = {}
cd = os.path.join(WORK, "pkg_chunk.bejson"); json.dump(pk, open(cd, "w"), indent=2)
ws = os.path.join(WORK, "ws")
A = exp["archive"]
A["mount"] = att(lambda: CH.MFDB140Archive.mount(cd, ws))
A["tree1"] = tree(ws)
A["remount_sticky"] = att(lambda: CH.MFDB140Archive.mount(cd, ws))
A["remount_noforce"] = att(lambda: CH.MFDB140Archive.mount(cd, ws, force=False, sticky=False))
A["mount_missing"] = att(lambda: CH.MFDB140Archive.mount(os.path.join(WORK, "none.bejson"), os.path.join(WORK, "ws2")))
wmp = os.path.join(ws, "105a.mfdb.bejson")
M.mfdb_core_add_entity_record_105(wmp, "customers", ["zed", 99])
os.remove(os.path.join(ws, "notes.txt"))
A["resurrect"] = att(lambda: CH.MFDB140Archive.resurrect_file(ws, "notes.txt"))
A["resurrect_missing"] = att(lambda: CH.MFDB140Archive.resurrect_file(ws, "nothere.txt"))
A["resurrect_trav"] = att(lambda: CH.MFDB140Archive.resurrect_file(ws, "../x"))
A["tree2"] = tree(ws)
A["commit"] = att(lambda: CH.MFDB140Archive.commit(ws))
A["committed_doc"] = att(lambda: json.load(open(cd)))
A["commit_out"] = att(lambda: CH.MFDB140Archive.commit(ws, os.path.join(WORK, "out_chunk.bejson")))
A["out_doc"] = att(lambda: json.load(open(os.path.join(WORK, "out_chunk.bejson"))))
A["commit_nomount"] = att(lambda: CH.MFDB140Archive.commit(os.path.join(WORK, "nomount")))
A["unmount"] = att(lambda: CH.MFDB140Archive.unmount(ws))
A["tree3"] = tree(ws) if os.path.isdir(ws) else None
# ---- zip-based MFDBArchive (.mfdb.zip)
import zipfile
def zip_dir(src, dst):
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as z:
        for dp, dn, fn in os.walk(src):
            dn.sort()
            for f in sorted(fn): z.write(os.path.join(dp, f), os.path.relpath(os.path.join(dp, f), src))
zp = os.path.join(WORK, "db.mfdb.zip"); zip_dir(D, zp)
exp["zarchive"] = Z = {}
zws = os.path.join(WORK, "zws")
Z["mount"] = att(lambda: M.MFDBArchive.mount(zp, zws))
Z["tree1"] = tree(zws)
Z["remount"] = att(lambda: M.MFDBArchive.mount(zp, zws))
Z["mount_missing"] = att(lambda: M.MFDBArchive.mount(os.path.join(WORK, "none.zip"), os.path.join(WORK, "zws2")))
zmp = os.path.join(zws, "105a.mfdb.bejson")
M.mfdb_core_add_entity_record_105(zmp, "customers", ["zed", 99])
os.remove(os.path.join(zws, "notes.txt"))
Z["resurrect"] = att(lambda: M.MFDBArchive.resurrect_file(zws, "notes.txt"))
Z["resurrect_missing"] = att(lambda: M.MFDBArchive.resurrect_file(zws, "nothere.txt"))
Z["resurrect_trav"] = att(lambda: M.MFDBArchive.resurrect_file(zws, "../x"))
Z["tree2"] = tree(zws)
Z["commit"] = att(lambda: M.MFDBArchive.commit(zws))
Z["names"] = att(lambda: sorted(zipfile.ZipFile(zp).namelist()))
Z["commit_out"] = att(lambda: M.MFDBArchive.commit(zws, os.path.join(WORK, "o.mfdb.zip")))
Z["out_names"] = att(lambda: sorted(zipfile.ZipFile(os.path.join(WORK, "o.mfdb.zip")).namelist()))
Z["commit_nomount"] = att(lambda: M.MFDBArchive.commit(os.path.join(WORK, "nomount")))
# invalid commit: corrupt manifest in workspace
open(os.path.join(zws, "data", "orders.bejson"), "w").write("{bad json")
Z["commit_invalid"] = att(lambda: M.MFDBArchive.commit(zws))
Z["unmount"] = att(lambda: M.MFDBArchive.unmount(zws))
Z["tree3"] = tree(zws) if os.path.isdir(zws) else None
json.dump(exp, open(os.path.join(out, "chunk_expected.json"), "w"))
print("oracle chunk ok")
