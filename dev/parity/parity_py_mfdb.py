# File Name: dev/parity/parity_py_mfdb.py
# Description: MfdbCore differential oracle (Python PKG165 half): random op sequences over MFDB 1.40 databases (CRUD, uuid CRUD,
#              FK, register/unregister, stats/query/join/index, discover, deep_verify, self_heal, debug meta log, corruption).
#              Writes <out>/mfdb_cases.json (steps + normalised traces) for src/test/.../ParityMfdb.java.
# VERSION: 1.0.0
# Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID: 6a31c8f5-b027-4d4e-9183-e5d70c2a4b98
import json, os, random, re, shutil, sys, tempfile, warnings
sys.path.insert(0, sys.argv[1])
warnings.simplefilter("ignore")
import lib_bejson_Core_mfdb_core as M
out = sys.argv[2]
N = int(sys.argv[3]) if len(sys.argv) > 3 else 80
EMB = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
TS = re.compile(r"\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d+)?(?:Z|[+-]\d\d:?\d\d)?")

class Norm:
    def __init__(self, root): self.seen = {}; self.root = root
    def s(self, t):
        t = t.replace(self.root, "<ROOT>")
        t = TS.sub("<TS>", t)
        return EMB.sub(lambda m: self.seen.setdefault(m.group(0), "<U%d>" % (len(self.seen) + 1)), t)
    def __call__(self, o):
        if isinstance(o, dict): return {self.s(str(k)): ("<N>" if str(k) in ("pid", "duration_ms") else (len(v) if str(k) == "top_3_slowest" and isinstance(v, list) else self(v))) for k, v in o.items() if not str(k).startswith("_bejson_")}
        if isinstance(o, (list, tuple, set)): return [self(v) for v in o]
        if isinstance(o, str): return self.s(o)
        return o

ENTS = [
    {"name": "customers", "fields": [{"name": "name", "type": "string"}, {"name": "age", "type": "integer"}]},
    {"name": "orders", "fields": [{"name": "cust", "type": "string", "fk_target_entity": "customers", "fk_on_delete": "cascade"}, {"name": "total", "type": "number"}]},
    {"name": "items", "fields": [{"name": "ord", "type": "string", "fk_target_entity": "orders", "fk_on_delete": "null"}, {"name": "sku", "type": "string"}]},
]

SEED = [{"op": "add105", "ent": "customers", "vals": ["a", 1]}, {"op": "add105", "ent": "customers", "vals": ["b", 2]},
        {"op": "add105", "ent": "orders", "vals": ["ref:customers:0", 1.5]}, {"op": "add105", "ent": "items", "vals": ["ref:orders:0", "s"]}]

def entity_rows(m, ent):
    d = M.mfdb_core_get_entity_doc(m, ent)
    return d["Values"]

def ref(m, ent, i):
    try:
        if i < 0: raise IndexError(i)
        return entity_rows(m, ent)[i][0]
    except Exception: return "00000000-0000-4000-8000-00000000dead"

def snapshot(root, n):
    snap = {}
    for dp, dn, fn in os.walk(root):
        dn.sort()
        for f in sorted(fn):
            p = os.path.join(dp, f)
            rel = os.path.relpath(p, root)
            if f.endswith(".lock") or f.startswith(".mfdb_tx") or ".lock" in rel: continue
            nrel = n.s(rel)
            try:
                v = n(json.load(open(p)))
                if os.path.basename(rel).startswith("meta-") and isinstance(v, dict):
                    for row in v.get("Values", []):
                        if isinstance(row, list) and len(row) > 8: row[7] = "<N>"; row[8] = "<PID>"
                snap[nrel] = v
            except Exception: snap[nrel] = "<nonjson>"
    return snap

