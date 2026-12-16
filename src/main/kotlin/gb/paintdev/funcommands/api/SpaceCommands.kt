package gb.paintdev.funcommands.api

import gb.paintdev.funcommands.core.FunCanvasRenderer
import gb.paintdev.funcommands.core.FunHttpClient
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
import java.awt.Polygon
import java.time.Instant
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin

internal object SpaceCommands {
    private data class LaunchItem(
        val name: String,
        val status: String,
        val netEpoch: Long?,
        val rocket: String,
        val provider: String,
        val pad: String,
        val missionDesc: String,
        val imageUrl: String?
    )

    private data class NasaImageItem(
        val title: String,
        val description: String,
        val dateCreated: String,
        val center: String,
        val imageUrl: String
    )

    private data class SpaceNewsItem(
        val title: String,
        val summary: String,
        val newsSite: String,
        val url: String,
        val imageUrl: String?,
        val publishedAt: String
    )

    private data class PagedSession<T>(val title: String, val items: List<T>, var index: Int)

    private val launchSessions = FunSessionStore<PagedSession<LaunchItem>>()
    private val nasaSessions = FunSessionStore<PagedSession<NasaImageItem>>()
    private val newsSessions = FunSessionStore<PagedSession<SpaceNewsItem>>()

    fun handleSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "iss" -> handleIss(event)
            "launches" -> handleLaunches(event)
            "nasa" -> handleNasaImages(event)
            "news" -> handleSpaceNews(event)
            else -> event.reply("Unknown `/space` subcommand.").setEphemeral(true).queue()
        }
    }

    // ==================== Live ISS Tracker + Rendered World Map ====================

    private fun handleIss(event: SlashCommandInteractionEvent) {
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val (embed, png) = fetchAndRenderIss()
                    event.hook.editOriginalEmbeds(embed)
                        .setFiles(FileUpload.fromData(png, "iss_map.png"))
                        .setComponents(ActionRow.of(Button.primary("fun:space:iss:refresh", "Refresh Live Position 🛰️")))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch live ISS telemetry: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchAndRenderIss(): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray> {
        val iss = FunHttpClient.getJsonObject("https://api.wheretheiss.at/v1/satellites/25544")
        val lat = iss.getDouble("latitude")
        val lon = iss.getDouble("longitude")
        val altKm = iss.getDouble("altitude")
        val velKmh = iss.getDouble("velocity")
        val visibility = iss.getString("visibility", "unknown")

        val locationLabel = reverseGeocodeRegion(lat, lon)
        val latStr = String.format(Locale.US, "%.2f° %s", abs(lat), if (lat >= 0) "N" else "S")
        val lonStr = String.format(Locale.US, "%.2f° %s", abs(lon), if (lon >= 0) "E" else "W")

        val png = renderIssMap(lat, lon, altKm, velKmh, locationLabel)
        val eb = EmbedBuilder()
            .setColor(Color(14, 165, 233))
            .setTitle("🛰️ International Space Station — Live Telemetry")
            .setDescription("Currently orbiting over **$locationLabel**")
            .addField("Coordinates", "`$latStr, $lonStr`", true)
            .addField("Altitude", String.format(Locale.US, "`%.1f km` (%.1f mi)", altKm, altKm * 0.621371), true)
            .addField("Velocity", String.format(Locale.US, "`%,.0f km/h`", velKmh), true)
            .addField("Lighting", if (visibility == "daylight") "☀️ In Sunlight" else "🌑 In Earth's Shadow", true)
            .addField("Timestamp", "<t:${Instant.now().epochSecond}:R>", true)
            .setImage("attachment://iss_map.png")
            .setFooter("Data: WhereTheISS.at • 51.6° Inclination Orbit")
        return eb.build() to png
    }

    private fun reverseGeocodeRegion(lat: Double, lon: Double): String {
        return try {
            val url = String.format(
                Locale.US,
                "https://api.bigdatacloud.net/data/reverse-geocode-client?latitude=%.4f&longitude=%.4f&localityLanguage=en",
                lat,
                lon
            )
            val geo = FunHttpClient.getJsonObject(url, timeoutSeconds = 4)
            val country = geo.getString("countryName", "").trim()
            val sub = geo.getString("principalSubdivision", "").trim()
            val locality = geo.getString("locality", "").trim()
            when {
                country.isNotBlank() && sub.isNotBlank() -> "$sub, $country"
                country.isNotBlank() -> country
                locality.isNotBlank() -> locality
                else -> "Open Ocean"
            }
        } catch (_: Exception) {
            "Earth Orbit"
        }
    }

    internal fun renderIssMap(lat: Double, lon: Double, altKm: Double, velKmh: Double, locationLabel: String): ByteArray {
        val width = 760
        val height = 410
        val mapX = 20
        val mapY = 48
        val mapW = 720
        val mapH = 320
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)

        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(8, 13, 28), Color(13, 21, 40))

        // Title bar
        FunCanvasRenderer.drawFittedText(g, "ISS LIVE ORBITAL TRACKER", 24, 32, 340, FunCanvasRenderer.sansBold(18), FunCanvasRenderer.TEXT_PRIMARY)
        FunCanvasRenderer.drawFittedText(
            g,
            String.format(Locale.US, "%.1f km • %,.0f km/h", altKm, velKmh),
            width - 24 - 230,
            32,
            230,
            FunCanvasRenderer.monoBold(14),
            FunCanvasRenderer.ACCENT_CYAN
        )

        // Ocean canvas
        FunCanvasRenderer.drawRoundedCard(g, mapX, mapY, mapW, mapH, 12, Color(11, 25, 52), Color(46, 68, 108), 1.5f)

        fun projectX(longitude: Double): Int = mapX + (((longitude + 180.0) / 360.0) * mapW).roundToInt()
        fun projectY(latitude: Double): Int = mapY + (((90.0 - latitude) / 180.0) * mapH).roundToInt()

        // Lat/lon graticule grid
        g.color = Color(255, 255, 255, 22)
        g.stroke = BasicStroke(1f)
        for (glon in -150..150 step 30) {
            val gx = projectX(glon.toDouble())
            g.drawLine(gx, mapY, gx, mapY + mapH)
        }
        for (glat in -60..60 step 30) {
            val gy = projectY(glat.toDouble())
            g.drawLine(mapX, gy, mapX + mapW, gy)
        }
        // Equator slightly brighter
        g.color = Color(56, 189, 248, 50)
        val eqY = projectY(0.0)
        g.drawLine(mapX, eqY, mapX + mapW, eqY)

        // Simplified continental outlines (real rough lat/lon coordinates)
        val continents: List<List<Pair<Double, Double>>> = listOf(
            // North America
            listOf(-166.0 to 65.0, -140.0 to 70.0, -95.0 to 70.0, -64.0 to 60.0, -55.0 to 47.0, -70.0 to 42.0, -80.0 to 25.0, -88.0 to 21.0, -78.0 to 9.0, -95.0 to 16.0, -110.0 to 24.0, -124.0 to 40.0, -135.0 to 57.0),
            // Greenland
            listOf(-52.0 to 60.0, -22.0 to 70.0, -25.0 to 82.0, -60.0 to 80.0, -56.0 to 68.0),
            // South America
            listOf(-78.0 to 9.0, -62.0 to 10.0, -35.0 to -6.0, -40.0 to -22.0, -54.0 to -35.0, -67.0 to -55.0, -74.0 to -50.0, -71.0 to -18.0, -81.0 to -5.0),
            // Europe
            listOf(-10.0 to 37.0, -9.0 to 43.0, 2.0 to 51.0, 10.0 to 58.0, 28.0 to 70.0, 60.0 to 68.0, 50.0 to 48.0, 30.0 to 46.0, 24.0 to 38.0, 12.0 to 44.0, 3.0 to 42.0),
            // Africa
            listOf(-17.0 to 15.0, -6.0 to 35.0, 11.0 to 37.0, 33.0 to 31.0, 43.0 to 12.0, 51.0 to 11.0, 41.0 to -12.0, 33.0 to -26.0, 20.0 to -35.0, 13.0 to -17.0, 9.0 to 4.0, -8.0 to 5.0),
            // Asia
            listOf(28.0 to 41.0, 50.0 to 48.0, 60.0 to 68.0, 105.0 to 75.0, 170.0 to 66.0, 160.0 to 52.0, 140.0 to 44.0, 122.0 to 30.0, 108.0 to 20.0, 100.0 to 12.0, 96.0 to 16.0, 78.0 to 8.0, 68.0 to 23.0, 55.0 to 25.0, 36.0 to 35.0),
            // Japan
            listOf(130.0 to 31.0, 136.0 to 34.0, 141.0 to 38.0, 145.0 to 44.0, 140.0 to 42.0, 135.0 to 36.0),
            // Australia
            listOf(114.0 to -22.0, 130.0 to -12.0, 143.0 to -11.0, 153.0 to -27.0, 149.0 to -37.0, 136.0 to -35.0, 115.0 to -34.0),
            // Antarctica strip
            listOf(-180.0 to -72.0, -90.0 to -73.0, 0.0 to -70.0, 90.0 to -68.0, 180.0 to -72.0, 180.0 to -88.0, -180.0 to -88.0)
        )

        g.color = Color(34, 62, 92)
        for (polyPoints in continents) {
            val poly = Polygon()
            for ((clon, clat) in polyPoints) {
                poly.addPoint(projectX(clon), projectY(clat))
            }
            g.fillPolygon(poly)
            g.color = Color(64, 104, 144)
            g.drawPolygon(poly)
            g.color = Color(34, 62, 92)
        }

        // Approximate 51.6° sinusoidal ISS ground track passing through current (lon, lat)
        val clampedRatio = (lat / 51.64).coerceIn(-1.0, 1.0)
        val phase = kotlin.math.asin(clampedRatio) - Math.toRadians(lon)
        g.color = Color(250, 204, 21, 145)
        g.stroke = BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, floatArrayOf(6f, 6f), 0f)
        var prevX: Int? = null
        var prevY: Int? = null
        for (step in -180..180 step 3) {
            val orbitLat = 51.64 * sin(Math.toRadians(step.toDouble()) + phase)
            val px = projectX(step.toDouble())
            val py = projectY(orbitLat)
            if (prevX != null && prevY != null && abs(px - prevX) < 120) {
                g.drawLine(prevX, prevY, px, py)
            }
            prevX = px
            prevY = py
        }

        // ISS glowing marker
        val issX = projectX(lon)
        val issY = projectY(lat)
        g.stroke = BasicStroke(2f)
        g.color = Color(56, 189, 248, 70)
        g.fillOval(issX - 22, issY - 22, 44, 44)
        g.color = Color(56, 189, 248, 140)
        g.drawOval(issX - 16, issY - 16, 32, 32)
        g.color = FunCanvasRenderer.ACCENT_GOLD
        g.fillOval(issX - 7, issY - 7, 14, 14)
        g.color = Color.WHITE
        g.fillOval(issX - 3, issY - 3, 6, 6)

        // Footer bar
        FunCanvasRenderer.drawFittedText(
            g,
            "OVER: ${locationLabel.uppercase(Locale.ENGLISH)}   (${String.format(Locale.US, "%.2f°, %.2f°", lat, lon)})",
            24,
            392,
            712,
            FunCanvasRenderer.monoPlain(13),
            FunCanvasRenderer.TEXT_MUTED
        )

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== Upcoming Launches ====================

    private fun handleLaunches(event: SlashCommandInteractionEvent) {
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val obj = FunHttpClient.getJsonObject(
                        "https://ll.thespacedevs.com/2.2.0/launch/upcoming/?limit=10",
                        cacheTtlSeconds = 300
                    )
                    val results = obj.optArray("results").orElse(null)
                    if (results == null || results.isEmpty) {
                        event.hook.editOriginal("No upcoming rocket launches returned right now.").queue()
                        return@runAsync
                    }
                    val items = (0 until results.length()).map { i ->
                        val r = results.getObject(i)
                        val netStr = r.getString("net", "")
                        val netEpoch = try { Instant.parse(netStr).epochSecond } catch (_: Exception) { null }
                        val status = r.optObject("status").orElse(null)?.getString("name", "Scheduled") ?: "Scheduled"
                        val rocket = r.optObject("rocket").orElse(null)?.optObject("configuration")?.orElse(null)
                            ?.getString("full_name", "Unknown Rocket") ?: "Unknown Rocket"
                        val provider = r.optObject("launch_service_provider").orElse(null)?.getString("name", "Unknown Agency") ?: "Unknown Agency"
                        val padObj = r.optObject("pad").orElse(null)
                        val padName = padObj?.getString("name", "")?.takeIf { it.isNotBlank() } ?: "Unknown Pad"
                        val locName = padObj?.optObject("location")?.orElse(null)?.getString("name", "")?.takeIf { it.isNotBlank() }
                        val padFull = if (locName != null) "$padName — $locName" else padName
                        val missionDesc = r.optObject("mission").orElse(null)?.getString("description", "")
                            ?.takeIf { it.isNotBlank() } ?: "Mission details not published yet."
                        val image = FunTextUtils.sanitizeHttpUrl(r.getString("image", ""))
                        LaunchItem(r.getString("name", "Unnamed Launch").ifBlank { "Unnamed Launch" }, status.ifBlank { "Scheduled" }, netEpoch, rocket.ifBlank { "Unknown Rocket" }, provider.ifBlank { "Unknown Agency" }, padFull.ifBlank { "Unknown Pad" }, missionDesc, image)
                    }
                    val session = PagedSession("Upcoming Rocket Launches", items, 0)
                    val sid = launchSessions.create(session)
                    event.hook.editOriginalEmbeds(buildLaunchEmbed(session, 0))
                        .setComponents(buildPagedRow("launches", sid, 0, session.items.size))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch upcoming launches: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildLaunchEmbed(s: PagedSession<LaunchItem>, index: Int): net.dv8tion.jda.api.entities.MessageEmbed {
        val item = s.items[index]
        val countdown = item.netEpoch?.let { "<t:$it:F> (<t:$it:R>)" } ?: "TBD"
        val eb = EmbedBuilder()
            .setColor(Color(249, 115, 22))
            .setAuthor("🚀 Upcoming Rocket Launch • ${index + 1}/${s.items.size}")
            .setTitle(FunTextUtils.truncate(item.name, 250))
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(item.missionDesc), 900))
            .addField("Launch Window", countdown, false)
            .addField("Vehicle", FunTextUtils.truncate(item.rocket.ifBlank { "Unknown Rocket" }, 200), true)
            .addField("Provider", FunTextUtils.truncate(item.provider.ifBlank { "Unknown Agency" }, 200), true)
            .addField("Status", FunTextUtils.truncate(item.status.ifBlank { "Scheduled" }, 100), true)
            .addField("Launch Pad", FunTextUtils.truncate(item.pad.ifBlank { "Unknown Pad" }, 250), false)
            .setFooter("The Space Devs Launch Library 2")
        item.imageUrl?.let { eb.setImage(it) }
        return eb.build()
    }

    // ==================== NASA Image Archive ====================

    private fun handleNasaImages(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: listOf("nebula", "saturn", "mars rover", "james webb", "galaxy", "apollo", "aurora", "jupiter").random()

        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val url = "https://images-api.nasa.gov/search?q=${FunHttpClient.encode(query)}&media_type=image&page_size=20"
                    val obj = FunHttpClient.getJsonObject(url, cacheTtlSeconds = 600)
                    val itemsArr = obj.optObject("collection").orElse(null)?.optArray("items")?.orElse(null)
                    if (itemsArr == null || itemsArr.isEmpty) {
                        event.hook.editOriginal("No NASA images found for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val items = (0 until itemsArr.length()).mapNotNull { i ->
                        val entry = itemsArr.getObject(i)
                        val dataArr = entry.optArray("data").orElse(null) ?: return@mapNotNull null
                        val linksArr = entry.optArray("links").orElse(null) ?: return@mapNotNull null
                        if (dataArr.isEmpty || linksArr.isEmpty) return@mapNotNull null
                        val d = dataArr.getObject(0)
                        var imgUrl: String? = null
                        for (j in 0 until linksArr.length()) {
                            val l = linksArr.getObject(j)
                            val href = FunTextUtils.sanitizeHttpUrl(l.getString("href", "")) ?: continue
                            if (l.getString("rel", "") == "preview" || imgUrl == null) {
                                imgUrl = href
                            }
                        }
                        if (imgUrl == null) return@mapNotNull null
                        NasaImageItem(
                            title = d.getString("title", "NASA Image").ifBlank { "NASA Image" },
                            description = FunTextUtils.stripHtml(d.getString("description", "")),
                            dateCreated = d.getString("date_created", "").take(10),
                            center = d.getString("center", "NASA").ifBlank { "NASA" },
                            imageUrl = imgUrl
                        )
                    }
                    if (items.isEmpty()) {
                        event.hook.editOriginal("No usable NASA images returned for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val session = PagedSession(query, items, 0)
                    val sid = nasaSessions.create(session)
                    event.hook.editOriginalEmbeds(buildNasaEmbed(session, 0))
                        .setComponents(buildPagedRow("nasa", sid, 0, session.items.size, includeRandom = true))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("NASA image search failed: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildNasaEmbed(s: PagedSession<NasaImageItem>, index: Int): net.dv8tion.jda.api.entities.MessageEmbed {
        val item = s.items[index]
        return EmbedBuilder()
            .setColor(Color(11, 61, 145))
            .setAuthor("NASA Image Library • '${FunTextUtils.truncate(s.title, 40)}'")
            .setTitle(FunTextUtils.truncate(item.title, 250))
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(item.description.ifBlank { "No description." }), 900))
            .setImage(item.imageUrl)
            .setFooter("Center: ${item.center} • Date: ${item.dateCreated.ifBlank { "Unknown" }} • Image ${index + 1}/${s.items.size}")
            .build()
    }

    // ==================== Spaceflight News ====================

    private fun handleSpaceNews(event: SlashCommandInteractionEvent) {
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val obj = FunHttpClient.getJsonObject(
                        "https://api.spaceflightnewsapi.net/v4/articles/?limit=10",
                        cacheTtlSeconds = 300
                    )
                    val results = obj.optArray("results").orElse(null)
                    if (results == null || results.isEmpty) {
                        event.hook.editOriginal("No spaceflight news available right now.").queue()
                        return@runAsync
                    }
                    val items = (0 until results.length()).map { i ->
                        val r = results.getObject(i)
                        SpaceNewsItem(
                            title = r.getString("title", "Space News").ifBlank { "Space News" },
                            summary = r.getString("summary", ""),
                            newsSite = r.getString("news_site", "Spaceflight News").ifBlank { "Spaceflight News" },
                            url = FunTextUtils.sanitizeHttpUrl(r.getString("url", "")) ?: "https://spaceflightnewsapi.net",
                            imageUrl = FunTextUtils.sanitizeHttpUrl(r.getString("image_url", "")),
                            publishedAt = r.getString("published_at", "").take(10)
                        )
                    }
                    val session = PagedSession("Spaceflight News", items, 0)
                    val sid = newsSessions.create(session)
                    val current = items[0]
                    event.hook.editOriginalEmbeds(buildNewsEmbed(session, 0))
                        .setComponents(buildPagedRow("news", sid, 0, items.size, linkUrl = current.url))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch spaceflight news: ${formatError(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildNewsEmbed(s: PagedSession<SpaceNewsItem>, index: Int): net.dv8tion.jda.api.entities.MessageEmbed {
        val item = s.items[index]
        val eb = EmbedBuilder()
            .setColor(Color(99, 102, 241))
            .setAuthor(FunTextUtils.truncate("🌌 ${item.newsSite} • ${item.publishedAt}", 250))
            .setTitle(FunTextUtils.truncate(item.title, 250), item.url)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(item.summary), 1000))
            .setFooter("Article ${index + 1}/${s.items.size} • Spaceflight News API")
        item.imageUrl?.let { eb.setImage(it) }
        return eb.build()
    }

    private fun buildPagedRow(
        kind: String,
        sid: String,
        index: Int,
        total: Int,
        includeRandom: Boolean = false,
        linkUrl: String? = null
    ): ActionRow {
        val buttons = mutableListOf<Button>(
            Button.secondary("fun:space:$kind:prev:$sid", "◀ Prev").withDisabled(total <= 1)
        )
        if (includeRandom) {
            buttons += Button.primary("fun:space:$kind:rand:$sid", "Random 🎲").withDisabled(total <= 1)
        }
        buttons += Button.secondary("fun:space:$kind:next:$sid", "Next ▶").withDisabled(total <= 1)
        FunTextUtils.sanitizeHttpUrl(linkUrl, maxLength = 512)?.let { buttons += Button.link(it, "Read Article") }
        return ActionRow.of(buttons)
    }

    // ==================== Button Router ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        // fun:space:iss:refresh  OR  fun:space:<kind>:<action>:<sid>
        if (parts.size < 4) return
        if (parts[2] == "iss" && parts[3] == "refresh") {
            event.deferEdit().queue({
                FunHttpClient.runAsync {
                    try {
                        val (embed, png) = fetchAndRenderIss()
                        event.hook.editOriginalEmbeds(embed)
                            .setFiles(FileUpload.fromData(png, "iss_map.png"))
                            .setComponents(ActionRow.of(Button.primary("fun:space:iss:refresh", "Refresh Live Position 🛰️")))
                            .setAllowedMentions(emptyList())
                            .queue()
                    } catch (e: Exception) {
                        event.hook.sendMessage("Couldn't refresh ISS telemetry: ${formatError(e)}")
                            .setAllowedMentions(emptyList())
                            .setEphemeral(true)
                            .queue()
                    }
                }
            }, {})
            return
        }
        if (parts.size < 5) return
        val kind = parts[2]
        val action = parts[3]
        val sid = parts[4]
        when (kind) {
            "launches" -> {
                val s = launchSessions.get(sid) ?: return replyExpired(event)
                val idx = stepIndex(s, action)
                event.editMessageEmbeds(buildLaunchEmbed(s, idx))
                    .setComponents(buildPagedRow("launches", sid, idx, s.items.size))
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "nasa" -> {
                val s = nasaSessions.get(sid) ?: return replyExpired(event)
                val idx = stepIndex(s, action)
                event.editMessageEmbeds(buildNasaEmbed(s, idx))
                    .setComponents(buildPagedRow("nasa", sid, idx, s.items.size, includeRandom = true))
                    .setAllowedMentions(emptyList())
                    .queue()
            }
            "news" -> {
                val s = newsSessions.get(sid) ?: return replyExpired(event)
                val idx = stepIndex(s, action)
                event.editMessageEmbeds(buildNewsEmbed(s, idx))
                    .setComponents(buildPagedRow("news", sid, idx, s.items.size, linkUrl = s.items[idx].url))
                    .setAllowedMentions(emptyList())
                    .queue()
            }
        }
    }

    private fun <T> stepIndex(s: PagedSession<T>, action: String): Int = synchronized(s) {
        when (action) {
            "prev" -> s.index = (s.index - 1 + s.items.size) % s.items.size
            "next" -> s.index = (s.index + 1) % s.items.size
            "rand" -> s.index = ThreadLocalRandom.current().nextInt(s.items.size)
        }
        s.index
    }

    private fun formatError(e: Throwable): String =
        FunTextUtils.truncate(e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName, 300)

    private fun replyExpired(event: ButtonInteractionEvent) {
        event.reply("This space viewer session expired. Run `/space` again!").setEphemeral(true).queue()
    }
}
