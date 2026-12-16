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
import java.awt.Polygon
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

internal object WorldAndGeekCommands {
    private val SCRYFALL_HEADERS = mapOf("Accept" to "application/json")
    private val GITHUB_HEADERS = mapOf("Accept" to "application/vnd.github+json")

    private val FALLBACK_RIDDLES = listOf(
        "The more you take, the more you leave behind. What am I?" to "Footsteps",
        "I speak without a mouth and hear without ears. I have nobody, but I come alive with wind. What am I?" to "An echo",
        "I have cities, but no houses. I have mountains, but no trees. I have water, but no fish. What am I?" to "A map",
        "What has keys that open no locks, space but no room, and lets you enter but never go inside?" to "A keyboard",
        "What gets wetter the more it dries?" to "A towel",
        "I am not alive, but I grow; I don't have lungs, but I need air; I don't have a mouth, but water kills me. What am I?" to "Fire",
        "What disappears as soon as you say its name?" to "Silence",
        "What runs all around a backyard, yet never moves?" to "A fence",
        "What can travel around the world while staying in a single corner?" to "A stamp",
        "The person who makes it sells it. The person who buys it never uses it. The person who uses it never knows they're using it. What is it?" to "A coffin",
        "I have branches, but no fruit, trunk, or leaves. What am I?" to "A bank",
        "What has many teeth, yet cannot bite?" to "A comb",
        "What comes once in a minute, twice in a moment, but never in a thousand years?" to "The letter M",
        "What has a head and a tail, yet no body?" to "A coin",
        "What can you break, even if you never pick it up or touch it?" to "A promise"
    )

    private data class RiddleSession(
        val riddle: String,
        val answer: String,
        var hinted: Boolean = false,
        var revealed: Boolean = false,
        var loadingNext: Boolean = false
    )

    private val riddleSessions = FunSessionStore<RiddleSession>()
    private val mcServerSessions = FunSessionStore<String>()

    // ==================== /minecraft (mcsrvstat.us + PlayerDB + mc-heads) ====================

