package io.github.willkergomes.agentkit.safety;

import java.util.List;

/**
 * Detects prompt-injection or data-exfiltration signals in untrusted text.
 */
public interface InjectionDetector {

    /**
     * Returns matched signal names for {@code text}, or an empty list if none are detected.
     */
    List<String> detect(String text);
}
