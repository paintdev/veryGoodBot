package gb.paintdev.funcommands.api

import gb.paintdev.funcommands.core.FunHttpClient
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
import gb.paintdev.funcommands.data.FunGeoAndGameData
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.selections.SelectOption
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.CommandAutoCompleteInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent
import net.dv8tion.jda.api.interactions.commands.Command
import net.dv8tion.jda.api.modals.Modal
import java.awt.Color
import java.time.LocalDate
import java.time.Month
import java.time.ZoneOffset
import java.time.format.TextStyle
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

internal object WikiCommands {
    private data class WikiSummary(
        val title: String,
        val description: String?,
        val extract: String,
        val pageUrl: String,
        val thumbnailUrl: String?
    )

    private data class WikiRabbitHoleSession(
        val ownerId: Long,
        var current: WikiSummary,
        val history: MutableList<String>
    )

    private data class OnThisDayEvent(
        val year: Int,
        val text: String,
        val articleTitle: String?,
        val articleUrl: String?,
        val thumbnailUrl: String?
    )

    private data class OnThisDaySession(
        val month: Int,
        val day: Int,
        val events: List<OnThisDayEvent>,
        var index: Int
    )

    private data class WikiRaceSession(
        val ownerId: Long,
        val targetTitle: String,
        val targetUrl: String,
        var currentTitle: String,
        var currentSummary: String,
        var currentUrl: String,
        var currentLinks: List<String>,
        var filter: String,
        var page: Int,
        val path: MutableList<String>,
        val startedAtMs: Long,
        var finished: Boolean = false,
        var won: Boolean = false
    )

    private val rabbitSessions = FunSessionStore<WikiRabbitHoleSession>()
    private val onThisDaySessions = FunSessionStore<OnThisDaySession>()
    private val raceSessions = FunSessionStore<WikiRaceSession>()

