# File Name: dev/parity/parity_py_sf.py
# Description: 105SF differential oracle (Python PKG165 half). Runs a fixed scenario set with fixed UUIDs and writes
#              expected results to <out>/sf_expected.json for src/test/.../ParitySf.java.
# VERSION: 1.0.0
# Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID: 7e2b9d10-4c35-4a8f-b6e1-0f93d5a7c218
import copy, json, os, sys
sys.path.insert(0, sys.argv[1])
import lib_bejson_Core_bejson_core as C
import lib_bejson_Core_bejson_validator as V

out = sys.argv[2]
os.makedirs(out, exist_ok=True)

def u(n):  # fixed valid v4 uuid
    return "00000000-0000-4000-8000-%012d" % n

def F(name, t, n, **kw):
    return C.sf_core_define_field(name, t, field_uuid=u(n), **kw)

def build():
    ents = {
        "Customer": [F("name", "string", 1), F("age", "integer", 2)],
        "Order": [F("cust", "string", 3, fk_target_entity="Customer", fk_on_delete="cascade"), F("total", "number", 4)],
        "Item": [F("ord", "string", 5, fk_target_entity="Order", fk_on_delete="cascade"), F("sku", "string", 6)],
        "Note": [F("cust", "string", 7, fk_target_entity="Customer", fk_on_delete="null"), F("txt", "string", 8)],
        "Pin": [F("cust", "string", 9, fk_target_entity="Customer", fk_on_delete="restrict")],
        "Node": [F("parent", "string", 10, fk_target_entity="Node", fk_on_delete="cascade"), F("tag", "object", 11)],
    }
    d = C.sf_core_create_document(ents)
    k = [100]
    def nu():
        k[0] += 1
        return u(k[0])
    C.sf_core_add_record(d, "Customer", {"name": "a", "age": 1}, record_uuid=u(201))
    C.sf_core_add_record(d, "Customer", {"name": "b", "age": 2}, record_uuid=u(202))
    C.sf_core_add_record(d, "Customer", {"name": "c"}, record_uuid=u(203))
    C.sf_core_add_record(d, "Order", {"cust": u(201), "total": 1.5}, record_uuid=u(211))
    C.sf_core_add_record(d, "Order", {"cust": u(201), "total": 2}, record_uuid=u(212))
    C.sf_core_add_record(d, "Order", {"cust": u(202)}, record_uuid=u(213))
    C.sf_core_add_record(d, "Item", {"ord": u(211), "sku": "x"}, record_uuid=u(221))
    C.sf_core_add_record(d, "Item", {"ord": u(213), "sku": "y"}, record_uuid=u(222))
    C.sf_core_add_record(d, "Note", {"cust": u(201), "txt": "n1"}, record_uuid=u(231))
    C.sf_core_add_record(d, "Note", {"cust": u(203), "txt": "n3"}, record_uuid=u(232))
    C.sf_core_add_record(d, "Pin", {"cust": u(202)}, record_uuid=u(241))
    C.sf_core_add_record(d, "Node", {"tag": {"a": [1, 2]}}, record_uuid=u(251))
    C.sf_core_add_record(d, "Node", {"parent": u(251)}, record_uuid=u(252))
    C.sf_core_update_record(d, "Node", u(251), {"parent": u(252)}, enforce_fk=True)
    return d

res = {}
def run(name, fn):
    try:
        res[name] = {"ok": fn()}
    except C.SFCoreError as e:
        res[name] = {"err": str(e), "code": e.code}

base = build()
json.dump(C.sf_core_serialize(base), open(os.path.join(out, "sf_base.json"), "w"), indent=2)
res["base_valid"] = V.validate_sf_document(base).valid
res["base_strict_errors"] = [(e.code, e.message) for e in V.validate_sf_document(base).errors]

def fresh():
    return json.loads(json.dumps(C.sf_core_serialize(base)))

def delete(ent, rid):
    d = fresh(); C.sf_core_get_field_map(d)
    def go():
        r = C.sf_core_delete_record(d, ent, rid)
        return {"deleted": r["deleted"], "nullified": sorted(map(list, r["nullified"])),
                "valid": V.validate_sf_document(d).valid,
                "counts": {e: len(d["Values_" + e]) for e in d["Records_Type"]}}
    run("delete_" + ent + "_" + rid[-3:], go)
for ent, n in (("Customer", 201), ("Customer", 202), ("Customer", 203), ("Order", 211), ("Item", 221), ("Node", 251), ("Customer", 999)):
    delete(ent, u(n))
