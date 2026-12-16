package gb.paintdev.funcommands.games

import gb.paintdev.funcommands.api.MediaCommands
import gb.paintdev.funcommands.api.PokemonCommands
import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunHttpClient
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
import gb.paintdev.funcommands.data.CountryInfo
import gb.paintdev.funcommands.data.FunGeoAndGameData
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.FileUpload
import java.awt.Color
import java.awt.GradientPaint
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom

internal object TriviaAndQuizGames {
    // ==================== /trivia (OpenTDB) ====================

    private data class TriviaQuestion(
        val category: String,
        val difficulty: String,
        val question: String,
        val options: List<String>,
        val correctIndex: Int
    )

    private data class TriviaSession(
        val ownerId: Long,
        val soloOnly: Boolean,
        val categoryId: Int?,
        val difficulty: String?,
        var current: TriviaQuestion,
        var streak: Int = 0,
        var correctTotal: Int = 0,
        var playedTotal: Int = 0,
        var answered: Boolean = false,
        var loadingNext: Boolean = false
    )

    private val triviaSessions = FunSessionStore<TriviaSession>()

    fun handleTriviaSlash(event: SlashCommandInteractionEvent) {
        val categoryId = event.getOption("category")?.asInt
        val difficulty = event.getOption("difficulty")?.asString
        val soloOnly = event.getOption("solo")?.asBoolean ?: false

        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val q = fetchTriviaQuestion(categoryId, difficulty)
                    val session = TriviaSession(event.user.idLong, soloOnly, categoryId, difficulty, q)
                    val sid = triviaSessions.create(session)
                    val (embed, rows) = buildTriviaView(sid, session, feedback = null, pickedIndex = -1)
                    event.hook.editOriginalEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch a trivia question right now: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchTriviaQuestion(categoryId: Int?, difficulty: String?): TriviaQuestion {
        val url = buildString {
            append("https://opentdb.com/api.php?amount=1&type=multiple")
            if (categoryId != null && categoryId > 0) append("&category=$categoryId")
            if (!difficulty.isNullOrBlank() && difficulty != "any") append("&difficulty=$difficulty")
        }
        val obj = FunHttpClient.getJsonObject(url)
        val arr = obj.optArray("results").orElse(null)
        if (arr == null || arr.isEmpty) {
            if (obj.getInt("response_code", 0) == 5) {
                throw gb.paintdev.funcommands.core.FunApiException(429, "OpenTDB is rate-limiting requests — wait a few seconds and try again")
            }
            // Fallback without strict difficulty filter if pool is exhausted
            val fallback = FunHttpClient.getJsonObject("https://opentdb.com/api.php?amount=1&type=multiple")
            val fallbackArr = fallback.optArray("results").orElse(null)
            if (fallbackArr == null || fallbackArr.isEmpty) {
                throw gb.paintdev.funcommands.core.FunApiException(503, "OpenTDB returned no trivia questions right now — wait a few seconds and try again")
            }
            return parseTriviaObject(fallbackArr.getObject(0))
        }
        return parseTriviaObject(arr.getObject(0))
    }

    private fun parseTriviaObject(o: net.dv8tion.jda.api.utils.data.DataObject): TriviaQuestion {
        val category = FunTextUtils.decodeHtmlEntities(o.getString("category", "General Knowledge"))
        val diff = o.getString("difficulty", "medium")
        val question = FunTextUtils.decodeHtmlEntities(o.getString("question", ""))
        val correct = FunTextUtils.decodeHtmlEntities(o.getString("correct_answer", ""))
        val wrongArr = o.getArray("incorrect_answers")
        val all = mutableListOf(correct)
        for (i in 0 until wrongArr.length()) {
            all += FunTextUtils.decodeHtmlEntities(wrongArr.getString(i))
        }
        all.shuffle()
        return TriviaQuestion(category, diff, question, all, all.indexOf(correct))
    }

    private fun buildTriviaView(
        sid: String,
        s: TriviaSession,
        feedback: String?,
        pickedIndex: Int
    ): Pair<net.dv8tion.jda.api.entities.MessageEmbed, List<ActionRow>> = synchronized(s) {
        val q = s.current
        val diffBadge = when (q.difficulty.lowercase()) {
            "easy" -> "🟢 Easy"
            "hard" -> "🔴 Hard"
            else -> "🟡 Medium"
        }
        val labels = listOf("A", "B", "C", "D")
        val optionsText = q.options.mapIndexed { i, opt ->
            val label = labels.getOrElse(i) { "${i + 1}" }
            val prefix = when {
                !s.answered -> "**$label.**"
                i == q.correctIndex -> "✅ **$label.**"
                i == pickedIndex -> "❌ **$label.**"
                else -> "▫️ $label."
            }
            "$prefix $opt"
        }.joinToString("\n")

        val color = when {
            !s.answered -> Color(99, 102, 241)
            pickedIndex == q.correctIndex -> Color(34, 197, 94)
            else -> Color(239, 68, 68)
        }

        val longQuestion = q.question.length > 250
        val descBody = buildString {
            if (longQuestion) {
                append("**").append(q.question).append("**\n\n")
            }
            append(optionsText)
            if (feedback != null) append("\n\n").append(feedback)
        }
        val eb = EmbedBuilder()
            .setColor(color)
            .setAuthor(FunTextUtils.truncate("${q.category} • $diffBadge", 250))
            .setTitle(if (longQuestion) "Trivia Question" else q.question)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(descBody), 4000))
            .setFooter("Score: ${s.correctTotal}/${s.playedTotal} • Streak: ${s.streak} • ${if (s.soloOnly) "Solo Mode" else "Open to Everyone"}")

