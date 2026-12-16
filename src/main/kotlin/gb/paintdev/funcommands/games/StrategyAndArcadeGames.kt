package gb.paintdev.funcommands.games

import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunHttpClient
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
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
import java.awt.Polygon
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

internal object StrategyAndArcadeGames {
    // ==================== 1. /chess (Complete Legal Chess + Alpha-Beta AI + Custom Vector PNG) ====================

    internal data class ChessMove(
        val fromR: Int, val fromC: Int,
        val toR: Int, val toC: Int,
        val promotion: Char? = null
    ) {
        fun toUci(): String {
            val f = "${'a' + fromC}${8 - fromR}"
            val t = "${'a' + toC}${8 - toR}"
            return if (promotion != null) "$f$t${promotion.lowercaseChar()}" else "$f$t"
        }
    }

    internal class ChessGame {
        // Uppercase = White ('P','N','B','R','Q','K'), Lowercase = Black ('p','n','b','r','q','k'), '.' = empty
        val board: Array<CharArray> = arrayOf(
            "rnbqkbnr".toCharArray(),
            "pppppppp".toCharArray(),
            "........".toCharArray(),
            "........".toCharArray(),
            "........".toCharArray(),
            "........".toCharArray(),
            "PPPPPPPP".toCharArray(),
            "RNBQKBNR".toCharArray()
        )
        var whiteToMove: Boolean = true
        var whiteKingMoved = false; var whiteRookAMoved = false; var whiteRookHMoved = false
        var blackKingMoved = false; var blackRookAMoved = false; var blackRookHMoved = false
        var enPassantTarget: Pair<Int, Int>? = null
        var lastMove: ChessMove? = null
        val moveHistory: MutableList<String> = mutableListOf()

        fun copy(): ChessGame {
            val c = ChessGame()
            for (r in 0..7) c.board[r] = board[r].copyOf()
            c.whiteToMove = whiteToMove
            c.whiteKingMoved = whiteKingMoved; c.whiteRookAMoved = whiteRookAMoved; c.whiteRookHMoved = whiteRookHMoved
            c.blackKingMoved = blackKingMoved; c.blackRookAMoved = blackRookAMoved; c.blackRookHMoved = blackRookHMoved
            c.enPassantTarget = enPassantTarget
            c.lastMove = lastMove
            return c
        }

        private fun isWhite(p: Char): Boolean = p in 'A'..'Z'
        private fun isBlack(p: Char): Boolean = p in 'a'..'z'
        private fun isFriendly(p: Char, white: Boolean): Boolean = if (white) isWhite(p) else isBlack(p)
        private fun isEnemy(p: Char, white: Boolean): Boolean = if (white) isBlack(p) else isWhite(p)

        fun findKing(white: Boolean): Pair<Int, Int>? {
            val target = if (white) 'K' else 'k'
            for (r in 0..7) for (c in 0..7) if (board[r][c] == target) return r to c
            return null
        }

