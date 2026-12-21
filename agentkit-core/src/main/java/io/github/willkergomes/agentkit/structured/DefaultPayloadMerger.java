package io.github.willkergomes.agentkit.structured;

import java.util.Map;
import java.util.Set;

/**
 * Immutable payload merger supporting deep or shallow merging while preserving protected keys from {@code base}.
 */
public final class DefaultPayloadMerger implements PayloadMerger {

    private final boolean deep;

    public DefaultPayloadMerger() {
        this(true);
    }

    public DefaultPayloadMerger(boolean deep) {
        this.deep = deep;
    }

    /**
     * Returns a shallow {@link DefaultPayloadMerger}.
     */
    public static DefaultPayloadMerger ofShallow() {
        return new DefaultPayloadMerger(false);
    }

    /**
     * Returns a deep {@link DefaultPayloadMerger}.
     */
    public static DefaultPayloadMerger ofDeep() {
        return new DefaultPayloadMerger(true);
    }

    public boolean deep() {
        return deep;
    }

    @Override
    public Map<String, Object> merge(
            Map<String, Object> base, Map<String, Object> delta, Set<String> protectedKeys) {
        Map<String, Object> merged = Normalizers.deepCopyMap(base);
        if (delta != null) {
            if (deep) {
                deepMergeInto(merged, delta);
            } else {
                for (Map.Entry<String, Object> entry : delta.entrySet()) {
                    merged.put(entry.getKey(), Normalizers.deepCopyValue(entry.getValue()));
                }
            }
        }
        if (protectedKeys != null && base != null) {
            for (String protectedKey : protectedKeys) {
                if (base.containsKey(protectedKey)) {
                    merged.put(protectedKey, Normalizers.deepCopyValue(base.get(protectedKey)));
                }
            }
        }
        return merged;
    }

    private static void deepMergeInto(Map<String, Object> target, Map<?, ?> delta) {
        for (Map.Entry<?, ?> entry : delta.entrySet()) {
            String key = String.valueOf(entry.getKey());
            Object deltaVal = entry.getValue();
            Object existingVal = target.get(key);
            if (existingVal instanceof Map<?, ?> existingMap && deltaVal instanceof Map<?, ?> deltaMap) {
                Map<String, Object> nested = Normalizers.deepCopyMap(existingMap);
                deepMergeInto(nested, deltaMap);
                target.put(key, nested);
            } else {
                target.put(key, Normalizers.deepCopyValue(deltaVal));
            }
        }
    }
}
