# File Name: dev/parity/parity_py_core105_ops.py
# Description: core-105 mutation-ops differential oracle. Seeded random op sequences over 105 / 105a / 104a documents are
#              executed with the Python PKG165 reference; steps + normalised traces go to <out>/ops_cases.json for
#              src/test/.../ParityCore105Ops.java. UUIDs are referenced by position and normalised by first appearance.
# VERSION: 1.0.0
# Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID: 1b8f4e72-5d09-4c3a-9e60-a7d2c1f8b354
import json, os, random, re, sys
sys.path.insert(0, sys.argv[1])
import lib_bejson_Core_bejson_core as C
BEJSONCoreError = C.BEJSONCoreError
out = sys.argv[2]
N = int(sys.argv[3]) if len(sys.argv) > 3 else 400
UU = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
EMB = re.compile(r"[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}")
TYPES = ["string", "integer", "number", "boolean", "array", "object"]
VALS = [None, "s", "", 1, 0, -3, 1.5, True, False, [1], {"a": 1}, "x y", 2.0]

class Norm:
    def __init__(self): self.seen = {}
    def __call__(self, o):
        if isinstance(o, dict): return {str(k): self(v) for k, v in o.items()}
        if isinstance(o, (list, tuple)): return [self(v) for v in o]
        if isinstance(o, str) and UU.match(o):
            return self.seen.setdefault(o, "<U%d>" % (len(self.seen) + 1))
        return o

def ref(doc, kind, i):
    """position -> uuid (or bogus when out of range / i is a string)"""
    if isinstance(i, str): return i
    try:
        if kind == "rec": return doc["Values"][i][0]
        return doc["Fields"][i]["field_uuid"]
    except Exception:
        return "00000000-0000-4000-8000-00000000dead"

def do(doc, st):
    op = st["op"]
    if op == "add_record":
        rec = list(st["rec"])
        if st.get("withuuid") and doc["Values"] is not None:
            rec = [ref(doc, "rec", st["withuuid"] - 1) if st["withuuid"] > 0 else "00000000-0000-4000-8000-0000000000aa"] + rec
        return C.bejson_core_add_record(doc, rec)
    if op == "add_record_105": return C.bejson_core_add_record_105(doc, list(st["rec"]))
    if op == "remove_record": return C.bejson_core_remove_record(doc, st["i"])
    if op == "update_field": return C.bejson_core_update_field(doc, st["i"], st["name"], st["v"])
    if op == "filter_rows": return C.bejson_core_filter_rows(doc, st["name"], st["v"])
    if op == "sort":
        C.bejson_core_sort_by_field(doc, st["name"], st["rev"]); return None
    if op == "write_cell":
        return C.bejson_core_write_cell(doc, ref(doc, "rec", st["r"]), ref(doc, "fld", st["f"]), st["v"], expected_row=st.get("er"), expected_col=st.get("ec"))
    if op == "add_field": return C.bejson_core_add_field(doc, st["name"], st["type"])
    if op == "define_field": return C.bejson_core_define_field(doc, st["name"], st["type"], fk_target_entity=st.get("fkt"), fk_on_delete=st.get("fka"))
    if op == "remove_field":
        t = st["t"]
        if isinstance(t, int): t = ref(doc, "fld", t)
        C.bejson_core_remove_field(doc, t); return None
    if op == "delete_record": C.bejson_core_delete_record(doc, ref(doc, "rec", st["r"])); return None
    if op == "verify": return C.bejson_core_verify_105_integrity(doc)
    if op == "stats": return C.bejson_core_get_stats(doc)
    if op == "coerce": return C.bejson_core_coerce_value(st["v"], st["type"])
    if op == "abs_col": return C.bejson_core_abs_col(doc, st["i"])
    if op == "resolve":
        t = st["t"]
        if isinstance(t, int): t = ref(doc, "fld", t)
        elif isinstance(t, dict) and isinstance(t.get("field_uuid"), int): t = dict(t, field_uuid=ref(doc, "fld", t["field_uuid"]))
        return C.bejson_core_resolve_field_index(doc, t)
    if op == "field_index": return C.bejson_core_get_field_index(doc, st["name"])
    if op == "field_index_throw": return C.bejson_core_get_field_index_or_throw(doc, st["name"])
    if op == "field_map": return C.bejson_core_get_field_map(doc)
    if op == "is_valid": return C.bejson_core_is_valid(doc)
    if op == "version": return C.bejson_core_get_version(doc)
    if op == "count": return C.bejson_core_get_record_count(doc)
    if op == "fresh": return C.bejson_core_field_map_is_fresh(doc)
    if op == "txn":
        with C.bejson_core_transaction(doc):
            for s in st["steps"]: do(doc, s)
        return C.bejson_core_field_map_is_fresh(doc)
    raise ValueError(op)

def run_case(case):
    f = case["fmt"]
    if f == "104a":
        doc = {"Format": "BEJSON", "Format_Version": "104a", "Format_Creator": "Elton Boehnen", "Records_Type": ["T"],
               "Fields": [dict(x) for x in case["fields"]], "Values": [list(r) for r in case["rows"]]}
    elif f == "105": doc = C.bejson_core_create_105("T", [dict(x) for x in case["fields"]], [list(r) for r in case["rows"]])
    else: doc = C.bejson_core_create_105a("T", [dict(x) for x in case["fields"]], [list(r) for r in case["rows"]], Custom_Key="k")
    n = Norm(); trace = []
    trace.append(n(C.bejson_core_serialize(doc)))
    for st in case["steps"]:
        try:
            r = do(doc, st)
            if isinstance(r, dict):
                r = {k: ("<H>" if "hash" in k or k == "field_map_version" else v) for k, v in r.items()}
            e = {"ok": r}
        except BEJSONCoreError as ex:
            e = {"err": EMB.sub("<U>", str(ex)), "code": getattr(ex, "code", None)}
        except Exception:
            e = {"err": "OTHER"}
        trace.append(n(e))
        trace.append(n(C.bejson_core_serialize(doc)) if isinstance(doc, dict) else None)
    return trace

