package gb.paintdev.funcommands.games

import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunHttpClient
import gb.paintdev.funcommands.core.FunTextUtils
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.utils.FileUpload
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.geom.Ellipse2D
import java.awt.image.BufferedImage
import java.util.Locale
import java.util.Random
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

internal object AvatarFxCommands {
    private val WANTED_CHARGES = listOf(
        "Stealing 47 Semicolons",
        "Pushing Directly to Main",
        "Deploying on a Friday",
        "Unexplained Wi-Fi Sabotage",
        "Hoarding Rare Memes",
        "Excessive Keyboard Clacking",
        "Ignoring Compiler Warnings",
        "Grand Theft Snack Bar",
        "Illegal Vibe Manipulation",
        "Smuggling Contraband Pixels"
    )

    private val CARD_CLASSES = listOf(
        "Arcane Debugger", "Chrono Tactician", "Void Striker", "Neon Sentinel",
        "Storm Architect", "Shadow Alchemist", "Solar Paladin", "Frost Warden",
        "Cyber Ranger", "Astral Summoner", "Iron Vanguard", "Phantom Rogue"
    )

    private val CARD_ABILITIES = listOf(
        "Null Pointer Beam", "Overclock Surge", "Zero-Day Strike", "Prism Barrier",
        "Hyperthread Dash", "Gravity Collapse", "Critical Hotfix", "Starlight Counter",
        "Quantum Reroll", "Phantom Cache", "Recursive Tempest", "Apex Execution"
    )

