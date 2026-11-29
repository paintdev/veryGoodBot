package gb.paintdev

import de.kizzyjune.KizzysNotSoGreatDateTimeThing
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.Permission
import net.dv8tion.jda.api.OnlineStatus
import net.dv8tion.jda.api.entities.Activity
import net.dv8tion.jda.api.entities.UserSnowflake
import net.dv8tion.jda.api.exceptions.HierarchyException
import net.dv8tion.jda.api.modals.Modal
import java.net.InetAddress
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ThreadLocalRandom

internal class MyBotListener(
    private val userIdConfiguration: UserIdConfiguration,
    private val warningStore: WarningStore = WarningStore()
) : ListenerAdapter() {
    private inline fun runLogged(context: String, action: () -> Unit) {
        try {
            action()
        } catch (throwable: Throwable) {
            LogToWebhookOrSomethingIdfk.logException(context, throwable)
            if (throwable is Error) {
                throw throwable
            }
        }
    }

    override fun onSlashCommandInteraction(event: SlashCommandInteractionEvent) =
        runLogged("Uncaught exception while handling slash command /${event.name}") {
            if (rejectIfBanned(event.user.idLong) { message ->
                    event.reply(message).setEphemeral(true).queue()
                }) {
                return@runLogged
            }

            println("👍")
            println("${event.name} command issued by ${event.user.name} (${event.user.id})")

            val randomass = ThreadLocalRandom.current().nextInt(0, 10001)

            when (event.name) {
              //  "ping" -> showPingModal(event)
                "test" -> event.reply("recieved").queue()
                "cat" -> event.reply("https://files.esmbot.net/cta/files/$randomass.jpg").queue()
                "kizzy" -> toiletManufacturingIndustries(event)
                "info" -> replyWithBotInfo(event)
                "shutdown" -> shutdownBot(event)
                "garbagecollection" -> requestGarbageCollection(event)
                "banfrombot" -> banUserFromBot(event)
                "unbanfrombot" -> unbanUserFromBot(event)
                "ban", "warn", "mute", "kick", "unban", "unwarn", "unmute" -> moderateServer(event)
                "setstatus" -> setBotStatus(event)
                "println" -> printlncommand(event)
            }
        }

    override fun onModalInteraction(event: ModalInteractionEvent) =
        runLogged("Uncaught exception while handling modal ${event.modalId}") {
            if (rejectIfBanned(event.user.idLong) { message ->
                    event.reply(message).setEphemeral(true).queue()
                }) {
                return@runLogged
            }

            if (event.modalId != PING_MODAL_ID) {
                return@runLogged
            }

            if (!event.user.idLong.hasFullAccess()) {
                event.reply("You can't access this command.").setEphemeral(true).queue()
                return@runLogged
            }

            val address = event.getValue("address")?.asString?.trim().orEmpty()
            if (address.isBlank() || address.length > MAX_HOST_LENGTH || address.any(Char::isWhitespace)) {
                event.reply("Enter a valid address (up to $MAX_HOST_LENGTH characters).")
                    .setEphemeral(true)
                    .queue()
                return@runLogged
            }

            event.deferReply().queue()
            CompletableFuture.runAsync {
                try {
                    val reachable = InetAddress.getByName(address).isReachable(PING_TIMEOUT_MILLIS)
                    val result = if (reachable) "reachable" else "not reachable"
                    event.hook.sendMessage("`$address` is $result.").queue()
                } catch (exception: Exception) {
                    LogToWebhookOrSomethingIdfk.logException("Failed to ping $address", exception)
                    val reason = exception.message ?: exception.javaClass.simpleName
                    event.hook.sendMessage("Unable to check `$address`: $reason").queue()
                }
            }
        }

  /*  private fun showPingModal(event: SlashCommandInteractionEvent) {
        if (!event.user.idLong.hasFullAccess()) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }

        val modal = Modal.create(PING_MODAL_ID, "Ping Address")
            .addComponents(
                Label.of(
                    "Address to check",
                    TextInput.create("address", TextInputStyle.SHORT)
                        .setRequired(true)
                        .setMaxLength(MAX_HOST_LENGTH)
                        .build()
                )
            )
            .build()
        event.replyModal(modal).queue()
    }
*/
    private fun replyWithBotInfo(event: SlashCommandInteractionEvent) {
        val ownerId = userIdConfiguration.ownerId
        val userIds = setOf(ownerId) + userIdConfiguration.hostIds
        val usernames = java.util.concurrent.ConcurrentHashMap<Long, String>()

        event.deferReply().queue()

        fun finishWhenReady(remaining: java.util.concurrent.atomic.AtomicInteger) {
            if (remaining.decrementAndGet() != 0) return

            val ownerUsername = usernames.getValue(ownerId)
            val hosts = userIdConfiguration.hostIds
                .takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { id ->
                    "[${usernames.getValue(id)}](<https://discord.com/users/$id>)"
                }
                ?: "Not configured"
            if (testVersion) {
                event.hook.editOriginal(
                    """
            **Bot information** <:coolasskotlin:1567234973180756201> 
            Version: $appVersion-test
            Uptime: ${UptimeTracker.formattedUptime()}
            Host OS time: ${KizzysNotSoGreatDateTimeThing.currentDateTime(on = true)}
            Java version: $versionString
            Bot owned by: [$ownerUsername](<https://discord.com/users/$ownerId>)
            Bot hosted by: $hosts
            -# <:Kotlinicon:1567616300698701914> Written in Kotlin
            -# very good bot is a bot made by [paintdev](<https://discord.com/users/1195054908005687446>). [GitHub](<https://github.com/paintdev/veryGoodBot>)
            """.trimIndent()
                ).queue()
            } else {
                event.hook.editOriginal(
                    """
            **Bot information** <:coolasskotlin:1567234973180756201> 
            Version: $appVersion
            Uptime: ${UptimeTracker.formattedUptime()}
            Host OS time: ${KizzysNotSoGreatDateTimeThing.currentDateTime(on = true)}
            Java version: $versionString
            Bot owned by: [$ownerUsername](<https://discord.com/users/$ownerId>)
            Bot hosted by: $hosts
            -# <:Kotlinicon:1567616300698701914> Written in Kotlin
            -# very good bot is a bot made by [paintdev](<https://discord.com/users/1195054908005687446>) ([GitHub](<https://github.com/paintdev/veryGoodBot>))
            """.trimIndent()
                ).queue()
            }
        }

        val remaining = java.util.concurrent.atomic.AtomicInteger(userIds.size)
        userIds.forEach { id ->
            event.jda.retrieveUserById(id).queue(
                { user ->
                    usernames[id] = user.globalName ?: user.name
                    finishWhenReady(remaining)
                },
                {
                    usernames[id] = "Unknown user ($id)"
                    finishWhenReady(remaining)
                }
            )
        }
    }

    private fun shutdownBot(event: SlashCommandInteractionEvent) {
        val usernames = java.util.concurrent.ConcurrentHashMap<Long, String>()
        if (!event.user.idLong.hasFullAccess()) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }

        println("Shutdown requested by ${event.user.name} (${event.user.id})")
        val seconds = event.getOption("secs")?.asLong
        if (seconds != null) {
            val shutdownAt = Instant.now().plusSeconds(seconds)
            event.reply("Bot will shutdown <t:${shutdownAt.epochSecond}:R>").queue {
                //   println("ℹ️ " + event.user.idLong + " (" + usernames.getValue(event.user.idLong) + ") requested bot shutdown")
                val remainingMs = Duration.between(Instant.now(), shutdownAt).toMillis().coerceAtLeast(0L)
                if (remainingMs > 0L) {
                    Thread.sleep(remainingMs)
                }
                event.jda.shutdown()
            }
        } else
        {
            val shutdownAt = Instant.now().plusSeconds(10)
            event.reply("Bot will shutdown <t:${shutdownAt.epochSecond}:R>").queue {
                //   println("ℹ️ " + event.user.idLong + " (" + usernames.getValue(event.user.idLong) + ") requested bot shutdown")
                val remainingMs = Duration.between(Instant.now(), shutdownAt).toMillis().coerceAtLeast(0L)
                if (remainingMs > 0L) {
                    Thread.sleep(remainingMs)
                }
                event.jda.shutdown()
            }
        }
    }
    private fun printlncommand(event: SlashCommandInteractionEvent) {
        if (!event.user.idLong.hasFullAccess()) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }
        val messegg = event.getOption("msg")?.asString
        event.reply("Printed message $messegg to console.").queue{
            println(messegg)
        }
    }

    /*
      If I may introduce a bug, the JVM will manage it for me
	  ensuring both security and portability
	  Then I'll write my code once, and run it everywhere!
	  With Static and Strong Typing, will let my programs be type safe!
     */

    private fun requestGarbageCollection(event: SlashCommandInteractionEvent) {
        if (!event.user.idLong.hasFullAccess()) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }

        println("Garbage collection requested by ${event.user.name} (${event.user.id})")
        for (i in 1..69420) {
            System.gc()
            println("Requested garbage collection $i times")
        }
        event.reply("Garbage collection requested 69420 times lol, rest in piss server").queue()
    }

    private fun toiletManufacturingIndustries(event: SlashCommandInteractionEvent) {
        event.reply("The JVM will manage it, for you, or will it, will it manage it for me? Will it? Will it? Tell me, will it manage it for me? Will it manage it for you? Will it manage it for us? Only time will tell.\nNo one will believe that you saw this message lmao").setEphemeral(true).queue()
        // And yes, this needs its own function. I decided.
    }

    // The JVM will manage it for meeeeeeeeeeeeee

    @Suppress("UNUSED_PARAMETER")
    private fun banUserFromBot(event: SlashCommandInteractionEvent) {
        if (!userIdConfiguration.canManageBans(event.user.idLong)) {
            event.reply("You can't access this command.").queue()
            return
        }

        val targetId = event.getOption("user")?.asUser?.idLong
        if (targetId == null) {
            event.reply("Select a user to restrict.")
                .queue()
            return
        }

        val unbanDate = event.getOption("unban-date")?.asString
        val endsAt = try {
            unbanDate?.let { parseBanDate(it, isEndDate = true) }
        } catch (exception: IllegalArgumentException) {
            event.reply(exception.message ?: "Invalid unban date.")
                .queue()
            return
        } catch (exception: java.time.DateTimeException) {
            event.reply("Invalid date. Use a Unix timestamp or a valid DD-MM-YYYY date.")
                .queue()
            return
        }

        if (endsAt != null && !endsAt.isAfter(Instant.now().truncatedTo(ChronoUnit.SECONDS))) {
            event.reply("The unban date must be in the future.")
                .queue()
            return
        }

        try {
            if (userIdConfiguration.isBanned(targetId)) {
                event.reply("That user is already banned from the bot.")
                    .queue()
                return
            }

            userIdConfiguration.addBan(targetId, endsAt)
            val duration = endsAt?.let { " until <t:${it.epochSecond}:F>" } ?: " permanently"
            event.reply("<@$targetId> has been banned from the bot$duration.")
                .queue()
        } catch (exception: Exception) {
            event.reply("Could not save the ban: ${exception.message ?: exception.javaClass.simpleName}")
                .queue()
        }
    }

    private fun unbanUserFromBot(event: SlashCommandInteractionEvent) {
        if (!userIdConfiguration.canManageBans(event.user.idLong)) {
            event.reply("You can't access this command.").queue()
            return
        }

        val targetId = event.getOption("user")?.asUser?.idLong
        if (targetId == null) {
            event.reply("Select a user to unban.")
                .queue()
            return
        }

        try {
            if (!userIdConfiguration.isBanned(targetId)) {
                event.reply("That user isn't banned from the bot.")
                    .queue()
                return
            }

            userIdConfiguration.removeBan(targetId)
            event.reply("<@$targetId> has been unbanned from the bot.")
                .queue()
        } catch (exception: Exception) {
            event.reply("Could not remove the ban: ${exception.message ?: exception.javaClass.simpleName}")
                .queue()
        }
    }

    private fun moderateServer(event: SlashCommandInteractionEvent) {
        val guild = event.guild
        val member = event.member
        if (guild == null || member == null) {
            event.reply("This command can only be used in a server.").queue()
            return
        }

        val requiredPermission = when (event.name) {
            "ban", "unban" -> Permission.BAN_MEMBERS
            "kick" -> Permission.KICK_MEMBERS
            "mute", "unmute" -> Permission.MODERATE_MEMBERS
            else -> null
        }
        val permitted = member.hasPermission(Permission.ADMINISTRATOR) ||
            if (requiredPermission == null) {
                listOf(Permission.BAN_MEMBERS, Permission.KICK_MEMBERS, Permission.MODERATE_MEMBERS)
                    .any(member::hasPermission)
            } else {
                member.hasPermission(requiredPermission)
            }
        if (!permitted) {
            event.reply("You need the appropriate server moderation permission to use this command.")
                .queue()
            return
        }

        val targetId = readTargetId(event)
        if (targetId == null) {
            event.reply("Select a target user.")
                .queue()
            return
        }
        if (targetId == event.jda.selfUser.idLong) {
            event.reply("The bot cannot moderate itself.").queue()
            return
        }

        val reason = event.getOption("reason")?.asString?.trim()?.takeIf(String::isNotEmpty)
        when (event.name) {
            "warn" -> warnMember(event, guild, targetId, reason)
            "unwarn" -> {
                try {
                    val count = warningStore.removeOne(guild.idLong, targetId)
                    event.reply("Removed one warning from <@$targetId>. They have **$count** warning(s) remaining.")
                        .queue()
                } catch (exception: IllegalArgumentException) {
                    event.reply(exception.message ?: "That user has no warnings to remove.")
                        .queue()
                } catch (exception: Exception) {
                    event.reply("Could not update warnings: ${exception.message ?: exception.javaClass.simpleName}")
                        .queue()
                }
            }
            "ban" -> {
                withPublicDeferredReply(event) {
                    guild.ban(UserSnowflake.fromId(targetId), 0, java.util.concurrent.TimeUnit.SECONDS)
                        .reason(reason ?: "Banned by ${event.user.name}")
                        .queue({ completeModeration(event, "<@$targetId> has been banned.") }, { failModeration(event, it) })
                }
            }
            "unban" -> {
                withPublicDeferredReply(event) {
                    guild.unban(UserSnowflake.fromId(targetId))
                        .reason(reason ?: "Unbanned by ${event.user.name}")
                        .queue({ completeModeration(event, "<@$targetId> has been unbanned.") }, { failModeration(event, it) })
                }
            }
            "kick" -> retrieveGuildMember(event, guild.id, targetId) { target ->
                target.kick()
                    .reason(reason ?: "Kicked by ${event.user.name}")
                    .queue({ completeModeration(event, "<@${target.idLong}> has been kicked.") }, { failModeration(event, it) })
            }
            "mute" -> {
                val duration = try {
                    parseTimeoutDuration(event.getOption("duration")?.asString.orEmpty())
                } catch (exception: IllegalArgumentException) {
                    event.reply(exception.message ?: "Invalid timeout duration.")
                        .queue()
                    return
                }
                retrieveGuildMember(event, guild.id, targetId) { target ->
                    target.timeoutFor(duration)
                        .reason(reason ?: "Timed out by ${event.user.name}")
                        .queue(
                            { completeModeration(event, "<@${target.idLong}> has been timed out for ${formatDuration(duration)}.") },
                            { failModeration(event, it) }
                        )
                }
            }
            "unmute" -> retrieveGuildMember(event, guild.id, targetId) { target ->
                target.removeTimeout()
                    .reason(reason ?: "Timeout removed by ${event.user.name}")
                    .queue({ completeModeration(event, "<@${target.idLong}>'s timeout has been removed.") }, { failModeration(event, it) })
            }
        }
    }

    private fun warnMember(
        event: SlashCommandInteractionEvent,
        guild: net.dv8tion.jda.api.entities.Guild,
        targetId: Long,
        reason: String?
    ) {
        withPublicDeferredReply(event) {
            guild.retrieveMemberById(targetId).queue({ target ->
                val warningCount = try {
                    warningStore.add(guild.idLong, targetId)
                } catch (exception: Exception) {
                    failModeration(event, exception)
                    return@queue
                }

                val warningMessage = buildString {
                    append("You have been warned in **${guild.name}**.")
                    if (reason != null) append("\nReason: $reason")
                }
                target.user.openPrivateChannel().queue({ channel ->
                    channel.sendMessage(warningMessage).queue(
                        {
                            completeModeration(
                                event,
                                "<@$targetId> has been warned. They now have **$warningCount** warning(s)."
                            )
                        },
                        {
                            completeModeration(
                                event,
                                "<@$targetId> has been warned (warning saved; DM could not be delivered). " +
                                    "They now have **$warningCount** warning(s)."
                            )
                        }
                    )
                }, {
                    completeModeration(
                        event,
                        "<@$targetId> has been warned (warning saved; DM could not be delivered). " +
                            "They now have **$warningCount** warning(s)."
                    )
                })
            }, { failModeration(event, it) })
        }
    }

    private fun retrieveGuildMember(
        event: SlashCommandInteractionEvent,
        guildId: String,
        targetId: Long,
        action: (net.dv8tion.jda.api.entities.Member) -> Unit
    ) {
        withPublicDeferredReply(event) {
            event.jda.getGuildById(guildId)
                ?.retrieveMemberById(targetId)
                ?.queue(action) { failModeration(event, it) }
                ?: failModeration(event, IllegalStateException("The server is no longer available."))
        }
    }

    private fun withPublicDeferredReply(event: SlashCommandInteractionEvent, action: () -> Unit) {
        event.deferReply().queue(
            { action() },
            {
                val reason = it.message ?: it.javaClass.simpleName
                event.reply("Moderation action could not start: $reason").queue()
            }
        )
    }

    private fun completeModeration(event: SlashCommandInteractionEvent, message: String) {
        event.hook.editOriginal(message).queue()
    }

    private fun failModeration(event: SlashCommandInteractionEvent, exception: Throwable) {
        LogToWebhookOrSomethingIdfk.logException("Moderation command /${event.name} failed", exception)
        val hierarchyFailure = generateSequence(exception) { it.cause }
            .filterIsInstance<HierarchyException>()
            .firstOrNull()
        val message = if (hierarchyFailure != null) {
            "HierarchyException: I can't moderate that user because their highest role is equal to or higher than the bot's role."
        } else {
            val reason = exception.message ?: exception.javaClass.simpleName
            "Moderation action failed: $reason"
        }
        event.hook.editOriginal(message).queue()
    }

    private fun readTargetId(event: SlashCommandInteractionEvent): Long? {
        return event.getOption("user")?.asUser?.idLong
    }

    private fun setBotStatus(event: SlashCommandInteractionEvent) {
        if (!userIdConfiguration.canManageBans(event.user.idLong)) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }

        val statusKey = event.getOption("status")?.asString
        val activityType = event.getOption("activity")?.asString
        val text = event.getOption("text")?.asString?.trim()
        val streamUrl = event.getOption("stream-url")?.asString?.trim()
        if (statusKey == null && activityType == null) {
            event.reply("Provide at least a status or activity type.").setEphemeral(true).queue()
            return
        }
        if (activityType != null && activityType != "normal" && text.isNullOrBlank()) {
            event.reply("Provide activity text for the selected activity type.")
                .setEphemeral(true)
                .queue()
            return
        }

        val status = when (statusKey) {
            null -> null
            "online" -> OnlineStatus.ONLINE
            "idle" -> OnlineStatus.IDLE
            "dnd" -> OnlineStatus.DO_NOT_DISTURB
            "invisible" -> OnlineStatus.INVISIBLE
            else -> {
                event.reply("Invalid status.").setEphemeral(true).queue()
                return
            }
        }

        val activity = when (activityType) {
            null -> null
            "normal" -> null
            "playing" -> Activity.playing(text!!)
            "listening" -> Activity.listening(text!!)
            "watching" -> Activity.watching(text!!)
            "competing" -> Activity.competing(text!!)
            "custom" -> Activity.customStatus(text!!)
            "streaming" -> {
                if (streamUrl.isNullOrBlank() || !Activity.isValidStreamingUrl(streamUrl)) {
                    event.reply("Streaming requires a valid Twitch or YouTube URL.")
                        .setEphemeral(true)
                        .queue()
                    return
                }
                Activity.streaming(text!!, streamUrl)
            }
            else -> {
                event.reply("Invalid activity type.").setEphemeral(true).queue()
                return
            }
        }

        if (status != null) {
            event.jda.presence.setStatus(status)
        }
        if (activityType != null) {
            event.jda.presence.setActivity(activity)
        }

        event.reply("Bot presence updated.").setEphemeral(true).queue()
    }

    private fun formatDuration(duration: Duration): String {
        val seconds = duration.seconds
        val days = seconds / 86_400
        val hours = seconds % 86_400 / 3_600
        val minutes = seconds % 3_600 / 60
        val remainingSeconds = seconds % 60
        return listOfNotNull(
            days.takeIf { it > 0 }?.let { "${it}d" },
            hours.takeIf { it > 0 }?.let { "${it}h" },
            minutes.takeIf { it > 0 }?.let { "${it}m" },
            remainingSeconds.takeIf { it > 0 }?.let { "${it}s" }
        ).joinToString(" ")
    }

    private fun Long.hasFullAccess(): Boolean = userIdConfiguration.canAccessAllCommands(this)

    private inline fun rejectIfBanned(userId: Long, reply: (String) -> Unit): Boolean {
        if (!userIdConfiguration.isBanned(userId)) {
            return false
        }

        reply(BANNED_MESSAGE)
        return true
    }

    private companion object {
        const val BANNED_MESSAGE = "Your account has been restricted from using very good bot."
        const val PING_MODAL_ID = "ping_modal"
        const val MAX_HOST_LENGTH = 253
        const val PING_TIMEOUT_MILLIS = 3_000
    }
}
