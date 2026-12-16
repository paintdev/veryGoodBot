package gb.paintdev.funcommands.api

import gb.paintdev.funcommands.core.FunHttpClient
import gb.paintdev.funcommands.core.FunSessionStore
import gb.paintdev.funcommands.core.FunTextUtils
import net.dv8tion.jda.api.EmbedBuilder
import net.dv8tion.jda.api.components.actionrow.ActionRow
import net.dv8tion.jda.api.components.buttons.Button
import net.dv8tion.jda.api.events.interaction.command.SlashCommandInteractionEvent
import net.dv8tion.jda.api.events.interaction.component.ButtonInteractionEvent
import java.awt.Color
import java.util.Locale
import java.util.concurrent.ThreadLocalRandom

internal object MediaCommands {
    private data class SteamSearchItem(val appId: Int, val name: String)
    private data class SteamGameSession(val results: List<SteamSearchItem>, var index: Int)

    private data class SteamDeal(
        val title: String,
        val salePrice: String,
        val normalPrice: String,
        val savingsPct: Int,
        val steamRatingText: String?,
        val steamRatingPct: Int,
        val metacritic: Int,
        val thumb: String?,
        val dealUrl: String,
        val steamAppId: String?
    )

    private data class AnimeEntry(
        val id: Int,
        val title: String,
        val romaji: String?,
        val score: Int?,
        val episodesOrChapters: String,
        val format: String,
        val status: String,
        val year: Int?,
        val genres: List<String>,
        val studio: String?,
        val description: String,
        val coverUrl: String?,
        val siteUrl: String
    )

    private data class TrackItem(
        val title: String,
        val artist: String,
        val album: String,
        val releaseYear: String,
        val durationSec: Int,
        val genre: String,
        val artworkUrl: String?,
        val trackUrl: String?
    )

    private data class LyricsSession(
        val title: String,
        val artist: String,
        val album: String?,
        val pages: List<String>,
        var page: Int
    )

    private data class TvShowItem(
        val name: String,
        val url: String,
        val rating: Double?,
        val status: String,
        val network: String,
        val premiered: String,
        val runtimeMin: Int?,
        val genres: List<String>,
        val summary: String,
        val posterUrl: String?
    )

    private data class BookItem(
        val title: String,
        val authors: String,
        val firstYear: Int?,
        val pages: Int?,
        val rating: Double?,
        val subjects: List<String>,
        val coverUrl: String?,
        val workUrl: String
    )

    private data class PagedList<T>(val items: List<T>, var index: Int, val extraTag: String = "")

    private val steamGameSessions = FunSessionStore<SteamGameSession>()
    private val steamDealSessions = FunSessionStore<PagedList<SteamDeal>>()
    private val animeSessions = FunSessionStore<PagedList<AnimeEntry>>()
    private val musicSessions = FunSessionStore<PagedList<TrackItem>>()
    private val lyricsSessions = FunSessionStore<LyricsSession>()
    private val tvSessions = FunSessionStore<PagedList<TvShowItem>>()
    private val bookSessions = FunSessionStore<PagedList<BookItem>>()

    // ==================== /steam ====================

