# File Name: dev/parity/parity_py_legacy.py
# Description: Legacy 104db CRUD/validator and nesting (scan/query/get_path/mutate) differential oracle, Python PKG165 half.
#              Writes <out>/legacy_cases.json and <out>/nest_cases.json (inputs + expected normalised results) for
#              src/test/.../ParityLegacy.java.
# VERSION: 1.0.0
# Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID: 8c40d7e3-a15b-4296-83f0-5e7b1d9a2c46
import json, os, random, re, sys, warnings
sys.path.insert(0, sys.argv[1])
warnings.simplefilter("ignore")
import lib_bejson_Core_bejson_core as C
import lib_bejson_Core_legacy_core as L
import lib_bejson_Core_legacy_validator as LV
out = sys.argv[2]
N1 = int(sys.argv[3]) if len(sys.argv) > 3 else 400
N2 = int(sys.argv[4]) if len(sys.argv) > 4 else 300
EMB = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")

class Norm:
    def __init__(self): self.seen = {}
    def s(self, text): return EMB.sub(lambda m: self.seen.setdefault(m.group(0), "<U%d>" % (len(self.seen) + 1)), text)
    def __call__(self, o):
        if isinstance(o, dict): return {str(k): self(v) for k, v in o.items()}
        if isinstance(o, (list, tuple)): return [self(v) for v in o]
        if isinstance(o, str): return self.s(o)
        return o

TYPES = ["string", "integer", "number", "boolean"]
BAD_TYPES = TYPES + ["array", "object", "any"]
def val(rng, t=None):
    t = t or rng.choice(TYPES)
    return rng.choice({"string": [None, "s", ""], "integer": [None, 1, 0, -2], "number": [None, 1.5, 2, 0.0], "boolean": [None, True, False],
                       "array": [[1]], "object": [{"a": 1}], "any": [3]}[t] + [None, "x", 1, 2.5, True, [1], {"k": 1}][:rng.randint(0, 3)])

def vres(r): return {"valid": r.valid, "errors": r.errors, "warnings": r.warnings}

def legacy_case(rng):
    ne = rng.choice([1, 2, 2, 3])
    names = ["Cust", "Ord", "Item"][:ne] if rng.random() > .1 else ["Cust", "Cust"][:ne]
    schemas = {}
    for n in names:
        schemas[n] = [{"name": fn, "type": rng.choice(BAD_TYPES if rng.random() < .1 else TYPES)} for fn in ["a", "b", "c"][:rng.randint(1, 3)]]
    if rng.random() < .05: schemas[names[0]].append({"name": "a", "type": "string"})
    steps = []
    for _ in range(rng.randint(6, 14)):
        k = rng.choice(["add", "add", "get", "update", "delete", "fmap", "validate", "mutate_doc"])
        ent = rng.choice(list(schemas) + ["Nope"])
        if k == "add":
            fl = [f["name"] for f in schemas.get(ent, [])] + (["zz"] if rng.random() < .15 else [])
            data = {fn: val(rng) for fn in fl if rng.random() < .8}
            steps.append({"op": k, "ent": ent, "data": data})
        elif k == "update":
            steps.append({"op": k, "i": rng.randint(-1, 4), "data": {rng.choice(["a", "b", "zz"]): val(rng)}})
        elif k == "delete": steps.append({"op": k, "i": rng.randint(-1, 4)})
        elif k == "mutate_doc":
            steps.append({"op": k, "m": rng.choice(["pad", "badtype", "badparent", "extra_key", "short_row", "dupname", "version"])})
        else: steps.append({"op": k, "ent": ent})
    return {"schemas": schemas, "steps": steps}

def run_legacy(c):
    n = Norm(); tr = []
    try:
        doc = L.legacy_104db_create(c["schemas"], emit_deprecation_warning=False)
    except L.LegacyCoreError as e:
        return [{"create_err": str(e), "code": e.code}]
    tr.append(n(doc)); tr.append(vres(LV.validate_104db(doc, emit_deprecation_warning=False)))
    for st in c["steps"]:
        op = st["op"]
        try:
            if op == "add": r = L.legacy_104db_add_record(doc, st["ent"], dict(st["data"]))
            elif op == "get": r = L.legacy_104db_get_records(doc, st["ent"])
            elif op == "update": r = L.legacy_104db_update_record(doc, st["i"], dict(st["data"]))
            elif op == "delete": r = L.legacy_104db_delete_record(doc, st["i"])
            elif op == "fmap": r = L.legacy_104db_get_field_map(doc, st["ent"])
            elif op == "validate": r = vres(LV.validate_104db(doc, emit_deprecation_warning=False, persisted=True))
            else:
                m = st["m"]
                if m == "pad" and doc["Values"]: doc["Values"][0].append(None)
                elif m == "badtype" and doc["Values"]: doc["Values"][0][-1] = {"x": 1}
                elif m == "badparent": doc["Fields"][-1]["Record_Type_Parent"] = "Zed"
                elif m == "extra_key": doc["Bogus"] = 1
                elif m == "short_row" and doc["Values"]: doc["Values"][0].pop()
                elif m == "dupname": doc["Fields"].append(dict(doc["Fields"][-1]))
                elif m == "version": doc["Format_Version"] = "104a"
                r = vres(LV.validate_104db(doc, emit_deprecation_warning=False, persisted=True))
            tr.append(n({"ok": r}))
        except L.LegacyCoreError as e: tr.append(n({"err": str(e), "code": e.code}))
        except Exception: tr.append({"err": "OTHER"})
        tr.append(n(doc)); tr.append(vres(LV.validate_104db(doc, emit_deprecation_warning=False)))
        try: tr.append(n(vres(LV.validate_104db_string(json.dumps(doc), emit_deprecation_warning=False))))
        except Exception: tr.append("OTHER")
    return tr