        fun isSquareAttacked(tr: Int, tc: Int, byWhite: Boolean): Boolean {
            // Pawn attacks
            val pawnDir = if (byWhite) 1 else -1
            val pawnChar = if (byWhite) 'P' else 'p'
            for (dc in listOf(-1, 1)) {
                val pr = tr + pawnDir; val pc = tc + dc
                if (pr in 0..7 && pc in 0..7 && board[pr][pc] == pawnChar) return true
            }
            // Knight attacks
            val knightChar = if (byWhite) 'N' else 'n'
            val knightDeltas = listOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)
            for ((dr, dc) in knightDeltas) {
                val nr = tr + dr; val nc = tc + dc
                if (nr in 0..7 && nc in 0..7 && board[nr][nc] == knightChar) return true
            }
            // King attacks
            val kingChar = if (byWhite) 'K' else 'k'
            for (dr in -1..1) for (dc in -1..1) {
                if (dr == 0 && dc == 0) continue
                val nr = tr + dr; val nc = tc + dc
                if (nr in 0..7 && nc in 0..7 && board[nr][nc] == kingChar) return true
            }
            // Rook / Queen orthogonal rays
            val rookChar = if (byWhite) 'R' else 'r'
            val queenChar = if (byWhite) 'Q' else 'q'
            for ((dr, dc) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)) {
                var nr = tr + dr; var nc = tc + dc
                while (nr in 0..7 && nc in 0..7) {
                    val p = board[nr][nc]
                    if (p != '.') {
                        if (p == rookChar || p == queenChar) return true
                        break
                    }
                    nr += dr; nc += dc
                }
            }
            // Bishop / Queen diagonal rays
            val bishopChar = if (byWhite) 'B' else 'b'
            for ((dr, dc) in listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)) {
                var nr = tr + dr; var nc = tc + dc
                while (nr in 0..7 && nc in 0..7) {
                    val p = board[nr][nc]
                    if (p != '.') {
                        if (p == bishopChar || p == queenChar) return true
                        break
                    }
                    nr += dr; nc += dc
                }
            }
            return false
        }

        fun isInCheck(white: Boolean): Boolean {
            val (kr, kc) = findKing(white) ?: return false
            return isSquareAttacked(kr, kc, byWhite = !white)
        }

        fun legalMoves(): List<ChessMove> {
            val pseudo = generatePseudoMoves(whiteToMove)
            return pseudo.filter { mv ->
                val sim = copy()
                sim.applyMoveUnchecked(mv)
                !sim.isInCheck(whiteToMove)
            }
        }

        private fun generatePseudoMoves(white: Boolean): List<ChessMove> {
            val moves = mutableListOf<ChessMove>()
            for (r in 0..7) {
                for (c in 0..7) {
                    val p = board[r][c]
                    if (!isFriendly(p, white)) continue
                    when (p.uppercaseChar()) {
                        'P' -> {
                            val dir = if (white) -1 else 1
                            val startRow = if (white) 6 else 1
                            val promoRow = if (white) 0 else 7
                            val nr = r + dir
                            if (nr in 0..7 && board[nr][c] == '.') {
                                moves += ChessMove(r, c, nr, c, if (nr == promoRow) 'Q' else null)
                                val nr2 = r + dir * 2
                                if (r == startRow && board[nr2][c] == '.') {
                                    moves += ChessMove(r, c, nr2, c)
                                }
                            }
                            for (dc in listOf(-1, 1)) {
                                val nc = c + dc
                                if (nr in 0..7 && nc in 0..7) {
                                    if (isEnemy(board[nr][nc], white)) {
                                        moves += ChessMove(r, c, nr, nc, if (nr == promoRow) 'Q' else null)
                                    } else if (enPassantTarget == nr to nc) {
                                        moves += ChessMove(r, c, nr, nc)
                                    }
                                }
                            }
                        }
                        'N' -> {
                            for ((dr, dc) in listOf(-2 to -1, -2 to 1, -1 to -2, -1 to 2, 1 to -2, 1 to 2, 2 to -1, 2 to 1)) {
                                val nr = r + dr; val nc = c + dc
                                if (nr in 0..7 && nc in 0..7 && !isFriendly(board[nr][nc], white)) {
                                    moves += ChessMove(r, c, nr, nc)
                                }
                            }
                        }
                        'B', 'R', 'Q' -> {
                            val dirs = mutableListOf<Pair<Int, Int>>()
                            if (p.uppercaseChar() != 'B') dirs += listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1)
                            if (p.uppercaseChar() != 'R') dirs += listOf(-1 to -1, -1 to 1, 1 to -1, 1 to 1)
                            for ((dr, dc) in dirs) {
                                var nr = r + dr; var nc = c + dc
                                while (nr in 0..7 && nc in 0..7) {
                                    val dest = board[nr][nc]
                                    if (dest == '.') {
                                        moves += ChessMove(r, c, nr, nc)
                                    } else {
                                        if (isEnemy(dest, white)) moves += ChessMove(r, c, nr, nc)
                                        break
                                    }
                                    nr += dr; nc += dc
                                }
                            }
                        }
                        'K' -> {
                            for (dr in -1..1) for (dc in -1..1) {
                                if (dr == 0 && dc == 0) continue
                                val nr = r + dr; val nc = c + dc
                                if (nr in 0..7 && nc in 0..7 && !isFriendly(board[nr][nc], white)) {
                                    moves += ChessMove(r, c, nr, nc)
                                }
                            }
                            // Castling
                            val baseRow = if (white) 7 else 0
                            val kingMoved = if (white) whiteKingMoved else blackKingMoved
                            val rookAMoved = if (white) whiteRookAMoved else blackRookAMoved
                            val rookHMoved = if (white) whiteRookHMoved else blackRookHMoved
                            val expectedRook = if (white) 'R' else 'r'
                            if (!kingMoved && r == baseRow && c == 4 && !isInCheck(white)) {
                                // Kingside O-O
                                if (!rookHMoved && board[baseRow][7] == expectedRook &&
                                    board[baseRow][5] == '.' && board[baseRow][6] == '.' &&
                                    !isSquareAttacked(baseRow, 5, !white) && !isSquareAttacked(baseRow, 6, !white)
                                ) {
                                    moves += ChessMove(baseRow, 4, baseRow, 6)
                                }
                                // Queenside O-O-O
                                if (!rookAMoved && board[baseRow][0] == expectedRook &&
                                    board[baseRow][1] == '.' && board[baseRow][2] == '.' && board[baseRow][3] == '.' &&
                                    !isSquareAttacked(baseRow, 3, !white) && !isSquareAttacked(baseRow, 2, !white)
                                ) {
                                    moves += ChessMove(baseRow, 4, baseRow, 2)
                                }
                            }
                        }
                    }
                }
            }
            return moves
        }

        fun applyMoveUnchecked(mv: ChessMove) {
            val piece = board[mv.fromR][mv.fromC]
            val white = isWhite(piece)

            // Handle en passant capture
            if (piece.uppercaseChar() == 'P' && enPassantTarget == mv.toR to mv.toC && board[mv.toR][mv.toC] == '.') {
                val capturedRow = if (white) mv.toR + 1 else mv.toR - 1
                board[capturedRow][mv.toC] = '.'
            }

            // Handle castling rook shift
            if (piece.uppercaseChar() == 'K' && abs(mv.toC - mv.fromC) == 2) {
                if (mv.toC == 6) {
                    board[mv.fromR][5] = board[mv.fromR][7]
                    board[mv.fromR][7] = '.'
                } else if (mv.toC == 2) {
                    board[mv.fromR][3] = board[mv.fromR][0]
                    board[mv.fromR][0] = '.'
                }
            }

            board[mv.fromR][mv.fromC] = '.'
            val placed = if (mv.promotion != null) {
                if (white) mv.promotion.uppercaseChar() else mv.promotion.lowercaseChar()
            } else piece
            board[mv.toR][mv.toC] = placed

            // Update castling flags
            if (piece == 'K') whiteKingMoved = true
            if (piece == 'k') blackKingMoved = true
            if (mv.fromR == 7 && mv.fromC == 0 || mv.toR == 7 && mv.toC == 0) whiteRookAMoved = true
            if (mv.fromR == 7 && mv.fromC == 7 || mv.toR == 7 && mv.toC == 7) whiteRookHMoved = true
            if (mv.fromR == 0 && mv.fromC == 0 || mv.toR == 0 && mv.toC == 0) blackRookAMoved = true
            if (mv.fromR == 0 && mv.fromC == 7 || mv.toR == 0 && mv.toC == 7) blackRookHMoved = true

            // Update en passant target
            enPassantTarget = if (piece.uppercaseChar() == 'P' && abs(mv.toR - mv.fromR) == 2) {
                ((mv.fromR + mv.toR) / 2) to mv.fromC
            } else null

            lastMove = mv
            whiteToMove = !whiteToMove
        }

        fun parseUserMove(input: String): ChessMove? {
            val cleaned = input.trim()
                .replace("+", "")
                .replace("#", "")
                .replace(Regex("[xX](?=[a-hA-H][1-8])"), "")
                .replace("-", "")
                .replace(" ", "")
            val legal = legalMoves()
            if (cleaned.equals("oo", ignoreCase = true) || cleaned.equals("00", ignoreCase = true)) {
                val baseRow = if (whiteToMove) 7 else 0
                return legal.firstOrNull { it.fromR == baseRow && it.fromC == 4 && it.toR == baseRow && it.toC == 6 }
            }
            if (cleaned.equals("ooo", ignoreCase = true) || cleaned.equals("000", ignoreCase = true)) {
                val baseRow = if (whiteToMove) 7 else 0
                return legal.firstOrNull { it.fromR == baseRow && it.fromC == 4 && it.toR == baseRow && it.toC == 2 }
            }

            // Coordinate notation: e2e4, e7e8q
            val lower = cleaned.lowercase(Locale.ENGLISH)
            if (lower.length in 4..5 && lower[0] in 'a'..'h' && lower[1] in '1'..'8' && lower[2] in 'a'..'h' && lower[3] in '1'..'8') {
                val fc = lower[0] - 'a'; val fr = 8 - (lower[1] - '0')
                val tc = lower[2] - 'a'; val tr = 8 - (lower[3] - '0')
                val promo = if (lower.length == 5) {
                    val p = lower[4].uppercaseChar()
                    if (p !in setOf('Q', 'R', 'B', 'N')) return null
                    p
                } else null
                return legal.firstOrNull {
                    it.fromR == fr && it.fromC == fc && it.toR == tr && it.toC == tc &&
                        (promo == null || it.promotion != null)
                }?.let { mv -> if (promo != null) mv.copy(promotion = promo) else mv }
            }

            // Simple SAN: e4, Nf3, Qh5, exd5 (-> ed5), R1e2, e8=Q
            val sanWithoutEq = cleaned.replace("=", "")
            val sanPromo = if (sanWithoutEq.length >= 3 && sanWithoutEq.last().uppercaseChar() in setOf('Q', 'R', 'B', 'N') &&
                sanWithoutEq[sanWithoutEq.length - 2] in '1'..'8' && sanWithoutEq[sanWithoutEq.length - 3].lowercaseChar() in 'a'..'h'
            ) sanWithoutEq.last().uppercaseChar() else null
            val sanCore = if (sanPromo != null) sanWithoutEq.dropLast(1) else sanWithoutEq
            if (sanCore.length >= 2) {
                val destStr = sanCore.takeLast(2).lowercase(Locale.ENGLISH)
                if (destStr[0] in 'a'..'h' && destStr[1] in '1'..'8') {
                    val tc = destStr[0] - 'a'
                    val tr = 8 - (destStr[1] - '0')
                    val prefix = sanCore.dropLast(2)
                    val pieceLetters = setOf('N', 'B', 'R', 'Q', 'K')
                    fun matchCandidates(expectedPiece: Char, disambigText: String): List<ChessMove> {
                        val disambigFile = disambigText.lastOrNull { it.lowercaseChar() in 'a'..'h' }
                            ?.let { it.lowercaseChar() - 'a' }
                        val disambigRank = disambigText.lastOrNull { it in '1'..'8' }?.let { 8 - (it - '0') }
                        return legal.filter { mv ->
                            mv.toR == tr && mv.toC == tc &&
                                board[mv.fromR][mv.fromC].uppercaseChar() == expectedPiece &&
                                (disambigFile == null || mv.fromC == disambigFile) &&
                                (disambigRank == null || mv.fromR == disambigRank) &&
                                (sanPromo == null || mv.promotion != null)
                        }
                    }

                    val candidates = when {
                        prefix.isEmpty() -> matchCandidates('P', "")
                        prefix[0] in pieceLetters -> {
                            val primary = matchCandidates(prefix[0], prefix.drop(1))
                            if (primary.isNotEmpty() || prefix[0] != 'B') primary
                            else matchCandidates('P', prefix)
                        }
                        prefix[0].uppercaseChar() in setOf('N', 'R', 'Q', 'K') ->
                            matchCandidates(prefix[0].uppercaseChar(), prefix.drop(1))
                        prefix[0].lowercaseChar() in 'a'..'h' ->
                            matchCandidates('P', prefix)
                        else -> return null
                    }
                    if (candidates.size == 1) {
                        val mv = candidates.first()
                        return if (sanPromo != null) mv.copy(promotion = sanPromo) else mv
                    }
                }
            }
            return null
        }

        fun evaluateBoard(): Int {
            var score = 0
            for (r in 0..7) {
                for (c in 0..7) {
                    val p = board[r][c]
                    if (p == '.') continue
                    val v = when (p.uppercaseChar()) {
                        'P' -> 100
                        'N' -> 320
                        'B' -> 330
                        'R' -> 500
                        'Q' -> 900
                        'K' -> 20000
                        else -> 0
                    }
                    // Center control bonus
                    val centerBonus = if (r in 2..5 && c in 2..5) 14 else 0
                    val advanceBonus = if (p == 'P') (6 - r) * 8 else if (p == 'p') (r - 1) * 8 else 0
                    if (isWhite(p)) score += v + centerBonus + advanceBonus
                    else score -= v + centerBonus + advanceBonus
                }
            }
            return score
        }

        fun pickAiMove(depth: Int): ChessMove? {
            val moves = legalMoves()
            if (moves.isEmpty()) return null
            if (depth <= 1) {
                // Easy: prefer captures or random
                val captures = moves.filter { board[it.toR][it.toC] != '.' }
                return if (captures.isNotEmpty() && ThreadLocalRandom.current().nextInt(100) < 70) {
                    captures[ThreadLocalRandom.current().nextInt(captures.size)]
                } else moves[ThreadLocalRandom.current().nextInt(moves.size)]
            }

            val maximizing = whiteToMove
            var bestMove = moves.first()
            var bestVal = if (maximizing) Int.MIN_VALUE else Int.MAX_VALUE
            var alpha = Int.MIN_VALUE
            var beta = Int.MAX_VALUE
            val ordered = moves.sortedByDescending { if (board[it.toR][it.toC] != '.') 1 else 0 }
            for (mv in ordered) {
                val next = copy()
                next.applyMoveUnchecked(mv)
                val v = next.minimax(depth - 1, alpha, beta)
                if (maximizing && v > bestVal) {
                    bestVal = v; bestMove = mv
                    alpha = max(alpha, v)
                } else if (!maximizing && v < bestVal) {
                    bestVal = v; bestMove = mv
                    beta = min(beta, v)
                }
            }
            return bestMove
        }

        private fun minimax(depth: Int, alphaInit: Int, betaInit: Int): Int {
            val moves = legalMoves()
            if (moves.isEmpty()) {
                return if (isInCheck(whiteToMove)) {
                    if (whiteToMove) -50_000 - depth else 50_000 + depth
                } else 0
            }
            if (depth == 0) return evaluateBoard()

            var alpha = alphaInit
            var beta = betaInit
            val ordered = moves.sortedByDescending { if (board[it.toR][it.toC] != '.') 1 else 0 }
            return if (whiteToMove) {
                var value = Int.MIN_VALUE
                for (mv in ordered) {
                    val next = copy(); next.applyMoveUnchecked(mv)
                    value = max(value, next.minimax(depth - 1, alpha, beta))
                    alpha = max(alpha, value)
                    if (alpha >= beta) break
                }
                value
            } else {
                var value = Int.MAX_VALUE
                for (mv in ordered) {
                    val next = copy(); next.applyMoveUnchecked(mv)
                    value = min(value, next.minimax(depth - 1, alpha, beta))
                    beta = min(beta, value)
                    if (alpha >= beta) break
                }
                value
            }
        }
    }

    internal data class ChessSession(
        val game: ChessGame = ChessGame(),
        val whiteId: Long,
        val whiteName: String,
        val blackId: Long?, // null = Bot
        val blackName: String,
        val botDepth: Int,
        var finished: Boolean = false,
        var rematched: Boolean = false,
        var thinking: Boolean = false,
        var resultText: String = "White to move! Click **Make Move** and enter `e2e4`, `e4`, `Nf3`, or `O-O`."
    )

    private val chessSessions = FunSessionStore<ChessSession>()

    fun handleChessSlash(event: SlashCommandInteractionEvent) {
        val opp = event.getOption("opponent")?.asUser
        val diff = event.getOption("difficulty")?.asString ?: "medium"
        if (opp != null && opp.idLong == event.user.idLong) {
            event.reply("Challenge a friend or omit `opponent` to play vs the Chess Bot!").setEphemeral(true).queue()
            return
        }
        val vsBot = opp == null || opp.isBot
        val session = ChessSession(
            whiteId = event.user.idLong,
            whiteName = event.user.effectiveName,
            blackId = if (vsBot) null else opp.idLong,
            blackName = if (vsBot) "Chess Bot (${FunTextUtils.titleCase(diff)})" else opp.effectiveName,
            botDepth = if (diff == "easy") 1 else 2
        )
        val sid = chessSessions.create(session)
        val (embed, png, row) = buildChessView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "chess.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildChessView(
        sid: String,
        s: ChessSession
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val png = renderChessBoard(s.game)
        val turnSide = if (s.game.whiteToMove) "⬜ White (${s.whiteName})" else "⬛ Black (${s.blackName})"
        val history = s.game.moveHistory.takeLast(12).chunked(2).joinToString("  ") { pair ->
            pair.joinToString(" ")
        }.ifBlank { "*Opening position*" }

        val eb = EmbedBuilder()
            .setColor(if (s.finished) FunCanvasRenderer.ACCENT_GOLD else if (s.game.isInCheck(s.game.whiteToMove)) FunCanvasRenderer.ACCENT_RED else Color(71, 85, 105))
            .setTitle(FunTextUtils.truncate("♟️ Chess — ${s.whiteName} vs ${s.blackName}", 250))
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(if (s.finished) s.resultText else "**Turn:** $turnSide\n${s.resultText}"), 3800))
            .addField("Recent Moves", "`$history`", false)
            .setImage("attachment://chess.png")
            .setFooter("Accepts e2e4, e4, Nf3, O-O, O-O-O • Pawns auto-promote to Queen (or add q/r/b/n)")

        val row = if (s.finished) {
            ActionRow.of(Button.primary("fun:chess:rematch:$sid", "New Match 🔁"))
        } else {
            ActionRow.of(
                Button.primary("fun:chess:move:$sid", "♟️ Make Move"),
                Button.secondary("fun:chess:legal:$sid", "📋 Legal Moves"),
                Button.danger("fun:chess:resign:$sid", "Resign")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun renderChessBoard(game: ChessGame): ByteArray {
        val sq = 62
        val margin = 30
        val size = sq * 8 + margin * 2
        val (img, g) = FunCanvasRenderer.createCanvas(size, size)
        FunCanvasRenderer.fillGradientBackground(g, size, size, Color(20, 23, 32), Color(28, 32, 46))

        val lightSq = Color(235, 224, 200)
        val darkSq = Color(118, 150, 114)
        val lastFromCol = Color(246, 246, 105, 165)
        val lastToCol = Color(186, 202, 43, 185)
        val checkKing = if (game.isInCheck(game.whiteToMove)) game.findKing(game.whiteToMove) else null

        for (r in 0..7) {
            for (c in 0..7) {
                val x = margin + c * sq
                val y = margin + r * sq
                g.color = if ((r + c) % 2 == 0) lightSq else darkSq
                g.fillRect(x, y, sq, sq)

                game.lastMove?.let { lm ->
                    if (lm.fromR == r && lm.fromC == c) {
                        g.color = lastFromCol; g.fillRect(x, y, sq, sq)
                    } else if (lm.toR == r && lm.toC == c) {
                        g.color = lastToCol; g.fillRect(x, y, sq, sq)
                    }
                }
                if (checkKing == r to c) {
                    g.color = Color(239, 68, 68, 160)
                    g.fillOval(x + 4, y + 4, sq - 8, sq - 8)
                }

                val piece = game.board[r][c]
                if (piece != '.') {
                    drawVectorChessPiece(g, piece, x, y, sq)
                }
            }
        }

        // Coordinates around board
        for (i in 0..7) {
            FunCanvasRenderer.drawCenteredText(g, "${'a' + i}", margin + i * sq + sq / 2, size - 14, FunCanvasRenderer.sansBold(14), FunCanvasRenderer.TEXT_MUTED)
            FunCanvasRenderer.drawCenteredText(g, "${8 - i}", 14, margin + i * sq + sq / 2, FunCanvasRenderer.sansBold(14), FunCanvasRenderer.TEXT_MUTED)
        }
        g.color = Color(82, 92, 116)
        g.stroke = BasicStroke(2f)
        g.drawRect(margin, margin, sq * 8, sq * 8)

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun drawVectorChessPiece(g: java.awt.Graphics2D, piece: Char, x: Int, y: Int, sq: Int) {
        val isWhite = piece in 'A'..'Z'
        val fill = if (isWhite) Color(252, 250, 244) else Color(28, 32, 42)
        val outline = if (isWhite) Color(26, 30, 40) else Color(224, 230, 242)
        val cx = x + sq / 2
        val baseY = y + sq - 9
        g.stroke = BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)

        fun fillAndStroke(poly: Polygon) {
            g.color = fill; g.fillPolygon(poly)
            g.color = outline; g.drawPolygon(poly)
        }

        // Common piece pedestal base
        val base = Polygon(intArrayOf(cx - 17, cx + 17, cx + 14, cx - 14), intArrayOf(baseY, baseY, baseY - 7, baseY - 7), 4)
        when (piece.uppercaseChar()) {
            'P' -> {
                val body = Polygon(intArrayOf(cx - 12, cx + 12, cx + 6, cx - 6), intArrayOf(baseY - 7, baseY - 7, y + 27, y + 27), 4)
                fillAndStroke(body)
                g.color = fill; g.fillOval(cx - 10, y + 12, 20, 20)
                g.color = outline; g.drawOval(cx - 10, y + 12, 20, 20)
                fillAndStroke(base)
            }
            'R' -> {
                val tower = Polygon(
                    intArrayOf(cx - 13, cx + 13, cx + 11, cx + 14, cx + 14, cx + 8, cx + 8, cx + 4, cx + 4, cx - 4, cx - 4, cx - 8, cx - 8, cx - 14, cx - 14, cx - 11),
                    intArrayOf(baseY - 7, baseY - 7, y + 22, y + 18, y + 11, y + 11, y + 16, y + 16, y + 11, y + 11, y + 16, y + 16, y + 11, y + 11, y + 18, y + 22),
                    16
                )
                fillAndStroke(tower)
                fillAndStroke(base)
            }
            'N' -> {
                val horse = Polygon(
                    intArrayOf(cx - 13, cx + 14, cx + 12, cx + 4, cx + 15, cx + 12, cx + 1, cx - 4, cx - 14, cx - 14, cx - 6),
                    intArrayOf(baseY - 7, baseY - 7, y + 30, y + 24, y + 22, y + 14, y + 10, y + 13, y + 22, y + 34, y + 32),
                    11
                )
                fillAndStroke(horse)
                g.color = outline; g.fillOval(cx - 4, y + 16, 4, 4)
                fillAndStroke(base)
            }
            'B' -> {
                val miter = Polygon(
                    intArrayOf(cx - 12, cx + 12, cx + 9, cx, cx - 9),
                    intArrayOf(baseY - 7, baseY - 7, y + 24, y + 11, y + 24),
                    5
                )
                fillAndStroke(miter)
                g.color = fill; g.fillOval(cx - 4, y + 7, 8, 8)
                g.color = outline; g.drawOval(cx - 4, y + 7, 8, 8)
                g.drawLine(cx - 4, y + 24, cx + 5, y + 19)
                fillAndStroke(base)
            }
            'Q' -> {
                val crown = Polygon(
                    intArrayOf(cx - 14, cx + 14, cx + 19, cx + 9, cx + 7, cx, cx - 7, cx - 9, cx - 19),
                    intArrayOf(baseY - 7, baseY - 7, y + 18, y + 28, y + 14, y + 26, y + 14, y + 28, y + 18),
                    9
                )
                fillAndStroke(crown)
                for ((px, py) in listOf(cx - 19 to y + 16, cx - 7 to y + 12, cx + 7 to y + 12, cx + 19 to y + 16)) {
                    g.color = fill; g.fillOval(px - 3, py - 3, 6, 6)
                    g.color = outline; g.drawOval(px - 3, py - 3, 6, 6)
                }
                fillAndStroke(base)
            }
            'K' -> {
                val body = Polygon(
                    intArrayOf(cx - 14, cx + 14, cx + 17, cx + 8, cx, cx - 8, cx - 17),
                    intArrayOf(baseY - 7, baseY - 7, y + 24, y + 19, y + 24, y + 19, y + 24),
                    7
                )
                fillAndStroke(body)
                g.color = outline
                g.stroke = BasicStroke(3.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
                g.drawLine(cx, y + 7, cx, y + 20)
                g.drawLine(cx - 6, y + 12, cx + 6, y + 12)
                g.stroke = BasicStroke(2.2f)
                fillAndStroke(base)
            }
        }
    }

    // ==================== 2. /battleship (8x8 Naval Sonar + Smart Hunt/Target AI) ====================

    internal data class Ship(val name: String, val cells: List<Pair<Int, Int>>) {
        fun isSunk(hits: Set<Pair<Int, Int>>): Boolean = cells.all { it in hits }
    }

    internal data class BattleshipSession(
        val ownerId: Long,
        val ownerName: String,
        val playerShips: List<Ship>,
        val aiShips: List<Ship>,
        val playerShots: MutableSet<Pair<Int, Int>> = linkedSetOf(),
        val aiShots: MutableSet<Pair<Int, Int>> = linkedSetOf(),
        val aiTargetQueue: ArrayDeque<Pair<Int, Int>> = ArrayDeque(),
        var lastLog: String = "Enemy fleet detected! Fire at coordinates `A1`–`H8`.",
        var winner: String? = null,
        var restarted: Boolean = false
    ) {
        val playerShipCells: Set<Pair<Int, Int>> = playerShips.flatMap { it.cells }.toSet()
        val aiShipCells: Set<Pair<Int, Int>> = aiShips.flatMap { it.cells }.toSet()
    }

    private val battleshipSessions = FunSessionStore<BattleshipSession>()

    internal fun generateRandomFleet(): List<Ship> {
        val specs = listOf("Carrier" to 4, "Battleship" to 3, "Cruiser" to 3, "Submarine" to 2, "Destroyer" to 2)
        val occupied = mutableSetOf<Pair<Int, Int>>()
        val ships = mutableListOf<Ship>()
        val rng = ThreadLocalRandom.current()
        for ((name, len) in specs) {
            var placed = false
            for (attempt in 0 until 200) {
                val horiz = rng.nextBoolean()
                val r = rng.nextInt(if (horiz) 8 else 9 - len)
                val c = rng.nextInt(if (horiz) 9 - len else 8)
                val cells = (0 until len).map { k -> if (horiz) r to (c + k) else (r + k) to c }
                if (cells.none { it in occupied }) {
                    occupied += cells
                    ships += Ship(name, cells)
                    placed = true
                    break
                }
            }
            check(placed) { "Failed to place fleet ship $name" }
        }
        return ships
    }

    internal fun fireBattleshipSalvo(s: BattleshipSession, r: Int, c: Int): String? {
        if (s.winner != null) return "This Battleship game is already over!"
        if (r !in 0..7 || c !in 0..7) return "Coordinates must be between `A1` and `H8`."
        if (r to c in s.playerShots) return "You already fired at `${'A' + c}${r + 1}`!"

        s.playerShots += r to c
        val coordLabel = "${'A' + c}${r + 1}"
        val pHit = (r to c) in s.aiShipCells
        val sunkEnemy = if (pHit) s.aiShips.firstOrNull { (r to c) in it.cells && it.isSunk(s.playerShots) } else null
        val pNote = when {
            sunkEnemy != null -> "🔥 **DIRECT HIT & SUNK** enemy **${sunkEnemy.name}** at `$coordLabel`!"
            pHit -> "💥 **HIT** at `$coordLabel`!"
            else -> "🌊 Miss at `$coordLabel`."
        }

        if (s.aiShips.all { it.isSunk(s.playerShots) }) {
            s.winner = "player"
            s.lastLog = "$pNote\n\n🏆 **VICTORY!** You sank the entire enemy fleet in **${s.playerShots.size}** shots!"
            return null
        }

        // Smart Hunt/Target AI fires back
        var aiTarget: Pair<Int, Int>? = null
        while (s.aiTargetQueue.isNotEmpty()) {
            val cand = s.aiTargetQueue.removeFirst()
            if (cand.first in 0..7 && cand.second in 0..7 && cand !in s.aiShots) {
                aiTarget = cand
                break
            }
        }
        if (aiTarget == null) {
            val untargeted = mutableListOf<Pair<Int, Int>>()
            val parity = mutableListOf<Pair<Int, Int>>()
            for (rr in 0..7) for (cc in 0..7) {
                if (rr to cc !in s.aiShots) {
                    untargeted += rr to cc
                    if ((rr + cc) % 2 == 0) parity += rr to cc
                }
            }
            val pool = parity.ifEmpty { untargeted }
            if (pool.isEmpty()) {
                s.lastLog = pNote
                return null
            }
            aiTarget = pool[ThreadLocalRandom.current().nextInt(pool.size)]
        }

        s.aiShots += aiTarget
        val aiCoord = "${'A' + aiTarget.second}${aiTarget.first + 1}"
        val aiHit = aiTarget in s.playerShipCells
        if (aiHit) {
            for ((dr, dc) in listOf(-1 to 0, 1 to 0, 0 to -1, 0 to 1).shuffled()) {
                val adj = (aiTarget.first + dr) to (aiTarget.second + dc)
                if (adj.first in 0..7 && adj.second in 0..7 && adj !in s.aiShots) {
                    s.aiTargetQueue.addFirst(adj)
                }
            }
        }
        val sunkMine = if (aiHit) s.playerShips.firstOrNull { aiTarget in it.cells && it.isSunk(s.aiShots) } else null
        val aiNote = when {
            sunkMine != null -> "☠️ Enemy fired at `$aiCoord` and **SANK your ${sunkMine.name}**!"
            aiHit -> "🔥 Enemy **HIT** your fleet at `$aiCoord`!"
            else -> "🛡️ Enemy missed at `$aiCoord`."
        }

        if (s.playerShips.all { it.isSunk(s.aiShots) }) {
            s.winner = "ai"
            s.lastLog = "$pNote\n$aiNote\n\n💀 **DEFEAT!** Enemy fleet wiped out your ships."
        } else {
            s.lastLog = "$pNote\n$aiNote"
        }
        return null
    }

    fun handleBattleshipSlash(event: SlashCommandInteractionEvent) {
        val session = BattleshipSession(
            ownerId = event.user.idLong,
            ownerName = event.user.effectiveName,
            playerShips = generateRandomFleet(),
            aiShips = generateRandomFleet()
        )
        val sid = battleshipSessions.create(session)
        val (embed, png, row) = buildBattleshipView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "battleship.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildBattleshipView(
        sid: String,
        s: BattleshipSession
    ): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val png = renderBattleshipRadar(s)
        val myAlive = s.playerShips.count { !it.isSunk(s.aiShots) }
        val enemyAlive = s.aiShips.count { !it.isSunk(s.playerShots) }
        val eb = EmbedBuilder()
            .setColor(
                when (s.winner) {
                    "player" -> FunCanvasRenderer.ACCENT_GREEN
                    "ai" -> FunCanvasRenderer.ACCENT_RED
                    else -> Color(16, 185, 129)
                }
            )
            .setTitle(FunTextUtils.truncate("🚢 Battleship Sonar — ${s.ownerName}", 250))
            .setDescription(FunTextUtils.sanitizeMentions(s.lastLog))
            .addField("Your Ships Remaining", "**$myAlive / ${s.playerShips.size}**", true)
            .addField("Enemy Ships Remaining", "**$enemyAlive / ${s.aiShips.size}**", true)
            .addField("Shots Fired", "${s.playerShots.size}", true)
            .setImage("attachment://battleship.png")
            .setFooter("Left: Your Fleet • Right: Enemy Radar (Fire at A1–H8)")

        val row = if (s.winner != null) {
            ActionRow.of(Button.primary("fun:bship:new:$sid", "Play Again 🚢"))
        } else {
            ActionRow.of(
                Button.danger("fun:bship:fire:$sid", "🎯 Fire Coordinates"),
                Button.secondary("fun:bship:auto:$sid", "⚡ Random Shot"),
                Button.secondary("fun:bship:quit:$sid", "Surrender")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun renderBattleshipRadar(s: BattleshipSession): ByteArray {
        val width = 760
        val height = 400
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(7, 20, 26), Color(10, 30, 38))

        fun drawGrid(originX: Int, originY: Int, title: String, ships: List<Ship>, shots: Set<Pair<Int, Int>>, revealShips: Boolean) {
            val cell = 36
            FunCanvasRenderer.drawCenteredText(g, title, originX + cell * 4, originY - 26, FunCanvasRenderer.sansBold(16), FunCanvasRenderer.ACCENT_CYAN)
            val shipSet = ships.flatMap { it.cells }.toSet()
            val sunkCells = ships.filter { it.isSunk(shots) }.flatMap { it.cells }.toSet()

            for (i in 0..7) {
                FunCanvasRenderer.drawCenteredText(g, "${'A' + i}", originX + i * cell + cell / 2, originY - 8, FunCanvasRenderer.monoBold(12), FunCanvasRenderer.TEXT_MUTED)
                FunCanvasRenderer.drawCenteredText(g, "${i + 1}", originX - 14, originY + i * cell + cell / 2, FunCanvasRenderer.monoBold(12), FunCanvasRenderer.TEXT_MUTED)
            }

            for (r in 0..7) {
                for (c in 0..7) {
                    val x = originX + c * cell
                    val y = originY + r * cell
                    val pos = r to c
                    val isShip = pos in shipSet
                    val isShot = pos in shots
                    val bg = when {
                        pos in sunkCells -> Color(127, 29, 29)
                        isShot && isShip -> Color(185, 28, 28)
                        isShip && revealShips -> Color(55, 75, 96)
                        else -> Color(11, 44, 58)
                    }
                    g.color = bg
                    g.fillRect(x, y, cell, cell)
                    g.color = Color(28, 86, 102)
                    g.stroke = BasicStroke(1f)
                    g.drawRect(x, y, cell, cell)

                    if (isShot && isShip) {
                        g.color = FunCanvasRenderer.ACCENT_ORANGE
                        g.fillOval(x + 9, y + 9, cell - 18, cell - 18)
                        g.color = FunCanvasRenderer.ACCENT_GOLD
                        g.fillOval(x + 14, y + 14, cell - 28, cell - 28)
                    } else if (isShot) {
                        g.color = Color(148, 163, 184, 190)
                        g.fillOval(x + 13, y + 13, cell - 26, cell - 26)
                    }
                }
            }
        }

        drawGrid(52, 68, "YOUR FLEET", s.playerShips, s.aiShots, revealShips = true)
        drawGrid(426, 68, "ENEMY RADAR", s.aiShips, s.playerShots, revealShips = s.winner != null)

        FunCanvasRenderer.drawCenteredText(g, "🟠 HIT   •   🔴 SUNK   •   ⚪ MISS   •   ⬜ YOUR SHIP", width / 2, height - 18, FunCanvasRenderer.sansPlain(12), FunCanvasRenderer.TEXT_MUTED)
        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== 3. /tictactoe (Instant Button 3x3 + Unbeatable Minimax AI) ====================

    internal class TicTacToeBoard {
        val cells = IntArray(9) // 0=empty, 1=X, 2=O

        fun winner(): Int {
            val lines = arrayOf(
                intArrayOf(0, 1, 2), intArrayOf(3, 4, 5), intArrayOf(6, 7, 8),
                intArrayOf(0, 3, 6), intArrayOf(1, 4, 7), intArrayOf(2, 5, 8),
                intArrayOf(0, 4, 8), intArrayOf(2, 4, 6)
            )
            for (l in lines) {
                val v = cells[l[0]]
                if (v != 0 && v == cells[l[1]] && v == cells[l[2]]) return v
            }
            return if (cells.none { it == 0 }) 3 else 0
        }

        fun bestAiMove(aiPlayer: Int, hard: Boolean): Int {
            val empty = (0..8).filter { cells[it] == 0 }
            if (empty.isEmpty()) return -1
            if (!hard && ThreadLocalRandom.current().nextInt(100) < 40) {
                return empty[ThreadLocalRandom.current().nextInt(empty.size)]
            }
            var bestScore = Int.MIN_VALUE
            var bestIdx = empty.first()
            for (idx in empty) {
                cells[idx] = aiPlayer
                val score = minimax(maximizing = false, aiPlayer = aiPlayer, depth = 0)
                cells[idx] = 0
                if (score > bestScore) {
                    bestScore = score; bestIdx = idx
                }
            }
            return bestIdx
        }

        private fun minimax(maximizing: Boolean, aiPlayer: Int, depth: Int): Int {
            val w = winner()
            if (w == aiPlayer) return 10 - depth
            if (w == 3 - aiPlayer) return depth - 10
            if (w == 3) return 0
            val human = 3 - aiPlayer
            return if (maximizing) {
                var best = Int.MIN_VALUE
                for (i in 0..8) if (cells[i] == 0) {
                    cells[i] = aiPlayer
                    best = max(best, minimax(false, aiPlayer, depth + 1))
                    cells[i] = 0
                }
                best
            } else {
                var best = Int.MAX_VALUE
                for (i in 0..8) if (cells[i] == 0) {
                    cells[i] = human
                    best = min(best, minimax(true, aiPlayer, depth + 1))
                    cells[i] = 0
                }
                best
            }
        }
    }

    private data class TicTacToeSession(
        val board: TicTacToeBoard = TicTacToeBoard(),
        val xId: Long,
        val xName: String,
        val oId: Long?,
        val oName: String,
        val hardAi: Boolean,
        var currentTurn: Int = 1,
        var rematched: Boolean = false
    )

    private val tttSessions = FunSessionStore<TicTacToeSession>()

    fun handleTicTacToeSlash(event: SlashCommandInteractionEvent) {
        val opp = event.getOption("opponent")?.asUser
        val hard = (event.getOption("difficulty")?.asString ?: "hard") == "hard"
        if (opp != null && opp.idLong == event.user.idLong) {
            event.reply("Challenge a friend or omit `opponent` to face the AI!").setEphemeral(true).queue()
            return
        }
        val vsBot = opp == null || opp.isBot
        val session = TicTacToeSession(
            xId = event.user.idLong,
            xName = event.user.effectiveName,
            oId = if (vsBot) null else opp.idLong,
            oName = if (vsBot) (if (hard) "Unbeatable Bot" else "Casual Bot") else opp.effectiveName,
            hardAi = hard
        )
        val sid = tttSessions.create(session)
        val (embed, rows) = buildTttView(sid, session)
        event.replyEmbeds(embed).addComponents(rows).setAllowedMentions(emptyList()).queue()
    }

    private fun buildTttView(sid: String, s: TicTacToeSession): Pair<net.dv8tion.jda.api.entities.MessageEmbed, List<ActionRow>> = synchronized(s) {
        val w = s.board.winner()
        val desc = when (w) {
            1 -> "🏆 ❌ **${s.xName}** wins!"
            2 -> "🏆 ⭕ **${s.oName}** wins!"
            3 -> "🤝 **It's a tie!**"
            else -> "Current turn: " + if (s.currentTurn == 1) "❌ **${s.xName}**" else "⭕ **${s.oName}**"
        }
        val eb = EmbedBuilder()
            .setColor(when (w) { 1 -> Color(59, 130, 246); 2 -> Color(239, 68, 68); 3 -> Color(148, 163, 184); else -> Color(99, 102, 241) })
            .setTitle(FunTextUtils.truncate("❌ ${s.xName}  vs  ⭕ ${s.oName}", 250))
            .setDescription(FunTextUtils.sanitizeMentions(desc))

        val rows = mutableListOf<ActionRow>()
        for (r in 0..2) {
            val btns = (0..2).map { c ->
                val idx = r * 3 + c
                when (s.board.cells[idx]) {
                    1 -> Button.primary("fun:ttt:cell:$sid:$idx", "X").asDisabled()
                    2 -> Button.danger("fun:ttt:cell:$sid:$idx", "O").asDisabled()
                    else -> Button.secondary("fun:ttt:cell:$sid:$idx", "·").withDisabled(w != 0)
                }
            }
            rows += ActionRow.of(btns)
        }
        if (w != 0) {
            rows += ActionRow.of(Button.success("fun:ttt:rematch:$sid", "Rematch 🔁"))
        }
        eb.build() to rows
    }

    // ==================== 4. /memory (4x4 Interactive Button Memory Match) ====================

    private val MEMORY_EMOJIS = listOf("🚀", "🦊", "🎸", "🍕", "💎", "🌋", "🐙", "🎲")

    private data class MemorySession(
        val p1Id: Long,
        val p1Name: String,
        val p2Id: Long?,
        val p2Name: String?,
        val deck: List<String>, // 16 shuffled emojis (8 pairs)
        val matched: MutableSet<Int> = mutableSetOf(),
        val flipped: MutableList<Int> = mutableListOf(),
        var turn: Int = 1,
        var p1Score: Int = 0,
        var p2Score: Int = 0,
        var moves: Int = 0,
        var restarted: Boolean = false,
        var note: String = "Flip two cards to find matching pairs!"
    ) {
        val finished: Boolean get() = matched.size >= 16
    }

    private val memorySessions = FunSessionStore<MemorySession>()

    fun handleMemorySlash(event: SlashCommandInteractionEvent) {
        val opp = event.getOption("opponent")?.asUser?.takeIf { !it.isBot && it.idLong != event.user.idLong }
        val deck = (MEMORY_EMOJIS + MEMORY_EMOJIS).shuffled()
        val session = MemorySession(
            p1Id = event.user.idLong,
            p1Name = event.user.effectiveName,
            p2Id = opp?.idLong,
            p2Name = opp?.effectiveName,
            deck = deck
        )
        val sid = memorySessions.create(session)
        val (embed, rows) = buildMemoryView(sid, session)
        event.replyEmbeds(embed).addComponents(rows).setAllowedMentions(emptyList()).queue()
    }

    private fun buildMemoryView(sid: String, s: MemorySession): Pair<net.dv8tion.jda.api.entities.MessageEmbed, List<ActionRow>> = synchronized(s) {
        val title = if (s.p2Name != null) "🧠 Memory Match — ${s.p1Name} vs ${s.p2Name}" else "🧠 Memory Match — ${s.p1Name}"
        val scoreLine = if (s.p2Name != null) {
            "**${s.p1Name}**: ${s.p1Score} pairs  •  **${s.p2Name}**: ${s.p2Score} pairs" +
                if (!s.finished) "\nTurn: **${if (s.turn == 1) s.p1Name else s.p2Name}**" else ""
        } else {
            "Pairs found: **${s.matched.size / 2}/8** • Moves: **${s.moves}**"
        }
        val eb = EmbedBuilder()
            .setColor(if (s.finished) FunCanvasRenderer.ACCENT_GREEN else Color(168, 85, 247))
            .setTitle(FunTextUtils.truncate(title, 250))
            .setDescription(FunTextUtils.sanitizeMentions("$scoreLine\n\n${s.note}"))

        val rows = mutableListOf<ActionRow>()
        for (r in 0..3) {
            val btns = (0..3).map { c ->
                val idx = r * 4 + c
                when {
                    idx in s.matched -> Button.success("fun:mem:flip:$sid:$idx", s.deck[idx]).asDisabled()
                    idx in s.flipped -> Button.primary("fun:mem:flip:$sid:$idx", s.deck[idx]).asDisabled()
                    else -> Button.secondary("fun:mem:flip:$sid:$idx", "?").withDisabled(s.finished)
                }
            }
            rows += ActionRow.of(btns)
        }
        rows += ActionRow.of(
            Button.primary("fun:mem:new:$sid", if (s.finished) "Play Again 🔁" else "Restart Board")
        )
        eb.build() to rows
    }

    // ==================== 5. /anagram (Scrambled Scrabble Tile Challenge + Live Dictionary Hint) ====================

    private val ANAGRAM_WORDS = listOf(
        "ALGORITHM", "LABYRINTH", "SPECTRUM", "ASTRONAUT", "CHAMELEON", "CROISSANT", "AVALANCHE",
        "PENDULUM", "SYMPHONY", "ECLIPSE", "MONOLITH", "PARADOX", "VOLCANO", "TSUNAMI", "COMPASS",
        "PHANTOM", "NEBULA", "QUASAR", "KINETIC", "HORIZON", "MIRAGE", "COBALT", "SAPPHIRE",
        "EMERALD", "CRYSTAL", "VORTEX", "ZENITH", "CATALYST", "OBSIDIAN", "ALCHEMY", "CYBORG",
        "GALAXY", "MYSTERY", "ODYSSEY", "ORBITAL", "PHOENIX", "QUANTUM", "REACTOR", "SOLSTICE",
        "TEMPEST", "VANGUARD", "WHISPER", "CHRONICLE", "VELOCITY", "FRACTAL", "SERENITY", "EQUINOX",
        "ORIGAMI", "ESPRESSO", "TIRAMISU", "PLATYPUS", "NARWHAL", "PENGUIN", "OCTOPUS", "FLAMINGO",
        "COMPILER", "TERMINAL", "PROTOCOL", "DATABASE", "KEYBOARD", "MAINFRAME", "FIREWALL", "SPECTRUM",
        "TREASURE", "FORTRESS", "CITADEL", "GRIFFIN", "PEGASUS", "CENTAUR", "VALKYRIE", "SAMURAI",
        "GLACIER", "CANYON", "SAVANNA", "MONSOON", "CYCLONE", "METEOR", "ASTEROID", "SATELLITE"
    ).distinct()

    private data class AnagramSession(
        val ownerId: Long,
        var answer: String,
        var scrambled: String,
        var startedAtMs: Long,
        var streak: Int = 0,
        var hintText: String? = null,
        var loadingHint: Boolean = false,
        var solved: Boolean = false,
        var lastStatus: String = "Unscramble the wooden tiles below!"
    )

    private val anagramSessions = FunSessionStore<AnagramSession>()

    internal fun scrambleWord(word: String): String {
        if (word.length <= 1 || word.toSet().size <= 1) return word
        val chars = word.toMutableList()
        for (attempt in 0 until 20) {
            chars.shuffle()
            val candidate = chars.joinToString("")
            if (candidate != word) return candidate
        }
        val rev = word.reversed()
        if (rev != word) return rev
        val fallback = word.toCharArray()
        val swapIdx = (1 until fallback.size).first { fallback[it] != fallback[0] }
        val tmp = fallback[0]
        fallback[0] = fallback[swapIdx]
        fallback[swapIdx] = tmp
        return String(fallback)
    }

    fun handleAnagramSlash(event: SlashCommandInteractionEvent) {
        val word = ANAGRAM_WORDS[ThreadLocalRandom.current().nextInt(ANAGRAM_WORDS.size)]
        val session = AnagramSession(event.user.idLong, word, scrambleWord(word), System.currentTimeMillis())
        val sid = anagramSessions.create(session)
        val (embed, png, row) = buildAnagramView(sid, session)
        event.replyEmbeds(embed)
            .addFiles(FileUpload.fromData(png, "anagram.png"))
            .addComponents(row)
            .setAllowedMentions(emptyList())
            .queue()
    }

    private fun buildAnagramView(sid: String, s: AnagramSession): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> = synchronized(s) {
        val png = renderScrabbleTiles(if (s.solved) s.answer else s.scrambled, s.solved, s.streak)
        val eb = EmbedBuilder()
            .setColor(if (s.solved) FunCanvasRenderer.ACCENT_GREEN else Color(217, 119, 6))
            .setTitle(if (s.solved) "🎉 Solved: ${s.answer}!" else "🔤 Unscramble the Word (${s.answer.length} letters)")
            .setDescription(FunTextUtils.sanitizeMentions(s.lastStatus))
            .setImage("attachment://anagram.png")
            .setFooter("Streak: ${s.streak} • Anyone in chat can guess!")
        s.hintText?.let { eb.addField("📖 Dictionary Hint", FunTextUtils.truncate(FunTextUtils.sanitizeMentions(it), 600), false) }

        val row = if (s.solved) {
            ActionRow.of(Button.primary("fun:anagram:next:$sid", "Next Word ▶"))
        } else {
            ActionRow.of(
                Button.primary("fun:anagram:guess:$sid", "💡 Guess Word"),
                Button.secondary("fun:anagram:shuffle:$sid", "🔀 Reshuffle"),
                Button.secondary("fun:anagram:hint:$sid", "📖 Dictionary Hint").withDisabled(s.hintText != null),
                Button.danger("fun:anagram:reveal:$sid", "Reveal")
            )
        }
        Triple(eb.build(), png, row)
    }

    internal fun renderScrabbleTiles(letters: String, solved: Boolean, streak: Int): ByteArray {
        val tileSize = 62
        val gap = 10
        val width = max(560, letters.length * (tileSize + gap) + 56)
        val height = 190
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(20, 24, 36), Color(32, 26, 22))

        val title = if (solved) "SOLVED!  •  STREAK: $streak" else "UNSCRAMBLE THESE TILES  •  STREAK: $streak"
        FunCanvasRenderer.drawCenteredText(g, title, width / 2, 34, FunCanvasRenderer.sansBold(15), if (solved) FunCanvasRenderer.ACCENT_GREEN else FunCanvasRenderer.ACCENT_GOLD)

        val points = mapOf(
            'A' to 1, 'E' to 1, 'I' to 1, 'O' to 1, 'U' to 1, 'L' to 1, 'N' to 1, 'S' to 1, 'T' to 1, 'R' to 1,
            'D' to 2, 'G' to 2, 'B' to 3, 'C' to 3, 'M' to 3, 'P' to 3, 'F' to 4, 'H' to 4, 'V' to 4, 'W' to 4, 'Y' to 4,
            'K' to 5, 'J' to 8, 'X' to 8, 'Q' to 10, 'Z' to 10
        )

        val totalW = letters.length * tileSize + (letters.length - 1) * gap
        val startX = (width - totalW) / 2
        val tileY = 66
        // Wooden rack ledge
        FunCanvasRenderer.drawRoundedCard(g, startX - 14, tileY + tileSize - 6, totalW + 28, 22, 8, Color(92, 58, 30), Color(138, 92, 50), 1.5f)

        letters.forEachIndexed { idx, ch ->
            val tx = startX + idx * (tileSize + gap)
            val tileBg = if (solved) Color(220, 252, 231) else Color(244, 226, 186)
            val tileBorder = if (solved) FunCanvasRenderer.ACCENT_GREEN else Color(176, 140, 84)
            FunCanvasRenderer.drawRoundedCard(g, tx, tileY, tileSize, tileSize, 10, tileBg, tileBorder, 2.2f)
            FunCanvasRenderer.drawCenteredText(g, ch.toString(), tx + tileSize / 2 - 2, tileY + tileSize / 2 - 2, FunCanvasRenderer.sansBold(34), Color(36, 26, 16))
            val pts = points[ch] ?: 1
            FunCanvasRenderer.drawCenteredText(g, pts.toString(), tx + tileSize - 11, tileY + tileSize - 10, FunCanvasRenderer.monoBold(12), Color(96, 70, 40))
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== Component Routers ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        if (parts.size < 4) return
        when (parts[1]) {
            "chess" -> handleChessButton(event, parts[2], parts[3])
            "bship" -> handleBattleshipButton(event, parts[2], parts[3])
            "ttt" -> handleTttButton(event, parts)
            "mem" -> handleMemoryButton(event, parts)
            "anagram" -> handleAnagramButton(event, parts[2], parts[3])
        }
    }

    private fun handleChessButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val s = chessSessions.get(sid)
        if (s == null) {
            event.reply("This Chess match expired. Start a new one with `/chess`!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "rematch" -> {
                if (event.user.idLong != s.whiteId && event.user.idLong != s.blackId) {
                    event.reply("Only players in this Chess match can start a rematch — run `/chess` to start yours!").setEphemeral(true).queue()
                    return
                }
                val rejectMsg = synchronized(s) {
                    when {
                        !s.finished -> "This Chess match is still in progress!"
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
                val fresh = ChessSession(whiteId = s.whiteId, whiteName = s.whiteName, blackId = s.blackId, blackName = s.blackName, botDepth = s.botDepth)
                val newSid = chessSessions.create(fresh)
                val (embed, png, row) = buildChessView(newSid, fresh)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "chess.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "legal" -> {
                val moves = synchronized(s) {
                    if (s.finished || s.thinking) emptyList() else s.game.legalMoves().map { it.toUci() }
                }
                val msg = if (moves.isEmpty()) "No legal moves available right now."
                else "**Legal moves (${moves.size}):**\n`${FunTextUtils.truncate(moves.joinToString(", "), 1800)}`"
                event.reply(msg).setEphemeral(true).queue()
            }
            "resign" -> {
                if (event.user.idLong != s.whiteId && event.user.idLong != s.blackId) {
                    event.reply("Only players in this chess match can resign.").setEphemeral(true).queue()
                    return
                }
                val reject = synchronized(s) {
                    when {
                        s.finished -> "This Chess match has already ended!"
                        s.thinking -> "Wait a moment for the Chess Bot to finish moving."
                        else -> {
                            s.finished = true
                            val winnerName = if (event.user.idLong == s.whiteId) s.blackName else s.whiteName
                            s.resultText = "🏳️ **${event.user.effectiveName}** resigned — 🏆 **$winnerName** wins!"
                            null
                        }
                    }
                }
                if (reject != null) {
                    event.reply(reject).setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildChessView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "chess.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "move" -> {
                val reject = synchronized(s) {
                    val expectedId = if (s.game.whiteToMove) s.whiteId else s.blackId
                    when {
                        s.finished -> "This Chess match is already over!"
                        s.thinking -> "The Chess Bot is still thinking…"
                        expectedId == null || event.user.idLong != expectedId -> "It's not your turn!"
                        else -> null
                    }
                }
                if (reject != null) {
                    event.reply(reject).setEphemeral(true).queue()
                    return
                }
                val modal = Modal.create("fun:chess:movemodal:$sid", "Enter Your Chess Move")
                    .addComponents(
                        Label.of(
                            "Move (e.g. e2e4, e4, Nf3, O-O)",
                            TextInput.create("move", TextInputStyle.SHORT)
                                .setPlaceholder("e2e4 or Nf3")
                                .setMinLength(2)
                                .setMaxLength(8)
                                .setRequired(true)
                                .build()
                        )
                    )
                    .build()
                event.replyModal(modal).queue()
            }
        }
    }

    private fun handleBattleshipButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val s = battleshipSessions.get(sid)
        if (s == null) {
            event.reply("This Battleship radar expired. Run `/battleship` again!").setEphemeral(true).queue()
            return
        }
        if (action == "new") {
            val rejectMsg = synchronized(s) {
                when {
                    s.winner == null && event.user.idLong != s.ownerId -> "Only the Admiral who started this active Battleship game can restart it!"
                    s.restarted -> "A new Battleship game was already started!"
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
            val fresh = BattleshipSession(event.user.idLong, event.user.effectiveName, generateRandomFleet(), generateRandomFleet())
            val newSid = battleshipSessions.create(fresh)
            val (embed, png, row) = buildBattleshipView(newSid, fresh)
            event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "battleship.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            return
        }
        if (event.user.idLong != s.ownerId) {
            event.reply("Only the Admiral who started this Battleship game can fire! Run `/battleship` to play.").setEphemeral(true).queue()
            return
        }
        when (action) {
            "quit" -> {
                val alreadyOver = synchronized(s) {
                    if (s.winner != null) true else {
                        s.winner = "ai"
                        s.lastLog = "🏳️ You surrendered — enemy fleet positions revealed on radar!"
                        false
                    }
                }
                if (alreadyOver) {
                    event.reply("This Battleship game is already over!").setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildBattleshipView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "battleship.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "auto" -> {
                val err = synchronized(s) {
                    if (s.winner != null) {
                        "This Battleship game is already over!"
                    } else {
                        val untargeted = mutableListOf<Pair<Int, Int>>()
                        for (r in 0..7) for (c in 0..7) if (r to c !in s.playerShots) untargeted += r to c
                        if (untargeted.isEmpty()) {
                            "There are no untargeted coordinates left!"
                        } else {
                            val pick = untargeted[ThreadLocalRandom.current().nextInt(untargeted.size)]
                            fireBattleshipSalvo(s, pick.first, pick.second)
                        }
                    }
                }
                if (err != null) {
                    event.reply(err).setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildBattleshipView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "battleship.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "fire" -> {
                val alreadyOver = synchronized(s) { s.winner != null }
                if (alreadyOver) {
                    event.reply("This Battleship game is already over! Click **Play Again**.").setEphemeral(true).queue()
                    return
                }
                val modal = Modal.create("fun:bship:firemodal:$sid", "Fire Naval Salvo")
                    .addComponents(
                        Label.of(
                            "Target coordinate (A1 to H8)",
                            TextInput.create("coord", TextInputStyle.SHORT)
                                .setPlaceholder("e.g. D4")
                                .setMinLength(2)
                                .setMaxLength(3)
                                .setRequired(true)
                                .build()
                        )
                    )
                    .build()
                event.replyModal(modal).queue()
            }
        }
    }

    private fun handleTttButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val s = tttSessions.get(sid)
        if (s == null) {
            event.reply("This Tic-Tac-Toe match expired. Run `/tictactoe`!").setEphemeral(true).queue()
            return
        }
        if (action == "rematch") {
            if (event.user.idLong != s.xId && event.user.idLong != s.oId) {
                event.reply("Only players in this Tic-Tac-Toe match can start a rematch — run `/tictactoe` to start yours!").setEphemeral(true).queue()
                return
            }
            val rejectMsg = synchronized(s) {
                when {
                    s.board.winner() == 0 -> "This Tic-Tac-Toe game is still in progress!"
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
            val fresh = TicTacToeSession(xId = s.xId, xName = s.xName, oId = s.oId, oName = s.oName, hardAi = s.hardAi)
            val newSid = tttSessions.create(fresh)
            val (embed, rows) = buildTttView(newSid, fresh)
            event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
            return
        }
        val idx = parts.getOrNull(4)?.toIntOrNull() ?: return
        var reject: String? = null
        synchronized(s) {
            if (s.board.winner() != 0) {
                reject = "This Tic-Tac-Toe game is already over! Click **Rematch**."
                return@synchronized
            }
            val expected = if (s.currentTurn == 1) s.xId else s.oId
            if (expected == null || event.user.idLong != expected) {
                reject = "It's not your turn!"
                return@synchronized
            }
            if (idx !in 0..8 || s.board.cells[idx] != 0) {
                reject = "That square is already taken!"
                return@synchronized
            }
            s.board.cells[idx] = s.currentTurn
            if (s.board.winner() == 0) {
                if (s.oId == null) {
                    val aiMove = s.board.bestAiMove(aiPlayer = 2, hard = s.hardAi)
                    if (aiMove >= 0) s.board.cells[aiMove] = 2
                } else {
                    s.currentTurn = 3 - s.currentTurn
                }
            }
        }
        if (reject != null) {
            event.reply(reject).setEphemeral(true).queue()
            return
        }
        val (embed, rows) = buildTttView(sid, s)
        event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
    }

    private fun handleMemoryButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val s = memorySessions.get(sid)
        if (s == null) {
            event.reply("This Memory Match board expired. Run `/memory`!").setEphemeral(true).queue()
            return
        }
        if (action == "new") {
            val rejectMsg = synchronized(s) {
                when {
                    !s.finished && event.user.idLong != s.p1Id && event.user.idLong != s.p2Id ->
                        "Only players in this Memory Match can restart an active board! Run `/memory` to start yours."
                    s.restarted -> "A new Memory Match board was already started!"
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
            val fresh = MemorySession(s.p1Id, s.p1Name, s.p2Id, s.p2Name, (MEMORY_EMOJIS + MEMORY_EMOJIS).shuffled())
            val newSid = memorySessions.create(fresh)
            val (embed, rows) = buildMemoryView(newSid, fresh)
            event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
            return
        }
        val idx = parts.getOrNull(4)?.toIntOrNull() ?: return
        var reject: String? = null
        synchronized(s) {
            if (s.finished) {
                reject = "This Memory Match is already finished! Click **Play Again**."
                return@synchronized
            }
            if (s.p2Id != null) {
                val expected = if (s.turn == 1) s.p1Id else s.p2Id
                if (event.user.idLong != expected) {
                    reject = "It's not your turn!"
                    return@synchronized
                }
            } else if (event.user.idLong != s.p1Id) {
                reject = "Start your own Memory board with `/memory`!"
                return@synchronized
            }
            if (idx !in 0..15 || idx in s.matched || idx in s.flipped) {
                reject = "That card is already flipped!"
                return@synchronized
            }

            // If 2 non-matching cards were visible from the previous attempt, flip them face-down first
            if (s.flipped.size >= 2) s.flipped.clear()
            s.flipped += idx

            if (s.flipped.size == 2) {
                s.moves += 1
                val a = s.flipped[0]; val b = s.flipped[1]
                if (s.deck[a] == s.deck[b]) {
                    s.matched += a; s.matched += b
                    s.flipped.clear()
                    if (s.turn == 1) s.p1Score += 1 else s.p2Score += 1
                    s.note = if (s.finished) {
                        val winText = if (s.p2Name == null) "🏆 Board cleared in **${s.moves}** moves!"
                        else if (s.p1Score > s.p2Score) "🏆 **${s.p1Name}** wins ${s.p1Score}–${s.p2Score}!"
                        else if (s.p2Score > s.p1Score) "🏆 **${s.p2Name}** wins ${s.p2Score}–${s.p1Score}!"
                        else "🤝 Tied 4–4!"
                        winText
                    } else "✅ Matched ${s.deck[a]}! Go again!"
                } else {
                    s.note = "❌ ${s.deck[a]} ≠ ${s.deck[b]} — memorize them and flip your next card!"
                    if (s.p2Id != null) s.turn = 3 - s.turn
                }
            } else {
                s.note = "Flipped ${s.deck[idx]} — pick a second card!"
            }
        }
        if (reject != null) {
            event.reply(reject).setEphemeral(true).queue()
            return
        }
        val (embed, rows) = buildMemoryView(sid, s)
        event.editMessageEmbeds(embed).setComponents(rows).setAllowedMentions(emptyList()).queue()
    }

    private fun handleAnagramButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val s = anagramSessions.get(sid)
        if (s == null) {
            event.reply("This Anagram session expired. Run `/anagram`!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "next" -> {
                val started = synchronized(s) {
                    if (!s.solved) false else {
                        val candidates = ANAGRAM_WORDS.filterNot { it == s.answer }.ifEmpty { ANAGRAM_WORDS }
                        val word = candidates[ThreadLocalRandom.current().nextInt(candidates.size)]
                        s.answer = word
                        s.scrambled = scrambleWord(word)
                        s.startedAtMs = System.currentTimeMillis()
                        s.hintText = null
                        s.loadingHint = false
                        s.solved = false
                        s.lastStatus = "Fresh tiles! Unscramble this ${word.length}-letter word."
                        true
                    }
                }
                if (!started) {
                    event.reply("The next word has already started!").setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildAnagramView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "anagram.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "shuffle" -> {
                val alreadySolved = synchronized(s) {
                    if (s.solved) true else {
                        s.scrambled = scrambleWord(s.answer)
                        false
                    }
                }
                if (alreadySolved) {
                    event.reply("This word is already solved! Click **Next Word**.").setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildAnagramView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "anagram.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "reveal" -> {
                val alreadySolved = synchronized(s) {
                    if (s.solved) true else {
                        s.solved = true
                        s.streak = 0
                        s.lastStatus = "🏳️ Revealed by **${event.user.effectiveName}** — the word was **${s.answer}**!"
                        false
                    }
                }
                if (alreadySolved) {
                    event.reply("This word is already solved! Click **Next Word**.").setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildAnagramView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "anagram.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "hint" -> {
                val (targetWord, rejectMsg) = synchronized(s) {
                    when {
                        s.solved -> null to "This word is already solved!"
                        s.hintText != null -> null to "A dictionary hint is already displayed!"
                        s.loadingHint -> null to "Already fetching the dictionary hint…"
                        else -> {
                            s.loadingHint = true
                            s.answer to null
                        }
                    }
                }
                if (rejectMsg != null || targetWord == null) {
                    event.reply(rejectMsg ?: "Hint unavailable.").setEphemeral(true).queue()
                    return
                }
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val def = try {
                                val arr = FunHttpClient.getJsonArray(
                                    "https://api.dictionaryapi.dev/api/v2/entries/en/${targetWord.lowercase(Locale.ENGLISH)}",
                                    cacheTtlSeconds = 3600,
                                    timeoutSeconds = 5
                                )
                                val raw = arr.getObject(0).getArray("meanings").getObject(0).getArray("definitions").getObject(0).getString("definition", "")
                                raw.replace(Regex(Regex.escape(targetWord), RegexOption.IGNORE_CASE), "_____")
                                    .ifBlank { "Starts with **${targetWord.first()}** and ends with **${targetWord.last()}**." }
                            } catch (_: Exception) {
                                "Starts with **${targetWord.first()}** and ends with **${targetWord.last()}**."
                            }
                            synchronized(s) {
                                s.loadingHint = false
                                if (!s.solved && s.answer == targetWord) {
                                    s.hintText = def
                                }
                            }
                            val (embed, png, row) = buildAnagramView(sid, s)
                            event.hook.editOriginalEmbeds(embed).setFiles(FileUpload.fromData(png, "anagram.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
                        } catch (e: Exception) {
                            synchronized(s) { s.loadingHint = false }
                            event.hook.sendMessage("Couldn't load hint right now.").setEphemeral(true).queue()
                        }
                    }
                }, {
                    synchronized(s) { s.loadingHint = false }
                })
            }
            "guess" -> {
                val wordLen = synchronized(s) { if (s.solved) null else s.answer.length }
                if (wordLen == null) {
                    event.reply("This word is already solved! Click **Next Word**.").setEphemeral(true).queue()
                    return
                }
                val modal = Modal.create("fun:anagram:guessmodal:$sid", "Unscramble the Word")
                    .addComponents(
                        Label.of(
                            "Your $wordLen-letter guess",
                            TextInput.create("word", TextInputStyle.SHORT)
                                .setPlaceholder("Type the unscrambled word…")
                                .setMinLength(2)
                                .setMaxLength(20)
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
            "chess" -> {
                val sid = parts[3]
                val s = chessSessions.get(sid)
                if (s == null) {
                    event.reply("This Chess match is no longer active.").setEphemeral(true).queue()
                    return
                }
                val raw = event.getValue("move")?.asString?.trim().orEmpty()
                var reject: String? = null
                var needAiMove = false
                var playerMoveUci = ""
                var boardForAi: ChessGame? = null
                var preMoveBackup: ChessGame? = null
                synchronized(s) {
                    if (s.finished) {
                        reject = "This Chess match is no longer active."
                        return@synchronized
                    }
                    if (s.thinking) {
                        reject = "The Chess Bot is still thinking…"
                        return@synchronized
                    }
                    val expectedId = if (s.game.whiteToMove) s.whiteId else s.blackId
                    if (expectedId == null || event.user.idLong != expectedId) {
                        reject = "It's not your turn!"
                        return@synchronized
                    }
                    val mv = s.game.parseUserMove(raw)
                    if (mv == null) {
                        val safeRaw = FunTextUtils.truncate(FunTextUtils.sanitizeMentions(raw.replace("`", "'")), 20)
                        reject = "Illegal or unrecognized move `$safeRaw`. Try coordinate format like `e2e4`, `g1f3`, `O-O`, or click **Legal Moves**!"
                        return@synchronized
                    }
                    preMoveBackup = s.game.copy()
                    s.game.applyMoveUnchecked(mv)
                    playerMoveUci = mv.toUci()
                    s.game.moveHistory += playerMoveUci
                    val postMoves = s.game.legalMoves()
                    if (postMoves.isEmpty()) {
                        s.finished = true
                        s.resultText = if (s.game.isInCheck(s.game.whiteToMove)) {
                            val winner = if (s.game.whiteToMove) s.blackName else s.whiteName
                            "👑 **CHECKMATE!** **$winner** wins!"
                        } else "🤝 **STALEMATE!** It's a draw."
                    } else if (s.blackId == null && !s.game.whiteToMove) {
                        s.thinking = true
                        needAiMove = true
                        boardForAi = s.game.copy()
                    } else {
                        val checkNote = if (s.game.isInCheck(s.game.whiteToMove)) " ⚠️ **CHECK!**" else ""
                        s.resultText = "Last move: `$playerMoveUci`.$checkNote"
                    }
                }
                if (reject != null) {
                    event.reply(reject).setAllowedMentions(emptyList()).setEphemeral(true).queue()
                    return
                }
                fun restorePreMoveOnError() {
                    val backup = preMoveBackup ?: return
                    synchronized(s) {
                        if (!s.finished && s.thinking && !s.game.whiteToMove) {
                            for (r in 0..7) s.game.board[r] = backup.board[r].copyOf()
                            s.game.whiteToMove = backup.whiteToMove
                            s.game.whiteKingMoved = backup.whiteKingMoved
                            s.game.whiteRookAMoved = backup.whiteRookAMoved
                            s.game.whiteRookHMoved = backup.whiteRookHMoved
                            s.game.blackKingMoved = backup.blackKingMoved
                            s.game.blackRookAMoved = backup.blackRookAMoved
                            s.game.blackRookHMoved = backup.blackRookHMoved
                            s.game.enPassantTarget = backup.enPassantTarget
                            s.game.lastMove = backup.lastMove
                            if (s.game.moveHistory.isNotEmpty()) s.game.moveHistory.removeLast()
                        }
                        s.thinking = false
                    }
                }
                if (needAiMove && boardForAi != null) {
                    val snapshot = boardForAi
                    event.deferEdit().queue({
                        FunHttpClient.runAsync {
                            try {
                                val aiMv = snapshot.pickAiMove(s.botDepth)
                                synchronized(s) {
                                    if (!s.finished && aiMv != null) {
                                        s.game.applyMoveUnchecked(aiMv)
                                        s.game.moveHistory += aiMv.toUci()
                                        val afterAi = s.game.legalMoves()
                                        if (afterAi.isEmpty()) {
                                            s.finished = true
                                            s.resultText = if (s.game.isInCheck(true)) "👑 **CHECKMATE!** **${s.blackName}** wins!" else "🤝 **STALEMATE!**"
                                        } else {
                                            val checkNote = if (s.game.isInCheck(true)) " ⚠️ **CHECK!**" else ""
                                            s.resultText = "You played `$playerMoveUci` • Bot replied `${aiMv.toUci()}`.$checkNote"
                                        }
                                    }
                                    s.thinking = false
                                }
                                val (embed, png, row) = buildChessView(sid, s)
                                event.hook.editOriginalEmbeds(embed).setFiles(FileUpload.fromData(png, "chess.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
                            } catch (e: Exception) {
                                restorePreMoveOnError()
                                event.hook.sendMessage("Chess Bot encountered an error: ${FunTextUtils.truncate(e.message ?: e.javaClass.simpleName, 200)}").setAllowedMentions(emptyList()).setEphemeral(true).queue()
                            }
                        }
                    }, {
                        restorePreMoveOnError()
                    })
                    return
                }
                val (embed, png, row) = buildChessView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "chess.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "bship" -> {
                val sid = parts[3]
                val s = battleshipSessions.get(sid)
                if (s == null) {
                    event.reply("This Battleship game is no longer active.").setEphemeral(true).queue()
                    return
                }
                if (event.user.idLong != s.ownerId) {
                    event.reply("Only the Admiral who started this Battleship game can fire!").setEphemeral(true).queue()
                    return
                }
                val raw = event.getValue("coord")?.asString?.trim()?.replace(" ", "")?.uppercase(Locale.ENGLISH).orEmpty()
                val col = raw.firstOrNull()?.let { it - 'A' } ?: -1
                val rowIdx = raw.drop(1).toIntOrNull()?.minus(1) ?: -1
                val err = synchronized(s) { fireBattleshipSalvo(s, rowIdx, col) }
                if (err != null) {
                    event.reply(err).setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildBattleshipView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "battleship.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "anagram" -> {
                val sid = parts[3]
                val s = anagramSessions.get(sid)
                if (s == null) {
                    event.reply("This Anagram round is already over.").setEphemeral(true).queue()
                    return
                }
                val guess = event.getValue("word")?.asString?.trim()?.uppercase(Locale.ENGLISH).orEmpty()
                if (guess.isBlank()) {
                    event.reply("Enter a word to guess!").setEphemeral(true).queue()
                    return
                }
                val alreadySolved = synchronized(s) {
                    if (s.solved) {
                        true
                    } else {
                        if (guess == s.answer) {
                            val sec = ((System.currentTimeMillis() - s.startedAtMs) / 1000.0)
                            s.solved = true
                            s.streak += 1
                            s.lastStatus = String.format(Locale.US, "✅ **%s** unscrambled **%s** in **%.1fs**! Streak: **%d** 🔥", event.user.effectiveName, s.answer, sec, s.streak)
                        } else {
                            val safeGuess = FunTextUtils.truncate(FunTextUtils.sanitizeMentions(guess.replace("`", "'")), 30)
                            s.lastStatus = "❌ **${event.user.effectiveName}** guessed `$safeGuess` — keep trying!"
                        }
                        false
                    }
                }
                if (alreadySolved) {
                    event.reply("This Anagram round is already over.").setEphemeral(true).queue()
                    return
                }
                val (embed, png, row) = buildAnagramView(sid, s)
                event.editMessageEmbeds(embed).setFiles(FileUpload.fromData(png, "anagram.png")).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
        }
    }
}