    fun handleSteamSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "game" -> handleSteamGame(event)
            "deals" -> handleSteamDeals(event)
            else -> event.reply("Unknown `/steam` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleSteamGame(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) {
            event.reply("Provide a Steam game title to search.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val searchObj = FunHttpClient.getJsonObject(
                        "https://store.steampowered.com/api/storesearch/?term=${FunHttpClient.encode(query)}&l=english&cc=US",
                        cacheTtlSeconds = 300
                    )
                    val arr = searchObj.optArray("items").orElse(null)
                    if (arr == null || arr.isEmpty) {
                        event.hook.editOriginal("No Steam games found for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val items = (0 until minOf(arr.length(), 8)).map { i ->
                        val o = arr.getObject(i)
                        SteamSearchItem(o.getInt("id"), o.getString("name", "Unknown"))
                    }
                    val session = SteamGameSession(items, 0)
                    val sid = steamGameSessions.create(session)
                    val (embed, row) = buildSteamGameView(sid, session, 0)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Steam lookup failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildSteamGameView(sid: String, session: SteamGameSession, index: Int): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> {
        val target = session.results[index]
        val appId = target.appId
        val detailsFuture = FunHttpClient.supplyAsync {
            FunHttpClient.getJsonObject(
                "https://store.steampowered.com/api/appdetails?appids=$appId&cc=US&l=english",
                cacheTtlSeconds = 600
            )
        }
        val playersFuture = FunHttpClient.supplyAsync { fetchSteamPlayerCount(appId) }

        val detailsRoot = detailsFuture.join()
        val livePlayers = playersFuture.join()

        val wrapper = detailsRoot.optObject(appId.toString()).orElse(null)
        val data = if (wrapper != null && wrapper.getBoolean("success", false)) {
            wrapper.optObject("data").orElse(null)
        } else null

        val storeUrl = "https://store.steampowered.com/app/$appId"
        val eb = EmbedBuilder().setColor(Color(27, 40, 56))

        if (data == null) {
            eb.setTitle(FunTextUtils.truncate(target.name, 250), storeUrl)
                .setDescription("Store details are unavailable for this app ID, but you can view it directly on Steam.")
                .addField("Live Players", livePlayers?.let { "**${FunTextUtils.formatNumber(it.toLong())}** online now" } ?: "Unavailable", true)
        } else {
            val title = data.getString("name", target.name)
            val shortDesc = FunTextUtils.stripHtml(data.getString("short_description", ""))
            val isFree = data.getBoolean("is_free", false)
            val priceObj = data.optObject("price_overview").orElse(null)
            val priceStr = when {
                isFree -> "**Free to Play**"
                priceObj != null -> {
                    val disc = priceObj.getInt("discount_percent", 0)
                    val finalFmt = priceObj.getString("final_formatted", "N/A").ifBlank { "N/A" }
                    val initFmt = priceObj.getString("initial_formatted", "")
                    if (disc > 0 && initFmt.isNotBlank()) "~~$initFmt~~ **$finalFmt** (-$disc%)" else "**$finalFmt**"
                }
                else -> "See Steam Store"
            }
            val metaScore = data.optObject("metacritic").orElse(null)?.getInt("score", 0)?.takeIf { it > 0 }
            val releaseDate = data.optObject("release_date").orElse(null)?.getString("date", "TBA")?.trim()?.ifBlank { "TBA" } ?: "TBA"
            val genres = data.optArray("genres").orElse(null)?.let { gArr ->
                (0 until gArr.length()).mapNotNull {
                    if (gArr.isNull(it)) null else gArr.getObject(it).getString("description", "").takeIf(String::isNotBlank)
                }
            }.orEmpty().take(4).joinToString(", ").ifBlank { "—" }
            val devs = data.optArray("developers").orElse(null)?.let { dArr ->
                (0 until dArr.length()).mapNotNull { if (dArr.isNull(it)) null else dArr.getString(it) }
            }.orEmpty().take(2).joinToString(", ").ifBlank { "Unknown" }

            eb.setTitle(FunTextUtils.truncate(title, 250), storeUrl)
                .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(shortDesc), 900))
                .addField("Price", priceStr, true)
                .addField("Playing Now", livePlayers?.let { "🟢 **${FunTextUtils.formatNumber(it.toLong())}**" } ?: "—", true)
                .addField("Metacritic", metaScore?.let { "**$it / 100**" } ?: "N/A", true)
                .addField("Developer", FunTextUtils.truncate(devs, 120), true)
                .addField("Released", FunTextUtils.truncate(releaseDate, 100), true)
                .addField("Genres", FunTextUtils.truncate(genres, 200), true)
            FunTextUtils.sanitizeHttpUrl(data.getString("header_image", ""))?.let { eb.setImage(it) }
        }
        eb.setFooter("Steam Store • Result ${index + 1}/${session.results.size} • AppID $appId")

        val row = ActionRow.of(
            Button.secondary("fun:media:steamgame:prev:$sid", "◀ Prev").withDisabled(session.results.size <= 1),
            Button.secondary("fun:media:steamgame:next:$sid", "Next ▶").withDisabled(session.results.size <= 1),
            Button.link(storeUrl, "Open on Steam")
        )
        return eb.build() to row
    }

    internal fun fetchSteamPlayerCount(appId: Int): Int? {
        return try {
            val obj = FunHttpClient.getJsonObject(
                "https://api.steampowered.com/ISteamUserStats/GetNumberOfCurrentPlayers/v1/?appid=$appId",
                cacheTtlSeconds = 90,
                timeoutSeconds = 6
            )
            val resp = obj.optObject("response").orElse(null) ?: return null
            if (resp.getInt("result", 0) == 1) resp.getInt("player_count", 0) else null
        } catch (_: Exception) {
            null
        }
    }