delete("Nope", u(1))
# failed delete leaves doc untouched
d = fresh(); C.sf_core_get_field_map(d); before = json.dumps(C.sf_core_serialize(d))
try: C.sf_core_delete_record(d, "Customer", u(202))
except C.SFCoreError: pass
res["delete_restrict_untouched"] = json.dumps(C.sf_core_serialize(d)) == before

d = fresh()
run("add_dangling", lambda: C.sf_core_add_record(d, "Order", {"cust": u(999)}))
run("add_dangling_noenforce", lambda: C.sf_core_add_record(d, "Order", {"cust": u(999)}, record_uuid=u(300), enforce_fk=False))
run("add_type", lambda: C.sf_core_add_record(d, "Customer", {"age": "x"}))
run("add_bool_int", lambda: C.sf_core_add_record(d, "Customer", {"age": True}))
run("add_float_int", lambda: C.sf_core_add_record(d, "Customer", {"age": 1.0}))
run("add_dup", lambda: C.sf_core_add_record(d, "Customer", {"name": "z"}, record_uuid=u(201)))
run("add_baduuid", lambda: C.sf_core_add_record(d, "Customer", {"name": "z"}, record_uuid="nope"))
run("add_unknown_field", lambda: C.sf_core_add_record(d, "Customer", {"zzz": 1, "aaa": 2}))
run("add_unknown_ent", lambda: C.sf_core_add_record(d, "Zed", {}))
run("add_ok", lambda: C.sf_core_add_record(d, "Customer", {"name": "ok", "age": None}, record_uuid=u(400)))
run("get_records", lambda: C.sf_core_get_records(d, "Customer"))
run("get_records_pred", lambda: C.sf_core_get_records(d, "Customer", lambda r: r["age"] is not None))
run("get_by_uuid", lambda: C.sf_core_get_by_uuid(d, "Order", u(213)))
run("get_by_uuid_missing", lambda: C.sf_core_get_by_uuid(d, "Order", u(9)))
run("update_ok", lambda: C.sf_core_update_record(d, "Customer", u(201), {"age": 7}))
run("update_missing", lambda: C.sf_core_update_record(d, "Customer", u(9), {"age": 7}))
run("update_dangling", lambda: C.sf_core_update_record(d, "Order", u(211), {"cust": u(9)}))
run("update_type", lambda: C.sf_core_update_record(d, "Order", u(211), {"total": "q"}))
run("after_valid", lambda: V.validate_sf_document(d).valid)
run("fresh_after_mutation", lambda: C.sf_core_field_map_is_fresh(d))
d["Fields_Customer"].append({"name": "extra", "type": "string", "field_uuid": u(500)})
run("fresh_after_schema_change", lambda: C.sf_core_field_map_is_fresh(d))
d["Fields_Customer"].pop()
d2 = fresh()
def tx():
    with C.sf_core_transaction(d2):
        d2["Fields_Customer"].append({"name": "extra", "type": "string", "field_uuid": u(500)})
        for r in d2["Values_Customer"]: r.append(None)
        C._sf_invalidate_cache(d2)
    return [C.sf_core_field_map_is_fresh(d2), "_bejson_txn_active" in d2, V.validate_sf_document(d2).valid]
run("transaction", tx)

# define_field / create_document errors
run("def_reserved", lambda: C.sf_core_define_field("_x", "string"))
run("def_recuuid", lambda: C.sf_core_define_field("record_uuid", "string"))
run("def_empty", lambda: C.sf_core_define_field("", "string"))
run("def_badtype", lambda: C.sf_core_define_field("a", "any"))
run("def_badver", lambda: C.sf_core_define_field("a", "string", format_version="104SF"))
run("def_baduuid", lambda: C.sf_core_define_field("a", "string", field_uuid="x"))
run("def_fk_nonstr", lambda: C.sf_core_define_field("a", "integer", fk_target_entity="E"))
run("def_fk_badact", lambda: C.sf_core_define_field("a", "string", fk_target_entity="E", fk_on_delete="zap"))
run("def_act_no_target", lambda: C.sf_core_define_field("a", "string", fk_on_delete="cascade"))
run("def_fk_default", lambda: C.sf_core_define_field("a", "string", field_uuid=u(1), fk_target_entity="E"))
run("create_one", lambda: C.sf_core_create_document({"A": [F("x", "string", 1)]}))
run("create_badname", lambda: C.sf_core_create_document({"A": [F("x", "string", 1)], "1B": [F("y", "string", 2)]}))
run("create_dupuuid", lambda: C.sf_core_create_document({"A": [F("x", "string", 1)], "B": [F("y", "string", 1)]}))
run("create_badfk", lambda: C.sf_core_create_document({"A": [F("x", "string", 1, fk_target_entity="Q")], "B": [F("y", "string", 2)]}))

