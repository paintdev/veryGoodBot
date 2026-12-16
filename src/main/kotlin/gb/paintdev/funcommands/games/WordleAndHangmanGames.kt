package gb.paintdev.funcommands.games

import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
import gb.paintdev.funcommands.data.FunWordBank
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.utils.FileUpload
import java.awt.BasicStroke
import java.awt.Color
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

internal object WordleAndHangmanGames {
    // ==================== /wordle ====================

    internal enum class TileState(val priority: Int) {
        EMPTY(0),
        ABSENT(1),
        PRESENT(2),
        CORRECT(3)
    }

    internal data class WordleGuess(val word: String, val states: List<TileState>)

    private data class WordleSession(
        val ownerId: Long,
        val target: String,
        val isDaily: Boolean,
        val dateLabel: String,
        val guesses: MutableList<WordleGuess> = mutableListOf(),
        var won: Boolean = false,
        var finished: Boolean = false,
        var restarted: Boolean = false
    )

    private val wordleSessions = FunSessionStore<WordleSession>()

    internal fun evaluateWordleGuess(target: String, guess: String): List<TileState> {
        val t = target.uppercase(Locale.ENGLISH)
        val g = guess.uppercase(Locale.ENGLISH)
        require(t.length == 5 && g.length == 5 && t.all { it in 'A'..'Z' } && g.all { it in 'A'..'Z' }) {
            "Wordle words must be 5 ASCII letters (A-Z)"
        }

        val result = Array(5) { TileState.ABSENT }
        val remaining = IntArray(26)

        // First pass: exact green matches
        for (i in 0 until 5) {
            if (g[i] == t[i]) {
                result[i] = TileState.CORRECT
            } else {
                remaining[t[i] - 'A']++
            }
        }
        // Second pass: yellow misplaced matches respecting exact remaining counts
        for (i in 0 until 5) {
            if (result[i] == TileState.CORRECT) continue
            val idx = g[i] - 'A'
            if (idx in 0..25 && remaining[idx] > 0) {
                result[i] = TileState.PRESENT
                remaining[idx]--
            }
        }
        return result.toList()
    }

