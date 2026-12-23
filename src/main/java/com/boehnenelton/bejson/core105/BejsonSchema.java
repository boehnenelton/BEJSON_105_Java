/*
 * File Name:       BejsonSchema.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/BejsonSchema.java
 * Description:     Port of lib_bejson_Core_bejson_schema.py 2.4.0: schema constants (generated from the Python module's
 *                  values) plus extract / validateAgainst / validateAgainstDetailed / getFieldMap / inferFromData.
 * VERSION:         2.4.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   93c3c556-1a28-42bc-a9e2-44391b5b7fe1
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class BejsonSchema {
    private BejsonSchema() { }

    public static final String VERSION = "2.4.0";

    public static final List<Object> SCHEMA_LIST_MANAGER_v100 = Json.asList(Json.loads("[{\"name\": \"id\", \"type\": \"string\"}, {\"name\": \"parent_id\", \"type\": \"string\"}, {\"name\": \"title\", \"type\": \"string\"}, {\"name\": \"description\", \"type\": \"string\"}]"));
    public static final List<Object> SCHEMA_MFDB_ENTITY_v5 = Json.asList(Json.loads("[{\"name\": \"version\", \"type\": \"string\"}, {\"name\": \"file_path\", \"type\": \"string\"}, {\"name\": \"file_name\", \"type\": \"string\"}, {\"name\": \"content\", \"type\": \"string\"}, {\"name\": \"is_binary\", \"type\": \"boolean\"}, {\"name\": \"is_base64\", \"type\": \"boolean\"}]"));
    public static final List<Object> SCHEMA_MFDB_MANIFEST_v5 = Json.asList(Json.loads("[{\"name\": \"entity_name\", \"type\": \"string\"}, {\"name\": \"file_path\", \"type\": \"string\"}, {\"name\": \"description\", \"type\": \"string\"}, {\"name\": \"record_count\", \"type\": \"integer\"}, {\"name\": \"schema_version\", \"type\": \"string\"}, {\"name\": \"primary_key\", \"type\": \"string\"}, {\"name\": \"changelog\", \"type\": \"string\"}, {\"name\": \"chunked_at\", \"type\": \"string\"}, {\"name\": \"tags\", \"type\": \"string\"}]"));
    public static final Map<String, Object> SCHEMA_MODEL_REGISTRY_GEMINI = Json.asMap(Json.loads("{\"Format\": \"BEJSON\", \"Format_Version\": \"105a\", \"Format_Creator\": \"Elton Boehnen\", \"Records_Type\": [\"AI_Model\"], \"Fields\": [{\"name\": \"display_name\", \"type\": \"string\"}, {\"name\": \"model_id\", \"type\": \"string\"}, {\"name\": \"currently_active\", \"type\": \"boolean\"}, {\"name\": \"thinking_enabled\", \"type\": \"boolean\"}, {\"name\": \"google_search_enabled\", \"type\": \"boolean\"}], \"Values\": [[\"Gemini 4 Argon\", \"gemini-4-argon\", false, true, true], [\"Gemini 3.8 Flash\", \"gemini-3.8-flash\", false, true, true], [\"Gemini 3.7 Flash\", \"gemini-3.7-flash\", false, true, true], [\"Gemini 3.6 Flash\", \"gemini-3.6-flash\", true, true, true], [\"Gemini 3.5 Flash\", \"gemini-3.5-flash\", false, true, true], [\"Gemini 3.5 Flash Lite\", \"gemini-3.5-flash-lite\", false, true, true], [\"Gemini 3.1 Flash Lite\", \"gemini-3.1-flash-lite\", false, true, false], [\"Gemini 3.1 Flash Lite Preview\", \"gemini-3.1-flash-lite-preview\", false, true, false], [\"Gemini Flash-Lite Latest\", \"gemini-flash-lite-latest\", false, true, false], [\"Gemini 3.1 Pro (Preview)\", \"gemini-3.1-pro-preview\", false, true, true], [\"Gemini 2.5 Flash-Lite\", \"gemini-2.5-flash-lite\", false, false, false], [\"Gemini 2.5 Flash\", \"gemini-2.5-flash\", false, false, false]]}"));
    public static final List<Object> SCHEMA_PROJECT_v140 = Json.asList(Json.loads("[{\"name\": \"record_type_parent\", \"type\": \"string\"}, {\"name\": \"project_id\", \"type\": \"string\"}, {\"name\": \"project_name\", \"type\": \"string\"}, {\"name\": \"project_path\", \"type\": \"string\"}, {\"name\": \"version\", \"type\": \"string\"}, {\"name\": \"created_at\", \"type\": \"string\"}, {\"name\": \"project_type\", \"type\": \"string\"}, {\"name\": \"is_active\", \"type\": \"boolean\"}, {\"name\": \"is_visible\", \"type\": \"boolean\"}, {\"name\": \"is_missing\", \"type\": \"boolean\"}, {\"name\": \"description\", \"type\": \"string\"}, {\"name\": \"tags\", \"type\": \"string\"}, {\"name\": \"primary_agent\", \"type\": \"string\"}, {\"name\": \"last_sync\", \"type\": \"string\"}, {\"name\": \"file_count\", \"type\": \"integer\"}, {\"name\": \"total_size_kb\", \"type\": \"number\"}, {\"name\": \"git_enabled\", \"type\": \"boolean\"}, {\"name\": \"priority\", \"type\": \"integer\"}, {\"name\": \"category\", \"type\": \"string\"}, {\"name\": \"internal_notes\", \"type\": \"string\"}, {\"name\": \"is_archived\", \"type\": \"boolean\"}, {\"name\": \"is_reset_protected\", \"type\": \"boolean\"}]"));

    /** Structure of doc with Values emptied. Deep copy: never aliases doc's Fields/Records_Type. */
    public static Map<String, Object> extract(Map<String, Object> doc) {
        Map<String, Object> schema = Json.asMap(Json.deepCopy(doc));
        schema.put("Values", new ArrayList<Object>());
        return schema;
    }

    /** True when the document's Fields match schemaFields in count, names and types (order-sensitive). */
    public static boolean validateAgainst(Map<String, Object> doc, List<Object> schemaFields) {
        List<Object> docFields = doc.containsKey("Fields") ? Json.asList(doc.get("Fields")) : new ArrayList<Object>();
        if (docFields == null || docFields.size() != schemaFields.size()) return false;
        for (int i = 0; i < docFields.size(); i++) {
            Map<String, Object> df = Json.asMap(docFields.get(i));
            Map<String, Object> sf = Json.asMap(schemaFields.get(i));
            if (!Json.pyEquals(df.get("name"), sf.get("name")) || !Json.pyEquals(df.get("type"), sf.get("type"))) return false;
        }
        return true;
    }

    private static List<Object> fieldsOrEmpty(Map<String, Object> d) {
        Object f = d.get("Fields");
        if (!Json.truthy(f)) return new ArrayList<Object>();
        return Json.asList(f);
    }

    /** Validates doc against a schema DOCUMENT; returns {valid, errors}. */
    public static Map<String, Object> validateAgainstDetailed(Map<String, Object> doc, Map<String, Object> schema) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        List<Object> errors = new ArrayList<Object>();
        boolean valid = true;
        if (!Json.pyEquals(doc.get("Format_Version"), schema.get("Format_Version"))) {
            valid = false;
            errors.add("Version mismatch: Document is " + Json.pyStr(doc.get("Format_Version")) + ", Schema is "
                    + Json.pyStr(schema.get("Format_Version")));
        }
        if (!Json.pyEquals(doc.get("Records_Type"), schema.get("Records_Type"))) {
            valid = false;
            errors.add("Records_Type mismatch: Document types do not match schema types.");
        }
        List<Object> df = fieldsOrEmpty(doc);
        List<Object> sf = fieldsOrEmpty(schema);
        if (df.size() != sf.size()) {
            valid = false;
            errors.add("Field count mismatch: Document has " + df.size() + ", Schema has " + sf.size());
        } else {
            for (int i = 0; i < df.size(); i++) {
                Map<String, Object> d = Json.asMap(df.get(i));
                Map<String, Object> s = Json.asMap(sf.get(i));
                if (!Json.pyEquals(d.get("name"), s.get("name"))) {
                    valid = false;
                    errors.add("Field name mismatch at index " + i + ": expected '" + Json.pyStr(s.get("name"))
                            + "', found '" + Json.pyStr(d.get("name")) + "'");
                }
                if (!Json.pyEquals(d.get("type"), s.get("type"))) {
                    valid = false;
                    errors.add("Field type mismatch for '" + Json.pyStr(s.get("name")) + "': expected '"
                            + Json.pyStr(s.get("type")) + "', found '" + Json.pyStr(d.get("type")) + "'");
                }
                if (!Json.pyEquals(d.get("Record_Type_Parent"), s.get("Record_Type_Parent"))) {
                    valid = false;
                    errors.add("Record_Type_Parent mismatch for '" + Json.pyStr(s.get("name")) + "': expected '"
                            + Json.pyStr(s.get("Record_Type_Parent")) + "', found '" + Json.pyStr(d.get("Record_Type_Parent")) + "'");
                }
            }
        }
        result.put("valid", Boolean.valueOf(valid));
        result.put("errors", errors);
        return result;
    }

    /** Field name -> full field definition. */
    public static Map<String, Map<String, Object>> getFieldMap(Map<String, Object> schema) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<String, Map<String, Object>>();
        for (Object f : fieldsOrEmpty(schema)) {
            Map<String, Object> m = Json.asMap(f);
            if (!m.containsKey("name")) throw new IllegalStateException("KeyError: 'name'");
            out.put(Json.pyStr(m.get("name")), m);
        }
        return out;
    }

    /** Builds an empty schema document from scratch. */
    public static Map<String, Object> inferFromData(List<String> recordsType, List<Object> fields, String version) {
        Map<String, Object> d = new LinkedHashMap<String, Object>();
        d.put("Format", "BEJSON");
        d.put("Format_Version", version);
        d.put("Format_Creator", "Elton Boehnen");
        d.put("Records_Type", new ArrayList<Object>(recordsType));
        d.put("Fields", Json.deepCopy(fields));
        d.put("Values", new ArrayList<Object>());
        return d;
    }

    public static Map<String, Object> inferFromData(String recordsType, List<Object> fields, String version) {
        List<String> rt = new ArrayList<String>();
        rt.add(recordsType);
        return inferFromData(rt, fields, version);
    }

    public static Map<String, Object> inferFromData(String recordsType, List<Object> fields) {
        return inferFromData(recordsType, fields, "105a");
    }
}