# ---- nesting
def nested_doc(rng, rt, depth=1):
    nf = rng.randint(1, 3)
    fields = [{"name": ["a", "b", "inner"][i], "type": "string" if i != 0 or rng.random() < .6 else "integer"} for i in range(nf)]
    d = C.bejson_core_create_105(rt, fields, [])
    for _ in range(rng.randint(0, 3)):
        row = []
        for f in d["Fields"]:
            if f["name"] == "inner" and depth < 3 and rng.random() < .6: row.append(json.dumps(nested_doc(rng, "Inner", depth + 1)))
            elif f["type"] == "integer": row.append(rng.choice([1, 2, None]))
            else: row.append(rng.choice(["x", "y", None]))
        try: C.bejson_core_add_record_105(d, row)
        except Exception: pass
    r = rng.random()
    if r < .12 and d["Values"]: d["Values"][0].pop()
    elif r < .2: d["Format_Version"] = "104a"
    elif r < .25: d.pop("Fields")
    return d

def parent_case(rng):
    fields = [{"name": "payload", "type": "string"}, {"name": "note", "type": "string"}]
    d = C.bejson_core_create_105("Parent", fields, [])
    for _ in range(rng.randint(1, 4)):
        p = rng.choice(["nested", "nested", "plain", "none", "badjson", "spaced"])
        if p == "nested": cell = json.dumps(nested_doc(rng, rng.choice(["Payload", "Payload", "Other"])))
        elif p == "spaced": cell = "  " + json.dumps(nested_doc(rng, "Payload")) + " "
        elif p == "plain": cell = "hello"
        elif p == "badjson": cell = "{not json}"
        else: cell = None
        C.bejson_core_add_record_105(d, [cell, rng.choice(["n1", None])])
    return d

def ser_cell(c, n):
    return {"row": c.row, "col": c.col, "field_name": c.field_name, "depth": c.depth, "is_valid": c.is_valid, "errors": n(c.errors),
            "warnings": n(c.warnings), "doc": n({k: v for k, v in c.doc.items() if not k.startswith("_")}), "children": [ser_cell(x, n) for x in c.children]}

def ser_result(r, n):
    return {"scanned": r.scanned_cells, "found": r.nested_found, "valid": r.nested_valid, "invalid": r.nested_invalid, "max_depth": r.max_depth_seen,
            "schema_errors": r.schema_errors, "errors": n(r.errors), "warnings": n(r.warnings), "cells": [ser_cell(c, n) for c in r.cells], "summary": n(L.bejson_nesting_summary(r))}

PATHS = ["payload", "payload[*].a", "payload[0].a", "payload[1].b", "payload.a", "payload.inner.a", "payload[*].inner[*].b", "note", "", "  ", "bad..path", "payload[x]", "payload[-1].a", "nope.a"]
MUTS = ["add", "add2", "remove", "reorder", "noop", "retype"]
def mut_fn(m):
    def f(d):
        if m == "add": d["Fields"].append({"name": "extra", "type": "string"})
        elif m == "add2": d["Fields"].extend([{"name": "e1", "type": "string"}, {"name": "e2", "type": "integer", "field_uuid": "00000000-0000-4000-8000-00000000abcd"}])
        elif m == "remove": d["Fields"].pop()
        elif m == "reorder": d["Fields"].reverse()
        elif m == "retype": d["Fields"][0]["type"] = "boolean"
    return f

def run_nest(parent):
    n = Norm(); tr = []
    L.bejson_nesting_cache_clear()
    for uc in (False, True):
        try: tr.append(ser_result(L.bejson_nesting_scan(json.loads(json.dumps(parent)), uc), n))
        except Exception as e: tr.append({"err": "OTHER"})
    for p in PATHS:
        for mv in (None, "x"):
            try: tr.append(n([[q.path, q.value, q.field_chain, q.row_chain, q.col_chain] for q in L.bejson_nesting_query(json.loads(json.dumps(parent)), p, mv)]))
            except ValueError as e: tr.append({"verr": str(e)})
            except Exception as e: tr.append({"err": "OTHER"})
        tr.append(n(L.bejson_nesting_get_path(json.loads(json.dumps(parent)), p, "DFLT")))
    for m in MUTS:
        pd = json.loads(json.dumps(parent))
        try:
            L.bejson_nesting_cache_clear()
            res = L.bejson_nesting_scan(pd, False)
            if not res.cells: tr.append("nocells"); continue
            cell = res.cells[0]
            L.bejson_nesting_mutate(pd, cell, mut_fn(m))
            tr.append(n({"ok": True, "values": pd["Values"]}))
        except ValueError as e: tr.append(n({"verr": str(e)}))
        except Exception as e: tr.append({"err": "OTHER"})
    return tr

rng = random.Random(1051)
legacy = []
for _ in range(N1):
    c = legacy_case(rng); c["trace"] = run_legacy(c); legacy.append(c)
json.dump(legacy, open(os.path.join(out, "legacy_cases.json"), "w"))
nest = []
for _ in range(N2):
    p = parent_case(rng)
    nest.append({"parent": p, "trace": run_nest(p)})
json.dump(nest, open(os.path.join(out, "nest_cases.json"), "w"))
print("legacy", len(legacy), "nest", len(nest))
