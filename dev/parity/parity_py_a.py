# File Name:       parity_py_a.py
# Relative Path:   dev/parity/parity_py_a.py
# Description:     Python-oracle script for Java parity driver A (105 Core + 105 validator): validator dispatch on Format_Version, 105/105a strict integrity, document factories, field map, generic list helpers, atomic write/load. Runs against the Lib_PY/Core reference (never modified).
# VERSION:         2.0.0
# Release_Version: 320
# Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID:   c0b5b3f2-7a43-4d6e-9d55-1f4f1ac2d7e1
"""Parity oracle A (105). Usage: python3 parity_py_a.py <libdir> <outdir>
Writes <outdir>/a_inputs.json (corpus for Java) and <outdir>/a_expected.json (Python reference results).

How the 105 validator dispatches on Format_Version (what the old 104 oracle tripped over):
  VALID_VERSIONS = {105, 105a, 105SF}.  104 / 104a / 104db are rejected by check_mandatory_keys
  ("Invalid version: 104", E_INVALID_VERSION) before any structural check; the 104db validation (Record_Type_Parent
  discriminator, multi-type Records_Type) lives only in legacy_validator now.  105 / 105a share one path:
  custom headers -> records type (exactly 1) -> fields structure -> unique names -> field-map cache ->
  check_105_strict_integrity (+ values, offset aware) -> advisory uuid warnings.  105SF goes to the SF validator
  (SfValidator, not part of this worker).  bejson_core_create_104* no longer exist: factories are create_105 / create_105a."""
import sys, os, json, copy, re, logging
lib, out = sys.argv[1], sys.argv[2]
sys.path.insert(0, lib)
os.makedirs(out, exist_ok=True)
logging.disable(logging.CRITICAL)
import lib_bejson_Core_bejson_validator as V
import lib_bejson_Core_bejson_core as C

U = lambda n: "%08x-0000-4000-8000-%012x" % (n, n)      # fixed valid UUIDv4 strings
F = lambda *a: [{"name": n, "type": t, "field_uuid": U(0xF00 + i)} for i, (n, t) in enumerate(a)]
def R(i, *cells): return [U(0xA00 + i)] + list(cells)
base105 = {"Format": "BEJSON", "Format_Version": "105", "Format_Creator": "Elton Boehnen", "Records_Type": ["T"],
           "Fields": F(("id", "integer"), ("name", "string"), ("score", "number"), ("ok", "boolean")),
           "Values": [R(1, 1, "a", 1.5, True), R(2, 2, "b", 2, False), R(3, 3, None, None, None)]}
base105a = dict(base105, Format_Version="105a", Custom_Header="x")
def mod(d, **kw):
    d = copy.deepcopy(d); d.update(kw); return d
def drop(d, k):
    d = copy.deepcopy(d); d.pop(k); return d
base104 = {"Format": "BEJSON", "Format_Version": "104", "Format_Creator": "Elton Boehnen", "Records_Type": ["T"],
           "Fields": [{"name": "id", "type": "integer"}], "Values": [[1]]}
base104db = {"Format": "BEJSON", "Format_Version": "104db", "Format_Creator": "Elton Boehnen", "Records_Type": ["A", "B"],
             "Fields": [{"name": "Record_Type_Parent", "type": "string"}, {"name": "x", "type": "string", "Record_Type_Parent": "A"}],
             "Values": [["A", "hi"]]}
cases = {}
cases["ok105"] = base105; cases["ok105a"] = base105a
# 104-series documents are no longer valid versions
cases["v104"] = base104; cases["v104a"] = mod(base104, Format_Version="104a"); cases["v104db"] = base104db
cases["v105db"] = mod(base105, Format_Version="105db"); cases["v105_upper"] = mod(base105, Format_Version="105A")
cases["version_num"] = mod(base105, Format_Version=105); cases["version_list"] = mod(base105, Format_Version=[1])
cases["version_null"] = mod(base105, Format_Version=None); cases["version_empty"] = mod(base105, Format_Version="")
for k in ["Format", "Format_Version", "Format_Creator", "Records_Type", "Fields", "Values"]:
    cases["missing_" + k] = drop(base105, k)
