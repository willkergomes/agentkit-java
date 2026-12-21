package io.github.willkergomes.agentkit.structured;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class StructuredPipelineTest {

    @Test
    void firstPassValidOutputMakesZeroRepairCalls() {
        AtomicInteger repairCalls = new AtomicInteger(0);
        StructuredPipeline pipeline =
                StructuredPipeline.builder()
                        .addNormalizer(Normalizers.stripStrings())
                        .verifier(
                                p ->
                                        p.containsKey("name")
                                                ? VerificationResult.ok()
                                                : VerificationResult.fail("name is required"))
                        .repairClient(
                                (prompt, level) -> {
                                    repairCalls.incrementAndGet();
                                    return new RepairResponse("{}");
                                })
                        .build();

        PipelineResult result = pipeline.run("```json\n{\"name\": \"  Alice  \"}\n```");
        assertTrue(result.succeeded());
        assertFalse(result.repaired());
        assertEquals(0, repairCalls.get());
        assertEquals(0, result.repairAttempts().size());
        assertEquals("Alice", result.payload().get("name"));
    }

    @Test
    void extractFailureTriggersExtractRepairWithCappedRawExcerpt() {
        List<String> prompts = new ArrayList<>();
        List<String> levels = new ArrayList<>();

        StructuredPipeline pipeline =
                StructuredPipeline.builder()
                        .repairConfig(
                                RepairConfig.builder()
                                        .maxAttempts(2)
                                        .thinkingLevel("LOW")
                                        .maxRawExcerptChars(20)
                                        .build())
                        .repairClient(
                                (prompt, level) -> {
                                    prompts.add(prompt);
                                    levels.add(level);
                                    return new RepairResponse(
                                            "{\"ok\": true}", "fast-model", 10, 5, 2, 15L);
                                })
                        .build();

        String longBrokenOutput = "not-json-at-all-" + "x".repeat(100);
        PipelineResult result = pipeline.run(longBrokenOutput);

        assertTrue(result.succeeded());
        assertTrue(result.repaired());
        assertEquals(1, result.repairAttempts().size());
        RepairAttempt attempt = result.repairAttempts().get(0);
        assertEquals(1, attempt.attempt());
        assertEquals(RepairStage.EXTRACT, attempt.stage());
        assertEquals("LOW", attempt.thinkingLevel());
        assertEquals("fast-model", attempt.model());
        assertEquals(10, attempt.inputTokens());
        assertEquals(5, attempt.outputTokens());
        assertEquals(2, attempt.thinkingTokens());
        assertEquals(15L, attempt.latencyMs());
        assertTrue(attempt.succeeded());
        assertEquals(10, result.totalInputTokens());
        assertEquals(5, result.totalOutputTokens());
        assertEquals(2, result.totalThinkingTokens());
        assertEquals("LOW", levels.get(0));
        assertTrue(prompts.get(0).contains("not-json-at-all-xxxx"));
        assertFalse(prompts.get(0).contains("x".repeat(25)));
    }

    @Test
    void verifyFailureSendsPrettyPayloadAndRestoresProtectedKeysAfterRepair() {
        List<String> prompts = new ArrayList<>();
        StructuredPipeline pipeline =
                StructuredPipeline.builder()
                        .addNormalizer(Normalizers.coerceNumericFields(List.of(), List.of("count")))
                        .verifier(
                                p -> {
                                    Object count = p.get("count");
                                    if (!(count instanceof Long l) || l <= 0) {
                                        return VerificationResult.fail("count must be > 0");
                                    }
                                    return VerificationResult.ok();
                                })
                        .repairClient(
                                (prompt, level) -> {
                                    prompts.add(prompt);
                                    // Attempt to overwrite protected tenantId during repair
                                    return new RepairResponse(
                                            "{\"tenantId\": \"evil\", \"count\": 3}",
                                            "repair-m",
                                            20,
                                            8);
                                })
                        .build();

        Map<String, Object> base = Map.of("tenantId", "tenant-123");
        PipelineResult result =
                pipeline.run(
                        "{\"tenantId\": \"hijack\", \"count\": 0}", base, Set.of("tenantId"));

        assertTrue(result.succeeded());
        assertTrue(result.repaired());
        assertEquals("tenant-123", result.payload().get("tenantId"));
        assertEquals(3L, result.payload().get("count"));
        assertEquals(1, prompts.size());
        assertTrue(prompts.get(0).contains("VERIFY"));
        assertTrue(prompts.get(0).contains("- count must be > 0"));
        assertTrue(prompts.get(0).contains("\n  \"tenantId\""));
    }

    @Test
    void stopsAfterMaxAttemptsAndRecordsAllFailedAttempts() {
        StructuredPipeline pipeline =
                StructuredPipeline.builder()
                        .repairConfig(RepairConfig.builder().maxAttempts(2).build())
                        .verifier(p -> VerificationResult.fail("always invalid"))
                        .repairClient((p, l) -> new RepairResponse("still bad", "m", 4, 2))
                        .build();

        PipelineResult result = pipeline.run("no json");
        assertFalse(result.succeeded());
        assertFalse(result.repaired());
        assertNull(result.payload());
        assertEquals(2, result.repairAttempts().size());
        assertEquals(RepairStage.EXTRACT, result.repairAttempts().get(0).stage());
        assertFalse(result.repairAttempts().get(0).succeeded());
        assertFalse(result.repairAttempts().get(1).succeeded());
        assertEquals(8, result.totalInputTokens());
        assertEquals(4, result.totalOutputTokens());
    }
}
