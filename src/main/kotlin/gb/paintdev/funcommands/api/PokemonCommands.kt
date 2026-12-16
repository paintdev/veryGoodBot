package gb.paintdev.funcommands.api

import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunHttpClient
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
import gb.paintdev.funcommands.data.FunGeoAndGameData
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import net.dv8tion.jda.api.utils.FileUpload
import java.awt.BasicStroke
import java.awt.Color
import java.awt.GradientPaint
import java.awt.RadialGradientPaint
import java.awt.geom.Point2D
import java.awt.image.BufferedImage
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.max
import kotlin.math.roundToInt

internal object PokemonCommands {
    internal data class PokemonData(
        val id: Int,
        val name: String,
        val displayName: String,
        val types: List<String>,
        val hp: Int,
        val attack: Int,
        val defense: Int,
        val spAttack: Int,
        val spDefense: Int,
        val speed: Int,
        val heightDm: Int,
        val weightHg: Int,
        val abilities: List<String>,
        val moves: List<String>,
        val artworkUrl: String,
        val shinyArtworkUrl: String?,
        val flavorText: String?
    ) {
        val bst: Int get() = hp + attack + defense + spAttack + spDefense + speed
        val primaryColor: Color
            get() = Color(FunGeoAndGameData.pokemonTypeColors[types.firstOrNull()?.lowercase()] ?: 0x5865F2)
    }

    private data class PokedexSession(
        val data: PokemonData,
        var shiny: Boolean
    )

    private data class WhosThatSession(
        val ownerId: Long,
        val generation: String,
        val target: PokemonData,
        val options: List<String>,
        val correctIndex: Int,
        var streak: Int,
        var answered: Boolean = false,
        var loadingNext: Boolean = false
    )

    private data class BattleSession(
        val firstQuery: String,
        val secondQuery: String
    )

    private val pokedexSessions = FunSessionStore<PokedexSession>()
    private val whosThatSessions = FunSessionStore<WhosThatSession>()
    private val battleSessions = FunSessionStore<BattleSession>()

