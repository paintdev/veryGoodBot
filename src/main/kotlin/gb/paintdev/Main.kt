@file:Suppress("KotlinConstantConditions")

package gb.paintdev

import de.kizzyjune.KizzyUtil
import net.dv8tion.jda.api.JDABuilder
import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.Commands
import net.dv8tion.jda.api.interactions.commands.build.OptionData
import net.dv8tion.jda.api.requests.GatewayIntent
import net.dv8tion.jda.internal.utils.JDALogger
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardWatchEventKinds
import java.nio.file.WatchService
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.system.exitProcess

const val appVersion = "b1.4.0-solar-eclipse" // Next major release the repo becomes public and things happen
const val testVersion = false
val versionString: String = System.getProperty("java.version")

internal enum class UserFlag {
    OWNER,
    ALL_ACCESS,
    HOST,
    ADMIN,
    BANNED,
    CO_OWNER
}

internal data class BanWindow(val startsAt: Instant, val endsAt: Instant) {
    init {
        require(!endsAt.isBefore(startsAt)) { "Ban end must not be earlier than its start" }
    }

    fun isActive(at: Instant = Instant.now()): Boolean =
        !at.isBefore(startsAt) && !at.isAfter(endsAt)
}

internal data class UserIdConfiguration(
    val flagsByUserId: MutableMap<Long, Set<UserFlag>>,
    private val banWindowsByUserId: MutableMap<Long, BanWindow>,
    private val filePath: Path
) {
    val ownerId: Long
        get() = flagsByUserId.entries.single { UserFlag.OWNER in it.value }.key

    val ownerAndCoOwnerIds: List<Long>
        get() = synchronized(this) {
            val owner = flagsByUserId.entries.singleOrNull { UserFlag.OWNER in it.value }?.key
            val coOwners = flagsByUserId.entries
                .filter { UserFlag.CO_OWNER in it.value && it.key != owner }
                .map { it.key }
            buildList {
                if (owner != null) add(owner)
                addAll(coOwners)
            }
        }

    val hostIds: Set<Long>
        get() = flagsByUserId.filterValues { UserFlag.HOST in it }.keys

    fun isBanned(userId: Long, at: Instant = Instant.now()): Boolean = synchronized(this) {
        UserFlag.BANNED in flagsByUserId[userId].orEmpty() ||
                banWindowsByUserId[userId]?.isActive(at) == true
    }

    fun canAccessAllCommands(userId: Long): Boolean = synchronized(this) {
        !isBanned(userId) && flagsByUserId[userId].orEmpty().any { // nice
            it == UserFlag.OWNER || it == UserFlag.CO_OWNER || it == UserFlag.ALL_ACCESS
        }
    }

    fun canManageBans(userId: Long): Boolean = synchronized(this) {
        !isBanned(userId) && flagsByUserId[userId].orEmpty().any {
            it == UserFlag.OWNER || it == UserFlag.CO_OWNER ||
                    it == UserFlag.ALL_ACCESS || it == UserFlag.ADMIN
        }
    }

    @Synchronized
    fun reloadFromDisk() {
        val refreshed = loadUserIdConfiguration(filePath)
        flagsByUserId.clear()
        flagsByUserId.putAll(refreshed.flagsByUserId)
        banWindowsByUserId.clear()
        banWindowsByUserId.putAll(refreshed.banWindowsByUserId)
    }

    @Synchronized
    fun addBan(userId: Long, endsAt: Instant?) {
        val flags = flagsByUserId[userId].orEmpty() - UserFlag.BANNED
        val previousWindow = banWindowsByUserId[userId]
        val startsAt = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS)
        val window = endsAt?.let { BanWindow(startsAt, it) }
        val previousFlags = flagsByUserId[userId]

        flagsByUserId[userId] = flags
        if (window == null) {
            banWindowsByUserId.remove(userId)
            flagsByUserId[userId] = flags + UserFlag.BANNED
        } else {
            banWindowsByUserId[userId] = window
        }

        try {
            save()
        } catch (exception: Exception) {
            if (previousFlags == null) flagsByUserId.remove(userId) else flagsByUserId[userId] = previousFlags
            if (previousWindow == null) banWindowsByUserId.remove(userId) else banWindowsByUserId[userId] = previousWindow
            throw exception
        }
    }

    @Synchronized
    fun removeBan(userId: Long) {
        val previousFlags = flagsByUserId[userId]
        val previousWindow = banWindowsByUserId[userId]

        flagsByUserId[userId] = previousFlags.orEmpty() - UserFlag.BANNED
        banWindowsByUserId.remove(userId)

        try {
            save()
        } catch (exception: Exception) {
            if (previousFlags == null) flagsByUserId.remove(userId) else flagsByUserId[userId] = previousFlags
            if (previousWindow == null) banWindowsByUserId.remove(userId) else banWindowsByUserId[userId] = previousWindow
            throw exception
        }
    }

    private fun save() {
        val lines = flagsByUserId.map { (userId, flags) ->
            val roleFlags = flags.map { flag ->
                when (flag) {
                    UserFlag.OWNER -> "--owner"
                    UserFlag.ALL_ACCESS -> "--allAccess"
                    UserFlag.HOST -> "--host"
                    UserFlag.ADMIN -> "--admin"
                    UserFlag.BANNED -> "--banned"
                    UserFlag.CO_OWNER -> "--co-owner"
                }
            }
            val banWindow = banWindowsByUserId[userId]?.let {
                " --banned-from-${it.startsAt.epochSecond}-to-${it.endsAt.epochSecond}"
            }.orEmpty()
            "$userId ${roleFlags.joinToString(" ")}$banWindow".trim()
        }
        val temporaryFile = Files.createTempFile(filePath.toAbsolutePath().parent, "userIDs-", ".tmp")
        try {
            Files.write(temporaryFile, lines)
            try {
                Files.move(temporaryFile, filePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporaryFile, filePath, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporaryFile)
        }
    }
}

