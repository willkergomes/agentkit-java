package io.github.willkergomes.agentkit.springai;

import io.github.willkergomes.agentkit.budget.ActualUsage;
import io.github.willkergomes.agentkit.budget.BudgetRouter;
import io.github.willkergomes.agentkit.budget.CallSpec;
import io.github.willkergomes.agentkit.budget.CostCalculator;
import io.github.willkergomes.agentkit.budget.ErrorKind;
import io.github.willkergomes.agentkit.budget.GuardedBudgetRouter;
import io.github.willkergomes.agentkit.budget.GuardedRoutingDecision;
import io.github.willkergomes.agentkit.budget.ProviderError;
import io.github.willkergomes.agentkit.budget.RoutingAction;
import io.github.willkergomes.agentkit.budget.RoutingDecision;
import java.io.IOException;
import java.time.Clock;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import org.springframework.ai.chat.client.ChatClientRequest;
import org.springframework.ai.chat.client.ChatClientResponse;
import org.springframework.ai.chat.client.advisor.api.CallAdvisor;
import org.springframework.ai.chat.client.advisor.api.CallAdvisorChain;
import org.springframework.ai.chat.messages.SystemMessage;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.metadata.ChatResponseMetadata;
import org.springframework.ai.chat.metadata.Usage;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.core.Ordered;

/**
 * Spring AI 2.1 {@link CallAdvisor} enforcing pre-flight {@link BudgetRouter} or
 * {@link GuardedBudgetRouter} admission control, usage accounting, error classification,
 * and optional Micrometer metrics.
 */
public final class AgentKitBudgetCallAdvisor implements CallAdvisor {

    public static final int DEFAULT_ORDER = Ordered.HIGHEST_PRECEDENCE + 200;
    public static final String CONTEXT_TASK_TYPE = "agentkit.taskType";
    public static final String CONTEXT_ACTOR_ID = "agentkit.actorId";
    public static final String CONTEXT_PLAN_ID = "agentkit.planId";
    public static final String CONTEXT_SCOPE_ID = "agentkit.scopeId";

    private final BudgetRouter router;
    private final GuardedBudgetRouter guardedRouter;
    private final Function<ChatClientRequest, CallSpec> specResolver;
    private final Function<ChatClientRequest, ActorContext> actorResolver;
    private final AgentKitMetrics metrics;
    private final Clock clock;
    private final int order;

    /**
     * Creates a budget advisor governed by {@link BudgetRouter}.
     */
    public AgentKitBudgetCallAdvisor(
            BudgetRouter router,
            Function<ChatClientRequest, CallSpec> specResolver,
            AgentKitMetrics metrics,
            Clock clock) {
        this(router, specResolver, metrics, clock, DEFAULT_ORDER);
    }

    /**
     * Creates a budget advisor governed by {@link BudgetRouter} with explicit execution order.
     */
    public AgentKitBudgetCallAdvisor(
            BudgetRouter router,
            Function<ChatClientRequest, CallSpec> specResolver,
            AgentKitMetrics metrics,
            Clock clock,
            int order) {
        this.router = Objects.requireNonNull(router, "router must not be null");
        this.guardedRouter = null;
        this.specResolver =
                specResolver != null ? specResolver : AgentKitBudgetCallAdvisor::defaultCallSpec;
        this.actorResolver = null;
        this.metrics = metrics;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.order = order;
    }

    /**
     * Creates a budget advisor governed by {@link GuardedBudgetRouter}.
     */
    public AgentKitBudgetCallAdvisor(
            GuardedBudgetRouter guardedRouter,
            Function<ChatClientRequest, CallSpec> specResolver,
            Function<ChatClientRequest, ActorContext> actorResolver,
            AgentKitMetrics metrics,
            Clock clock) {
        this(guardedRouter, specResolver, actorResolver, metrics, clock, DEFAULT_ORDER);
    }

