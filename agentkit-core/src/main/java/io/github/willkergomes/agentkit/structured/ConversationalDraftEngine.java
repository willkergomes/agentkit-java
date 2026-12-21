package io.github.willkergomes.agentkit.structured;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Multi-turn structured draft engine combining hard turn limits, zero-token local intent routing,
 * compressed sliding history windows, and {@link StructuredPipeline} verification/repair.
 */
public final class ConversationalDraftEngine {

    private final DialogueConfig config;
    private final DraftModelClient modelClient;
    private final StructuredPipeline pipeline;
    private final IntentRouter intentRouter;
    private final JsonCodec codec;
    private final PayloadMerger merger;

    private ConversationalDraftEngine(Builder builder) {
        this.config = builder.config != null ? builder.config : DialogueConfig.defaults();
        this.modelClient = builder.modelClient;
        this.codec = builder.codec != null ? builder.codec : JsonCodecs.defaultCodec();
        this.pipeline =
                builder.pipeline != null
                        ? builder.pipeline
                        : StructuredPipeline.builder().codec(this.codec).build();
        this.intentRouter = builder.intentRouter;
        this.merger = builder.merger != null ? builder.merger : new DefaultPayloadMerger(true);
    }

    public static Builder builder() {
        return new Builder();
    }

    /**
     * Executes a single conversational draft turn without mutating caller {@link DialogueState}.
     */
    public DialogueTurnResult step(DialogueState state, String userMessage) {
        Objects.requireNonNull(state, "state must not be null");
        String safeUserMsg = userMessage == null ? "" : userMessage;

        if (state.turnCount() >= config.maxTurns()) {
            List<String> missing =
                    computeMissingFields(state.currentDraft(), config.requiredFields());
            DialogueState cappedState =
                    new DialogueState(
                            state.turnCount(),
                            state.currentDraft(),
                            compressHistory(state.recentMessages()),
                            DialogueStatus.MAX_TURNS_REACHED);
            return new DialogueTurnResult(
                    cappedState,
                    DialogueStatus.MAX_TURNS_REACHED,
                    missing,
                    false,
                    "",
                    "",
                    0,
                    0,
                    0,
                    0L,
                    null);
        }

        if (intentRouter != null) {
            Optional<LocalIntentResult> routed =
                    intentRouter.route(safeUserMsg, state.currentDraft());
            if (routed != null && routed.isPresent() && routed.get().handled()) {
                LocalIntentResult local = routed.get();
                Map<String, Object> nextDraft =
                        local.draftPatch().isEmpty()
                                ? state.currentDraft()
                                : merger.merge(
                                        state.currentDraft(),
                                        local.draftPatch(),
                                        config.protectedKeys());
                List<String> missing =
                        computeMissingFields(nextDraft, config.requiredFields());
                List<ChatMessage> updatedHistory =
                        appendHistory(
                                state.recentMessages(),
                                safeUserMsg,
                                local.replyText().isBlank() ? null : local.replyText());
                DialogueState nextState =
                        new DialogueState(
                                state.turnCount() + 1,
                                nextDraft,
                                updatedHistory,
                                DialogueStatus.HANDLED_LOCALLY);
                return new DialogueTurnResult(
                        nextState,
                        DialogueStatus.HANDLED_LOCALLY,
                        missing,
                        false,
                        local.replyText(),
                        local.intentName(),
                        0,
                        0,
                        0,
                        0L,
                        null);
            }
        }

        if (modelClient == null) {
            throw new IllegalStateException(
                    "DraftModelClient must be configured when turn is not handled locally");
        }

        List<ChatMessage> promptHistory = compressHistory(state.recentMessages());
        List<String> currentMissing =
                computeMissingFields(state.currentDraft(), config.requiredFields());
        String truncatedUserMsg = truncate(safeUserMsg, config.maxMessageChars());
        String prompt =
                buildPrompt(state.currentDraft(), currentMissing, promptHistory, truncatedUserMsg);

        RepairResponse response = modelClient.complete(prompt, config.thinkingLevel());
        if (response == null) {
            throw new IllegalStateException("DraftModelClient returned null response");
        }

        PipelineResult pipelineResult =
                pipeline.run(response.rawText(), state.currentDraft(), config.protectedKeys());
        Map<String, Object> nextDraft =
                pipelineResult.succeeded() && pipelineResult.payload() != null
                        ? pipelineResult.payload()
                        : state.currentDraft();
        List<String> nextMissing = computeMissingFields(nextDraft, config.requiredFields());
        DialogueStatus nextStatus =
                nextMissing.isEmpty() ? DialogueStatus.DRAFT_READY : DialogueStatus.COLLECTING;

        List<ChatMessage> updatedHistory =
                appendHistory(
                        state.recentMessages(),
                        truncatedUserMsg,
                        pipelineResult.succeeded()
                                ? codec.stringify(nextDraft)
                                : response.rawText());
        DialogueState nextState =
                new DialogueState(state.turnCount() + 1, nextDraft, updatedHistory, nextStatus);

        int totalIn = response.inputTokens() + pipelineResult.totalInputTokens();
        int totalOut = response.outputTokens() + pipelineResult.totalOutputTokens();
        int totalThink = response.thinkingTokens() + pipelineResult.totalThinkingTokens();
        long totalLatency =
                response.latencyMs()
                        + pipelineResult.repairAttempts().stream()
                                .mapToLong(RepairAttempt::latencyMs)
                                .sum();

        return new DialogueTurnResult(
                nextState,
                nextStatus,
                nextMissing,
                true,
                response.rawText(),
                "",
                totalIn,
                totalOut,
                totalThink,
                totalLatency,
                pipelineResult);
    }