        val answerButtons = q.options.take(5).mapIndexed { idx, opt ->
            val label = labels.getOrElse(idx) { "${idx + 1}" }
            val btnLabel = FunTextUtils.truncate("$label: $opt", 78)
            when {
                !s.answered -> Button.secondary("fun:trivia:ans:$sid:$idx", btnLabel)
                idx == q.correctIndex -> Button.success("fun:trivia:ans:$sid:$idx", btnLabel).asDisabled()
                idx == pickedIndex -> Button.danger("fun:trivia:ans:$sid:$idx", btnLabel).asDisabled()
                else -> Button.secondary("fun:trivia:ans:$sid:$idx", btnLabel).asDisabled()
            }
        }
        val rows = mutableListOf(ActionRow.of(answerButtons))
        if (s.answered) {
            rows += ActionRow.of(Button.primary("fun:trivia:next:$sid", "Next Question ▶"))
        }
        eb.build() to rows
    }

    // ==================== /higherlower (Live Steam / Countries / Pokémon BST) ====================

    internal data class CompareCard(
        val id: String,
        val name: String,
        val subtitle: String,
        val metricValue: Long,
        val metricLabel: String,
        val imageUrl: String
    )

    private data class HigherLowerSession(
        val ownerId: Long,
        val mode: String,
        var left: CompareCard,
        var right: CompareCard,
        val usedIds: MutableSet<String>,
        var streak: Int = 0,
        var gameOver: Boolean = false,
        var busy: Boolean = false
    )

    private val higherLowerSessions = FunSessionStore<HigherLowerSession>()
    private val higherLowerBestByKey = ConcurrentHashMap<String, Int>()

    fun handleHigherLowerSlash(event: SlashCommandInteractionEvent) {
        val mode = event.getOption("mode")?.asString ?: "steam"
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val used = mutableSetOf<String>()
                    val left = nextCompareCard(mode, used)
                    used += left.id
                    val right = nextCompareCard(mode, used)
                    used += right.id

                    val session = HigherLowerSession(event.user.idLong, mode, left, right, used)
                    val sid = higherLowerSessions.create(session)
                    val (embed, png, row) = buildHigherLowerView(sid, session, revealRight = false, statusLine = null)
                    event.hook.editOriginalEmbeds(embed)
                        .setFiles(FileUpload.fromData(png, "higherlower.png"))
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't start Higher or Lower: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun nextCompareCard(mode: String, excludeIds: Set<String>, currentId: String? = null): CompareCard {
        val rng = ThreadLocalRandom.current()
        return when (mode) {
            "steam" -> {
                val pool = FunGeoAndGameData.steamGames.filterNot { it.appId.toString() in excludeIds }
                    .ifEmpty { FunGeoAndGameData.steamGames.filterNot { it.appId.toString() == currentId } }
                    .ifEmpty { FunGeoAndGameData.steamGames }
                for (attempt in 0 until 6) {
                    val game = pool[rng.nextInt(pool.size)]
                    val count = MediaCommands.fetchSteamPlayerCount(game.appId)
                    if (count != null && count > 0) {
                        return CompareCard(
                            id = game.appId.toString(),
                            name = game.name,
                            subtitle = game.genre,
                            metricValue = count.toLong(),
                            metricLabel = "Live Steam Players",
                            imageUrl = game.headerUrl
                        )
                    }
                }
                error("Steam API didn't return player counts right now")
            }
            "area" -> {
                val pool = FunGeoAndGameData.countries.filterNot { it.code in excludeIds }
                    .ifEmpty { FunGeoAndGameData.countries.filterNot { it.code == currentId } }
                    .ifEmpty { FunGeoAndGameData.countries }
                val c = pool[rng.nextInt(pool.size)]
                CompareCard(c.code, c.name, c.region, c.areaKm2, "Land Area (km²)", c.flagUrl)
            }
            "pokemon" -> {
                val pool = FunGeoAndGameData.iconicPokemonIds.filterNot { it.toString() in excludeIds }
                    .ifEmpty { FunGeoAndGameData.iconicPokemonIds.filterNot { it.toString() == currentId } }
                    .ifEmpty { FunGeoAndGameData.iconicPokemonIds }
                val id = pool[rng.nextInt(pool.size)]
                val p = PokemonCommands.fetchPokemon(id.toString(), includeSpecies = false)
                CompareCard(
                    id = p.id.toString(),
                    name = p.displayName,
                    subtitle = p.types.joinToString("/") { FunTextUtils.titleCase(it) },
                    metricValue = p.bst.toLong(),
                    metricLabel = "Base Stat Total",
                    imageUrl = p.artworkUrl
                )
            }
            else -> {
                val pool = FunGeoAndGameData.countries.filterNot { it.code in excludeIds }
                    .ifEmpty { FunGeoAndGameData.countries.filterNot { it.code == currentId } }
                    .ifEmpty { FunGeoAndGameData.countries }
                val c = pool[rng.nextInt(pool.size)]
                CompareCard(c.code, c.name, c.region, c.population, "Population", c.flagUrl)
            }
        }
    }

    private fun buildHigherLowerView(
        sid: String,
        s: HigherLowerSession,
        revealRight: Boolean,
        statusLine: String?
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> {
        val left: CompareCard
        val right: CompareCard
        val streak: Int
        val gameOver: Boolean
        synchronized(s) {
            left = s.left
            right = s.right
            streak = s.streak
            gameOver = s.gameOver
        }
        val pbKey = "${s.ownerId}:${s.mode}"
        val best = higherLowerBestByKey.merge(pbKey, streak) { old, cur -> maxOf(old, cur) } ?: streak
        val png = renderHigherLowerCard(left, right, revealRight, streak, best)
        val unit = when (s.mode) {
            "steam" -> "players online right now"
            "area" -> "km²"
            "pokemon" -> "Base Stat Total"
            else -> "people"
        }
        val modeTitle = when (s.mode) {
            "steam" -> "Live Steam Players"
            "area" -> "Country Area"
            "pokemon" -> "Pokémon Base Stat Total"
            else -> "Country Population"
        }

        val desc = buildString {
            if (statusLine != null) appendLine(statusLine).appendLine()
            appendLine("**${left.name}**: **${FunTextUtils.formatNumber(left.metricValue)}** $unit")
            if (revealRight) {
                append("**${right.name}**: **${FunTextUtils.formatNumber(right.metricValue)}** $unit")
            } else {
                append("Does **${right.name}** have **HIGHER** or **LOWER**?")
            }
        }

        val eb = EmbedBuilder()
            .setColor(
                when {
                    gameOver -> Color(239, 68, 68)
                    revealRight -> Color(34, 197, 94)
                    else -> Color(59, 130, 246)
                }
            )
            .setTitle("⬆️⬇️ Higher or Lower — $modeTitle")
            .setDescription(desc)
            .setImage("attachment://higherlower.png")
            .setFooter("Streak: $streak • Personal Best: $best")

        val row = if (gameOver) {
            ActionRow.of(Button.primary("fun:hl:restart:$sid", "Play Again 🔁"))
        } else {
            ActionRow.of(
                Button.success("fun:hl:guess:$sid:higher", "Higher ⬆️"),
                Button.danger("fun:hl:guess:$sid:lower", "Lower ⬇️")
            )
        }
        return Triple(eb.build(), png, row)
    }

    internal fun renderHigherLowerCard(
        left: CompareCard,
        right: CompareCard,
        revealRight: Boolean,
        streak: Int,
        best: Int
    ): ByteArray {
        val width = 760
        val height = 340
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(15, 19, 32), Color(24, 30, 48))

        // Left & Right cards
        FunCanvasRenderer.drawRoundedCard(g, 20, 48, 338, 272, 18, FunCanvasRenderer.BG_CARD, FunCanvasRenderer.ACCENT_CYAN, 2f)
        FunCanvasRenderer.drawRoundedCard(g, 402, 48, 338, 272, 18, FunCanvasRenderer.BG_CARD, if (revealRight) FunCanvasRenderer.ACCENT_GOLD else FunCanvasRenderer.ACCENT_BLURPLE, 2f)

        // Header bar
        FunCanvasRenderer.drawFittedText(g, left.metricLabel.uppercase(), 24, 32, 340, FunCanvasRenderer.sansBold(15), FunCanvasRenderer.TEXT_MUTED)
        FunCanvasRenderer.drawFittedText(g, "STREAK: $streak   •   BEST: $best", width - 250, 32, 230, FunCanvasRenderer.monoBold(14), FunCanvasRenderer.ACCENT_GOLD)

        // Download images in parallel
        val imgLFuture = FunHttpClient.supplyAsync { try { FunCanvasRenderer.downloadImage(left.imageUrl) } catch (_: Exception) { null } }
        val imgRFuture = FunHttpClient.supplyAsync { try { FunCanvasRenderer.downloadImage(right.imageUrl) } catch (_: Exception) { null } }
        val imgL = imgLFuture.join()
        val imgR = imgRFuture.join()

        drawCompareSide(g, left, imgL, 20, 48, 338, showValue = true)
        drawCompareSide(g, right, imgR, 402, 48, 338, showValue = revealRight)

        // Center VS circle
        FunCanvasRenderer.drawRoundedCard(g, width / 2 - 28, 152, 56, 56, 28, FunCanvasRenderer.ACCENT_BLURPLE, Color.WHITE, 2.5f)
        FunCanvasRenderer.drawCenteredText(g, "VS", width / 2, 180, FunCanvasRenderer.sansBold(22), Color.WHITE)

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun drawCompareSide(
        g: java.awt.Graphics2D,
        card: CompareCard,
        image: java.awt.image.BufferedImage?,
        x: Int,
        y: Int,
        w: Int,
        showValue: Boolean
    ) {
        val centerX = x + w / 2
        if (image != null) {
            val maxW = 260
            val maxH = 128
            val scale = minOf(maxW.toDouble() / image.width, maxH.toDouble() / image.height)
            val dw = (image.width * scale).toInt().coerceAtLeast(1)
            val dh = (image.height * scale).toInt().coerceAtLeast(1)
            val scaled = FunCanvasRenderer.scaleImage(image, dw, dh)
            g.drawImage(scaled, centerX - dw / 2, y + 18 + (maxH - dh) / 2, null)
        }
        FunCanvasRenderer.drawFittedText(g, card.name, centerX, y + 178, w - 28, FunCanvasRenderer.sansBold(21), FunCanvasRenderer.TEXT_PRIMARY, centered = true)
        FunCanvasRenderer.drawFittedText(g, card.subtitle, centerX, y + 200, w - 28, FunCanvasRenderer.sansPlain(13), FunCanvasRenderer.TEXT_MUTED, centered = true)

        val valueText = if (showValue) FunTextUtils.formatNumber(card.metricValue) else "???"
        val badgeColor = if (showValue) Color(34, 197, 94, 42) else Color(88, 101, 242, 45)
        val borderColor = if (showValue) FunCanvasRenderer.ACCENT_GREEN else FunCanvasRenderer.ACCENT_BLURPLE
        FunCanvasRenderer.drawRoundedCard(g, x + 36, y + 216, w - 72, 40, 12, badgeColor, borderColor, 1.5f)
        FunCanvasRenderer.drawCenteredText(
            g,
            valueText,
            centerX,
            y + 236,
            FunCanvasRenderer.monoBold(20),
            if (showValue) FunCanvasRenderer.ACCENT_GOLD else FunCanvasRenderer.TEXT_PRIMARY
        )
    }

    // ==================== /flagguess (FlagCDN + Curated 125 Countries) ====================

    private data class FlagGuessSession(
        val ownerId: Long,
        val mode: String, // "flag" or "capital"
        val difficulty: String, // "easy", "medium", "hard"
        val target: CountryInfo,
        val options: List<CountryInfo>,
        val correctIndex: Int,
        var streak: Int = 0,
        var answered: Boolean = false,
        var advanced: Boolean = false
    )

    private val flagSessions = FunSessionStore<FlagGuessSession>()

    fun handleFlagGuessSlash(event: SlashCommandInteractionEvent) {
        val mode = event.getOption("mode")?.asString ?: "flag"
        val difficulty = event.getOption("difficulty")?.asString ?: "medium"
        val round = createFlagRound(event.user.idLong, mode, difficulty, streak = 0)
        val sid = flagSessions.create(round)
        val (embed, rows) = buildFlagView(sid, round, feedback = null, pickedIndex = -1)
        event.replyEmbeds(embed).addComponents(rows).setAllowedMentions(emptyList()).queue()
    }

    private fun createFlagRound(ownerId: Long, mode: String, difficulty: String, streak: Int): FlagGuessSession {
        val maxTier = when (difficulty) {
            "easy" -> 1
            "hard" -> 3
            else -> 2
        }
        val pool = FunGeoAndGameData.countries.filter { it.tier <= maxTier }
        val chosen = pool.shuffled().take(4)
        val target = chosen.first()
        val shuffledOptions = chosen.shuffled()
        return FlagGuessSession(
            ownerId = ownerId,
            mode = mode,
            difficulty = difficulty,
            target = target,
            options = shuffledOptions,
            correctIndex = shuffledOptions.indexOf(target),
            streak = streak
        )
    }

    private fun buildFlagView(
        sid: String,
        s: FlagGuessSession,
        feedback: String?,
        pickedIndex: Int
    ): Pair<net.dv8tion.jda.api.entities.MessageEmbed, List<ActionRow>> {
        val isCapital = s.mode == "capital"
        val eb = EmbedBuilder()
            .setColor(
                when {
                    !s.answered -> Color(14, 165, 233)
                    pickedIndex == s.correctIndex -> Color(34, 197, 94)
                    else -> Color(239, 68, 68)
                }
            )
            .setImage(s.target.flagUrl)
            .setFooter("Difficulty: ${FunTextUtils.titleCase(s.difficulty)} • Streak: ${s.streak}")

        if (isCapital) {
            eb.setTitle("🏛️ What is the capital of ${s.target.name}?")
        } else {
            eb.setTitle("🚩 Which country does this flag belong to?")
        }

        if (s.answered) {
            eb.setDescription(feedback.orEmpty())
                .addField("Country", s.target.name, true)
                .addField("Capital", s.target.capital, true)
                .addField("Region", s.target.region, true)
                .addField("Population", FunTextUtils.formatCompact(s.target.population), true)
        } else {
            eb.setDescription("Region hint: **${s.target.region}**")
        }

        val buttons = s.options.mapIndexed { idx, c ->
            val label = FunTextUtils.truncate(if (isCapital) c.capital else c.name, 78)
            when {
                !s.answered -> Button.secondary("fun:flag:ans:$sid:$idx", label)
                idx == s.correctIndex -> Button.success("fun:flag:ans:$sid:$idx", label).asDisabled()
                idx == pickedIndex -> Button.danger("fun:flag:ans:$sid:$idx", label).asDisabled()
                else -> Button.secondary("fun:flag:ans:$sid:$idx", label).asDisabled()
            }
        }
        val rows = mutableListOf(ActionRow.of(buttons))
        if (s.answered) {
            rows += ActionRow.of(Button.primary("fun:flag:next:$sid", "Next Round ▶"))
        }
        return eb.build() to rows
    }

    // ==================== Button Router ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        if (parts.size < 4) return
        when (parts[1]) {
            "trivia" -> handleTriviaButton(event, parts)
            "hl" -> handleHigherLowerButton(event, parts)
            "flag" -> handleFlagButton(event, parts)
        }
    }

    private fun handleTriviaButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val session = triviaSessions.get(sid)
        if (session == null) {
            event.reply("This trivia session expired. Run `/trivia` again!").setEphemeral(true).queue()
            return
        }
        if (session.soloOnly && event.user.idLong != session.ownerId) {
            event.reply("This is a Solo Mode trivia game! Start your own with `/trivia`.").setEphemeral(true).queue()
            return
        }
        when (action) {
            "ans" -> {
                val idx = parts.getOrNull(4)?.toIntOrNull() ?: return
                val feedback: String
                synchronized(session) {
                    if (session.answered) {
                        event.reply("Already answered! Click **Next Question**.").setEphemeral(true).queue()
                        return
                    }
                    if (idx !in 0 until session.current.options.size) {
                        event.reply("That answer option is no longer valid.").setEphemeral(true).queue()
                        return
                    }
                    session.answered = true
                    session.playedTotal += 1
                    if (idx == session.current.correctIndex) {
                        session.correctTotal += 1
                        session.streak += 1
                        feedback = "✅ **${event.user.effectiveName}** got it right! Streak: **${session.streak}** 🔥"
                    } else {
                        session.streak = 0
                        val correctAnswer = session.current.options.getOrElse(session.current.correctIndex) { "?" }
                        feedback = "❌ **${event.user.effectiveName}** missed! Correct answer: **$correctAnswer**"
                    }
                }
                val (embed, rows) = buildTriviaView(sid, session, feedback, idx)
                event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
            }
            "next" -> {
                val canLoad = synchronized(session) {
                    if (session.loadingNext) false else {
                        session.loadingNext = true
                        true
                    }
                }
                if (!canLoad) {
                    event.reply("Already loading the next trivia question…").setEphemeral(true).queue()
                    return
                }
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val nextQ = fetchTriviaQuestion(session.categoryId, session.difficulty)
                            synchronized(session) {
                                session.current = nextQ
                                session.answered = false
                                session.loadingNext = false
                            }
                            val (embed, rows) = buildTriviaView(sid, session, feedback = null, pickedIndex = -1)
                            event.hook.editOriginalEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue({}, {
                                synchronized(session) { session.loadingNext = false }
                            })
                        } catch (e: Exception) {
                            synchronized(session) { session.loadingNext = false }
                            event.hook.sendMessage("Couldn't fetch the next question: ${formatError(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {
                    synchronized(session) { session.loadingNext = false }
                })
            }
        }
    }

    private fun handleHigherLowerButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val session = higherLowerSessions.get(sid)
        if (session == null) {
            event.reply("This Higher or Lower game expired. Run `/higherlower` again!").setEphemeral(true).queue()
            return
        }
        if (event.user.idLong != session.ownerId) {
            event.reply("Only the player who started this Higher or Lower game can play it — start yours with `/higherlower`!").setEphemeral(true).queue()
            return
        }
        val rejectMsg = synchronized(session) {
            when {
                session.busy -> "Already loading the next round…"
                action != "restart" && session.gameOver -> "This game is already over! Click **Play Again**."
                else -> {
                    session.busy = true
                    null
                }
            }
        }
        if (rejectMsg != null) {
            event.reply(rejectMsg).setEphemeral(true).queue()
            return
        }
        event.deferEdit().queue({
            FunHttpClient.runAsync {
                try {
                    if (action == "restart") {
                        val used = mutableSetOf<String>()
                        val left = nextCompareCard(session.mode, used)
                        used += left.id
                        val right = nextCompareCard(session.mode, used, currentId = left.id)
                        used += right.id
                        val fresh = HigherLowerSession(session.ownerId, session.mode, left, right, used)
                        val newSid = higherLowerSessions.create(fresh)
                        val (embed, png, row) = buildHigherLowerView(newSid, fresh, revealRight = false, statusLine = null)
                        event.hook.editOriginalEmbeds(embed)
                            .setFiles(FileUpload.fromData(png, "higherlower.png"))
                            .setComponents(row)
                            .setAllowedMentions(emptyList())
                            .queue({}, {
                                synchronized(session) { session.busy = false }
                            })
                        return@runAsync
                    }

                    val guessHigher = parts.getOrNull(4) == "higher"
                    val (curLeft, curRight, usedSnapshot) = synchronized(session) {
                        Triple(session.left, session.right, session.usedIds.toSet())
                    }
                    val correct = if (guessHigher) curRight.metricValue >= curLeft.metricValue else curRight.metricValue <= curLeft.metricValue

                    if (correct) {
                        val nextRight = nextCompareCard(session.mode, usedSnapshot, currentId = curRight.id)
                        synchronized(session) {
                            session.streak += 1
                            session.left = curRight
                            session.right = nextRight
                            session.usedIds += nextRight.id
                        }
                        val status = "✅ Correct! **${curRight.name}** had **${FunTextUtils.formatNumber(curRight.metricValue)}**!"
                        val (embed, png, row) = buildHigherLowerView(sid, session, revealRight = false, statusLine = status)
                        synchronized(session) { session.busy = false }
                        event.hook.editOriginalEmbeds(embed)
                            .setFiles(FileUpload.fromData(png, "higherlower.png"))
                            .setComponents(row)
                            .setAllowedMentions(emptyList())
                            .queue()
                    } else {
                        val finalStreak = synchronized(session) {
                            session.gameOver = true
                            session.streak
                        }
                        val status = "❌ **Game Over!** You finished with a streak of **$finalStreak**."
                        val (embed, png, row) = buildHigherLowerView(sid, session, revealRight = true, statusLine = status)
                        synchronized(session) { session.busy = false }
                        event.hook.editOriginalEmbeds(embed)
                            .setFiles(FileUpload.fromData(png, "higherlower.png"))
                            .setComponents(row)
                            .setAllowedMentions(emptyList())
                            .queue()
                    }
                } catch (e: Exception) {
                    synchronized(session) { session.busy = false }
                    event.hook.sendMessage("Couldn't advance Higher or Lower: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .setEphemeral(true)
                        .queue()
                }
            }
        }, {
            synchronized(session) { session.busy = false }
        })
    }

    private fun handleFlagButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val session = flagSessions.get(sid)
        if (session == null) {
            event.reply("This flag game expired. Run `/flagguess` again!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "ans" -> {
                val idx = parts.getOrNull(4)?.toIntOrNull() ?: return
                val (alreadyAnswered, correct, newStreak) = synchronized(session) {
                    if (session.answered) {
                        Triple(true, false, session.streak)
                    } else {
                        session.answered = true
                        val isCorrect = idx == session.correctIndex
                        if (isCorrect) session.streak += 1 else session.streak = 0
                        Triple(false, isCorrect, session.streak)
                    }
                }
                if (alreadyAnswered) {
                    event.reply("Already answered! Click **Next Round**.").setEphemeral(true).queue()
                    return
                }
                val answerLabel = if (session.mode == "capital") session.target.capital else session.target.name
                val feedback = if (correct) {
                    "✅ **${event.user.effectiveName}** got it! Streak: **$newStreak** 🔥"
                } else {
                    "❌ **${event.user.effectiveName}** missed — it was **$answerLabel**!"
                }
                val (embed, rows) = synchronized(session) { buildFlagView(sid, session, feedback, idx) }
                event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
            }
            "next" -> {
                val (canAdvance, streakSnapshot) = synchronized(session) {
                    if (session.advanced) false to session.streak else {
                        session.advanced = true
                        true to session.streak
                    }
                }
                if (!canAdvance) {
                    event.reply("Next round was already started!").setEphemeral(true).queue()
                    return
                }
                val next = createFlagRound(event.user.idLong, session.mode, session.difficulty, streakSnapshot)
                val newSid = flagSessions.create(next)
                val (embed, rows) = buildFlagView(newSid, next, feedback = null, pickedIndex = -1)
                event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue({}, {
                    synchronized(session) { session.advanced = false }
                })
            }
        }
    }

    private fun formatError(e: Throwable): String =
        FunTextUtils.truncate(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName, 300)
}
