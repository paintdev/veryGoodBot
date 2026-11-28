package gb.paintdev

import de.kizzyjune.KizzyUtilTheSecond

@Deprecated("For removal, fixed buggy implementation")
object UptimeTracker {
    fun formattedUptime(): String = KizzyUtilTheSecond.uptime()
}