cases["bad_format"] = mod(base105, Format="JSON"); cases["bad_creator"] = mod(base105, Format_Creator="Someone")
cases["rt_not_list"] = mod(base105, Records_Type="T"); cases["rt_two"] = mod(base105, Records_Type=["A", "B"])
cases["rt_zero_105a"] = mod(base105a, Records_Type=[]); cases["rt_dict"] = mod(base105, Records_Type={"a": 1})
cases["field_no_name"] = mod(base105, Fields=[{"type": "string", "field_uuid": U(1)}], Values=[])
cases["field_no_type"] = mod(base105, Fields=[{"name": "a", "field_uuid": U(1)}], Values=[])
cases["field_empty_name"] = mod(base105, Fields=[{"name": "", "type": "string", "field_uuid": U(1)}], Values=[])
cases["field_name_underscore"] = mod(base105, Fields=[{"name": "_x", "type": "string", "field_uuid": U(1)}], Values=[])
cases["field_name_record_uuid"] = mod(base105, Fields=[{"name": "record_uuid", "type": "string", "field_uuid": U(1)}], Values=[])
cases["field_name_int"] = mod(base105, Fields=[{"name": 5, "type": "string", "field_uuid": U(1)}], Values=[])
cases["field_bad_type"] = mod(base105, Fields=[{"name": "a", "type": "String", "field_uuid": U(1)}], Values=[])
cases["field_type_any"] = mod(base105, Fields=[{"name": "a", "type": "any", "field_uuid": U(1)}], Values=[])
cases["field_type_list"] = mod(base105, Fields=[{"name": "a", "type": ["string"], "field_uuid": U(1)}], Values=[])
cases["a105_array"] = mod(base105a, Fields=[{"name": "a", "type": "array", "field_uuid": U(1)}], Values=[])
cases["a105_object"] = mod(base105a, Fields=[{"name": "a", "type": "object", "field_uuid": U(1)}], Values=[])
cases["ok105_array_object"] = mod(base105, Fields=F(("a", "array"), ("b", "object")), Values=[R(1, [1], {"k": 1}), R(2, None, None)])
cases["dup_names"] = mod(base105, Fields=F(("a", "string"), ("a", "string")), Values=[R(1, "x", "y")])
cases["dup_field_uuid"] = mod(base105, Fields=[{"name": "a", "type": "string", "field_uuid": U(1)}, {"name": "b", "type": "string", "field_uuid": U(1)}], Values=[])
cases["field_uuid_missing"] = mod(base105, Fields=[{"name": "a", "type": "string"}], Values=[])
cases["field_uuid_empty"] = mod(base105, Fields=[{"name": "a", "type": "string", "field_uuid": ""}], Values=[])
cases["field_uuid_int"] = mod(base105, Fields=[{"name": "a", "type": "string", "field_uuid": 5}], Values=[])
cases["field_uuid_not_v4"] = mod(base105, Fields=[{"name": "a", "type": "string", "field_uuid": "abc"}], Values=[])
cases["field_uuid_upper"] = mod(base105, Fields=[{"name": "a", "type": "string", "field_uuid": U(1).upper()}], Values=[])
cases["one_field_missing_uuid"] = mod(base105, Fields=[{"name": "a", "type": "string", "field_uuid": U(1)}, {"name": "b", "type": "string"}], Values=[])
cases["row_short"] = mod(base105, Values=[R(1, 1, "a", 1.5)])
cases["row_long"] = mod(base105, Values=[R(1, 1, "a", 1.5, True, 9)])
cases["row_no_uuid"] = mod(base105, Values=[[1, "a", 1.5, True]])
cases["row_104_shape"] = mod(base105, Values=[[1, "a", 1.5, True, "x"]])
cases["row_empty"] = mod(base105, Values=[[]])
cases["row_not_list"] = mod(base105, Values=["x", {"a": 1}, 5, None])
cases["record_uuid_null"] = mod(base105, Values=[[None, 1, "a", 1.5, True]])
cases["record_uuid_empty"] = mod(base105, Values=[["", 1, "a", 1.5, True]])
cases["record_uuid_int"] = mod(base105, Values=[[7, 1, "a", 1.5, True]])
cases["record_uuid_dup"] = mod(base105, Values=[R(1, 1, "a", 1.5, True), R(1, 2, "b", 2.5, False)])
cases["record_uuid_not_v4"] = mod(base105, Values=[["rec-1", 1, "a", 1.5, True]])
cases["record_uuid_not_v4_multi"] = mod(base105, Values=[["rec-1", 1, "a", 1.5, True], ["rec-2", 2, "b", 1.5, True]])
cases["t_string"] = mod(base105, Values=[R(1, 1, 5, 1.5, True)])
cases["t_integer_str"] = mod(base105, Values=[R(1, "1", "a", 1.5, True)])
cases["t_integer_float"] = mod(base105, Values=[R(1, 1.5, "a", 1.5, True)])
cases["t_integer_bool"] = mod(base105, Values=[R(1, True, "a", 1.5, True)])
cases["t_number_bool"] = mod(base105, Values=[R(1, 1, "a", True, True)])
cases["t_number_str"] = mod(base105, Values=[R(1, 1, "a", "x", True)])
cases["t_boolean_int"] = mod(base105, Values=[R(1, 1, "a", 1.5, 1)])
cases["t_array"] = mod(base105, Fields=F(("a", "array")), Values=[R(1, "x")])
cases["t_object"] = mod(base105, Fields=F(("a", "object")), Values=[R(1, [1])])
cases["t_many"] = mod(base105, Values=[R(1, "x", 1, "s", 3), R(2, 1.5, 2, 3, "z")])
cases["t_findings_capped"] = mod(base105, Fields=F(("a", "integer")), Values=[R(i, "bad") for i in range(130)])
cases["rows_capped_length"] = mod(base105, Values=[[1]] * 120)
cases["custom_105"] = mod(base105, Extra="x")
cases["custom_105a_ok"] = mod(base105a, Extra="x", Another=[1])
cases["underscore_key"] = mod(base105a, _hidden=1)
cases["parent_hierarchy_ok"] = mod(base105, Parent_Hierarchy="../105a.mfdb.bejson")
cases["empty_values"] = mod(base105, Values=[])
cases["empty_fields_values"] = mod(base105, Fields=[], Values=[])
cases["empty_fields_rows"] = mod(base105, Fields=[], Values=[[U(1)]])
cases["fields_not_list"] = mod(base105, Fields="x")
cases["fields_entries_not_dict"] = mod(base105, Fields=["x"])
cases["values_not_list"] = mod(base105, Values="x")
cases["values_dict"] = mod(base105, Values={"a": 1})
cases["values_null"] = mod(base105, Values=None)
cases["unicode"] = mod(base105, Values=[R(1, 1, "é😀", 1.5, True)])
cases["numbers"] = mod(base105, Values=[R(1, 2 ** 70, "a", 1e300, True), R(2, -5, "b", -0.0, False)])
strings = {k: json.dumps(v) for k, v in cases.items()}
strings["str_with_cache"] = json.dumps(mod(base105, _bejson_field_map={"id": 0, "name": 1, "score": 2, "ok": 3}))
strings["str_nan"] = json.dumps(mod(base105, Values=[R(1, 1, "a", float("nan"), True)]))
strings["str_inf"] = json.dumps(mod(base105, Values=[R(1, 1, "a", float("inf"), True)]))
strings["str_invalid"] = "{"; strings["str_list"] = "[1,2]"; strings["str_num"] = "5"; strings["str_empty"] = ""
strings["str_null"] = "null"; strings["str_str"] = '"Format"'
dicts = dict(cases)
dicts["dict_cache_ok"] = mod(base105, _bejson_field_map={"id": 0, "name": 1, "score": 2, "ok": 3})
dicts["dict_cache_stale"] = mod(base105, _bejson_field_map={"id": 1, "name": 0, "score": 2, "ok": 3})
dicts["dict_cache_short"] = mod(base105, _bejson_field_map={"id": 0})
dicts["dict_cache_notdict"] = mod(base105, _bejson_field_map=[1])
dicts["dict_cache_by_name_ok"] = mod(base105, _bejson_field_map={"by_name": {"id": 0, "name": 1, "score": 2, "ok": 3}})
dicts["dict_cache_by_name_bad"] = mod(base105, _bejson_field_map={"by_name": {"id": 0}})
dicts["dict_nesting_cache"] = mod(base105a, _nesting_field_map={})
dicts["dict_txn_keys"] = mod(base105a, _bejson_txn_active=True, _bejson_txn_dirty=False, _bejson_field_map_fp=[1])
dicts["dict_other_underscore"] = mod(base105a, _other=1)
dicts["dict_105_underscore_known"] = mod(base105, _bejson_txn_active=False)

