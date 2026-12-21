package io.github.willkergomes.agentkit.quarkus.runtime;

import io.github.willkergomes.agentkit.budget.CircuitBreaker;
import io.github.willkergomes.agentkit.budget.CircuitBreakerConfig;
import io.github.willkergomes.agentkit.budget.InMemoryQuotaLedger;
import io.github.willkergomes.agentkit.budget.QuotaLedger;
import io.github.willkergomes.agentkit.budget.RouterConfig;
import io.github.willkergomes.agentkit.langchain4j.AgentKitInputGuardrail;
import io.github.willkergomes.agentkit.safety.GuardConfig;
import io.github.willkergomes.agentkit.safety.InputGuard;
import io.github.willkergomes.agentkit.structured.JsonCodec;
import io.github.willkergomes.agentkit.structured.JsonCodecs;
import io.github.willkergomes.agentkit.structured.RepairConfig;
import io.quarkus.arc.DefaultBean;
import io.quarkus.arc.properties.IfBuildProperty;
import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import java.time.Clock;

/**
 * CDI producer wiring AgentKit safety, FinOps budget, structured output, and LangChain4j beans.
 */
@ApplicationScoped
public class AgentKitProducer {

    private final AgentKitConfig config;

    @Inject
    public AgentKitProducer(AgentKitConfig config) {
        this.config = config;
    }

    @Produces
    @DefaultBean
    @Singleton
    public Clock clock() {
        return Clock.systemUTC();
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(name = "agentkit.safety.enabled", stringValue = "true", enableIfMissing = true)
    public GuardConfig guardConfig() {
        return config.safety().toGuardConfig();
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(name = "agentkit.safety.enabled", stringValue = "true", enableIfMissing = true)
    public InputGuard inputGuard(GuardConfig guardConfig) {
        return new InputGuard(guardConfig);
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(name = "agentkit.safety.enabled", stringValue = "true", enableIfMissing = true)
    public AgentKitInputGuardrail agentKitInputGuardrail(InputGuard inputGuard) {
        return new AgentKitInputGuardrail(inputGuard);
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(name = "agentkit.budget.enabled", stringValue = "true", enableIfMissing = false)
    public QuotaLedger quotaLedger(Clock clock) {
        return new InMemoryQuotaLedger(clock, config.budget().headerMode());
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(name = "agentkit.budget.enabled", stringValue = "true", enableIfMissing = false)
    public RouterConfig routerConfig() {
        return config.budget().toRouterConfig();
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(name = "agentkit.budget.enabled", stringValue = "true", enableIfMissing = false)
    public CircuitBreaker circuitBreaker(QuotaLedger quotaLedger, Clock clock) {
        return new CircuitBreaker(quotaLedger, CircuitBreakerConfig.defaults(), clock);
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(
            name = "agentkit.structured.enabled",
            stringValue = "true",
            enableIfMissing = true)
    public JsonCodec jsonCodec() {
        return JsonCodecs.defaultCodec();
    }

    @Produces
    @DefaultBean
    @Singleton
    @IfBuildProperty(
            name = "agentkit.structured.enabled",
            stringValue = "true",
            enableIfMissing = true)
    public RepairConfig repairConfig() {
        return config.structured().toRepairConfig();
    }
}
