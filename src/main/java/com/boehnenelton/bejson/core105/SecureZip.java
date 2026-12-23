/*
 * File Name:       SecureZip.java
 * Relative Path:   src/main/java/com/boehnenelton/bejson/core105/SecureZip.java
 * Description:     Port of lib_bejson_Core_bejson_secure_zip.py 1.0.0: zip-slip safe archive entry validator; extraction
 *                  delegates to BejsonPathGuard.safeExtractZip (bounded, symlink-aware).
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   4000039a-e9bc-4cb1-a727-073ade3e6631
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public final class SecureZip {
    private SecureZip() { }

    public static final String VERSION = "1.0.0";

    /** Validates entry names against targetDir; throws IllegalArgumentException ([E_ZIP_SLIP]) on any unsafe entry. */
    public static boolean validate(List<String> names, String targetDir) {
        for (String name : names) {
            boolean bad = name == null || name.isEmpty() || name.indexOf('\0') >= 0 || name.startsWith("/")
                    || name.startsWith("\\")
                    || (name.length() > 1 && name.charAt(1) == ':' && Character.isLetter(name.charAt(0)));
            if (bad) throw new IllegalArgumentException("[E_ZIP_SLIP] Unsafe archive entry: " + Json.pyRepr(name));
            if (!BejsonPathGuard.isWithinRoot(name, targetDir)) {
                throw new IllegalArgumentException("[E_ZIP_SLIP] Archive entry escapes target directory: " + Json.pyRepr(name));
            }
        }
        return true;
    }

    public static boolean validate(ZipFile zip, String targetDir) {
        List<String> names = new ArrayList<String>();
        Enumeration<? extends ZipEntry> en = zip.entries();
        while (en.hasMoreElements()) names.add(en.nextElement().getName());
        return validate(names, targetDir);
    }

    public static void safeExtractZip(ZipFile zf, String destDir) { BejsonPathGuard.safeExtractZip(zf, destDir); }
}