def res(r): return {"valid": r.valid, "errors": r.errors, "warnings": r.warnings}
exp = {"string": {}, "dict": {}, "report": {}, "validate_string": {}}
for k, s in strings.items(): exp["string"][k] = res(V.validate_bejson(s))
for k, d in dicts.items(): exp["dict"][k] = res(V.validate_bejson(copy.deepcopy(d)))
exp["report"]["ok"] = V.bejson_validator_get_report(strings["ok105"])
exp["report"]["bad"] = V.bejson_validator_get_report(strings["row_short"])
exp["report"]["warn"] = V.bejson_validator_get_report(strings["record_uuid_not_v4"])
exp["report"]["v104"] = V.bejson_validator_get_report(strings["v104"])
for k in ["ok105", "row_short", "str_invalid", "v104"]:
    try: exp["validate_string"][k] = V.bejson_validator_validate_string(strings[k])
    except V.BEJSONValidationError as e: exp["validate_string"][k] = ["EXC", e.code, str(e)]

# ---- low-level validator functions (direct)
def val_calls():
    r = {}
    r["type_problem"] = {}
    vals = [None, True, False, 0, 1, -1, 1.5, float("nan"), float("inf"), "", "x", [], [1], {}, {"a": 1}, 2 ** 70]
    for t in ["string", "integer", "number", "boolean", "array", "object", "any", "String", None, "date"]:
        r["type_problem"][str(t)] = [V._bejson_validator_type_problem(v, t) for v in vals]
    r["row_col"] = [V.bejson_validator_row_col(v, 3) for v in ["105", "105a", "104", "105SF", "", None]]
    r["strict_ok"] = V.bejson_validator_check_105_strict_integrity(copy.deepcopy(base105))
    r["strict_bad"] = V.bejson_validator_check_105_strict_integrity(copy.deepcopy(cases["record_uuid_dup"]))
    r["strict_nofields"] = V.bejson_validator_check_105_strict_integrity({"Fields": [], "Values": []})
    r["strict_nouuid"] = V.bejson_validator_check_105_strict_integrity(copy.deepcopy(cases["field_uuid_missing"]))
    r["values_105"] = V.bejson_validator_check_105_values(copy.deepcopy(cases["t_many"]))
    r["values_105_capped"] = V.bejson_validator_check_105_values(copy.deepcopy(cases["t_findings_capped"]))
    r["uuid_format"] = V.bejson_validator_check_105_uuid_format(copy.deepcopy(cases["record_uuid_not_v4_multi"]))
    r["uuid_format_fields"] = V.bejson_validator_check_105_uuid_format(copy.deepcopy(cases["field_uuid_not_v4"]))
    r["uuid_format_trailing_nl"] = V.bejson_validator_check_105_uuid_format({"Fields": [{"name": "a", "field_uuid": U(1) + "\n"}], "Values": [[U(2) + "\n"]]})
    return r
