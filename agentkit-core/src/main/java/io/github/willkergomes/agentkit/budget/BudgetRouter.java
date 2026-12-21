package io.github.willkergomes.agentkit.budget;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Pre-flight admission control and multi-account/model router executing zero provider I/O.
 */
public final class BudgetRouter {

    private final ReentrantLock lock = new ReentrantLock();
    private final List<AccountProfile> profiles;
    private final Map<String, AccountProfile> profileMap;
    private final QuotaLedger ledger;
    private final TokenEstimator estimator;
    private final CircuitBreaker circuitBreaker;
    private final RouterConfig config;
    private final Clock clock;
    private final QuotaPacer pacer;

    public BudgetRouter(List<AccountProfile> profiles, QuotaLedger ledger) {
        this(profiles, ledger, new DefaultTokenEstimator(), null, RouterConfig.defaults(), Clock.systemUTC());
    }

    public BudgetRouter(
            List<AccountProfile> profiles,
            QuotaLedger ledger,
            TokenEstimator estimator,
            CircuitBreaker circuitBreaker,
            RouterConfig config,
            Clock clock) {
        Objects.requireNonNull(profiles, "profiles must not be null");
        this.ledger = Objects.requireNonNull(ledger, "ledger must not be null");
        this.estimator = estimator != null ? estimator : new DefaultTokenEstimator();
        this.config = config != null ? config : RouterConfig.defaults();
        this.clock = clock != null ? clock : Clock.systemUTC();
        this.circuitBreaker = circuitBreaker != null
                ? circuitBreaker
                : new CircuitBreaker(ledger, CircuitBreakerConfig.defaults(), this.clock);
        this.pacer = new QuotaPacer(this.config.minInterval());

        this.profiles = profiles.stream()
                .sorted(Comparator.comparingInt(AccountProfile::priority).thenComparing(AccountProfile::profileId))
                .toList();
        Map<String, AccountProfile> map = new HashMap<>();
        for (AccountProfile p : this.profiles) {
            map.put(p.profileId(), p);
        }
        this.profileMap = Map.copyOf(map);
    }

    public List<AccountProfile> profiles() {
        return profiles;
    }

    public QuotaLedger ledger() {
        return ledger;
    }

    public TokenEstimator estimator() {
        return estimator;
    }

    public CircuitBreaker circuitBreaker() {
        return circuitBreaker;
    }

    public RouterConfig config() {
        return config;
    }

