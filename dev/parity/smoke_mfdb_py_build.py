# File Name: dev/parity/smoke_mfdb_py_build.py
# Description: Builds an MFDB 1.40 DB with the Python oracle (customers/orders, FK cascade) for the Java reader smoke.
# VERSION: 1.0.0
# Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID: 0d4e9b1a-3c57-4f88-8a21-7e5b6c0d9f13
import json, os, sys
sys.path.insert(0, sys.argv[1])
import lib_bejson_Core_mfdb_core as mc
out = sys.argv[2]
ents = [
  {"name": "customers", "fields": [{"name": "name", "type": "string"}]},
  {"name": "orders", "fields": [{"name": "customer_id", "type": "string", "fk_target_entity": "customers", "fk_on_delete": "cascade"},
                                {"name": "total", "type": "number"}]},
]
m = mc.mfdb_core_create_database(os.path.join(out, "db2"), "smoke2", ents)
mc.mfdb_core_enable_ref_integrity(m)
d = mc.mfdb_core_add_entity_record_105(m, "customers", ["Bob"])
cu = d["Values"][-1][0]
mc.mfdb_core_add_entity_record_105(m, "orders", [cu, 3.0])
json.dump({"customer_uuid": cu}, open(os.path.join(out, "smoke_meta2.json"), "w"))