exp["val_calls"] = val_calls()

# ---- core ops (fresh doc each); UUIDs generated by the library are normalised to U1, U2 ... by first appearance
UUID_RE = re.compile(r"^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$")
def norm(o, m, keep=()):
    if isinstance(o, dict): return {k: norm(v, m, keep) for k, v in o.items()}
    if isinstance(o, (list, tuple)): return [norm(v, m, keep) for v in o]
    if isinstance(o, str) and UUID_RE.match(o) and o not in keep:
        return m.setdefault(o, "<U%d>" % (len(m) + 1))
    return o
def nocache(d): return {k: v for k, v in d.items() if k != "_bejson_field_map"}
def core_ops():
    r = {}; m = {}
    fl = [{"name": "id", "type": "integer"}, {"name": "name", "type": "string"}]
    d = C.bejson_core_create_105("T", fl, [[1, "a"], [2, "b"]])
    r["create105"] = norm(copy.deepcopy(nocache(d)), m)
    r["create105_cache_keys"] = sorted(d["_bejson_field_map"].keys())
    r["create105_nocache_cls"] = type(d["_bejson_field_map"]).__name__
    r["create105_input_untouched"] = copy.deepcopy(fl)
    r["create105_row_with_uuid"] = norm(nocache(C.bejson_core_create_105("T", fl, [[U(5), 1, "a"], [1, "b"], [1]])), m)
    r["create105_row_fixed"] = norm(nocache(C.bejson_core_create_105("T", F(("a", "string")), [[U(5), "x"]])), m, keep=(U(5),))
    r["create105_none_values"] = norm(nocache(C.bejson_core_create_105("T", fl, None)), m)
    r["create105_fixed_uuid_kept"] = C.bejson_core_create_105("T", F(("a", "string")), [])["Fields"]
    r["create105_empty_uuid_replaced"] = norm(nocache(C.bejson_core_create_105("T", [{"name": "a", "type": "string", "field_uuid": ""}], [])), m)
    r["create105a"] = norm(nocache(C.bejson_core_create_105a("T", fl, [[1, "a"]], Custom_Key="v", Other=2)), m)
    r["create105a_override"] = norm(nocache(C.bejson_core_create_105a("T", fl, [], Format_Version="X", Records_Type=["Q"], Fields=[])), m)
    fm = C.bejson_core_get_field_map(d); r["field_map"] = dict(fm); r["field_map_type"] = type(fm).__name__
    r["field_index"] = [C.bejson_core_get_field_index(d, "id"), C.bejson_core_get_field_index(d, "name"), C.bejson_core_get_field_index(d, "zzz")]
    r["abs_col"] = [C.bejson_core_abs_col(d, 0), C.bejson_core_abs_col(d, 3), C.bejson_core_abs_col({"Format_Version": "104"}, 3),
                    C.bejson_core_abs_col({"Format_Version": "105a"}, 0), C.bejson_core_abs_col({}, 2)]
    try: r["index_or_throw_ok"] = C.bejson_core_get_field_index_or_throw(d, "name")
    except Exception as e: r["index_or_throw_ok"] = ["EXC", type(e).__name__]
    try: C.bejson_core_get_field_index_or_throw(d, "zz"); r["index_or_throw_bad"] = "NO ERROR"
    except C.BEJSONCoreError as e: r["index_or_throw_bad"] = ["EXC", e.code, str(e)]
    # 104-style (self-validating) map on a non-105 document
    d104 = {"Format_Version": "104", "Fields": [{"name": "a", "type": "string"}, {"name": "b", "type": "string"}, {"name": "c", "type": "string"}], "Values": []}
    r["m104"] = dict(C.bejson_core_get_field_map(d104)); r["m104_type"] = type(d104["_bejson_field_map"]).__name__
    r["m104_fresh"] = C.bejson_core_field_map_is_fresh(d104)
    d104["Fields"].append({"name": "d", "type": "string"})
    r["m104_fresh_after_append"] = C.bejson_core_field_map_is_fresh(d104)
    r["m104_after_append"] = dict(C.bejson_core_get_field_map(d104))
    d104["_bejson_field_map"] = {"a": 0, "b": 1, "c": 2, "d": 3}
    r["m104_forged_fresh"] = C.bejson_core_field_map_is_fresh(d104)
    r["m104_forged_rebuilt"] = dict(C.bejson_core_get_field_map(d104)); r["m104_forged_type"] = type(d104["_bejson_field_map"]).__name__
    r["m104_empty"] = [C.bejson_core_get_field_map({"Fields": []}), C.bejson_core_get_field_map({}), C.bejson_core_get_field_map({"Fields": "x"})]
    de = {"Fields": [], "_bejson_field_map": C.bejson_core_get_field_map(d104)}
    C.bejson_core_get_field_map(de); r["m104_empty_pops_cache"] = "_bejson_field_map" not in de
    r["m104_str_fields"] = dict(C.bejson_core_get_field_map({"Fields": ["p", "q", {"x": 1}, {"name": "z"}]}))
    # forged / stale 105 caches self-heal
    d2 = copy.deepcopy(d); d2["_bejson_field_map"] = {"by_name": {"id": 99}, "fingerprint": 1}
    r["forged105"] = dict(C.bejson_core_get_field_map(d2)); r["forged105_cls"] = type(d2["_bejson_field_map"]).__name__
    d3 = C.bejson_core_create_105("T", F(("a", "string"), ("b", "string"), ("c", "string")), [])
    d3["Fields"].append({"name": "d", "type": "string", "field_uuid": U(77)})
    r["stale105_after_append"] = dict(C.bejson_core_get_field_map(d3))
    r["add_ok"] = C.bejson_core_add_record(d, [3, "c"]) ; r["add_bad"] = C.bejson_core_add_record(d, [3])
    try: C.bejson_core_add_record(d, [U(9), 4, "x"]); r["add_with_uuid"] = "NO ERROR"
    except TypeError as e: r["add_with_uuid"] = ["TypeError"]
    try: C.bejson_core_add_record(d, [True, 4, "x"]); r["add_len_plus1_nonstr"] = "NO ERROR"
    except Exception as e: r["add_len_plus1_nonstr"] = ["EXC", type(e).__name__]
    r["add_len_plus1_empty_str"] = C.bejson_core_add_record(d, ["", 4, "x"])
    for k, doc in [("add_104", {"Format_Version": "104", "Fields": [], "Values": []}), ("add_nover", {"Fields": []})]:
        try: C.bejson_core_add_record(doc, []); r[k] = "NO ERROR"
        except C.BEJSONCoreError as e: r[k] = ["EXC", e.code, str(e)]
    r["count"] = C.bejson_core_get_record_count(d)
    r["after_adds"] = norm(copy.deepcopy(d["Values"]), m)
    r["update_ok"] = C.bejson_core_update_field(d, 0, "name", "A"); r["update_nofield"] = C.bejson_core_update_field(d, 0, "zz", 1); r["update_badrow"] = C.bejson_core_update_field(d, 9, "name", 1)
    r["update_negrow"] = C.bejson_core_update_field(d, -1, "name", 1)
    r["update_uuid_col"] = [C.bejson_core_get_field_index(d, "id")]
    r["after_update"] = norm(copy.deepcopy(d["Values"]), m)
    r["filter"] = norm(C.bejson_core_filter_rows(d, "name", "b"), m); r["filter_nofield"] = C.bejson_core_filter_rows(d, "q", 1)
    dd = C.bejson_core_create_105("T", F(("v", "integer")), [[1], [True], [1.0], [2]])
    r["filter_pyeq"] = norm(C.bejson_core_filter_rows(dd, "v", 1), m)
    r["remove_ok"] = C.bejson_core_remove_record(d, 0); r["remove_bad"] = C.bejson_core_remove_record(d, 10); r["remove_neg"] = C.bejson_core_remove_record(d, -1)
    ds = C.bejson_core_create_105("T", F(("n", "string"), ("k", "integer")), [["b", 2], [None, 1], ["a", 2], ["c", 1]])
    C.bejson_core_sort_by_field(ds, "k"); r["sort_k"] = norm(copy.deepcopy(ds["Values"]), m)
    C.bejson_core_sort_by_field(ds, "k", reverse=True); r["sort_k_rev"] = norm(copy.deepcopy(ds["Values"]), m)
    C.bejson_core_sort_by_field(ds, "n"); r["sort_n"] = norm(copy.deepcopy(ds["Values"]), m)
    C.bejson_core_sort_by_field(ds, "nope")
    r["is_valid"] = [C.bejson_core_is_valid(base105), C.bejson_core_is_valid({"Format": 1})]
    r["version"] = [C.bejson_core_get_version(base105a), C.bejson_core_get_version({})]
    r["stats"] = C.bejson_core_get_stats(base105)
    r["serialize"] = C.bejson_core_serialize({"a": 1, "_b": 2, "*c": 3, "d_": 4, "Fields": [], "_bejson_field_map": {}})
    r["strip_cache"] = [C.bejson_core_strip_persisted_cache({"a": 1, "_bejson_field_map": {"x": 1}, "_bejson_field_map_fp": 2}), C.bejson_core_strip_persisted_cache([1]), C.bejson_core_strip_persisted_cache(5)]
    r["coerce"] = [C.bejson_core_coerce_value(v, t) for v, t in [(None, "integer"), (1, "integer"), ("x", "string"), (1.5, "number"), (True, "boolean"), ([1], "array"), ({"a": 1}, "object"), ("x", "weird")]]
    for k, (v, t) in {"coerce_bool_int": (True, "integer"), "coerce_str_num": ("1", "number"), "coerce_bool_num": (False, "number"),
                      "coerce_nan": (float("nan"), "number"), "coerce_inf": (float("-inf"), "number"), "coerce_float_int": (1.0, "integer"),
                      "coerce_int_str": (1, "string"), "coerce_list_obj": ([1], "object"), "coerce_dict_arr": ({}, "array"), "coerce_int_bool": (1, "boolean")}.items():
        try: C.bejson_core_coerce_value(v, t); r[k] = "NO ERROR"
        except C.BEJSONCoreError as e: r[k] = ["EXC", e.code, str(e)]
    return r
