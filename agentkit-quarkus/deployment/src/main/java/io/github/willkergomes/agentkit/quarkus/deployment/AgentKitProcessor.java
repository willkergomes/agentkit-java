package io.github.willkergomes.agentkit.quarkus.deployment;

import io.github.willkergomes.agentkit.budget.AccountProfile;
import io.github.willkergomes.agentkit.budget.ActorQuotaDecision;
import io.github.willkergomes.agentkit.budget.ActorQuotaPolicy;
import io.github.willkergomes.agentkit.budget.ActorUsageSnapshot;
import io.github.willkergomes.agentkit.budget.ActualUsage;
import io.github.willkergomes.agentkit.budget.BreakerStatus;
import io.github.willkergomes.agentkit.budget.CalibrationStats;
import io.github.willkergomes.agentkit.budget.CallSpec;
import io.github.willkergomes.agentkit.budget.CircuitBreakerConfig;
import io.github.willkergomes.agentkit.budget.CircuitState;
import io.github.willkergomes.agentkit.budget.ErrorKind;
import io.github.willkergomes.agentkit.budget.GuardedRoutingDecision;
import io.github.willkergomes.agentkit.budget.MediaItem;
import io.github.willkergomes.agentkit.budget.ProviderError;
import io.github.willkergomes.agentkit.budget.RateLimitSnapshot;
import io.github.willkergomes.agentkit.budget.RouterConfig;
import io.github.willkergomes.agentkit.budget.RoutingAction;
import io.github.willkergomes.agentkit.budget.RoutingDecision;
import io.github.willkergomes.agentkit.budget.TokenEstimate;
import io.github.willkergomes.agentkit.budget.UsageSnapshot;
import io.github.willkergomes.agentkit.json.jackson.JacksonJsonCodec;
import io.github.willkergomes.agentkit.quarkus.runtime.AgentKitProducer;
import io.github.willkergomes.agentkit.safety.GuardConfig;
import io.github.willkergomes.agentkit.safety.GuardRejectionReason;
import io.github.willkergomes.agentkit.safety.GuardResult;
import io.github.willkergomes.agentkit.safety.RedactionResult;
import io.github.willkergomes.agentkit.structured.ChatMessage;
import io.github.willkergomes.agentkit.structured.DialogueConfig;
import io.github.willkergomes.agentkit.structured.DialogueState;
import io.github.willkergomes.agentkit.structured.DialogueStatus;
import io.github.willkergomes.agentkit.structured.DialogueTurnResult;
import io.github.willkergomes.agentkit.structured.LocalIntentResult;
import io.github.willkergomes.agentkit.structured.PipelineResult;
import io.github.willkergomes.agentkit.structured.RepairAttempt;
import io.github.willkergomes.agentkit.structured.RepairConfig;
import io.github.willkergomes.agentkit.structured.RepairResponse;
import io.github.willkergomes.agentkit.structured.RepairStage;
import io.github.willkergomes.agentkit.structured.SimpleJsonCodec;
import io.github.willkergomes.agentkit.structured.VerificationResult;
import io.quarkus.arc.deployment.AdditionalBeanBuildItem;
import io.quarkus.deployment.annotations.BuildStep;
import io.quarkus.deployment.builditem.FeatureBuildItem;
import io.quarkus.deployment.builditem.IndexDependencyBuildItem;
import io.quarkus.deployment.builditem.nativeimage.ReflectiveClassBuildItem;

/**
 * Quarkus build-time processor registering AgentKit feature metadata, CDI producers,
 * and GraalVM Native Image reflection metadata.
 */
public class AgentKitProcessor {

    public static final String FEATURE = "agentkit";

    @BuildStep
    public FeatureBuildItem feature() {
        return new FeatureBuildItem(FEATURE);
    }

    @BuildStep
    public IndexDependencyBuildItem indexRuntimeDependency() {
        return new IndexDependencyBuildItem("io.github.willkergomes.agentkit", "agentkit-quarkus");
    }

    @BuildStep
    public AdditionalBeanBuildItem registerAdditionalBeans() {
        return AdditionalBeanBuildItem.unremovableOf(AgentKitProducer.class);
    }

    @BuildStep
    public ReflectiveClassBuildItem registerReflectiveClasses() {
        return ReflectiveClassBuildItem.builder(
                        GuardConfig.class,
                        GuardResult.Allowed.class,
                        GuardResult.Rejected.class,
                        GuardRejectionReason.class,
                        RedactionResult.class,
                        AccountProfile.class,
                        ActorQuotaDecision.class,
                        ActorQuotaPolicy.class,
                        ActorUsageSnapshot.class,
                        ActualUsage.class,
                        BreakerStatus.class,
                        CalibrationStats.class,
                        CallSpec.class,
                        CircuitBreakerConfig.class,
                        CircuitState.class,
                        ErrorKind.class,
                        GuardedRoutingDecision.class,
                        MediaItem.class,
                        ProviderError.class,
                        RateLimitSnapshot.class,
                        RouterConfig.class,
                        RoutingAction.class,
                        RoutingDecision.class,
                        TokenEstimate.class,
                        UsageSnapshot.class,
                        ChatMessage.class,
                        DialogueConfig.class,
                        DialogueState.class,
                        DialogueStatus.class,
                        DialogueTurnResult.class,
                        LocalIntentResult.class,
                        PipelineResult.class,
                        RepairAttempt.class,
                        RepairConfig.class,
                        RepairResponse.class,
                        RepairStage.class,
                        VerificationResult.class,
                        SimpleJsonCodec.class,
                        JacksonJsonCodec.class)
                .constructors()
                .methods()
                .fields()
                .reason("AgentKit core records, enums, and JsonCodec ServiceLoader providers")
                .build();
    }
}
