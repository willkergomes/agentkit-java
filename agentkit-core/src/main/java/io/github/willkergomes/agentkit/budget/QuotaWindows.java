package io.github.willkergomes.agentkit.budget;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Pure UTC quota window boundary calculations for daily and monthly resets.
 */
public final class QuotaWindows {

    private QuotaWindows() {}

    public static Instant dayStartUtc(AccountProfile profile, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        if (profile.dailyWindowMode() == DailyWindowMode.ROLLING_24H) {
            return nowUtc.minus(Duration.ofHours(24));
        }
        return dayStartUtc(profile.quotaResetTz(), nowUtc);
    }

    public static Instant dayStartUtc(ZoneId tz, Instant nowUtc) {
        Objects.requireNonNull(tz, "tz must not be null");
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        ZonedDateTime localNow = nowUtc.atZone(tz);
        return localNow.toLocalDate().atStartOfDay(tz).toInstant();
    }

    public static Instant nextDailyResetUtc(AccountProfile profile, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        if (profile.dailyWindowMode() == DailyWindowMode.ROLLING_24H) {
            return nowUtc.plus(Duration.ofHours(24));
        }
        ZoneId tz = profile.quotaResetTz();
        ZonedDateTime localNow = nowUtc.atZone(tz);
        return localNow.toLocalDate().plusDays(1).atStartOfDay(tz).toInstant();
    }

    public static Instant monthStartUtc(AccountProfile profile, Instant nowUtc) {
        Objects.requireNonNull(profile, "profile must not be null");
        Objects.requireNonNull(nowUtc, "nowUtc must not be null");
        ZoneId tz = profile.quotaResetTz();
        ZonedDateTime localNow = nowUtc.atZone(tz);
        return localNow.toLocalDate().withDayOfMonth(1).atStartOfDay(tz).toInstant();
    }
}