    public RoutingDecision planCall(CallSpec spec) {
        Objects.requireNonNull(spec, "spec must not be null");
        lock.lock();
        try {
            Instant now = clock.instant();
            double pacerWait = pacer.waitSeconds(now);
            if (pacerWait > 0.0) {
                return new RoutingDecision(
                        RoutingAction.WAIT, null, null, pacerWait, null, null,
                        "quota_pacer: min_interval not elapsed", List.of());
            }

            List<RoutingDecision.RejectedProfile> rejected = new ArrayList<>();
            List<WaitCandidate> waitCandidates = new ArrayList<>();
            AccountProfile batchProfile = null;
            WaitCandidate firstTierWait = null;

            Modality modality = spec.modality();
            List<AccountProfile> enabledProfiles = profiles.stream()
                    .filter(AccountProfile::enabled)
                    .sorted(Comparator.comparingInt((AccountProfile p) -> p.priorityFor(modality))
                            .thenComparing(AccountProfile::profileId))
                    .toList();
            String preferredProfileId = enabledProfiles.isEmpty() ? null : enabledProfiles.get(0).profileId();
            double maxWaitSec = config.maxWait().toMillis() / 1000.0;

            for (AccountProfile profile : enabledProfiles) {
                if (config.rateLimitPolicy() == RateLimitPolicy.SAME_TIER_FALLBACK_THEN_WAIT
                        && firstTierWait != null
                        && profile.tier() != firstTierWait.profile().tier()
                        && firstTierWait.waitSeconds() <= maxWaitSec) {
                    return buildWaitDecision(firstTierWait, rejected);
                }

                String capErr = checkCapabilities(profile, spec);
                if (capErr != null) {
                    rejected.add(new RoutingDecision.RejectedProfile(profile.profileId(), capErr));
                    continue;
                }

                if (!circuitBreaker.isAvailable(profile.profileId())) {
                    BreakerStatus status = circuitBreaker.getStatus(profile.profileId());
                    rejected.add(new RoutingDecision.RejectedProfile(
                            profile.profileId(), "breaker_open:" + status.reason()));
                    continue;
                }

                ThinkingLevel effectiveLevel = spec.thinkingLevel();
                TokenEstimate estimate = estimateFor(profile, spec);

                if (estimate.worstCaseTotalTokens() > profile.contextWindow()) {
                    rejected.add(new RoutingDecision.RejectedProfile(
                            profile.profileId(),
                            "context_window_exceeded:" + estimate.worstCaseTotalTokens()
                                    + ">" + profile.contextWindow()));
                    continue;
                }

                if (batchProfile == null && profile.supportsBatchApi()) {
                    batchProfile = profile;
                }

                UsageSnapshot usage = ledger.getUsage(profile, now);

                boolean downgraded = false;
                boolean costExceeded = spec.maxCostUsd() != null && estimate.estimatedCostUsd() > spec.maxCostUsd();
                String budgetErr = checkDailyAndBudget(profile, estimate, usage);

                if (costExceeded || budgetErr != null) {
                    DowngradeOutcome dg = tryDowngradeForCost(profile, spec, usage);
                    if (dg != null) {
                        effectiveLevel = dg.level();
                        estimate = dg.estimate();
                        downgraded = true;
                    } else {
                        String reason = (costExceeded && spec.maxCostUsd() != null)
                                ? String.format("max_cost_exceeded:%.6f>%.6f",
                                        estimate.estimatedCostUsd(), spec.maxCostUsd())
                                : (budgetErr != null ? budgetErr : "budget_exceeded");
                        rejected.add(new RoutingDecision.RejectedProfile(profile.profileId(), reason));
                        continue;
                    }
                }

                MinuteCheck minuteCheck = checkMinuteLimits(profile, estimate, usage, now);
                if (minuteCheck.blocked()) {
                    WaitCandidate cand = new WaitCandidate(
                            profile, estimate, minuteCheck.waitSeconds(), effectiveLevel, minuteCheck.reason());
                    rejected.add(new RoutingDecision.RejectedProfile(
                            profile.profileId(),
                            String.format("%s:wait=%.1fs", minuteCheck.reason(), minuteCheck.waitSeconds())));
                    waitCandidates.add(cand);

                    if (config.rateLimitPolicy() == RateLimitPolicy.WAIT
                            && minuteCheck.waitSeconds() <= maxWaitSec) {
                        return buildWaitDecision(cand, rejected);
                    }
                    if (config.rateLimitPolicy() == RateLimitPolicy.SAME_TIER_FALLBACK_THEN_WAIT) {
                        if (firstTierWait == null
                                || (profile.tier() == firstTierWait.profile().tier()
                                        && minuteCheck.waitSeconds() < firstTierWait.waitSeconds())) {
                            firstTierWait = cand;
                        }
                    }
                    continue;
                }

                RoutingAction action;
                String reason;
                if (downgraded) {
                    action = RoutingAction.DOWNGRADE;
                    reason = "Downgraded thinkingLevel " + spec.thinkingLevel() + "->" + effectiveLevel
                            + " on " + profile.profileId() + " to stay within cost/budget limit";
                } else if (!profile.profileId().equals(preferredProfileId)) {
                    action = RoutingAction.FALLBACK;
                    reason = "Selected fallback profile " + profile.profileId() + " (" + profile.tier() + ")";
                } else {
                    action = RoutingAction.ALLOW;
                    reason = "Admitted on preferred profile " + profile.profileId();
                }

                return finalizeAllow(action, profile, estimate, effectiveLevel, now, reason, rejected);
            }

            WaitCandidate bestWait = null;
            for (WaitCandidate cand : waitCandidates) {
                if (cand.waitSeconds() <= maxWaitSec
                        && (bestWait == null || cand.waitSeconds() < bestWait.waitSeconds())) {
                    bestWait = cand;
                }
            }
            if (bestWait != null) {
                return buildWaitDecision(bestWait, rejected);
            }

            if (spec.allowBatchDefer() && batchProfile != null) {
                return new RoutingDecision(
                        RoutingAction.DEFER_BATCH, batchProfile, null, 0.0, null, null,
                        "No synchronous profile within cost/quota limits; defer to batch API", rejected);
            }

            return new RoutingDecision(
                    RoutingAction.DENY, null, null, 0.0, null, null,
                    "No eligible profile available within capability, quota, or cost constraints", rejected);
        } finally {
            lock.unlock();
        }
    }

    public void recordOutcome(
            String profileId,
            CallSpec spec,
            TokenEstimate estimate,
            ActualUsage usage,
            RateLimitSnapshot rateLimits,
            String reservationId,
            ThinkingLevel effectiveThinkingLevel) {
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(spec, "spec must not be null");
        Objects.requireNonNull(estimate, "estimate must not be null");
        Objects.requireNonNull(usage, "usage must not be null");

        AccountProfile profile = profileMap.get(profileId);
        if (profile == null) {
            throw new IllegalArgumentException("Unknown profileId: " + profileId);
        }
        CallSpec recordedSpec = (effectiveThinkingLevel != null && effectiveThinkingLevel != spec.thinkingLevel())
                ? spec.withThinkingLevel(effectiveThinkingLevel)
                : spec;
        ledger.recordCall(profile, recordedSpec, estimate, usage, rateLimits, reservationId);
        circuitBreaker.recordSuccess(profileId);
    }

