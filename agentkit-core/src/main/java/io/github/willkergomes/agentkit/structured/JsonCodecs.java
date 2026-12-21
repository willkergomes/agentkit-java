package io.github.willkergomes.agentkit.structured;

import java.util.Objects;
import java.util.ServiceLoader;

/**
 * Resolves the active {@link JsonCodec} via {@link ServiceLoader} with a zero-dependency fallback.
 */
public final class JsonCodecs {

    private static final class DefaultHolder {
        private static final JsonCodec INSTANCE =
                ServiceLoader.load(JsonCodec.class)
                        .findFirst()
                        .orElse(SimpleJsonCodec.INSTANCE);
    }

    private JsonCodecs() {}

    /**
     * Returns the cached {@link JsonCodec} discovered via {@link ServiceLoader}, or {@link SimpleJsonCodec#INSTANCE}.
     */
    public static JsonCodec defaultCodec() {
        return DefaultHolder.INSTANCE;
    }

    /**
     * Returns the first {@link JsonCodec} discovered from the given {@link ClassLoader}, or {@link SimpleJsonCodec#INSTANCE}.
     */
    public static JsonCodec defaultCodec(ClassLoader classLoader) {
        Objects.requireNonNull(classLoader, "classLoader must not be null");
        return ServiceLoader.load(JsonCodec.class, classLoader)
                .findFirst()
                .orElse(SimpleJsonCodec.INSTANCE);
    }

    /**
     * Returns the built-in zero-dependency {@link SimpleJsonCodec}.
     */
    public static JsonCodec simple() {
        return SimpleJsonCodec.INSTANCE;
    }
}
