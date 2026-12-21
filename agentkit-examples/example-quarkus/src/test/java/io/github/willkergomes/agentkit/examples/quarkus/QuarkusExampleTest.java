package io.github.willkergomes.agentkit.examples.quarkus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.willkergomes.agentkit.examples.quarkus.QuarkusExampleApp.DemoSummary;
import io.github.willkergomes.agentkit.safety.GuardRejectionReason;
import io.quarkus.test.junit.QuarkusTest;
import jakarta.inject.Inject;
import org.junit.jupiter.api.Test;

@QuarkusTest
class QuarkusExampleTest {

    @Inject
    QuarkusExampleApp app;

    @Test
    void quarkusExtensionAndLangChain4jAdaptersRunOffline() {
        DemoSummary summary = app.runDemo();

        assertEquals(2000, summary.configuredMaxChars());
        assertTrue(summary.wrappedText().startsWith("<untrusted_input>"));
        assertTrue(summary.wrappedText().contains("[REDACTED_SECRET]"));
        assertFalse(summary.wrappedText().contains("sk-proj-1234567890abcdefghijklmnop"));

        assertTrue(summary.rejectionMessage().contains(GuardRejectionReason.PROMPT_INJECTION.name()));
        assertFalse(summary.rejectionMessage().contains("sk-proj-1234567890abcdefghijklmnop"));

        assertEquals("ok", summary.chatReply());
        assertEquals(1, summary.requestsLastMinute());
        assertEquals(100, summary.tokensLastMinute());

        assertEquals("JacksonJsonCodec", summary.codecClassName());
        assertTrue(summary.pipelineSucceeded());
        assertTrue(summary.pipelineRepaired());
        assertEquals("repaired", summary.repairedPayload().get("status"));
    }
}