internal class UserIdConfigurationWatcher(
    configuration: UserIdConfiguration,
    filePath: Path = Path.of("userIDs.txt")
) : AutoCloseable {
    private val watchService: WatchService = filePath.fileSystem.newWatchService()
    private val absoluteFile = filePath.toAbsolutePath().normalize()
    private val thread: Thread

    init {
        val parent = absoluteFile.parent
            ?: error("Cannot watch user ID file without a parent directory: $absoluteFile")
        parent.register(
            watchService,
            StandardWatchEventKinds.ENTRY_CREATE,
            StandardWatchEventKinds.ENTRY_MODIFY,
            StandardWatchEventKinds.ENTRY_DELETE
        )

        thread = Thread({
            watchLoop(configuration)
        }, "user-ids-file-watcher").apply {
            isDaemon = true
            start()
        }
    }

    private fun watchLoop(configuration: UserIdConfiguration) {
        while (!Thread.currentThread().isInterrupted) {
            val key = try {
                watchService.take()
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            } catch (_: java.nio.file.ClosedWatchServiceException) {
                return
            }

            var fileChanged = false
            key.pollEvents().forEach { event ->
                if (event.kind() == StandardWatchEventKinds.OVERFLOW ||
                    (event.context() as? Path)?.fileName == absoluteFile.fileName
                ) {
                    fileChanged = true
                }
            }
            if (!key.reset()) {
                System.err.println("Could not continue watching ${absoluteFile.parent} for user ID updates.")
                return
            }

            if (fileChanged) {
                try {
                    Thread.sleep(FILE_CHANGE_SETTLE_MILLIS)
                    configuration.reloadFromDisk()
                    println("Reloaded user ID configuration from $absoluteFile")
                } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt()
                    return
                } catch (exception: Exception) {
                    System.err.println(
                        "Could not reload user ID configuration from $absoluteFile: " +
                                (exception.message ?: exception.javaClass.simpleName)
                    )
                }
            }
        }
    }

    override fun close() {
        watchService.close()
        thread.interrupt()
    }

    private companion object {
        const val FILE_CHANGE_SETTLE_MILLIS = 100L
    }
}

internal fun loadUserIdConfiguration(path: Path = Path.of("userIDs.txt")): UserIdConfiguration {
    check(Files.isRegularFile(path)) {
        "User ID configuration file not found: ${path.toAbsolutePath()}"
    }

    val flagsByUserId = linkedMapOf<Long, Set<UserFlag>>()
    val banWindowsByUserId = linkedMapOf<Long, BanWindow>()
    Files.readAllLines(path).forEachIndexed { index, line ->
        val tokens = line.substringBefore('#').trim().split(WHITESPACE).filter(String::isNotEmpty)
        if (tokens.isNotEmpty()) {
            val idToken = tokens.first()
            require(idToken.all(Char::isDigit)) {
                "Invalid user ID on line ${index + 1} of ${path.fileName}: expected digits only"
            }
            val userId = idToken.toLongOrNull()
            require(userId != null && userId > 0) {
                "Invalid user ID on line ${index + 1} of ${path.fileName}: value is out of range"
            }
            require(userId !in flagsByUserId) {
                "Duplicate user ID on line ${index + 1} of ${path.fileName}"
            }

            val flags = mutableSetOf<UserFlag>()
            tokens.drop(1).forEach { token ->
                when {
                    token.startsWith("--banned-from-") -> {
                        require(UserFlag.BANNED !in flags && userId !in banWindowsByUserId) {
                            "Only one ban flag may be specified on line ${index + 1} of ${path.fileName}"
                        }
                        banWindowsByUserId[userId] = parseBanWindowFlag(token, index + 1, path.fileName.toString())
                    }
                    else -> flags += when (token) {
                        "--owner" -> UserFlag.OWNER
                        "--allAccess" -> UserFlag.ALL_ACCESS
                        "--host" -> UserFlag.HOST
                        "--admin" -> UserFlag.ADMIN
                        "--banned" -> UserFlag.BANNED
                        "--co-owner" -> UserFlag.CO_OWNER
                        else -> error("Unknown flag '$token' on line ${index + 1} of ${path.fileName}")
                    }
                }
            }
            require(!(UserFlag.BANNED in flags && userId in banWindowsByUserId)) {
                "A user cannot have both --banned and a timed ban on line ${index + 1} of ${path.fileName}"
            }
            flagsByUserId[userId] = flags.toSet()
        }
    }

    require(flagsByUserId.isNotEmpty()) {
        "No user IDs found in ${path.toAbsolutePath()}"
    }
    require(flagsByUserId.values.count { UserFlag.OWNER in it } == 1) {
        "Exactly one user must have the --owner flag in ${path.toAbsolutePath()}"
    }
    return UserIdConfiguration(flagsByUserId, banWindowsByUserId, path.toAbsolutePath().normalize())
}