exp["core"] = core_ops()
# ---- file ops
import tempfile
td = tempfile.mkdtemp()
p = os.path.join(td, "sub", "x.bejson")
doc = copy.deepcopy(base105); doc["Values"].append(R(4, 4, "é😀\u007f", 0.1, True)); C.bejson_core_get_field_map(doc); doc["_other"] = 5; doc["*star"] = 1
exp["atomic_write_ok"] = C.bejson_core_atomic_write(p, doc)
exp["atomic_write_bytes"] = open(p, "rb").read().decode("utf-8")
exp["atomic_write_listing"] = sorted(os.listdir(os.path.dirname(p)))
bad = {"a": {1, 2}}
exp["atomic_write_unserializable"] = C.bejson_core_atomic_write(os.path.join(td, "y.bejson"), bad)
exp["atomic_write_leftovers"] = sorted(os.listdir(td))
w = os.path.join(td, "cache.bejson"); open(w, "w").write(json.dumps(mod(base105, _bejson_field_map={"id": 0}, _bejson_field_map_fp=[1])))
ld = C.bejson_core_load_file(w); exp["load_strips_cache"] = ["_bejson_field_map" not in ld, "_bejson_field_map_fp" not in ld]
exp["load_warms"] = [type(ld.get("_bejson_field_map")).__name__, sorted(ld.get("_bejson_field_map", {}).keys())]
w104 = os.path.join(td, "v104.bejson"); open(w104, "w").write(json.dumps(base104))
exp["load_104_not_warmed"] = "_bejson_field_map" not in C.bejson_core_load_file(w104)
exp["load_missing"] = C.bejson_core_load_file(os.path.join(td, "nope.json"))
open(os.path.join(td, "bad.json"), "w").write("{")
exp["load_bad"] = C.bejson_core_load_file(os.path.join(td, "bad.json"))
exp["load_empty_path"] = C.bejson_core_load_file("")
exp["load_string"] = [C.bejson_core_load_string('{"a":1}'), C.bejson_core_load_string("{"), C.bejson_core_load_string(json.dumps(base105))["Format_Version"]]
ls = C.bejson_core_load_string(json.dumps(mod(base105, _bejson_field_map={"x": 1})))
exp["load_string_warm"] = sorted(ls["_bejson_field_map"].keys())
exp["validate_file_ok"] = V.validate_bejson(p, is_file=True).valid
exp["validate_file_cache_persisted"] = res(V.validate_bejson(w, is_file=True))
exp["validate_file_missing"] = res(V.validate_bejson(os.path.join(td, "none.json"), is_file=True))
exp["validate_file_roundtrip_errors"] = V.validate_bejson(p, is_file=True).errors
# simple dir lock
lk = os.path.join(td, "lockme")
exp["simple_lock"] = [C.bejson_core_acquire_lock(lk, 1), C.bejson_core_acquire_lock(lk, 0), os.path.isdir(lk + ".lock")]
C.bejson_core_release_lock(lk); C.bejson_core_release_lock(lk)
exp["simple_lock_released"] = not os.path.exists(lk + ".lock")
json.dump({"strings": strings, "dicts": dicts}, open(os.path.join(out, "a_inputs.json"), "w"))
json.dump(exp, open(os.path.join(out, "a_expected.json"), "w"), sort_keys=True)
print("oracle A:", len(strings), "string cases,", len(dicts), "dict cases")