def do(m, root, st):
    op = st["op"]; e = st.get("ent")
    if op == "add105": return M.mfdb_core_add_entity_record_105(m, e, resolve(m, st["vals"]))
    if op == "upd105": return M.mfdb_core_update_entity_record_105(m, e, ref(m, e, st["i"]), st["field"], resolve(m, [st["v"]])[0])
    if op == "del105": return M.mfdb_core_delete_entity_record_105(m, e, ref(m, e, st["i"]))
    if op == "add": return M.mfdb_core_add_entity_record(m, e, resolve(m, st["vals"]))
    if op == "remove": return M.mfdb_core_remove_entity_record(m, e, st["i"])
    if op == "update": return M.mfdb_core_update_entity_record(m, e, st["i"], st["field"], st["v"])
    if op == "bulk": return M.mfdb_core_update_entity_record_bulk(m, e, st["i"], st["updates"])
    if op == "sync": return M.mfdb_core_sync_manifest_count(m, e)
    if op == "sync_all": return M.mfdb_core_sync_all_counts(m)
    if op == "stats": return M.mfdb_core_get_stats(m)
    if op == "load_manifest": return M.mfdb_core_load_manifest(m)
    if op == "load_entity": return M.mfdb_core_load_entity(m, e)
    if op == "entity_doc": return M.mfdb_core_get_entity_doc(m, e)
    if op == "query": return M.mfdb_core_query_entity(m, e, lambda r: r.get(st["field"]) == st["v"])
    if op == "index": return M.mfdb_core_build_index(m, e, st["field"])
    if op == "join": return M.mfdb_core_join(m, st["from"], st["to"], st["fk"], st["pk"])
    if op == "discover":
        p = m if st["which"] == "manifest" else os.path.join(root, "data", st["ent"] + ".bejson") if st["which"] == "entity" else os.path.join(root, "nope.bejson")
        return M.mfdb_core_discover(p)
    if op == "deep_verify": return M.mfdb_core_deep_verify(m)
    if op == "self_heal": return M.mfdb_core_self_heal(m)
    if op == "enable_ref": return M.mfdb_core_enable_ref_integrity(m)
    if op == "disable_ref": return M.mfdb_core_disable_ref_integrity(m)
    if op == "droppable": return M.mfdb_core_check_entity_droppable(m, e)
    if op == "register": return M.mfdb_core_register_entity(m, st["record"])
    if op == "unregister": return M.mfdb_core_unregister_entity(m, st["name"])
    if op == "create_entity": return M.mfdb_core_create_entity_file(m, st["name"], st["fields"])
    if op == "debug_on": return M.mfdb_core_enable_debug(m, st.get("cap", 500), st.get("reads", False))
    if op == "debug_off": return M.mfdb_core_disable_debug(m)
    if op == "debug_log": return M.mfdb_core_get_debug_log(m)
    if op == "failed_ops": return M.mfdb_core_get_failed_ops(m)
    if op == "debug_summary": return M.mfdb_core_debug_summary(m)
    if op == "debug_clear": return M.mfdb_core_clear_debug_log(m)
    if op == "drift": return M.mfdb_core_detect_schema_drift(m)
    if op == "recover": return M.mfdb_core_recover_journal(m)
    if op == "corrupt": return corrupt(m, root, st)
    raise ValueError(op)

def resolve(m, vals):
    out = []
    for v in vals:
        if isinstance(v, str) and v.startswith("ref:"):
            _, ent, i = v.split(":"); out.append(ref(m, ent, int(i)))
        else: out.append(v)
    return out

def corrupt(m, root, st):
    k = st["kind"]; doc = json.load(open(m))
    if k == "count_off":
        ci = [f["name"] for f in doc["Fields"]].index("record_count") + 1
        for r in doc["Values"]: r[ci] = 99
    elif k == "drop_file":
        p = os.path.join(root, "data", st["ent"] + ".bejson")
        if os.path.exists(p): os.remove(p)
    elif k == "drop_manifest_row": doc["Values"] = doc["Values"][1:]
    elif k == "manifest_hierarchy": doc["Records_Type"] = ["wrong"]
    elif k == "entity_hierarchy":
        p = os.path.join(root, "data", st["ent"] + ".bejson")
        if os.path.exists(p):
            d = json.load(open(p)); d["Records_Type"] = ["Wrong"]; json.dump(d, open(p, "w"))
    elif k == "entity_short_row":
        p = os.path.join(root, "data", st["ent"] + ".bejson")
        if os.path.exists(p):
            d = json.load(open(p))
            if d["Values"]: d["Values"][0].pop()
            json.dump(d, open(p, "w"))
    json.dump(doc, open(m, "w"))
    return None