internal fun parseBanWindowFlag(token: String, line: Int, fileName: String): BanWindow {
    val match = BAN_WINDOW_FLAG.matchEntire(token)
        ?: error("Invalid timed ban on line $line of $fileName: expected --banned-from-<date>-to-<date>")
    val startsAt = parseBanDate(match.groupValues[1], isEndDate = false)
    val endsAt = parseBanDate(match.groupValues[2], isEndDate = true)
    require(!endsAt.isBefore(startsAt)) {
        "Timed ban end precedes its start on line $line of $fileName"
    }
    return BanWindow(startsAt, endsAt)
}

internal fun parseBanDate(value: String, isEndDate: Boolean): Instant {
    val instant = if (UNIX_TIMESTAMP.matches(value)) {
        Instant.ofEpochSecond(value.toLongOrNull() ?: error("Unix timestamp is out of range: $value"))
    } else {
        val match = DATE_VALUE.matchEntire(value)
            ?: error("Invalid date '$value': use a Unix timestamp or DD-MM-YYYY")
        val date = LocalDate.of(match.groupValues[3].toInt(), match.groupValues[2].toInt(), match.groupValues[1].toInt())
        val startOfDate = date.atStartOfDay().toInstant(ZoneOffset.UTC)
        if (isEndDate) startOfDate.plusSeconds(86_399) else startOfDate
    }
    return instant
}

private val WHITESPACE = Regex("\\s+")
private val BAN_WINDOW_FLAG = Regex("--banned-from-(.+)-to-(.+)")
private val UNIX_TIMESTAMP = Regex("\\d{1,19}")
private val DATE_VALUE = Regex("(\\d{2})-(\\d{2})-(\\d{4})") // Oh, dear god Reg(S)Ex

private fun loadDotEnv(): Map<String, String> {
    val envFile = Path.of(".env")
    if (!Files.exists(envFile)) {
        return emptyMap()
    }

    return Files.readAllLines(envFile)
        .asSequence()
        .map(String::trim)
        .filter { it.isNotEmpty() && !it.startsWith("#") }
        .mapNotNull { line ->
            val separator = line.indexOf('=')
            if (separator <= 0) {
                null
            } else {
                val key = line.substring(0, separator).trim()
                val value = line.substring(separator + 1).trim().removeSurrounding("\"").removeSurrounding("'")
                key to value
            }
        }
        .toMap()
}

private fun requiredSetting(name: String, dotEnv: Map<String, String>): String =
    System.getenv(name)?.takeIf(String::isNotBlank)
        ?: dotEnv[name]?.takeIf(String::isNotBlank)
        ?: error("$name not found in the environment or .env file")

