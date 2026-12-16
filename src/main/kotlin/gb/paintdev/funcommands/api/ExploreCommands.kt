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
import java.awt.geom.Path2D
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

internal object ExploreCommands {
    private data class UrbanEntry(
        val word: String,
        val definition: String,
        val example: String,
        val author: String,
        val thumbsUp: Int,
        val thumbsDown: Int,
        val permalink: String
    )

    private data class UrbanSession(val entries: List<UrbanEntry>, var index: Int)

    private data class RecipeItem(
        val isDrink: Boolean,
        val name: String,
        val category: String,
        val originOrGlass: String,
        val thumbUrl: String?,
        val sourceUrl: String?,
        val ingredients: List<String>,
        val instructions: String,
        var showingInstructions: Boolean = false
    )

    internal data class ColorSwatch(val hex: String, val name: String, val r: Int, val g: Int, val b: Int)

    internal data class ColorPaletteResult(
        val hex: String,
        val name: String,
        val rgb: String,
        val hsl: String,
        val cmyk: String,
        val mode: String,
        val primaryColor: Color,
        val swatches: List<ColorSwatch>
    )

    private data class HnStory(
        val id: Int,
        val title: String,
        val by: String,
        val score: Int,
        val comments: Int,
        val url: String?,
        val timeEpoch: Long
    )

    private data class HnSession(val feedName: String, val stories: List<HnStory>, var page: Int)

    private val urbanSessions = FunSessionStore<UrbanSession>()
    private val recipeSessions = FunSessionStore<RecipeItem>()
    private val hnSessions = FunSessionStore<HnSession>()

    // ==================== /weather (Open-Meteo + Java 2D 24h Sparkline Chart) ====================