    fun handleMinecraftSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "server" -> handleMcServer(event)
            "player" -> handleMcPlayer(event)
            else -> event.reply("Unknown `/minecraft` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleMcServer(event: SlashCommandInteractionEvent) {
        val address = event.getOption("address")?.asString?.trim().orEmpty()
        if (address.isBlank() || address.length > 120 || address.any(Char::isWhitespace)) {
            event.reply("Provide a valid Minecraft server address like `play.hypixel.net`.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val (embed, row) = fetchMcServerView(address)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal(
                        "Couldn't query Minecraft server `${FunTextUtils.truncate(address.replace("`", "'"), 80)}`: ${unwrapErrorMessage(e)}"
                    ).setAllowedMentions(emptyList()).queue()
                }
            }
        }, {})
    }

    private fun fetchMcServerView(address: String, existingSid: String? = null): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> {
        val obj = FunHttpClient.getJsonObject(
            "https://api.mcsrvstat.us/3/${FunHttpClient.encodePathSegment(address)}",
            cacheTtlSeconds = 30
        )
        val online = obj.getBoolean("online", false)
        val host = obj.getString("hostname", address).ifBlank { address }
        val eb = EmbedBuilder()
            .setColor(if (online) Color(34, 197, 94) else Color(239, 68, 68))
            .setTitle(FunTextUtils.truncate("⛏️ Minecraft Server — $host", 250))
            .setThumbnail("https://api.mcsrvstat.us/icon/${FunHttpClient.encodePathSegment(address)}")
            .setFooter("Data: api.mcsrvstat.us")

        if (!online) {
            eb.setDescription("🔴 **Offline** or unreachable.")
        } else {
            val playersObj = obj.optObject("players").orElse(null)
            val pOnline = playersObj?.getInt("online", 0) ?: 0
            val pMax = playersObj?.getInt("max", 0) ?: 0
            val version = obj.getString("version", "Unknown").ifBlank { "Unknown" }
            val software = if (obj.isNull("software")) null else obj.getString("software", "").trim().takeIf(String::isNotBlank)
            val motdLines = obj.optObject("motd").orElse(null)?.optArray("clean")?.orElse(null)?.let { arr ->
                (0 until arr.length()).mapNotNull { i ->
                    if (arr.isNull(i)) null else arr.getString(i).trim().takeIf(String::isNotBlank)
                }
            }.orEmpty()

            eb.setDescription(
                if (motdLines.isNotEmpty()) {
                    val safeMotd = FunTextUtils.sanitizeMentions(
                        FunTextUtils.truncate(motdLines.joinToString("\n"), 300).replace("``", "`\u200B`")
                    )
                    "```\n$safeMotd\n```"
                } else "🟢 **Online**"
            )
                .addField("Status", "🟢 Online", true)
                .addField("Players", "**${FunTextUtils.formatNumber(pOnline.toLong())}** / ${FunTextUtils.formatNumber(pMax.toLong())}", true)
                .addField("Version", FunTextUtils.truncate(version, 80), true)
            software?.let { eb.addField("Software", FunTextUtils.truncate(it, 200), true) }
        }
        val sid = existingSid ?: mcServerSessions.create(address)
        val row = ActionRow.of(Button.primary("fun:world:mc:$sid", "Refresh Status 🔄"))
        return eb.build() to row
    }

    private fun handleMcPlayer(event: SlashCommandInteractionEvent) {
        val username = event.getOption("username")?.asString?.trim().orEmpty()
        if (username.isBlank() || username.length > 36 || !username.all { it.isLetterOrDigit() || it == '_' || it == '-' }) {
            event.reply("Provide a valid Minecraft username (letters, digits, underscores).").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val obj = FunHttpClient.getJsonObject(
                        "https://playerdb.co/api/player/minecraft/${FunHttpClient.encodePathSegment(username)}",
                        cacheTtlSeconds = 300
                    )
                    if (!obj.getBoolean("success", false)) {
                        event.hook.editOriginal("Minecraft player `$username` was not found.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val player = obj.getObject("data").getObject("player")
                    val resolvedName = player.getString("username", username).ifBlank { username }
                    val uuid = player.getString("id", "").trim()
                    val rawUuid = player.getString("raw_id", uuid.replace("-", "")).trim()
                    val skinUrl = FunTextUtils.sanitizeHttpUrl(player.getString("skin_texture", ""), maxLength = 512)

                    val eb = EmbedBuilder()
                        .setColor(Color(74, 222, 128))
                        .setTitle(FunTextUtils.truncate("🧱 Minecraft Player — $resolvedName", 250))
                        .addField("UUID", if (uuid.isNotBlank()) "`$uuid`" else "Unknown", false)
                        .setFooter("PlayerDB + mc-heads.net")
                    if (rawUuid.isNotBlank() && rawUuid.all { it.isLetterOrDigit() }) {
                        eb.setThumbnail("https://mc-heads.net/avatar/$rawUuid/128")
                        eb.setImage("https://mc-heads.net/body/$rawUuid/right")
                    }

                    val buttons = mutableListOf<Button>()
                    if (uuid.isNotBlank() && uuid.all { it.isLetterOrDigit() || it == '-' }) {
                        buttons += Button.link("https://namemc.com/profile/$uuid", "NameMC Profile")
                    }
                    skinUrl?.let { buttons += Button.link(it, "Raw Skin PNG") }
                    val edit = event.hook.editOriginalEmbeds(eb.build()).setAllowedMentions(emptyList())
                    if (buttons.isNotEmpty()) {
                        edit.setComponents(ActionRow.of(buttons))
                    }
                    edit.queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't find Minecraft player `$username`: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    // ==================== /geo (Great-Circle Distance Map + Live USGS Earthquakes + Country Dossier) ====================

    fun handleGeoSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "distance" -> handleGeoDistance(event)
            "quakes" -> handleQuakes(event)
            "country" -> handleCountryInfo(event)
            else -> event.reply("Unknown `/geo` subcommand.").setEphemeral(true).queue()
        }
    }

    internal fun haversineKm(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6371.0088
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = (sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)).coerceIn(0.0, 1.0)
        return 2 * r * atan2(sqrt(a), sqrt(1.0 - a))
    }

    private data class GeoPlace(val name: String, val lat: Double, val lon: Double)

    private fun geocodeCity(query: String): GeoPlace? {
        val obj = FunHttpClient.getJsonObject(
            "https://geocoding-api.open-meteo.com/v1/search?name=${FunHttpClient.encode(query)}&count=1&language=en",
            cacheTtlSeconds = 3600
        )
        val arr = obj.optArray("results").orElse(null) ?: return null
        if (arr.isEmpty) return null
        val p = arr.getObject(0)
        val name = listOfNotNull(
            p.getString("name", query),
            p.getString("country", "").takeIf(String::isNotBlank)
        ).joinToString(", ")
        return GeoPlace(name, p.getDouble("latitude"), p.getDouble("longitude"))
    }

    private fun handleGeoDistance(event: SlashCommandInteractionEvent) {
        val fromQ = event.getOption("from")?.asString?.trim().orEmpty()
        val toQ = event.getOption("to")?.asString?.trim().orEmpty()
        if (fromQ.isBlank() || toQ.isBlank()) {
            event.reply("Provide both `from` and `to` city names!").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val f1 = FunHttpClient.supplyAsync { geocodeCity(fromQ) }
                    val f2 = FunHttpClient.supplyAsync { geocodeCity(toQ) }
                    val p1 = f1.join()
                    val p2 = f2.join()
                    if (p1 == null || p2 == null) {
                        event.hook.editOriginal("Couldn't find one of those locations on the map. Try clearer city names!")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val km = haversineKm(p1.lat, p1.lon, p2.lat, p2.lon)
                    val miles = km * 0.621371
                    val flightHours = km / 880.0
                    val walkDays = km / (5.0 * 24.0)
                    val lightMs = (km / 299_792.458) * 1000.0

                    val png = renderGreatCircleMap(p1.name, p1.lat, p1.lon, p2.name, p2.lat, p2.lon, km)
                    val eb = EmbedBuilder()
                        .setColor(Color(14, 165, 233))
                        .setTitle(FunTextUtils.truncate("✈️ ${p1.name}  ⇄  ${p2.name}", 250))
                        .addField("Great-Circle Distance", String.format(Locale.US, "**%,.0f km** (%,.0f mi)", km, miles), true)
                        .addField("Jet Flight (~880 km/h)", String.format(Locale.US, "~%.1f hours", flightHours), true)
                        .addField("Non-Stop Walk", String.format(Locale.US, "~%.1f days", walkDays), true)
                        .addField("Speed of Light", String.format(Locale.US, "%.2f ms", lightMs), true)
                        .setImage("attachment://flight_path.png")
                        .setFooter("Open-Meteo Geocoding • Spherical Great-Circle Arc")
                    event.hook.editOriginalEmbeds(eb.build())
                        .setFiles(FileUpload.fromData(png, "flight_path.png"))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Distance lookup failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    internal fun renderGreatCircleMap(
        name1: String, lat1: Double, lon1: Double,
        name2: String, lat2: Double, lon2: Double,
        distanceKm: Double
    ): ByteArray {
        val width = 760
        val height = 410
        val mapX = 20
        val mapY = 48
        val mapW = 720
        val mapH = 320
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(9, 14, 28), Color(16, 24, 44))

        FunCanvasRenderer.drawFittedText(g, "GREAT-CIRCLE ROUTE MAP", 24, 32, 340, FunCanvasRenderer.sansBold(18), FunCanvasRenderer.TEXT_PRIMARY)
        FunCanvasRenderer.drawFittedText(g, String.format(Locale.US, "%,.0f KM  (%,.0f MI)", distanceKm, distanceKm * 0.621371), width - 250, 32, 230, FunCanvasRenderer.monoBold(14), FunCanvasRenderer.ACCENT_GOLD)

        drawBaseWorldMap(g, mapX, mapY, mapW, mapH)

        fun px(lon: Double): Int = mapX + (((lon + 180.0) / 360.0) * mapW).roundToInt()
        fun py(lat: Double): Int = mapY + (((90.0 - lat) / 180.0) * mapH).roundToInt()

        // Spherical linear interpolation (SLERP) along great circle
        val phi1 = Math.toRadians(lat1); val lam1 = Math.toRadians(lon1)
        val phi2 = Math.toRadians(lat2); val lam2 = Math.toRadians(lon2)
        val x1 = cos(phi1) * cos(lam1); val y1 = cos(phi1) * sin(lam1); val z1 = sin(phi1)
        val x2 = cos(phi2) * cos(lam2); val y2 = cos(phi2) * sin(lam2); val z2 = sin(phi2)
        val dot = (x1 * x2 + y1 * y2 + z1 * z2).coerceIn(-1.0, 1.0)
        val omega = kotlin.math.acos(dot)
        val sinOmega = sin(omega)
        // Orthogonal unit vector for antipodal points (omega ≈ PI) so SLERP never divides by zero
        val (ox, oy, oz) = if (abs(x1) < 0.9) {
            val ux = 0.0; val uy = -z1; val uz = y1
            val len = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-9)
            Triple(ux / len, uy / len, uz / len)
        } else {
            val ux = -z1; val uy = 0.0; val uz = x1
            val len = sqrt(ux * ux + uy * uy + uz * uz).coerceAtLeast(1e-9)
            Triple(ux / len, uy / len, uz / len)
        }

        g.color = FunCanvasRenderer.ACCENT_GOLD
        g.stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
        var prevX: Int? = null
        var prevY: Int? = null
        val steps = 72
        for (i in 0..steps) {
            val t = i.toDouble() / steps
            val (xi, yi, zi) = when {
                omega < 1e-4 -> Triple(x1, y1, z1)
                sinOmega < 1e-5 -> {
                    val angle = t * PI
                    val c = cos(angle); val s = sin(angle)
                    Triple(c * x1 + s * ox, c * y1 + s * oy, c * z1 + s * oz)
                }
                else -> {
                    val s1 = sin((1.0 - t) * omega) / sinOmega
                    val s2 = sin(t * omega) / sinOmega
                    Triple(s1 * x1 + s2 * x2, s1 * y1 + s2 * y2, s1 * z1 + s2 * z2)
                }
            }
            val latI = Math.toDegrees(atan2(zi, sqrt(xi * xi + yi * yi)))
            val lonI = Math.toDegrees(atan2(yi, xi))
            val cx = px(lonI)
            val cy = py(latI)
            if (prevX != null && prevY != null && abs(cx - prevX) < 180) {
                g.drawLine(prevX, prevY, cx, cy)
            }
            prevX = cx; prevY = cy
        }

        // Endpoint pins
        for ((lat, lon, col) in listOf(Triple(lat1, lon1, FunCanvasRenderer.ACCENT_CYAN), Triple(lat2, lon2, FunCanvasRenderer.ACCENT_RED))) {
            val cx = px(lon); val cy = py(lat)
            g.color = Color(col.red, col.green, col.blue, 90)
            g.fillOval(cx - 14, cy - 14, 28, 28)
            g.color = col
            g.fillOval(cx - 6, cy - 6, 12, 12)
            g.color = Color.WHITE
            g.fillOval(cx - 2, cy - 2, 4, 4)
        }

        FunCanvasRenderer.drawFittedText(g, "FROM: $name1   →   TO: $name2", 24, 392, 712, FunCanvasRenderer.monoPlain(13), FunCanvasRenderer.TEXT_MUTED)
        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    internal data class QuakePoint(val mag: Double, val place: String, val lat: Double, val lon: Double, val depthKm: Double, val epochSec: Long, val url: String)

    private fun handleQuakes(event: SlashCommandInteractionEvent) {
        val feed = event.getOption("feed")?.asString ?: "4.5"
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val (embed, png, row) = fetchQuakesView(feed)
                    event.hook.editOriginalEmbeds(embed)
                        .setFiles(FileUpload.fromData(png, "quakes.png"))
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch USGS earthquake feed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchQuakesView(feed: String): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> {
        val safeFeed = if (feed == "2.5") "2.5" else "4.5"
        val endpoint = if (safeFeed == "2.5") "2.5_day.geojson" else "4.5_day.geojson"
        val obj = FunHttpClient.getJsonObject("https://earthquake.usgs.gov/earthquakes/feed/v1.0/summary/$endpoint", cacheTtlSeconds = 120)
        val features = obj.optArray("features").orElse(null)
        val quakes = if (features == null) emptyList() else (0 until features.length()).mapNotNull { i ->
            if (features.isNull(i)) return@mapNotNull null
            val f = features.getObject(i)
            val props = f.optObject("properties").orElse(null) ?: return@mapNotNull null
            val coords = f.optObject("geometry").orElse(null)?.optArray("coordinates")?.orElse(null) ?: return@mapNotNull null
            if (props.isNull("mag") || coords.length() < 2 || coords.isNull(0) || coords.isNull(1)) return@mapNotNull null
            val depth = if (coords.length() >= 3 && !coords.isNull(2)) coords.getDouble(2) else 10.0
            val safeUrl = FunTextUtils.sanitizeHttpUrl(props.getString("url", "")) ?: "https://earthquake.usgs.gov"
            QuakePoint(
                mag = props.getDouble("mag"),
                place = props.getString("place", "Unknown Location").ifBlank { "Unknown Location" },
                lon = coords.getDouble(0),
                lat = coords.getDouble(1),
                depthKm = depth,
                epochSec = if (props.isNull("time")) 0L else props.getLong("time", 0L) / 1000L,
                url = safeUrl
            )
        }.sortedByDescending { it.mag }

        val png = renderQuakesMap(quakes, safeFeed)
        val topLines = quakes.take(7).joinToString("\n") { q ->
            val badge = when {
                q.mag >= 6.0 -> "🔴"
                q.mag >= 5.0 -> "🟠"
                else -> "🟡"
            }
            val safePlace = FunTextUtils.escapeMarkdownLinkLabel(FunTextUtils.truncate(q.place, 60))
            String.format(Locale.US, "%s **M%.1f** — [%s](<%s>) *(%.0f km deep, <t:%d:R>)*", badge, q.mag, safePlace, q.url, q.depthKm, q.epochSec)
        }.ifBlank { "No earthquakes matching this threshold in the past 24 hours." }

        val eb = EmbedBuilder()
            .setColor(Color(239, 68, 68))
            .setTitle("🌋 Live Global Earthquakes (Past 24h • M$safeFeed+)")
            .setDescription(FunTextUtils.truncate("**${quakes.size}** events recorded globally.\n\n$topLines", 4000))
            .setImage("attachment://quakes.png")
            .setFooter("Live USGS Seismic GeoJSON Feed")

        val row = ActionRow.of(
            Button.primary("fun:world:quakes:$safeFeed", "Refresh Live Feed 🔄"),
            Button.secondary("fun:world:quakes:${if (safeFeed == "2.5") "4.5" else "2.5"}", if (safeFeed == "2.5") "Switch to M4.5+" else "Switch to M2.5+")
        )
        return Triple(eb.build(), png, row)
    }

    internal fun renderQuakesMap(quakes: List<QuakePoint>, feed: String): ByteArray {
        val width = 760
        val height = 410
        val mapX = 20
        val mapY = 48
        val mapW = 720
        val mapH = 320
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(14, 12, 22), Color(24, 18, 32))

        FunCanvasRenderer.drawFittedText(g, "USGS LIVE SEISMIC ACTIVITY (M$feed+ / 24H)", 24, 32, 480, FunCanvasRenderer.sansBold(17), FunCanvasRenderer.TEXT_PRIMARY)
        FunCanvasRenderer.drawFittedText(g, "${quakes.size} EVENTS", width - 130, 32, 110, FunCanvasRenderer.monoBold(15), FunCanvasRenderer.ACCENT_ORANGE)

        drawBaseWorldMap(g, mapX, mapY, mapW, mapH)

        fun px(lon: Double): Int = mapX + (((lon + 180.0) / 360.0) * mapW).roundToInt()
        fun py(lat: Double): Int = mapY + (((90.0 - lat) / 180.0) * mapH).roundToInt()

        for (q in quakes.reversed()) {
            val cx = px(q.lon)
            val cy = py(q.lat)
            val r = ((q.mag - 1.8) * 5.2).roundToInt().coerceIn(5, 30)
            val col = when {
                q.mag >= 6.0 -> FunCanvasRenderer.ACCENT_RED
                q.mag >= 5.0 -> FunCanvasRenderer.ACCENT_ORANGE
                else -> FunCanvasRenderer.ACCENT_GOLD
            }
            g.color = Color(col.red, col.green, col.blue, 65)
            g.fillOval(cx - r, cy - r, r * 2, r * 2)
            g.color = col
            g.stroke = BasicStroke(1.8f)
            g.drawOval(cx - r, cy - r, r * 2, r * 2)
            g.fillOval(cx - 3, cy - 3, 6, 6)
        }

        FunCanvasRenderer.drawFittedText(g, "🟡 M2.5–4.9   🟠 M5.0–5.9   🔴 M6.0+   •   Ring radius scales with magnitude", 24, 392, 712, FunCanvasRenderer.sansPlain(12), FunCanvasRenderer.TEXT_MUTED)
        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun drawBaseWorldMap(g: java.awt.Graphics2D, mapX: Int, mapY: Int, mapW: Int, mapH: Int) {
        FunCanvasRenderer.drawRoundedCard(g, mapX, mapY, mapW, mapH, 12, Color(11, 23, 46), Color(46, 66, 104), 1.5f)
        fun px(lon: Double): Int = mapX + (((lon + 180.0) / 360.0) * mapW).roundToInt()
        fun py(lat: Double): Int = mapY + (((90.0 - lat) / 180.0) * mapH).roundToInt()

        g.color = Color(255, 255, 255, 20)
        g.stroke = BasicStroke(1f)
        for (glon in -150..150 step 30) g.drawLine(px(glon.toDouble()), mapY, px(glon.toDouble()), mapY + mapH)
        for (glat in -60..60 step 30) g.drawLine(mapX, py(glat.toDouble()), mapX + mapW, py(glat.toDouble()))

        val continents = listOf(
            listOf(-166.0 to 65.0, -140.0 to 70.0, -95.0 to 70.0, -64.0 to 60.0, -55.0 to 47.0, -70.0 to 42.0, -80.0 to 25.0, -88.0 to 21.0, -78.0 to 9.0, -95.0 to 16.0, -110.0 to 24.0, -124.0 to 40.0, -135.0 to 57.0),
            listOf(-52.0 to 60.0, -22.0 to 70.0, -25.0 to 82.0, -60.0 to 80.0, -56.0 to 68.0),
            listOf(-78.0 to 9.0, -62.0 to 10.0, -35.0 to -6.0, -40.0 to -22.0, -54.0 to -35.0, -67.0 to -55.0, -74.0 to -50.0, -71.0 to -18.0, -81.0 to -5.0),
            listOf(-10.0 to 37.0, -9.0 to 43.0, 2.0 to 51.0, 10.0 to 58.0, 28.0 to 70.0, 60.0 to 68.0, 50.0 to 48.0, 30.0 to 46.0, 24.0 to 38.0, 12.0 to 44.0, 3.0 to 42.0),
            listOf(-17.0 to 15.0, -6.0 to 35.0, 11.0 to 37.0, 33.0 to 31.0, 43.0 to 12.0, 51.0 to 11.0, 41.0 to -12.0, 33.0 to -26.0, 20.0 to -35.0, 13.0 to -17.0, 9.0 to 4.0, -8.0 to 5.0),
            listOf(28.0 to 41.0, 50.0 to 48.0, 60.0 to 68.0, 105.0 to 75.0, 170.0 to 66.0, 160.0 to 52.0, 140.0 to 44.0, 122.0 to 30.0, 108.0 to 20.0, 100.0 to 12.0, 96.0 to 16.0, 78.0 to 8.0, 68.0 to 23.0, 55.0 to 25.0, 36.0 to 35.0),
            listOf(114.0 to -22.0, 130.0 to -12.0, 143.0 to -11.0, 153.0 to -27.0, 149.0 to -37.0, 136.0 to -35.0, 115.0 to -34.0)
        )
        for (pts in continents) {
            val poly = Polygon()
            for ((clon, clat) in pts) poly.addPoint(px(clon), py(clat))
            g.color = Color(32, 54, 82)
            g.fillPolygon(poly)
            g.color = Color(64, 98, 138)
            g.drawPolygon(poly)
        }
    }

    private fun handleCountryInfo(event: SlashCommandInteractionEvent) {
        val query = event.getOption("name")?.asString?.trim().orEmpty()
        val country = if (query.isBlank()) {
            FunGeoAndGameData.countries[ThreadLocalRandom.current().nextInt(FunGeoAndGameData.countries.size)]
        } else {
            FunGeoAndGameData.countries.firstOrNull {
                it.name.equals(query, ignoreCase = true) || it.code.equals(query, ignoreCase = true)
            } ?: FunGeoAndGameData.countries.firstOrNull {
                it.name.contains(query, ignoreCase = true) || it.capital.contains(query, ignoreCase = true)
            }
        }
        if (country == null) {
            event.reply("Couldn't find a country matching `${FunTextUtils.truncate(query, 40)}`.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val wikiIntro = try {
                        val slug = FunHttpClient.encodePathSegment(country.name.replace(' ', '_'))
                        FunHttpClient.getJsonObject("https://en.wikipedia.org/api/rest_v1/page/summary/$slug", cacheTtlSeconds = 3600)
                            .getString("extract", "")
                    } catch (_: Exception) {
                        ""
                    }
                    val density = country.population.toDouble() / country.areaKm2.coerceAtLeast(1L)
                    val eb = EmbedBuilder()
                        .setColor(Color(16, 185, 129))
                        .setTitle("🌍 ${country.name} (${country.code.uppercase()})")
                        .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(wikiIntro.ifBlank { "A nation in ${country.region}." }), 600))
                        .addField("Capital", country.capital, true)
                        .addField("Region", country.region, true)
                        .addField("Population", FunTextUtils.formatNumber(country.population), true)
                        .addField("Land Area", "${FunTextUtils.formatNumber(country.areaKm2)} km²", true)
                        .addField("Density", String.format(Locale.US, "%,.1f / km²", density), true)
                        .setThumbnail(country.flagUrl)
                        .setFooter("World Atlas + FlagCDN + Wikipedia")
                    event.hook.editOriginalEmbeds(eb.build()).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't load country details: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    // ==================== /github ====================

    fun handleGithubSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "repo" -> handleGithubRepo(event)
            "user" -> handleGithubUser(event)
            else -> event.reply("Unknown `/github` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleGithubRepo(event: SlashCommandInteractionEvent) {
        val raw = event.getOption("repo")?.asString?.trim()?.removePrefix("https://github.com/")?.trim('/').orEmpty()
        val parts = raw.split('/').filter { it.isNotBlank() }
        if (parts.size != 2) {
            event.reply("Provide a repository in `owner/name` format, e.g. `paintdev/veryGoodBot`.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val url = "https://api.github.com/repos/${FunHttpClient.encodePathSegment(parts[0])}/${FunHttpClient.encodePathSegment(parts[1])}"
                    val r = FunHttpClient.getJsonObject(url, cacheTtlSeconds = 180, extraHeaders = GITHUB_HEADERS)
                    val fullName = r.getString("full_name", raw).ifBlank { raw }
                    val htmlUrl = FunTextUtils.sanitizeHttpUrl(r.getString("html_url", ""), maxLength = 512) ?: "https://github.com"
                    val desc = if (r.isNull("description")) "No description provided." else r.getString("description", "").ifBlank { "No description provided." }
                    val lang = if (r.isNull("language")) "Mixed / None" else r.getString("language", "Unknown").ifBlank { "Mixed / None" }
                    val license = r.optObject("license").orElse(null)?.let { lic ->
                        if (lic.isNull("spdx_id")) null else lic.getString("spdx_id", "").trim().takeIf(String::isNotBlank)
                    } ?: "None"
                    val topics = r.optArray("topics").orElse(null)?.let { arr ->
                        (0 until minOf(arr.length(), 6)).mapNotNull { i ->
                            if (arr.isNull(i)) null else arr.getString(i).trim().takeIf(String::isNotBlank)?.let { "`${it.replace("`", "'")}`" }
                        }
                    }.orEmpty()
                    val avatar = FunTextUtils.sanitizeHttpUrl(r.optObject("owner").orElse(null)?.getString("avatar_url", ""))
                    val defaultBranch = r.getString("default_branch", "main").ifBlank { "main" }.replace("`", "'")

                    val eb = EmbedBuilder()
                        .setColor(Color(36, 41, 47))
                        .setTitle(FunTextUtils.truncate("🐙 $fullName", 250), htmlUrl)
                        .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(desc), 700))
                        .addField("⭐ Stars", FunTextUtils.formatNumber(r.getLong("stargazers_count", 0)), true)
                        .addField("🍴 Forks", FunTextUtils.formatNumber(r.getLong("forks_count", 0)), true)
                        .addField("🐛 Open Issues", FunTextUtils.formatNumber(r.getLong("open_issues_count", 0)), true)
                        .addField("Language", FunTextUtils.truncate(lang, 100), true)
                        .addField("License", FunTextUtils.truncate(license, 100), true)
                        .addField("Default Branch", "`${FunTextUtils.truncate(defaultBranch, 80)}`", true)
                        .setFooter("GitHub REST API • Updated ${r.getString("pushed_at", "").take(10).ifBlank { "Unknown" }}")
                    if (topics.isNotEmpty()) eb.addField("Topics", FunTextUtils.truncate(topics.joinToString(" "), 500), false)
                    avatar?.let { eb.setThumbnail(it) }

                    event.hook.editOriginalEmbeds(eb.build())
                        .setComponents(ActionRow.of(Button.link(htmlUrl, "Open on GitHub")))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal(
                        "Couldn't fetch GitHub repo `${FunTextUtils.truncate(raw.replace("`", "'"), 80)}`: ${unwrapErrorMessage(e)}"
                    ).setAllowedMentions(emptyList()).queue()
                }
            }
        }, {})
    }

    private fun handleGithubUser(event: SlashCommandInteractionEvent) {
        val username = event.getOption("username")?.asString?.trim().orEmpty()
        if (username.isBlank() || username.contains('/')) {
            event.reply("Provide a valid GitHub username.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val enc = FunHttpClient.encodePathSegment(username)
                    val uF = FunHttpClient.supplyAsync {
                        FunHttpClient.getJsonObject("https://api.github.com/users/$enc", cacheTtlSeconds = 180, extraHeaders = GITHUB_HEADERS)
                    }
                    val reposF = FunHttpClient.supplyAsync {
                        try {
                            FunHttpClient.getJsonArray("https://api.github.com/users/$enc/repos?sort=updated&per_page=15", cacheTtlSeconds = 180, extraHeaders = GITHUB_HEADERS)
                        } catch (_: Exception) { null }
                    }
                    val u = uF.join()
                    val reposArr = reposF.join()

                    val login = u.getString("login", username).ifBlank { username }
                    val name = if (u.isNull("name")) login else u.getString("name", login).ifBlank { login }
                    val bio = if (u.isNull("bio")) "" else u.getString("bio", "")
                    val htmlUrl = FunTextUtils.sanitizeHttpUrl(u.getString("html_url", ""), maxLength = 512) ?: "https://github.com"
                    val avatar = FunTextUtils.sanitizeHttpUrl(u.getString("avatar_url", ""))

                    val topRepos = if (reposArr != null && !reposArr.isEmpty) {
                        (0 until reposArr.length())
                            .mapNotNull { if (reposArr.isNull(it)) null else reposArr.getObject(it) }
                            .sortedByDescending { it.getInt("stargazers_count", 0) }
                            .take(3)
                            .joinToString("\n") { r ->
                                val rName = FunTextUtils.escapeMarkdownLinkLabel(FunTextUtils.truncate(r.getString("name", "repo").ifBlank { "repo" }, 80))
                                val rUrl = FunTextUtils.sanitizeHttpUrl(r.getString("html_url", "")) ?: htmlUrl
                                val stars = r.getInt("stargazers_count", 0)
                                val rawLang = if (r.isNull("language")) "" else r.getString("language", "").trim()
                                val rLang = if (rawLang.isBlank()) "" else " • `${rawLang.replace("`", "'")}`"
                                "• [$rName](<$rUrl>) — ⭐ $stars$rLang"
                            }.ifBlank { "*No public repositories*" }
                    } else "*No public repositories*"

                    val eb = EmbedBuilder()
                        .setColor(Color(88, 101, 242))
                        .setTitle(FunTextUtils.truncate("🐙 $name (@$login)", 250), htmlUrl)
                        .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(bio.ifBlank { "GitHub Developer" }), 500))
                        .addField("Public Repos", "${u.getInt("public_repos", 0)}", true)
                        .addField("Followers", FunTextUtils.formatNumber(u.getLong("followers", 0)), true)
                        .addField("Following", FunTextUtils.formatNumber(u.getLong("following", 0)), true)
                        .addField("Top Repositories", FunTextUtils.truncate(topRepos, 1000), false)
                        .setFooter("Joined GitHub ${u.getString("created_at", "").take(10).ifBlank { "Unknown" }}")
                    avatar?.let { eb.setThumbnail(it) }

                    event.hook.editOriginalEmbeds(eb.build())
                        .setComponents(ActionRow.of(Button.link(htmlUrl, "GitHub Profile")))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal(
                        "Couldn't find GitHub user `${FunTextUtils.truncate(username.replace("`", "'"), 60)}`: ${unwrapErrorMessage(e)}"
                    ).setAllowedMentions(emptyList()).queue()
                }
            }
        }, {})
    }

    // ==================== /mtg (Scryfall API) ====================

    fun handleMtgSlash(event: SlashCommandInteractionEvent) {
        val query = event.getOption("card")?.asString?.trim()?.takeIf { it.isNotBlank() }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val (embed, row) = fetchScryfallCard(query)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    val msg = if (query == null) {
                        "Couldn't roll a random MTG card: ${unwrapErrorMessage(e)}"
                    } else {
                        "Couldn't find MTG card `${FunTextUtils.truncate(query.replace("`", "'"), 50)}`: ${unwrapErrorMessage(e)}"
                    }
                    event.hook.editOriginal(msg).setAllowedMentions(emptyList()).queue()
                }
            }
        }, {})
    }

    private fun fetchScryfallCard(query: String?): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> {
        val url = if (query == null) {
            "https://api.scryfall.com/cards/random"
        } else {
            "https://api.scryfall.com/cards/named?fuzzy=${FunHttpClient.encode(query)}"
        }
        val c = FunHttpClient.getJsonObject(url, cacheTtlSeconds = if (query == null) 0 else 600, extraHeaders = SCRYFALL_HEADERS)
        val name = c.getString("name", "Card").ifBlank { "Card" }
        val mana = c.getString("mana_cost", "").ifBlank {
            c.optArray("card_faces").orElse(null)?.takeIf { !it.isEmpty }
                ?.getObject(0)?.getString("mana_cost", "")?.ifBlank { null } ?: "—"
        }
        val typeLine = c.getString("type_line", "").ifBlank { "Magic Card" }
        val oracle = c.getString("oracle_text", "").ifBlank {
            c.optArray("card_faces").orElse(null)?.takeIf { !it.isEmpty }
                ?.getObject(0)?.getString("oracle_text", "")?.ifBlank { null } ?: "No rules text."
        }
        val flavor = c.getString("flavor_text", "")
        val setName = c.getString("set_name", "MTG").ifBlank { "MTG" }
        val rarity = FunTextUtils.titleCase(c.getString("rarity", "common")).ifBlank { "Common" }
        val usd = c.optObject("prices").orElse(null)?.let { prices ->
            if (prices.isNull("usd")) null else prices.getString("usd", "").trim().takeIf(String::isNotBlank)?.let { "$$it" }
        } ?: "N/A"
        val scryfallUrl = FunTextUtils.sanitizeHttpUrl(c.getString("scryfall_uri", ""), maxLength = 512) ?: "https://scryfall.com"
        val imgUrl = FunTextUtils.sanitizeHttpUrl(c.optObject("image_uris").orElse(null)?.getString("normal", ""))
            ?: FunTextUtils.sanitizeHttpUrl(
                c.optArray("card_faces").orElse(null)?.takeIf { !it.isEmpty }
                    ?.getObject(0)?.optObject("image_uris")?.orElse(null)?.getString("normal", "")
            )

        val rarityColor = when (rarity.lowercase()) {
            "mythic" -> Color(239, 68, 68)
            "rare" -> Color(234, 179, 8)
            "uncommon" -> Color(148, 163, 184)
            else -> Color(71, 85, 105)
        }
        val desc = buildString {
            appendLine("**${FunTextUtils.truncate(typeLine, 120)}**  •  `${mana.replace("`", "'")}`")
            appendLine()
            append(FunTextUtils.truncate(oracle, 1100))
            if (flavor.isNotBlank()) append("\n\n*${FunTextUtils.truncate(flavor, 300)}*")
        }
        val eb = EmbedBuilder()
            .setColor(rarityColor)
            .setTitle(FunTextUtils.truncate(name, 250), scryfallUrl)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(desc), 4000))
            .addField("Set", FunTextUtils.truncate(setName, 200), true)
            .addField("Rarity", rarity, true)
            .addField("Price (USD)", usd, true)
            .setFooter("Scryfall API • Magic: The Gathering")
        imgUrl?.let { eb.setImage(it) }

        val row = ActionRow.of(
            Button.primary("fun:world:mtg:random", "Random Card 🎲"),
            Button.link(scryfallUrl, "Scryfall")
        )
        return eb.build() to row
    }

    // ==================== /riddle ====================

    fun handleRiddleSlash(event: SlashCommandInteractionEvent) {
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val session = fetchRiddleSession()
                    val sid = riddleSessions.create(session)
                    val (embed, row) = buildRiddleView(sid, session)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch a riddle right now: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchRiddleSession(): RiddleSession {
        return try {
            val obj = FunHttpClient.getJsonObject("https://riddles-api.vercel.app/random", timeoutSeconds = 5)
            val r = obj.getString("riddle", "").trim()
            val a = obj.getString("answer", "").trim()
            if (r.isNotBlank() && a.isNotBlank()) RiddleSession(r, a) else fallbackRiddle()
        } catch (_: Exception) {
            fallbackRiddle()
        }
    }

    private fun fallbackRiddle(): RiddleSession {
        val (r, a) = FALLBACK_RIDDLES[ThreadLocalRandom.current().nextInt(FALLBACK_RIDDLES.size)]
        return RiddleSession(r, a)
    }

    private fun buildRiddleView(sid: String, s: RiddleSession): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val eb = EmbedBuilder()
            .setColor(if (s.revealed) FunCanvasRenderer.ACCENT_GREEN else Color(139, 92, 246))
            .setTitle("🧩 Riddle Me This…")
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(s.riddle), 3500))
            .setFooter("Think before clicking Reveal!")
        if (s.hinted && !s.revealed) {
            val words = s.answer.split(Regex("\\s+")).filter { it.isNotBlank() }
            val masked = words.joinToString(" ") { w ->
                if (w.length <= 1) w else "${w.first()}${"•".repeat(w.length - 1)}"
            }.replace("`", "'")
            eb.addField("💡 Hint", "`${FunTextUtils.truncate(masked, 900)}` (${words.size} word${if (words.size == 1) "" else "s"})", false)
        }
        if (s.revealed) {
            eb.addField("✅ Answer", "**${FunTextUtils.truncate(FunTextUtils.sanitizeMentions(s.answer), 950)}**", false)
        }
        val row = ActionRow.of(
            Button.secondary("fun:world:riddle:hint:$sid", "💡 Hint").withDisabled(s.hinted || s.revealed),
            Button.success("fun:world:riddle:reveal:$sid", "👀 Reveal Answer").withDisabled(s.revealed),
            Button.primary("fun:world:riddle:next:$sid", "Next Riddle 🎲")
        )
        eb.build() to row
    }

    // ==================== Button Router ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        // fun:world:<kind>:...
        if (parts.size < 4) return
        when (parts[2]) {
            "mc" -> {
                val sid = parts[3]
                val addr = mcServerSessions.get(sid)
                if (addr == null) {
                    event.reply("This Minecraft status card expired. Run `/minecraft server` again!").setEphemeral(true).queue()
                    return
                }
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val (embed, row) = fetchMcServerView(addr, existingSid = sid)
                            event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't refresh server status: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "quakes" -> {
                val feed = parts[3]
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val (embed, png, row) = fetchQuakesView(feed)
                            event.hook.editOriginalEmbeds(embed)
                                .setFiles(FileUpload.fromData(png, "quakes.png"))
                                .setComponents(row)
                                .setAllowedMentions(emptyList())
                                .queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't refresh earthquakes: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "mtg" -> {
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val (embed, row) = fetchScryfallCard(null)
                            event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't roll another MTG card: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "riddle" -> {
                val action = parts[3]
                val sid = parts.getOrNull(4) ?: return
                if (action == "next") {
                    val existing = riddleSessions.get(sid)
                    if (existing != null) {
                        val canLoad = synchronized(existing) {
                            if (existing.loadingNext) false else {
                                existing.loadingNext = true
                                true
                            }
                        }
                        if (!canLoad) {
                            event.reply("Already loading the next riddle…").setEphemeral(true).queue()
                            return
                        }
                    }
                    event.deferEdit().queue({
                        FunHttpClient.runAsync {
                            try {
                                val next = fetchRiddleSession()
                                val newSid = riddleSessions.create(next)
                                val (embed, row) = buildRiddleView(newSid, next)
                                event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue({}, {
                                    if (existing != null) synchronized(existing) { existing.loadingNext = false }
                                })
                            } catch (e: Exception) {
                                if (existing != null) synchronized(existing) { existing.loadingNext = false }
                                event.hook.sendMessage("Couldn't load the next riddle: ${unwrapErrorMessage(e)}")
                                    .setAllowedMentions(emptyList())
                                    .setEphemeral(true)
                                    .queue()
                            }
                        }
                    }, {
                        if (existing != null) synchronized(existing) { existing.loadingNext = false }
                    })
                    return
                }
                val s = riddleSessions.get(sid)
                if (s == null) {
                    event.reply("This riddle expired. Run `/riddle` for a fresh one!").setEphemeral(true).queue()
                    return
                }
                val rejectMsg = synchronized(s) {
                    when (action) {
                        "hint" -> when {
                            s.revealed -> "This riddle's answer is already revealed!"
                            s.hinted -> "The hint is already shown!"
                            else -> { s.hinted = true; null }
                        }
                        "reveal" -> if (s.revealed) "This riddle's answer is already revealed!" else {
                            s.revealed = true
                            null
                        }
                        else -> "Unknown riddle action."
                    }
                }
                if (rejectMsg != null) {
                    event.reply(rejectMsg).setEphemeral(true).queue()
                    return
                }
                val (embed, row) = buildRiddleView(sid, s)
                event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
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
