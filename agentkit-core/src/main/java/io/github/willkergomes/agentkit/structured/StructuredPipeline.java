package io.github.willkergomes.agentkit.structured;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Structured output pipeline executing {@code Extract -> Normalize -> Merge(protectedKeys) -> Verify -> Stateless Targeted Repair}.
 */
public final class StructuredPipeline {

    private final JsonCodec codec;
    private final Normalizer normalizer;
    private final PayloadMerger merger;
    private final Verifier verifier;
    private final RepairClient repairClient;
    private final RepairConfig repairConfig;
    private final boolean stripThinking;

    private StructuredPipeline(Builder builder) {
        this.codec = builder.codec != null ? builder.codec : JsonCodecs.defaultCodec();
        this.normalizer =
                builder.normalizers.isEmpty() ? null : Normalizers.chain(builder.normalizers);
        this.merger = builder.merger != null ? builder.merger : new DefaultPayloadMerger(true);
        this.verifier = builder.verifier != null ? builder.verifier : payload -> VerificationResult.ok();
        this.repairClient = builder.repairClient;
        this.repairConfig =
                builder.repairConfig != null ? builder.repairConfig : RepairConfig.defaults();
        this.stripThinking = builder.stripThinking;
    }

    public static Builder builder() {
        return new Builder();
    }

    public PipelineResult run(String rawText) {
        return run(rawText, null, Set.of());
    }

    public PipelineResult run(
            String rawText, Map<String, Object> basePayload, Set<String> protectedKeys) {
        Set<String> effProtected = protectedKeys != null ? Set.copyOf(protectedKeys) : Set.of();

        PassOutcome firstPass = executePass(rawText, basePayload, effProtected);
        if (firstPass.succeeded()) {
            return new PipelineResult(true, firstPass.payload(), List.of(), List.of(), false);
        }

        if (repairClient == null || repairConfig.maxAttempts() == 0) {
            return new PipelineResult(
                    false, firstPass.payload(), firstPass.errors(), List.of(), false);
        }

        List<RepairAttempt> attempts = new ArrayList<>();
        PassOutcome current = firstPass;
        String currentRaw = rawText;

        for (int attemptNum = 1; attemptNum <= repairConfig.maxAttempts(); attemptNum++) {
            String prompt = buildRepairPrompt(current, currentRaw);
            RepairResponse response;
            try {
                response = repairClient.repair(prompt, repairConfig.thinkingLevel());
            } catch (RuntimeException ex) {
                attempts.add(
                        new RepairAttempt(
                                attemptNum,
                                current.stage(),
                                current.errors(),
                                repairConfig.thinkingLevel(),
                                "",
                                0,
                                0,
                                0,
                                0L,
                                false,
                                ex.getMessage() != null ? ex.getMessage() : ex.getClass().getSimpleName()));
                continue;
            }
            if (response == null) {
                attempts.add(
                        new RepairAttempt(
                                attemptNum,
                                current.stage(),
                                current.errors(),
                                repairConfig.thinkingLevel(),
                                "",
                                0,
                                0,
                                0,
                                0L,
                                false,
                                "RepairClient returned null response"));
                continue;
            }

            PassOutcome repaired = executePass(response.rawText(), basePayload, effProtected);
            if (repaired.succeeded()) {
                attempts.add(
                        new RepairAttempt(
                                attemptNum,
                                current.stage(),
                                current.errors(),
                                repairConfig.thinkingLevel(),
                                response.model(),
                                response.inputTokens(),
                                response.outputTokens(),
                                response.thinkingTokens(),
                                response.latencyMs(),
                                true,
                                ""));
                return new PipelineResult(true, repaired.payload(), List.of(), attempts, true);
            }

            attempts.add(
                    new RepairAttempt(
                            attemptNum,
                            current.stage(),
                            current.errors(),
                            repairConfig.thinkingLevel(),
                            response.model(),
                            response.inputTokens(),
                            response.outputTokens(),
                            response.thinkingTokens(),
                            response.latencyMs(),
                            false,
                            String.join("; ", repaired.errors())));
            current = repaired;
            currentRaw = response.rawText();
        }

        return new PipelineResult(false, current.payload(), current.errors(), attempts, false);
    }

