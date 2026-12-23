/*
 * File Name:       UuidNorm.java
 * Relative Path:   src/test/java/com/boehnenelton/bejson/core105/UuidNorm.java
 * Description:     Test helper: replaces library-generated UUIDv4 strings by stable placeholders (&lt;U1&gt;, &lt;U2&gt; ... by first appearance) so random identifiers can be compared against the Python oracle; mirrors the norm() helper of the oracle scripts.
 * VERSION:         1.0.0
 * Release_Version: 320
 * Author:          Elton Boehnen · boehnenelton2024@gmail.com · boehnenelton2024.pages.dev · github.com/boehnenelton
 * RELATIONAL_ID:   163556fd-76b9-4f50-a40e-b23dab4e4729
 */
package com.boehnenelton.bejson.core105;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class UuidNorm {
    private static final Pattern UUID_RE = Pattern.compile("^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$");

    private final Map<String, String> seen = new LinkedHashMap<String, String>();
    private final Set<String> keep;

    UuidNorm(Set<String> keep) { this.keep = keep; }

    UuidNorm() { this(java.util.Collections.<String>emptySet()); }

    Object apply(Object o) {
        if (o instanceof Map) {
            Map<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) o).entrySet()) out.put(String.valueOf(e.getKey()), apply(e.getValue()));
            return out;
        }
        if (o instanceof List) {
            List<Object> out = new ArrayList<Object>();
            for (Object v : (List<?>) o) out.add(apply(v));
            return out;
        }
        if (o instanceof String) {
            String s = (String) o;
            if (UUID_RE.matcher(s).matches() && !keep.contains(s)) {
                String p = seen.get(s);
                if (p == null) { p = "<U" + (seen.size() + 1) + ">"; seen.put(s, p); }
                return p;
            }
        }
        return o;
    }

    /** Placeholder text for one concrete value (null when it is not a normalised UUID). */
    Object of(Object o) { return apply(o); }
}