    public BreakerStatus recordError(String profileId, ProviderError error, String reservationId) {
        Objects.requireNonNull(profileId, "profileId must not be null");
        Objects.requireNonNull(error, "error must not be null");

        if (reservationId != null && !reservationId.isEmpty()) {
            ledger.releaseReservation(reservationId);
        }
        AccountProfile profile = profileMap.get(profileId);
        if (profile == null) {
            throw new IllegalArgumentException("Unknown profileId: " + profileId);
        }
        if (error.rateLimits() != null) {
            ledger.reconcileHeaders(profile, error.rateLimits(), clock.instant());
        }
        if (error.kind() == ErrorKind.MODEL_NOT_FOUND) {
            pacer.rollback();
        }
        BreakerStatus status = circuitBreaker.recordError(profile, error);
        String gid = profile.quotaGroupId();

        if (error.kind() == ErrorKind.FATAL_SPEND_CAP) {
            for (AccountProfile sib : profiles) {
                if (sib.profileId().equals(profile.profileId())) {
                    continue;
                }
                boolean sameAcct = sib.provider().equals(profile.provider())
                        && sib.accountId().equals(profile.accountId());
                boolean sameGroup = gid != null && !gid.isEmpty() && gid.equals(sib.quotaGroupId());
                if (sameAcct || sameGroup) {
                    circuitBreaker.recordError(sib, error);
                }
            }
        } else if (error.kind() == ErrorKind.FATAL_QUOTA_DAILY
                && config.propagateGroupDailyQuota()
                && gid != null
                && !gid.isEmpty()) {
            for (AccountProfile sib : profiles) {
                if (!sib.profileId().equals(profile.profileId()) && gid.equals(sib.quotaGroupId())) {
                    circuitBreaker.recordError(sib, error);
                }
            }
        }
        return status;
    }

    private Integer effectiveRemaining(
            Integer limit, double safetyMargin, int used, int reserved, Integer headerRemaining) {
        Integer localRem = null;
        if (limit != null) {
            int safeCap = Math.max(0, (int) Math.floor(limit * safetyMargin));
            localRem = Math.max(0, safeCap - used - reserved);
        }

        HeaderMode mode = ledger.headerMode();
        if (mode == HeaderMode.IGNORE || headerRemaining == null) {
            return localRem;
        }
        int hdrRem = Math.max(0, headerRemaining - reserved);
        if (mode == HeaderMode.AUTHORITATIVE || localRem == null) {
            return hdrRem;
        }
        return Math.min(localRem, hdrRem);
    }

    private TokenEstimate estimateFor(AccountProfile profile, CallSpec spec) {
        CalibrationStats cal = ledger.getCalibration(
                profile.provider(), profile.model(), spec.taskType(), spec.thinkingLevel());
        return estimator.estimate(spec, profile, cal);
    }

    private static String checkCapabilities(AccountProfile profile, CallSpec spec) {
        boolean needsVision = spec.requiresVision()
                || spec.mediaItems().stream().anyMatch(m -> m.kind() == MediaKind.IMAGE);
        boolean needsVideo = spec.requiresVideo()
                || spec.mediaItems().stream().anyMatch(m -> m.kind() == MediaKind.VIDEO);
        if (needsVision && !profile.supportsVision()) {
            return "missing_capability:vision";
        }
        if (needsVideo && !profile.supportsVideo()) {
            return "missing_capability:video";
        }
        return null;
    }

    private String checkDailyAndBudget(AccountProfile profile, TokenEstimate estimate, UsageSnapshot usage) {
        Integer remRpd = effectiveRemaining(
                profile.rpd(), profile.safetyMargin(), usage.requestsToday(),
                usage.reservedRequestsMinute(), usage.headerRemainingRpd());
        if (remRpd != null && remRpd < 1) {
            return "rpd_exhausted";
        }

        Integer remTpd = effectiveRemaining(
                profile.tpd(), profile.safetyMargin(), usage.tokensToday(),
                usage.reservedTokensMinute(), usage.headerRemainingTpd());
        if (remTpd != null && remTpd < estimate.worstCaseTotalTokens()) {
            return "tpd_exhausted";
        }

        if (profile.dailyBudgetUsd() != null) {
            double safeDaily = profile.dailyBudgetUsd() * profile.safetyMargin();
            double projected = usage.spendTodayUsd() + usage.reservedCostUsd() + estimate.estimatedCostUsd();
            if (projected > safeDaily) {
                return String.format("daily_budget_exceeded:%.6f>%.6f", projected, safeDaily);
            }
        }

        if (profile.monthlyBudgetUsd() != null) {
            double safeMonthly = profile.monthlyBudgetUsd() * profile.safetyMargin();
            double projected = usage.spendMonthUsd() + usage.reservedCostUsd() + estimate.estimatedCostUsd();
            if (projected > safeMonthly) {
                return String.format("monthly_budget_exceeded:%.6f>%.6f", projected, safeMonthly);
            }
        }
        return null;
    }

