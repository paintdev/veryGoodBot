package gb.paintdev.funcommands.games

import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
import gb.paintdev.funcommands.data.FunWordBank
import gb.paintdev.funcommands.data.WavelengthSpectrum
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.components.label.Label
import net.dv8tion.jda.api.components.selections.SelectOption
import net.dv8tion.jda.api.components.selections.StringSelectMenu
import net.dv8tion.jda.api.components.textinput.TextInput
import net.dv8tion.jda.api.components.textinput.TextInputStyle
import net.dv8tion.jda.api.events.interaction.ModalInteractionEvent
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.StringSelectInteractionEvent
import net.dv8tion.jda.api.modals.Modal
import net.dv8tion.jda.api.utils.FileUpload
import java.awt.BasicStroke
import java.awt.Color
import java.awt.geom.Arc2D
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ThreadLocalRandom
import java.util.concurrent.TimeUnit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

internal object PartyAndDuelGames {
    private val scheduler = Executors.newScheduledThreadPool(2) { r ->
        Thread(r, "fun-games-scheduler").apply { isDaemon = true }
    }

    // ==================== /wavelength (Party Mind-Reader Game + Rendered Dial PNG) ====================

    internal data class WavelengthGuess(val userId: Long, val userName: String, val value: Int)

    private data class WavelengthSession(
        var psychicId: Long,
        var psychicName: String,
        var spectrum: WavelengthSpectrum,
        var target: Int, // 8..92
        var clue: String? = null,
        val guesses: MutableMap<Long, WavelengthGuess> = linkedMapOf(),
        val totalScores: MutableMap<Long, Pair<String, Int>> = linkedMapOf(),
        var revealed: Boolean = false,
        var round: Int = 1
    )

    private val wavelengthSessions = FunSessionStore<WavelengthSession>()

    internal fun wavelengthPoints(target: Int, guess: Int): Int {
        val diff = abs(target - guess)
        return when {
            diff <= 5 -> 4
            diff <= 13 -> 3
            diff <= 22 -> 2
            else -> 0
        }
    }