    /**
     * Creates a budget advisor governed by {@link GuardedBudgetRouter} with explicit execution order.
     */
    public AgentKitBudgetCallAdvisor(
            GuardedBudgetRouter guardedRouter,
            Function<ChatClientRequest, CallSpec> specResolver,
            Function<ChatClientRequest, ActorContext> actorResolver,
            AgentKitMetrics metrics,
            Clock clock,
            int order) {
        this.router = null;
        this.guardedRouter =
                Objects.requireNonNull(guardedRouter, "guardedRouter must not be null");
        this.specResolver =
                specResolver != null ? specResolver : AgentKitBudgetCallAdvisor::defaultCallSpec;
        this.actorResolver =
                actorResolver != null
                        ? actorResolver
                        : AgentKitBudgetCallAdvisor::defaultActorContext;
        this.metrics = metrics;
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.order = order;
    }

    @Override
    public String getName() {
        return "AgentKitBudgetCallAdvisor";
    }

    @Override
    public int getOrder() {
        return order;
    }

    @Override
    public ChatClientResponse adviseCall(
            ChatClientRequest chatClientRequest, CallAdvisorChain callAdvisorChain) {
        Objects.requireNonNull(chatClientRequest, "chatClientRequest must not be null");
        Objects.requireNonNull(callAdvisorChain, "callAdvisorChain must not be null");

        CallSpec spec = Objects.requireNonNull(
                specResolver.apply(chatClientRequest), "resolved CallSpec must not be null");

        GuardedRoutingDecision guardedDecision = null;
        RoutingDecision routing;
        if (guardedRouter != null) {
            ActorContext actor = Objects.requireNonNull(
                    actorResolver.apply(chatClientRequest),
                    "resolved ActorContext must not be null");
            guardedDecision =
                    guardedRouter.planCall(spec, actor.actorId(), actor.planId(), actor.scopeId());
            routing = guardedDecision.routing();
        } else {
            routing = router.planCall(spec);
        }

        if (metrics != null) {
            metrics.recordBudgetDecision(routing.action());
        }
        if (!isAdmitted(routing.action())) {
            throw new AgentKitBudgetException(routing);
        }

        long startNanos = System.nanoTime();
        ChatClientResponse response;
        try {
            response = callAdvisorChain.nextCall(chatClientRequest);
        } catch (RuntimeException ex) {
            ProviderError error = classifyError(ex);
            if (guardedRouter != null) {
                guardedRouter.recordError(guardedDecision, error);
            } else {
                router.recordError(routing.profile().profileId(), error, routing.reservationId());
            }
            throw ex;
        }

        long latencyMs = Math.max(0L, (System.nanoTime() - startNanos) / 1_000_000L);
        ActualUsage actual = buildActualUsage(response, routing, latencyMs);
        if (guardedRouter != null) {
            guardedRouter.recordOutcome(guardedDecision, spec, actual, null);
        } else {
            router.recordOutcome(
                    routing.profile().profileId(),
                    spec,
                    routing.estimate(),
                    actual,
                    null,
                    routing.reservationId(),
                    routing.effectiveThinkingLevel());
        }
        if (metrics != null) {
            metrics.recordUsage(routing.profile().profileId(), actual);
        }
        return response;
    }

    /**
     * Classifies a downstream Spring AI or transport exception into a canonical {@link ProviderError}.
     */
    public static ProviderError classifyError(Throwable error) {
        Objects.requireNonNull(error, "error must not be null");
        String message =
                error.getMessage() != null && !error.getMessage().isBlank()
                        ? error.getMessage()
                        : error.getClass().getSimpleName();
        String lower = (error.getClass().getSimpleName() + " " + message).toLowerCase(Locale.ROOT);

        if (hasCause(error, IOException.class)) {
            return ProviderError.of(ErrorKind.NETWORK, message);
        }
        if (lower.contains("402") || lower.contains("spend cap") || lower.contains("spend_cap")) {
            return ProviderError.builder(ErrorKind.FATAL_SPEND_CAP, message).statusCode(402).build();
        }
        if (lower.contains("429") || lower.contains("ratelimit") || lower.contains("rate limit")) {
            return ProviderError.builder(ErrorKind.TRANSIENT_RATE_LIMIT, message)
                    .statusCode(429)
                    .build();
        }
        if (lower.contains("401") || lower.contains("403") || lower.contains("auth")) {
            return ProviderError.builder(ErrorKind.AUTH_ERROR, message).statusCode(401).build();
        }
        if (lower.contains("404") || lower.contains("modelnotfound") || lower.contains("model not found")) {
            return ProviderError.builder(ErrorKind.MODEL_NOT_FOUND, message).statusCode(404).build();
        }
        if (lower.contains("400") || lower.contains("invalidrequest") || lower.contains("invalid request")) {
            return ProviderError.builder(ErrorKind.INVALID_REQUEST, message).statusCode(400).build();
        }
        if (lower.contains("timeout") || lower.contains("timed out")) {
            return ProviderError.of(ErrorKind.NETWORK, message);
        }
        return ProviderError.of(ErrorKind.PROVIDER_5XX, message);
    }

