package io.github.willkergomes.agentkit.structured;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;

/**
 * Factory for immutable, zero-token payload {@link Normalizer}s that never mutate caller maps or lists.
 */
public final class Normalizers {

    private static final Pattern INT_PATTERN = Pattern.compile("\\A[+-]?\\d+\\z");
    private static final Pattern FLOAT_PATTERN =
            Pattern.compile("\\A[+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+)(?:[eE][+-]?\\d+)?\\z");

    private Normalizers() {}

    /**
     * Strips leading/trailing whitespace from string values recursively.
     */
    public static Normalizer stripStrings() {
        return stripStrings(true);
    }

    /**
     * Strips leading/trailing whitespace from string values (top-level only when {@code recursive == false}).
     */
    public static Normalizer stripStrings(boolean recursive) {
        return payload -> {
            Map<String, Object> copy = deepCopyMap(payload);
            if (recursive) {
                return stripMapRecursive(copy);
            }
            for (Map.Entry<String, Object> entry : copy.entrySet()) {
                if (entry.getValue() instanceof String s) {
                    entry.setValue(s.strip());
                }
            }
            return copy;
        };
    }

    /**
     * Coerces specified fields (supporting dot/wildcard paths such as {@code items.*.arms}) into lists.
     * {@code null} becomes {@code []}, scalars become {@code [scalar]}, and lists are copied.
     */
    public static Normalizer coerceListFields(Collection<String> fields) {
        Objects.requireNonNull(fields, "fields must not be null");
        List<String[]> paths = compilePaths(fields);
        return payload -> {
            Map<String, Object> copy = deepCopyMap(payload);
            for (String[] segments : paths) {
                transformAtPath(copy, segments, 0, Normalizers::coerceToList);
            }
            return copy;
        };
    }

    /**
     * Coerces numeric strings on the specified fields (supporting dot/wildcard paths).
     */
    public static Normalizer coerceNumericFields(Collection<String> fields) {
        return coerceNumericFields(fields, List.of());
    }

    /**
     * Coerces numeric values/strings on the specified fields (supporting dot/wildcard paths),
     * converting {@code asIntFields} to {@link Long} and others to {@link Double}, while leaving booleans
     * and unparseable strings untouched so downstream {@link Verifier}s catch invalid inputs.
     */
    public static Normalizer coerceNumericFields(
            Collection<String> fields, Collection<String> asIntFields) {
        Objects.requireNonNull(fields, "fields must not be null");
        Objects.requireNonNull(asIntFields, "asIntFields must not be null");

        Set<String> intFieldSet = new LinkedHashSet<>(asIntFields);
        Set<String> allFields = new LinkedHashSet<>(fields);
        allFields.addAll(intFieldSet);

        List<PathRule> rules = new ArrayList<>(allFields.size());
        for (String path : allFields) {
            if (path != null && !path.isBlank()) {
                rules.add(new PathRule(path.split("\\."), intFieldSet.contains(path)));
            }
        }

        return payload -> {
            Map<String, Object> copy = deepCopyMap(payload);
            for (PathRule rule : rules) {
                transformAtPath(
                        copy,
                        rule.segments(),
                        0,
                        val -> coerceNumericValue(val, rule.asInt()));
            }
            return copy;
        };
    }

    /**
     * Applies default values for missing keys and {@code null} entries.
     */
    public static Normalizer applyDefaults(Map<String, Object> defaults) {
        return applyDefaults(defaults, true);
    }

    /**
     * Applies default values for missing keys (and {@code null} entries when {@code replaceNull == true}).
     */
    public static Normalizer applyDefaults(Map<String, Object> defaults, boolean replaceNull) {
        Objects.requireNonNull(defaults, "defaults must not be null");
        Map<String, Object> snapshot = deepCopyMap(defaults);
        return payload -> {
            Map<String, Object> copy = deepCopyMap(payload);
            for (Map.Entry<String, Object> entry : snapshot.entrySet()) {
                String key = entry.getKey();
                if (!copy.containsKey(key) || (replaceNull && copy.get(key) == null)) {
                    copy.put(key, deepCopyValue(entry.getValue()));
                }
            }
            return copy;
        };
    }

    /**
     * Drops any top-level keys not present in {@code allowedKeys}.
     */
    public static Normalizer dropUnknownKeys(Collection<String> allowedKeys) {
        Objects.requireNonNull(allowedKeys, "allowedKeys must not be null");
        Set<String> allowed = Set.copyOf(allowedKeys);
        return payload -> {
            Map<String, Object> copy = new LinkedHashMap<>();
            if (payload == null) {
                return copy;
            }
            for (Map.Entry<String, Object> entry : payload.entrySet()) {
                if (allowed.contains(entry.getKey())) {
                    copy.put(entry.getKey(), deepCopyValue(entry.getValue()));
                }
            }
            return copy;
        };
    }

    /**
     * Chains multiple normalizers sequentially.
     */
    public static Normalizer chain(Normalizer... normalizers) {
        Objects.requireNonNull(normalizers, "normalizers must not be null");
        return new CompositeNormalizer(List.of(normalizers));
    }

    /**
     * Chains a list of normalizers sequentially.
     */
    public static Normalizer chain(List<Normalizer> normalizers) {
        return new CompositeNormalizer(normalizers);
    }

    /**
     * Composite normalizer executing a sequence of {@link Normalizer}s in order.
     */
    public static final class CompositeNormalizer implements Normalizer {
        private final List<Normalizer> normalizers;