    private PassOutcome executePass(
            String rawText, Map<String, Object> basePayload, Set<String> protectedKeys) {
        Map<String, Object> extracted;
        try {
            extracted = JsonExtractor.extractObject(rawText, stripThinking, codec);
        } catch (ExtractionException ex) {
            return PassOutcome.failed(RepairStage.EXTRACT, null, List.of(ex.reason()));
        }

        Map<String, Object> normalized =
                normalizer != null ? normalizer.normalize(extracted) : Normalizers.deepCopyMap(extracted);
        Map<String, Object> merged =
                basePayload != null
                        ? merger.merge(basePayload, normalized, protectedKeys)
                        : normalized;

        VerificationResult verification = verifier.verify(merged);
        if (verification != null && verification.valid()) {
            return PassOutcome.success(merged);
        }
        List<String> errors =
                verification == null ? List.of("Verification returned null") : verification.errors();
        return PassOutcome.failed(RepairStage.VERIFY, merged, errors);
    }

    private String buildRepairPrompt(PassOutcome failed, String rawText) {
        String payloadOrExcerpt;
        if (failed.stage() == RepairStage.VERIFY && failed.payload() != null) {
            payloadOrExcerpt = codec.stringifyPretty(failed.payload());
        } else {
            payloadOrExcerpt = capRawExcerpt(rawText, repairConfig.maxRawExcerptChars());
        }

        StringBuilder bullets = new StringBuilder();
        for (String err : failed.errors()) {
            if (!bullets.isEmpty()) {
                bullets.append('\n');
            }
            bullets.append("- ").append(err);
        }

        String template = repairConfig.promptTemplate();
        if (template != null && !template.isBlank()) {
            return template.replace("{stage}", failed.stage().name())
                    .replace("{payload}", payloadOrExcerpt)
                    .replace("{errors}", bullets.toString());
        }

        return "Repair the JSON output ("
                + failed.stage().name()
                + " error).\n"
                + "Errors:\n"
                + bullets
                + "\nInput:\n"
                + payloadOrExcerpt
                + "\nReturn ONLY a single valid JSON object fixing the errors above.";
    }

    private static String capRawExcerpt(String rawText, int maxChars) {
        if (rawText == null || rawText.isEmpty()) {
            return "";
        }
        return rawText.length() <= maxChars ? rawText : rawText.substring(0, maxChars);
    }

    private record PassOutcome(
            boolean succeeded,
            RepairStage stage,
            Map<String, Object> payload,
            List<String> errors) {

        static PassOutcome success(Map<String, Object> payload) {
            return new PassOutcome(true, null, payload, List.of());
        }

        static PassOutcome failed(
                RepairStage stage, Map<String, Object> payload, List<String> errors) {
            return new PassOutcome(false, stage, payload, errors);
        }
    }

    /**
     * Fluent builder for {@link StructuredPipeline}.
     */
    public static final class Builder {
        private JsonCodec codec;
        private final List<Normalizer> normalizers = new ArrayList<>();
        private PayloadMerger merger;
        private Verifier verifier;
        private RepairClient repairClient;
        private RepairConfig repairConfig;
        private boolean stripThinking = true;

        private Builder() {}

        public Builder codec(JsonCodec codec) {
            this.codec = Objects.requireNonNull(codec, "codec must not be null");
            return this;
        }

        public Builder addNormalizer(Normalizer normalizer) {
            this.normalizers.add(Objects.requireNonNull(normalizer, "normalizer must not be null"));
            return this;
        }

        public Builder normalizers(List<Normalizer> normalizers) {
            Objects.requireNonNull(normalizers, "normalizers must not be null");
            this.normalizers.clear();
            this.normalizers.addAll(normalizers);
            return this;
        }

        public Builder merger(PayloadMerger merger) {
            this.merger = Objects.requireNonNull(merger, "merger must not be null");
            return this;
        }

        public Builder verifier(Verifier verifier) {
            this.verifier = Objects.requireNonNull(verifier, "verifier must not be null");
            return this;
        }

        public Builder repairClient(RepairClient repairClient) {
            this.repairClient = repairClient;
            return this;
        }

        public Builder repairConfig(RepairConfig repairConfig) {
            this.repairConfig =
                    Objects.requireNonNull(repairConfig, "repairConfig must not be null");
            return this;
        }

        public Builder stripThinking(boolean stripThinking) {
            this.stripThinking = stripThinking;
            return this;
        }

        public StructuredPipeline build() {
            return new StructuredPipeline(this);
        }
    }
}