    fun handleSlash(event: SlashCommandInteractionEvent) {
        val sub = event.subcommandName
        if (sub == null) {
            event.reply("Select an `/avatarfx` effect.").setEphemeral(true).queue()
            return
        }
        val targetUser = event.getOption("user")?.asUser ?: event.user
        val baseAvatarUrl = targetUser.effectiveAvatarUrl
        val avatarUrl = if ('?' in baseAvatarUrl) "$baseAvatarUrl&size=512" else "$baseAvatarUrl?size=512"
        val displayName = targetUser.effectiveName
        val userId = targetUser.idLong

        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val avatar = FunCanvasRenderer.downloadImage(avatarUrl)
                    val (title, color, filename, bytes) = when (sub) {
                        "wanted" -> Quad("🤠 Wanted Poster — $displayName", Color(180, 120, 56), "wanted.png", renderWantedPoster(avatar, displayName, userId))
                        "pixelate" -> {
                            val blocks = (event.getOption("blocks")?.asInt ?: 20).coerceIn(8, 48)
                            Quad("🕹️ 8-Bit Mosaic ($blocks×$blocks) — $displayName", Color(99, 102, 241), "pixelate.png", renderPixelated(avatar, blocks))
                        }
                        "glitch" -> Quad("⚡ Cyber Glitch — $displayName", Color(236, 72, 153), "glitch.png", renderGlitch(avatar, userId))
                        "deepfry" -> Quad("🔥 Deep Fried — $displayName", Color(249, 115, 22), "deepfry.png", renderDeepFry(avatar))
                        "ascii" -> Quad("💻 Terminal ASCII — $displayName", Color(34, 197, 94), "ascii.png", renderAsciiCard(avatar, displayName))
                        "palette" -> Quad("🎨 Avatar Color Palette — $displayName", Color(56, 189, 248), "palette.png", renderDominantPalette(avatar, displayName))
                        "card" -> Quad("🃏 Collectible RPG Card — $displayName", Color(250, 204, 21), "card.png", renderTradingCard(avatar, displayName, userId))
                        else -> {
                            event.hook.editOriginal("Unknown `/avatarfx` effect.").setAllowedMentions(emptyList()).queue()
                            return@runAsync
                        }
                    }
                    val eb = EmbedBuilder()
                        .setColor(color)
                        .setTitle(FunTextUtils.truncate(title, 250))
                        .setImage("attachment://$filename")
                        .setFooter(FunTextUtils.truncate("Generated live with Java 2D • Target: $displayName", 2000))
                    event.hook.editOriginalEmbeds(eb.build())
                        .setFiles(FileUpload.fromData(bytes, filename))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal(
                        FunTextUtils.truncate("Couldn't process avatar image: ${e.message ?: e.javaClass.simpleName}", 1900)
                    ).setAllowedMentions(emptyList()).queue()
                }
            }
        }, {})
    }

    private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

    internal fun renderWantedPoster(avatar: BufferedImage, name: String, seed: Long): ByteArray {
        val w = 520
        val h = 680
        val (img, g) = FunCanvasRenderer.createCanvas(w, h)
        val rng = Random(seed xor 0x517CC1B727220A95L)

        // Aged parchment background with subtle grain
        FunCanvasRenderer.fillGradientBackground(g, w, h, Color(236, 214, 168), Color(204, 174, 122))
        for (i in 0 until 1800) {
            val gx = rng.nextInt(w)
            val gy = rng.nextInt(h)
            g.color = if (rng.nextBoolean()) Color(120, 82, 38, 18) else Color(255, 245, 220, 20)
            g.fillRect(gx, gy, 2, 2)
        }

        // Double Western ink border
        val ink = Color(62, 37, 18)
        g.color = ink
        g.stroke = BasicStroke(6f)
        g.drawRect(18, 18, w - 36, h - 36)
        g.stroke = BasicStroke(2f)
        g.drawRect(28, 28, w - 56, h - 56)

        FunCanvasRenderer.drawCenteredText(g, "WANTED", w / 2, 84, FunCanvasRenderer.sansBold(64), ink)
        FunCanvasRenderer.drawCenteredText(g, "—  DEAD OR ALIVE  —", w / 2, 128, FunCanvasRenderer.sansBold(18), Color(115, 58, 22))

        // Sepia-tinted portrait
        val portrait = applySepia(FunCanvasRenderer.scaleImage(avatar, 320, 320))
        g.drawImage(portrait, (w - 320) / 2, 152, null)
        g.color = ink
        g.stroke = BasicStroke(4f)
        g.drawRect((w - 320) / 2, 152, 320, 320)

        val bounty = (1 + rng.nextInt(99)) * 10_000L + rng.nextInt(9) * 1_000L
        val charge = WANTED_CHARGES[rng.nextInt(WANTED_CHARGES.size)]

        FunCanvasRenderer.drawFittedText(g, name.uppercase(Locale.ENGLISH), w / 2, 520, w - 80, FunCanvasRenderer.sansBold(30), ink, centered = true)
        FunCanvasRenderer.drawFittedText(g, "FOR: $charge", w / 2, 554, w - 80, FunCanvasRenderer.sansPlain(16), Color(95, 54, 24), centered = true)

        g.color = ink
        g.fillRect(70, 574, w - 140, 3)
        FunCanvasRenderer.drawCenteredText(g, "REWARD: $${FunTextUtils.formatNumber(bounty)}", w / 2, 618, FunCanvasRenderer.monoBold(28), Color(135, 34, 18))

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun applySepia(src: BufferedImage): BufferedImage {
        val out = BufferedImage(src.width, src.height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until src.height) {
            for (x in 0 until src.width) {
                val rgb = src.getRGB(x, y)
                val r = (rgb shr 16) and 0xFF
                val gr = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                val tr = (0.393 * r + 0.769 * gr + 0.189 * b).roundToInt().coerceIn(0, 255)
                val tg = (0.349 * r + 0.686 * gr + 0.168 * b).roundToInt().coerceIn(0, 255)
                val tb = (0.272 * r + 0.534 * gr + 0.131 * b).roundToInt().coerceIn(0, 255)
                out.setRGB(x, y, (tr shl 16) or (tg shl 8) or tb)
            }
        }
        return out
    }

    internal fun renderPixelated(avatar: BufferedImage, blocks: Int): ByteArray {
        val size = 512
        val small = FunCanvasRenderer.scaleImage(avatar, blocks, blocks)
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        // Nearest-neighbor crisp pixel enlargement
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR)
        g.drawImage(small, 0, 0, size, size, null)
        g.dispose()
        return FunCanvasRenderer.toPngBytes(out)
    }

    internal fun renderGlitch(avatar: BufferedImage, seed: Long): ByteArray {
        val size = 512
        val base = FunCanvasRenderer.scaleImage(avatar, size, size)
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val rng = Random(seed xor System.currentTimeMillis() / 1000L)

        // Precompute horizontal glitch slice offsets
        val sliceOffset = IntArray(size)
        var y = 0
        while (y < size) {
            val sliceH = 4 + rng.nextInt(26)
            val shift = if (rng.nextInt(100) < 28) rng.nextInt(44) - 22 else 0
            for (sy in y until min(size, y + sliceH)) sliceOffset[sy] = shift
            y += sliceH
        }

        val chromaShift = 10
        for (py in 0 until size) {
            val shift = sliceOffset[py]
            val scanlineDarken = if (py % 4 == 0) 0.80 else 1.0
            for (px in 0 until size) {
                val rx = (px + shift + chromaShift).coerceIn(0, size - 1)
                val gx = (px + shift).coerceIn(0, size - 1)
                val bx = (px + shift - chromaShift).coerceIn(0, size - 1)

                val r = (((base.getRGB(rx, py) shr 16) and 0xFF) * scanlineDarken).roundToInt().coerceIn(0, 255)
                val gr = (((base.getRGB(gx, py) shr 8) and 0xFF) * scanlineDarken).roundToInt().coerceIn(0, 255)
                val b = ((base.getRGB(bx, py) and 0xFF) * scanlineDarken).roundToInt().coerceIn(0, 255)
                out.setRGB(px, py, (r shl 16) or (gr shl 8) or b)
            }
        }
        return FunCanvasRenderer.toPngBytes(out)
    }

    internal fun renderDeepFry(avatar: BufferedImage): ByteArray {
        val size = 512
        val base = FunCanvasRenderer.scaleImage(avatar, size, size)
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val rng = Random(42069L)

        for (y in 0 until size) {
            for (x in 0 until size) {
                val rgb = base.getRGB(x, y)
                val r0 = (rgb shr 16) and 0xFF
                val g0 = (rgb shr 8) and 0xFF
                val b0 = rgb and 0xFF

                // Boost saturation + harsh S-curve contrast + crunchy quantization noise
                val hsb = Color.RGBtoHSB(r0, g0, b0, null)
                val sat = (hsb[1] * 2.2f).coerceIn(0f, 1f)
                val bri = (((hsb[2] - 0.5f) * 1.9f) + 0.52f).coerceIn(0f, 1f)
                val boosted = Color.HSBtoRGB(hsb[0], sat, bri)

                val noise = rng.nextInt(36) - 18
                val r = ((((boosted shr 16) and 0xFF) * 1.25 + noise).roundToInt() / 24 * 24).coerceIn(0, 255)
                val gr = ((((boosted shr 8) and 0xFF) * 1.05 + noise).roundToInt() / 24 * 24).coerceIn(0, 255)
                val b = (((boosted and 0xFF) * 0.85 + noise).roundToInt() / 24 * 24).coerceIn(0, 255)
                out.setRGB(x, y, (r shl 16) or (gr shl 8) or b)
            }
        }
        return FunCanvasRenderer.toPngBytes(out)
    }

    internal fun renderAsciiCard(avatar: BufferedImage, name: String): ByteArray {
        val cols = 64
        val rows = 36
        val sample = FunCanvasRenderer.scaleImage(avatar, cols, rows)
        val ramp = " .:-=+*#%@"

        val width = 680
        val height = 560
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(8, 12, 10), Color(10, 18, 14))

        // Terminal chrome header
        FunCanvasRenderer.drawRoundedCard(g, 14, 14, width - 28, height - 28, 14, Color(9, 14, 12), Color(34, 197, 94, 110), 1.5f)
        g.color = Color(239, 68, 68); g.fillOval(30, 28, 10, 10)
        g.color = Color(234, 179, 8); g.fillOval(48, 28, 10, 10)
        g.color = Color(34, 197, 94); g.fillOval(66, 28, 10, 10)
        FunCanvasRenderer.drawFittedText(g, "ascii@verygoodbot:~/$name", 92, 38, 520, FunCanvasRenderer.monoPlain(13), Color(134, 239, 172))

        g.font = FunCanvasRenderer.monoBold(12)
        val startX = 28
        val startY = 66
        val charW = 9.7
        val lineH = 13.0

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val rgb = sample.getRGB(c, r)
                val red = (rgb shr 16) and 0xFF
                val grn = (rgb shr 8) and 0xFF
                val blu = rgb and 0xFF
                val lum = (0.299 * red + 0.587 * grn + 0.114 * blu) / 255.0
                val ch = ramp[(lum * (ramp.length - 1)).roundToInt().coerceIn(0, ramp.lastIndex)]
                // Tint green-phosphor blended slightly with original avatar hue
                val pr = ((red * 0.35 + 30 * lum)).roundToInt().coerceIn(20, 255)
                val pg = ((grn * 0.55 + 210 * lum)).roundToInt().coerceIn(40, 255)
                val pb = ((blu * 0.35 + 80 * lum)).roundToInt().coerceIn(20, 255)
                g.color = Color(pr, pg, pb)
                g.drawString(ch.toString(), (startX + c * charW).roundToInt(), (startY + r * lineH).roundToInt())
            }
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    internal fun renderDominantPalette(avatar: BufferedImage, name: String): ByteArray {
        val sample = FunCanvasRenderer.scaleImage(avatar, 48, 48)
        // Quantize RGB into 16x16x16 color buckets to extract top 5 distinct dominant colors
        val bucketCounts = mutableMapOf<Int, Int>()
        val bucketSums = mutableMapOf<Int, Triple<Long, Long, Long>>()
        for (y in 0 until sample.height) {
            for (x in 0 until sample.width) {
                val rgb = sample.getRGB(x, y)
                val a = (rgb ushr 24) and 0xFF
                if (a < 128) continue
                val r = (rgb shr 16) and 0xFF
                val g = (rgb shr 8) and 0xFF
                val b = rgb and 0xFF
                val key = ((r / 24) shl 10) or ((g / 24) shl 5) or (b / 24)
                bucketCounts[key] = (bucketCounts[key] ?: 0) + 1
                val prev = bucketSums[key] ?: Triple(0L, 0L, 0L)
                bucketSums[key] = Triple(prev.first + r, prev.second + g, prev.third + b)
            }
        }
        val sortedCandidates = bucketCounts.entries.sortedByDescending { it.value }.map { (k, cnt) ->
            val sum = bucketSums.getValue(k)
            Color((sum.first / cnt).toInt(), (sum.second / cnt).toInt(), (sum.third / cnt).toInt())
        }
        val distinct = mutableListOf<Color>()
        for (c in sortedCandidates) {
            if (distinct.none { colorDist(it, c) < 42 }) {
                distinct += c
                if (distinct.size == 5) break
            }
        }
        while (distinct.size < 5) {
            distinct += sortedCandidates.getOrElse(distinct.size) { Color(88, 101, 242) }
        }

        val width = 760
        val height = 310
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(16, 18, 28), Color(24, 28, 42))

        // Left avatar thumbnail
        FunCanvasRenderer.drawRoundedCard(g, 22, 22, 210, 266, 18, FunCanvasRenderer.BG_CARD, FunCanvasRenderer.BORDER_SUBTLE, 1.5f)
        val thumb = FunCanvasRenderer.scaleImage(avatar, 174, 174)
        g.drawImage(thumb, 40, 38, null)
        FunCanvasRenderer.drawFittedText(g, name, 127, 244, 180, FunCanvasRenderer.sansBold(18), FunCanvasRenderer.TEXT_PRIMARY, centered = true)
        FunCanvasRenderer.drawCenteredText(g, "DOMINANT PALETTE", 127, 266, FunCanvasRenderer.sansPlain(11), FunCanvasRenderer.TEXT_MUTED)

        // Right 5 vertical color stripes
        val startX = 250
        val swW = 92
        val gap = 8
        distinct.forEachIndexed { idx, col ->
            val sx = startX + idx * (swW + gap)
            val hex = String.format(Locale.US, "#%02X%02X%02X", col.red, col.green, col.blue)
            FunCanvasRenderer.drawRoundedCard(g, sx, 22, swW, 266, 14, col, Color(255, 255, 255, 40), 1.5f)
            val textCol = FunCanvasRenderer.contrastTextColor(col)
            FunCanvasRenderer.drawCenteredText(g, hex, sx + swW / 2, 252, FunCanvasRenderer.monoBold(13), textCol)
            FunCanvasRenderer.drawCenteredText(g, "${col.red},${col.green},${col.blue}", sx + swW / 2, 272, FunCanvasRenderer.sansPlain(10), textCol)
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun colorDist(a: Color, b: Color): Int =
        abs(a.red - b.red) + abs(a.green - b.green) + abs(a.blue - b.blue)

    internal fun renderTradingCard(avatar: BufferedImage, name: String, userId: Long): ByteArray {
        val rng = Random(userId xor 0x6C62272E07BB0142L)
        val roll = rng.nextInt(100)
        val (rarity, frameColor, foilTop, foilBot) = when {
            roll >= 94 -> Quad("MYTHIC", Color(244, 63, 94), Color(131, 24, 67), Color(49, 16, 66))
            roll >= 80 -> Quad("LEGENDARY", Color(250, 204, 21), Color(120, 72, 12), Color(42, 28, 12))
            roll >= 55 -> Quad("EPIC", Color(168, 85, 247), Color(76, 29, 149), Color(28, 18, 58))
            roll >= 25 -> Quad("RARE", Color(56, 189, 248), Color(12, 74, 110), Color(15, 29, 54))
            else -> Quad("COMMON", Color(148, 163, 184), Color(45, 55, 72), Color(22, 27, 38))
        }
        val bonus = when (rarity) {
            "MYTHIC" -> 22
            "LEGENDARY" -> 16
            "EPIC" -> 10
            "RARE" -> 5
            else -> 0
        }
        val hp = (65 + rng.nextInt(45) + bonus).coerceAtMost(140)
        val atk = (45 + rng.nextInt(40) + bonus).coerceAtMost(99)
        val def = (45 + rng.nextInt(40) + bonus).coerceAtMost(99)
        val spd = (45 + rng.nextInt(40) + bonus).coerceAtMost(99)
        val lck = (40 + rng.nextInt(45) + bonus).coerceAtMost(99)
        val cardClass = CARD_CLASSES[rng.nextInt(CARD_CLASSES.size)]
        val ability = CARD_ABILITIES[rng.nextInt(CARD_ABILITIES.size)]

        val w = 460
        val h = 640
        val (img, g) = FunCanvasRenderer.createCanvas(w, h)

        // Outer metallic foil border
        g.paint = GradientPaint(0f, 0f, frameColor, w.toFloat(), h.toFloat(), frameColor.darker().darker())
        g.fillRoundRect(0, 0, w, h, 28, 28)

        // Inner card face
        g.paint = GradientPaint(0f, 0f, foilTop, 0f, h.toFloat(), foilBot)
        g.fillRoundRect(14, 14, w - 28, h - 28, 20, 20)

        // Holographic diagonal shimmer bands
        g.color = Color(255, 255, 255, 16)
        g.stroke = BasicStroke(18f)
        for (offset in -200..650 step 110) {
            g.drawLine(offset, 0, offset + 280, h)
        }

        // Top header bar (Name + HP)
        FunCanvasRenderer.drawRoundedCard(g, 28, 28, w - 56, 46, 12, Color(15, 18, 30, 195), frameColor, 1.8f)
        FunCanvasRenderer.drawFittedText(g, name, 42, 58, 260, FunCanvasRenderer.sansBold(22), FunCanvasRenderer.TEXT_PRIMARY)
        FunCanvasRenderer.drawFittedText(g, "HP $hp", w - 122, 58, 86, FunCanvasRenderer.monoBold(20), frameColor)

        // Portrait frame
        FunCanvasRenderer.drawRoundedCard(g, 40, 88, w - 80, 260, 16, Color(14, 16, 26), frameColor, 2.5f)
        val portrait = FunCanvasRenderer.scaleImage(avatar, 240, 240)
        val oldClip = g.clip
        g.clip = Ellipse2D.Double(110.0, 98.0, 240.0, 240.0)
        g.drawImage(portrait, 110, 98, null)
        g.clip = oldClip
        g.color = frameColor
        g.stroke = BasicStroke(3f)
        g.drawOval(110, 98, 240, 240)

        // Rarity & Class strip
        FunCanvasRenderer.drawRoundedCard(g, 28, 360, w - 56, 36, 10, Color(15, 18, 30, 200), frameColor, 1.2f)
        FunCanvasRenderer.drawCenteredText(g, "★ $rarity  •  ${cardClass.uppercase(Locale.ENGLISH)} ★", w / 2, 378, FunCanvasRenderer.sansBold(14), frameColor)

        // Stats grid (ATK / DEF / SPD / LCK)
        val stats = listOf("ATK" to atk, "DEF" to def, "SPD" to spd, "LCK" to lck)
        stats.forEachIndexed { idx, (label, value) ->
            val col = idx % 2
            val row = idx / 2
            val sx = 28 + col * 208
            val sy = 412 + row * 56
            FunCanvasRenderer.drawRoundedCard(g, sx, sy, 196, 44, 10, Color(15, 18, 30, 185), Color(255, 255, 255, 32), 1f)
            FunCanvasRenderer.drawFittedText(g, label, sx + 14, sy + 28, 60, FunCanvasRenderer.monoBold(15), FunCanvasRenderer.TEXT_MUTED)
            FunCanvasRenderer.drawRoundedCard(g, sx + 64, sy + 16, 86, 12, 6, Color(42, 46, 62))
            FunCanvasRenderer.drawRoundedCard(g, sx + 64, sy + 16, ((value / 99.0) * 86).roundToInt().coerceAtLeast(8), 12, 6, frameColor)
            FunCanvasRenderer.drawFittedText(g, value.toString(), sx + 158, sy + 28, 32, FunCanvasRenderer.monoBold(15), FunCanvasRenderer.TEXT_PRIMARY)
        }

        // Signature Move Box
        FunCanvasRenderer.drawRoundedCard(g, 28, 532, w - 56, 66, 12, Color(15, 18, 30, 205), frameColor, 1.5f)
        FunCanvasRenderer.drawFittedText(g, "SIGNATURE MOVE", 44, 554, 200, FunCanvasRenderer.sansBold(11), FunCanvasRenderer.TEXT_MUTED)
        FunCanvasRenderer.drawFittedText(g, "⚡ $ability", 44, 582, w - 90, FunCanvasRenderer.sansBold(20), FunCanvasRenderer.TEXT_PRIMARY)

        FunCanvasRenderer.drawCenteredText(g, "VERY GOOD BOT COLLECTIBLE  •  #${Math.floorMod(userId, 100_000L).toString().padStart(5, '0')}", w / 2, 616, FunCanvasRenderer.monoPlain(11), Color(220, 226, 240, 180))

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }
}
