package io.github.willkergomes.agentkit.structured;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class ConversationalDraftEngineTest {

    @Test
    void enforcesMaxTurnsHardCapWithZeroTokens() {
        AtomicInteger llmCalls = new AtomicInteger(0);
        DialogueConfig config =
                DialogueConfig.builder()
                        .maxTurns(2)
                        .requiredFields(List.of("goal"))
                        .build();
        ConversationalDraftEngine engine =
                ConversationalDraftEngine.builder()
                        .config(config)
                        .modelClient(
                                (p, l) -> {
                                    llmCalls.incrementAndGet();
                                    return new RepairResponse("{}");
                                })
                        .build();

        DialogueState stateAtCap =
                new DialogueState(
                        2,
                        Map.of("title", "Draft"),
                        List.of(new ChatMessage("user", "hi")),
                        DialogueStatus.COLLECTING);

        DialogueTurnResult result = engine.step(stateAtCap, "one more");
        assertEquals(DialogueStatus.MAX_TURNS_REACHED, result.status());
        assertFalse(result.usedLlm());
        assertEquals(0, result.totalTokens());
        assertEquals(0, llmCalls.get());
        assertNull(result.pipelineResult());
        assertEquals(List.of("goal"), result.missingFields());
    }

    @Test
    void intentRouterBypassesLlmAndAppliesPatchRespectingProtectedKeys() {
        AtomicInteger llmCalls = new AtomicInteger(0);
        DialogueConfig config =
                DialogueConfig.builder()
                        .requiredFields(List.of("accountId", "goal", "items"))
                        .protectedKeys(Set.of("accountId"))
                        .build();
        ConversationalDraftEngine engine =
                ConversationalDraftEngine.builder()
                        .config(config)
                        .intentRouter(
                                (msg, draft) -> {
                                    if (msg.contains("status")) {
                                        return Optional.of(
                                                LocalIntentResult.handled(
                                                        "check_status",
                                                        "Draft updated locally.",
                                                        Map.of(
                                                                "accountId", "tampered",
                                                                "goal", "Ship v1")));
                                    }
                                    return Optional.empty();
                                })
                        .modelClient(
                                (p, l) -> {
                                    llmCalls.incrementAndGet();
                                    return new RepairResponse("{}");
                                })
                        .build();

        DialogueState initial = DialogueState.initial(Map.of("accountId", "acct-99"));
        DialogueTurnResult res = engine.step(initial, "status please");

        assertEquals(DialogueStatus.HANDLED_LOCALLY, res.status());
        assertFalse(res.usedLlm());
        assertEquals(0, res.totalTokens());
        assertEquals(0, llmCalls.get());
        assertEquals("check_status", res.intentName());
        assertEquals("Draft updated locally.", res.replyText());
        assertEquals("acct-99", res.state().currentDraft().get("accountId"));
        assertEquals("Ship v1", res.state().currentDraft().get("goal"));
        assertEquals(List.of("items"), res.missingFields());
        assertEquals(1, res.state().turnCount());
    }

    @Test
    void compressesHistoryWindowAndDetectsDraftReadyWhenAllRequiredFieldsPresent() {
        List<String> capturedPrompts = new ArrayList<>();
        DialogueConfig config =
                DialogueConfig.builder()
                        .maxTurns(4)
                        .historyWindow(2)
                        .maxMessageChars(12)
                        .thinkingLevel("LOW")
                        .requiredFields(List.of("owner", "goal", "tags", "meta.env"))
                        .protectedKeys(Set.of("owner"))
                        .build();

        ConversationalDraftEngine engine =
                ConversationalDraftEngine.builder()
                        .config(config)
                        .modelClient(
                                (prompt, level) -> {
                                    capturedPrompts.add(prompt);
                                    assertEquals("LOW", level);
                                    return new RepairResponse(
                                            """
                                            {
                                              "owner": "hijacked",
                                              "goal": "Launch",
                                              "tags": ["java"],
                                              "meta": {"env": "prod"}
                                            }
                                            """,
                                            "draft-m",
                                            30,
                                            12,
                                            4,
                                            25L);
                                })
                        .build();

        DialogueState state =
                new DialogueState(
                        0,
                        Map.of(
                                "owner", "willker",
                                "goal", "   ",
                                "tags", List.of(),
                                "meta", Map.of()),
                        List.of(
                                new ChatMessage("user", "very-old-message-should-drop"),
                                new ChatMessage("assistant", "second-oldest-msg"),
                                new ChatMessage("user", "recent-long-message-truncated")),
                        DialogueStatus.COLLECTING);

        DialogueTurnResult result = engine.step(state, "finalize-now-please");

        assertEquals(DialogueStatus.DRAFT_READY, result.status());
        assertTrue(result.usedLlm());
        assertTrue(result.missingFields().isEmpty());
        assertEquals("willker", result.state().currentDraft().get("owner"));
        assertEquals(46, result.totalTokens());
        assertEquals(1, result.state().turnCount());

        String prompt = capturedPrompts.get(0);
        assertFalse(prompt.contains("very-old-message"));
        assertTrue(prompt.contains("second-oldes"));
        assertTrue(prompt.contains("recent-long-"));
        assertFalse(prompt.contains("recent-long-message-truncated"));
        assertTrue(prompt.contains("finalize-now"));
        assertFalse(prompt.contains("finalize-now-please"));

        // Stored history respects historyWindow=2 and maxMessageChars=12
        assertEquals(2, result.state().recentMessages().size());
        assertTrue(
                result.state().recentMessages().stream()
                        .allMatch(m -> m.content().length() <= 12));
    }
}