    fun handleWikiSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "random" -> handleWikiRandom(event)
            "search" -> handleWikiSearch(event)
            "onthisday" -> handleOnThisDay(event)
            else -> event.reply("Unknown `/wiki` subcommand.").setEphemeral(true).queue()
        }
    }

    fun handleWikiAutocomplete(event: CommandAutoCompleteInteractionEvent) {
        if (event.focusedOption.name != "query" && event.focusedOption.name != "start" && event.focusedOption.name != "target") {
            event.replyChoices(emptyList()).queue()
            return
        }
        val query = event.focusedOption.value.trim()
        if (query.length < 2) {
            event.replyChoices(
                FunGeoAndGameData.wikiRaceTopics.take(10).map { Command.Choice(it, it) }
            ).queue()
            return
        }
        FunHttpClient.runAsync {
            val choices = try {
                val url = "https://en.wikipedia.org/w/api.php?action=opensearch&search=${FunHttpClient.encode(query)}&limit=10&namespace=0&format=json"
                val arr = FunHttpClient.getJsonArray(url, cacheTtlSeconds = 120, timeoutSeconds = 2)
                if (arr.length() >= 2) {
                    val titles = arr.getArray(1)
                    (0 until titles.length()).mapNotNull { i ->
                        if (titles.isNull(i)) return@mapNotNull null
                        val title = titles.getString(i).take(100)
                        if (title.isNotBlank()) Command.Choice(title, title) else null
                    }
                } else emptyList()
            } catch (_: Exception) {
                emptyList()
            }
            event.replyChoices(choices).queue({}, {})
        }
    }

    private fun handleWikiRandom(event: SlashCommandInteractionEvent) {
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val summary = fetchRandomSummary()
                    val sessionId = rabbitSessions.create(
                        WikiRabbitHoleSession(event.user.idLong, summary, mutableListOf(summary.title))
                    )
                    sendWikiCard(event, sessionId, summary, listOf(summary.title))
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch a Wikipedia article right now: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun handleWikiSearch(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) {
            event.reply("Provide a topic to search on Wikipedia.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val summary = searchAndFetchSummary(query)
                    if (summary == null) {
                        event.hook.editOriginal("No Wikipedia article found for `${FunTextUtils.truncate(query.replace("`", "'"), 80)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val sessionId = rabbitSessions.create(
                        WikiRabbitHoleSession(event.user.idLong, summary, mutableListOf(summary.title))
                    )
                    sendWikiCard(event, sessionId, summary, listOf(summary.title))
                } catch (e: Exception) {
                    event.hook.editOriginal("Wikipedia lookup failed: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun sendWikiCard(
        event: SlashCommandInteractionEvent,
        sessionId: String,
        summary: WikiSummary,
        history: List<String>
    ) {
        val embed = buildWikiEmbed(summary, history)
        val row = buildWikiButtons(sessionId, summary.pageUrl)
        event.hook.editOriginalEmbeds(embed)
            .setComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildWikiEmbed(summary: WikiSummary, history: List<String>): net.dv8tion.jda.api.entities.MessageEmbed {
        val safePageUrl = FunTextUtils.sanitizeHttpUrl(summary.pageUrl)
        val eb = EmbedBuilder()
            .setColor(Color(59, 130, 246))
            .setTitle(FunTextUtils.truncate(summary.title, 250), safePageUrl)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(summary.extract), 1800))

        summary.description?.takeIf { it.isNotBlank() }?.let {
            eb.setAuthor(FunTextUtils.truncate(it, 200))
        }
        summary.thumbnailUrl?.let { eb.setThumbnail(it) }

        if (history.size > 1) {
            val trail = history.takeLast(5).joinToString(" → ")
            val prefix = if (history.size > 5) "… → " else ""
            eb.addField("Rabbit Hole Trail (${history.size} deep)", FunTextUtils.truncate(prefix + trail, 1000), false)
        }
        eb.setFooter("Wikipedia • Click 'Rabbit Hole' to follow a random link on this page")
        return eb.build()
    }

    private fun buildWikiButtons(sessionId: String, pageUrl: String): ActionRow {
        val buttons = mutableListOf<Button>(
            Button.primary("fun:wiki:hole:$sessionId", "Rabbit Hole 🕳️"),
            Button.secondary("fun:wiki:rand:$sessionId", "Random Article 🎲")
        )
        FunTextUtils.sanitizeHttpUrl(pageUrl, maxLength = 512)?.let { safeUrl ->
            buttons += Button.link(safeUrl, "Read Full Article")
        }
        return ActionRow.of(buttons)
    }

    private fun handleOnThisDay(event: SlashCommandInteractionEvent) {
        val today = LocalDate.now(ZoneOffset.UTC)
        val month = event.getOption("month")?.asInt ?: today.monthValue
        val day = event.getOption("day")?.asInt ?: today.dayOfMonth
        if (month !in 1..12 || day !in 1..Month.of(month).maxLength()) {
            event.reply("Pick a valid calendar month and day (e.g. February has at most 29 days).").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val mm = String.format(Locale.US, "%02d", month)
                    val dd = String.format(Locale.US, "%02d", day)
                    val obj = FunHttpClient.getJsonObject(
                        "https://en.wikipedia.org/api/rest_v1/feed/onthisday/events/$mm/$dd",
                        cacheTtlSeconds = 3600
                    )
                    val arr = obj.optArray("events").orElse(null)
                    if (arr == null || arr.isEmpty) {
                        event.hook.editOriginal("No historical events found for $mm/$dd.").queue()
                        return@runAsync
                    }
                    val events = (0 until arr.length()).mapNotNull { i ->
                        val item = arr.getObject(i)
                        val year = item.getInt("year", 0)
                        val text = item.getString("text", "").trim()
                        if (text.isBlank()) return@mapNotNull null
                        val pages = item.optArray("pages").orElse(null)
                        val firstPage = if (pages != null && !pages.isEmpty) pages.getObject(0) else null
                        val pageTitle = firstPage?.optObject("titles")?.orElse(null)?.getString("normalized", "")
                            ?.takeIf { it.isNotBlank() }
                            ?: firstPage?.getString("title", "")?.replace('_', ' ')?.takeIf { it.isNotBlank() }
                        val pageUrl = FunTextUtils.sanitizeHttpUrl(
                            firstPage?.optObject("content_urls")?.orElse(null)
                                ?.optObject("desktop")?.orElse(null)?.getString("page", ""),
                            maxLength = 512
                        )
                        val thumb = FunTextUtils.sanitizeHttpUrl(
                            firstPage?.optObject("thumbnail")?.orElse(null)?.getString("source", "")
                        )
                        OnThisDayEvent(year, text, pageTitle, pageUrl, thumb)
                    }.sortedByDescending { it.year }

                    if (events.isEmpty()) {
                        event.hook.editOriginal("No historical events found for that date.").queue()
                        return@runAsync
                    }
                    val startIdx = ThreadLocalRandom.current().nextInt(events.size)
                    val session = OnThisDaySession(month, day, events, startIdx)
                    val sid = onThisDaySessions.create(session)
                    event.hook.editOriginalEmbeds(buildOnThisDayEmbed(session, startIdx))
                        .setComponents(buildOnThisDayRow(sid, session, startIdx))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch On This Day history: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildOnThisDayEmbed(session: OnThisDaySession, index: Int): net.dv8tion.jda.api.entities.MessageEmbed {
        val ev = session.events[index]
        val monthName = Month.of(session.month).getDisplayName(TextStyle.FULL, Locale.ENGLISH)
        val yearStr = if (ev.year < 0) "${-ev.year} BCE" else ev.year.toString()
        val eb = EmbedBuilder()
            .setColor(Color(245, 158, 11))
            .setAuthor("On This Day • $monthName ${session.day}")
            .setTitle("Year $yearStr", ev.articleUrl)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(ev.text), 2000))
            .setFooter("Event ${index + 1} of ${session.events.size} • Wikipedia")
        ev.articleTitle?.let { eb.addField("Featured Article", FunTextUtils.truncate(it, 250), true) }
        ev.thumbnailUrl?.let { eb.setThumbnail(it) }
        return eb.build()
    }

    private fun buildOnThisDayRow(sid: String, session: OnThisDaySession, index: Int): ActionRow {
        val ev = session.events[index]
        val buttons = mutableListOf(
            Button.secondary("fun:otd:prev:$sid", "◀ Older"),
            Button.primary("fun:otd:rand:$sid", "Random 🎲"),
            Button.secondary("fun:otd:next:$sid", "Newer ▶")
        )
        ev.articleUrl?.let { buttons += Button.link(it, "Wikipedia") }
        return ActionRow.of(buttons)
    }

    // ==================== /wikirace ====================

    fun handleWikiRaceSlash(event: SlashCommandInteractionEvent) {
        val startOpt = event.getOption("start")?.asString?.trim()?.takeIf { it.isNotBlank() }
        val targetOpt = event.getOption("target")?.asString?.trim()?.takeIf { it.isNotBlank() }

        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val chosenPair = if (startOpt == null || targetOpt == null) {
                        val shuffled = FunGeoAndGameData.wikiRaceTopics.shuffled()
                        (startOpt ?: shuffled[0]) to (targetOpt ?: shuffled.first { !it.equals(startOpt ?: shuffled[0], ignoreCase = true) })
                    } else {
                        startOpt to targetOpt
                    }

                    val startFuture = FunHttpClient.supplyAsync { searchAndFetchSummary(chosenPair.first) }
                    val targetFuture = FunHttpClient.supplyAsync { searchAndFetchSummary(chosenPair.second) }
                    val startSummary = startFuture.join()
                    val targetSummary = targetFuture.join()
                    if (startSummary == null || targetSummary == null) {
                        event.hook.editOriginal("Couldn't resolve one of those Wikipedia pages. Try another start or target!").queue()
                        return@runAsync
                    }
                    if (startSummary.title.equals(targetSummary.title, ignoreCase = true)) {
                        event.hook.editOriginal("Start and target articles must be different!").queue()
                        return@runAsync
                    }

                    val links = fetchPageLinks(startSummary.title)
                    if (links.isEmpty()) {
                        event.hook.editOriginal("`${startSummary.title.replace("`", "'")}` has no outgoing links to race from. Try again!")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }

                    val session = WikiRaceSession(
                        ownerId = event.user.idLong,
                        targetTitle = targetSummary.title,
                        targetUrl = targetSummary.pageUrl,
                        currentTitle = startSummary.title,
                        currentSummary = startSummary.extract,
                        currentUrl = startSummary.pageUrl,
                        currentLinks = links,
                        filter = "",
                        page = 0,
                        path = mutableListOf(startSummary.title),
                        startedAtMs = System.currentTimeMillis()
                    )
                    val sid = raceSessions.create(session)
                    val (embed, rows) = renderWikiRace(sid, session)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(rows)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Failed to start Wiki Race: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun renderWikiRace(sid: String, s: WikiRaceSession): Pair<net.dv8tion.jda.api.entities.MessageEmbed, List<ActionRow>> = synchronized(s) {
        val elapsedSec = ((System.currentTimeMillis() - s.startedAtMs) / 1000L).toInt()
        val hops = s.path.size - 1

        if (s.finished) {
            val won = s.won
            val eb = EmbedBuilder()
                .setColor(if (won) Color(34, 197, 94) else Color(239, 68, 68))
                .setTitle(if (won) "🏁 Wiki Race Complete!" else "🏳️ Wiki Race Ended")
                .setDescription(
                    if (won) {
                        "Reached **${s.targetTitle}** in **$hops** click${if (hops == 1) "" else "s"} (${FunTextUtils.formatDurationSeconds(elapsedSec)})!"
                    } else {
                        "Gave up after **$hops** clicks trying to reach **${s.targetTitle}**."
                    }
                )
                .addField("Full Path", FunTextUtils.truncate(s.path.joinToString(" → "), 1020), false)
            val endButtons = buildList {
                FunTextUtils.sanitizeHttpUrl(s.targetUrl, maxLength = 512)?.let { add(Button.link(it, "Target Page")) }
                FunTextUtils.sanitizeHttpUrl(s.currentUrl, maxLength = 512)?.let { add(Button.link(it, "Last Page")) }
            }
            return@synchronized eb.build() to (if (endButtons.isNotEmpty()) listOf(ActionRow.of(endButtons)) else emptyList())
        }

        val filtered = if (s.filter.isBlank()) {
            s.currentLinks
        } else {
            s.currentLinks.filter { it.contains(s.filter, ignoreCase = true) }
        }

        // If target is directly linked on this page, put it at the top when unfiltered!
        val ordered = if (s.filter.isBlank() && filtered.any { it.equals(s.targetTitle, ignoreCase = true) }) {
            val targetExact = filtered.first { it.equals(s.targetTitle, ignoreCase = true) }
            listOf(targetExact) + filtered.filterNot { it.equals(s.targetTitle, ignoreCase = true) }
        } else {
            filtered
        }

        val pageSize = 25
        val totalPages = ((ordered.size + pageSize - 1) / pageSize).coerceAtLeast(1)
        val safePage = s.page.coerceIn(0, totalPages - 1)
        s.page = safePage
        val slice = ordered.drop(safePage * pageSize).take(pageSize)

        val trailDisplay = if (s.path.size <= 6) s.path.joinToString(" → ")
        else "… → " + s.path.takeLast(5).joinToString(" → ")

        val safeTargetLabel = FunTextUtils.escapeMarkdownLinkLabel(FunTextUtils.truncate(s.targetTitle, 180))
        val targetFieldVal = if (s.targetUrl.length <= 750) "[$safeTargetLabel](<${s.targetUrl}>)" else safeTargetLabel
        val eb = EmbedBuilder()
            .setColor(Color(99, 102, 241))
            .setAuthor("Wiki Race • Hop $hops • ${FunTextUtils.formatDurationSeconds(elapsedSec)}")
            .setTitle("Current: ${FunTextUtils.truncate(s.currentTitle, 200)}", s.currentUrl)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(s.currentSummary), 450))
            .addField("🎯 Target Article", targetFieldVal, true)
            .addField("🔗 Links Available", "${ordered.size} of ${s.currentLinks.size}" + if (s.filter.isNotBlank()) " (filter: `${s.filter.replace("`", "'")}`)" else "", true)
            .addField("🧭 Path", FunTextUtils.truncate(trailDisplay, 1000), false)
            .setFooter("Page ${safePage + 1}/$totalPages • Pick an outgoing Wikipedia link below or Filter to search")

        val rows = mutableListOf<ActionRow>()
        if (slice.isNotEmpty()) {
            val menu = StringSelectMenu.create("fun:wikirace:pick:$sid")
                .setPlaceholder("Choose a link from '${FunTextUtils.truncate(s.currentTitle, 45)}'…")
            slice.forEachIndexed { idx, title ->
                val isTarget = title.equals(s.targetTitle, ignoreCase = true)
                val label = FunTextUtils.truncate(if (isTarget) "🎯 $title" else title, 100)
                menu.addOptions(SelectOption.of(label, (safePage * pageSize + idx).toString()))
            }
            rows += ActionRow.of(menu.build())
        }

        val controls = mutableListOf<Button>(
            Button.secondary("fun:wikirace:prev:$sid", "◀ Prev").withDisabled(safePage <= 0),
            Button.secondary("fun:wikirace:next:$sid", "Next ▶").withDisabled(safePage >= totalPages - 1),
            Button.primary("fun:wikirace:filter:$sid", if (s.filter.isBlank()) "🔍 Filter Links" else "🔍 Filter: ${FunTextUtils.truncate(s.filter, 18)}")
        )
        if (s.filter.isNotBlank()) {
            controls += Button.secondary("fun:wikirace:clear:$sid", "Clear Filter")
        }
        controls += Button.danger("fun:wikirace:quit:$sid", "Give Up")
        rows += ActionRow.of(controls)

        eb.build() to rows
    }

    // ==================== Component Handlers ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        // parts: ["fun", "wiki"|"otd"|"wikirace", action, sessionId]
        if (parts.size < 4) return
        val category = parts[1]
        val action = parts[2]
        val sid = parts[3]

        when (category) {
            "wiki" -> handleWikiButton(event, action, sid)
            "otd" -> handleOnThisDayButton(event, action, sid)
            "wikirace" -> handleWikiRaceButton(event, action, sid)
        }
    }

    private fun handleWikiButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val session = rabbitSessions.get(sid)
        if (session == null) {
            event.reply("This Wikipedia session expired. Run `/wiki` again!").setEphemeral(true).queue()
            return
        }
        event.deferEdit().queue({
            FunHttpClient.runAsync {
                try {
                    val (currentTitle, historySnapshot) = synchronized(session) {
                        session.current.title to session.history.toSet()
                    }
                    val next = when (action) {
                        "hole" -> {
                            val links = fetchPageLinks(currentTitle)
                            val unseen = links.filterNot { it in historySnapshot }
                            val pool = unseen.ifEmpty { links }
                            if (pool.isEmpty()) fetchRandomSummary()
                            else {
                                val chosen = pool[ThreadLocalRandom.current().nextInt(pool.size)]
                                fetchSummaryByTitle(chosen) ?: fetchRandomSummary()
                            }
                        }
                        "rand" -> fetchRandomSummary()
                        else -> return@runAsync
                    }
                    val updatedHistory = synchronized(session) {
                        if (action == "rand") session.history.clear()
                        session.current = next
                        session.history += next.title
                        if (session.history.size > 25) session.history.removeFirst()
                        session.history.toList()
                    }
                    event.hook.editOriginalEmbeds(buildWikiEmbed(next, updatedHistory))
                        .setComponents(buildWikiButtons(sid, next.pageUrl))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.sendMessage("Couldn't jump to the next Wikipedia article: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .setEphemeral(true)
                        .queue()
                }
            }
        }, {})
    }

    private fun handleOnThisDayButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val session = onThisDaySessions.get(sid)
        if (session == null) {
            event.reply("This history session expired. Run `/wiki onthisday` again!").setEphemeral(true).queue()
            return
        }
        val idx = synchronized(session) {
            when (action) {
                "prev" -> session.index = (session.index + 1) % session.events.size
                "next" -> session.index = (session.index - 1 + session.events.size) % session.events.size
                "rand" -> session.index = ThreadLocalRandom.current().nextInt(session.events.size)
            }
            session.index
        }
        event.editMessageEmbeds(buildOnThisDayEmbed(session, idx))
            .setComponents(buildOnThisDayRow(sid, session, idx))
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun handleWikiRaceButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val session = raceSessions.get(sid)
        if (session == null) {
            event.reply("This Wiki Race session expired. Start a fresh one with `/wikirace`!").setEphemeral(true).queue()
            return
        }
        if (synchronized(session) { session.finished }) {
            event.reply("This Wiki Race is already over!").setEphemeral(true).queue()
            return
        }
        if (action == "filter") {
            val modal = Modal.create("fun:wikirace:filtermodal:$sid", "Filter Outgoing Links")
                .addComponents(
                    Label.of(
                        "Keyword to filter links (blank to clear)",
                        TextInput.create("keyword", TextInputStyle.SHORT)
                            .setPlaceholder("e.g. Science, History, Japan…")
                            .setRequired(false)
                            .setMaxLength(50)
                            .build()
                    )
                )
                .build()
            event.replyModal(modal).queue()
            return
        }
        val alreadyFinished = synchronized(session) {
            if (session.finished) true else {
                when (action) {
                    "prev" -> session.page = (session.page - 1).coerceAtLeast(0)
                    "next" -> session.page += 1
                    "clear" -> {
                        session.filter = ""
                        session.page = 0
                    }
                    "quit" -> session.finished = true
                }
                false
            }
        }
        if (alreadyFinished) {
            event.reply("This Wiki Race is already over!").setEphemeral(true).queue()
            return
        }
        val (embed, rows) = renderWikiRace(sid, session)
        event.editMessageEmbeds(embed)
            .setComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    fun handleSelect(event: StringSelectInteractionEvent, parts: List<String>) {
        // fun:wikirace:pick:<sid>
        if (parts.size < 4 || parts[1] != "wikirace" || parts[2] != "pick") return
        val sid = parts[3]
        val session = raceSessions.get(sid)
        if (session == null) {
            event.reply("This Wiki Race session expired.").setEphemeral(true).queue()
            return
        }
        val chosenIdx = event.values.firstOrNull()?.toIntOrNull() ?: return
        val (isFinished, ordered) = synchronized(session) {
            if (session.finished) {
                true to emptyList()
            } else {
                val filtered = if (session.filter.isBlank()) session.currentLinks
                else session.currentLinks.filter { it.contains(session.filter, ignoreCase = true) }
                val list = if (session.filter.isBlank() && filtered.any { it.equals(session.targetTitle, ignoreCase = true) }) {
                    val targetExact = filtered.first { it.equals(session.targetTitle, ignoreCase = true) }
                    listOf(targetExact) + filtered.filterNot { it.equals(session.targetTitle, ignoreCase = true) }
                } else filtered
                false to list
            }
        }
        if (isFinished) {
            event.reply("This Wiki Race has already ended.").setEphemeral(true).queue()
            return
        }
        val nextTitle = ordered.getOrNull(chosenIdx)
        if (nextTitle == null) {
            event.reply("That link is no longer on this page.").setEphemeral(true).queue()
            return
        }

        event.deferEdit().queue({
            FunHttpClient.runAsync {
                try {
                    val summary = fetchSummaryByTitle(nextTitle)
                    val resolvedTitle = summary?.title ?: nextTitle
                    val reachedTarget = resolvedTitle.equals(session.targetTitle, ignoreCase = true) ||
                        nextTitle.equals(session.targetTitle, ignoreCase = true)

                    val nextLinks = if (reachedTarget) emptyList() else fetchPageLinks(resolvedTitle)
                    val applied = synchronized(session) {
                        if (session.finished) false else {
                            session.currentTitle = resolvedTitle
                            session.currentSummary = summary?.extract ?: "Wikipedia article."
                            session.currentUrl = summary?.pageUrl
                                ?: "https://en.wikipedia.org/wiki/${FunHttpClient.encodePathSegment(resolvedTitle.replace(' ', '_'))}"
                            session.currentLinks = nextLinks
                            session.filter = ""
                            session.page = 0
                            session.path += resolvedTitle
                            if (reachedTarget) {
                                session.won = true
                                session.finished = true
                            }
                            true
                        }
                    }
                    if (!applied) {
                        event.hook.sendMessage("This Wiki Race already ended while loading that page.").setEphemeral(true).queue()
                        return@runAsync
                    }
                    val (embed, rows) = renderWikiRace(sid, session)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(rows)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.sendMessage("Couldn't open `${nextTitle.replace("`", "'")}`: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .setEphemeral(true)
                        .queue()
                }
            }
        }, {})
    }

    fun handleModal(event: ModalInteractionEvent, parts: List<String>) {
        // fun:wikirace:filtermodal:<sid>
        if (parts.size < 4 || parts[1] != "wikirace" || parts[2] != "filtermodal") return
        val sid = parts[3]
        val session = raceSessions.get(sid)
        if (session == null) {
            event.reply("This Wiki Race session is no longer active.").setEphemeral(true).queue()
            return
        }
        val keyword = event.getValue("keyword")?.asString?.trim().orEmpty()
        val alreadyFinished = synchronized(session) {
            if (session.finished) true else {
                session.filter = keyword
                session.page = 0
                false
            }
        }
        if (alreadyFinished) {
            event.reply("This Wiki Race session is no longer active.").setEphemeral(true).queue()
            return
        }
        val (embed, rows) = renderWikiRace(sid, session)
        event.editMessageEmbeds(embed)
            .setComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    // ==================== Wikipedia REST & MediaWiki Helpers ====================

    private fun fetchRandomSummary(): WikiSummary {
        val obj = FunHttpClient.getJsonObject("https://en.wikipedia.org/api/rest_v1/page/random/summary")
        return parseSummary(obj)
    }

    private fun searchAndFetchSummary(query: String): WikiSummary? {
        val direct = fetchSummaryByTitle(query)
        if (direct != null) return direct
        val url = "https://en.wikipedia.org/w/api.php?action=opensearch&search=${FunHttpClient.encode(query)}&limit=3&namespace=0&format=json"
        val arr = FunHttpClient.getJsonArray(url, cacheTtlSeconds = 300)
        if (arr.length() < 2) return null
        val titles = arr.getArray(1)
        for (i in 0 until titles.length()) {
            val found = fetchSummaryByTitle(titles.getString(i))
            if (found != null) return found
        }
        return null
    }

    private fun fetchSummaryByTitle(title: String): WikiSummary? {
        val slug = FunHttpClient.encodePathSegment(title.trim().replace(' ', '_'))
        return try {
            val obj = FunHttpClient.getJsonObject(
                "https://en.wikipedia.org/api/rest_v1/page/summary/$slug",
                cacheTtlSeconds = 600
            )
            if (obj.getString("type", "") == "https://mediawiki.org/wiki/HyperSwitch/errors/not_found") {
                null
            } else {
                parseSummary(obj)
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseSummary(obj: net.dv8tion.jda.api.utils.data.DataObject): WikiSummary {
        val title = obj.getString("title", "Wikipedia Article").ifBlank { "Wikipedia Article" }
        val desc = obj.getString("description", "").takeIf { it.isNotBlank() }
        val extract = obj.getString("extract", "No summary available.").ifBlank { "No summary available." }
        val fallbackUrl = "https://en.wikipedia.org/wiki/${FunHttpClient.encodePathSegment(title.replace(' ', '_'))}"
        val rawUrl = obj.optObject("content_urls").orElse(null)
            ?.optObject("desktop")?.orElse(null)
            ?.getString("page", "")
        val url = FunTextUtils.sanitizeHttpUrl(rawUrl) ?: fallbackUrl
        val thumb = FunTextUtils.sanitizeHttpUrl(obj.optObject("thumbnail").orElse(null)?.getString("source", ""))
        return WikiSummary(title, desc, extract, url, thumb)
    }

    private fun formatError(throwable: Throwable): String {
        var current: Throwable = throwable
        var depth = 0
        while (current is java.util.concurrent.CompletionException && current.cause != null && depth < 8) {
            current = current.cause!!
            depth++
        }
        val msg = current.message?.takeIf { it.isNotBlank() } ?: current.javaClass.simpleName
        return FunTextUtils.truncate(msg, 300)
    }

    private fun fetchPageLinks(title: String): List<String> {
        val url = "https://en.wikipedia.org/w/api.php?action=query&titles=${FunHttpClient.encode(title)}" +
            "&prop=links&plnamespace=0&pllimit=500&redirects=1&format=json"
        val obj = FunHttpClient.getJsonObject(url, cacheTtlSeconds = 600)
        val pages = obj.optObject("query").orElse(null)?.optObject("pages")?.orElse(null) ?: return emptyList()
        val result = mutableListOf<String>()
        for (key in pages.keys()) {
            val pageObj = pages.optObject(key).orElse(null) ?: continue
            val links = pageObj.optArray("links").orElse(null) ?: continue
            for (i in 0 until links.length()) {
                val linkTitle = links.getObject(i).getString("title", "").trim()
                if (linkTitle.isNotBlank() && !linkTitle.startsWith("List of ") && !linkTitle.contains("(disambiguation)")) {
                    result += linkTitle
                }
            }
        }
        return result.distinct()
    }
}
