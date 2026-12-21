package io.github.willkergomes.agentkit.budget;

import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;

/**
 * Config-driven registry mapping plan IDs to {@link ActorQuotaPolicy} definitions.
 */
public final class PlanRegistry {

    private final Map<String, ActorQuotaPolicy> plans;
    private final String defaultPlanId;

    public PlanRegistry(Map<String, ActorQuotaPolicy> plans, String defaultPlanId) {
        Objects.requireNonNull(plans, "plans must not be null");
        Objects.requireNonNull(defaultPlanId, "defaultPlanId must not be null");
        if (!plans.containsKey(defaultPlanId)) {
            throw new IllegalArgumentException(
                    "defaultPlanId '" + defaultPlanId + "' not found in plans: " + plans.keySet());
        }
        this.plans = Map.copyOf(plans);
        this.defaultPlanId = defaultPlanId;
    }

    public Map<String, ActorQuotaPolicy> plans() {
        return plans;
    }

    public String defaultPlanId() {
        return defaultPlanId;
    }

    public ActorQuotaPolicy resolve(String planId) {
        if (planId == null) {
            return plans.get(defaultPlanId);
        }
        return plans.getOrDefault(planId, plans.get(defaultPlanId));
    }

    public ActorQuotaPolicy resolveStrict(String planId) {
        if (planId == null) {
            return plans.get(defaultPlanId);
        }
        ActorQuotaPolicy policy = plans.get(planId);
        if (policy == null) {
            throw new NoSuchElementException("Unknown planId: " + planId);
        }
        return policy;
    }
}
