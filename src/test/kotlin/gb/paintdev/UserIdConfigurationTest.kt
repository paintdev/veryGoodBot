package gb.paintdev

import java.nio.file.Files
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class UserIdConfigurationTest {
    @Test
    fun `loads flags and ignores blank lines and comments`() = withConfig(
        """
        # role flags follow the ID
        123456789 --owner --allAccess
        987654321 --co-owner --host --allAccess
        111111111 --admin
        222222222 --banned
        """.trimIndent()
    ) { configuration ->
        assertEquals(123456789L, configuration.ownerId)
        assertEquals(setOf(987654321L), configuration.coOwnerIds)
        assertEquals(setOf(987654321L), configuration.hostIds)
        assertTrue(configuration.canAccessAllCommands(123456789L))
        assertTrue(configuration.canAccessAllCommands(987654321L))
        assertFalse(configuration.canAccessAllCommands(111111111L))
        assertFalse(configuration.canAccessAllCommands(222222222L))
        assertTrue(configuration.isBanned(222222222L))
        assertFalse(configuration.isBanned(123456789L))
        assertTrue(configuration.canManageBans(111111111L))
        assertFalse(configuration.canManageBans(222222222L))
    }

    @Test
    fun `all access flag independently grants full command access`() = withConfig(
        "123456789 --owner\n987654321 --allAccess"
    ) { configuration ->
        assertTrue(configuration.canAccessAllCommands(987654321L))
    }

    @Test
    fun `banned flag overrides owner and all access privileges`() = withConfig(
        "123456789 --owner --banned\n987654321 --allAccess --banned"
    ) { configuration ->
        assertTrue(configuration.isBanned(123456789L))
        assertTrue(configuration.isBanned(987654321L))
        assertFalse(configuration.canAccessAllCommands(123456789L))
        assertFalse(configuration.canAccessAllCommands(987654321L))
    }

    @Test
    fun `rejects invalid ID with line information`() {
        assertFailsWith<IllegalArgumentException> {
            loadConfig("123456789 --owner\nnot-an-id")
        }.also { assertTrue(it.message!!.contains("line 2")) }
    }

    @Test
    fun `rejects unknown flags`() {
        assertFailsWith<IllegalStateException> {
            loadConfig("123456789 --owner --unknown")
        }.also { assertTrue(it.message!!.contains("--unknown")) }
    }

    @Test
    fun `requires exactly one owner`() {
        assertFailsWith<IllegalArgumentException> {
            loadConfig("123456789 --allAccess")
        }
        assertFailsWith<IllegalArgumentException> {
            loadConfig("123456789 --owner\n987654321 --owner")
        }
    }

    @Test
    fun `rejects duplicate IDs`() {
        assertFailsWith<IllegalArgumentException> {
            loadConfig("123456789 --owner\n123456789 --host")
        }
    }

    @Test
    fun `parses timestamp and date timed-ban flags`() = withConfig(
        "123456789 --owner\n" +
            "222222222 --banned-from-1793836800-to-1794009600\n" +
            "333333333 --banned-from-04-11-2026-to-06-11-2026"
    ) { configuration ->
        assertTrue(configuration.isBanned(222222222L, Instant.ofEpochSecond(1793836800)))
        assertFalse(configuration.isBanned(222222222L, Instant.ofEpochSecond(1794009601)))
        assertTrue(
            configuration.isBanned(
                333333333L,
                LocalDate.of(2026, 11, 5).atStartOfDay().toInstant(ZoneOffset.UTC)
            )
        )
        assertFalse(
            configuration.isBanned(
                333333333L,
                LocalDate.of(2026, 11, 7).atStartOfDay().toInstant(ZoneOffset.UTC)
            )
        )
    }

    @Test
    fun `persisted command ban reloads from file`() {
        val file = Files.createTempFile("userIDs", ".txt")
        try {
            Files.writeString(file, "123456789 --owner\n")
            val configuration = loadUserIdConfiguration(file)
            val end = Instant.now().plusSeconds(86_400).truncatedTo(java.time.temporal.ChronoUnit.SECONDS)

            configuration.addBan(987654321L, end)

            val reloaded = loadUserIdConfiguration(file)
            assertTrue(reloaded.isBanned(987654321L))
            assertTrue(Files.readString(file).contains("--banned-from-"))
        } finally {
            Files.deleteIfExists(file)
        }
    }

    @Test
    fun `file watcher applies edits without reloading the bot`() {
        val directory = Files.createTempDirectory("userIDs-watch")
        val file = directory.resolve("userIDs.txt")
        try {
            Files.writeString(file, "123456789 --owner\n")
            val configuration = loadUserIdConfiguration(file)

            UserIdConfigurationWatcher(configuration, file).use {
                Files.writeString(file, "123456789 --owner\n987654321 --banned\n")

                val deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos()
                while (!configuration.isBanned(987654321L) && System.nanoTime() < deadline) {
                    Thread.sleep(20)
                }

                assertTrue(configuration.isBanned(987654321L))
            }
        } finally {
            Files.deleteIfExists(file)
            Files.deleteIfExists(directory)
        }
    }

    private fun loadConfig(contents: String): UserIdConfiguration {
        val file = Files.createTempFile("userIDs", ".txt")
        Files.writeString(file, contents)
        return try {
            loadUserIdConfiguration(file)
        } finally {
            Files.deleteIfExists(file)
        }
    }

    private fun withConfig(contents: String, test: (UserIdConfiguration) -> Unit) {
        test(loadConfig(contents))
    }
}
