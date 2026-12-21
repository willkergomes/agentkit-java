package io.github.willkergomes.agentkit.langchain4j;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.exception.AuthenticationException;
import dev.langchain4j.exception.HttpException;
import dev.langchain4j.exception.InternalServerException;
import dev.langchain4j.exception.InvalidRequestException;
import dev.langchain4j.exception.ModelNotFoundException;
import dev.langchain4j.exception.RateLimitException;
import dev.langchain4j.exception.TimeoutException;
import dev.langchain4j.exception.UnresolvedModelServerException;
import dev.langchain4j.model.ModelProvider;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.listener.ChatModelListener;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.response.ChatResponse;
import dev.langchain4j.model.output.TokenUsage;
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
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

/**
 * Decorator over a LangChain4j {@link ChatModel} enforcing pre-flight {@link BudgetRouter}
 * or {@link GuardedBudgetRouter} admission control, actual token accounting, error classification,
 * pacer rollback on {@link ErrorKind#MODEL_NOT_FOUND}, and reservation release on failures.
 */
public final class AgentKitBudgetChatModel implements ChatModel {

    private final ChatModel delegate;
    private final BudgetRouter router;
    private final GuardedBudgetRouter guardedRouter;
    private final Function<ChatRequest, CallSpec> specResolver;
    private final Function<ChatRequest, ActorContext> actorResolver;
    private final Clock clock;

    /**
     * Creates a decorator governed by {@link BudgetRouter} with default request-to-spec mapping.
     */
    public AgentKitBudgetChatModel(ChatModel delegate, BudgetRouter router) {
        this(delegate, router, AgentKitBudgetChatModel::defaultCallSpec, Clock.systemUTC());
    }

    /**
     * Creates a decorator governed by {@link BudgetRouter} with a custom {@link CallSpec} resolver.
     */
    public AgentKitBudgetChatModel(
            ChatModel delegate,
            BudgetRouter router,
            Function<ChatRequest, CallSpec> specResolver) {
        this(delegate, router, specResolver, Clock.systemUTC());
    }

    /**
     * Creates a decorator governed by {@link BudgetRouter} with explicit {@link CallSpec} resolver and {@link Clock}.
     */
    public AgentKitBudgetChatModel(
            ChatModel delegate,
            BudgetRouter router,
            Function<ChatRequest, CallSpec> specResolver,
            Clock clock) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.router = Objects.requireNonNull(router, "router must not be null");
        this.guardedRouter = null;
        this.specResolver =
                specResolver != null ? specResolver : AgentKitBudgetChatModel::defaultCallSpec;
        this.actorResolver = null;
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    /**
     * Creates a decorator governed by {@link GuardedBudgetRouter} with actor-context resolution.
     */
    public AgentKitBudgetChatModel(
            ChatModel delegate,
            GuardedBudgetRouter guardedRouter,
            Function<ChatRequest, ActorContext> actorResolver) {
        this(
                delegate,
                guardedRouter,
                AgentKitBudgetChatModel::defaultCallSpec,
                actorResolver,
                Clock.systemUTC());
    }

    /**
     * Creates a decorator governed by {@link GuardedBudgetRouter} with explicit resolvers and {@link Clock}.
     */
    public AgentKitBudgetChatModel(
            ChatModel delegate,
            GuardedBudgetRouter guardedRouter,
            Function<ChatRequest, CallSpec> specResolver,
            Function<ChatRequest, ActorContext> actorResolver,
            Clock clock) {
        this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
        this.router = null;
        this.guardedRouter =
                Objects.requireNonNull(guardedRouter, "guardedRouter must not be null");
        this.specResolver =
                specResolver != null ? specResolver : AgentKitBudgetChatModel::defaultCallSpec;
        this.actorResolver =
                Objects.requireNonNull(actorResolver, "actorResolver must not be null");
        this.clock = clock != null ? clock : Clock.systemUTC();
    }

