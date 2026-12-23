# File Name: dev/parity/smoke_mfdb_py.py
# Description: Python-oracle half of the MFDB 1.40 interop smoke: validates the Java-built DB (strict FK), keeps mutating it
#              (valid add, FK rejection, cascade delete) and re-validates.
# VERSION: 1.0.0
# Author: Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
# RELATIONAL_ID: 5b1c7d02-6f0e-4a63-9d0e-0c6f2a8e41b7
import json, os, sys
sys.path.insert(0, sys.argv[1])
import lib_bejson_Core_mfdb_core as mc
import lib_bejson_Core_mfdb_validator as mv

out = sys.argv[2]
manifest = os.path.join(out, "db", "105a.mfdb.bejson")
meta = json.load(open(os.path.join(out, "smoke_meta.json")))
cu = meta["customer_uuid"]
fails = 0
def check(ok, what):
    global fails
    print(("ok   " if ok else "FAIL ") + what)
    fails += 0 if ok else 1

r = mv.validate_mfdb_database(manifest, strict_fk=True)
check(r.valid, "java-built db valid (strict) %s" % r.errors)
mc.mfdb_core_add_entity_record_105(manifest, "orders", [cu, 7.0])
try:
    mc.mfdb_core_add_entity_record_105(manifest, "orders", ["bogus", 1.0]); check(False, "dangling fk rejected")
except mc.MFDBCoreError as e:
    check(e.code == 39, "dangling fk rejected (39)")
mc.mfdb_core_delete_entity_record_105(manifest, "customers", cu)
orders = json.load(open(os.path.join(out, "db", "data", "orders.bejson")))
check(orders["Values"] == [], "cascade removed orders")
r = mv.validate_mfdb_database(manifest, strict_fk=True)
check(r.valid, "post-cascade valid %s" % r.errors)
sys.exit(1 if fails else 0)