    fun handleWavelengthSlash(event: SlashCommandInteractionEvent) {
        val spectrum = FunWordBank.randomSpectrum()
        val target = ThreadLocalRandom.current().nextInt(8, 93)
        val session = WavelengthSession(
            psychicId = event.user.idLong,
            psychicName = event.user.effectiveName,
            spectrum = spectrum,
            target = target
        )
        val sid = wavelengthSessions.create(session)
        val (embed, png, rows) = buildWavelengthView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "wavelength.png"))
            .addComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildWavelengthView(
        sid: String,
        s: WavelengthSession
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, List<ActionRow>> = synchronized(s) {
        val png = renderWavelengthDial(
            spectrum = s.spectrum,
            target = s.target,
            showTarget = s.revealed,
            guesses = if (s.revealed) s.guesses.values.toList() else emptyList(),
            clue = s.clue
        )

        val eb = EmbedBuilder()
            .setColor(if (s.revealed) FunCanvasRenderer.ACCENT_GREEN else Color(168, 85, 247))
            .setAuthor(FunTextUtils.truncate("Wavelength • Round ${s.round} • Psychic: ${s.psychicName}", 250))
            .setTitle(FunTextUtils.truncate("${s.spectrum.left}  ◄─────►  ${s.spectrum.right}", 250))
            .setImage("attachment://wavelength.png")

        when {
            s.revealed -> {
                val results = if (s.guesses.isEmpty()) {
                    "No guesses were submitted this round."
                } else {
                    s.guesses.values
                        .sortedBy { abs(it.value - s.target) }
                        .joinToString("\n") { g ->
                            val pts = wavelengthPoints(s.target, g.value)
                            val medal = when (pts) {
                                4 -> "🎯 **+4 BULLSEYE!**"
                                3 -> "🔥 **+3 Close!**"
                                2 -> "👍 **+2 Near**"
                                else -> "💨 +0"
                            }
                            "• **${g.userName}** guessed **${g.value}** (off by ${abs(g.value - s.target)}) → $medal"
                        }
                }
                val board = s.totalScores.values
                    .sortedByDescending { it.second }
                    .take(6)
                    .mapIndexed { idx, (name, pts) -> "${idx + 1}. **$name** — $pts pts" }
                    .joinToString("\n")
                    .ifBlank { "No points scored yet." }

                eb.setDescription(FunTextUtils.truncate("Clue: **\"${s.clue ?: "None"}\"**\nSecret Target: **${s.target} / 100**\n\n$results", 4000))
                    .addField("Session Scoreboard", FunTextUtils.truncate(board, 1000), false)
                    .setFooter("Anyone can click 'Next Round' to become the new Psychic!")
            }
            s.clue == null -> {
                eb.setDescription(
                    "**Step 1:** **${s.psychicName}** clicks **👁️ Peek Target** (only they can see it!).\n" +
                        "**Step 2:** **${s.psychicName}** clicks **💬 Give Clue** to share a 1–3 word clue.\n" +
                        "**Step 3:** Everyone else locks in where on the 0–100 spectrum the clue lands!"
                )
                    .setFooter("0 = ${s.spectrum.left} • 100 = ${s.spectrum.right}")
            }
            else -> {
                val lockedNames = s.guesses.values.joinToString(", ") { "**${it.userName}**" }.ifBlank { "*Waiting for guesses…*" }
                eb.setDescription("Clue from **${s.psychicName}**:\n# \"${s.clue}\"")
                    .addField("Locked In (${s.guesses.size})", FunTextUtils.truncate(lockedNames, 1000), false)
                    .setFooter("Pick a position below (0 = ${s.spectrum.left}, 100 = ${s.spectrum.right}) • Psychic hits Reveal when ready")
            }
        }

        val rows = mutableListOf<ActionRow>()
        if (s.revealed) {
            rows += ActionRow.of(
                Button.primary("fun:wave:next:$sid", "Next Round (Become Psychic) 🔮")
            )
        } else {
            if (s.clue != null) {
                val menu = StringSelectMenu.create("fun:wave:pick:$sid")
                    .setPlaceholder("Lock your guess (0 = ${FunTextUtils.truncate(s.spectrum.left, 20)} … 100 = ${FunTextUtils.truncate(s.spectrum.right, 20)})")
                val stops = listOf(5, 15, 25, 35, 45, 55, 65, 75, 85, 95)
                for (v in stops) {
                    val hint = when {
                        v <= 15 -> "Strongly ${s.spectrum.left}"
                        v <= 35 -> "Leaning ${s.spectrum.left}"
                        v in 45..55 -> "Right in the middle"
                        v <= 75 -> "Leaning ${s.spectrum.right}"
                        else -> "Strongly ${s.spectrum.right}"
                    }
                    menu.addOptions(SelectOption.of("$v / 100 — ${FunTextUtils.truncate(hint, 70)}", v.toString()))
                }
                rows += ActionRow.of(menu.build())
            }
            val btns = mutableListOf<Button>(
                Button.secondary("fun:wave:peek:$sid", "👁️ Peek Target"),
                Button.primary("fun:wave:clue:$sid", if (s.clue == null) "💬 Give Clue" else "✏️ Edit Clue")
            )
            if (s.clue != null) {
                btns += Button.secondary("fun:wave:exact:$sid", "🎯 Exact Number")
                btns += Button.success("fun:wave:reveal:$sid", "🎉 Reveal Dial")
            }
            rows += ActionRow.of(btns)
        }
        Triple(eb.build(), png, rows)
    }

    internal fun renderWavelengthDial(
        spectrum: WavelengthSpectrum,
        target: Int,
        showTarget: Boolean,
        guesses: List<WavelengthGuess>,
        clue: String?
    ): ByteArray {
        val width = 760
        val height = 390
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(15, 18, 32), Color(24, 28, 48))

        val cx = width / 2
        val cy = 315
        val radius = 245

        // Outer metallic dial ring
        g.color = Color(42, 48, 72)
        g.fill(Arc2D.Double((cx - radius - 10).toDouble(), (cy - radius - 10).toDouble(), ((radius + 10) * 2).toDouble(), ((radius + 10) * 2).toDouble(), 0.0, 180.0, Arc2D.PIE))

        // Inner dial face
        g.color = if (showTarget) Color(242, 240, 232) else Color(32, 38, 60)
        g.fill(Arc2D.Double((cx - radius).toDouble(), (cy - radius).toDouble(), (radius * 2).toDouble(), (radius * 2).toDouble(), 0.0, 180.0, Arc2D.PIE))

        fun valueToAngleDeg(v: Int): Double = 180.0 - (v.coerceIn(0, 100) * 1.8)

        if (showTarget) {
            val targetAngle = valueToAngleDeg(target)
            // 2-point zone (±22 -> ±39.6 deg)
            g.color = Color(251, 146, 60)
            g.fill(Arc2D.Double((cx - radius).toDouble(), (cy - radius).toDouble(), (radius * 2).toDouble(), (radius * 2).toDouble(), targetAngle - 39.6, 79.2, Arc2D.PIE))
            // 3-point zone (±13 -> ±23.4 deg)
            g.color = Color(56, 189, 248)
            g.fill(Arc2D.Double((cx - radius).toDouble(), (cy - radius).toDouble(), (radius * 2).toDouble(), (radius * 2).toDouble(), targetAngle - 23.4, 46.8, Arc2D.PIE))
            // 4-point bullseye (±5 -> ±9 deg)
            g.color = Color(239, 68, 68)
            g.fill(Arc2D.Double((cx - radius).toDouble(), (cy - radius).toDouble(), (radius * 2).toDouble(), (radius * 2).toDouble(), targetAngle - 9.0, 18.0, Arc2D.PIE))

            // Clip any arc overshoot below baseline
            g.color = Color(22, 26, 44)
            g.fillRect(0, cy, width, height - cy)
        } else {
            FunCanvasRenderer.drawCenteredText(g, if (clue == null) "TARGET HIDDEN" else "\"${FunTextUtils.truncate(clue, 26)}\"", cx, cy - 110, FunCanvasRenderer.sansBold(26), FunCanvasRenderer.TEXT_PRIMARY)
            FunCanvasRenderer.drawCenteredText(g, "0 ◄─────── 50 ───────► 100", cx, cy - 72, FunCanvasRenderer.monoPlain(14), FunCanvasRenderer.TEXT_MUTED)
        }

        // Tick marks every 10 units
        g.stroke = BasicStroke(2f)
        for (v in 0..100 step 10) {
            val rad = Math.toRadians(valueToAngleDeg(v))
            val x1 = cx + (cos(rad) * (radius - 14)).roundToInt()
            val y1 = cy - (sin(rad) * (radius - 14)).roundToInt()
            val x2 = cx + (cos(rad) * radius).roundToInt()
            val y2 = cy - (sin(rad) * radius).roundToInt()
            g.color = if (showTarget) Color(30, 35, 50, 150) else Color(160, 175, 210, 140)
            g.drawLine(x1, y1, x2, y2)
        }

        // Draw player guess needles
        val pinColors = listOf(Color(124, 58, 237), Color(16, 185, 129), Color(236, 72, 153), Color(234, 179, 8), Color(14, 165, 233))
        guesses.forEachIndexed { idx, guess ->
            val rad = Math.toRadians(valueToAngleDeg(guess.value))
            val tipR = radius - 18 - (idx % 3) * 18
            val gx = cx + (cos(rad) * tipR).roundToInt()
            val gy = cy - (sin(rad) * tipR).roundToInt()
            val pinColor = pinColors[idx % pinColors.size]
            g.color = pinColor
            g.stroke = BasicStroke(4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.drawLine(cx, cy, gx, gy)
            g.fillOval(gx - 8, gy - 8, 16, 16)
            g.color = Color.WHITE
            g.stroke = BasicStroke(2f)
            g.drawOval(gx - 8, gy - 8, 16, 16)
        }

        // Center hub
        g.color = Color(24, 28, 46)
        g.fillOval(cx - 26, cy - 26, 52, 52)
        g.color = FunCanvasRenderer.ACCENT_GOLD
        g.stroke = BasicStroke(3f)
        g.drawOval(cx - 26, cy - 26, 52, 52)
        if (showTarget) {
            FunCanvasRenderer.drawCenteredText(g, target.toString(), cx, cy, FunCanvasRenderer.monoBold(18), FunCanvasRenderer.ACCENT_GOLD)
        }

        // Left & Right Spectrum Labels
        FunCanvasRenderer.drawRoundedCard(g, 20, 326, 330, 48, 12, Color(34, 42, 68), FunCanvasRenderer.ACCENT_CYAN, 1.5f)
        FunCanvasRenderer.drawFittedText(g, "◄  ${spectrum.left}", 185, 355, 300, FunCanvasRenderer.sansBold(18), FunCanvasRenderer.TEXT_PRIMARY, centered = true)

        FunCanvasRenderer.drawRoundedCard(g, width - 350, 326, 330, 48, 12, Color(34, 42, 68), FunCanvasRenderer.ACCENT_ORANGE, 1.5f)
        FunCanvasRenderer.drawFittedText(g, "${spectrum.right}  ►", width - 185, 355, 300, FunCanvasRenderer.sansBold(18), FunCanvasRenderer.TEXT_PRIMARY, centered = true)

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== /duel (Tactical Simultaneous-Choice Arena + Rendered HUD PNG) ====================

    internal enum class DuelMove(val label: String, val emoji: String, val energyCost: Int) {
        STRIKE("Strike", "⚔️", 0),
        HEAVY("Heavy Blow", "💥", 2),
        GUARD("Guard", "🛡️", 0),
        COUNTER("Counter", "⚡", 1),
        FOCUS("Focus", "💚", 1)
    }

    internal data class FighterState(
        val userId: Long?, // null = Bot
        val name: String,
        var hp: Int = 100,
        var energy: Int = 1,
        var chosenMove: DuelMove? = null
    )

    internal data class DuelResolution(
        val summary: String,
        val p1Move: DuelMove,
        val p2Move: DuelMove
    )

    internal fun resolveDuelRound(p1: FighterState, m1: DuelMove, p2: FighterState, m2: DuelMove): DuelResolution {
        val rng = ThreadLocalRandom.current()
        p1.energy = (p1.energy - m1.energyCost).coerceAtLeast(0)
        p2.energy = (p2.energy - m2.energyCost).coerceAtLeast(0)

        var dmgTo1 = 0
        var dmgTo2 = 0
        var heal1 = 0
        var heal2 = 0
        var bonusEnergy1 = 0
        var bonusEnergy2 = 0
        val notes = mutableListOf<String>()

        fun applyOneWay(attackerName: String, atk: DuelMove, def: DuelMove, onDmgToDef: (Int) -> Unit, onDmgToAtk: (Int) -> Unit, onDefBonusE: (Int) -> Unit) {
            when (atk) {
                DuelMove.STRIKE -> when (def) {
                    DuelMove.GUARD -> {
                        onDmgToDef(3); onDmgToAtk(6); onDefBonusE(1)
                        notes += "🛡️ Guard deflected $attackerName's Strike (reflected 6 dmg!)"
                    }
                    DuelMove.COUNTER -> {
                        onDmgToAtk(24)
                        notes += "⚡ Counter punished $attackerName's Strike for 24 dmg!"
                    }
                    else -> {
                        val d = rng.nextInt(16, 21)
                        onDmgToDef(d)
                        notes += "⚔️ $attackerName landed Strike for $d dmg"
                    }
                }
                DuelMove.HEAVY -> when (def) {
                    DuelMove.GUARD -> {
                        val d = rng.nextInt(34, 41)
                        onDmgToDef(d)
                        notes += "💥 $attackerName's Heavy Blow **SHATTERED Guard** for $d dmg!"
                    }
                    DuelMove.COUNTER -> {
                        onDmgToAtk(32)
                        notes += "⚡ **CRITICAL COUNTER** reversed $attackerName's Heavy Blow for 32 dmg!"
                    }
                    else -> {
                        val d = rng.nextInt(30, 36)
                        onDmgToDef(d)
                        notes += "💥 $attackerName smashed Heavy Blow for $d dmg!"
                    }
                }
                DuelMove.GUARD -> {
                    if (def == DuelMove.GUARD || def == DuelMove.FOCUS || def == DuelMove.COUNTER) {
                        onDefBonusE(0) // handled below
                    }
                }
                DuelMove.COUNTER -> {
                    if (def != DuelMove.STRIKE && def != DuelMove.HEAVY) {
                        notes += "💨 $attackerName's Counter whiffed!"
                    }
                }
                DuelMove.FOCUS -> {
                    // Handled separately
                }
            }
        }

        if (m1 == DuelMove.FOCUS) { heal1 += 20; bonusEnergy1 += 1; notes += "💚 ${p1.name} Focused (+20 HP, +1 Energy)" }
        if (m2 == DuelMove.FOCUS) { heal2 += 20; bonusEnergy2 += 1; notes += "💚 ${p2.name} Focused (+20 HP, +1 Energy)" }
        if (m1 == DuelMove.GUARD && m2 != DuelMove.HEAVY) bonusEnergy1 += 1
        if (m2 == DuelMove.GUARD && m1 != DuelMove.HEAVY) bonusEnergy2 += 1

        applyOneWay(p1.name, m1, m2, { dmgTo2 += it }, { dmgTo1 += it }, { bonusEnergy2 += it })
        applyOneWay(p2.name, m2, m1, { dmgTo1 += it }, { dmgTo2 += it }, { bonusEnergy1 += it })

        p1.hp = (p1.hp + heal1 - dmgTo1).coerceIn(0, 100)
        p2.hp = (p2.hp + heal2 - dmgTo2).coerceIn(0, 100)
        p1.energy = (p1.energy + 1 + bonusEnergy1).coerceIn(0, 4)
        p2.energy = (p2.energy + 1 + bonusEnergy2).coerceIn(0, 4)
        p1.chosenMove = null
        p2.chosenMove = null

        return DuelResolution(notes.distinct().joinToString("\n").ifBlank { "Both fighters circled warily." }, m1, m2)
    }

    internal data class DuelSession(
        val p1: FighterState,
        val p2: FighterState,
        var round: Int = 1,
        var lastLog: String = "Both fighters secretly lock in a move! Heavy breaks Guard • Counter punishes Heavy/Strike • Guard blocks Strike.",
        var lastMoves: Pair<DuelMove, DuelMove>? = null,
        var finished: Boolean = false,
        var rematched: Boolean = false
    )

    private val duelSessions = FunSessionStore<DuelSession>()

    fun handleDuelSlash(event: SlashCommandInteractionEvent) {
        val opp = event.getOption("opponent")?.asUser
        if (opp != null && opp.idLong == event.user.idLong) {
            event.reply("Pick another user to duel, or omit `opponent` to fight the Bot!").setEphemeral(true).queue()
            return
        }
        val vsBot = opp == null || opp.isBot
        val session = DuelSession(
            p1 = FighterState(event.user.idLong, event.user.effectiveName),
            p2 = FighterState(if (vsBot) null else opp.idLong, if (vsBot) "Arena Bot" else opp.effectiveName)
        )
        val sid = duelSessions.create(session)
        val (embed, png, rows) = buildDuelView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "duel.png"))
            .addComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun pickBotDuelMove(bot: FighterState, foe: FighterState): DuelMove {
        val rng = ThreadLocalRandom.current()
        val legal = DuelMove.entries.filter { it.energyCost <= bot.energy }
        if (foe.energy >= 2 && bot.energy >= 1 && rng.nextInt(100) < 42) return DuelMove.COUNTER
        if (bot.hp <= 45 && bot.energy >= 1 && rng.nextInt(100) < 40) return DuelMove.FOCUS
        if (bot.energy >= 2 && rng.nextInt(100) < 45) return DuelMove.HEAVY
        return legal[rng.nextInt(legal.size)]
    }

    private fun buildDuelView(
        sid: String,
        s: DuelSession
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, List<ActionRow>> = synchronized(s) {
        val png = renderDuelHud(s)
        val winnerText = when {
            !s.finished -> null
            s.p1.hp <= 0 && s.p2.hp <= 0 -> "🤝 **DOUBLE KNOCKOUT!** Both fighters fell on Round ${s.round - 1}!"
            s.p1.hp > s.p2.hp -> "🏆 **${s.p1.name}** wins the duel!"
            else -> "🏆 **${s.p2.name}** wins the duel!"
        }
        val lockStatus = if (!s.finished && s.p2.userId != null) {
            "\n\nLock status: ${s.p1.name} ${if (s.p1.chosenMove != null) "✅" else "⏳"}  •  ${s.p2.name} ${if (s.p2.chosenMove != null) "✅" else "⏳"}"
        } else ""

        val eb = EmbedBuilder()
            .setColor(if (s.finished) FunCanvasRenderer.ACCENT_GOLD else Color(239, 68, 68))
            .setTitle(FunTextUtils.truncate("⚔️ Tactical Duel — ${s.p1.name} vs ${s.p2.name}", 250))
            .setDescription((winnerText?.let { "$it\n\n" } ?: "") + s.lastLog + lockStatus)
            .addField("Move Guide", "`⚔️ Strike (0E)` • `💥 Heavy (2E, breaks Guard)` • `🛡️ Guard (0E, +1E)` • `⚡ Counter (1E, beats attacks)` • `💚 Focus (1E, +20HP/+1E)`", false)
            .setImage("attachment://duel.png")
            .setFooter(
                if (s.finished) "Match ended after ${(s.round - 1).coerceAtLeast(1)} round(s) • Click Rematch to play again!"
                else "Round ${s.round} • Moves resolve simultaneously once both lock in!"
            )

        val rows = if (s.finished) {
            listOf(ActionRow.of(Button.primary("fun:duel:rematch:$sid", "Rematch ⚔️")))
        } else {
            listOf(
                ActionRow.of(
                    Button.primary("fun:duel:move:$sid:STRIKE", "⚔️ Strike (0E)"),
                    Button.danger("fun:duel:move:$sid:HEAVY", "💥 Heavy (2E)"),
                    Button.secondary("fun:duel:move:$sid:GUARD", "🛡️ Guard (0E)"),
                    Button.primary("fun:duel:move:$sid:COUNTER", "⚡ Counter (1E)"),
                    Button.success("fun:duel:move:$sid:FOCUS", "💚 Focus (1E)")
                )
            )
        }
        Triple(eb.build(), png, rows)
    }

    internal fun renderDuelHud(s: DuelSession): ByteArray {
        val width = 760
        val height = 270
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(18, 16, 28), Color(32, 22, 38))

        FunCanvasRenderer.drawCenteredText(g, if (s.finished) "MATCH COMPLETE" else "ROUND ${s.round}", width / 2, 32, FunCanvasRenderer.sansBold(20), FunCanvasRenderer.ACCENT_GOLD)

        drawDuelFighterCard(g, s.p1, 24, 56, 324, FunCanvasRenderer.ACCENT_CYAN, s.lastMoves?.first)
        drawDuelFighterCard(g, s.p2, 412, 56, 324, FunCanvasRenderer.ACCENT_RED, s.lastMoves?.second)

        FunCanvasRenderer.drawRoundedCard(g, width / 2 - 26, 128, 52, 52, 26, Color(239, 68, 68), Color.WHITE, 2f)
        FunCanvasRenderer.drawCenteredText(g, "VS", width / 2, 154, FunCanvasRenderer.sansBold(20), Color.WHITE)

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun drawDuelFighterCard(
        g: java.awt.Graphics2D,
        f: FighterState,
        x: Int,
        y: Int,
        w: Int,
        accent: Color,
        lastMove: DuelMove?
    ) {
        FunCanvasRenderer.drawRoundedCard(g, x, y, w, 190, 16, FunCanvasRenderer.BG_CARD, accent, 2f)
        FunCanvasRenderer.drawFittedText(g, f.name, x + 18, y + 36, w - 36, FunCanvasRenderer.sansBold(22), FunCanvasRenderer.TEXT_PRIMARY)

        // HP bar
        FunCanvasRenderer.drawFittedText(g, "HP  ${f.hp} / 100", x + 18, y + 70, 180, FunCanvasRenderer.monoBold(14), FunCanvasRenderer.TEXT_MUTED)
        FunCanvasRenderer.drawRoundedCard(g, x + 18, y + 80, w - 36, 22, 10, Color(42, 46, 62))
        val hpW = ((w - 36) * (f.hp / 100.0)).roundToInt()
        if (hpW > 0) {
            val hpCol = when {
                f.hp > 50 -> FunCanvasRenderer.ACCENT_GREEN
                f.hp > 25 -> FunCanvasRenderer.ACCENT_YELLOW
                else -> FunCanvasRenderer.ACCENT_RED
            }
            FunCanvasRenderer.drawRoundedCard(g, x + 18, y + 80, hpW.coerceAtLeast(10), 22, 10, hpCol)
        }

        // Energy pips (4 slots)
        FunCanvasRenderer.drawFittedText(g, "ENERGY  ${f.energy} / 4", x + 18, y + 130, 180, FunCanvasRenderer.monoBold(14), FunCanvasRenderer.ACCENT_CYAN)
        for (i in 0 until 4) {
            val px = x + 18 + i * 72
            val filled = i < f.energy
            FunCanvasRenderer.drawRoundedCard(g, px, y + 140, 62, 14, 7, if (filled) FunCanvasRenderer.ACCENT_CYAN else Color(45, 50, 68))
        }

        if (lastMove != null) {
            FunCanvasRenderer.drawFittedText(g, "Last: ${lastMove.label}", x + 18, y + 178, w - 36, FunCanvasRenderer.sansPlain(13), FunCanvasRenderer.TEXT_MUTED)
        }
    }

    // ==================== /quickdraw (Millisecond Reaction Duel) ====================

    private data class QuickdrawSession(
        val hostId: Long,
        var readyAtNanos: Long = 0L,
        var active: Boolean = false,
        var finished: Boolean = false,
        val falseStarters: MutableSet<Long> = mutableSetOf()
    )

    private val quickdrawSessions = FunSessionStore<QuickdrawSession>(ttlMillis = TimeUnit.MINUTES.toMillis(10))
    private val fastestReactionMs = ConcurrentHashMap<Long, Long>() // userId -> best ms

    fun handleQuickdrawSlash(event: SlashCommandInteractionEvent) {
        val session = QuickdrawSession(event.user.idLong)
        val sid = quickdrawSessions.create(session)
        val waitEmbed = EmbedBuilder()
            .setColor(Color(239, 68, 68))
            .setTitle("🤠 Quickdraw — HOLD STEADY…")
            .setDescription("Hands off the trigger! Wait until the button turns **GREEN**.\nClicking early disqualifies you for false-starting!")
            .build()

        event.replyEmbeds(waitEmbed)
            .addComponents(ActionRow.of(Button.danger("fun:qd:fire:$sid", "🛑 WAIT FOR GREEN…")))
            .setAllowedMentions(emptyList())
            .queue { hook ->
                val delayMs = ThreadLocalRandom.current().nextLong(2200L, 5800L)
                scheduler.schedule({
                    synchronized(session) {
                        if (session.finished) return@schedule
                        session.active = true
                        session.readyAtNanos = System.nanoTime()
                    }
                    val goEmbed = EmbedBuilder()
                        .setColor(FunCanvasRenderer.ACCENT_GREEN)
                        .setTitle("🔫 DRAW!! CLICK NOW!!")
                        .setDescription("First clean shot wins!")
                        .build()
                    hook.editOriginalEmbeds(goEmbed)
                        .setComponents(ActionRow.of(Button.success("fun:qd:fire:$sid", "🔫 DRAW NOW!")))
                        .queue({}, {})
                }, delayMs, TimeUnit.MILLISECONDS)
            }
    }

    // ==================== /bracket (Interactive Server Knockout Tournament + Rendered Tree PNG) ====================

    internal data class BracketSession(
        val hostId: Long,
        val title: String,
        val initialContenders: List<String>, // 4 or 8
        var currentRoundItems: MutableList<String>,
        val nextRoundWinners: MutableList<String> = mutableListOf(),
        val historyRounds: MutableList<List<String>> = mutableListOf(),
        var matchIndex: Int = 0, // pair index within currentRoundItems
        val votes: MutableMap<Long, Int> = linkedMapOf(), // userId -> 0 or 1
        var champion: String? = null
    ) {
        val leftItem: String get() = currentRoundItems[matchIndex * 2]
        val rightItem: String get() = currentRoundItems[matchIndex * 2 + 1]
        val roundLabel: String
            get() = when (currentRoundItems.size) {
                2 -> "🏆 GRAND FINAL"
                4 -> "Semifinal ${matchIndex + 1}/2"
                8 -> "Quarterfinal ${matchIndex + 1}/4"
                else -> "Match ${matchIndex + 1}"
            }

        fun advanceCurrentMatch(): String {
            champion?.let { return it }
            val v0 = votes.values.count { it == 0 }
            val v1 = votes.values.count { it == 1 }
            val winner = when {
                v0 > v1 -> leftItem
                v1 > v0 -> rightItem
                else -> if (ThreadLocalRandom.current().nextBoolean()) leftItem else rightItem
            }
            nextRoundWinners += winner
            votes.clear()
            matchIndex += 1
            if (matchIndex * 2 >= currentRoundItems.size) {
                historyRounds += nextRoundWinners.toList()
                if (nextRoundWinners.size == 1) {
                    champion = nextRoundWinners.first()
                } else {
                    currentRoundItems = nextRoundWinners.toMutableList()
                    nextRoundWinners.clear()
                    matchIndex = 0
                }
            }
            return winner
        }
    }

    private val bracketSessions = FunSessionStore<BracketSession>()

    fun handleBracketSlash(event: SlashCommandInteractionEvent) {
        val presetKey = event.getOption("preset")?.asString
        val customRaw = event.getOption("items")?.asString?.trim()
        val customTitle = event.getOption("title")?.asString?.trim()?.takeIf { it.isNotBlank() }
            ?.let { FunTextUtils.truncate(FunTextUtils.sanitizeMentions(it), 80) }

        val (title, contenders) = if (!customRaw.isNullOrBlank()) {
            val parsed = customRaw.split(',')
                .map { FunTextUtils.truncate(FunTextUtils.sanitizeMentions(it.trim()), 40) }
                .filter { it.isNotBlank() }
                .distinct()
            if (parsed.size != 4 && parsed.size != 8) {
                event.reply("Provide exactly **4** or **8** unique comma-separated items (you gave ${parsed.size}), or choose a `preset`!").setEphemeral(true).queue()
                return
            }
            (customTitle ?: "Server Showdown") to parsed.shuffled()
        } else {
            val key = presetKey ?: FunWordBank.bracketPresets.keys.random()
            val (pTitle, pItems) = FunWordBank.bracketPresets[key] ?: FunWordBank.bracketPresets.values.first()
            (customTitle ?: pTitle) to pItems.shuffled()
        }

        val session = BracketSession(
            hostId = event.user.idLong,
            title = title,
            initialContenders = contenders,
            currentRoundItems = contenders.toMutableList()
        )
        val sid = bracketSessions.create(session)
        val (embed, png, row) = buildBracketView(sid, session, lastWinnerNote = null)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "bracket.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildBracketView(
        sid: String,
        s: BracketSession,
        lastWinnerNote: String?
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val png = renderBracketTree(s)
        val eb = EmbedBuilder()
            .setImage("attachment://bracket.png")

        val row = if (s.champion != null) {
            eb.setColor(FunCanvasRenderer.ACCENT_GOLD)
                .setTitle(FunTextUtils.truncate("🏆 Champion Crowned: ${s.champion}!", 250))
                .setDescription("Tournament: **${s.title}**\n👑 **${s.champion}** defeated the entire bracket!")
                .setFooter("Run /bracket to start another tournament!")
            ActionRow.of(Button.success("fun:bracket:done:$sid", "🏆 ${FunTextUtils.truncate(s.champion!!, 70)}").asDisabled())
        } else {
            val v0 = s.votes.values.count { it == 0 }
            val v1 = s.votes.values.count { it == 1 }
            eb.setColor(Color(99, 102, 241))
                .setAuthor(FunTextUtils.truncate("🏆 ${s.title} • ${s.roundLabel}", 250))
                .setTitle(FunTextUtils.truncate("${s.leftItem}  vs  ${s.rightItem}", 250))
                .setDescription(
                    (lastWinnerNote?.let { "$it\n\n" } ?: "") +
                        "🟦 **${s.leftItem}** — **$v0** vote(s)\n" +
                        "🟧 **${s.rightItem}** — **$v1** vote(s)\n\n" +
                        "Everyone in chat can vote! Host clicks **Next Matchup ▶** when ready."
                )
                .setFooter("Ties are broken randomly on advance • Total votes: ${s.votes.size}")
            ActionRow.of(
                Button.primary("fun:bracket:vote:$sid:0", FunTextUtils.truncate("Vote: ${s.leftItem}", 75)),
                Button.danger("fun:bracket:vote:$sid:1", FunTextUtils.truncate("Vote: ${s.rightItem}", 75)),
                Button.success("fun:bracket:advance:$sid", "Next Matchup ▶")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun renderBracketTree(s: BracketSession): ByteArray {
        val isEight = s.initialContenders.size == 8
        val width = 820
        val height = if (isEight) 440 else 300
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(14, 17, 29), Color(23, 27, 44))

        FunCanvasRenderer.drawCenteredText(g, s.title.uppercase(Locale.ENGLISH), width / 2, 28, FunCanvasRenderer.sansBold(20), FunCanvasRenderer.ACCENT_GOLD)

        fun drawSlot(x: Int, y: Int, w: Int, h: Int, text: String, highlight: Boolean, isChamp: Boolean = false) {
            val fill = when {
                isChamp -> Color(161, 98, 7)
                highlight -> Color(49, 46, 129)
                else -> FunCanvasRenderer.BG_CARD
            }
            val border = when {
                isChamp -> FunCanvasRenderer.ACCENT_GOLD
                highlight -> FunCanvasRenderer.ACCENT_CYAN
                else -> FunCanvasRenderer.BORDER_SUBTLE
            }
            FunCanvasRenderer.drawRoundedCard(g, x, y, w, h, 9, fill, border, if (highlight || isChamp) 2.2f else 1.2f)
            FunCanvasRenderer.drawFittedText(g, text, x + w / 2, y + h / 2 + 5, w - 16, FunCanvasRenderer.sansBold(13), FunCanvasRenderer.TEXT_PRIMARY, centered = true)
        }

        val activePair = if (s.champion == null) setOf(s.leftItem, s.rightItem) else emptySet()

        if (isEight) {
            val qfY = listOf(58, 102, 156, 200, 254, 298, 352, 396)
            val sfY = listOf(80, 178, 276, 374)
            val finY = listOf(129, 325)
            val champY = 227

            val r1Winners = s.historyRounds.getOrNull(0) ?: if (s.currentRoundItems.size == 8) s.nextRoundWinners else emptyList()
            val r2Winners = s.historyRounds.getOrNull(1) ?: if (s.currentRoundItems.size == 4) s.nextRoundWinners else emptyList()

            // Connectors
            g.color = Color(75, 85, 118)
            g.stroke = BasicStroke(2f)
            for (i in 0 until 4) {
                val yA = qfY[i * 2] + 16; val yB = qfY[i * 2 + 1] + 16; val yM = sfY[i] + 16
                g.drawLine(196, yA, 214, yA); g.drawLine(196, yB, 214, yB); g.drawLine(214, yA, 214, yB); g.drawLine(214, yM, 232, yM)
            }
            for (i in 0 until 2) {
                val yA = sfY[i * 2] + 16; val yB = sfY[i * 2 + 1] + 16; val yM = finY[i] + 16
                g.drawLine(402, yA, 420, yA); g.drawLine(402, yB, 420, yB); g.drawLine(420, yA, 420, yB); g.drawLine(420, yM, 438, yM)
            }
            val fyA = finY[0] + 16; val fyB = finY[1] + 16; val cyM = champY + 18
            g.drawLine(608, fyA, 624, fyA); g.drawLine(608, fyB, 624, fyB); g.drawLine(624, fyA, 624, fyB); g.drawLine(624, cyM, 640, cyM)

            // Draw slots
            s.initialContenders.forEachIndexed { idx, name ->
                drawSlot(26, qfY[idx], 170, 32, name, s.currentRoundItems.size == 8 && name in activePair)
            }
            for (i in 0 until 4) {
                val name = r1Winners.getOrNull(i) ?: "TBD"
                drawSlot(232, sfY[i], 170, 32, name, s.currentRoundItems.size == 4 && name in activePair)
            }
            for (i in 0 until 2) {
                val name = r2Winners.getOrNull(i) ?: "TBD"
                drawSlot(438, finY[i], 170, 32, name, s.currentRoundItems.size == 2 && name in activePair)
            }
            drawSlot(640, champY, 158, 36, s.champion?.let { "👑 $it" } ?: "Champion", false, isChamp = s.champion != null)
        } else {
            val sfY = listOf(66, 114, 186, 234)
            val finY = listOf(90, 210)
            val champY = 150
            val r1Winners = s.historyRounds.getOrNull(0) ?: if (s.currentRoundItems.size == 4) s.nextRoundWinners else emptyList()

            g.color = Color(75, 85, 118)
            g.stroke = BasicStroke(2f)
            for (i in 0 until 2) {
                val yA = sfY[i * 2] + 18; val yB = sfY[i * 2 + 1] + 18; val yM = finY[i] + 18
                g.drawLine(250, yA, 276, yA); g.drawLine(250, yB, 276, yB); g.drawLine(276, yA, 276, yB); g.drawLine(276, yM, 302, yM)
            }
            val fyA = finY[0] + 18; val fyB = finY[1] + 18; val cyM = champY + 20
            g.drawLine(512, fyA, 538, fyA); g.drawLine(512, fyB, 538, fyB); g.drawLine(538, fyA, 538, fyB); g.drawLine(538, cyM, 564, cyM)

            s.initialContenders.forEachIndexed { idx, name ->
                drawSlot(40, sfY[idx], 210, 36, name, s.currentRoundItems.size == 4 && name in activePair)
            }
            for (i in 0 until 2) {
                val name = r1Winners.getOrNull(i) ?: "TBD"
                drawSlot(302, finY[i], 210, 36, name, s.currentRoundItems.size == 2 && name in activePair)
            }
            drawSlot(564, champY, 216, 40, s.champion?.let { "👑 $it" } ?: "Champion", false, isChamp = s.champion != null)
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== Interaction Routers ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        if (parts.size < 4) return
        when (parts[1]) {
            "wave" -> handleWavelengthButton(event, parts[2], parts[3])
            "duel" -> handleDuelButton(event, parts)
            "qd" -> handleQuickdrawButton(event, parts[2], parts[3])
            "bracket" -> handleBracketButton(event, parts)
        }
    }

    private fun handleWavelengthButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val s = wavelengthSessions.get(sid)
        if (s == null) {
            event.reply("This Wavelength game expired. Start a fresh one with `/wavelength`!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "peek" -> {
                val snapshot = synchronized(s) {
                    if (event.user.idLong != s.psychicId) null to "Only the Psychic (**${s.psychicName}**) can peek at the secret target!"
                    else Triple(s.spectrum, s.target, s.clue) to null
                }
                val (data, rejectMsg) = snapshot
                if (rejectMsg != null || data == null) {
                    event.reply(rejectMsg ?: "Cannot peek right now.").setEphemeral(true).queue()
                    return
                }
                val (spectrum, target, clue) = data
                val peekPng = renderWavelengthDial(spectrum, target, showTarget = true, guesses = emptyList(), clue = clue)
                val eb = EmbedBuilder()
                    .setColor(FunCanvasRenderer.ACCENT_GOLD)
                    .setTitle("🔮 Secret Target: $target / 100")
                    .setDescription("**0** = ${spectrum.left}  ◄─────►  **100** = ${spectrum.right}\n\nClick **💬 Give Clue** on the main message to give a 1–3 word clue!")
                    .setImage("attachment://secret_dial.png")
                event.replyEmbeds(eb.build())
                    .addFiles(FileUpload.fromData(peekPng, "secret_dial.png"))
                    .setEphemeral(true)
                    .queue()
            }
            "clue" -> {
                val rejectMsg = synchronized(s) {
                    when {
                        s.revealed -> "This Wavelength round is already over."
                        event.user.idLong != s.psychicId -> "Only the Psychic (**${s.psychicName}**) can set the clue!"
                        else -> null
                    }
                }
                if (rejectMsg != null) {
                    event.reply(rejectMsg).setEphemeral(true).queue()
                    return
                }
                val modal = Modal.create("fun:wave:cluemodal:$sid", "Submit Your Wavelength Clue")
                    .addComponents(
                        Label.of(
                            "Clue (1–4 words, no numbers!)",
                            TextInput.create("clue", TextInputStyle.SHORT)
                                .setPlaceholder("e.g. Lukewarm coffee, Pineapple, Darth Vader…")
                                .setMinLength(1)
                                .setMaxLength(60)
                                .setRequired(true)
                                .build()
                        )
                    )
                    .build()
                event.replyModal(modal).queue()
            }
            "exact" -> {
                val (isPsychic, isRevealed, spectrum) = synchronized(s) {
                    Triple(event.user.idLong == s.psychicId, s.revealed, s.spectrum)
                }
                if (isRevealed) {
                    event.reply("This Wavelength round is already over.").setEphemeral(true).queue()
                    return
                }
                if (isPsychic) {
                    event.reply("You're the Psychic — you already know the target!").setEphemeral(true).queue()
                    return
                }
                val placeholder = FunTextUtils.truncate("0 = ${spectrum.left} • 100 = ${spectrum.right}", 100)
                val modal = Modal.create("fun:wave:exactmodal:$sid", "Lock Exact Spectrum Guess")
                    .addComponents(
                        Label.of(
                            "Exact guess (0 to 100)",
                            TextInput.create("value", TextInputStyle.SHORT)
                                .setPlaceholder(placeholder)
                                .setMinLength(1)
                                .setMaxLength(3)
                                .setRequired(true)
                                .build()
                        )
                    )
                    .build()
                event.replyModal(modal).queue()
            }
            "reveal" -> {
                val rejectMsg = synchronized(s) {
                    when {
                        event.user.idLong != s.psychicId -> "Only the Psychic (**${s.psychicName}**) can reveal the dial!"
                        s.revealed -> "This Wavelength round is already revealed!"
                        else -> {
                            s.revealed = true
                            for (g in s.guesses.values) {
                                val pts = wavelengthPoints(s.target, g.value)
                                val prev = s.totalScores[g.userId]?.second ?: 0
                                s.totalScores[g.userId] = g.userName to (prev + pts)
                            }
                            null
                        }
                    }
                }
                if (rejectMsg != null) {
                    event.reply(rejectMsg).setEphemeral(true).queue()
                    return
                }
                val (embed, png, rows) = buildWavelengthView(sid, s)
                event.editMessageEmbeds(embed)
                    .setFiles(FileUpload.fromData(png, "wavelength.png"))
                    .setComponents(rows)
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "next" -> {
                val started = synchronized(s) {
                    if (!s.revealed) false else {
                        s.psychicId = event.user.idLong
                        s.psychicName = event.user.effectiveName
                        s.spectrum = FunWordBank.randomSpectrum()
                        s.target = ThreadLocalRandom.current().nextInt(8, 93)
                        s.clue = null
                        s.guesses.clear()
                        s.revealed = false
                        s.round += 1
                        true
                    }
                }
                if (!started) {
                    event.reply("The next round has already started!").setEphemeral(true).queue()
                    return
                }
                val (embed, png, rows) = buildWavelengthView(sid, s)
                event.editMessageEmbeds(embed)
                    .setFiles(FileUpload.fromData(png, "wavelength.png"))
                    .setComponents(rows)
                    .setAllowedMentions(emptyList())
                    .queue()
            }
        }
    }

    fun handleSelect(event: StringSelectInteractionEvent, parts: List<String>) {
        if (parts.size < 4 || parts[1] != "wave" || parts[2] != "pick") return
        val sid = parts[3]
        val s = wavelengthSessions.get(sid)
        if (s == null) {
            event.reply("This Wavelength round is no longer active.").setEphemeral(true).queue()
            return
        }
        val value = event.values.firstOrNull()?.toIntOrNull()?.coerceIn(0, 100) ?: return
        val rejectMsg = synchronized(s) {
            when {
                s.revealed -> "This Wavelength round is already over."
                event.user.idLong == s.psychicId -> "You're the Psychic — wait for your friends to guess, then hit Reveal!"
                else -> {
                    s.guesses[event.user.idLong] = WavelengthGuess(event.user.idLong, event.user.effectiveName, value)
                    null
                }
            }
        }
        if (rejectMsg != null) {
            event.reply(rejectMsg).setEphemeral(true).queue()
            return
        }
        val (embed, png, rows) = buildWavelengthView(sid, s)
        event.editMessageEmbeds(embed)
            .setFiles(FileUpload.fromData(png, "wavelength.png"))
            .setComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    fun handleModal(event: ModalInteractionEvent, parts: List<String>) {
        if (parts.size < 4 || parts[1] != "wave") return
        val action = parts[2]
        val sid = parts[3]
        val s = wavelengthSessions.get(sid)
        if (s == null) {
            event.reply("This Wavelength round is no longer open.").setEphemeral(true).queue()
            return
        }
        if (action == "cluemodal") {
            val clue = FunTextUtils.sanitizeMentions(event.getValue("clue")?.asString?.trim().orEmpty())
            if (clue.isBlank()) {
                event.reply("Enter a clue!").setEphemeral(true).queue()
                return
            }
            val rejectMsg = synchronized(s) {
                when {
                    s.revealed -> "This Wavelength round is no longer open."
                    event.user.idLong != s.psychicId -> "Only the Psychic (**${s.psychicName}**) can set the clue!"
                    else -> {
                        s.clue = clue
                        null
                    }
                }
            }
            if (rejectMsg != null) {
                event.reply(rejectMsg).setEphemeral(true).queue()
                return
            }
            val (embed, png, rows) = buildWavelengthView(sid, s)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "wavelength.png"))
                .setComponents(rows)
                .setAllowedMentions(emptyList())
                .queue()
        } else if (action == "exactmodal") {
            val raw = event.getValue("value")?.asString?.trim()?.toIntOrNull()
            if (raw == null || raw !in 0..100) {
                event.reply("Enter a whole number between **0** and **100**.").setEphemeral(true).queue()
                return
            }
            val rejectMsg = synchronized(s) {
                when {
                    s.revealed -> "This Wavelength round is no longer open."
                    event.user.idLong == s.psychicId -> "You're the Psychic — wait for your friends to guess!"
                    else -> {
                        s.guesses[event.user.idLong] = WavelengthGuess(event.user.idLong, event.user.effectiveName, raw)
                        null
                    }
                }
            }
            if (rejectMsg != null) {
                event.reply(rejectMsg).setEphemeral(true).queue()
                return
            }
            val (embed, png, rows) = buildWavelengthView(sid, s)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "wavelength.png"))
                .setComponents(rows)
                .setAllowedMentions(emptyList())
                .queue()
        }
    }

    private fun handleDuelButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val s = duelSessions.get(sid)
        if (s == null) {
            event.reply("This duel expired. Start a new one with `/duel`!").setEphemeral(true).queue()
            return
        }
        val uid = event.user.idLong
        if (action == "rematch") {
            if (uid != s.p1.userId && uid != s.p2.userId) {
                event.reply("Only players from this duel can start a rematch — run `/duel` to start yours!").setEphemeral(true).queue()
                return
            }
            val canRematch = synchronized(s) {
                if (!s.finished || s.rematched) false else {
                    s.rematched = true
                    true
                }
            }
            if (!canRematch) {
                event.reply("A rematch was already started!").setEphemeral(true).queue()
                return
            }
            val fresh = DuelSession(
                p1 = FighterState(s.p1.userId, s.p1.name),
                p2 = FighterState(s.p2.userId, s.p2.name)
            )
            val newSid = duelSessions.create(fresh)
            val (embed, png, rows) = buildDuelView(newSid, fresh)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "duel.png"))
                .setComponents(rows)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }
        val moveName = parts.getOrNull(4) ?: return
        val move = DuelMove.entries.find { it.name == moveName } ?: return

        val rejectMsg = synchronized(s) {
            if (s.finished) {
                "This duel has already ended! Click **Rematch** to play again."
            } else {
                val fighter = when (uid) {
                    s.p1.userId -> s.p1
                    s.p2.userId -> s.p2
                    else -> null
                }
                when {
                    fighter == null -> "You're not one of the fighters in this duel!"
                    move.energyCost > fighter.energy ->
                        "Not enough energy! **${move.label}** costs **${move.energyCost}E**, you have **${fighter.energy}E**."
                    else -> {
                        fighter.chosenMove = move
                        if (s.p2.userId == null) {
                            s.p2.chosenMove = pickBotDuelMove(s.p2, s.p1)
                        }
                        val m1 = s.p1.chosenMove
                        val m2 = s.p2.chosenMove
                        if (m1 != null && m2 != null) {
                            val res = resolveDuelRound(s.p1, m1, s.p2, m2)
                            s.lastLog = "**Round ${s.round}:** ${s.p1.name} used ${m1.emoji} **${m1.label}** vs ${s.p2.name}'s ${m2.emoji} **${m2.label}**!\n${res.summary}"
                            s.lastMoves = m1 to m2
                            s.round += 1
                            if (s.p1.hp <= 0 || s.p2.hp <= 0) s.finished = true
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
        val (embed, png, rows) = buildDuelView(sid, s)
        event.editMessageEmbeds(embed)
            .setFiles(FileUpload.fromData(png, "duel.png"))
            .setComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun handleQuickdrawButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val s = quickdrawSessions.get(sid)
        if (s == null) {
            event.reply("This Quickdraw duel expired. Run `/quickdraw` again!").setEphemeral(true).queue()
            return
        }
        if (action != "fire") return
        val nowNanos = System.nanoTime()
        val uid = event.user.idLong
        synchronized(s) {
            if (s.finished) {
                event.reply("Someone already won this Quickdraw!").setEphemeral(true).queue()
                return
            }
            if (!s.active) {
                s.falseStarters += uid
                event.reply("💀 **FALSE START!** You fired before green — you're disqualified for this round!").setEphemeral(true).queue()
                return
            }
            if (uid in s.falseStarters) {
                event.reply("💀 You false-started earlier and can't win this round!").setEphemeral(true).queue()
                return
            }
            s.finished = true
            val reactionMs = ((nowNanos - s.readyAtNanos) / 1_000_000L).coerceAtLeast(1L)
            val best = fastestReactionMs.merge(uid, reactionMs) { old, cur -> minOf(old, cur) } ?: reactionMs
            val rating = when {
                reactionMs < 220 -> "⚡ **INHUMAN REFLEXES!**"
                reactionMs < 350 -> "🔥 **Gunslinger!**"
                reactionMs < 550 -> "👍 **Quick Hands!**"
                else -> "🐢 **Better late than never!**"
            }
            val eb = EmbedBuilder()
                .setColor(FunCanvasRenderer.ACCENT_GOLD)
                .setTitle(FunTextUtils.truncate("🏆 ${event.user.effectiveName} WINS THE QUICKDRAW!", 250))
                .setDescription("$rating\nReaction Time: **${reactionMs} ms**\nPersonal Best: **${best} ms**")
                .setFooter("Run /quickdraw to duel again!")
            val winnerBtn = FunTextUtils.truncate("🏆 ${event.user.effectiveName} (${reactionMs}ms)", 80)
            event.editMessageEmbeds(eb.build())
                .setComponents(ActionRow.of(Button.success("fun:qd:done:$sid", winnerBtn).asDisabled()))
                .setAllowedMentions(emptyList())
                .queue()
        }
    }

    private fun handleBracketButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val s = bracketSessions.get(sid)
        if (s == null) {
            event.reply("This tournament bracket expired. Start a new one with `/bracket`!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "vote" -> {
                val side = parts.getOrNull(4)?.toIntOrNull() ?: return
                if (side != 0 && side != 1) return
                val alreadyFinished = synchronized(s) {
                    if (s.champion != null) true else {
                        s.votes[event.user.idLong] = side
                        false
                    }
                }
                if (alreadyFinished) {
                    event.reply("This tournament bracket has already finished!").setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildBracketView(sid, s, lastWinnerNote = null)
                event.editMessageEmbeds(embed)
                    .setFiles(FileUpload.fromData(png, "bracket.png"))
                    .setComponents(row)
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "advance" -> {
                if (event.user.idLong != s.hostId) {
                    event.reply("Only the tournament host can lock in the matchup and advance the bracket!").setEphemeral(true).queue()
                    return
                }
                val winner = synchronized(s) {
                    if (s.champion != null) null else s.advanceCurrentMatch()
                }
                if (winner == null) {
                    event.reply("This tournament bracket has already crowned a champion!").setEphemeral(true).queue()
                    return
                }
                val note = "✅ **$winner** advanced to the next round!"
                val (embed, png, row) = buildBracketView(sid, s, lastWinnerNote = note)
                event.editMessageEmbeds(embed)
                    .setFiles(FileUpload.fromData(png, "bracket.png"))
                    .setComponents(row)
                    .setAllowedMentions(emptyList())
                    .queue()
            }
        }
    }
}