def rnd_case(rng):
    f = rng.choice(["105", "105", "105a", "104a"])
    nf = rng.randint(1, 4)
    names = ["a", "b", "c", "d", "e"]
    fields = [{"name": names[i], "type": rng.choice(TYPES)} for i in range(nf)]
    def cell(t):
        return rng.choice({"string": [None, "s", "t"], "integer": [None, 1, 2, 0], "number": [None, 1.5, 2, 0.5], "boolean": [None, True, False],
                           "array": [None, [1], []], "object": [None, {"k": 1}, {}]}[t])
    rows = [[cell(x["type"]) for x in fields] for _ in range(rng.randint(0, 3))]
    steps = []
    def rv(): return rng.choice(VALS)
    def anyname(): return rng.choice(names + ["zz", "", None])
    for _ in range(rng.randint(6, 14)):
        k = rng.choice(["add_record", "add_record_105", "remove_record", "update_field", "filter_rows", "sort", "write_cell", "add_field",
                        "define_field", "remove_field", "delete_record", "verify", "stats", "coerce", "abs_col", "resolve", "field_index",
                        "field_index_throw", "field_map", "is_valid", "version", "count", "fresh", "txn", "add_record", "write_cell"])
        if k in ("add_record", "add_record_105"):
            rec = [cell(x["type"]) for x in fields] if rng.random() < .7 else [rv() for _ in range(rng.randint(0, 5))]
            steps.append({"op": k, "rec": rec, "withuuid": rng.choice([0, 0, 0, 1, -1])})
        elif k == "remove_record": steps.append({"op": k, "i": rng.randint(-1, 4)})
        elif k == "update_field": steps.append({"op": k, "i": rng.randint(-1, 4), "name": anyname(), "v": rv()})
        elif k == "filter_rows": steps.append({"op": k, "name": anyname(), "v": rv()})
        elif k == "sort": steps.append({"op": k, "name": rng.choice(names[:nf] + ["zz"]), "rev": rng.choice([True, False])})
        elif k == "write_cell":
            fi = rng.choice([0, 1, 2, 9, "bad"]); s = {"op": k, "r": rng.choice([0, 1, 2, 9, "bad"]), "f": fi, "v": cell(fields[fi]["type"]) if isinstance(fi, int) and fi < nf and rng.random() < .7 else rv()}
            if rng.random() < .3: s["er"] = rng.randint(0, 3); s["ec"] = rng.randint(0, 5)
            steps.append(s)
        elif k == "add_field": steps.append({"op": k, "name": rng.choice(["n1", "n2", "a", "", "_x"]), "type": rng.choice(TYPES + ["any"])})
        elif k == "define_field":
            s = {"op": k, "name": rng.choice(["d1", "d2", "a", "", "_x", "record_uuid"]), "type": rng.choice(TYPES + ["any"])}
            if rng.random() < .4: s["fkt"] = rng.choice(["T", "Other"])
            if rng.random() < .4: s["fka"] = rng.choice(["restrict", "cascade", "null", "zap"])
            steps.append(s)
        elif k == "remove_field": steps.append({"op": k, "t": rng.choice([0, 1, 2, 9, "a", "b", "zz"])})
        elif k == "delete_record": steps.append({"op": k, "r": rng.choice([0, 1, 2, 9, "bad"])})
        elif k == "coerce": steps.append({"op": k, "v": rv(), "type": rng.choice(TYPES + ["any"])})
        elif k == "abs_col": steps.append({"op": k, "i": rng.randint(-1, 5)})
        elif k == "resolve":
            steps.append({"op": k, "t": rng.choice([0, 1, 9, "a", "zz", {"name": "a", "field_uuid": 0}, {"name": "b", "field_uuid": 0}, {"name": "a"}])})
        elif k in ("field_index", "field_index_throw"): steps.append({"op": k, "name": anyname()})
        elif k == "txn":
            inner = []
            for _ in range(rng.randint(1, 3)):
                inner.append({"op": rng.choice(["add_record_105", "add_field", "remove_record"]), "rec": [rv() for _ in range(rng.randint(0, 4))],
                              "name": rng.choice(["t1", "t2", "a"]), "type": rng.choice(TYPES), "i": rng.randint(0, 3)})
            steps.append({"op": k, "steps": inner})
        else: steps.append({"op": k})
    return {"fmt": f, "fields": fields, "rows": rows, "steps": steps}

rng = random.Random(1050)
cases = []
for _ in range(N):
    c = rnd_case(rng)
    try: c["trace"] = run_case(c)
    except Exception as ex:
        c["trace"] = "CREATE_FAIL"
    cases.append(c)
json.dump(cases, open(os.path.join(out, "ops_cases.json"), "w"))
print("cases", len(cases), "create_fail", sum(1 for c in cases if c["trace"] == "CREATE_FAIL"))
