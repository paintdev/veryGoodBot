package gb.paintdev.funcommands.games

import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.FileUpload
import java.awt.BasicStroke
import java.awt.Color
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

internal object BoardAndCardGames {
    // ==================== /connect4 (PvP & Alpha-Beta Minimax AI + Rendered PNG) ====================

    internal class Connect4Board {
        val rows = 6
        val cols = 7
        val grid = Array(rows) { IntArray(cols) } // 0 = empty, 1 = Red, 2 = Yellow

        fun canDrop(col: Int): Boolean = col in 0 until cols && grid[0][col] == 0

        fun drop(col: Int, player: Int): Int {
            if (!canDrop(col)) return -1
            for (r in rows - 1 downTo 0) {
                if (grid[r][col] == 0) {
                    grid[r][col] = player
                    return r
                }
            }
            return -1
        }

        fun undo(row: Int, col: Int) {
            grid[row][col] = 0
        }

        fun isFull(): Boolean = (0 until cols).none { grid[0][it] == 0 }

        fun findWinningCells(player: Int): List<Pair<Int, Int>>? {
            val dirs = listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    if (grid[r][c] != player) continue
                    for ((dr, dc) in dirs) {
                        val line = mutableListOf(r to c)
                        for (k in 1..3) {
                            val nr = r + dr * k
                            val nc = c + dc * k
                            if (nr in 0 until rows && nc in 0 until cols && grid[nr][nc] == player) {
                                line += nr to nc
                            } else break
                        }
                        if (line.size == 4) return line
                    }
                }
            }
            return null
        }

        fun bestAiMove(aiPlayer: Int, depth: Int): Int {
            val valid = listOf(3, 2, 4, 1, 5, 0, 6).filter(::canDrop)
            if (valid.isEmpty()) return -1
            if (depth <= 1) {
                // Easy: take immediate win or block immediate loss, else random
                for (c in valid) {
                    val r = drop(c, aiPlayer); val wins = findWinningCells(aiPlayer) != null; undo(r, c)
                    if (wins) return c
                }
                val human = 3 - aiPlayer
                for (c in valid) {
                    val r = drop(c, human); val loses = findWinningCells(human) != null; undo(r, c)
                    if (loses && ThreadLocalRandom.current().nextInt(100) < 65) return c
                }
                return valid[ThreadLocalRandom.current().nextInt(valid.size)]
            }

            var bestCol = valid.first()
            var bestScore = Int.MIN_VALUE
            var alpha = Int.MIN_VALUE
            for (c in valid) {
                val r = drop(c, aiPlayer)
                val score = minimax(depth - 1, alpha, Int.MAX_VALUE, maximizing = false, aiPlayer = aiPlayer)
                undo(r, c)
                if (score > bestScore) {
                    bestScore = score
                    bestCol = c
                    alpha = max(alpha, score)
                }
            }
            return bestCol
        }

        private fun minimax(depth: Int, alphaInit: Int, betaInit: Int, maximizing: Boolean, aiPlayer: Int): Int {
            val human = 3 - aiPlayer
            if (findWinningCells(aiPlayer) != null) return 100_000 + depth * 100
            if (findWinningCells(human) != null) return -100_000 - depth * 100
            if (isFull() || depth == 0) return evaluate(aiPlayer)

            var alpha = alphaInit
            var beta = betaInit
            val ordered = listOf(3, 2, 4, 1, 5, 0, 6).filter(::canDrop)
            return if (maximizing) {
                var value = Int.MIN_VALUE
                for (c in ordered) {
                    val r = drop(c, aiPlayer)
                    value = max(value, minimax(depth - 1, alpha, beta, false, aiPlayer))
                    undo(r, c)
                    alpha = max(alpha, value)
                    if (alpha >= beta) break
                }
                value
            } else {
                var value = Int.MAX_VALUE
                for (c in ordered) {
                    val r = drop(c, human)
                    value = min(value, minimax(depth - 1, alpha, beta, true, aiPlayer))
                    undo(r, c)
                    beta = min(beta, value)
                    if (alpha >= beta) break
                }
                value
            }
        }

        private fun evaluate(ai: Int): Int {
            val opp = 3 - ai
            var score = 0
            // Center column control bonus
            for (r in 0 until rows) {
                if (grid[r][3] == ai) score += 6 else if (grid[r][3] == opp) score -= 5
            }
            val dirs = listOf(0 to 1, 1 to 0, 1 to 1, 1 to -1)
            for (r in 0 until rows) {
                for (c in 0 until cols) {
                    for ((dr, dc) in dirs) {
                        val endR = r + dr * 3
                        val endC = c + dc * 3
                        if (endR !in 0 until rows || endC !in 0 until cols) continue
                        var aiCnt = 0; var oppCnt = 0; var emptyCnt = 0
                        for (k in 0..3) {
                            when (grid[r + dr * k][c + dc * k]) {
                                ai -> aiCnt++
                                opp -> oppCnt++
                                else -> emptyCnt++
                            }
                        }
                        if (aiCnt == 3 && emptyCnt == 1) score += 25
                        else if (aiCnt == 2 && emptyCnt == 2) score += 5
                        if (oppCnt == 3 && emptyCnt == 1) score -= 30
                        else if (oppCnt == 2 && emptyCnt == 2) score -= 4
                    }
                }
            }
            return score
        }
    }

    private data class Connect4Session(
        val board: Connect4Board = Connect4Board(),
        val redId: Long,
        val redName: String,
        var yellowId: Long?, // null = Bot or Open Lobby
        var yellowName: String,
        val vsBot: Boolean,
        val botDepth: Int,
        var currentTurn: Int = 1, // 1 = Red, 2 = Yellow
        var lastMove: Pair<Int, Int>? = null,
        var winningCells: List<Pair<Int, Int>> = emptyList(),
        var winner: Int = 0, // 0 = ongoing, 1 = Red, 2 = Yellow, 3 = Draw
        var rematched: Boolean = false,
        var statusNote: String = "Red goes first!"
    )

    private val connect4Sessions = FunSessionStore<Connect4Session>()

    fun handleConnect4Slash(event: SlashCommandInteractionEvent) {
        val opponent = event.getOption("opponent")?.asUser
        val difficulty = event.getOption("difficulty")?.asString ?: "medium"
        if (opponent != null && opponent.idLong == event.user.idLong) {
            event.reply("You can't challenge yourself — omit `opponent` to play against the Bot!").setEphemeral(true).queue()
            return
        }
        val vsBot = opponent == null || opponent.isBot
        val depth = when (difficulty) {
            "easy" -> 1
            "hard" -> 5
            else -> 3
        }
        val session = Connect4Session(
            redId = event.user.idLong,
            redName = event.user.effectiveName,
            yellowId = if (vsBot) null else opponent.idLong,
            yellowName = if (vsBot) "Bot (${FunTextUtils.titleCase(difficulty)})" else opponent.effectiveName,
            vsBot = vsBot,
            botDepth = depth
        )
        val sid = connect4Sessions.create(session)
        val (embed, png, rows) = buildConnect4View(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "connect4.png"))
            .addComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildConnect4View(
        sid: String,
        s: Connect4Session
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, List<ActionRow>> = synchronized(s) {
        val png = renderConnect4Board(s.board, s.lastMove, s.winningCells)
        val color = when (s.winner) {
            1 -> FunCanvasRenderer.ACCENT_RED
            2 -> FunCanvasRenderer.ACCENT_GOLD
            3 -> Color(148, 163, 184)
            else -> if (s.currentTurn == 1) FunCanvasRenderer.ACCENT_RED else FunCanvasRenderer.ACCENT_GOLD
        }
        val turnDesc = when (s.winner) {
            1 -> "🏆 🔴 **${s.redName}** wins Connect 4!"
            2 -> "🏆 🟡 **${s.yellowName}** wins Connect 4!"
            3 -> "🤝 **It's a draw!** The board is full."
            else -> {
                val active = if (s.currentTurn == 1) "🔴 **${s.redName}**" else "🟡 **${s.yellowName}**"
                "Current turn: $active\n${s.statusNote}"
            }
        }
        val eb = EmbedBuilder()
            .setColor(color)
            .setTitle(FunTextUtils.truncate("🔴 ${s.redName}  vs  🟡 ${s.yellowName}", 250))
            .setDescription(turnDesc)
            .setImage("attachment://connect4.png")
            .setFooter("Drop a disc in columns 1–7")

        val rows = if (s.winner != 0) {
            listOf(ActionRow.of(Button.primary("fun:c4:rematch:$sid", "Rematch 🔁")))
        } else {
            val row1 = (0..3).map { c ->
                Button.secondary("fun:c4:drop:$sid:$c", "${c + 1}").withDisabled(!s.board.canDrop(c))
            }
            val row2 = (4..6).map { c ->
                Button.secondary("fun:c4:drop:$sid:$c", "${c + 1}").withDisabled(!s.board.canDrop(c))
            } + Button.danger("fun:c4:quit:$sid", "Forfeit")
            listOf(ActionRow.of(row1), ActionRow.of(row2))
        }
        Triple(eb.build(), png, rows)
    }

    internal fun renderConnect4Board(
        board: Connect4Board,
        lastMove: Pair<Int, Int>?,
        winningCells: List<Pair<Int, Int>>
    ): ByteArray {
        val cell = 68
        val pad = 22
        val boardW = board.cols * cell + pad * 2
        val boardH = board.rows * cell + pad * 2 + 34
        val (img, g) = FunCanvasRenderer.createCanvas(boardW, boardH)
        FunCanvasRenderer.fillGradientBackground(g, boardW, boardH, Color(14, 18, 30), Color(20, 26, 44))

        // Column numbers header
        for (c in 0 until board.cols) {
            val cx = pad + c * cell + cell / 2
            FunCanvasRenderer.drawCenteredText(g, "${c + 1}", cx, 20, FunCanvasRenderer.sansBold(18), FunCanvasRenderer.TEXT_MUTED)
        }

        // Classic cobalt blue Connect 4 frame
        FunCanvasRenderer.drawRoundedCard(g, pad - 8, 34, board.cols * cell + 16, board.rows * cell + 16, 20, Color(29, 78, 216), Color(59, 130, 246), 2.5f)
        val winSet = winningCells.toSet()

        for (r in 0 until board.rows) {
            for (c in 0 until board.cols) {
                val cx = pad + c * cell + cell / 2
                val cy = 42 + r * cell + cell / 2
                val radius = 25
                val cellVal = board.grid[r][c]
                val fill = when (cellVal) {
                    1 -> Color(239, 68, 68)
                    2 -> Color(250, 204, 21)
                    else -> Color(16, 21, 35)
                }
                g.color = fill
                g.fillOval(cx - radius, cy - radius, radius * 2, radius * 2)

                // Subtle inner rim for physical disc depth
                if (cellVal != 0) {
                    g.color = fill.darker()
                    g.stroke = BasicStroke(3f)
                    g.drawOval(cx - radius + 4, cy - radius + 4, (radius - 4) * 2, (radius - 4) * 2)
                }
                if (lastMove == r to c && winSet.isEmpty()) {
                    g.color = Color.WHITE
                    g.stroke = BasicStroke(2.5f)
                    g.drawOval(cx - radius - 2, cy - radius - 2, (radius + 2) * 2, (radius + 2) * 2)
                }
                if (r to c in winSet) {
                    g.color = FunCanvasRenderer.ACCENT_GREEN
                    g.stroke = BasicStroke(4.5f)
                    g.drawOval(cx - radius - 3, cy - radius - 3, (radius + 3) * 2, (radius + 3) * 2)
                }
            }
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== /2048 (Full Engine + Rendered PNG) ====================

    internal class Game2048State {
        val board = Array(4) { IntArray(4) }
        var score: Int = 0
        var moves: Int = 0
        var reached2048: Boolean = false
        var gameOver: Boolean = false

        init {
            spawnTile()
            spawnTile()
        }

        fun maxTile(): Int = board.maxOf { it.max() }

        fun spawnTile(): Boolean {
            val empties = mutableListOf<Pair<Int, Int>>()
            for (r in 0..3) for (c in 0..3) if (board[r][c] == 0) empties += r to c
            if (empties.isEmpty()) return false
            val (r, c) = empties[ThreadLocalRandom.current().nextInt(empties.size)]
            board[r][c] = if (ThreadLocalRandom.current().nextInt(10) == 0) 4 else 2
            return true
        }

        fun move(direction: String): Boolean {
            if (gameOver) return false
            var moved = false
            fun slideLine(line: IntArray): Pair<IntArray, Int> {
                val nonZero = line.filter { it != 0 }.toMutableList()
                val out = IntArray(4)
                var gained = 0
                var outIdx = 0
                var i = 0
                while (i < nonZero.size) {
                    if (i + 1 < nonZero.size && nonZero[i] == nonZero[i + 1]) {
                        val merged = nonZero[i] * 2
                        out[outIdx++] = merged
                        gained += merged
                        if (merged >= 2048) reached2048 = true
                        i += 2
                    } else {
                        out[outIdx++] = nonZero[i]
                        i += 1
                    }
                }
                return out to gained
            }

            when (direction) {
                "left" -> for (r in 0..3) {
                    val (next, g) = slideLine(board[r])
                    if (!next.contentEquals(board[r])) moved = true
                    board[r] = next; score += g
                }
                "right" -> for (r in 0..3) {
                    val rev = board[r].reversedArray()
                    val (nextRev, g) = slideLine(rev)
                    val next = nextRev.reversedArray()
                    if (!next.contentEquals(board[r])) moved = true
                    board[r] = next; score += g
                }
                "up" -> for (c in 0..3) {
                    val col = IntArray(4) { r -> board[r][c] }
                    val (next, g) = slideLine(col)
                    if (!next.contentEquals(col)) moved = true
                    for (r in 0..3) board[r][c] = next[r]
                    score += g
                }
                "down" -> for (c in 0..3) {
                    val col = IntArray(4) { r -> board[3 - r][c] }
                    val (nextRev, g) = slideLine(col)
                    val next = nextRev.reversedArray()
                    for (r in 0..3) {
                        if (board[r][c] != next[r]) moved = true
                        board[r][c] = next[r]
                    }
                    score += g
                }
            }

            if (moved) {
                moves += 1
                spawnTile()
                if (!canMove()) gameOver = true
            }
            return moved
        }

        fun canMove(): Boolean {
            for (r in 0..3) {
                for (c in 0..3) {
                    if (board[r][c] == 0) return true
                    if (c < 3 && board[r][c] == board[r][c + 1]) return true
                    if (r < 3 && board[r][c] == board[r + 1][c]) return true
                }
            }
            return false
        }
    }

    private data class Session2048(val ownerId: Long, val state: Game2048State, var restarted: Boolean = false)

    private val sessions2048 = FunSessionStore<Session2048>()
    private val best2048ByUser = ConcurrentHashMap<Long, Int>()

    fun handle2048Slash(event: SlashCommandInteractionEvent) {
        val session = Session2048(event.user.idLong, Game2048State())
        val sid = sessions2048.create(session)
        val (embed, png, row) = build2048View(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "2048.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun build2048View(
        sid: String,
        s: Session2048
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val st = s.state
        val best = best2048ByUser.merge(s.ownerId, st.score) { a, b -> max(a, b) } ?: st.score
        val png = render2048Board(st, best)
        val status = when {
            st.gameOver -> "💀 **No moves left!** Final score: **${FunTextUtils.formatNumber(st.score.toLong())}** (Best Tile: **${st.maxTile()}**)"
            st.reached2048 -> "🏆 **You reached 2048!** Keep going for an endless high score!"
            else -> "Merge matching tiles using the arrow buttons below!"
        }
        val eb = EmbedBuilder()
            .setColor(if (st.gameOver) FunCanvasRenderer.ACCENT_RED else if (st.reached2048) FunCanvasRenderer.ACCENT_GOLD else Color(237, 194, 46))
            .setTitle("🔢 2048")
            .setDescription(status)
            .setImage("attachment://2048.png")
            .setFooter("Score: ${st.score} • Best: $best • Moves: ${st.moves}")

        val row = if (st.gameOver) {
            ActionRow.of(Button.primary("fun:2048:new:$sid", "Play Again 🔁"))
        } else {
            ActionRow.of(
                Button.primary("fun:2048:left:$sid", "⬅️"),
                Button.primary("fun:2048:up:$sid", "⬆️"),
                Button.primary("fun:2048:down:$sid", "⬇️"),
                Button.primary("fun:2048:right:$sid", "➡️"),
                Button.danger("fun:2048:quit:$sid", "Quit")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun render2048Board(st: Game2048State, best: Int): ByteArray {
        val width = 460
        val height = 520
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(20, 22, 32), Color(26, 29, 42))

        // Top score bar
        FunCanvasRenderer.drawFittedText(g, "2048", 24, 52, 130, FunCanvasRenderer.sansBold(38), FunCanvasRenderer.ACCENT_GOLD)
        FunCanvasRenderer.drawRoundedCard(g, 210, 14, 110, 50, 10, FunCanvasRenderer.BG_SURFACE)
        FunCanvasRenderer.drawCenteredText(g, "SCORE", 265, 28, FunCanvasRenderer.sansBold(11), FunCanvasRenderer.TEXT_MUTED)
        FunCanvasRenderer.drawCenteredText(g, "${st.score}", 265, 48, FunCanvasRenderer.monoBold(18), FunCanvasRenderer.TEXT_PRIMARY)

        FunCanvasRenderer.drawRoundedCard(g, 330, 14, 106, 50, 10, FunCanvasRenderer.BG_SURFACE)
        FunCanvasRenderer.drawCenteredText(g, "BEST", 383, 28, FunCanvasRenderer.sansBold(11), FunCanvasRenderer.TEXT_MUTED)
        FunCanvasRenderer.drawCenteredText(g, "$best", 383, 48, FunCanvasRenderer.monoBold(18), FunCanvasRenderer.ACCENT_GOLD)

        // Board frame
        val frameX = 24
        val frameY = 82
        val frameSize = 412
        FunCanvasRenderer.drawRoundedCard(g, frameX, frameY, frameSize, frameSize, 16, Color(44, 48, 66))

        val gap = 12
        val tile = (frameSize - gap * 5) / 4
        for (r in 0..3) {
            for (c in 0..3) {
                val v = st.board[r][c]
                val tx = frameX + gap + c * (tile + gap)
                val ty = frameY + gap + r * (tile + gap)
                val bg = tileColor2048(v)
                FunCanvasRenderer.drawRoundedCard(g, tx, ty, tile, tile, 12, bg)
                if (v > 0) {
                    val fg = if (v <= 4) Color(35, 38, 48) else Color.WHITE
                    val fontSize = when {
                        v >= 1024 -> 26
                        v >= 128 -> 32
                        else -> 38
                    }
                    FunCanvasRenderer.drawCenteredText(g, v.toString(), tx + tile / 2, ty + tile / 2, FunCanvasRenderer.sansBold(fontSize), fg)
                }
            }
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun tileColor2048(value: Int): Color = when (value) {
        0 -> Color(58, 63, 84)
        2 -> Color(238, 228, 218)
        4 -> Color(237, 224, 200)
        8 -> Color(242, 177, 121)
        16 -> Color(245, 149, 99)
        32 -> Color(246, 124, 95)
        64 -> Color(246, 94, 59)
        128 -> Color(237, 207, 114)
        256 -> Color(237, 204, 97)
        512 -> Color(237, 200, 80)
        1024 -> Color(237, 197, 63)
        2048 -> Color(237, 194, 46)
        else -> Color(168, 85, 247)
    }

    // ==================== /blackjack (Casino Blackjack + Rendered Playing Cards PNG) ====================

    internal data class PlayingCard(val rank: String, val suit: Char, val baseValue: Int) {
        val isRed: Boolean get() = suit == '♥' || suit == '♦'
    }

    internal fun handValue(cards: List<PlayingCard>): Pair<Int, Boolean> {
        var total = cards.sumOf { it.baseValue }
        var aces = cards.count { it.rank == "A" }
        while (total > 21 && aces > 0) {
            total -= 10
            aces--
        }
        return total to (aces > 0)
    }

    internal data class BlackjackSession(
        val ownerId: Long,
        val ownerName: String,
        val deck: MutableList<PlayingCard>,
        val playerHand: MutableList<PlayingCard>,
        val dealerHand: MutableList<PlayingCard>,
        var bet: Int,
        var doubled: Boolean = false,
        var finished: Boolean = false,
        var restarted: Boolean = false,
        var outcomeText: String = "Choose **Hit**, **Stand**, or **Double Down**."
    )

    private val blackjackSessions = FunSessionStore<BlackjackSession>()
    private val chipBankrolls = ConcurrentHashMap<Long, Int>()

    private fun createShoe(): MutableList<PlayingCard> {
        val ranks = listOf(
            "A" to 11, "2" to 2, "3" to 3, "4" to 4, "5" to 5, "6" to 6, "7" to 7,
            "8" to 8, "9" to 9, "10" to 10, "J" to 10, "Q" to 10, "K" to 10
        )
        val suits = listOf('♠', '♥', '♦', '♣')
        val shoe = mutableListOf<PlayingCard>()
        repeat(4) {
            for (s in suits) for ((r, v) in ranks) shoe += PlayingCard(r, s, v)
        }
        shoe.shuffle()
        return shoe
    }

    fun handleBlackjackSlash(event: SlashCommandInteractionEvent) {
        val uid = event.user.idLong
        val requestedBet = event.getOption("bet")?.asInt
        val session = startBlackjackRound(uid, event.user.effectiveName, requestedBet)
        val sid = blackjackSessions.create(session)
        val (embed, png, row) = buildBlackjackView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "blackjack.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun startBlackjackRound(uid: Long, name: String, requestedBet: Int?): BlackjackSession {
        var actualBet = 10
        chipBankrolls.compute(uid) { _, current ->
            val bank = when {
                current == null -> 1000
                current < 10 -> 500
                else -> current
            }
            val desired = requestedBet ?: min(100, bank)
            actualBet = desired.coerceIn(10, bank)
            bank - actualBet
        }
        val deck = createShoe()
        val pHand = mutableListOf(deck.removeLast(), deck.removeLast())
        val dHand = mutableListOf(deck.removeLast(), deck.removeLast())
        val session = BlackjackSession(uid, name, deck, pHand, dHand, actualBet)

        val pVal = handValue(pHand).first
        val dVal = handValue(dHand).first
        if (pVal == 21 || dVal == 21) {
            session.finished = true
            when {
                pVal == 21 && dVal == 21 -> {
                    chipBankrolls.merge(uid, actualBet, Int::plus)
                    session.outcomeText = "🤝 **Push!** Both hit natural Blackjack. Bet refunded."
                }
                pVal == 21 -> {
                    val payout = actualBet + (actualBet * 3) / 2
                    chipBankrolls.merge(uid, payout, Int::plus)
                    session.outcomeText = "🃏 **BLACKJACK!** You win **+${(actualBet * 3) / 2}** chips (3:2 payout)!"
                }
                else -> {
                    session.outcomeText = "💀 Dealer has natural **Blackjack**! You lose **-$actualBet** chips."
                }
            }
        }
        return session
    }

    private fun resolveDealerAndPayout(s: BlackjackSession) {
        val (pVal, _) = handValue(s.playerHand)
        if (pVal > 21) {
            s.finished = true
            s.outcomeText = "💥 **Bust ($pVal)!** You lose **-${s.bet}** chips."
            return
        }
        while (handValue(s.dealerHand).first < 17) {
            s.dealerHand += s.deck.removeLast()
        }
        val (dVal, _) = handValue(s.dealerHand)
        s.finished = true
        when {
            dVal > 21 -> {
                chipBankrolls.merge(s.ownerId, s.bet * 2, Int::plus)
                s.outcomeText = "🎉 Dealer busts with **$dVal**! You win **+${s.bet}** chips!"
            }
            pVal > dVal -> {
                chipBankrolls.merge(s.ownerId, s.bet * 2, Int::plus)
                s.outcomeText = "🏆 **$pVal beats $dVal!** You win **+${s.bet}** chips!"
            }
            pVal < dVal -> {
                s.outcomeText = "❌ Dealer wins **$dVal to $pVal**. You lose **-${s.bet}** chips."
            }
            else -> {
                chipBankrolls.merge(s.ownerId, s.bet, Int::plus)
                s.outcomeText = "🤝 **Push at $pVal!** Your **${s.bet}** chip bet is returned."
            }
        }
    }

    private fun buildBlackjackView(
        sid: String,
        s: BlackjackSession
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val bank = chipBankrolls[s.ownerId] ?: 0
        val png = renderBlackjackTable(s, bank)
        val (pVal, pSoft) = handValue(s.playerHand)
        val dealerLabel = if (s.finished) {
            "${handValue(s.dealerHand).first}"
        } else {
            "${s.dealerHand.first().baseValue} + ?"
        }

        val eb = EmbedBuilder()
            .setColor(if (!s.finished) Color(16, 120, 74) else if (s.outcomeText.contains("You win") || s.outcomeText.contains("BLACKJACK")) FunCanvasRenderer.ACCENT_GREEN else if (s.outcomeText.contains("Push")) FunCanvasRenderer.ACCENT_YELLOW else FunCanvasRenderer.ACCENT_RED)
            .setTitle(FunTextUtils.truncate("🃏 Blackjack — ${s.ownerName}", 250))
            .setDescription(s.outcomeText)
            .addField("Your Hand", "**$pVal**${if (pSoft && !s.finished) " *(soft)*" else ""}", true)
            .addField("Dealer", "**$dealerLabel**", true)
            .addField("Bet / Chips", "Bet **${s.bet}** • Stack **${FunTextUtils.formatNumber(bank.toLong())}**", true)
            .setImage("attachment://blackjack.png")
            .setFooter("Virtual session chips • Dealer stands on all 17s")

        val canDouble = !s.finished && s.playerHand.size == 2 && bank >= s.bet
        val row = if (!s.finished) {
            ActionRow.of(
                Button.primary("fun:bj:hit:$sid", "Hit 🃏"),
                Button.secondary("fun:bj:stand:$sid", "Stand ✋"),
                Button.success("fun:bj:double:$sid", "Double Down (2x)").withDisabled(!canDouble)
            )
        } else {
            ActionRow.of(
                Button.primary("fun:bj:again:$sid", "Deal Again (Bet ${s.bet}) 🃏")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun renderBlackjackTable(s: BlackjackSession, bankroll: Int): ByteArray {
        val width = 680
        val height = 390
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)

        // Rich casino emerald felt background
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(12, 68, 44), Color(7, 42, 28))
        g.color = Color(250, 204, 21, 90)
        g.stroke = BasicStroke(3f)
        g.drawRoundRect(12, 12, width - 24, height - 24, 22, 22)

        // Top info strip
        val dScoreText = if (s.finished) "DEALER  •  ${handValue(s.dealerHand).first}" else "DEALER  •  ${s.dealerHand.first().baseValue} + ?"
        FunCanvasRenderer.drawFittedText(g, dScoreText, 30, 42, 300, FunCanvasRenderer.sansBold(17), Color(220, 245, 232))
        FunCanvasRenderer.drawFittedText(g, "BET: ${s.bet}   •   CHIPS: $bankroll", width - 260, 42, 235, FunCanvasRenderer.monoBold(15), FunCanvasRenderer.ACCENT_GOLD)

        // Dealer cards
        drawCardRow(g, s.dealerHand, 30, 58, hideSecond = !s.finished)

        // Divider line
        g.color = Color(255, 255, 255, 32)
        g.stroke = BasicStroke(1.2f)
        g.drawLine(30, 198, width - 30, 198)

        // Player label & cards
        val (pVal, _) = handValue(s.playerHand)
        FunCanvasRenderer.drawFittedText(g, "${s.ownerName.uppercase(Locale.ENGLISH)}  •  $pVal", 30, 226, 400, FunCanvasRenderer.sansBold(17), Color(220, 245, 232))
        drawCardRow(g, s.playerHand, 30, 242, hideSecond = false)

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun drawCardRow(g: java.awt.Graphics2D, cards: List<PlayingCard>, startX: Int, y: Int, hideSecond: Boolean) {
        val cardW = 84
        val cardH = 120
        val step = if (cards.size <= 6) 96 else ((620 - cardW) / (cards.size - 1).coerceAtLeast(1)).coerceIn(36, 72)
        cards.forEachIndexed { idx, card ->
            val x = startX + idx * step
            if (hideSecond && idx == 1) {
                // Classic patterned card back
                FunCanvasRenderer.drawRoundedCard(g, x, y, cardW, cardH, 10, Color(30, 58, 138), Color(240, 245, 255), 2f)
                FunCanvasRenderer.drawRoundedCard(g, x + 7, y + 7, cardW - 14, cardH - 14, 7, Color(37, 99, 235), Color(147, 197, 253), 1.5f)
                FunCanvasRenderer.drawCenteredText(g, "★", x + cardW / 2, y + cardH / 2, FunCanvasRenderer.sansBold(28), Color(191, 219, 254))
            } else {
                FunCanvasRenderer.drawRoundedCard(g, x, y, cardW, cardH, 10, Color(250, 250, 252), Color(180, 188, 204), 1.5f)
                val ink = if (card.isRed) Color(215, 38, 56) else Color(24, 28, 38)
                g.color = ink
                g.font = FunCanvasRenderer.sansBold(19)
                g.drawString(card.rank, x + 9, y + 24)
                g.font = FunCanvasRenderer.sansPlain(17)
                g.drawString(card.suit.toString(), x + 9, y + 42)
                FunCanvasRenderer.drawCenteredText(g, card.suit.toString(), x + cardW / 2, y + cardH / 2 + 8, FunCanvasRenderer.sansBold(42), ink)
            }
        }
    }

    // ==================== /mines (4x5 Interactive Push-Your-Luck Buttons + Classic Spoiler Grid) ====================

    private data class MinesSession(
        val ownerId: Long,
        val ownerName: String,
        val bombCount: Int,
        val bombs: Set<Int>, // 0..19
        val revealed: MutableSet<Int> = mutableSetOf(),
        var explodedIndex: Int = -1,
        var cashedOut: Boolean = false,
        var restarted: Boolean = false
    ) {
        val finished: Boolean get() = explodedIndex >= 0 || cashedOut || revealed.size >= (20 - bombCount)

        fun multiplier(): Double {
            if (revealed.isEmpty()) return 1.0
            var prob = 1.0
            for (k in 0 until revealed.size) {
                prob *= (20 - bombCount - k).toDouble() / (20 - k).toDouble()
            }
            return (0.97 / prob).coerceAtLeast(1.0)
        }
    }

    private val minesSessions = FunSessionStore<MinesSession>()

    fun handleMinesSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "classic" -> handleClassicMinesweeper(event)
            else -> handlePushYourLuckMines(event)
        }
    }

    private fun handlePushYourLuckMines(event: SlashCommandInteractionEvent) {
        val bombs = (event.getOption("bombs")?.asInt ?: 4).coerceIn(1, 15)
        val session = createMinesSession(event.user.idLong, event.user.effectiveName, bombs)
        val sid = minesSessions.create(session)
        val (embed, rows) = buildMinesView(sid, session)
        event.replyEmbeds(embed).addComponents(rows).setAllowedMentions(emptyList()).queue()
    }

    private fun createMinesSession(uid: Long, name: String, bombs: Int): MinesSession {
        val indices = (0 until 20).shuffled().take(bombs).toSet()
        return MinesSession(uid, name, bombs, indices)
    }

    private fun buildMinesView(
        sid: String,
        s: MinesSession
    ): Pair<net.dv8tion.jda.api.entities.MessageEmbed, List<ActionRow>> = synchronized(s) {
        val mult = s.multiplier()
        val safeTotal = 20 - s.bombCount
        val status = when {
            s.explodedIndex >= 0 -> "💥 **BOOM!** You hit a mine after finding **${s.revealed.size}** gem(s)."
            s.cashedOut -> String.format(Locale.US, "💰 **Cashed out at %.2fx** with **%d/%d** gems!", mult, s.revealed.size, safeTotal)
            s.revealed.size >= safeTotal -> String.format(Locale.US, "🏆 **PERFECT CLEAR! %.2fx!** Found all %d gems!", mult, safeTotal)
            else -> String.format(Locale.US, "Safe gems found: **%d/%d** • Multiplier: **%.2fx**", s.revealed.size, safeTotal, mult)
        }

        val eb = EmbedBuilder()
            .setColor(
                when {
                    s.explodedIndex >= 0 -> FunCanvasRenderer.ACCENT_RED
                    s.finished -> FunCanvasRenderer.ACCENT_GREEN
                    else -> Color(56, 189, 248)
                }
            )
            .setTitle("💎 Mines — ${s.ownerName} (${s.bombCount} 💣)")
            .setDescription(status)
            .setFooter("Click hidden tiles for gems • Cash out anytime before hitting a bomb!")

        // 4 rows x 5 buttons = 20 cells + 1 control row = 5 ActionRows (exact Discord max!)
        val rows = mutableListOf<ActionRow>()
        for (r in 0 until 4) {
            val rowBtns = (0 until 5).map { c ->
                val idx = r * 5 + c
                when {
                    idx == s.explodedIndex -> Button.danger("fun:mines:cell:$sid:$idx", "💥").asDisabled()
                    s.finished && idx in s.bombs -> Button.danger("fun:mines:cell:$sid:$idx", "💣").asDisabled()
                    idx in s.revealed -> Button.success("fun:mines:cell:$sid:$idx", "💎").asDisabled()
                    s.finished -> Button.secondary("fun:mines:cell:$sid:$idx", "·").asDisabled()
                    else -> Button.secondary("fun:mines:cell:$sid:$idx", "?")
                }
            }
            rows += ActionRow.of(rowBtns)
        }

        val controlRow = if (!s.finished) {
            ActionRow.of(
                Button.success("fun:mines:cash:$sid", String.format(Locale.US, "💰 Cash Out (%.2fx)", mult))
                    .withDisabled(s.revealed.isEmpty()),
                Button.primary("fun:mines:new:$sid", "New Board 🔁")
            )
        } else {
            ActionRow.of(
                Button.primary("fun:mines:new:$sid", "Play Again (${s.bombCount} 💣) 🔁")
            )
        }
        rows += controlRow
        eb.build() to rows
    }

    internal fun generateClassicMinesweeperGrid(size: Int, bombs: Int): String {
        val clampedSize = size.coerceIn(5, 8)
        val total = clampedSize * clampedSize
        val safeCenter = clampedSize / 2
        val forbidden = mutableSetOf<Pair<Int, Int>>()
        for (dr in -1..1) for (dc in -1..1) forbidden += (safeCenter + dr) to (safeCenter + dc)

        val candidates = mutableListOf<Pair<Int, Int>>()
        for (r in 0 until clampedSize) for (c in 0 until clampedSize) {
            if (r to c !in forbidden) candidates += r to c
        }
        val actualBombs = bombs.coerceIn(1, candidates.size.coerceAtLeast(1))
        val bombSet = candidates.shuffled().take(actualBombs).toSet()

        val emojis = arrayOf("🟦", "1️⃣", "2️⃣", "3️⃣", "4️⃣", "5️⃣", "6️⃣", "7️⃣", "8️⃣")
        return buildString {
            for (r in 0 until clampedSize) {
                for (c in 0 until clampedSize) {
                    val cell = if (r to c in bombSet) {
                        "💣"
                    } else {
                        var adj = 0
                        for (dr in -1..1) for (dc in -1..1) {
                            if ((dr != 0 || dc != 0) && (r + dr) to (c + dc) in bombSet) adj++
                        }
                        emojis[adj]
                    }
                    // Reveal center safe cell immediately so player has a guaranteed opening!
                    if (r == safeCenter && c == safeCenter) append(cell) else append("||$cell||")
                }
                if (r < clampedSize - 1) append('\n')
            }
        }
    }

    private fun handleClassicMinesweeper(event: SlashCommandInteractionEvent) {
        val size = (event.getOption("size")?.asInt ?: 7).coerceIn(5, 8)
        val bombs = (event.getOption("bombs")?.asInt ?: (size * size / 6)).coerceIn(3, size * size - 9)
        val grid = generateClassicMinesweeperGrid(size, bombs)
        val eb = EmbedBuilder()
            .setColor(Color(59, 130, 246))
            .setTitle("💣 Classic Minesweeper (${size}×$size • $bombs mines)")
            .setDescription("Center square is pre-opened safely — click spoilers to uncover!\n\n$grid")
            .setFooter("🟦 = 0 adjacent mines")
        event.replyEmbeds(eb.build()).setAllowedMentions(emptyList()).queue()
    }

    // ==================== Button Router ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        if (parts.size < 4) return
        when (parts[1]) {
            "c4" -> handleConnect4Button(event, parts)
            "2048" -> handle2048Button(event, parts[2], parts[3])
            "bj" -> handleBlackjackButton(event, parts[2], parts[3])
            "mines" -> handleMinesButton(event, parts)
        }
    }

    private fun handleConnect4Button(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val s = connect4Sessions.get(sid)
        if (s == null) {
            event.reply("This Connect 4 match expired. Start a new one with `/connect4`!").setEphemeral(true).queue()
            return
        }
        val uid = event.user.idLong
        if (action == "rematch") {
            if (uid != s.redId && uid != s.yellowId) {
                event.reply("Only players from this match can start a rematch — run `/connect4` to start your own!").setEphemeral(true).queue()
                return
            }
            val rejectMsg = synchronized(s) {
                when {
                    s.winner == 0 -> "This Connect 4 match is still in progress!"
                    s.rematched -> "A rematch was already started!"
                    else -> {
                        s.rematched = true
                        null
                    }
                }
            }
            if (rejectMsg != null) {
                event.reply(rejectMsg).setEphemeral(true).queue()
                return
            }
            val fresh = Connect4Session(
                redId = s.redId,
                redName = s.redName,
                yellowId = s.yellowId,
                yellowName = s.yellowName,
                vsBot = s.vsBot,
                botDepth = s.botDepth
            )
            val newSid = connect4Sessions.create(fresh)
            val (embed, png, rows) = buildConnect4View(newSid, fresh)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "connect4.png"))
                .setComponents(rows)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }

        if (action == "quit") {
            if (uid != s.redId && uid != s.yellowId) {
                event.reply("You're not in this Connect 4 match.").setEphemeral(true).queue()
                return
            }
            val alreadyOver = synchronized(s) {
                if (s.winner != 0) true else {
                    s.winner = if (uid == s.redId) 2 else 1
                    s.statusNote = "${event.user.effectiveName} forfeited."
                    false
                }
            }
            if (alreadyOver) {
                event.reply("This Connect 4 match has already ended!").setEphemeral(true).queue()
                return
            }
            val (embed, png, rows) = buildConnect4View(sid, s)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "connect4.png"))
                .setComponents(rows)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }

        val col = parts.getOrNull(4)?.toIntOrNull() ?: return
        synchronized(s) {
            if (s.winner != 0) {
                event.reply("This Connect 4 match has already ended!").setEphemeral(true).queue()
                return
            }
            val expectedUid = if (s.currentTurn == 1) s.redId else s.yellowId
            if (expectedUid != null && uid != expectedUid) {
                event.reply("It's not your turn!").setEphemeral(true).queue()
                return
            }
            val row = s.board.drop(col, s.currentTurn)
            if (row < 0) {
                event.reply("That column is full!").setEphemeral(true).queue()
                return
            }
            s.lastMove = row to col
            val winLine = s.board.findWinningCells(s.currentTurn)
            if (winLine != null) {
                s.winningCells = winLine
                s.winner = s.currentTurn
            } else if (s.board.isFull()) {
                s.winner = 3
            } else if (s.vsBot) {
                // Bot replies immediately!
                val aiCol = s.board.bestAiMove(aiPlayer = 2, depth = s.botDepth)
                if (aiCol >= 0) {
                    val aiRow = s.board.drop(aiCol, 2)
                    s.lastMove = aiRow to aiCol
                    s.statusNote = "Bot dropped in column **${aiCol + 1}**."
                    val aiWin = s.board.findWinningCells(2)
                    if (aiWin != null) {
                        s.winningCells = aiWin
                        s.winner = 2
                    } else if (s.board.isFull()) {
                        s.winner = 3
                    }
                }
            } else {
                s.currentTurn = 3 - s.currentTurn
                s.statusNote = "Last move: column **${col + 1}**."
            }
        }

        val (embed, png, rows) = buildConnect4View(sid, s)
        event.editMessageEmbeds(embed)
            .setFiles(FileUpload.fromData(png, "connect4.png"))
            .setComponents(rows)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun handle2048Button(event: ButtonInteractionEvent, action: String, sid: String) {
        val s = sessions2048.get(sid)
        if (s == null) {
            event.reply("This 2048 game expired. Run `/2048` to start again!").setEphemeral(true).queue()
            return
        }
        if (action == "new") {
            val rejectMsg = synchronized(s) {
                when {
                    !s.state.gameOver && event.user.idLong != s.ownerId ->
                        "Only the player who started this 2048 board can reset it while active."
                    s.restarted -> "A new 2048 board was already started!"
                    else -> {
                        s.restarted = true
                        null
                    }
                }
            }
            if (rejectMsg != null) {
                event.reply(rejectMsg).setEphemeral(true).queue()
                return
            }
            val fresh = Session2048(event.user.idLong, Game2048State())
            val newSid = sessions2048.create(fresh)
            val (embed, png, row) = build2048View(newSid, fresh)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "2048.png"))
                .setComponents(row)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }
        if (event.user.idLong != s.ownerId) {
            event.reply("Only the player who started this 2048 board can move tiles — start yours with `/2048`!").setEphemeral(true).queue()
            return
        }
        val rejectMsg = synchronized(s) {
            when {
                s.state.gameOver -> "This 2048 game is already over! Click **Play Again**."
                action == "quit" -> {
                    s.state.gameOver = true
                    null
                }
                action in setOf("left", "right", "up", "down") -> {
                    val changed = s.state.move(action)
                    if (!changed && !s.state.gameOver) "No tiles can slide **$action** — try another direction!" else null
                }
                else -> "Unknown 2048 action."
            }
        }
        if (rejectMsg != null) {
            event.reply(rejectMsg).setEphemeral(true).queue()
            return
        }
        val (embed, png, row) = build2048View(sid, s)
        event.editMessageEmbeds(embed)
            .setFiles(FileUpload.fromData(png, "2048.png"))
            .setComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun handleBlackjackButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val s = blackjackSessions.get(sid)
        if (s == null) {
            event.reply("This Blackjack table expired. Run `/blackjack`!").setEphemeral(true).queue()
            return
        }
        if (event.user.idLong != s.ownerId) {
            event.reply("That's not your Blackjack hand — deal your own with `/blackjack`!").setEphemeral(true).queue()
            return
        }
        if (action == "again") {
            val canRestart = synchronized(s) {
                if (!s.finished || s.restarted) false else {
                    s.restarted = true
                    true
                }
            }
            if (!canRestart) {
                event.reply("A new hand was already dealt!").setEphemeral(true).queue()
                return
            }
            val next = startBlackjackRound(s.ownerId, s.ownerName, s.bet)
            val newSid = blackjackSessions.create(next)
            val (embed, png, row) = buildBlackjackView(newSid, next)
            event.editMessageEmbeds(embed)
                .setFiles(FileUpload.fromData(png, "blackjack.png"))
                .setComponents(row)
                .setAllowedMentions(emptyList())
                .queue()
            return
        }
        var rejectedReason: String? = null
        synchronized(s) {
            if (s.finished) {
                rejectedReason = "This Blackjack hand is already finished!"
            } else {
                when (action) {
                    "hit" -> {
                        s.playerHand += s.deck.removeLast()
                        val (v, _) = handValue(s.playerHand)
                        if (v >= 21) resolveDealerAndPayout(s)
                        else s.outcomeText = "Drew a card! Total is **$v**. Hit or Stand?"
                    }
                    "stand" -> resolveDealerAndPayout(s)
                    "double" -> {
                        if (s.playerHand.size != 2) {
                            rejectedReason = "You can only double down on your first two cards."
                        } else {
                            var deducted = false
                            chipBankrolls.compute(s.ownerId) { _, current ->
                                val bank = current ?: 0
                                if (bank >= s.bet) {
                                    deducted = true
                                    bank - s.bet
                                } else bank
                            }
                            if (!deducted) {
                                rejectedReason = "You don't have enough chips to double down."
                            } else {
                                s.bet *= 2
                                s.doubled = true
                                s.playerHand += s.deck.removeLast()
                                resolveDealerAndPayout(s)
                            }
                        }
                    }
                }
            }
        }
        if (rejectedReason != null) {
            event.reply(rejectedReason).setEphemeral(true).queue()
            return
        }
        val (embed, png, row) = buildBlackjackView(sid, s)
        event.editMessageEmbeds(embed)
            .setFiles(FileUpload.fromData(png, "blackjack.png"))
            .setComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun handleMinesButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val s = minesSessions.get(sid)
        if (s == null) {
            event.reply("This Mines game expired. Start a fresh one with `/mines play`!").setEphemeral(true).queue()
            return
        }
        if (action == "new") {
            val rejectMsg = synchronized(s) {
                when {
                    !s.finished && event.user.idLong != s.ownerId ->
                        "Only the player who started this active Mines board can reset it!"
                    s.restarted -> "A new Mines board was already started!"
                    else -> {
                        s.restarted = true
                        null
                    }
                }
            }
            if (rejectMsg != null) {
                event.reply(rejectMsg).setEphemeral(true).queue()
                return
            }
            val fresh = createMinesSession(event.user.idLong, event.user.effectiveName, s.bombCount)
            val newSid = minesSessions.create(fresh)
            val (embed, rows) = buildMinesView(newSid, fresh)
            event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
            return
        }
        if (event.user.idLong != s.ownerId) {
            event.reply("Only the player who started this Mines board can click tiles! Start yours with `/mines play`.").setEphemeral(true).queue()
            return
        }
        val rejectMsg = synchronized(s) {
            if (s.finished) {
                "This Mines board has already ended! Click **Play Again**."
            } else {
                when (action) {
                    "cell" -> {
                        val idx = parts.getOrNull(4)?.toIntOrNull()
                        when {
                            idx == null || idx !in 0 until 20 -> "Invalid Mines tile."
                            idx in s.revealed -> "That tile is already revealed!"
                            else -> {
                                if (idx in s.bombs) s.explodedIndex = idx
                                else s.revealed += idx
                                null
                            }
                        }
                    }
                    "cash" -> {
                        if (s.revealed.isEmpty()) "Find at least 1 safe gem before cashing out!"
                        else {
                            s.cashedOut = true
                            null
                        }
                    }
                    else -> "Unknown Mines action."
                }
            }
        }
        if (rejectMsg != null) {
            event.reply(rejectMsg).setEphemeral(true).queue()
            return
        }
        val (embed, rows) = buildMinesView(sid, s)
        event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
    }
}
