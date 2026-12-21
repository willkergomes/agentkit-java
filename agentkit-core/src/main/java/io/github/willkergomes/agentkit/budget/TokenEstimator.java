package io.github.willkergomes.agentkit.budget;

/**
 * SPI for pre-flight token and worst-case cost estimation.
 */
public interface TokenEstimator {

    TokenEstimate estimate(
            CallSpec spec, AccountProfile profile, CalibrationStats calibration);

    default TokenEstimate estimate(CallSpec spec, AccountProfile profile) {
        return estimate(spec, profile, null);
    }
}