    @Override
    public ChatResponse doChat(ChatRequest request) {
        Objects.requireNonNull(request, "request must not be null");
        CallSpec spec = Objects.requireNonNull(
                specResolver.apply(request), "resolved CallSpec must not be null");

        GuardedRoutingDecision guardedDecision = null;
        RoutingDecision routing;
        if (guardedRouter != null) {
            ActorContext actor = Objects.requireNonNull(
                    actorResolver.apply(request), "resolved ActorContext must not be null");
            guardedDecision =
                    guardedRouter.planCall(spec, actor.actorId(), actor.planId(), actor.scopeId());
            routing = guardedDecision.routing();
        } else {
            routing = router.planCall(spec);
        }

        if (!isAdmitted(routing.action())) {
            throw new AgentKitBudgetRejectedException(routing);
        }

        long startNanos = System.nanoTime();
        ChatResponse response;
        try {
            response = delegate.chat(request);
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
        TokenUsage usage = response != null ? response.tokenUsage() : null;
        int inputTokens =
                usage != null && usage.inputTokenCount() != null
                        ? Math.max(0, usage.inputTokenCount())
                        : 0;
        int outputTokens =
                usage != null && usage.outputTokenCount() != null
                        ? Math.max(0, usage.outputTokenCount())
                        : 0;
        double costUsd =
                CostCalculator.computeCostUsd(routing.profile(), inputTokens, 0, outputTokens, 0);
        ActualUsage actual =
                ActualUsage.builder(inputTokens, outputTokens, clock.instant())
                        .costUsd(costUsd)
                        .latencyMs(latencyMs)
                        .build();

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
        return response;
    }

    @Override
    public ChatRequestParameters defaultRequestParameters() {
        return delegate.defaultRequestParameters();
    }

    @Override
    public List<ChatModelListener> listeners() {
        return delegate.listeners();
    }

    @Override
    public ModelProvider provider() {
        return delegate.provider();
    }

    @Override
    public Set<Capability> supportedCapabilities() {
        return delegate.supportedCapabilities();
    }

    /**
     * Classifies a LangChain4j or transport exception into a canonical {@link ProviderError}.
     */
    public static ProviderError classifyError(Throwable error) {
        Objects.requireNonNull(error, "error must not be null");
        String message =
                error.getMessage() != null && !error.getMessage().isBlank()
                        ? error.getMessage()
                        : error.getClass().getSimpleName();
        if (error instanceof ModelNotFoundException) {
            return ProviderError.builder(ErrorKind.MODEL_NOT_FOUND, message).statusCode(404).build();
        }
        if (error instanceof AuthenticationException) {
            return ProviderError.builder(ErrorKind.AUTH_ERROR, message).statusCode(401).build();
        }
        if (error instanceof RateLimitException) {
            return ProviderError.builder(ErrorKind.TRANSIENT_RATE_LIMIT, message)
                    .statusCode(429)
                    .build();
        }
        if (error instanceof InvalidRequestException) {
            return ProviderError.builder(ErrorKind.INVALID_REQUEST, message).statusCode(400).build();
        }
        if (error instanceof InternalServerException) {
            return ProviderError.builder(ErrorKind.PROVIDER_5XX, message).statusCode(500).build();
        }
        if (error instanceof TimeoutException || error instanceof UnresolvedModelServerException) {
            return ProviderError.of(ErrorKind.NETWORK, message);
        }
        if (error instanceof HttpException http) {
            int code = http.statusCode();
            return ProviderError.builder(kindForStatusCode(code), message).statusCode(code).build();
        }
        if (error instanceof IOException || error.getCause() instanceof IOException) {
            return ProviderError.of(ErrorKind.NETWORK, message);
        }
        return ProviderError.of(ErrorKind.PROVIDER_5XX, message);
    }

    private static ErrorKind kindForStatusCode(int statusCode) {
        if (statusCode == 401 || statusCode == 403) {
            return ErrorKind.AUTH_ERROR;
        }
        if (statusCode == 402) {
            return ErrorKind.FATAL_SPEND_CAP;
        }
        if (statusCode == 404) {
            return ErrorKind.MODEL_NOT_FOUND;
        }
        if (statusCode == 429) {
            return ErrorKind.TRANSIENT_RATE_LIMIT;
        }
        if (statusCode >= 400 && statusCode < 500) {
            return ErrorKind.INVALID_REQUEST;
        }
        if (statusCode >= 500) {
            return ErrorKind.PROVIDER_5XX;
        }
        return ErrorKind.NETWORK;
    }

    private static boolean isAdmitted(RoutingAction action) {
        return action == RoutingAction.ALLOW
                || action == RoutingAction.FALLBACK
                || action == RoutingAction.DOWNGRADE;
    }

    private static CallSpec defaultCallSpec(ChatRequest request) {
        StringBuilder systemText = new StringBuilder();
        StringBuilder promptText = new StringBuilder();
        for (ChatMessage message : request.messages()) {
            if (message instanceof SystemMessage sys) {
                appendLine(systemText, sys.text());
            } else if (message instanceof UserMessage user) {
                appendLine(promptText, extractUserText(user));
            } else {
                appendLine(promptText, message.type().name());
            }
        }
        return CallSpec.builder("chat")
                .systemText(systemText.toString())
                .promptText(promptText.toString())
                .expectedOutputTokens(request.maxOutputTokens())
                .build();
    }

    private static String extractUserText(UserMessage user) {
        if (user.hasSingleText()) {
            return user.singleText();
        }
        StringBuilder sb = new StringBuilder();
        for (Content content : user.contents()) {
            if (content instanceof TextContent textContent) {
                appendLine(sb, textContent.text());
            }
        }
        return sb.toString();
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