    fun handleWordleSlash(event: SlashCommandInteractionEvent) {
        val isDaily = (event.getOption("mode")?.asString ?: "unlimited") == "daily"
        val today = LocalDate.now(ZoneOffset.UTC)
        val target = if (isDaily) FunWordBank.dailyWordleWord(today) else FunWordBank.randomWordleWord()
        val session = WordleSession(
            ownerId = event.user.idLong,
            target = target,
            isDaily = isDaily,
            dateLabel = today.toString()
        )
        val sid = wordleSessions.create(session)
        val (embed, png, row) = buildWordleView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "wordle.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildWordleView(
        sid: String,
        s: WordleSession
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val png = renderWordleBoard(s.guesses.toList(), s.isDaily, s.dateLabel)
        val modeTag = if (s.isDaily) "Daily (${s.dateLabel})" else "Unlimited"
        val eb = EmbedBuilder()
            .setTitle("🟩 Wordle — $modeTag")
            .setImage("attachment://wordle.png")
            .setFooter("Attempt ${s.guesses.size}/6 • Green = exact spot, Yellow = wrong spot, Gray = not in word")

        when {
            s.won -> {
                eb.setColor(FunCanvasRenderer.ACCENT_GREEN)
                    .setDescription("🎉 Solved **${s.target}** in **${s.guesses.size}/6** tries!")
            }
            s.finished -> {
                eb.setColor(FunCanvasRenderer.ACCENT_RED)
                    .setDescription("💀 Out of guesses! The word was **${s.target}**.")
            }
            else -> {
                eb.setColor(Color(88, 101, 242))
                    .setDescription("Click **Enter Guess** to submit a 5-letter English word.")
            }
        }

        val row = if (!s.finished) {
            ActionRow.of(
                Button.primary("fun:wordle:open:$sid", "⌨️ Enter Guess"),
                Button.danger("fun:wordle:giveup:$sid", "Give Up")
            )
        } else {
            ActionRow.of(
                Button.success("fun:wordle:share:$sid", "📋 Share Result Grid"),
                Button.primary("fun:wordle:new:$sid", "New Unlimited Game 🔁")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun renderWordleBoard(guesses: List<WordleGuess>, isDaily: Boolean, dateLabel: String): ByteArray {
        val width = 540
        val height = 560
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(16, 18, 25), Color(22, 25, 36))

        // Header
        val title = if (isDaily) "WORDLE  •  DAILY $dateLabel" else "WORDLE  •  UNLIMITED"
        FunCanvasRenderer.drawCenteredText(g, title, width / 2, 28, FunCanvasRenderer.sansBold(18), FunCanvasRenderer.TEXT_PRIMARY)

        // 6x5 Tile Grid
        val tileSize = 54
        val gap = 8
        val gridW = 5 * tileSize + 4 * gap
        val startX = (width - gridW) / 2
        val startY = 50

        for (row in 0 until 6) {
            val guess = guesses.getOrNull(row)
            for (col in 0 until 5) {
                val tx = startX + col * (tileSize + gap)
                val ty = startY + row * (tileSize + gap)
                val state = guess?.states?.get(col) ?: TileState.EMPTY
                val fill = when (state) {
                    TileState.CORRECT -> Color(83, 141, 78)
                    TileState.PRESENT -> Color(181, 159, 59)
                    TileState.ABSENT -> Color(58, 58, 66)
                    TileState.EMPTY -> Color(25, 28, 38)
                }
                val border = if (state == TileState.EMPTY) Color(66, 70, 86) else fill.brighter()
                FunCanvasRenderer.drawRoundedCard(g, tx, ty, tileSize, tileSize, 10, fill, border, 1.8f)
                if (guess != null) {
                    FunCanvasRenderer.drawCenteredText(
                        g,
                        guess.word[col].toString(),
                        tx + tileSize / 2,
                        ty + tileSize / 2,
                        FunCanvasRenderer.sansBold(28),
                        Color.WHITE
                    )
                }
            }
        }

        // Compute best known state for every A-Z key
        val keyStates = mutableMapOf<Char, TileState>()
        for (guess in guesses) {
            for (i in 0 until 5) {
                val ch = guess.word[i]
                val st = guess.states[i]
                val existing = keyStates[ch] ?: TileState.EMPTY
                if (st.priority > existing.priority) keyStates[ch] = st
            }
        }

        // Render visual QWERTY keyboard below the board
        val rows = listOf("QWERTYUIOP", "ASDFGHJKL", "ZXCVBNM")
        val keyW = 42
        val keyH = 34
        val keyGap = 6
        var ky = startY + 6 * (tileSize + gap) + 14
        for (kbRow in rows) {
            val rowW = kbRow.length * keyW + (kbRow.length - 1) * keyGap
            var kx = (width - rowW) / 2
            for (ch in kbRow) {
                val st = keyStates[ch] ?: TileState.EMPTY
                val bg = when (st) {
                    TileState.CORRECT -> Color(83, 141, 78)
                    TileState.PRESENT -> Color(181, 159, 59)
                    TileState.ABSENT -> Color(40, 42, 50)
                    TileState.EMPTY -> Color(102, 108, 126)
                }
                val fg = if (st == TileState.ABSENT) Color(120, 124, 140) else Color.WHITE
                FunCanvasRenderer.drawRoundedCard(g, kx, ky, keyW, keyH, 7, bg)
                FunCanvasRenderer.drawCenteredText(g, ch.toString(), kx + keyW / 2, ky + keyH / 2, FunCanvasRenderer.sansBold(15), fg)
                kx += keyW + keyGap
            }
            ky += keyH + keyGap
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    internal fun buildWordleShareGrid(guesses: List<WordleGuess>, won: Boolean, isDaily: Boolean, dateLabel: String): String {
        val header = if (isDaily) "Wordle Daily ($dateLabel)" else "Wordle Unlimited"
        val score = if (won) "${guesses.size}/6" else "X/6"
        val rows = guesses.joinToString("\n") { guess ->
            guess.states.joinToString("") { st ->
                when (st) {
                    TileState.CORRECT -> "🟩"
                    TileState.PRESENT -> "🟨"
                    else -> "⬛"
                }
            }
        }
        return "**$header — $score**\n$rows"
    }

    // ==================== /hangman ====================

    internal data class HangmanSession(
        val ownerId: Long,
        val category: String,
        val secretPhrase: String,
        val guessedLetters: MutableSet<Char> = linkedSetOf(),
        val wrongLetters: MutableList<Char> = mutableListOf(),
        var hintsUsed: Int = 0,
        var lastEvent: String = "Game started! Guess a letter or try to solve the phrase.",
        var finished: Boolean = false,
        var won: Boolean = false,
        var restarted: Boolean = false
    ) {
        val maxWrong: Int = 6
        fun isFullyRevealed(): Boolean =
            secretPhrase.all { !it.isLetter() || it in guessedLetters }
    }

    private val hangmanSessions = FunSessionStore<HangmanSession>()

    fun handleHangmanSlash(event: SlashCommandInteractionEvent) {
        val rawCat = event.getOption("category")?.asString ?: "random"
        val session = createHangmanSession(event.user.idLong, rawCat)
        val sid = hangmanSessions.create(session)
        val (embed, png, row) = buildHangmanView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "hangman.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun createHangmanSession(ownerId: Long, requestedCategory: String): HangmanSession {
        val catKey = if (requestedCategory == "random" || requestedCategory !in FunWordBank.hangmanCategories) {
            FunWordBank.hangmanCategories.keys.random()
        } else requestedCategory
        val words = FunWordBank.hangmanCategories.getValue(catKey)
        val word = words[ThreadLocalRandom.current().nextInt(words.size)].uppercase(Locale.ENGLISH)
        return HangmanSession(ownerId, catKey, word)
    }

    private fun buildHangmanView(
        sid: String,
        s: HangmanSession
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val png = renderHangmanCard(s)
        val masked = s.secretPhrase.map { ch ->
            when {
                !ch.isLetter() -> "  "
                s.finished || ch in s.guessedLetters -> "**$ch**"
                else -> "▬"
            }
        }.joinToString(" ")

        val eb = EmbedBuilder()
            .setColor(
                when {
                    s.won -> FunCanvasRenderer.ACCENT_GREEN
                    s.finished -> FunCanvasRenderer.ACCENT_RED
                    else -> Color(99, 102, 241)
                }
            )
            .setAuthor("Hangman • Category: ${FunTextUtils.titleCase(s.category)}")
            .setTitle(if (s.won) "🎉 You Solved It!" else if (s.finished) "💀 Game Over!" else "Guess the Hidden Phrase")
            .setDescription("$masked\n\n${s.lastEvent}")
            .addField("Wrong Guesses (${s.wrongLetters.size}/${s.maxWrong})", s.wrongLetters.joinToString(" ") { "`$it`" }.ifBlank { "*None yet*" }, true)
            .setImage("attachment://hangman.png")
            .setFooter("Anyone in chat can help guess! • Click Guess Letter or Solve")

        val row = if (!s.finished) {
            ActionRow.of(
                Button.primary("fun:hangman:letter:$sid", "🔤 Guess Letter"),
                Button.success("fun:hangman:solve:$sid", "💡 Solve Phrase"),
                Button.secondary("fun:hangman:hint:$sid", "Hint (${2 - s.hintsUsed} left)").withDisabled(s.hintsUsed >= 2),
                Button.danger("fun:hangman:quit:$sid", "Give Up")
            )
        } else {
            ActionRow.of(
                Button.primary("fun:hangman:new:$sid", "Play Again 🔁")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun renderHangmanCard(s: HangmanSession): ByteArray {
        val width = 680
        val height = 310
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(16, 19, 30), Color(25, 30, 46))

        // Left gallows panel
        FunCanvasRenderer.drawRoundedCard(g, 20, 20, 220, 270, 16, FunCanvasRenderer.BG_CARD, FunCanvasRenderer.BORDER_SUBTLE, 1.5f)
        g.color = Color(148, 163, 184)
        g.stroke = BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        // Base, upright, top beam, rope
        g.drawLine(48, 260, 150, 260)
        g.drawLine(82, 260, 82, 54)
        g.drawLine(82, 54, 168, 54)
        g.drawLine(82, 84, 112, 54)
        g.stroke = BasicStroke(3f)
        g.drawLine(168, 54, 168, 86)

        val mistakes = s.wrongLetters.size
        val figureColor = when {
            s.won -> FunCanvasRenderer.ACCENT_GREEN
            s.finished -> FunCanvasRenderer.ACCENT_RED
            else -> FunCanvasRenderer.TEXT_PRIMARY
        }
        g.color = figureColor
        g.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        if (mistakes >= 1) g.drawOval(148, 86, 40, 40) // Head
        if (mistakes >= 2) g.drawLine(168, 126, 168, 192) // Torso
        if (mistakes >= 3) g.drawLine(168, 142, 138, 170) // Left arm
        if (mistakes >= 4) g.drawLine(168, 142, 198, 170) // Right arm
        if (mistakes >= 5) g.drawLine(168, 192, 142, 232) // Left leg
        if (mistakes >= 6) {
            g.drawLine(168, 192, 194, 232) // Right leg
            // X eyes on game over
            g.stroke = BasicStroke(2.2f)
            g.drawLine(158, 100, 164, 106); g.drawLine(164, 100, 158, 106)
            g.drawLine(172, 100, 178, 106); g.drawLine(178, 100, 172, 106)
        }

        // Right word & alphabet panel
        FunCanvasRenderer.drawRoundedCard(g, 258, 20, 402, 270, 16, FunCanvasRenderer.BG_CARD, FunCanvasRenderer.BORDER_SUBTLE, 1.5f)
        FunCanvasRenderer.drawFittedText(
            g,
            "CATEGORY: ${s.category.uppercase(Locale.ENGLISH)}   •   LIVES: ${s.maxWrong - mistakes}/${s.maxWrong}",
            278,
            50,
            362,
            FunCanvasRenderer.sansBold(13),
            FunCanvasRenderer.ACCENT_CYAN
        )

        // Wrap words onto balanced lines so 4- and 5-word phrases are never truncated
        val wrappedLines = mutableListOf<String>()
        for (word in s.secretPhrase.split(' ').filter { it.isNotEmpty() }) {
            if (wrappedLines.isEmpty()) {
                wrappedLines += word
            } else if (wrappedLines.last().length + 1 + word.length <= 13) {
                wrappedLines[wrappedLines.lastIndex] = "${wrappedLines.last()} $word"
            } else {
                wrappedLines += word
            }
        }
        val lineStep = if (wrappedLines.size >= 4) 38 else 44
        var curY = if (wrappedLines.size >= 4) 94 else 108
        for (line in wrappedLines.take(4)) {
            val slotW = (354 / line.length.coerceAtLeast(1)).coerceIn(18, 30)
            val totalW = line.length * slotW
            var sx = 258 + (402 - totalW) / 2
            for (ch in line) {
                val show = s.finished || !ch.isLetter() || ch in s.guessedLetters
                if (show && ch != ' ') {
                    val col = if (s.finished && ch !in s.guessedLetters && !s.won) FunCanvasRenderer.ACCENT_RED else FunCanvasRenderer.TEXT_PRIMARY
                    FunCanvasRenderer.drawCenteredText(g, ch.toString(), sx + slotW / 2, curY - 12, FunCanvasRenderer.monoBold(21), col)
                }
                if (ch.isLetter()) {
                    g.color = FunCanvasRenderer.BORDER_SUBTLE
                    g.fillRoundRect(sx + 3, curY + 2, slotW - 6, 3, 2, 2)
                }
                sx += slotW
            }
            curY += lineStep
        }

        // Wrong letters tray at bottom right
        FunCanvasRenderer.drawFittedText(
            g,
            "WRONG: " + s.wrongLetters.joinToString(" ").ifBlank { "NONE" },
            278,
            268,
            362,
            FunCanvasRenderer.monoBold(15),
            if (s.wrongLetters.isEmpty()) FunCanvasRenderer.TEXT_MUTED else FunCanvasRenderer.ACCENT_RED
        )

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== Component Handlers ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        if (parts.size < 4) return
        when (parts[1]) {
            "wordle" -> handleWordleButton(event, parts[2], parts[3])
            "hangman" -> handleHangmanButton(event, parts[2], parts[3])
        }
    }

    private fun handleWordleButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val session = wordleSessions.get(sid)
        if (session == null) {
            event.reply("This Wordle game expired. Run `/wordle` to start a fresh one!").setEphemeral(true).queue()
            return
        }
        if (action == "share") {
            val grid = synchronized(session) {
                buildWordleShareGrid(session.guesses.toList(), session.won, session.isDaily, session.dateLabel)
            }
            event.reply(grid)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }
        if (action == "new") {
            val rejectMsg = synchronized(session) {
                when {
                    !session.finished -> "This Wordle game is still in progress!"
                    session.restarted -> "A new Wordle game was already started!"
                    else -> {
                        session.restarted = true
                        null
                    }
                }
            }
            if (rejectMsg != null) {
                event.reply(rejectMsg).setEphemeral(true).queue()
                return
            }
            val fresh = WordleSession(
                ownerId = event.user.idLong,
                target = FunWordBank.randomWordleWord(),
                isDaily = false,
                dateLabel = LocalDate.now(ZoneOffset.UTC).toString()
            )
            val newSid = wordleSessions.create(fresh)
            val (embed, png, row) = buildWordleView(newSid, fresh)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "wordle.png"))
                .setComponents(row)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }
        if (event.user.idLong != session.ownerId) {
            event.reply("Only the player who started this Wordle can enter guesses — start yours with `/wordle`!").setEphemeral(true).queue()
            return
        }
        if (action == "giveup") {
            val alreadyFinished = synchronized(session) {
                if (session.finished) true else {
                    session.finished = true
                    false
                }
            }
            if (alreadyFinished) {
                event.reply("This Wordle is already finished!").setEphemeral(true).queue()
                return
            }
            val (embed, png, row) = buildWordleView(sid, session)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "wordle.png"))
                .setComponents(row)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }
        if (action == "open") {
            val (finished, attemptNum) = synchronized(session) { session.finished to (session.guesses.size + 1) }
            if (finished) {
                event.reply("This Wordle is already finished!").setEphemeral(true).queue()
                return
            }
            val modal = Modal.create("fun:wordle:guess:$sid", "Wordle Guess (Attempt $attemptNum/6)")
                .addComponents(
                    Label.of(
                        "5-letter English word",
                        TextInput.create("word", TextInputStyle.SHORT)
                            .setPlaceholder("e.g. CRANE")
                            .setMinLength(5)
                            .setMaxLength(5)
                            .setRequired(true)
                            .build()
                    )
                )
                .build()
            event.replyModal(modal).queue()
        }
    }

    private fun handleHangmanButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val session = hangmanSessions.get(sid)
        if (session == null) {
            event.reply("This Hangman game expired. Run `/hangman` to start a new one!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "new" -> {
                val rejectMsg = synchronized(session) {
                    when {
                        !session.finished -> "This Hangman game is still in progress!"
                        session.restarted -> "A new Hangman game was already started!"
                        else -> {
                            session.restarted = true
                            null
                        }
                    }
                }
                if (rejectMsg != null) {
                    event.reply(rejectMsg).setEphemeral(true).queue()
                    return
                }
                val fresh = createHangmanSession(event.user.idLong, session.category)
                val newSid = hangmanSessions.create(fresh)
                val (embed, png, row) = buildHangmanView(newSid, fresh)
                event.editMessageEmbeds(embed)
                    .setFiles(FileUpload.fromData(png, "hangman.png"))
                    .setComponents(row)
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "quit" -> {
                val alreadyFinished = synchronized(session) {
                    if (session.finished) true else {
                        session.finished = true
                        session.lastEvent = "🏳️ **${event.user.effectiveName}** revealed the phrase: **${session.secretPhrase}**"
                        false
                    }
                }
                if (alreadyFinished) {
                    event.reply("This Hangman game has already ended!").setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildHangmanView(sid, session)
                event.editMessageEmbeds(embed)
                    .setFiles(FileUpload.fromData(png, "hangman.png"))
                    .setComponents(row)
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "hint" -> {
                val rejectMsg = synchronized(session) {
                    when {
                        session.finished -> "This Hangman game has already ended!"
                        session.hintsUsed >= 2 -> "No hints left!"
                        else -> {
                            val unrevealed = session.secretPhrase.filter { it.isLetter() && it !in session.guessedLetters }.toSet()
                            if (unrevealed.isEmpty()) {
                                "All letters are already revealed!"
                            } else {
                                val revealed = unrevealed.random()
                                session.hintsUsed += 1
                                session.guessedLetters += revealed
                                session.lastEvent = "💡 Hint revealed the letter **$revealed**!"
                                if (session.isFullyRevealed()) {
                                    session.won = true
                                    session.finished = true
                                    session.lastEvent = "🎉 Phrase solved via hint: **${session.secretPhrase}**!"
                                }
                                null
                            }
                        }
                    }
                }
                if (rejectMsg != null) {
                    event.reply(rejectMsg).setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildHangmanView(sid, session)
                event.editMessageEmbeds(embed)
                    .setFiles(FileUpload.fromData(png, "hangman.png"))
                    .setComponents(row)
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "letter" -> {
                if (synchronized(session) { session.finished }) {
                    event.reply("This Hangman game has already ended!").setEphemeral(true).queue()
                    return
                }
                val modal = Modal.create("fun:hangman:letter:$sid", "Guess a Letter")
                    .addComponents(
                        Label.of(
                            "Single letter (A–Z)",
                            TextInput.create("letter", TextInputStyle.SHORT)
                                .setPlaceholder("e.g. E")
                                .setMinLength(1)
                                .setMaxLength(1)
                                .setRequired(true)
                                .build()
                        )
                    )
                    .build()
                event.replyModal(modal).queue()
            }
            "solve" -> {
                if (synchronized(session) { session.finished }) {
                    event.reply("This Hangman game has already ended!").setEphemeral(true).queue()
                    return
                }
                val modal = Modal.create("fun:hangman:solve:$sid", "Solve the Phrase")
                    .addComponents(
                        Label.of(
                            "Full phrase guess",
                            TextInput.create("phrase", TextInputStyle.SHORT)
                                .setPlaceholder("Type the full answer…")
                                .setMinLength(2)
                                .setMaxLength(60)
                                .setRequired(true)
                                .build()
                        )
                    )
                    .build()
                event.replyModal(modal).queue()
            }
        }
    }

    fun handleModal(event: ModalInteractionEvent, parts: List<String>) {
        if (parts.size < 4) return
        when (parts[1]) {
            "wordle" -> handleWordleModal(event, parts[3])
            "hangman" -> handleHangmanModal(event, parts[2], parts[3])
        }
    }

    private fun handleWordleModal(event: ModalInteractionEvent, sid: String) {
        val session = wordleSessions.get(sid)
        if (session == null) {
            event.reply("This Wordle game is no longer active.").setEphemeral(true).queue()
            return
        }
        if (event.user.idLong != session.ownerId) {
            event.reply("Only the player who started this Wordle can enter guesses!").setEphemeral(true).queue()
            return
        }
        val raw = event.getValue("word")?.asString?.trim()?.uppercase(Locale.ENGLISH).orEmpty()
        if (raw.length != 5 || !raw.all { it in 'A'..'Z' }) {
            event.reply("Enter exactly **5 letters** (`A–Z`).").setEphemeral(true).queue()
            return
        }
        // Accept any word in our ~3500-word bank OR reasonable English words with at least one vowel/Y
        val hasVowel = raw.any { it in "AEIOUY" }
        val notSpam = raw.toSet().size >= 2
        if (raw !in FunWordBank.extraValidWordleGuesses && (!hasVowel || !notSpam)) {
            event.reply("`$raw` doesn't look like a valid 5-letter English word. Try another guess!").setEphemeral(true).queue()
            return
        }

        val alreadyFinished = synchronized(session) {
            if (session.finished) true else {
                val states = evaluateWordleGuess(session.target, raw)
                session.guesses += WordleGuess(raw, states)
                if (raw == session.target) {
                    session.won = true
                    session.finished = true
                } else if (session.guesses.size >= 6) {
                    session.finished = true
                }
                false
            }
        }
        if (alreadyFinished) {
            event.reply("This Wordle game is already finished.").setEphemeral(true).queue()
            return
        }

        val (embed, png, row) = buildWordleView(sid, session)
        event.editMessageEmbeds(embed)
            .setFiles(FileUpload.fromData(png, "wordle.png"))
            .setComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun handleHangmanModal(event: ModalInteractionEvent, action: String, sid: String) {
        val session = hangmanSessions.get(sid)
        if (session == null) {
            event.reply("This Hangman game is no longer active.").setEphemeral(true).queue()
            return
        }
        if (action == "letter") {
            val raw = event.getValue("letter")?.asString?.trim()?.uppercase(Locale.ENGLISH).orEmpty()
            val ch = raw.firstOrNull()
            if (ch == null || ch !in 'A'..'Z') {
                event.reply("Enter a single letter from `A` to `Z`.").setEphemeral(true).queue()
                return
            }
            val rejectMsg = synchronized(session) {
                when {
                    session.finished -> "This Hangman game is already finished."
                    ch in session.guessedLetters || ch in session.wrongLetters -> "The letter **$ch** was already guessed!"
                    else -> {
                        if (ch in session.secretPhrase) {
                            session.guessedLetters += ch
                            val count = session.secretPhrase.count { it == ch }
                            session.lastEvent = "✅ **${event.user.effectiveName}** guessed **$ch** — found **$count**!"
                            if (session.isFullyRevealed()) {
                                session.won = true
                                session.finished = true
                                session.lastEvent = "🎉 **${event.user.effectiveName}** completed **${session.secretPhrase}**!"
                            }
                        } else {
                            session.wrongLetters += ch
                            session.lastEvent = "❌ **${event.user.effectiveName}** guessed **$ch** — not in the phrase!"
                            if (session.wrongLetters.size >= session.maxWrong) {
                                session.finished = true
                                session.lastEvent = "💀 Out of lives! The phrase was **${session.secretPhrase}**."
                            }
                        }
                        null
                    }
                }
            }
            if (rejectMsg != null) {
                event.reply(rejectMsg).setEphemeral(true).queue()
                return
            }
        } else if (action == "solve") {
            val guess = event.getValue("phrase")?.asString?.trim()?.uppercase(Locale.ENGLISH)
                ?.replace(Regex("\\s+"), " ").orEmpty()
            if (guess.isBlank()) {
                event.reply("Enter a phrase to guess!").setEphemeral(true).queue()
                return
            }
            val safeGuess = FunTextUtils.sanitizeMentions(guess.replace("`", "'"))
            val alreadyFinished = synchronized(session) {
                if (session.finished) true else {
                    if (guess == session.secretPhrase) {
                        session.secretPhrase.filter(Char::isLetter).forEach { session.guessedLetters += it }
                        session.won = true
                        session.finished = true
                        session.lastEvent = "🎉 **${event.user.effectiveName}** solved it outright: **${session.secretPhrase}**!"
                    } else {
                        session.wrongLetters += '!'
                        session.lastEvent = "❌ **${event.user.effectiveName}** guessed `$safeGuess` — wrong!"
                        if (session.wrongLetters.size >= session.maxWrong) {
                            session.finished = true
                            session.lastEvent = "💀 Out of lives! The phrase was **${session.secretPhrase}**."
                        }
                    }
                    false
                }
            }
            if (alreadyFinished) {
                event.reply("This Hangman game is already finished.").setEphemeral(true).queue()
                return
            }
        } else {
            return
        }

        val (embed, png, row) = buildHangmanView(sid, session)
        event.editMessageEmbeds(embed)
            .setFiles(FileUpload.fromData(png, "hangman.png"))
            .setComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }
}
