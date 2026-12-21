package io.github.willkergomes.agentkit.examples.springai;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.github.willkergomes.agentkit.examples.springai.SpringAiExampleApp.DemoSummary;
import io.github.willkergomes.agentkit.safety.GuardConfig;
import io.github.willkergomes.agentkit.safety.GuardRejectionReason;
import org.junit.jupiter.api.Test;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

class SpringAiExampleTest {

    @Test
    void springBootAutoConfigurationAndCallAdvisorsRunOffline() {
        try (ConfigurableApplicationContext ctx =
                new SpringApplicationBuilder(SpringAiExampleApp.class)
                        .web(WebApplicationType.NONE)
                        .run()) {
            GuardConfig guardConfig = ctx.getBean(GuardConfig.class);
            assertEquals(2000, guardConfig.maxChars());

            DemoSummary summary = SpringAiExampleApp.runDemo(ctx);
            assertTrue(summary.echoedPrompt().startsWith("<untrusted_input>"));
            assertTrue(summary.echoedPrompt().contains("[REDACTED_SECRET]"));
            assertFalse(summary.echoedPrompt().contains("sk-proj-1234567890abcdefghijklmnop"));

            assertEquals(GuardRejectionReason.PROMPT_INJECTION, summary.rejectedReason());
            assertFalse(summary.rejectedMessage().contains("sk-proj-1234567890abcdefghijklmnop"));

            assertEquals(1, summary.requestsLastMinute());
            assertEquals(125, summary.tokensLastMinute());

            assertEquals("Jackson3JsonCodec", summary.codecClassName());
            assertEquals("ok", summary.parsedJson().get("status"));
            assertEquals(125, ((Number) summary.parsedJson().get("tokens")).intValue());
        }
    }
}