# validator mutations
muts = {
    "creator": lambda x: x.update(Format_Creator="x"),
    "format": lambda x: x.update(Format="X"),
    "version": lambda x: x.update(Format_Version="105"),
    "rt_short": lambda x: x.update(Records_Type=["Customer"]),
    "rt_dup": lambda x: x.update(Records_Type=["Customer", "Customer"]),
    "rt_bad": lambda x: x.update(Records_Type=["Customer", "9x"]),
    "missing_key": lambda x: x.pop("Values_Pin"),
    "extra_key": lambda x: x.update(Bogus=1),
    "fields_empty": lambda x: x.update(Fields_Pin=[]),
    "field_not_obj": lambda x: x["Fields_Pin"].append(5),
    "field_underscore": lambda x: x["Fields_Pin"].append({"name": "_a", "type": "string", "field_uuid": u(600)}),
    "field_recuuid": lambda x: x["Fields_Pin"].append({"name": "record_uuid", "type": "string", "field_uuid": u(600)}),
    "field_dup": lambda x: x["Fields_Customer"].append({"name": "name", "type": "string", "field_uuid": u(600)}),
    "field_type": lambda x: x["Fields_Customer"].append({"name": "q", "type": "any", "field_uuid": u(600)}),
    "field_nouuid": lambda x: x["Fields_Customer"].append({"name": "q", "type": "string"}),
    "field_dupuuid": lambda x: x["Fields_Customer"].append({"name": "q", "type": "string", "field_uuid": u(1)}),
    "fk_unknown": lambda x: x["Fields_Pin"].append({"name": "q", "type": "string", "field_uuid": u(600), "fk_target_entity": "Zed", "fk_on_delete": "null"}),
    "fk_nonstring": lambda x: x["Fields_Pin"].append({"name": "q", "type": "integer", "field_uuid": u(600), "fk_target_entity": "Customer", "fk_on_delete": "null"}),
    "fk_badaction": lambda x: x["Fields_Pin"].append({"name": "q", "type": "string", "field_uuid": u(600), "fk_target_entity": "Customer"}),
    "fk_action_only": lambda x: x["Fields_Pin"].append({"name": "q", "type": "string", "field_uuid": u(600), "fk_on_delete": "null"}),
    "values_notlist": lambda x: x.update(Values_Pin="x"),
    "row_notlist": lambda x: x["Values_Pin"].append(5),
    "row_len": lambda x: x["Values_Pin"].append([u(700)]),
    "row_baduuid": lambda x: x["Values_Pin"].append(["zz", None]),
    "row_dupuuid": lambda x: x["Values_Pin"].append([u(241), None]),
    "cell_type": lambda x: x["Values_Customer"].append([u(701), 5, None]),
    "cell_bool": lambda x: x["Values_Customer"].append([u(701), "a", True]),
    "cell_float_int": lambda x: x["Values_Customer"].append([u(701), "a", 1.5]),
    "dangling": lambda x: x["Values_Pin"].append([u(702), u(777)]),
    "upper_uuid": lambda x: x["Values_Pin"].append([u(703).upper().replace("-4000-8000", "-4000-8000"), None]),
    "obj_cell_bad": lambda x: x["Values_Node"].append([u(704), None, [1]]),
    "number_ok_int": lambda x: x["Values_Order"].append([u(705), u(201), 3]),
}
vm = {}
for name, m in muts.items():
    x = fresh(); m(x)
    r = V.validate_sf_document(x, persisted=True)
    r2 = V.validate_sf_document(x, persisted=True, strict_fk=False)
    vm[name] = {"valid": r.valid, "errors": [[e.code, e.message] for e in r.errors], "nostrict": [[e.code, e.message] for e in r2.errors]}
res["validator"] = vm
x = fresh(); x["_bejson_field_map"] = {}
res["inmem_keys_nonpersisted"] = V.validate_sf_document(x).valid
res["inmem_keys_persisted"] = [e.code for e in V.validate_sf_document(x, persisted=True).errors]
res["nondict"] = [[e.code, e.message] for e in V.validate_sf_document([]).errors]
res["refint"] = [[e.code, e.message] for e in V.sf_validator_check_referential_integrity(
    (lambda y: (y["Values_Pin"].append([u(702), u(777)]), y)[1])(fresh()))]
vb = V.validate_bejson(fresh()); res["validate_bejson_dispatch"] = [vb.valid, vb.errors]
json.dump(res, open(os.path.join(out, "sf_expected.json"), "w"), indent=1, sort_keys=True, default=str)
print("wrote", len(res), "expected entries")
