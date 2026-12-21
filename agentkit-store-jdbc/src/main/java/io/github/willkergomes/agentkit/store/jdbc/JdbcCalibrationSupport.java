package io.github.willkergomes.agentkit.store.jdbc;

import io.github.willkergomes.agentkit.budget.CalibrationStats;
import io.github.willkergomes.agentkit.budget.ThinkingLevel;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;

/**
 * Package-private calibration query, EWMA update, and percentile helper extracted from
 * {@link JdbcQuotaLedger}.
 */
final class JdbcCalibrationSupport {

    private JdbcCalibrationSupport() {}

    static CalibrationStats findCalibration(
            Connection conn,
            String provider,
            String model,
            String taskType,
            ThinkingLevel thinkingLevel)
            throws SQLException {
        try (PreparedStatement ps =
                conn.prepareStatement(
                        """
                        SELECT sample_count, input_ratio_ewma,
                               output_tokens_p50, output_tokens_p90,
                               thinking_tokens_p50, thinking_tokens_p90
                        FROM calibration_stats
                        WHERE provider = ? AND model = ? AND task_type = ?
                          AND thinking_level = ?""")) {
            ps.setString(1, provider);
            ps.setString(2, model);
            ps.setString(3, taskType);
            ps.setString(4, thinkingLevel.name());
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                return new CalibrationStats(
                        provider,
                        model,
                        taskType,
                        thinkingLevel,
                        rs.getInt("sample_count"),
                        rs.getDouble("input_ratio_ewma"),
                        rs.getInt("output_tokens_p50"),
                        rs.getInt("output_tokens_p90"),
                        rs.getInt("thinking_tokens_p50"),
                        rs.getInt("thinking_tokens_p90"));
            }
        }
    }

    static void updateCalibration(
            Connection conn,
            int calibrationWindow,
            double ewmaAlpha,
            String provider,
            String model,
            String taskType,
            ThinkingLevel thinkingLevel,
            int rawEstTotalInput,
            int actualTotalInput)
            throws SQLException {
        int[] outWindow = new int[calibrationWindow];
        int[] thinkWindow = new int[calibrationWindow];
        int collected = 0;

        try (PreparedStatement ps =
                conn.prepareStatement(
                        """
                        SELECT actual_output_tokens, actual_thinking_tokens
                        FROM call_events
                        WHERE provider = ? AND model = ? AND task_type = ? AND thinking_level = ?
                        ORDER BY id DESC
                        LIMIT ?""")) {
            ps.setString(1, provider);
            ps.setString(2, model);
            ps.setString(3, taskType);
            ps.setString(4, thinkingLevel.name());
            ps.setInt(5, calibrationWindow);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next() && collected < calibrationWindow) {
                    outWindow[collected] = rs.getInt("actual_output_tokens");
                    thinkWindow[collected] = rs.getInt("actual_thinking_tokens");
                    collected++;
                }
            }
        }

        int[] outs = Arrays.copyOf(outWindow, collected);
        int[] thinks = Arrays.copyOf(thinkWindow, collected);
        int outP50 = percentile(outs, 0.50);
        int outP90 = percentile(outs, 0.90);
        int thinkP50 = percentile(thinks, 0.50);
        int thinkP90 = percentile(thinks, 0.90);

        boolean hasPrev = false;
        int prevSamples = 0;
        double prevEwma = 1.0;
        try (PreparedStatement ps =
                conn.prepareStatement(
                        """
                        SELECT sample_count, input_ratio_ewma
                        FROM calibration_stats
                        WHERE provider = ? AND model = ? AND task_type = ? AND thinking_level = ?""")) {
            ps.setString(1, provider);
            ps.setString(2, model);
            ps.setString(3, taskType);
            ps.setString(4, thinkingLevel.name());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    hasPrev = true;
                    prevSamples = rs.getInt("sample_count");
                    prevEwma = rs.getDouble("input_ratio_ewma");
                }
            }
        }

        int sampleCount = hasPrev ? prevSamples + 1 : 1;
        double newEwma = prevEwma;
        if (rawEstTotalInput > 0 && actualTotalInput > 0) {
            double obsRatio = actualTotalInput / (double) rawEstTotalInput;
            newEwma = !hasPrev ? obsRatio : (1.0 - ewmaAlpha) * prevEwma + ewmaAlpha * obsRatio;
        }

        try (PreparedStatement del =
                conn.prepareStatement(
                        """
                        DELETE FROM calibration_stats
                        WHERE provider = ? AND model = ? AND task_type = ? AND thinking_level = ?""")) {
            del.setString(1, provider);
            del.setString(2, model);
            del.setString(3, taskType);
            del.setString(4, thinkingLevel.name());
            del.executeUpdate();
        }
        try (PreparedStatement ins =
                conn.prepareStatement(
                        """
                        INSERT INTO calibration_stats (
                            provider, model, task_type, thinking_level,
                            sample_count, input_ratio_ewma,
                            output_tokens_p50, output_tokens_p90,
                            thinking_tokens_p50, thinking_tokens_p90
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)""")) {
            ins.setString(1, provider);
            ins.setString(2, model);
            ins.setString(3, taskType);
            ins.setString(4, thinkingLevel.name());
            ins.setInt(5, sampleCount);
            ins.setDouble(6, newEwma);
            ins.setInt(7, outP50);
            ins.setInt(8, outP90);
            ins.setInt(9, thinkP50);
            ins.setInt(10, thinkP90);
            ins.executeUpdate();
        }
    }

    static int percentile(int[] values, double q) {
        if (values.length == 0) {
            return 0;
        }
        int[] sorted = values.clone();
        Arrays.sort(sorted);
        if (sorted.length == 1) {
            return sorted[0];
        }
        double pos = (sorted.length - 1) * q;
        int lo = (int) Math.floor(pos);
        int hi = (int) Math.ceil(pos);
        if (lo == hi) {
            return sorted[lo];
        }
        return (int) Math.round(sorted[lo] + (sorted[hi] - sorted[lo]) * (pos - lo));
    }
}