    fun handleSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "info" -> handleInfo(event)
            "whosthat" -> handleWhosThat(event)
            "battle" -> handleBattle(event)
            else -> event.reply("Unknown `/pokemon` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleInfo(event: SlashCommandInteractionEvent) {
        val query = event.getOption("pokemon")?.asString?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: ThreadLocalRandom.current().nextInt(1, 1026).toString()

        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val pokemon = fetchPokemon(query, includeSpecies = true)
                    val sid = pokedexSessions.create(PokedexSession(pokemon, shiny = false))
                    event.hook.editOriginalEmbeds(buildPokedexEmbed(pokemon, shiny = false))
                        .setComponents(buildPokedexButtons(sid, pokemon, shiny = false))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    val safeQuery = FunTextUtils.truncate(query.replace("`", "'"), 40)
                    event.hook.editOriginal("Couldn't find Pokémon `$safeQuery`. Try a name like `gengar` or Dex number `1`–`1025`.")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildPokedexEmbed(p: PokemonData, shiny: Boolean): net.dv8tion.jda.api.entities.MessageEmbed {
        val imageUrl = if (shiny && !p.shinyArtworkUrl.isNullOrBlank()) p.shinyArtworkUrl else p.artworkUrl
        val titlePrefix = if (shiny) "✨ Shiny " else ""
        val typeLabel = p.types.joinToString(" / ") { FunTextUtils.titleCase(it) }

        val statsBlock = buildString {
            appendLine("`HP ` ${FunTextUtils.progressBar(p.hp.toDouble(), 200.0, 10)} **${p.hp}**")
            appendLine("`ATK` ${FunTextUtils.progressBar(p.attack.toDouble(), 200.0, 10)} **${p.attack}**")
            appendLine("`DEF` ${FunTextUtils.progressBar(p.defense.toDouble(), 200.0, 10)} **${p.defense}**")
            appendLine("`SPA` ${FunTextUtils.progressBar(p.spAttack.toDouble(), 200.0, 10)} **${p.spAttack}**")
            appendLine("`SPD` ${FunTextUtils.progressBar(p.spDefense.toDouble(), 200.0, 10)} **${p.spDefense}**")
            append("`SPE` ${FunTextUtils.progressBar(p.speed.toDouble(), 200.0, 10)} **${p.speed}**")
        }

        val eb = EmbedBuilder()
            .setColor(if (shiny) FunCanvasRenderer.ACCENT_GOLD else p.primaryColor)
            .setTitle("$titlePrefix${p.displayName}  #${p.id.toString().padStart(4, '0')}")
            .setImage(imageUrl)
            .addField("Type", typeLabel, true)
            .addField("Height / Weight", String.format(Locale.US, "%.1f m / %.1f kg", p.heightDm / 10.0, p.weightHg / 10.0), true)
            .addField("Base Stat Total", "**${p.bst}**", true)
            .addField("Base Stats", statsBlock, false)
            .addField("Abilities", p.abilities.joinToString(", "), false)
            .setFooter("PokéAPI • National Pokédex #${p.id}")

        p.flavorText?.takeIf { it.isNotBlank() }?.let {
            eb.setDescription("*\"${FunTextUtils.truncate(it, 320)}\"*")
        }
        return eb.build()
    }

    private fun buildPokedexButtons(sid: String, p: PokemonData, shiny: Boolean): ActionRow =
        ActionRow.of(
            Button.primary("fun:poke:shiny:$sid", if (shiny) "Normal Form" else "✨ Shiny Form")
                .withDisabled(p.shinyArtworkUrl.isNullOrBlank()),
            Button.secondary("fun:poke:random:$sid", "Random Pokémon 🎲")
        )

    // ==================== Who's That Pokémon? ====================

    private fun handleWhosThat(event: SlashCommandInteractionEvent) {
        val gen = event.getOption("generation")?.asString ?: "gen1"
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val round = createWhosThatRound(event.user.idLong, gen, streak = 0)
                    val sid = whosThatSessions.create(round)
                    val cardBytes = renderSilhouetteCard(round.target, revealed = false, round.streak)
                    val embed = buildWhosThatEmbed(round, revealed = false, feedback = null)
                    event.hook.editOriginalEmbeds(embed)
                        .setFiles(FileUpload.fromData(cardBytes, "whosthat.png"))
                        .setComponents(buildWhosThatButtons(sid, round, revealed = false))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't start Who's That Pokémon: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun createWhosThatRound(ownerId: Long, generation: String, streak: Int): WhosThatSession {
        val range = FunGeoAndGameData.pokemonGenRanges[generation] ?: (1..151)
        val pickedIds = mutableSetOf<Int>()
        while (pickedIds.size < 4) {
            pickedIds += ThreadLocalRandom.current().nextInt(range.first, range.last + 1)
        }
        val idList = pickedIds.toList()
        val futures = idList.map { id -> FunHttpClient.supplyAsync { fetchPokemon(id.toString(), includeSpecies = false) } }
        val loaded = futures.map { it.join() }
        val target = loaded.first()
        val options = loaded.map { it.displayName }.shuffled()
        val correctIndex = options.indexOf(target.displayName)
        return WhosThatSession(ownerId, generation, target, options, correctIndex, streak)
    }

    private fun buildWhosThatEmbed(
        session: WhosThatSession,
        revealed: Boolean,
        feedback: String?
    ): net.dv8tion.jda.api.entities.MessageEmbed {
        val eb = EmbedBuilder()
            .setImage("attachment://whosthat.png")
            .setFooter("Generation: ${session.generation.uppercase()} • Streak: ${session.streak}")

        if (!revealed) {
            eb.setColor(Color(37, 99, 235))
                .setTitle("Who's That Pokémon?!")
                .setDescription("Pick the matching Pokémon below!")
        } else {
            val types = session.target.types.joinToString(" / ") { FunTextUtils.titleCase(it) }
            eb.setColor(session.target.primaryColor)
                .setTitle("It's ${session.target.displayName}! (#${session.target.id})")
                .setDescription(feedback.orEmpty())
                .addField("Type", types, true)
                .addField("BST", "${session.target.bst}", true)
        }
        return eb.build()
    }

    private fun buildWhosThatButtons(sid: String, s: WhosThatSession, revealed: Boolean, pickedIndex: Int = -1): List<ActionRow> {
        val optionButtons = s.options.mapIndexed { idx, name ->
            val label = FunTextUtils.truncate(name, 75)
            val btn = when {
                !revealed -> Button.secondary("fun:wtp:guess:$sid:$idx", label)
                idx == s.correctIndex -> Button.success("fun:wtp:guess:$sid:$idx", label).asDisabled()
                idx == pickedIndex -> Button.danger("fun:wtp:guess:$sid:$idx", label).asDisabled()
                else -> Button.secondary("fun:wtp:guess:$sid:$idx", label).asDisabled()
            }
            btn
        }
        return if (!revealed) {
            listOf(ActionRow.of(optionButtons))
        } else {
            listOf(
                ActionRow.of(optionButtons),
                ActionRow.of(Button.primary("fun:wtp:next:$sid", "Next Pokémon ▶"))
            )
        }
    }

    internal fun renderSilhouetteCard(pokemon: PokemonData, revealed: Boolean, streak: Int): ByteArray {
        val width = 640
        val height = 360
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)

        // Retro sunburst-inspired dark gradient background
        val topBg = if (revealed) Color(26, 32, 54) else Color(15, 28, 68)
        val botBg = if (revealed) Color(16, 19, 32) else Color(9, 17, 42)
        FunCanvasRenderer.fillGradientBackground(g, width, height, topBg, botBg)

        // Glowing spotlight behind the Pokémon
        val glowCenter = Point2D.Float(width * 0.5f, height * 0.52f)
        val glowColor = if (revealed) {
            Color(pokemon.primaryColor.red, pokemon.primaryColor.green, pokemon.primaryColor.blue, 120)
        } else {
            Color(250, 204, 21, 95)
        }
        g.paint = RadialGradientPaint(
            glowCenter,
            195f,
            floatArrayOf(0f, 0.65f, 1f),
            arrayOf(glowColor, Color(glowColor.red, glowColor.green, glowColor.blue, 25), Color(0, 0, 0, 0))
        )
        g.fillOval(width / 2 - 195, height / 2 - 185, 390, 390)

        // Subtle card frame
        g.color = Color(255, 255, 255, 26)
        g.stroke = BasicStroke(2f)
        g.drawRoundRect(14, 14, width - 28, height - 28, 22, 22)

        // Header label
        val header = if (revealed) "IT'S ${pokemon.displayName.uppercase()}!" else "WHO'S THAT POKÉMON?"
        FunCanvasRenderer.drawFittedText(
            g,
            header,
            width / 2,
            48,
            if (streak > 0) 350 else 580,
            FunCanvasRenderer.sansBold(26),
            if (revealed) FunCanvasRenderer.TEXT_PRIMARY else FunCanvasRenderer.ACCENT_GOLD,
            centered = true
        )

        if (streak > 0) {
            FunCanvasRenderer.drawRoundedCard(g, width - 140, 24, 112, 30, 14, Color(34, 197, 94, 48), FunCanvasRenderer.ACCENT_GREEN, 1.2f)
            FunCanvasRenderer.drawCenteredText(g, "STREAK $streak", width - 84, 39, FunCanvasRenderer.sansBold(13), FunCanvasRenderer.ACCENT_GREEN)
        }

        // Download & render artwork (or crisp silhouette!)
        val sprite = try {
            FunCanvasRenderer.downloadImage(pokemon.artworkUrl)
        } catch (_: Exception) {
            null
        }
        if (sprite != null) {
            val targetSize = 250
            val scaled = FunCanvasRenderer.scaleImage(sprite, targetSize, targetSize)
            val drawn = if (revealed) scaled else createSilhouette(scaled)
            g.drawImage(drawn, (width - targetSize) / 2, 74, null)
        } else {
            FunCanvasRenderer.drawCenteredText(g, "?", width / 2, height / 2 + 20, FunCanvasRenderer.sansBold(110), FunCanvasRenderer.ACCENT_GOLD)
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    internal fun createSilhouette(source: BufferedImage): BufferedImage {
        val out = BufferedImage(source.width, source.height, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until source.height) {
            for (x in 0 until source.width) {
                val argb = source.getRGB(x, y)
                val alpha = (argb ushr 24) and 0xFF
                if (alpha > 20) {
                    // Deep navy-black silhouette preserving anti-aliased edge alpha
                    out.setRGB(x, y, (alpha shl 24) or 0x0B1020)
                }
            }
        }
        return out
    }

    // ==================== Pokémon Battle Simulator ====================

    private fun handleBattle(event: SlashCommandInteractionEvent) {
        val first = event.getOption("first")?.asString?.trim().orEmpty()
        val second = event.getOption("second")?.asString?.trim().orEmpty()
        if (first.isBlank() || second.isBlank()) {
            event.reply("Provide two Pokémon names or Dex IDs to battle!").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val f1 = FunHttpClient.supplyAsync { fetchPokemon(first, includeSpecies = false) }
                    val f2 = FunHttpClient.supplyAsync { fetchPokemon(second, includeSpecies = false) }
                    val p1 = f1.join()
                    val p2 = f2.join()
                    val sid = battleSessions.create(BattleSession(first, second))
                    val (embed, png) = runSimulatedBattle(p1, p2)
                    event.hook.editOriginalEmbeds(embed)
                        .setFiles(FileUpload.fromData(png, "battle.png"))
                        .setComponents(ActionRow.of(Button.primary("fun:pokebattle:rematch:$sid", "Rematch ⚔️")))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't load both Pokémon for battle: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    internal fun runSimulatedBattle(p1: PokemonData, p2: PokemonData): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray> {
        val rng = ThreadLocalRandom.current()
        val maxHp1 = (p1.hp * 2) + 110
        val maxHp2 = (p2.hp * 2) + 110
        var hp1 = maxHp1
        var hp2 = maxHp2
        val log = mutableListOf<String>()

        fun pickBestAttackType(attacker: PokemonData, defender: PokemonData): Pair<String, Double> {
            return attacker.types.map { it to FunGeoAndGameData.typeEffectiveness(it, defender.types) }
                .maxByOrNull { it.second } ?: ("normal" to 1.0)
        }

        fun performAttack(attacker: PokemonData, defender: PokemonData, defenderHp: Int): Pair<Int, String> {
            val (atkType, mult) = pickBestAttackType(attacker, defender)
            val effectiveMult = if (mult == 0.0) 0.5 else mult // fallback struggle/coverage move if primary immune
            val usedMove = attacker.moves.takeIf { it.isNotEmpty() }?.let { it[rng.nextInt(it.size)] } ?: "${FunTextUtils.titleCase(atkType)} Strike"
            val offensive = max(attacker.attack, attacker.spAttack).toDouble()
            val defensive = if (attacker.spAttack > attacker.attack) defender.spDefense.toDouble() else defender.defense.toDouble()
            val crit = rng.nextInt(16) == 0
            val stab = if (mult > 0.0) 1.25 else 1.0
            val variance = 0.88 + rng.nextDouble() * 0.24
            val baseDamage = ((22.0 * 75.0 * (offensive / defensive.coerceAtLeast(25.0))) / 50.0 + 6.0)
            val finalDamage = (baseDamage * effectiveMult * stab * (if (crit) 1.5 else 1.0) * variance).roundToInt().coerceAtLeast(4)
            val newHp = (defenderHp - finalDamage).coerceAtLeast(0)

            val note = buildString {
                if (crit) append(" **CRIT!**")
                when {
                    mult >= 2.0 -> append(" *(Super effective ${mult}x!)*")
                    mult == 0.0 -> append(" *(Coverage hit — primary type immune)*")
                    mult < 1.0 -> append(" *(Resisted ${mult}x)*")
                }
            }
            return newHp to "**${attacker.displayName}** used **${FunTextUtils.titleCase(usedMove)}** for **$finalDamage** dmg!$note"
        }

        var turn = 1
        while (hp1 > 0 && hp2 > 0 && turn <= 14) {
            val p1First = p1.speed > p2.speed || (p1.speed == p2.speed && rng.nextBoolean())
            val turnLines = mutableListOf<String>()
            if (p1First) {
                val (newHp2, msg1) = performAttack(p1, p2, hp2)
                hp2 = newHp2
                turnLines += msg1
                if (hp2 > 0) {
                    val (newHp1, msg2) = performAttack(p2, p1, hp1)
                    hp1 = newHp1
                    turnLines += msg2
                }
            } else {
                val (newHp1, msg1) = performAttack(p2, p1, hp1)
                hp1 = newHp1
                turnLines += msg1
                if (hp1 > 0) {
                    val (newHp2, msg2) = performAttack(p1, p2, hp2)
                    hp2 = newHp2
                    turnLines += msg2
                }
            }
            log += "**Turn $turn:** ${turnLines.joinToString(" • ")}"
            turn++
        }

        val p1Won = when {
            hp1 > hp2 -> true
            hp2 > hp1 -> false
            else -> p1.bst >= p2.bst
        }
        val winner = if (p1Won) p1 else p2

        val banner = renderBattleBanner(p1, p2, hp1, maxHp1, hp2, maxHp2, p1Won)
        val eb = EmbedBuilder()
            .setColor(winner.primaryColor)
            .setTitle("⚔️ ${p1.displayName} vs ${p2.displayName}")
            .setDescription("🏆 **${winner.displayName} wins** after **${turn - 1}** turns!")
            .addField(
                p1.displayName,
                "${p1.types.joinToString("/") { FunTextUtils.titleCase(it) }}\n`HP` ${FunTextUtils.progressBar(hp1.toDouble(), maxHp1.toDouble(), 10)} $hp1/$maxHp1",
                true
            )
            .addField(
                p2.displayName,
                "${p2.types.joinToString("/") { FunTextUtils.titleCase(it) }}\n`HP` ${FunTextUtils.progressBar(hp2.toDouble(), maxHp2.toDouble(), 10)} $hp2/$maxHp2",
                true
            )
            .addField("Battle Highlights", FunTextUtils.truncate(log.takeLast(6).joinToString("\n"), 1020), false)
            .setImage("attachment://battle.png")
            .setFooter("Simulated using live PokéAPI base stats & 18-type chart")

        return eb.build() to banner
    }

    internal fun renderBattleBanner(
        p1: PokemonData,
        p2: PokemonData,
        hp1: Int,
        maxHp1: Int,
        hp2: Int,
        maxHp2: Int,
        p1Won: Boolean
    ): ByteArray {
        val width = 760
        val height = 310
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)

        // Split diagonal-feel dual-type gradient background
        g.paint = GradientPaint(0f, 0f, p1.primaryColor.darker().darker(), width.toFloat(), height.toFloat(), p2.primaryColor.darker().darker())
        g.fillRect(0, 0, width, height)
        g.color = Color(12, 15, 24, 175)
        g.fillRect(0, 0, width, height)

        // Cards for each fighter
        FunCanvasRenderer.drawRoundedCard(g, 20, 20, 320, 270, 20, Color(24, 28, 42, 220), if (p1Won) FunCanvasRenderer.ACCENT_GOLD else p1.primaryColor, if (p1Won) 3f else 1.8f)
        FunCanvasRenderer.drawRoundedCard(g, 420, 20, 320, 270, 20, Color(24, 28, 42, 220), if (!p1Won) FunCanvasRenderer.ACCENT_GOLD else p2.primaryColor, if (!p1Won) 3f else 1.8f)

        // Draw artworks in parallel
        val img1Future = FunHttpClient.supplyAsync { try { FunCanvasRenderer.downloadImage(p1.artworkUrl) } catch (_: Exception) { null } }
        val img2Future = FunHttpClient.supplyAsync { try { FunCanvasRenderer.downloadImage(p2.artworkUrl) } catch (_: Exception) { null } }
        val img1 = img1Future.join()
        val img2 = img2Future.join()
        if (img1 != null) g.drawImage(FunCanvasRenderer.scaleImage(img1, 165, 165), 98, 42, null)
        if (img2 != null) g.drawImage(FunCanvasRenderer.scaleImage(img2, 165, 165), 498, 42, null)

        // VS emblem
        FunCanvasRenderer.drawRoundedCard(g, width / 2 - 32, height / 2 - 32, 64, 64, 32, FunCanvasRenderer.ACCENT_RED, FunCanvasRenderer.TEXT_PRIMARY, 2.5f)
        FunCanvasRenderer.drawCenteredText(g, "VS", width / 2, height / 2, FunCanvasRenderer.sansBold(26), Color.WHITE)

        // Fighter info & HP bars
        drawFighterFooter(g, p1, hp1, maxHp1, 180, p1Won)
        drawFighterFooter(g, p2, hp2, maxHp2, 580, !p1Won)

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun drawFighterFooter(
        g: java.awt.Graphics2D,
        p: PokemonData,
        hp: Int,
        maxHp: Int,
        centerX: Int,
        isWinner: Boolean
    ) {
        val label = if (isWinner) "★ ${p.displayName}" else p.displayName
        FunCanvasRenderer.drawFittedText(g, label, centerX, 232, 280, FunCanvasRenderer.sansBold(20), if (isWinner) FunCanvasRenderer.ACCENT_GOLD else FunCanvasRenderer.TEXT_PRIMARY, centered = true)
        val barX = centerX - 115
        val barY = 248
        val barW = 230
        val barH = 14
        FunCanvasRenderer.drawRoundedCard(g, barX, barY, barW, barH, 8, Color(45, 50, 68))
        val ratio = (hp.toDouble() / maxHp.coerceAtLeast(1)).coerceIn(0.0, 1.0)
        val fillW = (barW * ratio).roundToInt()
        if (fillW > 0) {
            val hpColor = when {
                ratio > 0.5 -> FunCanvasRenderer.ACCENT_GREEN
                ratio > 0.2 -> FunCanvasRenderer.ACCENT_YELLOW
                else -> FunCanvasRenderer.ACCENT_RED
            }
            FunCanvasRenderer.drawRoundedCard(g, barX, barY, fillW.coerceAtLeast(8), barH, 8, hpColor)
        }
        FunCanvasRenderer.drawCenteredText(g, "$hp / $maxHp HP  •  BST ${p.bst}", centerX, 278, FunCanvasRenderer.sansPlain(13), FunCanvasRenderer.TEXT_MUTED)
    }

    // ==================== Button Router ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        if (parts.size < 4) return
        when (parts[1]) {
            "poke" -> handlePokedexButton(event, parts[2], parts[3])
            "wtp" -> handleWhosThatButton(event, parts)
            "pokebattle" -> handleBattleButton(event, parts[3])
        }
    }

    private fun handlePokedexButton(event: ButtonInteractionEvent, action: String, sid: String) {
        val session = pokedexSessions.get(sid)
        if (session == null) {
            event.reply("This Pokédex card expired. Run `/pokemon info` again!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "shiny" -> {
                val isShiny = synchronized(session) {
                    session.shiny = !session.shiny
                    session.shiny
                }
                event.editMessageEmbeds(buildPokedexEmbed(session.data, isShiny))
                    .setComponents(buildPokedexButtons(sid, session.data, isShiny))
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "random" -> {
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val nextId = ThreadLocalRandom.current().nextInt(1, 1026)
                            val next = fetchPokemon(nextId.toString(), includeSpecies = true)
                            val newSid = pokedexSessions.create(PokedexSession(next, shiny = false))
                            event.hook.editOriginalEmbeds(buildPokedexEmbed(next, shiny = false))
                                .setComponents(buildPokedexButtons(newSid, next, shiny = false))
                                .setAllowedMentions(emptyList())
                                .queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't roll another Pokémon: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
        }
    }

    private fun handleWhosThatButton(event: ButtonInteractionEvent, parts: List<String>) {
        val action = parts[2]
        val sid = parts[3]
        val session = whosThatSessions.get(sid)
        if (session == null) {
            event.reply("This Who's That Pokémon round expired. Run `/pokemon whosthat`!").setEphemeral(true).queue()
            return
        }
        when (action) {
            "guess" -> {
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
                    event.reply("This round was already answered! Click **Next Pokémon**.").setEphemeral(true).queue()
                    return
                }
                val feedback = if (correct) {
                    "✅ **${event.user.effectiveName}** nailed it! Streak: **$newStreak** 🔥"
                } else {
                    "❌ **${event.user.effectiveName}** guessed **${session.options.getOrElse(idx) { "?" }}** — it was **${session.target.displayName}**!"
                }
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val revealedPng = renderSilhouetteCard(session.target, revealed = true, newStreak)
                            event.hook.editOriginalEmbeds(buildWhosThatEmbed(session, revealed = true, feedback = feedback))
                                .setFiles(FileUpload.fromData(revealedPng, "whosthat.png"))
                                .setComponents(buildWhosThatButtons(sid, session, revealed = true, pickedIndex = idx))
                                .setAllowedMentions(emptyList())
                                .queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't reveal the Pokémon card: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "next" -> {
                val canLoad = synchronized(session) {
                    if (session.loadingNext) false else {
                        session.loadingNext = true
                        true
                    }
                }
                if (!canLoad) {
                    event.reply("Already loading the next Pokémon…").setEphemeral(true).queue()
                    return
                }
                val currentStreak = synchronized(session) { session.streak }
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val nextRound = createWhosThatRound(event.user.idLong, session.generation, currentStreak)
                            val newSid = whosThatSessions.create(nextRound)
                            val silhouettePng = renderSilhouetteCard(nextRound.target, revealed = false, nextRound.streak)
                            event.hook.editOriginalEmbeds(buildWhosThatEmbed(nextRound, revealed = false, feedback = null))
                                .setFiles(FileUpload.fromData(silhouettePng, "whosthat.png"))
                                .setComponents(buildWhosThatButtons(newSid, nextRound, revealed = false))
                                .setAllowedMentions(emptyList())
                                .queue({}, {
                                    synchronized(session) { session.loadingNext = false }
                                })
                        } catch (e: Exception) {
                            synchronized(session) { session.loadingNext = false }
                            event.hook.sendMessage("Couldn't load the next Pokémon: ${unwrapErrorMessage(e)}")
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

    private fun handleBattleButton(event: ButtonInteractionEvent, sid: String) {
        val session = battleSessions.get(sid)
        if (session == null) {
            event.reply("This battle expired. Run `/pokemon battle` again!").setEphemeral(true).queue()
            return
        }
        event.deferEdit().queue({
            FunHttpClient.runAsync {
                try {
                    val f1 = FunHttpClient.supplyAsync { fetchPokemon(session.firstQuery, includeSpecies = false) }
                    val f2 = FunHttpClient.supplyAsync { fetchPokemon(session.secondQuery, includeSpecies = false) }
                    val p1 = f1.join()
                    val p2 = f2.join()
                    val (embed, png) = runSimulatedBattle(p1, p2)
                    event.hook.editOriginalEmbeds(embed)
                        .setFiles(FileUpload.fromData(png, "battle.png"))
                        .setComponents(ActionRow.of(Button.primary("fun:pokebattle:rematch:$sid", "Rematch ⚔️")))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.sendMessage("Rematch failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .setEphemeral(true)
                        .queue()
                }
            }
        }, {})
    }

    // ==================== PokéAPI Fetcher ====================

    internal fun fetchPokemon(nameOrId: String, includeSpecies: Boolean): PokemonData {
        val cleaned = nameOrId.trim().lowercase(Locale.ENGLISH)
            .replace(".", "")
            .replace("'", "")
            .replace(Regex("\\s+"), "-")
        val slug = cleaned.toIntOrNull()?.toString() ?: cleaned
        val obj = FunHttpClient.getJsonObject(
            "https://pokeapi.co/api/v2/pokemon/${FunHttpClient.encodePathSegment(slug)}",
            cacheTtlSeconds = 3600
        )
        val id = obj.getInt("id")
        val name = obj.getString("name")
        val displayName = FunTextUtils.titleCase(name)
        val typesArr = obj.getArray("types")
        val types = (0 until typesArr.length()).map { i ->
            typesArr.getObject(i).getObject("type").getString("name")
        }
        val statsMap = mutableMapOf<String, Int>()
        val statsArr = obj.getArray("stats")
        for (i in 0 until statsArr.length()) {
            val s = statsArr.getObject(i)
            statsMap[s.getObject("stat").getString("name")] = s.getInt("base_stat")
        }
        val abilitiesArr = obj.getArray("abilities")
        val abilities = (0 until abilitiesArr.length()).map { i ->
            val a = abilitiesArr.getObject(i)
            val aName = FunTextUtils.titleCase(a.getObject("ability").getString("name"))
            if (a.getBoolean("is_hidden", false)) "$aName *(Hidden)*" else aName
        }
        val movesArr = obj.optArray("moves").orElse(null)
        val moves = if (movesArr != null) {
            (0 until minOf(movesArr.length(), 40)).map { i ->
                movesArr.getObject(i).getObject("move").getString("name")
            }
        } else emptyList()

        val official = obj.optObject("sprites").orElse(null)
            ?.optObject("other")?.orElse(null)
            ?.optObject("official-artwork")?.orElse(null)
        val artworkUrl = FunTextUtils.sanitizeHttpUrl(official?.getString("front_default", ""))
            ?: FunTextUtils.sanitizeHttpUrl(obj.optObject("sprites").orElse(null)?.getString("front_default", ""))
            ?: "https://raw.githubusercontent.com/PokeAPI/sprites/master/sprites/pokemon/other/official-artwork/$id.png"
        val shinyUrl = FunTextUtils.sanitizeHttpUrl(official?.getString("front_shiny", ""))
            ?: FunTextUtils.sanitizeHttpUrl(obj.optObject("sprites").orElse(null)?.getString("front_shiny", ""))

        val flavorText = if (includeSpecies) fetchFlavorText(id) else null

        return PokemonData(
            id = id,
            name = name,
            displayName = displayName,
            types = types.ifEmpty { listOf("normal") },
            hp = statsMap["hp"] ?: 50,
            attack = statsMap["attack"] ?: 50,
            defense = statsMap["defense"] ?: 50,
            spAttack = statsMap["special-attack"] ?: 50,
            spDefense = statsMap["special-defense"] ?: 50,
            speed = statsMap["speed"] ?: 50,
            heightDm = obj.getInt("height", 10),
            weightHg = obj.getInt("weight", 100),
            abilities = abilities.ifEmpty { listOf("None") },
            moves = moves,
            artworkUrl = artworkUrl,
            shinyArtworkUrl = shinyUrl,
            flavorText = flavorText
        )
    }

    private fun fetchFlavorText(id: Int): String? {
        return try {
            val species = FunHttpClient.getJsonObject(
                "https://pokeapi.co/api/v2/pokemon-species/$id",
                cacheTtlSeconds = 3600
            )
            val entries = species.optArray("flavor_text_entries").orElse(null) ?: return null
            for (i in 0 until entries.length()) {
                val entry = entries.getObject(i)
                val lang = entry.optObject("language").orElse(null)?.getString("name", "")
                if (lang == "en") {
                    return entry.getString("flavor_text", "")
                        .replace("\n", " ")
                        .replace("\u000c", " ")
                        .replace(Regex("\\s+"), " ")
                        .trim()
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun unwrapErrorMessage(throwable: Throwable): String {
        var current: Throwable = throwable
        var depth = 0
        while (current is java.util.concurrent.CompletionException && current.cause != null && depth < 8) {
            current = current.cause!!
            depth++
        }
        val msg = current.message?.takeIf { it.isNotBlank() } ?: current.javaClass.simpleName
        return FunTextUtils.truncate(msg, 300)
    }
}