    private fun handleSteamDeals(event: SlashCommandInteractionEvent) {
        val maxPrice = (event.getOption("max-price")?.asInt ?: 20).coerceIn(1, 100)
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val url = "https://www.cheapshark.com/api/1.0/deals?storeID=1&upperPrice=$maxPrice&pageSize=15&sortBy=Deal%20Rating&steamRating=75"
                    val arr = FunHttpClient.getJsonArray(url, cacheTtlSeconds = 300)
                    if (arr.isEmpty) {
                        event.hook.editOriginal("No top-rated Steam deals found under $$maxPrice right now.").queue()
                        return@runAsync
                    }
                    val deals = (0 until arr.length()).map { i ->
                        val o = arr.getObject(i)
                        val dealId = o.getString("dealID", "")
                        SteamDeal(
                            title = o.getString("title", "Game"),
                            salePrice = o.getString("salePrice", "0.00"),
                            normalPrice = o.getString("normalPrice", "0.00"),
                            savingsPct = o.getString("savings", "0").toDoubleOrNull()?.toInt() ?: 0,
                            steamRatingText = if (o.isNull("steamRatingText")) null else o.getString("steamRatingText", ""),
                            steamRatingPct = o.getString("steamRatingPercent", "0").toIntOrNull() ?: 0,
                            metacritic = o.getString("metacriticScore", "0").toIntOrNull() ?: 0,
                            thumb = FunTextUtils.sanitizeHttpUrl(o.getString("thumb", "")),
                            dealUrl = "https://www.cheapshark.com/redirect?dealID=${FunHttpClient.encode(dealId)}",
                            steamAppId = if (o.isNull("steamAppID")) null else o.getString("steamAppID", "").takeIf { it.isNotBlank() && it.all(Char::isDigit) }
                        )
                    }
                    val session = PagedList(deals, 0, "Under $$maxPrice")
                    val sid = steamDealSessions.create(session)
                    val (embed, row) = buildSteamDealView(sid, session)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Couldn't fetch live Steam deals: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildSteamDealView(sid: String, s: PagedList<SteamDeal>): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val d = s.items[s.index]
        val storeLink = FunTextUtils.sanitizeHttpUrl(d.steamAppId?.let { "https://store.steampowered.com/app/$it" } ?: d.dealUrl, maxLength = 512)
            ?: "https://store.steampowered.com"
        val ratingStr = when {
            !d.steamRatingText.isNullOrBlank() && d.steamRatingPct > 0 -> "${d.steamRatingText} (${d.steamRatingPct}%)"
            d.metacritic > 0 -> "Metacritic ${d.metacritic}/100"
            else -> "Rated on Steam"
        }
        val eb = EmbedBuilder()
            .setColor(Color(34, 197, 94))
            .setAuthor("🔥 Hot Steam Deals (${s.extraTag}) • ${s.index + 1}/${s.items.size}")
            .setTitle(FunTextUtils.truncate(d.title, 250), storeLink)
            .addField("Sale Price", "~~$${d.normalPrice}~~ **$${d.salePrice}**", true)
            .addField("Discount", "**-${d.savingsPct}% OFF**", true)
            .addField("Reviews", ratingStr, true)
            .setFooter("Powered by CheapShark • Steam Store")
        d.thumb?.let { eb.setThumbnail(it) }
        val row = ActionRow.of(
            Button.secondary("fun:media:steamdeals:prev:$sid", "◀ Prev").withDisabled(s.items.size <= 1),
            Button.secondary("fun:media:steamdeals:next:$sid", "Next ▶").withDisabled(s.items.size <= 1),
            Button.link(storeLink, "View Deal")
        )
        eb.build() to row
    }

    // ==================== /anime (AniList GraphQL) ====================