    private ActualUsage buildActualUsage(
            ChatClientResponse response, RoutingDecision routing, long latencyMs) {
        ChatResponse chatResponse = response != null ? response.chatResponse() : null;
        ChatResponseMetadata metadata = chatResponse != null ? chatResponse.getMetadata() : null;
        Usage usage = metadata != null ? metadata.getUsage() : null;

        int inputTokens =
                usage != null && usage.getPromptTokens() != null
                        ? Math.max(0, usage.getPromptTokens())
                        : 0;
        int outputTokens =
                usage != null && usage.getCompletionTokens() != null
                        ? Math.max(0, usage.getCompletionTokens())
                        : 0;
        int cachedTokens =
                usage != null && usage.getCacheReadInputTokens() != null
                        ? Math.max(0, toIntClamped(usage.getCacheReadInputTokens()))
                        : 0;
        double costUsd =
                CostCalculator.computeCostUsd(
                        routing.profile(), inputTokens, cachedTokens, outputTokens, 0);

        return ActualUsage.builder(inputTokens, outputTokens, clock.instant())
                .cachedInputTokens(cachedTokens)
                .costUsd(costUsd)
                .latencyMs(latencyMs)
                .build();
    }

    private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
        Throwable cursor = error;
        while (cursor != null) {
            if (type.isInstance(cursor)) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    private static int toIntClamped(long value) {
        if (value > Integer.MAX_VALUE) {
            return Integer.MAX_VALUE;
        }
        if (value < Integer.MIN_VALUE) {
            return Integer.MIN_VALUE;
        }
        return (int) value;
    }

    private static boolean isAdmitted(RoutingAction action) {
        return action == RoutingAction.ALLOW
                || action == RoutingAction.FALLBACK
                || action == RoutingAction.DOWNGRADE;
    }

    private static CallSpec defaultCallSpec(ChatClientRequest request) {
        Map<String, Object> ctx = request.context();
        String taskType = nonBlankString(ctx.get(CONTEXT_TASK_TYPE), "chat");
        Prompt prompt = request.prompt();

        StringBuilder systemText = new StringBuilder();
        for (SystemMessage sys : prompt.getSystemMessages()) {
            appendLine(systemText, sys.getText());
        }
        StringBuilder userText = new StringBuilder();
        for (UserMessage user : prompt.getUserMessages()) {
            appendLine(userText, user.getText());
        }
        if (userText.isEmpty() && prompt.getContents() != null) {
            userText.append(prompt.getContents());
        }
        return CallSpec.builder(taskType)
                .systemText(systemText.toString())
                .promptText(userText.toString())
                .build();
    }

    private static ActorContext defaultActorContext(ChatClientRequest request) {
        Map<String, Object> ctx = request.context();
        String actorId = nonBlankString(ctx.get(CONTEXT_ACTOR_ID), "default");
        String planId = optionalString(ctx.get(CONTEXT_PLAN_ID));
        String scopeId = optionalString(ctx.get(CONTEXT_SCOPE_ID));
        return new ActorContext(actorId, planId, scopeId);
    }

    private static String nonBlankString(Object value, String fallback) {
        if (value instanceof String s && !s.isBlank()) {
            return s;
        }
        return fallback;
    }

    private static String optionalString(Object value) {
        return (value instanceof String s && !s.isBlank()) ? s : null;
    }

    private static void appendLine(StringBuilder sb, String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        if (!sb.isEmpty()) {
            sb.append('\n');
        }
        sb.append(text);
    }

    /**
     * Actor, plan, and scope identifiers supplied to {@link GuardedBudgetRouter}.
     */
    public record ActorContext(String actorId, String planId, String scopeId) {

        public ActorContext {
            Objects.requireNonNull(actorId, "actorId must not be null");
        }
    }
}