    private MinuteCheck checkMinuteLimits(
            AccountProfile profile, TokenEstimate estimate, UsageSnapshot usage, Instant now) {
        Integer remRpm = effectiveRemaining(
                profile.rpm(), profile.safetyMargin(), usage.requestsLastMinute(),
                usage.reservedRequestsMinute(), usage.headerRemainingRpm());
        boolean rpmBlocked = remRpm != null && remRpm < 1;

        Integer remTpm = effectiveRemaining(
                profile.tpm(), profile.safetyMargin(), usage.tokensLastMinute(),
                usage.reservedTokensMinute(), usage.headerRemainingTpm());
        boolean tpmBlocked = remTpm != null && remTpm < estimate.worstCaseTotalTokens();

        if (!rpmBlocked && !tpmBlocked) {
            return new MinuteCheck(false, 0.0, "");
        }

        String reason = rpmBlocked ? "rpm_saturated" : "tpm_saturated";
        double waitSec;
        if (usage.headerResetAtUtc() != null && usage.headerResetAtUtc().isAfter(now)) {
            waitSec = Duration.between(now, usage.headerResetAtUtc()).toMillis() / 1000.0;
        } else if (usage.oldestMinuteEventUtc() != null) {
            waitSec = Duration.between(now, usage.oldestMinuteEventUtc().plusSeconds(60)).toMillis() / 1000.0;
        } else {
            waitSec = 60.0;
        }
        return new MinuteCheck(true, Math.max(0.5, waitSec), reason);
    }

    private DowngradeOutcome tryDowngradeForCost(
            AccountProfile profile, CallSpec spec, UsageSnapshot usage) {
        if (!config.enableThinkingDowngrade()
                || !spec.allowDowngrade()
                || !profile.supportsThinking()
                || spec.thinkingLevel() == ThinkingLevel.NONE) {
            return null;
        }

        List<ThinkingLevel> order = config.thinkingFallbackOrder();
        int idx = order.indexOf(spec.thinkingLevel());
        if (idx < 0) {
            return null;
        }
        for (int i = idx + 1; i < order.size(); i++) {
            ThinkingLevel level = order.get(i);
            CallSpec candidateSpec = spec.withThinkingLevel(level);
            TokenEstimate est = estimateFor(profile, candidateSpec);
            if (est.worstCaseTotalTokens() > profile.contextWindow()) {
                continue;
            }
            if (spec.maxCostUsd() != null && est.estimatedCostUsd() > spec.maxCostUsd()) {
                continue;
            }
            if (checkDailyAndBudget(profile, est, usage) != null) {
                continue;
            }
            return new DowngradeOutcome(level, est);
        }
        return null;
    }

    private RoutingDecision finalizeAllow(
            RoutingAction action,
            AccountProfile profile,
            TokenEstimate estimate,
            ThinkingLevel thinkingLevel,
            Instant now,
            String reason,
            List<RoutingDecision.RejectedProfile> rejected) {
        String reservationId = null;
        if (config.reserveOnAllow()) {
            reservationId = ledger.reserve(profile, estimate, config.reservationTtl(), now);
        }
        pacer.markDispatched(now);
        return new RoutingDecision(
                action, profile, estimate, 0.0, thinkingLevel, reservationId, reason, rejected);
    }

    private static RoutingDecision buildWaitDecision(
            WaitCandidate candidate, List<RoutingDecision.RejectedProfile> rejected) {
        double rounded = Math.round(candidate.waitSeconds() * 1000.0) / 1000.0;
        return new RoutingDecision(
                RoutingAction.WAIT, candidate.profile(), candidate.estimate(), rounded,
                candidate.thinkingLevel(), null,
                String.format("%s; wait %.1fs", candidate.reason(), candidate.waitSeconds()), rejected);
    }

    private record WaitCandidate(
            AccountProfile profile, TokenEstimate estimate, double waitSeconds,
            ThinkingLevel thinkingLevel, String reason) {}

    private record MinuteCheck(boolean blocked, double waitSeconds, String reason) {}

    private record DowngradeOutcome(ThinkingLevel level, TokenEstimate estimate) {}
}