        public CompositeNormalizer(List<Normalizer> normalizers) {
            Objects.requireNonNull(normalizers, "normalizers must not be null");
            this.normalizers = List.copyOf(normalizers);
        }

        public List<Normalizer> normalizers() {
            return normalizers;
        }

        @Override
        public Map<String, Object> normalize(Map<String, Object> payload) {
            Map<String, Object> current = deepCopyMap(payload);
            for (Normalizer normalizer : normalizers) {
                current = normalizer.normalize(current);
            }
            return current;
        }
    }

    static Map<String, Object> deepCopyMap(Map<?, ?> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        if (source == null) {
            return copy;
        }
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            copy.put(String.valueOf(entry.getKey()), deepCopyValue(entry.getValue()));
        }
        return copy;
    }

    static Object deepCopyValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            return deepCopyMap(map);
        }
        if (value instanceof Collection<?> col) {
            List<Object> list = new ArrayList<>(col.size());
            for (Object item : col) {
                list.add(deepCopyValue(item));
            }
            return list;
        }
        return value;
    }

    private static Map<String, Object> stripMapRecursive(Map<String, Object> map) {
        for (Map.Entry<String, Object> entry : map.entrySet()) {
            entry.setValue(stripValueRecursive(entry.getValue()));
        }
        return map;
    }

    @SuppressWarnings("unchecked")
    private static Object stripValueRecursive(Object value) {
        if (value instanceof String s) {
            return s.strip();
        }
        if (value instanceof Map<?, ?> map) {
            return stripMapRecursive((Map<String, Object>) map);
        }
        if (value instanceof List<?> list) {
            List<Object> mutable = (List<Object>) list;
            for (int i = 0; i < mutable.size(); i++) {
                mutable.set(i, stripValueRecursive(mutable.get(i)));
            }
            return mutable;
        }
        return value;
    }

    private static List<String[]> compilePaths(Collection<String> fields) {
        List<String[]> paths = new ArrayList<>(fields.size());
        for (String field : fields) {
            if (field != null && !field.isBlank()) {
                paths.add(field.split("\\."));
            }
        }
        return paths;
    }

    @SuppressWarnings("unchecked")
    private static void transformAtPath(
            Object current, String[] segments, int idx, UnaryOperator<Object> leafTransform) {
        if (current == null || idx >= segments.length) {
            return;
        }
        String seg = segments[idx];
        boolean isLast = idx == segments.length - 1;

        if ("*".equals(seg)) {
            if (current instanceof List<?> rawList) {
                List<Object> list = (List<Object>) rawList;
                for (int i = 0; i < list.size(); i++) {
                    if (isLast) {
                        list.set(i, leafTransform.apply(list.get(i)));
                    } else {
                        transformAtPath(list.get(i), segments, idx + 1, leafTransform);
                    }
                }
            } else if (current instanceof Map<?, ?> rawMap) {
                Map<String, Object> map = (Map<String, Object>) rawMap;
                for (Map.Entry<String, Object> entry : map.entrySet()) {
                    if (isLast) {
                        entry.setValue(leafTransform.apply(entry.getValue()));
                    } else {
                        transformAtPath(entry.getValue(), segments, idx + 1, leafTransform);
                    }
                }
            }
            return;
        }

        if (current instanceof Map<?, ?> rawMap && rawMap.containsKey(seg)) {
            Map<String, Object> map = (Map<String, Object>) rawMap;
            if (isLast) {
                map.put(seg, leafTransform.apply(map.get(seg)));
            } else {
                transformAtPath(map.get(seg), segments, idx + 1, leafTransform);
            }
        }
    }

    private static List<Object> coerceToList(Object value) {
        if (value == null) {
            return new ArrayList<>();
        }
        if (value instanceof Collection<?> col) {
            List<Object> copy = new ArrayList<>(col.size());
            for (Object item : col) {
                copy.add(deepCopyValue(item));
            }
            return copy;
        }
        List<Object> single = new ArrayList<>(1);
        single.add(deepCopyValue(value));
        return single;
    }

    private static Object coerceNumericValue(Object value, boolean asInt) {
        if (value == null || value instanceof Boolean) {
            return value;
        }
        if (value instanceof Number num) {
            if (asInt) {
                if (num instanceof Long
                        || num instanceof Integer
                        || num instanceof Short
                        || num instanceof Byte) {
                    return num.longValue();
                }
                double d = num.doubleValue();
                if (Double.isFinite(d)
                        && d == Math.rint(d)
                        && d >= Long.MIN_VALUE
                        && d <= Long.MAX_VALUE) {
                    return (long) d;
                }
                return value;
            }
            double d = num.doubleValue();
            return Double.isFinite(d) ? d : value;
        }
        if (value instanceof String s) {
            String trimmed = s.strip();
            if (trimmed.isEmpty()) {
                return value;
            }
            if (asInt) {
                if (INT_PATTERN.matcher(trimmed).matches()) {
                    try {
                        return Long.parseLong(trimmed);
                    } catch (NumberFormatException ignored) {
                        return value;
                    }
                }
                return value;
            }
            if (FLOAT_PATTERN.matcher(trimmed).matches()) {
                try {
                    double parsed = Double.parseDouble(trimmed);
                    if (Double.isFinite(parsed)) {
                        return parsed;
                    }
                } catch (NumberFormatException ignored) {
                    return value;
                }
            }
            return value;
        }
        return value;
    }

    private record PathRule(String[] segments, boolean asInt) {}
}
