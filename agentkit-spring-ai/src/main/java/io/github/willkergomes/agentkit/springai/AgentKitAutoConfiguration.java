package io.github.willkergomes.agentkit.springai;

import io.github.willkergomes.agentkit.budget.AccountProfile;
import io.github.willkergomes.agentkit.budget.BudgetRouter;
import io.github.willkergomes.agentkit.budget.CircuitBreaker;
import io.github.willkergomes.agentkit.budget.CircuitBreakerConfig;
import io.github.willkergomes.agentkit.budget.DefaultTokenEstimator;
import io.github.willkergomes.agentkit.budget.GuardedBudgetRouter;
import io.github.willkergomes.agentkit.budget.InMemoryQuotaLedger;
import io.github.willkergomes.agentkit.budget.QuotaLedger;
import io.github.willkergomes.agentkit.budget.RouterConfig;
import io.github.willkergomes.agentkit.safety.GuardConfig;
import io.github.willkergomes.agentkit.safety.InputGuard;
import io.github.willkergomes.agentkit.structured.JsonCodec;
import io.github.willkergomes.agentkit.structured.RepairConfig;
import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.json.JsonMapper;

/**
 * Spring Boot 4 auto-configuration wiring AgentKit safety, FinOps budget, structured output,
 * Jackson 3 {@link JsonCodec}, and optional Micrometer metrics.
 */
@AutoConfiguration
@EnableConfigurationProperties(AgentKitProperties.class)
public class AgentKitAutoConfiguration {

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    static class MetricsConfiguration {

        @Bean
        @ConditionalOnBean(MeterRegistry.class)
        @ConditionalOnMissingBean
        AgentKitMetrics agentKitMetrics(MeterRegistry meterRegistry) {
            return new AgentKitMetrics(meterRegistry);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(
            prefix = "agentkit.safety",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    static class SafetyConfiguration {

        @Bean
        @ConditionalOnMissingBean
        GuardConfig agentKitGuardConfig(AgentKitProperties properties) {
            return properties.getSafety().toGuardConfig();
        }

        @Bean
        @ConditionalOnMissingBean
        InputGuard agentKitInputGuard(GuardConfig guardConfig) {
            return new InputGuard(guardConfig);
        }

        @Bean
        @ConditionalOnMissingBean
        AgentKitSafetyCallAdvisor agentKitSafetyCallAdvisor(
                InputGuard inputGuard, ObjectProvider<AgentKitMetrics> metricsProvider) {
            return new AgentKitSafetyCallAdvisor(inputGuard, metricsProvider.getIfAvailable());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(
            prefix = "agentkit.budget",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = false)
    static class BudgetConfiguration {

        @Bean
        @ConditionalOnMissingBean
        QuotaLedger agentKitQuotaLedger(
                AgentKitProperties properties, ObjectProvider<Clock> clockProvider) {
            Clock clock = clockProvider.getIfAvailable(Clock::systemUTC);
            return new InMemoryQuotaLedger(clock, properties.getBudget().getHeaderMode());
        }

        @Bean
        @ConditionalOnMissingBean
        CircuitBreaker agentKitCircuitBreaker(
                QuotaLedger quotaLedger, ObjectProvider<Clock> clockProvider) {
            Clock clock = clockProvider.getIfAvailable(Clock::systemUTC);
            return new CircuitBreaker(quotaLedger, CircuitBreakerConfig.defaults(), clock);
        }

        @Bean
        @ConditionalOnMissingBean
        RouterConfig agentKitRouterConfig(AgentKitProperties properties) {
            return properties.getBudget().toRouterConfig();
        }

        @Bean
        @ConditionalOnMissingBean
        BudgetRouter agentKitBudgetRouter(
                ObjectProvider<AccountProfile> profileBeans,
                QuotaLedger quotaLedger,
                CircuitBreaker circuitBreaker,
                RouterConfig routerConfig,
                ObjectProvider<Clock> clockProvider) {
            List<AccountProfile> profiles = profileBeans.orderedStream().toList();
            Clock clock = clockProvider.getIfAvailable(Clock::systemUTC);
            return new BudgetRouter(
                    profiles,
                    quotaLedger,
                    new DefaultTokenEstimator(),
                    circuitBreaker,
                    routerConfig,
                    clock);
        }

        @Bean
        @ConditionalOnMissingBean
        AgentKitBudgetCallAdvisor agentKitBudgetCallAdvisor(
                BudgetRouter budgetRouter,
                ObjectProvider<GuardedBudgetRouter> guardedRouterProvider,
                ObjectProvider<AgentKitMetrics> metricsProvider,
                ObjectProvider<Clock> clockProvider) {
            GuardedBudgetRouter guarded = guardedRouterProvider.getIfAvailable();
            AgentKitMetrics metrics = metricsProvider.getIfAvailable();
            Clock clock = clockProvider.getIfAvailable(Clock::systemUTC);
            if (guarded != null) {
                return new AgentKitBudgetCallAdvisor(guarded, null, null, metrics, clock);
            }
            return new AgentKitBudgetCallAdvisor(budgetRouter, null, metrics, clock);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(
            prefix = "agentkit.structured",
            name = "enabled",
            havingValue = "true",
            matchIfMissing = true)
    static class StructuredConfiguration {

        @Bean
        @ConditionalOnMissingBean
        RepairConfig agentKitRepairConfig(AgentKitProperties properties) {
            return properties.getStructured().toRepairConfig();
        }

        @Configuration(proxyBeanMethods = false)
        @ConditionalOnClass(name = "tools.jackson.databind.json.JsonMapper")
        static class Jackson3CodecConfiguration {

            @Bean
            @ConditionalOnBean(JsonMapper.class)
            @ConditionalOnMissingBean(JsonCodec.class)
            JsonCodec agentKitJackson3JsonCodec(JsonMapper jsonMapper) {
                return new Jackson3JsonCodec(jsonMapper);
            }
        }
    }
}
