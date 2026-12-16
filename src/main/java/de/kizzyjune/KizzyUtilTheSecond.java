package de.kizzyjune;

import java.lang.management.ManagementFactory;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

public final class KizzyUtilTheSecond {
    private KizzyUtilTheSecond() {}

    public static String uptime() {
        final long millis = ManagementFactory.getRuntimeMXBean().getUptime();

        final long days = TimeUnit.MILLISECONDS.toDays(millis);
        final long hours = TimeUnit.MILLISECONDS.toHours(millis) % 24;
        final long minutes = TimeUnit.MILLISECONDS.toMinutes(millis) % 60;
        final long seconds = TimeUnit.MILLISECONDS.toSeconds(millis) % 60;

        return String.format(Locale.ROOT, "%d days, %d hours, %d minutes, %d seconds", days, hours, minutes, seconds);
    }
}