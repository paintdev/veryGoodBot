package gb.paintdev

import de.kizzyjune.KizzyUtilTheSecond
import de.kizzyjune.KizzysNotSoGreatDateTimeThing
import net.dv8tion.jda.api.OnlineStatus
import net.dv8tion.jda.api.Permission
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.entities.Activity
import net.dv8tion.jda.api.entities.Guild
import net.dv8tion.jda.api.entities.Member
import net.dv8tion.jda.api.entities.UserSnowflake
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.exceptions.ErrorResponseException
import net.dv8tion.jda.api.exceptions.HierarchyException
import net.dv8tion.jda.api.exceptions.InsufficientPermissionException
import net.dv8tion.jda.api.hooks.ListenerAdapter
import net.dv8tion.jda.api.interactions.callbacks.IReplyCallback
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.requests.ErrorResponse
import shared.Util
import java.net.InetAddress
import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit

internal class MyBotListener(
    private val userIdConfiguration: UserIdConfiguration,
    private val warningStore: WarningStore = WarningStore()
) : ListenerAdapter() {
    private inline fun runLogged(
        event: IReplyCallback,
        context: String,
        action: () -> Unit
    ) {
        try {
            action()
        } catch (throwable: Throwable) {
            LogToWebhookOrSomethingIdfk.logException(context, throwable)
            if (throwable is Error) {
                throw throwable
            }
            if (!event.isAcknowledged) {
                try {
                    event.reply("An unexpected error occurred while processing that command.")
                        .setEphemeral(true)
                        .queue({}, { replyError ->
                            LogToWebhookOrSomethingIdfk.logException("Failed to send error reply for $context", replyError)
                        })
                } catch (_: Exception) {
                }
            }
        }
    }

    override fun onSlashCommandInteraction(event: SlashCommandInteractionEvent) =
        runLogged(event, "Uncaught exception while handling slash command /${event.name}") {
            if (rejectIfBanned(event.user.idLong) { message ->
                    event.reply(message).setEphemeral(true).queue()
                }) {
                return@runLogged
            }

            println("👍")
            println("${event.name} command issued by ${event.user.name} (${event.user.id})")

            when (event.name) {
                "ping" -> showPingModal(event)
                "test" -> event.reply("recieved").queue()
                "cat" -> {
                    val randomass = ThreadLocalRandom.current().nextInt(0, 10001)
                    event.reply("https://files.esmbot.net/cta/files/$randomass.jpg").queue()
                }
                "kizzy" -> toiletManufacturingIndustries(event)
                "info" -> replyWithBotInfo(event)
                "shutdown" -> shutdownBot(event)
                "garbagecollection" -> requestGarbageCollection(event)
                "banfrombot" -> banUserFromBot(event)
                "unbanfrombot" -> unbanUserFromBot(event)
                "ban", "warn", "mute", "kick", "unban", "unwarn", "unmute" -> moderateServer(event)
                "setstatus" -> setBotStatus(event)
                "println" -> printlncommand(event)
                in gb.paintdev.funcommands.FunCommandRegistry.commandNames -> Unit
                else -> event.reply("Unknown command.").setEphemeral(true).queue()
            }
        }

    override fun onModalInteraction(event: ModalInteractionEvent) =
        runLogged(event, "Uncaught exception while handling modal ${event.modalId}") {
            if (event.modalId != PING_MODAL_ID) {
                return@runLogged
            }

            if (rejectIfBanned(event.user.idLong) { message ->
                    event.reply(message).setEphemeral(true).queue()
                }) {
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

            val displayAddress = address.replace("`", "'")
            event.deferReply().queue(
                {
                    CompletableFuture.runAsync {
                        val response = try {
                            val reachable = InetAddress.getByName(address).isReachable(PING_TIMEOUT_MILLIS)
                            val result = if (reachable) "reachable" else "not reachable"
                            "`$displayAddress` is $result."
                        } catch (exception: Exception) {
                            LogToWebhookOrSomethingIdfk.logException("Failed to ping $address", exception)
                            val reason = exception.message ?: exception.javaClass.simpleName
                            "Unable to check `$displayAddress`: $reason"
                        }
                        event.hook.editOriginal(Util.truncateForDiscord(response))
                            .setAllowedMentions(emptyList())
                            .queue({}, { editError ->
                                LogToWebhookOrSomethingIdfk.logException("Failed to send ping result for $address", editError)
                            })
                    }
                },
                { deferError ->
                    LogToWebhookOrSomethingIdfk.logException("Failed to defer ping reply for $address", deferError)
                }
            )
        }

    private fun showPingModal(event: SlashCommandInteractionEvent) {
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

    private fun replyWithBotInfo(event: SlashCommandInteractionEvent) {
        val (ownerId, hostIds) = userIdConfiguration.snapshotOwnerAndHostIds()
        val userIds = linkedSetOf(ownerId).apply { addAll(hostIds) }
        val usernames = java.util.concurrent.ConcurrentHashMap<Long, String>()

        fun finishWhenReady(remaining: java.util.concurrent.atomic.AtomicInteger) {
            if (remaining.decrementAndGet() != 0) return

            val ownerUsername = escapeMarkdownLinkLabel(usernames[ownerId] ?: "Unknown user ($ownerId)")
            val hosts = hostIds
                .takeIf { it.isNotEmpty() }
                ?.joinToString(", ") { id ->
                    val label = escapeMarkdownLinkLabel(usernames[id] ?: "Unknown user ($id)")
                    "[$label](<https://discord.com/users/$id>)"
                }
                ?: "Not configured"
            val displayVersion = if (testVersion) "$appVersion-test" else appVersion
            val githubFooter = if (testVersion) {
                "[GitHub](<https://github.com/paintdev/veryGoodBot>)"
            } else {
                "([GitHub](<https://github.com/paintdev/veryGoodBot>))"
            }
            val separator = if (testVersion) ". " else " "
            val message = """
            **Bot information** <:coolasskotlin:1567234973180756201> 
            Version: $displayVersion
            Uptime: ${KizzyUtilTheSecond.uptime()}
            Host OS time: ${KizzysNotSoGreatDateTimeThing.currentDateTime(on = true)}
            Java version: $versionString
            Bot owned by: [$ownerUsername](<https://discord.com/users/$ownerId>)
            Bot hosted by: $hosts
            -# <:Kotlinicon:1567616300698701914> Written in Kotlin
            -# very good bot is a bot made by [paintdev](<https://discord.com/users/1195054908005687446>)$separator$githubFooter
            """.trimIndent()
            event.hook.editOriginal(message).queue({}, { error ->
                LogToWebhookOrSomethingIdfk.logException("Failed to edit /info reply", error)
            })
        }

        event.deferReply().queue(
            {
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
            },
            { error ->
                LogToWebhookOrSomethingIdfk.logException("Failed to defer /info reply", error)
            }
        )
    }

    private fun shutdownBot(event: SlashCommandInteractionEvent) {
        if (!event.user.idLong.hasFullAccess()) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }

        val seconds = event.getOption("secs")?.asLong ?: 10L
        if (seconds !in 0L..MAX_SHUTDOWN_DELAY_SECONDS) {
            event.reply("Shutdown delay must be between 0 and $MAX_SHUTDOWN_DELAY_SECONDS seconds.")
                .setEphemeral(true)
                .queue()
            return
        }

        println("Shutdown requested by ${event.user.name} (${event.user.id})")
        val shutdownAt = Instant.now().plusSeconds(seconds)
        event.reply("Bot will shutdown <t:${shutdownAt.epochSecond}:R>").queue {
            val remainingMs = Duration.between(Instant.now(), shutdownAt).toMillis().coerceAtLeast(0L)
            if (remainingMs == 0L) {
                CompletableFuture.runAsync { event.jda.shutdown() }
            } else {
                CompletableFuture.runAsync(
                    { event.jda.shutdown() },
                    CompletableFuture.delayedExecutor(remainingMs, TimeUnit.MILLISECONDS)
                )
            }
        }
    }

    private fun printlncommand(event: SlashCommandInteractionEvent) {
        if (!event.user.idLong.hasFullAccess()) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }
        val messegg = event.getOption("msg")?.asString
        if (messegg == null) {
            event.reply("Provide a message to print.").setEphemeral(true).queue()
            return
        }
        val confirmation = Util.truncateForDiscord("Printed message $messegg to console.")
        event.reply(confirmation)
            .setAllowedMentions(emptyList())
            .queue {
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
        event.deferReply(true).queue(
            {
                CompletableFuture.runAsync {
                    System.gc()
                    event.hook.editOriginal("Garbage collection requested.").queue({}, { error ->
                        LogToWebhookOrSomethingIdfk.logException("Failed to edit /garbagecollection reply", error)
                    })
                }
            },
            { error ->
                LogToWebhookOrSomethingIdfk.logException("Failed to defer /garbagecollection reply", error)
            }
        )
    }

    private fun toiletManufacturingIndustries(event: SlashCommandInteractionEvent) {
        event.reply("The JVM will manage it, for you, or will it, will it manage it for me? Will it? Will it? Tell me, will it manage it for me? Will it manage it for you? Will it manage it for us? Only time will tell.\nNo one will believe that you saw this message lmao").setEphemeral(true).queue()
        // And yes, this needs its own function. I decided.
    }

    // The JVM will manage it for meeeeeeeeeeeeee

    private fun banUserFromBot(event: SlashCommandInteractionEvent) {
        if (!userIdConfiguration.canManageBans(event.user.idLong)) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }

        val targetId = event.getOption("user")?.asUser?.idLong
        if (targetId == null) {
            event.reply("Select a user to restrict.")
                .setEphemeral(true)
                .queue()
            return
        }
        if (targetId == event.jda.selfUser.idLong) {
            event.reply("The bot cannot ban itself.").setEphemeral(true).queue()
            return
        }
        if (targetId == event.user.idLong) {
            event.reply("You cannot ban yourself from the bot.").setEphemeral(true).queue()
            return
        }
        if (!userIdConfiguration.canBanTarget(event.user.idLong, targetId)) {
            event.reply("You can't ban that user because their bot permission tier is equal to or higher than yours.")
                .setEphemeral(true)
                .queue()
            return
        }

        val unbanDate = event.getOption("unban-date")?.asString
        val endsAt = try {
            unbanDate?.let { parseBanDate(it, isEndDate = true) }
        } catch (exception: IllegalArgumentException) {
            event.reply(exception.message ?: "Invalid unban date.")
                .setEphemeral(true)
                .queue()
            return
        } catch (_: java.time.DateTimeException) {
            event.reply("Invalid date. Use a Unix timestamp or a valid DD-MM-YYYY date.")
                .setEphemeral(true)
                .queue()
            return
        }

        if (endsAt != null && !endsAt.isAfter(Instant.now().truncatedTo(ChronoUnit.SECONDS))) {
            event.reply("The unban date must be in the future.")
                .setEphemeral(true)
                .queue()
            return
        }

        try {
            if (userIdConfiguration.isBanned(targetId)) {
                event.reply("That user is already banned from the bot.")
                    .setEphemeral(true)
                    .queue()
                return
            }

            userIdConfiguration.addBan(targetId, endsAt)
            val duration = endsAt?.let { " until <t:${it.epochSecond}:F>" } ?: " permanently"
            event.reply("<@$targetId> has been banned from the bot$duration.")
                .queue()
        } catch (exception: Exception) {
            event.reply("Could not save the ban: ${exception.message ?: exception.javaClass.simpleName}")
                .setEphemeral(true)
                .queue()
        }
    }

    private fun unbanUserFromBot(event: SlashCommandInteractionEvent) {
        if (!userIdConfiguration.canManageBans(event.user.idLong)) {
            event.reply("You can't access this command.").setEphemeral(true).queue()
            return
        }

        val targetId = event.getOption("user")?.asUser?.idLong
        if (targetId == null) {
            event.reply("Select a user to unban.")
                .setEphemeral(true)
                .queue()
            return
        }

        try {
            if (!userIdConfiguration.isBanned(targetId)) {
                event.reply("That user isn't banned from the bot.")
                    .setEphemeral(true)
                    .queue()
                return
            }

            userIdConfiguration.removeBan(targetId)
            event.reply("<@$targetId> has been unbanned from the bot.")
                .queue()
        } catch (exception: Exception) {
            event.reply("Could not remove the ban: ${exception.message ?: exception.javaClass.simpleName}")
                .setEphemeral(true)
                .queue()
        }
    }

    private fun moderateServer(event: SlashCommandInteractionEvent) {
        val guild = event.guild
        val member = event.member
        if (guild == null || member == null) {
            event.reply("This command can only be used in a server.").setEphemeral(true).queue()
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
                .setEphemeral(true)
                .queue()
            return
        }

        val targetId = readTargetId(event)
        if (targetId == null) {
            event.reply("Select a target user.")
                .setEphemeral(true)
                .queue()
            return
        }
        if (targetId == event.jda.selfUser.idLong) {
            event.reply("The bot cannot moderate itself.").setEphemeral(true).queue()
            return
        }
        if (targetId == event.user.idLong) {
            event.reply("You cannot moderate yourself.").setEphemeral(true).queue()
            return
        }
        if (targetId == guild.ownerIdLong && event.name != "unban") {
            event.reply("You cannot moderate the server owner.").setEphemeral(true).queue()
            return
        }
        if (requiredPermission != null && !guild.selfMember.hasPermission(requiredPermission)) {
            event.reply("I don't have the `${requiredPermission.getName()}` permission to perform that action.")
                .setEphemeral(true)
                .queue()
            return
        }

        val reason = event.getOption("reason")?.asString?.trim()?.takeIf(String::isNotEmpty)
        when (event.name) {
            "warn" -> warnMember(event, guild, member, targetId, reason)
            "unwarn" -> unwarnMember(event, guild, member, targetId)
            "ban" -> banMember(event, guild, member, targetId, reason)
            "unban" -> {
                withPublicDeferredReply(event) {
                    guild.unban(UserSnowflake.fromId(targetId))
                        .reason(formatAuditReason(reason, "Unbanned by ${event.user.name}"))
                        .queue({ completeModeration(event, "<@$targetId> has been unbanned.") }, { failModeration(event, it) })
                }
            }
            "kick" -> retrieveGuildMember(event, guild.id, targetId) { target ->
                if (!ensureCanModerateMember(event, guild, member, target)) return@retrieveGuildMember
                target.kick()
                    .reason(formatAuditReason(reason, "Kicked by ${event.user.name}"))
                    .queue({ completeModeration(event, "<@${target.idLong}> has been kicked.") }, { failModeration(event, it) })
            }
            "mute" -> {
                val duration = try {
                    parseTimeoutDuration(event.getOption("duration")?.asString.orEmpty())
                } catch (exception: IllegalArgumentException) {
                    event.reply(exception.message ?: "Invalid timeout duration.")
                        .setEphemeral(true)
                        .queue()
                    return
                }
                retrieveGuildMember(event, guild.id, targetId) { target ->
                    if (!ensureCanModerateMember(event, guild, member, target)) return@retrieveGuildMember
                    target.timeoutFor(duration)
                        .reason(formatAuditReason(reason, "Timed out by ${event.user.name}"))
                        .queue(
                            { completeModeration(event, "<@${target.idLong}> has been timed out for ${formatDuration(duration)}.") },
                            { failModeration(event, it) }
                        )
                }
            }
            "unmute" -> retrieveGuildMember(event, guild.id, targetId) { target ->
                if (!ensureCanModerateMember(event, guild, member, target)) return@retrieveGuildMember
                if (!target.isTimedOut) {
                    completeModeration(event, "<@${target.idLong}> is not currently timed out.")
                    return@retrieveGuildMember
                }
                target.removeTimeout()
                    .reason(formatAuditReason(reason, "Timeout removed by ${event.user.name}"))
                    .queue({ completeModeration(event, "<@${target.idLong}>'s timeout has been removed.") }, { failModeration(event, it) })
            }
        }
    }

    private fun banMember(
        event: SlashCommandInteractionEvent,
        guild: Guild,
        moderator: Member,
        targetId: Long,
        reason: String?
    ) {
        val auditReason = formatAuditReason(reason, "Banned by ${event.user.name}")
        withPublicDeferredReply(event) {
            guild.retrieveMemberById(targetId).queue(
                { target ->
                    try {
                        if (!ensureCanModerateMember(event, guild, moderator, target)) return@queue
                        guild.ban(UserSnowflake.fromId(targetId), 0, TimeUnit.SECONDS)
                            .reason(auditReason)
                            .queue({ completeModeration(event, "<@$targetId> has been banned.") }, { failModeration(event, it) })
                    } catch (throwable: Throwable) {
                        failModeration(event, throwable)
                        if (throwable is Error) throw throwable
                    }
                },
                { retrievalError ->
                    if (retrievalError is ErrorResponseException &&
                        retrievalError.errorResponse == ErrorResponse.UNKNOWN_MEMBER
                    ) {
                        try {
                            guild.ban(UserSnowflake.fromId(targetId), 0, TimeUnit.SECONDS)
                                .reason(auditReason)
                                .queue({ completeModeration(event, "<@$targetId> has been banned.") }, { failModeration(event, it) })
                        } catch (throwable: Throwable) {
                            failModeration(event, throwable)
                            if (throwable is Error) throw throwable
                        }
                    } else {
                        failModeration(event, retrievalError)
                    }
                }
            )
        }
    }

    private fun unwarnMember(
        event: SlashCommandInteractionEvent,
        guild: Guild,
        moderator: Member,
        targetId: Long
    ) {
        val resolvedTarget = event.getOption("user")?.asMember ?: guild.getMemberById(targetId)
        if (resolvedTarget != null && !moderator.canInteract(resolvedTarget)) {
            event.reply("You can't moderate that user because their highest role is equal to or higher than yours.")
                .setEphemeral(true)
                .queue()
            return
        }
        try {
            val count = warningStore.removeOne(guild.idLong, targetId)
            event.reply("Removed one warning from <@$targetId>. They have **$count** warning(s) remaining.")
                .queue()
        } catch (exception: IllegalArgumentException) {
            event.reply(exception.message ?: "That user has no warnings to remove.")
                .setEphemeral(true)
                .queue()
        } catch (exception: Exception) {
            event.reply("Could not update warnings: ${exception.message ?: exception.javaClass.simpleName}")
                .setEphemeral(true)
                .queue()
        }
    }

    private fun warnMember(
        event: SlashCommandInteractionEvent,
        guild: Guild,
        moderator: Member,
        targetId: Long,
        reason: String?
    ) {
        withPublicDeferredReply(event) {
            guild.retrieveMemberById(targetId).queue({ target ->
                if (!moderator.canInteract(target)) {
                    completeModeration(
                        event,
                        "You can't moderate that user because their highest role is equal to or higher than yours."
                    )
                    return@queue
                }
                val warningCount = try {
                    warningStore.add(guild.idLong, targetId)
                } catch (exception: Exception) {
                    failModeration(event, exception)
                    return@queue
                }

                val warningMessage = Util.truncateForDiscord(
                    buildString {
                        append("You have been warned in **${guild.name}**.")
                        if (reason != null) append("\nReason: $reason")
                    }
                )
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

    private fun ensureCanModerateMember(
        event: SlashCommandInteractionEvent,
        guild: Guild,
        moderator: Member,
        target: Member
    ): Boolean {
        if (!moderator.canInteract(target)) {
            completeModeration(
                event,
                "You can't moderate that user because their highest role is equal to or higher than yours."
            )
            return false
        }
        if (!guild.selfMember.canInteract(target)) {
            completeModeration(
                event,
                "HierarchyException: I can't moderate that user because their highest role is equal to or higher than the bot's role."
            )
            return false
        }
        return true
    }

    private fun retrieveGuildMember(
        event: SlashCommandInteractionEvent,
        guildId: String,
        targetId: Long,
        action: (Member) -> Unit
    ) {
        withPublicDeferredReply(event) {
            event.jda.getGuildById(guildId)
                ?.retrieveMemberById(targetId)
                ?.queue(
                    { member ->
                        try {
                            action(member)
                        } catch (throwable: Throwable) {
                            failModeration(event, throwable)
                            if (throwable is Error) throw throwable
                        }
                    },
                    { failModeration(event, it) }
                )
                ?: failModeration(event, IllegalStateException("The server is no longer available."))
        }
    }

    private fun withPublicDeferredReply(event: SlashCommandInteractionEvent, action: () -> Unit) {
        event.deferReply().queue(
            {
                try {
                    action()
                } catch (throwable: Throwable) {
                    failModeration(event, throwable)
                    if (throwable is Error) throw throwable
                }
            },
            { deferError ->
                LogToWebhookOrSomethingIdfk.logException("Failed to defer moderation reply for /${event.name}", deferError)
                if (!event.isAcknowledged) {
                    val reason = deferError.message ?: deferError.javaClass.simpleName
                    try {
                        event.reply(Util.truncateForDiscord("Moderation action could not start: $reason"))
                            .setEphemeral(true)
                            .queue({}, {})
                    } catch (_: Exception) {
                    }
                }
            }
        )
    }

    private fun completeModeration(event: SlashCommandInteractionEvent, message: String) {
        event.hook.editOriginal(Util.truncateForDiscord(message)).queue({}, { error ->
            LogToWebhookOrSomethingIdfk.logException("Failed to edit moderation reply for /${event.name}", error)
        })
    }

    private fun failModeration(event: SlashCommandInteractionEvent, exception: Throwable) {
        LogToWebhookOrSomethingIdfk.logException("Moderation command /${event.name} failed", exception)
        val hierarchyFailure = generateSequence(exception) { it.cause }
            .filterIsInstance<HierarchyException>()
            .firstOrNull()
        val permissionFailure = generateSequence(exception) { it.cause }
            .filterIsInstance<InsufficientPermissionException>()
            .firstOrNull()
        val message = when {
            hierarchyFailure != null ->
                "HierarchyException: I can't moderate that user because their highest role is equal to or higher than the bot's role."
            permissionFailure != null ->
                "I don't have the `${permissionFailure.permission.getName()}` permission to perform that action."
            else -> {
                val reason = exception.message ?: exception.javaClass.simpleName
                "Moderation action failed: $reason"
            }
        }
        event.hook.editOriginal(Util.truncateForDiscord(message)).queue({}, { error ->
            LogToWebhookOrSomethingIdfk.logException("Failed to edit moderation failure reply for /${event.name}", error)
        })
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
        if (text != null && text.length > MAX_ACTIVITY_TEXT_LENGTH) {
            event.reply("Activity text cannot exceed $MAX_ACTIVITY_TEXT_LENGTH characters.")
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

        val activity = try {
            when (activityType) {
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
        } catch (exception: IllegalArgumentException) {
            event.reply(exception.message ?: "Invalid activity configuration.")
                .setEphemeral(true)
                .queue()
            return
        }

        when {
            status != null && activityType != null -> event.jda.presence.setPresence(status, activity)
            status != null -> event.jda.presence.setStatus(status)
            activityType != null -> event.jda.presence.setActivity(activity)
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
        ).joinToString(" ").ifEmpty { "0s" }
    }

    private fun formatAuditReason(reason: String?, fallback: String): String {
        val raw = reason ?: fallback
        if (raw.length <= MAX_AUDIT_REASON_LENGTH) {
            return raw
        }
        var end = MAX_AUDIT_REASON_LENGTH - 3
        if (end > 0 && Character.isHighSurrogate(raw[end - 1])) {
            end--
        }
        return raw.substring(0, end) + "..."
    }

    private fun escapeMarkdownLinkLabel(label: String): String =
        label.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")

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
        const val MAX_ACTIVITY_TEXT_LENGTH = 128
        const val MAX_AUDIT_REASON_LENGTH = 512
        const val PING_TIMEOUT_MILLIS = 3_000
    }
}
