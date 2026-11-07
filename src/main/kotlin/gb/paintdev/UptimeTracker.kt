package gb.paintdev

import java.time.Duration
import java.time.Instant

object UptimeTracker {
    private val startedAt: Instant = Instant.now()

    fun formattedUptime(): String {
        val uptime = Duration.between(startedAt, Instant.now())
        return "${uptime.toHours()}h ${uptime.toMinutesPart()}m ${uptime.toSecondsPart()}s"
    }
}
