package gb.paintdev

import java.nio.file.Files
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ModerationTest {
    @Test
    fun `registers all moderation and status commands`() {
        val commands = buildSlashCommands()

        assertTrue(commands.map { it.name }.containsAll(
            setOf("ban", "warn", "mute", "kick", "unban", "unwarn", "unmute", "setstatus")
        ))
        assertEquals(commands.size, commands.map { it.name }.distinct().size)
        (commands.filter { it.name in setOf("ban", "warn", "mute", "kick", "unban", "unwarn", "unmute", "banfrombot") })
            .forEach { command ->
                val userOption = command.options.single { it.name == "user" }
                assertEquals(net.dv8tion.jda.api.interactions.commands.OptionType.USER, userOption.type)
                assertTrue(userOption.isRequired)
                assertFalse(command.options.any { it.name == "userid" })
            }
    }

    @Test
    fun `parses timeout durations`() {
        assertEquals(Duration.ofSeconds(1), parseTimeoutDuration("1s"))
        assertEquals(Duration.ofMinutes(5), parseTimeoutDuration("5m"))
        assertEquals(Duration.ofHours(2), parseTimeoutDuration("2h"))
        assertEquals(Duration.ofDays(1), parseTimeoutDuration("1d"))
        assertEquals(Duration.ofDays(7), parseTimeoutDuration("1w"))
        assertEquals(Duration.ofMinutes(3), parseTimeoutDuration(" 3M "))
    }

    @Test
    fun `rejects invalid and overly long timeout durations`() {
        listOf("", "0s", "-1m", "1 month", "29d", "999999999999999999999h").forEach { value ->
            assertFailsWith<IllegalArgumentException> {
                parseTimeoutDuration(value)
            }
        }
    }

    @Test
    fun `warning counts persist and decrement per server`() {
        val file = Files.createTempFile("warnings", ".txt")
        try {
            val store = WarningStore(file)
            assertEquals(1, store.add(1L, 10L))
            assertEquals(2, store.add(1L, 10L))
            assertEquals(1, store.add(2L, 10L))

            val reloaded = WarningStore(file)
            assertEquals(2, reloaded.count(1L, 10L))
            assertEquals(1, reloaded.removeOne(1L, 10L))
            assertEquals(0, reloaded.removeOne(1L, 10L))
            assertEquals(0, WarningStore(file).count(1L, 10L))
            assertEquals(1, WarningStore(file).count(2L, 10L))
        } finally {
            Files.deleteIfExists(file)
        }
    }
}