    /**
     * Computes missing required fields (null, blank strings, empty collections/maps).
     */
    public static List<String> computeMissingFields(
            Map<String, Object> draft, List<String> requiredFields) {
        if (requiredFields == null || requiredFields.isEmpty()) {
            return List.of();
        }
        List<String> missing = new ArrayList<>();
        for (String field : requiredFields) {
            Object val = resolveField(draft, field);
            if (isMissingValue(val)) {
                missing.add(field);
            }
        }
        return List.copyOf(missing);
    }

    private static Object resolveField(Map<String, Object> draft, String field) {
        if (draft == null || field == null || field.isEmpty()) {
            return null;
        }
        if (draft.containsKey(field)) {
            return draft.get(field);
        }
        if (!field.contains(".")) {
            return null;
        }
        Object current = draft;
        for (String segment : field.split("\\.")) {
            if (!(current instanceof Map<?, ?> map) || !map.containsKey(segment)) {
                return null;
            }
            current = map.get(segment);
        }
        return current;
    }

    private static boolean isMissingValue(Object value) {
        if (value == null) {
            return true;
        }
        if (value instanceof String s) {
            return s.isBlank();
        }
        if (value instanceof Collection<?> col) {
            return col.isEmpty();
        }
        if (value instanceof Map<?, ?> map) {
            return map.isEmpty();
        }
        return false;
    }

    private List<ChatMessage> appendHistory(
            List<ChatMessage> existing, String userMessage, String assistantMessage) {
        List<ChatMessage> combined = new ArrayList<>(existing.size() + 2);
        for (ChatMessage msg : existing) {
            combined.add(
                    new ChatMessage(msg.role(), truncate(msg.content(), config.maxMessageChars())));
        }
        combined.add(new ChatMessage("user", truncate(userMessage, config.maxMessageChars())));
        if (assistantMessage != null) {
            combined.add(
                    new ChatMessage(
                            "assistant", truncate(assistantMessage, config.maxMessageChars())));
        }
        return compressHistory(combined);
    }

    private List<ChatMessage> compressHistory(List<ChatMessage> messages) {
        if (config.historyWindow() == 0 || messages == null || messages.isEmpty()) {
            return List.of();
        }
        int start = Math.max(0, messages.size() - config.historyWindow());
        List<ChatMessage> result = new ArrayList<>(messages.size() - start);
        for (int i = start; i < messages.size(); i++) {
            ChatMessage msg = messages.get(i);
            result.add(
                    new ChatMessage(msg.role(), truncate(msg.content(), config.maxMessageChars())));
        }
        return List.copyOf(result);
    }

    private String buildPrompt(
            Map<String, Object> draft,
            List<String> missingFields,
            List<ChatMessage> history,
            String latestUserMessage) {
        String draftJson = codec.stringify(draft);
        String missingStr = missingFields.isEmpty() ? "(none)" : String.join(", ", missingFields);
        StringBuilder historySb = new StringBuilder();
        for (ChatMessage msg : history) {
            if (!historySb.isEmpty()) {
                historySb.append('\n');
            }
            historySb.append(msg.role()).append(": ").append(msg.content());
        }

        String template = config.promptTemplate();
        if (template != null && !template.isBlank()) {
            return template.replace("{draft_json}", draftJson)
                    .replace("{missing_fields}", missingStr)
                    .replace("{history}", historySb.toString())
                    .replace("{user_message}", latestUserMessage);
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Current draft JSON: ").append(draftJson).append('\n');
        sb.append("Missing required fields: ").append(missingStr).append('\n');
        if (!historySb.isEmpty()) {
            sb.append("Recent history:\n").append(historySb).append('\n');
        }
        sb.append("User: ").append(latestUserMessage).append('\n');
        sb.append("Return ONLY the updated JSON object.");
        return sb.toString();
    }

    private static String truncate(String text, int maxChars) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        return text.length() <= maxChars ? text : text.substring(0, maxChars);
    }

    /**
     * Fluent builder for {@link ConversationalDraftEngine}.
     */
    public static final class Builder {
        private DialogueConfig config;
        private DraftModelClient modelClient;
        private StructuredPipeline pipeline;
        private IntentRouter intentRouter;
        private JsonCodec codec;
        private PayloadMerger merger;

        private Builder() {}

        public Builder config(DialogueConfig config) {
            this.config = Objects.requireNonNull(config, "config must not be null");
            return this;
        }

        public Builder modelClient(DraftModelClient modelClient) {
            this.modelClient = modelClient;
            return this;
        }

        public Builder pipeline(StructuredPipeline pipeline) {
            this.pipeline = Objects.requireNonNull(pipeline, "pipeline must not be null");
            return this;
        }

        public Builder intentRouter(IntentRouter intentRouter) {
            this.intentRouter = intentRouter;
            return this;
        }

        public Builder codec(JsonCodec codec) {
            this.codec = Objects.requireNonNull(codec, "codec must not be null");
            return this;
        }

        public Builder merger(PayloadMerger merger) {
            this.merger = Objects.requireNonNull(merger, "merger must not be null");
            return this;
        }

        public ConversationalDraftEngine build() {
            return new ConversationalDraftEngine(this);
        }
    }
}