fun main() {
    KizzyUtil.loadWebhookUrl()
    LogToWebhookOrSomethingIdfk.setupRedirection()
    JDALogger.setFallbackLoggerEnabled(false)
    val nintendo = "switch"
    val dotEnv = loadDotEnv()
    val token = requiredSetting("DISCORD_TOKEN", dotEnv)
    val clientId = requiredSetting("CLIENT_ID", dotEnv)
    val userIdConfiguration = loadUserIdConfiguration()
    KizzyUtil.setCriticalAlertMentionIdsProvider { userIdConfiguration.ownerAndCoOwnerIds }
    val userIdWatcher = UserIdConfigurationWatcher(userIdConfiguration)
    Runtime.getRuntime().addShutdownHook(Thread({ userIdWatcher.close() }, "user-ids-watcher-shutdown"))
    val inviteLink =
        "https://discord.com/api/oauth2/authorize?client_id=$clientId&permissions=8&scope=bot%20applications.commands"
    if (testVersion) {
        println("very good bot version $appVersion-test")
    } else {
        println("very good bot version $appVersion")
    }
    println("------------------------------------------")
    println("Bot is starting up...")
    println("Invite link: $inviteLink")
    println("------------------------------------------")

    val jda = JDABuilder.createDefault(token)
        .enableIntents(GatewayIntent.GUILD_MESSAGES, GatewayIntent.MESSAGE_CONTENT)
        .addEventListeners(MyBotListener(userIdConfiguration))
        .build()

    KizzyUtil.setBotShutdownHandler {
        jda.shutdownNow()
    }

    jda.updateCommands()
        .addCommands(buildSlashCommands())
        .queue()

    jda.awaitReady()
    println("Bot is ready. ${UptimeTracker.formattedUptime()}") // DO NOT UNDER ANY CIRCUMSTANCES DELETE THE ${UptimeTracker.formattedUptime()} THING THAT IS IN THE PRINTLN, IT BREAKS THE UPTIME!!! (That one "temporary" fix which is permanent)

    if (nintendo == "switch") {
        println("Nintendo switch detected 🤣🤣🤣🤣🤣🤣")
    } else {
        println("No nintendo switch motherfucker")
        System.err.println("No nintendo switch detected. This is a problem. Please contact the bot owner.")
        exitProcess("Fuck you".hashCode())
    }
}

internal fun buildSlashCommands() = listOf(
   // useless shit userCommand("ping", "Checks whether an address is reachable"),
    userCommand("cat", "random kitty cat pic :3"),
    userCommand("test", "Tests the bot"),
    userCommand("kizzy", "Send a greeting"),
    userCommand("shutdown", "Stops the bot")
        .addOption(OptionType.INTEGER, "secs", "Seconds to shut down from now (default 10)", false),
    userCommand("info", "Shows bot status and version"),
    userCommand("garbagecollection", "Requests JVM garbage collection"),
    userCommand("banfrombot", "Restricts a user from using the bot")
        .addOption(OptionType.USER, "user", "User to restrict", true)
        .addOption(OptionType.STRING, "unban-date", "Optional Unix timestamp or DD-MM-YYYY when the ban ends", false),
    userCommand("unbanfrombot", "Unrestricts a user from using the bot")
        .addOption(OptionType.USER, "user", "User to unrestrict", true),
    userCommand("println", "Prints a message to the console")
        .addOption(OptionType.STRING, "msg", "Message to print", true),
    moderationCommand("ban", "Ban a server member")
        .addOption(OptionType.STRING, "reason", "Reason for the ban", false),
    moderationCommand("warn", "Issue a server warning")
        .addOption(OptionType.STRING, "reason", "Reason for the warning", false),
    moderationCommand("mute", "Timeout a server member")
        .addOption(OptionType.STRING, "duration", "Duration such as 1s, 5m, 2h, or 1d", false)
        .addOption(OptionType.STRING, "reason", "Reason for the timeout", false),
    moderationCommand("kick", "Kick a server member")
        .addOption(OptionType.STRING, "reason", "Reason for the kick", false),
    moderationCommand("unban", "Unban a user from this server"),
    moderationCommand("unwarn", "Remove one warning from a user"),
    moderationCommand("unmute", "Remove a member's timeout"),
    userCommand("setstatus", "Change the bot's presence and activity")
        .addOptions(
            OptionData(OptionType.STRING, "status", "Online status", false)
                .addChoice("Online", "online")
                .addChoice("Idle", "idle")
                .addChoice("Do not disturb", "dnd")
                .addChoice("Invisible", "invisible"),
            OptionData(OptionType.STRING, "activity", "Activity type", false)
                .addChoice("Normal (clear activity)", "normal")
                .addChoice("Playing", "playing")
                .addChoice("Listening", "listening")
                .addChoice("Watching", "watching")
                .addChoice("Competing", "competing")
                .addChoice("Custom status", "custom")
                .addChoice("Streaming", "streaming"),
            OptionData(OptionType.STRING, "text", "Activity text", false),
            OptionData(OptionType.STRING, "stream-url", "Twitch or YouTube URL (for streaming)", false)
        )
)

private fun userCommand(
    name: String,
    description: String
) = Commands.slash(name, description)
    .setIntegrationTypes(IntegrationType.ALL)
    .setContexts(InteractionContextType.ALL)

private fun moderationCommand(
    name: String,
    description: String
) = Commands.slash(name, description)
    .addOption(OptionType.USER, "user", "Target user", true)