    fun handleWeatherSlash(event: SlashCommandInteractionEvent) {
        val location = event.getOption("location")?.asString?.trim().orEmpty()
        if (location.isBlank()) {
            event.reply("Provide a city or location name.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val geoObj = FunHttpClient.getJsonObject(
                        "https://geocoding-api.open-meteo.com/v1/search?name=${FunHttpClient.encode(location)}&count=1&language=en",
                        cacheTtlSeconds = 3600
                    )
                    val results = geoObj.optArray("results").orElse(null)
                    if (results == null || results.isEmpty) {
                        event.hook.editOriginal("Couldn't find location `${FunTextUtils.truncate(location.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val place = results.getObject(0)
                    val city = place.getString("name", location)
                    val admin = place.getString("admin1", "").takeIf { it.isNotBlank() && !it.equals(city, ignoreCase = true) }
                    val country = place.getString("country", "").takeIf { it.isNotBlank() }
                    val placeTitle = listOfNotNull(city, admin, country).joinToString(", ")
                    val lat = place.getDouble("latitude")
                    val lon = place.getDouble("longitude")

                    val weatherUrl = String.format(
                        Locale.US,
                        "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f" +
                            "&current=temperature_2m,apparent_temperature,relative_humidity_2m,weather_code,wind_speed_10m,is_day" +
                            "&hourly=temperature_2m,precipitation_probability" +
                            "&daily=temperature_2m_max,temperature_2m_min,weather_code" +
                            "&forecast_days=3&timezone=auto",
                        lat, lon
                    )
                    val w = FunHttpClient.getJsonObject(weatherUrl, cacheTtlSeconds = 300)
                    val cur = w.getObject("current")
                    val tempC = cur.getDouble("temperature_2m")
                    val feelsC = cur.getDouble("apparent_temperature")
                    val humidity = cur.getInt("relative_humidity_2m")
                    val windKmh = cur.getDouble("wind_speed_10m")
                    val code = cur.getInt("weather_code")
                    val isDay = cur.getInt("is_day", 1) == 1
                    val tz = w.getString("timezone_abbreviation", "Local")
                    val (condLabel, condEmoji) = wmoDescription(code, isDay)

                    // Extract next 24 hours starting from current local hour
                    val hourly = w.getObject("hourly")
                    val hTimes = hourly.getArray("time")
                    val hTemps = hourly.getArray("temperature_2m")
                    val hPrecip = hourly.getArray("precipitation_probability")
                    val currentHourPrefix = cur.getString("time", "").take(13)
                    val totalHourly = minOf(hTemps.length(), hPrecip.length(), hTimes.length())
                    val startIdx = (0 until totalHourly)
                        .firstOrNull { !hTimes.isNull(it) && hTimes.getString(it).startsWith(currentHourPrefix) }
                        ?.coerceAtMost((totalHourly - 24).coerceAtLeast(0))
                        ?: 0
                    val endIdx = minOf(startIdx + 24, totalHourly)
                    val temps24 = (startIdx until endIdx).map { if (hTemps.isNull(it)) tempC else hTemps.getDouble(it) }
                    val precip24 = (startIdx until endIdx).map { if (hPrecip.isNull(it)) 0 else hPrecip.getInt(it) }
                    val labels24 = (startIdx until endIdx).map { if (hTimes.isNull(it)) "" else hTimes.getString(it).takeLast(5) }

                    // 3-day outlook
                    val daily = w.getObject("daily")
                    val dDates = daily.getArray("time")
                    val dMax = daily.getArray("temperature_2m_max")
                    val dMin = daily.getArray("temperature_2m_min")
                    val dCodes = daily.getArray("weather_code")
                    val outlook = buildString {
                        for (i in 0 until minOf(3, dDates.length(), dMax.length(), dMin.length(), dCodes.length())) {
                            val (dLabel, dEmoji) = wmoDescription(if (dCodes.isNull(i)) code else dCodes.getInt(i), isDay = true)
                            val hiC = if (dMax.isNull(i)) tempC else dMax.getDouble(i)
                            val loC = if (dMin.isNull(i)) tempC else dMin.getDouble(i)
                            appendLine(
                                String.format(
                                    Locale.US,
                                    "`%s` %s %s — **%.0f°C / %.0f°C** *(%.0f°F / %.0f°F)*",
                                    if (dDates.isNull(i)) "—" else dDates.getString(i),
                                    dEmoji,
                                    dLabel,
                                    hiC, loC, cToF(hiC), cToF(loC)
                                )
                            )
                        }
                    }.trim().ifBlank { "Unavailable" }

                    val chartPng = renderWeatherChart(placeTitle, temps24, precip24, labels24, condLabel)
                    val eb = EmbedBuilder()
                        .setColor(if (isDay) Color(56, 189, 248) else Color(79, 70, 229))
                        .setTitle(FunTextUtils.truncate("$condEmoji Weather in $placeTitle", 250))
                        .setDescription("**$condLabel**")
                        .addField("Temperature", String.format(Locale.US, "**%.1f°C** (%.1f°F)", tempC, cToF(tempC)), true)
                        .addField("Feels Like", String.format(Locale.US, "%.1f°C (%.1f°F)", feelsC, cToF(feelsC)), true)
                        .addField("Humidity / Wind", "$humidity% • ${String.format(Locale.US, "%.1f km/h", windKmh)}", true)
                        .addField("3-Day Outlook", outlook, false)
                        .setImage("attachment://weather_chart.png")
                        .setFooter("Open-Meteo Live Forecast • Timezone: $tz")

                    event.hook.editOriginalEmbeds(eb.build())
                        .setFiles(FileUpload.fromData(chartPng, "weather_chart.png"))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch weather: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    internal fun renderWeatherChart(
        place: String,
        tempsC: List<Double>,
        precipPct: List<Int>,
        hourLabels: List<String>,
        condition: String
    ): ByteArray {
        val width = 760
        val height = 310
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(14, 21, 38), Color(22, 31, 52))

        FunCanvasRenderer.drawFittedText(g, "24-HOUR FORECAST — $place", 24, 30, 520, FunCanvasRenderer.sansBold(16), FunCanvasRenderer.TEXT_PRIMARY)
        FunCanvasRenderer.drawFittedText(g, condition.uppercase(Locale.ENGLISH), width - 220, 30, 200, FunCanvasRenderer.sansPlain(13), FunCanvasRenderer.ACCENT_CYAN)

        val plotX = 58
        val plotY = 54
        val plotW = 670
        val plotH = 196
        FunCanvasRenderer.drawRoundedCard(g, plotX - 8, plotY - 8, plotW + 16, plotH + 16, 12, Color(18, 25, 42), Color(48, 60, 88), 1.2f)

        val minT = floor((tempsC.minOrNull() ?: 0.0) - 2.0)
        val maxT = ceil((tempsC.maxOrNull() ?: 20.0) + 2.0).coerceAtLeast(minT + 4.0)

        // Horizontal gridlines + Y labels
        g.font = FunCanvasRenderer.monoPlain(11)
        for (step in 0..4) {
            val frac = step / 4.0
            val y = plotY + (plotH * frac).roundToInt()
            val tVal = maxT - (maxT - minT) * frac
            g.color = Color(255, 255, 255, 24)
            g.drawLine(plotX, y, plotX + plotW, y)
            g.color = FunCanvasRenderer.TEXT_MUTED
            g.drawString(String.format(Locale.US, "%3.0f°C", tVal), 10, y + 4)
        }

        if (tempsC.size >= 2) {
            val stepX = plotW.toDouble() / (tempsC.size - 1)
            // Draw rain probability bars behind the temperature curve
            for (i in precipPct.indices) {
                val p = precipPct[i].coerceIn(0, 100)
                if (p > 0) {
                    val bx = (plotX + i * stepX - 7).roundToInt()
                    val bh = (plotH * (p / 100.0) * 0.55).roundToInt().coerceAtLeast(3)
                    g.color = Color(56, 189, 248, 72)
                    g.fillRoundRect(bx, plotY + plotH - bh, 14, bh, 4, 4)
                }
            }

            // Build smooth polyline & gradient fill under curve
            val path = Path2D.Double()
            val xs = IntArray(tempsC.size)
            val ys = IntArray(tempsC.size)
            for (i in tempsC.indices) {
                val x = (plotX + i * stepX).roundToInt()
                val ratio = (tempsC[i] - minT) / (maxT - minT)
                val y = plotY + plotH - (ratio * plotH).roundToInt()
                xs[i] = x
                ys[i] = y
                if (i == 0) path.moveTo(x.toDouble(), y.toDouble()) else path.lineTo(x.toDouble(), y.toDouble())
            }

            g.color = FunCanvasRenderer.ACCENT_ORANGE
            g.stroke = BasicStroke(3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            g.draw(path)

            // Plot points and every-4h temp callouts + X-axis labels
            for (i in tempsC.indices) {
                if (i % 3 == 0 || i == tempsC.lastIndex) {
                    g.color = Color.WHITE
                    g.fillOval(xs[i] - 4, ys[i] - 4, 8, 8)
                    g.color = FunCanvasRenderer.ACCENT_ORANGE
                    g.fillOval(xs[i] - 2, ys[i] - 2, 4, 4)

                    val labelY = (ys[i] - 10).coerceAtLeast(plotY + 12)
                    FunCanvasRenderer.drawCenteredText(
                        g,
                        String.format(Locale.US, "%.0f°", tempsC[i]),
                        xs[i],
                        labelY,
                        FunCanvasRenderer.sansBold(11),
                        FunCanvasRenderer.TEXT_PRIMARY
                    )
                    if (i < hourLabels.size) {
                        FunCanvasRenderer.drawCenteredText(
                            g,
                            hourLabels[i],
                            xs[i],
                            plotY + plotH + 26,
                            FunCanvasRenderer.monoPlain(11),
                            FunCanvasRenderer.TEXT_MUTED
                        )
                    }
                }
            }
        }

        // Legend
        g.color = FunCanvasRenderer.ACCENT_ORANGE
        g.fillRoundRect(plotX, height - 18, 16, 4, 2, 2)
        FunCanvasRenderer.drawFittedText(g, "Temperature (°C)", plotX + 22, height - 12, 160, FunCanvasRenderer.sansPlain(11), FunCanvasRenderer.TEXT_MUTED)
        g.color = Color(56, 189, 248, 140)
        g.fillRoundRect(plotX + 160, height - 21, 12, 10, 3, 3)
        FunCanvasRenderer.drawFittedText(g, "Rain Probability (%)", plotX + 178, height - 12, 180, FunCanvasRenderer.sansPlain(11), FunCanvasRenderer.TEXT_MUTED)

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    private fun cToF(c: Double): Double = c * 9.0 / 5.0 + 32.0

    private fun wmoDescription(code: Int, isDay: Boolean): Pair<String, String> = when (code) {
        0 -> "Clear Sky" to (if (isDay) "☀️" else "🌙")
        1 -> "Mainly Clear" to (if (isDay) "🌤️" else "🌙")
        2 -> "Partly Cloudy" to "⛅"
        3 -> "Overcast" to "☁️"
        45, 48 -> "Foggy" to "🌫️"
        51, 53, 55, 56, 57 -> "Drizzle" to "🌦️"
        61, 63, 65, 66, 67 -> "Rain" to "🌧️"
        71, 73, 75, 77 -> "Snow" to "❄️"
        80, 81, 82 -> "Rain Showers" to "🌧️"
        85, 86 -> "Snow Showers" to "🌨️"
        95, 96, 99 -> "Thunderstorm" to "⛈️"
        else -> "Mixed Weather" to "🌡️"
    }

    // ==================== /urban (Urban Dictionary) ====================

    fun handleUrbanSlash(event: SlashCommandInteractionEvent) {
        val term = event.getOption("term")?.asString?.trim()?.takeIf { it.isNotBlank() }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val url = if (term == null) {
                        "https://api.urbandictionary.com/v0/random"
                    } else {
                        "https://api.urbandictionary.com/v0/define?term=${FunHttpClient.encode(term)}"
                    }
                    val entries = fetchUrbanEntries(url)
                    if (entries.isEmpty()) {
                        val msg = if (term == null) {
                            "Couldn't load a random Urban Dictionary definition right now."
                        } else {
                            "No Urban Dictionary definitions found for `${FunTextUtils.truncate(term.replace("`", "'"), 60)}`."
                        }
                        event.hook.editOriginal(msg)
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val session = UrbanSession(entries, 0)
                    val sid = urbanSessions.create(session)
                    val (embed, row) = buildUrbanView(sid, session)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Urban Dictionary lookup failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchUrbanEntries(url: String): List<UrbanEntry> {
        val obj = FunHttpClient.getJsonObject(url)
        val arr = obj.optArray("list").orElse(null) ?: return emptyList()
        return (0 until arr.length()).map { i ->
            val o = arr.getObject(i)
            UrbanEntry(
                word = o.getString("word", "Unknown"),
                definition = cleanUrbanText(o.getString("definition", "")),
                example = cleanUrbanText(o.getString("example", "")),
                author = o.getString("author", "Anonymous"),
                thumbsUp = o.getInt("thumbs_up", 0),
                thumbsDown = o.getInt("thumbs_down", 0),
                permalink = FunTextUtils.sanitizeHttpUrl(o.getString("permalink", "")) ?: "https://www.urbandictionary.com"
            )
        }.sortedByDescending { it.thumbsUp - it.thumbsDown }
    }

    private fun cleanUrbanText(raw: String): String =
        FunTextUtils.sanitizeMentions(raw.replace("[", "").replace("]", "").trim())

    private fun buildUrbanView(sid: String, s: UrbanSession): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val e = s.entries[s.index]
        val eb = EmbedBuilder()
            .setColor(Color(239, 255, 0))
            .setTitle(FunTextUtils.truncate(e.word, 250), e.permalink)
            .setDescription(FunTextUtils.truncate(e.definition.ifBlank { "No definition text." }, 1500))
            .setFooter("By ${FunTextUtils.truncate(e.author, 80)} • 👍 ${e.thumbsUp}  👎 ${e.thumbsDown} • Entry ${s.index + 1}/${s.entries.size}")
        if (e.example.isNotBlank()) {
            eb.addField("Example", "*${FunTextUtils.truncate(e.example, 950)}*", false)
        }
        val row = ActionRow.of(
            Button.secondary("fun:explore:urban:prev:$sid", "◀ Prev").withDisabled(s.entries.size <= 1),
            Button.secondary("fun:explore:urban:next:$sid", "Next ▶").withDisabled(s.entries.size <= 1),
            Button.primary("fun:explore:urban:rand:$sid", "Random Word 🎲")
        )
        eb.build() to row
    }

    // ==================== /xkcd ====================

    fun handleXkcdSlash(event: SlashCommandInteractionEvent) {
        val requestedNum = event.getOption("number")?.asInt
        val isRandom = event.getOption("random")?.asBoolean ?: false
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val latest = FunHttpClient.getJsonObject("https://xkcd.com/info.0.json", cacheTtlSeconds = 600)
                    val maxNum = latest.getInt("num")
                    val comicObj = when {
                        requestedNum != null -> {
                            if (requestedNum !in 1..maxNum || requestedNum == 404) {
                                event.hook.editOriginal("Pick a valid xkcd number between `1` and `$maxNum` (and not `404`!).").queue()
                                return@runAsync
                            }
                            FunHttpClient.getJsonObject("https://xkcd.com/$requestedNum/info.0.json", cacheTtlSeconds = 3600)
                        }
                        isRandom -> {
                            var pick = ThreadLocalRandom.current().nextInt(1, maxNum + 1)
                            if (pick == 404) pick = 405
                            FunHttpClient.getJsonObject("https://xkcd.com/$pick/info.0.json", cacheTtlSeconds = 3600)
                        }
                        else -> latest
                    }
                    val (embed, row) = buildXkcdView(comicObj, maxNum)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch xkcd comic: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildXkcdView(comic: net.dv8tion.jda.api.utils.data.DataObject, maxNum: Int): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> {
        val num = comic.getInt("num")
        val title = FunTextUtils.decodeHtmlEntities(comic.getString("safe_title", comic.getString("title", "xkcd #$num")))
        val alt = FunTextUtils.decodeHtmlEntities(comic.getString("alt", ""))
        val img = FunTextUtils.sanitizeHttpUrl(comic.getString("img", ""))
        val date = "${comic.getString("year", "")}-${comic.getString("month", "").padStart(2, '0')}-${comic.getString("day", "").padStart(2, '0')}"

        val eb = EmbedBuilder()
            .setColor(Color(150, 168, 200))
            .setTitle(FunTextUtils.truncate("xkcd #$num — $title", 250), "https://xkcd.com/$num/")
            .setFooter("Published $date • Hover text revealed above")
        if (alt.isNotBlank()) {
            eb.setDescription("*${FunTextUtils.truncate(FunTextUtils.sanitizeMentions(alt), 3900)}*")
        }
        img?.let { eb.setImage(it) }

        val prevNum = if (num - 1 == 404) 403 else (num - 1).coerceAtLeast(1)
        val nextNum = if (num + 1 == 404) 405 else (num + 1).coerceAtMost(maxNum)
        val row = ActionRow.of(
            Button.secondary("fun:explore:xkcd:prev:$prevNum", "◀ #$prevNum").withDisabled(num <= 1),
            Button.primary("fun:explore:xkcd:rand:$maxNum", "Random 🎲"),
            Button.secondary("fun:explore:xkcd:next:$nextNum", "#$nextNum ▶").withDisabled(num >= maxNum),
            Button.link("https://www.explainxkcd.com/wiki/index.php/$num", "Explain xkcd")
        )
        return eb.build() to row
    }

    // ==================== /word (Free Dictionary + Datamuse) ====================

    fun handleWordSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "define" -> handleDefine(event)
            "rhyme" -> handleRhyme(event)
            "fact" -> handleRandomFact(event)
            else -> event.reply("Unknown `/word` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleDefine(event: SlashCommandInteractionEvent) {
        val word = event.getOption("word")?.asString?.trim().orEmpty()
        if (word.isBlank()) {
            event.reply("Provide an English word to define.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val arr = FunHttpClient.getJsonArray(
                        "https://api.dictionaryapi.dev/api/v2/entries/en/${FunHttpClient.encodePathSegment(word.lowercase())}",
                        cacheTtlSeconds = 3600
                    )
                    val entry = arr.getObject(0)
                    val phonetic = entry.getString("phonetic", "").ifBlank {
                        entry.optArray("phonetics").orElse(null)?.let { phs ->
                            (0 until phs.length()).mapNotNull { phs.getObject(it).getString("text", "").takeIf(String::isNotBlank) }.firstOrNull()
                        }.orEmpty()
                    }
                    val eb = EmbedBuilder()
                        .setColor(Color(99, 102, 241))
                        .setTitle(FunTextUtils.truncate("📖 ${entry.getString("word", word)}" + if (phonetic.isNotBlank()) "  `$phonetic`" else "", 250))

                    val meanings = entry.getArray("meanings")
                    for (i in 0 until minOf(meanings.length(), 4)) {
                        val m = meanings.getObject(i)
                        val pos = FunTextUtils.titleCase(m.getString("partOfSpeech", "Term")).ifBlank { "Definition" }
                        val defs = m.getArray("definitions")
                        val lines = buildString {
                            for (j in 0 until minOf(defs.length(), 3)) {
                                val d = defs.getObject(j)
                                appendLine("${j + 1}. ${d.getString("definition", "")}")
                                val ex = d.getString("example", "")
                                if (ex.isNotBlank()) appendLine("   *\"$ex\"*")
                            }
                        }.trim()
                        if (lines.isNotBlank()) {
                            eb.addField(pos, FunTextUtils.truncate(lines, 1000), false)
                        }
                    }
                    eb.setFooter("Free Dictionary API")
                    event.hook.editOriginalEmbeds(eb.build()).setAllowedMentions(emptyList()).queue()
                } catch (_: Exception) {
                    event.hook.editOriginal("Couldn't find a dictionary definition for `${FunTextUtils.truncate(word.replace("`", "'"), 40)}`.")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun handleRhyme(event: SlashCommandInteractionEvent) {
        val word = event.getOption("word")?.asString?.trim().orEmpty()
        if (word.isBlank()) {
            event.reply("Provide a word to find rhymes for.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val enc = FunHttpClient.encode(word)
                    val exactF = FunHttpClient.supplyAsync {
                        FunHttpClient.getJsonArray("https://api.datamuse.com/words?rel_rhy=$enc&max=20", cacheTtlSeconds = 3600)
                    }
                    val nearF = FunHttpClient.supplyAsync {
                        FunHttpClient.getJsonArray("https://api.datamuse.com/words?rel_nry=$enc&max=16", cacheTtlSeconds = 3600)
                    }
                    val simF = FunHttpClient.supplyAsync {
                        FunHttpClient.getJsonArray("https://api.datamuse.com/words?ml=$enc&max=14", cacheTtlSeconds = 3600)
                    }
                    fun extract(arr: net.dv8tion.jda.api.utils.data.DataArray): String =
                        (0 until arr.length()).mapNotNull { i ->
                            if (arr.isNull(i)) null
                            else arr.getObject(i).getString("word", "").trim().takeIf(String::isNotBlank)?.let { "`${it.replace("`", "'")}`" }
                        }.joinToString("  ").ifBlank { "*None found*" }

                    val eb = EmbedBuilder()
                        .setColor(Color(168, 85, 247))
                        .setTitle(FunTextUtils.truncate("🎙️ Rhymes & Associations for \"$word\"", 250))
                        .addField("Exact Rhymes", FunTextUtils.truncate(extract(exactF.join()), 1000), false)
                        .addField("Near Rhymes", FunTextUtils.truncate(extract(nearF.join()), 1000), false)
                        .addField("Related / Similar Meaning", FunTextUtils.truncate(extract(simF.join()), 1000), false)
                        .setFooter("Datamuse Linguistic API")
                    event.hook.editOriginalEmbeds(eb.build()).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't query rhymes right now: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun handleRandomFact(event: SlashCommandInteractionEvent) {
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val fact = fetchRandomFact()
                    val eb = EmbedBuilder()
                        .setColor(Color(20, 184, 166))
                        .setTitle("🧠 Random Genuine Fact")
                        .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(fact), 4000))
                        .setFooter("UselessFacts API")
                    event.hook.editOriginalEmbeds(eb.build())
                        .setComponents(ActionRow.of(Button.primary("fun:explore:fact:next", "Another Fact 🎲")))
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch a random fact: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchRandomFact(): String {
        val obj = FunHttpClient.getJsonObject("https://uselessfacts.jsph.pl/api/v2/facts/random?language=en")
        return obj.getString("text", "Octopuses have three hearts.")
    }

    // ==================== /recipe (TheMealDB + TheCocktailDB) ====================

    fun handleRecipeSlash(event: SlashCommandInteractionEvent) {
        val isDrink = event.subcommandName == "drink"
        val query = event.getOption("query")?.asString?.trim()?.takeIf { it.isNotBlank() }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val recipe = fetchRecipe(isDrink, query)
                    if (recipe == null) {
                        val kindLabel = if (isDrink) "drink" else "meal"
                        val msg = if (query == null) {
                            "Couldn't load a random $kindLabel recipe right now."
                        } else {
                            "No $kindLabel recipes found for `${FunTextUtils.truncate(query.replace("`", "'"), 50)}`."
                        }
                        event.hook.editOriginal(msg)
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val sid = recipeSessions.create(recipe)
                    val (embed, row) = buildRecipeView(sid, recipe)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Recipe lookup failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchRecipe(isDrink: Boolean, query: String?): RecipeItem? {
        val base = if (isDrink) "https://www.thecocktaildb.com/api/json/v1/1/" else "https://www.themealdb.com/api/json/v1/1/"
        val url = if (query == null) "${base}random.php" else "${base}search.php?s=${FunHttpClient.encode(query)}"
        val root = FunHttpClient.getJsonObject(url)
        val key = if (isDrink) "drinks" else "meals"
        if (root.isNull(key)) return null
        val arr = root.optArray(key).orElse(null) ?: return null
        if (arr.isEmpty) return null
        val item = arr.getObject(0)
        val maxIng = if (isDrink) 15 else 20
        val ingredients = mutableListOf<String>()
        for (i in 1..maxIng) {
            val ingKey = "strIngredient$i"
            val measKey = "strMeasure$i"
            val ing = if (item.hasKey(ingKey) && !item.isNull(ingKey)) item.getString(ingKey, "").trim() else ""
            if (ing.isNotBlank()) {
                val meas = if (item.hasKey(measKey) && !item.isNull(measKey)) item.getString(measKey, "").trim() else ""
                ingredients += if (meas.isNotBlank()) "• **$meas** $ing" else "• $ing"
            }
        }
        return if (isDrink) {
            RecipeItem(
                isDrink = true,
                name = item.getString("strDrink", "Drink"),
                category = listOf(item.getString("strCategory", ""), item.getString("strAlcoholic", "")).filter { it.isNotBlank() }.joinToString(" • "),
                originOrGlass = item.getString("strGlass", "Glass"),
                thumbUrl = item.getString("strDrinkThumb", "").takeIf { it.startsWith("http") },
                sourceUrl = null,
                ingredients = ingredients,
                instructions = item.getString("strInstructions", "Mix and enjoy!").trim()
            )
        } else {
            RecipeItem(
                isDrink = false,
                name = item.getString("strMeal", "Meal"),
                category = item.getString("strCategory", "Dish"),
                originOrGlass = item.getString("strArea", "International"),
                thumbUrl = item.getString("strMealThumb", "").takeIf { it.startsWith("http") },
                sourceUrl = item.getString("strYoutube", "").takeIf { it.startsWith("http") },
                ingredients = ingredients,
                instructions = item.getString("strInstructions", "Cook and serve!").trim()
            )
        }
    }

    private fun buildRecipeView(sid: String, r: RecipeItem): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(r) {
        val eb = EmbedBuilder()
            .setColor(if (r.isDrink) Color(236, 72, 153) else Color(249, 115, 22))
            .setAuthor(FunTextUtils.truncate(if (r.isDrink) "🍹 ${r.category} • ${r.originOrGlass}" else "🍳 ${r.originOrGlass} • ${r.category}", 250))
            .setTitle(FunTextUtils.truncate(r.name, 250))
            .setFooter(if (r.isDrink) "TheCocktailDB" else "TheMealDB")

        if (r.showingInstructions) {
            eb.setDescription("**Instructions:**\n" + FunTextUtils.truncate(FunTextUtils.sanitizeMentions(r.instructions), 3500))
        } else {
            eb.addField("Ingredients (${r.ingredients.size})", FunTextUtils.truncate(r.ingredients.joinToString("\n").ifBlank { "—" }, 1020), false)
                .setDescription("Click **Show Instructions** below for step-by-step directions.")
        }
        FunTextUtils.sanitizeHttpUrl(r.thumbUrl)?.let { eb.setThumbnail(it) }

        val buttons = mutableListOf<Button>(
            Button.primary("fun:explore:recipe:toggle:$sid", if (r.showingInstructions) "📋 Show Ingredients" else "📖 Show Instructions"),
            Button.secondary("fun:explore:recipe:rand:$sid", if (r.isDrink) "Another Drink 🎲" else "Another Meal 🎲")
        )
        FunTextUtils.sanitizeHttpUrl(r.sourceUrl, maxLength = 512)?.let { buttons += Button.link(it, "Watch Video") }
        eb.build() to ActionRow.of(buttons)
    }

    // ==================== /color (TheColorAPI + Java 2D Designer Palette PNG) ====================

    fun handleColorSlash(event: SlashCommandInteractionEvent) {
        val rawHex = event.getOption("hex")?.asString?.trim()?.removePrefix("#")?.uppercase()
        val mode = event.getOption("mode")?.asString ?: "analogic"
        val hex = if (rawHex.isNullOrBlank()) {
            String.format(Locale.US, "%06X", ThreadLocalRandom.current().nextInt(0x1000000))
        } else if (rawHex.length == 3 && rawHex.all { it in '0'..'9' || it in 'A'..'F' }) {
            "${rawHex[0]}${rawHex[0]}${rawHex[1]}${rawHex[1]}${rawHex[2]}${rawHex[2]}"
        } else if (rawHex.length == 6 && rawHex.all { it in '0'..'9' || it in 'A'..'F' }) {
            rawHex
        } else {
            event.reply("Provide a valid 3- or 6-digit hex color like `#3B82F6` (or leave blank for random).").setEphemeral(true).queue()
            return
        }

        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val (embed, png, row) = buildColorPalette(hex, mode)
                    event.hook.editOriginalEmbeds(embed)
                        .setFiles(FileUpload.fromData(png, "palette.png"))
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't generate color palette: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildColorPalette(hex: String, mode: String): Triple<net.dv8tion.jda.api.entities.MessageEmbed, ByteArray, ActionRow> {
        val idF = FunHttpClient.supplyAsync {
            FunHttpClient.getJsonObject("https://www.thecolorapi.com/id?hex=$hex", cacheTtlSeconds = 3600)
        }
        val schemeF = FunHttpClient.supplyAsync {
            FunHttpClient.getJsonObject("https://www.thecolorapi.com/scheme?hex=$hex&mode=$mode&count=5", cacheTtlSeconds = 3600)
        }
        val idObj = idF.join()
        val schemeObj = schemeF.join()

        val rgbObj = idObj.getObject("rgb")
        val primaryColor = Color(rgbObj.getInt("r"), rgbObj.getInt("g"), rgbObj.getInt("b"))
        val colorsArr = schemeObj.getArray("colors")
        val swatches = (0 until colorsArr.length()).map { i ->
            val c = colorsArr.getObject(i)
            val crgb = c.getObject("rgb")
            ColorSwatch(
                hex = c.getObject("hex").getString("value", "#000000"),
                name = c.getObject("name").getString("value", ""),
                r = crgb.getInt("r"),
                g = crgb.getInt("g"),
                b = crgb.getInt("b")
            )
        }
        val result = ColorPaletteResult(
            hex = idObj.getObject("hex").getString("value", "#$hex"),
            name = idObj.getObject("name").getString("value", "Custom Color"),
            rgb = rgbObj.getString("value", ""),
            hsl = idObj.getObject("hsl").getString("value", ""),
            cmyk = idObj.getObject("cmyk").getString("value", ""),
            mode = mode,
            primaryColor = primaryColor,
            swatches = swatches
        )

        val png = renderColorPaletteCard(result)
        val paletteField = swatches.joinToString("  ") { "`${it.hex}`" }.ifBlank { "—" }
        val eb = EmbedBuilder()
            .setColor(primaryColor)
            .setTitle(FunTextUtils.truncate("🎨 ${result.name}  `${result.hex}`", 250))
            .addField("RGB", result.rgb.takeIf { it.isNotBlank() }?.let { "`$it`" } ?: "—", true)
            .addField("HSL", result.hsl.takeIf { it.isNotBlank() }?.let { "`$it`" } ?: "—", true)
            .addField("CMYK", result.cmyk.takeIf { it.isNotBlank() }?.let { "`$it`" } ?: "—", true)
            .addField("Palette (${FunTextUtils.titleCase(mode)})", FunTextUtils.truncate(paletteField, 1020), false)
            .setImage("attachment://palette.png")
            .setFooter("TheColorAPI • Switch harmony modes or roll a random color below")

        val row = ActionRow.of(
            Button.primary("fun:explore:color:rand:$mode", "Random Color 🎲"),
            Button.secondary("fun:explore:color:mode:$hex:analogic", "Analogic").withDisabled(mode == "analogic"),
            Button.secondary("fun:explore:color:mode:$hex:complement", "Complement").withDisabled(mode == "complement"),
            Button.secondary("fun:explore:color:mode:$hex:triad", "Triad").withDisabled(mode == "triad"),
            Button.secondary("fun:explore:color:mode:$hex:monochrome", "Mono").withDisabled(mode == "monochrome")
        )
        return Triple(eb.build(), png, row)
    }

    internal fun renderColorPaletteCard(result: ColorPaletteResult): ByteArray {
        val width = 760
        val height = 310
        val (img, g) = FunCanvasRenderer.createCanvas(width, height)
        FunCanvasRenderer.fillGradientBackground(g, width, height, Color(18, 20, 29), Color(24, 27, 40))

        // Top hero banner in the chosen color
        FunCanvasRenderer.drawRoundedCard(g, 20, 18, width - 40, 112, 18, result.primaryColor, Color(255, 255, 255, 45), 1.5f)
        val heroText = FunCanvasRenderer.contrastTextColor(result.primaryColor)
        FunCanvasRenderer.drawFittedText(g, result.name, 42, 66, 460, FunCanvasRenderer.sansBold(30), heroText)
        FunCanvasRenderer.drawFittedText(g, "${result.hex}   •   ${result.rgb}", 42, 102, 520, FunCanvasRenderer.monoBold(15), heroText)

        // 5-swatch harmony cards
        val swatches = result.swatches.take(5)
        if (swatches.isNotEmpty()) {
            val gap = 12
            val totalW = width - 40 - gap * (swatches.size - 1)
            val cardW = totalW / swatches.size
            swatches.forEachIndexed { idx, sw ->
                val sx = 20 + idx * (cardW + gap)
                val swColor = Color(sw.r, sw.g, sw.b)
                FunCanvasRenderer.drawRoundedCard(g, sx, 146, cardW, 144, 14, FunCanvasRenderer.BG_CARD, FunCanvasRenderer.BORDER_SUBTLE, 1.2f)
                FunCanvasRenderer.drawRoundedCard(g, sx + 8, 154, cardW - 16, 84, 10, swColor)
                FunCanvasRenderer.drawCenteredText(g, sw.hex, sx + cardW / 2, 256, FunCanvasRenderer.monoBold(13), FunCanvasRenderer.TEXT_PRIMARY)
                FunCanvasRenderer.drawFittedText(g, sw.name, sx + cardW / 2, 276, cardW - 14, FunCanvasRenderer.sansPlain(11), FunCanvasRenderer.TEXT_MUTED, centered = true)
            }
        }

        g.dispose()
        return FunCanvasRenderer.toPngBytes(img)
    }

    // ==================== /critter (DogCEO, RandomFox, RandomDuck) ====================

    fun handleCritterSlash(event: SlashCommandInteractionEvent) {
        val kind = event.getOption("kind")?.asString ?: listOf("dog", "fox", "duck").random()
        val breed = event.getOption("breed")?.asString?.trim()?.lowercase()?.replace(' ', '/')
            ?.filter { it in 'a'..'z' || it == '/' || it == '-' }
            ?.trim('/')
            ?.takeIf { it.isNotBlank() }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val (embed, row) = fetchCritter(kind, breed)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch that critter (${unwrapErrorMessage(e)}). If you specified a dog breed, try e.g. `corgi`, `shiba`, or `husky`.")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchCritter(kind: String, breed: String?): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> {
        val (title, color, imgUrl, source) = when (kind) {
            "fox" -> {
                val obj = FunHttpClient.getJsonObject("https://randomfox.ca/floof/")
                listOf("🦊 Random Fox", "0xF97316", obj.getString("image"), "randomfox.ca")
            }
            "duck" -> {
                val obj = FunHttpClient.getJsonObject("https://random-d.uk/api/v2/random")
                listOf("🦆 Random Duck", "0xEAB308", obj.getString("url"), "random-d.uk")
            }
            else -> {
                val url = if (!breed.isNullOrBlank()) {
                    "https://dog.ceo/api/breed/${breed.split('/').filter { it.isNotBlank() }.joinToString("/") { FunHttpClient.encodePathSegment(it) }}/images/random"
                } else {
                    "https://dog.ceo/api/breeds/image/random"
                }
                val obj = FunHttpClient.getJsonObject(url)
                val label = if (breed.isNullOrBlank()) "🐶 Random Dog" else "🐶 ${FunTextUtils.titleCase(breed.replace('/', ' '))}"
                listOf(label, "0x3B82F6", obj.getString("message"), "dog.ceo")
            }
        }
        val safeImgUrl = FunTextUtils.sanitizeHttpUrl(imgUrl)
            ?: throw IllegalStateException("Upstream critter API returned an invalid image URL")
        val eb = EmbedBuilder()
            .setColor(Color.decode(color))
            .setTitle(FunTextUtils.truncate(title, 250))
            .setImage(safeImgUrl)
            .setFooter("Source: $source")
        val breedSafe = breed?.filter { it in 'a'..'z' || it == '/' || it == '-' }?.take(30).orEmpty()
        val row = ActionRow.of(
            Button.primary("fun:explore:critter:$kind:$breedSafe", "Another One! 🎲")
        )
        return eb.build() to row
    }

    // ==================== /hn (Hacker News Live Firebase API) ====================

    fun handleHnSlash(event: SlashCommandInteractionEvent) {
        val feed = event.getOption("feed")?.asString ?: "top"
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val endpoint = when (feed) {
                        "best" -> "beststories"
                        "ask" -> "askstories"
                        "show" -> "showstories"
                        else -> "topstories"
                    }
                    val idsArr = FunHttpClient.getJsonArray(
                        "https://hacker-news.firebaseio.com/v0/$endpoint.json",
                        cacheTtlSeconds = 180
                    )
                    val ids = (0 until minOf(idsArr.length(), 20)).map { idsArr.getInt(it) }
                    val futures = ids.map { id ->
                        FunHttpClient.supplyAsync {
                            try {
                                val o = FunHttpClient.getJsonObject(
                                    "https://hacker-news.firebaseio.com/v0/item/$id.json",
                                    cacheTtlSeconds = 300,
                                    timeoutSeconds = 6
                                )
                                HnStory(
                                    id = id,
                                    title = o.getString("title", "Untitled"),
                                    by = o.getString("by", "anon"),
                                    score = o.getInt("score", 0),
                                    comments = o.getInt("descendants", 0),
                                    url = if (o.hasKey("url") && !o.isNull("url")) FunTextUtils.sanitizeHttpUrl(o.getString("url", "")) else null,
                                    timeEpoch = o.getLong("time", 0L)
                                )
                            } catch (_: Exception) {
                                null
                            }
                        }
                    }
                    val stories = futures.mapNotNull { it.join() }
                    if (stories.isEmpty()) {
                        event.hook.editOriginal("Couldn't load Hacker News stories right now.").queue()
                        return@runAsync
                    }
                    val label = when (feed) {
                        "best" -> "Best Stories"
                        "ask" -> "Ask HN"
                        "show" -> "Show HN"
                        else -> "Top Stories"
                    }
                    val session = HnSession(label, stories, 0)
                    val sid = hnSessions.create(session)
                    val (embed, row) = buildHnView(sid, session)
                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Hacker News lookup failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildHnView(sid: String, s: HnSession): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val pageSize = 5
        val totalPages = ((s.stories.size + pageSize - 1) / pageSize).coerceAtLeast(1)
        val safePage = s.page.coerceIn(0, totalPages - 1)
        s.page = safePage
        val slice = s.stories.drop(safePage * pageSize).take(pageSize)

        val desc = buildString {
            slice.forEachIndexed { idx, st ->
                val rank = safePage * pageSize + idx + 1
                val discuss = "https://news.ycombinator.com/item?id=${st.id}"
                val link = st.url ?: discuss
                val safeTitle = FunTextUtils.escapeMarkdownLinkLabel(FunTextUtils.truncate(st.title, 110))
                appendLine("**$rank.** [$safeTitle](<$link>)")
                appendLine("-# ▲ ${st.score} pts • 💬 [${st.comments} comments](<$discuss>) • by `${st.by.ifBlank { "anon" }.replace("`", "'")}` • <t:${st.timeEpoch}:R>")
            }
        }.trim()

        val eb = EmbedBuilder()
            .setColor(Color(255, 102, 0))
            .setTitle("🟠 Hacker News — ${s.feedName}")
            .setDescription(FunTextUtils.truncate(desc, 4000))
            .setFooter("Page ${safePage + 1}/$totalPages • news.ycombinator.com")

        val row = ActionRow.of(
            Button.secondary("fun:explore:hn:prev:$sid", "◀ Prev").withDisabled(safePage <= 0),
            Button.secondary("fun:explore:hn:next:$sid", "Next ▶").withDisabled(safePage >= totalPages - 1)
        )
        eb.build() to row
    }

    // ==================== Button Router ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        // fun:explore:<kind>:...
        if (parts.size < 4) return
        when (parts[2]) {
            "urban" -> {
                val action = parts[3]
                val sid = parts.getOrNull(4) ?: return
                val s = urbanSessions.get(sid) ?: return replyExpired(event)
                if (action == "rand") {
                    event.deferEdit().queue({
                        FunHttpClient.runAsync {
                            try {
                                val entries = fetchUrbanEntries("https://api.urbandictionary.com/v0/random")
                                if (entries.isNotEmpty()) {
                                    val next = UrbanSession(entries, 0)
                                    val newSid = urbanSessions.create(next)
                                    val (embed, row) = buildUrbanView(newSid, next)
                                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                                } else {
                                    event.hook.sendMessage("Couldn't roll a random Urban Dictionary entry right now.").setEphemeral(true).queue()
                                }
                            } catch (e: Exception) {
                                event.hook.sendMessage("Urban Dictionary failed: ${unwrapErrorMessage(e)}")
                                    .setAllowedMentions(emptyList())
                                    .setEphemeral(true)
                                    .queue()
                            }
                        }
                    }, {})
                } else {
                    synchronized(s) {
                        s.index = if (action == "prev") (s.index - 1 + s.entries.size) % s.entries.size else (s.index + 1) % s.entries.size
                    }
                    val (embed, row) = buildUrbanView(sid, s)
                    event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                }
            }
            "xkcd" -> {
                val action = parts[3]
                val arg = parts.getOrNull(4)?.toIntOrNull() ?: return
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val latest = FunHttpClient.getJsonObject("https://xkcd.com/info.0.json", cacheTtlSeconds = 600)
                            val maxNum = latest.getInt("num")
                            val target = if (action == "rand") {
                                var p = ThreadLocalRandom.current().nextInt(1, maxNum + 1)
                                if (p == 404) p = 405
                                p
                            } else {
                                val clamped = arg.coerceIn(1, maxNum)
                                if (clamped == 404) 405 else clamped
                            }
                            val comic = FunHttpClient.getJsonObject("https://xkcd.com/$target/info.0.json", cacheTtlSeconds = 3600)
                            val (embed, row) = buildXkcdView(comic, maxNum)
                            event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't load xkcd comic: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "fact" -> {
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val fact = fetchRandomFact()
                            val eb = EmbedBuilder()
                                .setColor(Color(20, 184, 166))
                                .setTitle("🧠 Random Genuine Fact")
                                .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(fact), 4000))
                                .setFooter("UselessFacts API")
                            event.hook.editOriginalEmbeds(eb.build())
                                .setComponents(ActionRow.of(Button.primary("fun:explore:fact:next", "Another Fact 🎲")))
                                .setAllowedMentions(emptyList())
                                .queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't fetch another fact: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "recipe" -> {
                val action = parts[3]
                val sid = parts.getOrNull(4) ?: return
                val r = recipeSessions.get(sid) ?: return replyExpired(event)
                if (action == "toggle") {
                    synchronized(r) {
                        r.showingInstructions = !r.showingInstructions
                    }
                    val (embed, row) = buildRecipeView(sid, r)
                    event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                } else if (action == "rand") {
                    event.deferEdit().queue({
                        FunHttpClient.runAsync {
                            try {
                                val next = fetchRecipe(r.isDrink, null)
                                if (next != null) {
                                    val newSid = recipeSessions.create(next)
                                    val (embed, row) = buildRecipeView(newSid, next)
                                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                                } else {
                                    event.hook.sendMessage("Couldn't load another recipe right now.").setEphemeral(true).queue()
                                }
                            } catch (e: Exception) {
                                event.hook.sendMessage("Recipe lookup failed: ${unwrapErrorMessage(e)}")
                                    .setAllowedMentions(emptyList())
                                    .setEphemeral(true)
                                    .queue()
                            }
                        }
                    }, {})
                }
            }
            "color" -> {
                val action = parts[3]
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val (hex, mode) = if (action == "rand") {
                                val m = parts.getOrNull(4) ?: "analogic"
                                String.format(Locale.US, "%06X", ThreadLocalRandom.current().nextInt(0x1000000)) to m
                            } else {
                                val h = parts.getOrNull(4) ?: "3B82F6"
                                val m = parts.getOrNull(5) ?: "analogic"
                                h to m
                            }
                            val (embed, png, row) = buildColorPalette(hex, mode)
                            event.hook.editOriginalEmbeds(embed)
                                .setFiles(FileUpload.fromData(png, "palette.png"))
                                .setComponents(row)
                                .setAllowedMentions(emptyList())
                                .queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't update palette: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "critter" -> {
                val kind = parts[3]
                val breed = parts.getOrNull(4)?.takeIf { it.isNotBlank() }
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val (embed, row) = fetchCritter(kind, breed)
                            event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't fetch another critter: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "hn" -> {
                val action = parts[3]
                val sid = parts.getOrNull(4) ?: return
                val s = hnSessions.get(sid) ?: return replyExpired(event)
                synchronized(s) {
                    if (action == "prev") s.page -= 1 else s.page += 1
                }
                val (embed, row) = buildHnView(sid, s)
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

    private fun replyExpired(event: ButtonInteractionEvent) {
        event.reply("This session expired. Run the command again!").setEphemeral(true).queue()
    }
}
