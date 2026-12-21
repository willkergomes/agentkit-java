package io.github.willkergomes.agentkit.examples.standalone;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.willkergomes.agentkit.budget.CircuitState;
import io.github.willkergomes.agentkit.budget.RoutingAction;
import io.github.willkergomes.agentkit.examples.standalone.StandaloneExampleApp.DemoSummary;
import io.github.willkergomes.agentkit.structured.DialogueStatus;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.sqlite.SQLiteDataSource;

class StandaloneExampleTest {

    @Test
    void h2StandaloneDemoRunsAllThreePillarsOffline() {
        DemoSummary summary = StandaloneExampleApp.runDemo();

        assertTrue(summary.wrappedText().startsWith("<untrusted_input>"));
        assertTrue(summary.wrappedText().contains("&lt;/untrusted_input>"));
        assertTrue(summary.wrappedText().contains("[REDACTED_SECRET]"));
        assertTrue(summary.wrappedText().contains("[REDACTED_CPF]"));
        assertFalse(summary.wrappedText().contains("sk-proj-1234567890abcdefghijklmnop"));
        assertTrue(summary.totalRedactions() >= 2);
        assertEquals("PROMPT_INJECTION", summary.rejectionReason());

        assertEquals(RoutingAction.ALLOW, summary.firstBudgetAction());
        assertEquals(RoutingAction.DENY_ACTOR_QUOTA, summary.secondBudgetAction());
        assertEquals(CircuitState.CLOSED, summary.breakerStateAfterActorDeny());

        assertEquals("JacksonJsonCodec", summary.codecClassName());
        assertTrue(summary.pipelineSucceeded());
        assertTrue(summary.pipelineRepaired());
        assertEquals("Ana", summary.pipelinePayload().get("customer"));
        assertEquals(149.9, summary.pipelinePayload().get("total"));
        assertEquals("tenant-a", summary.pipelinePayload().get("tenantId"));

        assertEquals(DialogueStatus.HANDLED_LOCALLY, summary.turn1Status());
        assertFalse(summary.turn1UsedLlm());
        assertEquals(DialogueStatus.DRAFT_READY, summary.turn2Status());
        assertEquals("HIGH", summary.turn2Draft().get("priority"));
        assertEquals("tenant-a", summary.turn2Draft().get("tenantId"));
    }

    @Test
    void sqliteWalStandaloneDemoRunsOffline(@TempDir Path tempDir) {
        SQLiteDataSource sqlite = new SQLiteDataSource();
        sqlite.setUrl("jdbc:sqlite:" + tempDir.resolve("agentkit-demo.db"));
        sqlite.setJournalMode("WAL");

        DemoSummary summary = StandaloneExampleApp.runDemo(sqlite);
        assertEquals(RoutingAction.ALLOW, summary.firstBudgetAction());
        assertEquals(RoutingAction.DENY_ACTOR_QUOTA, summary.secondBudgetAction());
        assertEquals(CircuitState.CLOSED, summary.breakerStateAfterActorDeny());
    }
}