def gen(rng):
    steps = []
    names = [e["name"] for e in ENTS] + ["nope"]
    def ent(): return rng.choice(names)
    def idx(): return rng.randint(-1, 3)
    for _ in range(rng.randint(8, 18)):
        k = rng.choice(["add105", "add105", "add105", "upd105", "del105", "add", "remove", "update", "bulk", "sync", "sync_all", "stats", "load_manifest",
                        "load_entity", "entity_doc", "query", "index", "join", "discover", "deep_verify", "self_heal", "enable_ref", "disable_ref",
                        "droppable", "register", "unregister", "create_entity", "debug_on", "debug_log", "failed_ops", "debug_summary", "drift",
                        "corrupt", "recover", "debug_off", "debug_clear"])
        e = ent()
        if k == "add105":
            if e == "customers": vals = [rng.choice(["a", "b", None, 5]), rng.choice([1, None, "x"])]
            elif e == "orders": vals = [rng.choice(["ref:customers:0", "ref:customers:1", "00000000-0000-4000-8000-000000000999", None]), rng.choice([1.5, 2, None])]
            elif e == "items": vals = [rng.choice(["ref:orders:0", None, "bogus"]), rng.choice(["s", None])]
            else: vals = [1]
            if rng.random() < .1: vals = vals[:1]
            steps.append({"op": k, "ent": e, "vals": vals})
        elif k == "add": steps.append({"op": k, "ent": e, "vals": [rng.choice(["a", 1])] + [rng.choice([1, "b", None])]})
        elif k in ("upd105",): steps.append({"op": k, "ent": e, "i": idx(), "field": rng.choice(["name", "age", "cust", "total", "sku", "zz"]), "v": rng.choice(["x", 3, None, "ref:customers:0"])})
        elif k in ("del105",): steps.append({"op": k, "ent": e, "i": idx()})
        elif k == "remove": steps.append({"op": k, "ent": e, "i": idx()})
        elif k == "update": steps.append({"op": k, "ent": e, "i": idx(), "field": rng.choice(["name", "age", "total", "zz"]), "v": rng.choice(["x", 3, None])})
        elif k == "bulk": steps.append({"op": k, "ent": e, "i": idx(), "updates": {rng.choice(["name", "age", "sku", "zz"]): rng.choice(["x", 3, None])}})
        elif k in ("sync", "load_entity", "entity_doc", "droppable"): steps.append({"op": k, "ent": e})
        elif k == "query": steps.append({"op": k, "ent": e, "field": rng.choice(["name", "age", "total", "sku"]), "v": rng.choice(["a", 1, 2, None])})
        elif k == "index": steps.append({"op": k, "ent": e, "field": rng.choice(["name", "age", "cust", "record_uuid", "zz"])})
        elif k == "join": steps.append({"op": k, "from": rng.choice(["orders", "items", "nope"]), "to": rng.choice(["customers", "orders"]), "fk": rng.choice(["cust", "ord", "zz"]), "pk": rng.choice(["record_uuid", "name"])})
        elif k == "discover": steps.append({"op": k, "which": rng.choice(["manifest", "entity", "missing"]), "ent": rng.choice(names[:3])})
        elif k == "register": steps.append({"op": k, "record": {"entity_name": rng.choice(["extra", "customers"]), "file_path": "data/extra.bejson", "description": "d", "record_count": 0, "schema_version": "1.0", "primary_key": ""}})
        elif k == "unregister": steps.append({"op": k, "name": rng.choice(["extra", "customers", "zz"])})
        elif k == "create_entity": steps.append({"op": k, "name": rng.choice(["extra", "customers", "tags"]), "fields": [{"name": "t", "type": "string"}]})
        elif k == "debug_on": steps.append({"op": k, "cap": rng.choice([500, 5]), "reads": rng.choice([False, True])})
        elif k == "corrupt": steps.append({"op": k, "kind": rng.choice(["count_off", "drop_file", "drop_manifest_row", "manifest_hierarchy", "entity_hierarchy", "entity_short_row"]), "ent": rng.choice(names[:3])})
        else: steps.append({"op": k})
    return {"ref_integrity": rng.random() < .6, "debug": rng.random() < .2, "steps": steps}

def run(case):
    root = tempfile.mkdtemp(prefix="mfdbp_")
    try:
        n = Norm(root); tr = []
        m = M.mfdb_core_create_database(os.path.join(root, "db"), "pdb", json.loads(json.dumps(ENTS)), debug_mode=case["debug"])
        droot = os.path.join(root, "db")
        n.root = droot
        if case["ref_integrity"]: M.mfdb_core_enable_ref_integrity(m)
        for sd in SEED: do(m, droot, sd)
        tr.append(snapshot(droot, n))
        for st in case["steps"]:
            try:
                r = do(m, droot, st)
                if isinstance(r, dict) and "path" in r: pass
                e = {"ok": n(r)}
            except M.MFDBCoreError as ex: e = {"err": n(str(ex)), "code": getattr(ex, "code", None)}
            except Exception: e = {"err": "OTHER"}
            tr.append(e); tr.append(snapshot(droot, n))
        return tr
    finally:
        if root and os.path.basename(root).startswith("mfdbp_"): shutil.rmtree(root, ignore_errors=True)

rng = random.Random(1052)
cases = []
for _ in range(N):
    c = gen(rng); c["trace"] = run(c); cases.append(c)
json.dump({"seed": SEED, "entities": ENTS, "cases": cases}, open(os.path.join(out, "mfdb_cases.json"), "w"))
print("mfdb cases", len(cases))