    fun handleAnimeSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "search" -> handleAnimeSearch(event)
            "trending" -> handleAnimeTrending(event)
            "random" -> handleAnimeRandom(event)
            else -> event.reply("Unknown `/anime` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleAnimeSearch(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim().orEmpty()
        val mediaType = (event.getOption("type")?.asString ?: "ANIME").uppercase()
        if (query.isBlank()) {
            event.reply("Provide a title to search on AniList.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val safeMediaType = if (mediaType == "MANGA") "MANGA" else "ANIME"
                    val gql = """
                        {"query":"query (${'$'}search: String, ${'$'}type: MediaType) { Page(page: 1, perPage: 8) { media(search: ${'$'}search, type: ${'$'}type, isAdult: false, sort: SEARCH_MATCH) { id title { romaji english } averageScore episodes chapters format status seasonYear genres description(asHtml: false) coverImage { large } siteUrl studios(isMain: true) { nodes { name } } } } }",
                         "variables":{"search":"${FunTextUtils.escapeJsonString(query)}","type":"$safeMediaType"}}
                    """.trimIndent()
                    val entries = parseAniListPage(FunHttpClient.postJsonObject("https://graphql.anilist.co", gql))
                    if (entries.isEmpty()) {
                        event.hook.editOriginal("No $safeMediaType results found for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val session = PagedList(entries, 0, safeMediaType)
                    val sid = animeSessions.create(session)
                    val (embed, row) = buildAnimeView(sid, session, isRandom = false)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("AniList search failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun handleAnimeTrending(event: SlashCommandInteractionEvent) {
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val gql = """
                        {"query":"query { Page(page: 1, perPage: 10) { media(type: ANIME, isAdult: false, sort: TRENDING_DESC) { id title { romaji english } averageScore episodes chapters format status seasonYear genres description(asHtml: false) coverImage { large } siteUrl studios(isMain: true) { nodes { name } } } } }"}
                    """.trimIndent()
                    val entries = parseAniListPage(FunHttpClient.postJsonObject("https://graphql.anilist.co", gql))
                    if (entries.isEmpty()) {
                        event.hook.editOriginal("Couldn't fetch trending anime right now.").queue()
                        return@runAsync
                    }
                    val session = PagedList(entries, 0, "Trending Anime")
                    val sid = animeSessions.create(session)
                    val (embed, row) = buildAnimeView(sid, session, isRandom = false)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Failed to fetch trending anime: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun handleAnimeRandom(event: SlashCommandInteractionEvent) {
        val genre = event.getOption("genre")?.asString?.trim()?.takeIf { it.isNotBlank() }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val entry = fetchRandomGoodAnime(genre)
                    if (entry == null) {
                        event.hook.editOriginal("Couldn't roll a random anime for that genre.").queue()
                        return@runAsync
                    }
                    val session = PagedList(listOf(entry), 0, genre.orEmpty())
                    val sid = animeSessions.create(session)
                    val (embed, row) = buildAnimeView(sid, session, isRandom = true)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Random anime roll failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchRandomGoodAnime(genre: String?): AnimeEntry? {
        val maxPage = if (genre.isNullOrBlank()) 40 else 8
        val randomPage = ThreadLocalRandom.current().nextInt(1, maxPage + 1)
        fun buildGql(pageNum: Int): String = if (genre.isNullOrBlank()) {
            """{"query":"query (${'$'}page: Int) { Page(page: ${'$'}page, perPage: 10) { media(type: ANIME, isAdult: false, averageScore_greater: 74, sort: POPULARITY_DESC) { id title { romaji english } averageScore episodes chapters format status seasonYear genres description(asHtml: false) coverImage { large } siteUrl studios(isMain: true) { nodes { name } } } } }","variables":{"page":$pageNum}}"""
        } else {
            """{"query":"query (${'$'}page: Int, ${'$'}genre: String) { Page(page: ${'$'}page, perPage: 10) { media(type: ANIME, isAdult: false, averageScore_greater: 74, sort: POPULARITY_DESC, genre: ${'$'}genre) { id title { romaji english } averageScore episodes chapters format status seasonYear genres description(asHtml: false) coverImage { large } siteUrl studios(isMain: true) { nodes { name } } } } }","variables":{"page":$pageNum,"genre":"${FunTextUtils.escapeJsonString(genre)}"}}"""
        }
        val entries = parseAniListPage(FunHttpClient.postJsonObject("https://graphql.anilist.co", buildGql(randomPage)))
        if (entries.isNotEmpty()) return entries[ThreadLocalRandom.current().nextInt(entries.size)]
        if (randomPage > 1) {
            val fallback = parseAniListPage(FunHttpClient.postJsonObject("https://graphql.anilist.co", buildGql(1)))
            if (fallback.isNotEmpty()) return fallback[ThreadLocalRandom.current().nextInt(fallback.size)]
        }
        return null
    }

    private fun parseAniListPage(root: net.dv8tion.jda.api.utils.data.DataObject): List<AnimeEntry> {
        val mediaArr = root.optObject("data").orElse(null)
            ?.optObject("Page")?.orElse(null)
            ?.optArray("media")?.orElse(null) ?: return emptyList()
        return (0 until mediaArr.length()).map { i ->
            val m = mediaArr.getObject(i)
            val titleObj = m.optObject("title").orElse(null)
            val eng = titleObj?.let { if (it.isNull("english")) null else it.getString("english", "").takeIf(String::isNotBlank) }
            val romaji = titleObj?.let { if (it.isNull("romaji")) null else it.getString("romaji", "").takeIf(String::isNotBlank) }
            val mainTitle = eng ?: romaji ?: "Unknown Title"
            val eps = if (!m.isNull("episodes")) "${m.getInt("episodes")} eps"
            else if (!m.isNull("chapters")) "${m.getInt("chapters")} ch"
            else "TBA"
            val genres = m.optArray("genres").orElse(null)?.let { arr ->
                (0 until arr.length()).mapNotNull { if (arr.isNull(it)) null else arr.getString(it) }
            }.orEmpty()
            val studio = m.optObject("studios").orElse(null)?.optArray("nodes")?.orElse(null)
                ?.takeIf { !it.isEmpty }?.getObject(0)?.getString("name", "")?.takeIf { it.isNotBlank() }
            val desc = if (m.isNull("description")) "No synopsis available."
            else FunTextUtils.stripHtml(m.getString("description", ""))
            val cover = FunTextUtils.sanitizeHttpUrl(m.optObject("coverImage").orElse(null)?.getString("large", ""))
            AnimeEntry(
                id = m.getInt("id"),
                title = mainTitle,
                romaji = romaji?.takeIf { !it.equals(mainTitle, ignoreCase = true) },
                score = if (m.isNull("averageScore")) null else m.getInt("averageScore"),
                episodesOrChapters = eps,
                format = FunTextUtils.titleCase(m.getString("format", "TV")),
                status = FunTextUtils.titleCase(m.getString("status", "UNKNOWN")),
                year = if (m.isNull("seasonYear")) null else m.getInt("seasonYear"),
                genres = genres,
                studio = studio,
                description = desc.ifBlank { "No synopsis available." },
                coverUrl = cover,
                siteUrl = FunTextUtils.sanitizeHttpUrl(m.getString("siteUrl", ""), maxLength = 512) ?: "https://anilist.co"
            )
        }
    }

    private fun buildAnimeView(sid: String, s: PagedList<AnimeEntry>, isRandom: Boolean): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val a = s.items[s.index]
        val eb = EmbedBuilder()
            .setColor(Color(2, 169, 255))
            .setTitle(FunTextUtils.truncate(a.title, 250), a.siteUrl)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(a.description), 800))
            .addField("Score", a.score?.let { "⭐ **$it%**" } ?: "N/A", true)
            .addField("Format / Length", "${a.format} • ${a.episodesOrChapters}", true)
            .addField("Status", a.status + (a.year?.let { " ($it)" } ?: ""), true)
            .addField("Genres", a.genres.take(5).joinToString(", ").ifBlank { "—" }, false)
        a.romaji?.let { eb.setAuthor(FunTextUtils.truncate(it, 200)) }
        a.studio?.let { eb.addField("Studio", FunTextUtils.truncate(it, 200), true) }
        a.coverUrl?.let { eb.setThumbnail(it) }
        eb.setFooter(if (isRandom) "AniList Random Recommendation" else "AniList • Result ${s.index + 1}/${s.items.size}")

        val row = if (isRandom) {
            ActionRow.of(
                Button.primary("fun:media:animerand:roll:$sid", "Reroll Recommendation 🎲"),
                Button.link(a.siteUrl, "View on AniList")
            )
        } else {
            ActionRow.of(
                Button.secondary("fun:media:anime:prev:$sid", "◀ Prev").withDisabled(s.items.size <= 1),
                Button.secondary("fun:media:anime:next:$sid", "Next ▶").withDisabled(s.items.size <= 1),
                Button.link(a.siteUrl, "View on AniList")
            )
        }
        eb.build() to row
    }

    // ==================== /music (iTunes + LRCLIB) ====================

    fun handleMusicSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "search" -> handleMusicSearch(event)
            "lyrics" -> handleLyricsSearch(event)
            else -> event.reply("Unknown `/music` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleMusicSearch(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) {
            event.reply("Provide a song or artist to search.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val obj = FunHttpClient.getJsonObject(
                        "https://itunes.apple.com/search?term=${FunHttpClient.encode(query)}&entity=song&limit=10",
                        cacheTtlSeconds = 600
                    )
                    val arr = obj.optArray("results").orElse(null)
                    if (arr == null || arr.isEmpty) {
                        event.hook.editOriginal("No songs found for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val tracks = (0 until arr.length()).map { i ->
                        val r = arr.getObject(i)
                        val art = FunTextUtils.sanitizeHttpUrl(r.getString("artworkUrl100", "").replace("100x100bb", "600x600bb"))
                        TrackItem(
                            title = r.getString("trackName", "Unknown Track"),
                            artist = r.getString("artistName", "Unknown Artist"),
                            album = r.getString("collectionName", "Single"),
                            releaseYear = r.getString("releaseDate", "").take(4).ifBlank { "—" },
                            durationSec = (r.getLong("trackTimeMillis", 0L) / 1000L).toInt(),
                            genre = r.getString("primaryGenreName", "Music"),
                            artworkUrl = art,
                            trackUrl = FunTextUtils.sanitizeHttpUrl(r.getString("trackViewUrl", ""), maxLength = 512)
                        )
                    }
                    val session = PagedList(tracks, 0)
                    val sid = musicSessions.create(session)
                    val (embed, row) = buildMusicView(sid, session)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Music search failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildMusicView(sid: String, s: PagedList<TrackItem>): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val t = s.items[s.index]
        val eb = EmbedBuilder()
            .setColor(Color(236, 72, 153))
            .setAuthor(FunTextUtils.truncate("🎵 ${t.artist.ifBlank { "Unknown Artist" }}", 250))
            .setTitle(FunTextUtils.truncate(t.title.ifBlank { "Unknown Track" }, 250), t.trackUrl)
            .addField("Album", FunTextUtils.truncate(t.album.ifBlank { "Single" }, 200), true)
            .addField("Duration", FunTextUtils.formatDurationSeconds(t.durationSec), true)
            .addField("Genre / Year", "${t.genre.ifBlank { "Music" }} • ${t.releaseYear.ifBlank { "—" }}", true)
            .setFooter("iTunes Catalog • Track ${s.index + 1}/${s.items.size}")
        t.artworkUrl?.let { eb.setThumbnail(it) }

        val buttons = mutableListOf<Button>(
            Button.secondary("fun:media:music:prev:$sid", "◀ Prev").withDisabled(s.items.size <= 1),
            Button.secondary("fun:media:music:next:$sid", "Next ▶").withDisabled(s.items.size <= 1),
            Button.primary("fun:media:music:lyrics:$sid", "🎤 Show Lyrics")
        )
        t.trackUrl?.let { buttons += Button.link(it, "Apple Music") }
        eb.build() to ActionRow.of(buttons)
    }

    private fun handleLyricsSearch(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) {
            event.reply("Provide a song title (and optionally artist) to fetch lyrics.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val session = fetchLyricsSession(query)
                    if (session == null) {
                        event.hook.editOriginal("Couldn't find lyrics for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val sid = lyricsSessions.create(session)
                    val (embed, row) = buildLyricsView(sid, session)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("Lyrics lookup failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun fetchLyricsSession(query: String): LyricsSession? {
        val arr = FunHttpClient.getJsonArray(
            "https://lrclib.net/api/search?q=${FunHttpClient.encode(query)}",
            cacheTtlSeconds = 600
        )
        for (i in 0 until arr.length()) {
            val o = arr.getObject(i)
            val plain = if (o.isNull("plainLyrics")) "" else o.getString("plainLyrics", "").trim()
            if (plain.isNotBlank()) {
                val pages = paginateText(plain, 1500)
                return LyricsSession(
                    title = o.getString("trackName", query),
                    artist = o.getString("artistName", "Unknown Artist"),
                    album = if (o.isNull("albumName")) null else o.getString("albumName", "").takeIf(String::isNotBlank),
                    pages = pages,
                    page = 0
                )
            }
        }
        return null
    }

    internal fun paginateText(text: String, maxCharsPerPage: Int): List<String> {
        val limit = maxCharsPerPage.coerceAtLeast(1)
        val lines = text.lines()
        val pages = mutableListOf<String>()
        val current = StringBuilder()

        fun flush() {
            val built = current.toString().trim()
            if (built.isNotEmpty()) pages += built
            current.clear()
        }

        for (rawLine in lines) {
            if (rawLine.length <= limit) {
                if (current.isNotEmpty() && current.length + rawLine.length + 1 > limit) {
                    flush()
                }
                if (current.isNotEmpty()) current.append('\n')
                current.append(rawLine)
            } else {
                if (current.isNotEmpty()) flush()
                var start = 0
                while (start < rawLine.length) {
                    var end = minOf(start + limit, rawLine.length)
                    if (end < rawLine.length) {
                        val lastSpace = rawLine.lastIndexOf(' ', end - 1)
                        if (lastSpace > start + limit / 2) end = lastSpace
                    }
                    if (end > start && end < rawLine.length && Character.isHighSurrogate(rawLine[end - 1])) {
                        end--
                    }
                    if (end <= start) end = minOf(start + limit, rawLine.length)
                    val chunk = rawLine.substring(start, end).trim()
                    if (chunk.isNotEmpty()) pages += chunk
                    start = end
                    while (start < rawLine.length && rawLine[start] == ' ') start++
                }
            }
        }
        flush()
        return pages.ifEmpty { listOf(FunTextUtils.truncate(text.trim().ifBlank { "No lyrics text." }, limit)) }
    }

    private fun buildLyricsView(sid: String, s: LyricsSession): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val eb = EmbedBuilder()
            .setColor(Color(168, 85, 247))
            .setAuthor(FunTextUtils.truncate("🎤 ${s.artist}" + (s.album?.let { " • $it" } ?: ""), 250))
            .setTitle(FunTextUtils.truncate(s.title, 250))
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(s.pages[s.page]), 4000))
            .setFooter("LRCLIB • Page ${s.page + 1}/${s.pages.size}")
        val row = ActionRow.of(
            Button.secondary("fun:media:lyrics:prev:$sid", "◀ Prev Page").withDisabled(s.page <= 0),
            Button.secondary("fun:media:lyrics:next:$sid", "Next Page ▶").withDisabled(s.page >= s.pages.size - 1)
        )
        eb.build() to row
    }

    // ==================== /show (TVMaze + OpenLibrary) ====================

    fun handleShowSlash(event: SlashCommandInteractionEvent) {
        when (event.subcommandName) {
            "tv" -> handleTvSearch(event)
            "book" -> handleBookSearch(event)
            else -> event.reply("Unknown `/show` subcommand.").setEphemeral(true).queue()
        }
    }

    private fun handleTvSearch(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) {
            event.reply("Provide a TV show name to search.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val arr = FunHttpClient.getJsonArray(
                        "https://api.tvmaze.com/search/shows?q=${FunHttpClient.encode(query)}",
                        cacheTtlSeconds = 600
                    )
                    if (arr.isEmpty) {
                        event.hook.editOriginal("No TV shows found for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val shows = (0 until minOf(arr.length(), 8)).map { i ->
                        val s = arr.getObject(i).getObject("show")
                        val rating = s.optObject("rating").orElse(null)?.let {
                            if (it.isNull("average")) null else it.getDouble("average")
                        }
                        val network = s.optObject("network").orElse(null)?.getString("name", "")?.takeIf(String::isNotBlank)
                            ?: s.optObject("webChannel").orElse(null)?.getString("name", "")?.takeIf(String::isNotBlank)
                            ?: "Unknown"
                        val genres = s.optArray("genres").orElse(null)?.let { ga ->
                            (0 until ga.length()).mapNotNull { if (ga.isNull(it)) null else ga.getString(it) }
                        }.orEmpty()
                        val imgObj = s.optObject("image").orElse(null)
                        val poster = FunTextUtils.sanitizeHttpUrl(imgObj?.getString("original", ""))
                            ?: FunTextUtils.sanitizeHttpUrl(imgObj?.getString("medium", ""))
                        val runtime = if (!s.isNull("averageRuntime")) s.getInt("averageRuntime")
                        else if (!s.isNull("runtime")) s.getInt("runtime")
                        else null
                        TvShowItem(
                            name = s.getString("name", "TV Show"),
                            url = FunTextUtils.sanitizeHttpUrl(s.getString("url", ""), maxLength = 512) ?: "https://www.tvmaze.com",
                            rating = rating,
                            status = s.getString("status", "Unknown"),
                            network = network,
                            premiered = if (s.isNull("premiered")) "TBA" else s.getString("premiered", "TBA"),
                            runtimeMin = runtime,
                            genres = genres,
                            summary = if (s.isNull("summary")) "No summary available." else FunTextUtils.stripHtml(s.getString("summary", "")),
                            posterUrl = poster
                        )
                    }
                    val session = PagedList(shows, 0)
                    val sid = tvSessions.create(session)
                    val (embed, row) = buildTvView(sid, session)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("TV show lookup failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildTvView(sid: String, s: PagedList<TvShowItem>): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val show = s.items[s.index]
        val eb = EmbedBuilder()
            .setColor(Color(16, 185, 129))
            .setTitle(FunTextUtils.truncate(show.name, 250), show.url)
            .setDescription(FunTextUtils.truncate(FunTextUtils.sanitizeMentions(show.summary), 900))
            .addField("Rating", show.rating?.let { String.format(Locale.US, "⭐ **%.1f / 10**", it) } ?: "N/A", true)
            .addField("Status", FunTextUtils.truncate(show.status.ifBlank { "Unknown" }, 100), true)
            .addField("Network", FunTextUtils.truncate(show.network.ifBlank { "Unknown" }, 100), true)
            .addField("Premiered", FunTextUtils.truncate(show.premiered.ifBlank { "TBA" }, 100), true)
            .addField("Runtime", show.runtimeMin?.let { "$it min" } ?: "—", true)
            .addField("Genres", FunTextUtils.truncate(show.genres.joinToString(", ").ifBlank { "—" }, 200), true)
            .setFooter("TVMaze • Result ${s.index + 1}/${s.items.size}")
        show.posterUrl?.let { eb.setThumbnail(it) }
        val row = ActionRow.of(
            Button.secondary("fun:media:tv:prev:$sid", "◀ Prev").withDisabled(s.items.size <= 1),
            Button.secondary("fun:media:tv:next:$sid", "Next ▶").withDisabled(s.items.size <= 1),
            Button.link(show.url, "TVMaze Page")
        )
        eb.build() to row
    }

    private fun handleBookSearch(event: SlashCommandInteractionEvent) {
        val query = event.getOption("query")?.asString?.trim().orEmpty()
        if (query.isBlank()) {
            event.reply("Provide a book title or author to search.").setEphemeral(true).queue()
            return
        }
        event.deferReply().queue({
            FunHttpClient.runAsync {
                try {
                    val obj = FunHttpClient.getJsonObject(
                        "https://openlibrary.org/search.json?q=${FunHttpClient.encode(query)}&limit=8",
                        cacheTtlSeconds = 600
                    )
                    val docs = obj.optArray("docs").orElse(null)
                    if (docs == null || docs.isEmpty) {
                        event.hook.editOriginal("No books found for `${FunTextUtils.truncate(query.replace("`", "'"), 60)}`.")
                            .setAllowedMentions(emptyList())
                            .queue()
                        return@runAsync
                    }
                    val books = (0 until docs.length()).map { i ->
                        val d = docs.getObject(i)
                        val authors = d.optArray("author_name").orElse(null)?.let { arr ->
                            (0 until minOf(arr.length(), 3)).mapNotNull { if (arr.isNull(it)) null else arr.getString(it) }
                        }.orEmpty().joinToString(", ").ifBlank { "Unknown Author" }
                        val coverId = if (d.hasKey("cover_i") && !d.isNull("cover_i")) d.getInt("cover_i") else null
                        val subjects = d.optArray("subject").orElse(null)?.let { arr ->
                            (0 until minOf(arr.length(), 5)).mapNotNull { if (arr.isNull(it)) null else arr.getString(it) }
                        }.orEmpty()
                        val key = d.getString("key", "")
                        BookItem(
                            title = d.getString("title", "Book"),
                            authors = authors,
                            firstYear = if (d.hasKey("first_publish_year") && !d.isNull("first_publish_year")) d.getInt("first_publish_year") else null,
                            pages = if (d.hasKey("number_of_pages_median") && !d.isNull("number_of_pages_median")) d.getInt("number_of_pages_median") else null,
                            rating = if (d.hasKey("ratings_average") && !d.isNull("ratings_average")) d.getDouble("ratings_average") else null,
                            subjects = subjects,
                            coverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-L.jpg" },
                            workUrl = FunTextUtils.sanitizeHttpUrl(
                                if (key.startsWith("/")) "https://openlibrary.org$key" else "https://openlibrary.org",
                                maxLength = 512
                            ) ?: "https://openlibrary.org"
                        )
                    }
                    val session = PagedList(books, 0)
                    val sid = bookSessions.create(session)
                    val (embed, row) = buildBookView(sid, session)
                    event.hook.editOriginalEmbeds(embed)
                        .setComponents(row)
                        .setAllowedMentions(emptyList())
                        .queue()
                } catch (e: Exception) {
                    event.hook.editOriginal("OpenLibrary book search failed: ${unwrapErrorMessage(e)}")
                        .setAllowedMentions(emptyList())
                        .queue()
                }
            }
        }, {})
    }

    private fun buildBookView(sid: String, s: PagedList<BookItem>): Pair<net.dv8tion.jda.api.entities.MessageEmbed, ActionRow> = synchronized(s) {
        val b = s.items[s.index]
        val eb = EmbedBuilder()
            .setColor(Color(217, 119, 6))
            .setAuthor("📚 ${FunTextUtils.truncate(b.authors, 200)}")
            .setTitle(FunTextUtils.truncate(b.title, 250), b.workUrl)
            .addField("First Published", b.firstYear?.toString() ?: "Unknown", true)
            .addField("Pages", b.pages?.let { "$it pages" } ?: "—", true)
            .addField("Rating", b.rating?.let { String.format(Locale.US, "⭐ %.2f / 5", it) } ?: "N/A", true)
            .setFooter("Open Library • Result ${s.index + 1}/${s.items.size}")
        if (b.subjects.isNotEmpty()) {
            eb.addField("Topics", FunTextUtils.truncate(b.subjects.joinToString(", "), 300), false)
        }
        b.coverUrl?.let { eb.setThumbnail(it) }
        val row = ActionRow.of(
            Button.secondary("fun:media:book:prev:$sid", "◀ Prev").withDisabled(s.items.size <= 1),
            Button.secondary("fun:media:book:next:$sid", "Next ▶").withDisabled(s.items.size <= 1),
            Button.link(b.workUrl, "Open Library")
        )
        eb.build() to row
    }

    // ==================== Button Router ====================

    fun handleButton(event: ButtonInteractionEvent, parts: List<String>) {
        // fun:media:<kind>:<action>:<sid>
        if (parts.size < 5) return
        val kind = parts[2]
        val action = parts[3]
        val sid = parts[4]
        when (kind) {
            "steamgame" -> {
                val s = steamGameSessions.get(sid) ?: return replyExpired(event)
                val targetIndex = synchronized(s) {
                    s.index = if (action == "prev") (s.index - 1 + s.results.size) % s.results.size else (s.index + 1) % s.results.size
                    s.index
                }
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val (embed, row) = buildSteamGameView(sid, s, targetIndex)
                            event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't load Steam game details: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "steamdeals" -> {
                val s = steamDealSessions.get(sid) ?: return replyExpired(event)
                stepPaged(s, action)
                val (embed, row) = buildSteamDealView(sid, s)
                event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "anime" -> {
                val s = animeSessions.get(sid) ?: return replyExpired(event)
                stepPaged(s, action)
                val (embed, row) = buildAnimeView(sid, s, isRandom = false)
                event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "animerand" -> {
                val s = animeSessions.get(sid) ?: return replyExpired(event)
                event.deferEdit().queue({
                    FunHttpClient.runAsync {
                        try {
                            val entry = fetchRandomGoodAnime(s.extraTag.takeIf { it.isNotBlank() })
                            if (entry != null) {
                                val next = PagedList(listOf(entry), 0, s.extraTag)
                                val newSid = animeSessions.create(next)
                                val (embed, row) = buildAnimeView(newSid, next, isRandom = true)
                                event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                            } else {
                                event.hook.sendMessage("Couldn't roll another anime right now.").setEphemeral(true).queue()
                            }
                        } catch (e: Exception) {
                            event.hook.sendMessage("Couldn't roll another anime: ${unwrapErrorMessage(e)}")
                                .setAllowedMentions(emptyList())
                                .setEphemeral(true)
                                .queue()
                        }
                    }
                }, {})
            }
            "music" -> {
                val s = musicSessions.get(sid) ?: return replyExpired(event)
                if (action == "lyrics") {
                    val track = synchronized(s) { s.items[s.index] }
                    event.deferReply().queue({
                        FunHttpClient.runAsync {
                            try {
                                val ls = fetchLyricsSession("${track.title} ${track.artist}")
                                if (ls == null) {
                                    event.hook.editOriginal("Couldn't find lyrics for **${track.title}** by **${track.artist}**.")
                                        .setAllowedMentions(emptyList())
                                        .queue()
                                } else {
                                    val lsid = lyricsSessions.create(ls)
                                    val (embed, row) = buildLyricsView(lsid, ls)
                                    event.hook.editOriginalEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                                }
                            } catch (e: Exception) {
                                event.hook.editOriginal("Lyrics lookup failed: ${unwrapErrorMessage(e)}")
                                    .setAllowedMentions(emptyList())
                                    .queue()
                            }
                        }
                    }, {})
                } else {
                    stepPaged(s, action)
                    val (embed, row) = buildMusicView(sid, s)
                    event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
                }
            }
            "lyrics" -> {
                val s = lyricsSessions.get(sid) ?: return replyExpired(event)
                synchronized(s) {
                    if (action == "prev") s.page = (s.page - 1).coerceAtLeast(0)
                    else s.page = (s.page + 1).coerceAtMost(s.pages.size - 1)
                }
                val (embed, row) = buildLyricsView(sid, s)
                event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "tv" -> {
                val s = tvSessions.get(sid) ?: return replyExpired(event)
                stepPaged(s, action)
                val (embed, row) = buildTvView(sid, s)
                event.editMessageEmbeds(embed).setComponents(row).setAllowedMentions(emptyList()).queue()
            }
            "book" -> {
                val s = bookSessions.get(sid) ?: return replyExpired(event)
                stepPaged(s, action)
                val (embed, row) = buildBookView(sid, s)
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

    private fun <T> stepPaged(s: PagedList<T>, action: String) {
        synchronized(s) {
            s.index = if (action == "prev") (s.index - 1 + s.items.size) % s.items.size else (s.index + 1) % s.items.size
        }
    }

    private fun replyExpired(event: ButtonInteractionEvent) {
        event.reply("This viewer session expired. Run the command again!").setEphemeral(true).queue()
    }
}
