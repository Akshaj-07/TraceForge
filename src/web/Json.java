package web;

import java.util.*;

final class Json {
    static String encode(Object value) {
        if (value == null || value instanceof Number || value instanceof Boolean) return String.valueOf(value);
        if (value instanceof Map<?, ?> map) {
            StringJoiner fields = new StringJoiner(",", "{", "}");
            map.forEach((k,v) -> fields.add(encode(k.toString()) + ":" + encode(v)));
            return fields.toString();
        }
        if (value instanceof Iterable<?> items) {
            StringJoiner list = new StringJoiner(",", "[", "]");
            for (Object item : items) list.add(encode(item));
            return list.toString();
        }
        StringBuilder out = new StringBuilder("\"");
        for (char c : value.toString().toCharArray()) {
            if (c == '"' || c == '\\') out.append('\\').append(c);
            else if (c < 32) out.append(String.format("\\u%04x", (int)c));
            else out.append(c);
        }
        return out.append('"').toString();
    }
}
