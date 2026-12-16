package gb.paintdev.funcommands

import net.dv8tion.jda.api.interactions.IntegrationType
import net.dv8tion.jda.api.interactions.InteractionContextType
import net.dv8tion.jda.api.interactions.commands.OptionType
import net.dv8tion.jda.api.interactions.commands.build.Commands
import net.dv8tion.jda.api.interactions.commands.build.OptionData
import net.dv8tion.jda.api.interactions.commands.build.SlashCommandData
import net.dv8tion.jda.api.interactions.commands.build.SubcommandData

internal object FunCommandRegistry {
    val commandNames: Set<String> = setOf(
        "wiki", "wikirace", "pokemon", "space", "steam", "anime", "music", "show",
        "weather", "urban", "xkcd", "word", "recipe", "color", "critter", "hn",
        "trivia", "higherlower", "flagguess", "wordle", "connect4", "2048",
        "blackjack", "mines", "hangman", "wavelength", "duel", "quickdraw",
        "bracket", "avatarfx",
        "minecraft", "geo", "github", "mtg", "riddle",
        "chess", "battleship", "tictactoe", "memory", "anagram"
    )

    private fun funSlash(name: String, description: String): SlashCommandData =
        Commands.slash(name, description)
            .setIntegrationTypes(IntegrationType.ALL)
            .setContexts(InteractionContextType.ALL)

    fun buildCommands(): List<SlashCommandData> = listOf(
        // 1. /wiki
        funSlash("wiki", "Explore Wikipedia articles, rabbit holes, and history")
            .addSubcommands(
                SubcommandData("random", "Get a random Wikipedia article with Rabbit Hole exploration"),
                SubcommandData("search", "Search Wikipedia for any topic")
                    .addOptions(
                        OptionData(OptionType.STRING, "query", "Topic or article title", true)
                            .setAutoComplete(true)
                    ),
                SubcommandData("onthisday", "Historical events that happened on this date")
                    .addOptions(
                        OptionData(OptionType.INTEGER, "month", "Month (1-12, defaults to today)", false)
                            .setRequiredRange(1, 12),
                        OptionData(OptionType.INTEGER, "day", "Day of month (1-31, defaults to today)", false)
                            .setRequiredRange(1, 31)
                    )
            ),

        // 2. /wikirace
        funSlash("wikirace", "Speedrun from one Wikipedia article to another using real page links")
            .addOptions(
                OptionData(OptionType.STRING, "start", "Optional starting Wikipedia article", false)
                    .setAutoComplete(true),
                OptionData(OptionType.STRING, "target", "Optional target Wikipedia article", false)
                    .setAutoComplete(true)
            ),

        // 3. /pokemon
        funSlash("pokemon", "Pokédex lookup, Who's That Pokémon silhouettes, and stat battles")
            .addSubcommands(
                SubcommandData("info", "Look up any Pokémon with stats, artwork, and Shiny toggle")
                    .addOption(OptionType.STRING, "pokemon", "Name or National Dex number (blank for random)", false),
                SubcommandData("whosthat", "Guess the Pokémon from a generated silhouette card")
                    .addOptions(
                        OptionData(OptionType.STRING, "generation", "Pokémon generation pool", false)
                            .addChoice("Gen 1 (Kanto)", "gen1")
                            .addChoice("Gen 2 (Johto)", "gen2")
                            .addChoice("Gen 3 (Hoenn)", "gen3")
                            .addChoice("Gen 4 (Sinnoh)", "gen4")
                            .addChoice("Gen 5 (Unova)", "gen5")
                            .addChoice("Gen 6 (Kalos)", "gen6")
                            .addChoice("Gen 7 (Alola)", "gen7")
                            .addChoice("Gen 8 (Galar)", "gen8")
                            .addChoice("Gen 9 (Paldea)", "gen9")
                            .addChoice("All Generations (1-1025)", "all")
                    ),
                SubcommandData("battle", "Simulate a live-stat battle between two Pokémon")
                    .addOption(OptionType.STRING, "first", "First Pokémon name or ID", true)
                    .addOption(OptionType.STRING, "second", "Second Pokémon name or ID", true)
            ),

        // 4. /space
        funSlash("space", "Live ISS map tracker, upcoming rocket launches, NASA photos, and space news")
            .addSubcommands(
                SubcommandData("iss", "Track the International Space Station live on an orbital world map"),
                SubcommandData("launches", "Browse upcoming orbital rocket launches with live countdowns"),
                SubcommandData("nasa", "Search NASA's real space photography archive")
                    .addOption(OptionType.STRING, "query", "Search term (e.g. nebula, saturn, james webb)", false),
                SubcommandData("news", "Read the latest spaceflight news headlines")
            ),

        // 5. /steam
        funSlash("steam", "Live Steam game info, active player counts, and hottest Steam deals")
            .addSubcommands(
                SubcommandData("game", "Look up a Steam game with price, Metacritic, and live player count")
                    .addOption(OptionType.STRING, "query", "Game title to search", true),
                SubcommandData("deals", "Browse top-rated Steam deals happening right now")
                    .addOptions(
                        OptionData(OptionType.INTEGER, "max-price", "Maximum sale price in USD (default 20)", false)
                            .setRequiredRange(1, 100)
                    )
            ),

        // 6. /anime
        funSlash("anime", "Search anime & manga, check trending shows, or roll a top recommendation")
            .addSubcommands(
                SubcommandData("search", "Search anime or manga on AniList")
                    .addOption(OptionType.STRING, "query", "Title to search", true)
                    .addOptions(
                        OptionData(OptionType.STRING, "type", "Media type (default Anime)", false)
                            .addChoice("Anime", "ANIME")
                            .addChoice("Manga", "MANGA")
                    ),
                SubcommandData("trending", "See what anime is trending right now"),
                SubcommandData("random", "Get a random highly-rated anime recommendation")
                    .addOptions(
                        OptionData(OptionType.STRING, "genre", "Optional genre filter", false)
                            .addChoice("Action", "Action")
                            .addChoice("Adventure", "Adventure")
                            .addChoice("Comedy", "Comedy")
                            .addChoice("Drama", "Drama")
                            .addChoice("Fantasy", "Fantasy")
                            .addChoice("Mystery", "Mystery")
                            .addChoice("Psychological", "Psychological")
                            .addChoice("Sci-Fi", "Sci-Fi")
                            .addChoice("Slice of Life", "Slice of Life")
                            .addChoice("Thriller", "Thriller")
                    )
            ),

        // 7. /music
        funSlash("music", "Search songs and albums or look up full lyrics")
            .addSubcommands(
                SubcommandData("search", "Search songs with album art and one-click lyrics")
                    .addOption(OptionType.STRING, "query", "Song title or artist", true),
                SubcommandData("lyrics", "Look up song lyrics")
                    .addOption(OptionType.STRING, "query", "Song title and optional artist", true)
            ),

        // 8. /show
        funSlash("show", "Look up TV shows and books with ratings and artwork")
            .addSubcommands(
                SubcommandData("tv", "Search TV shows via TVMaze")
                    .addOption(OptionType.STRING, "query", "TV show name", true),
                SubcommandData("book", "Search books via Open Library")
                    .addOption(OptionType.STRING, "query", "Book title or author", true)
            ),

        // 9. /weather
        funSlash("weather", "Live weather forecast with a rendered 24-hour temperature & rain chart")
            .addOption(OptionType.STRING, "location", "City or place name (e.g. Tokyo, London, Austin)", true),

        // 10. /urban
        funSlash("urban", "Look up slang on Urban Dictionary (or get a random entry)")
            .addOption(OptionType.STRING, "term", "Slang term to look up (leave blank for random)", false),

        // 11. /xkcd
        funSlash("xkcd", "Read an xkcd comic with hover alt-text and navigation buttons")
            .addOptions(
                OptionData(OptionType.INTEGER, "number", "Specific comic number", false)
                    .setRequiredRange(1, 10000),
                OptionData(OptionType.BOOLEAN, "random", "Fetch a random comic instead of the latest", false)
            ),

        // 12. /word
        funSlash("word", "Dictionary definitions, rhymes & associations, and random real facts")
            .addSubcommands(
                SubcommandData("define", "Look up an English word's phonetics and definitions")
                    .addOption(OptionType.STRING, "word", "Word to define", true),
                SubcommandData("rhyme", "Find exact rhymes, near rhymes, and related words")
                    .addOption(OptionType.STRING, "word", "Word to rhyme with", true),
                SubcommandData("fact", "Get a genuinely surprising random real fact")
            ),

        // 13. /recipe
        funSlash("recipe", "Discover real meal and drink recipes with ingredients and step-by-step instructions")
            .addSubcommands(
                SubcommandData("meal", "Search a meal recipe or roll a random dish")
                    .addOption(OptionType.STRING, "query", "Dish name (blank for random)", false),
                SubcommandData("drink", "Search a cocktail/drink recipe or roll a random drink")
                    .addOption(OptionType.STRING, "query", "Drink name (blank for random)", false)
            ),

        // 14. /color
        funSlash("color", "Generate a designer color swatch & harmony palette card")
            .addOptions(
                OptionData(OptionType.STRING, "hex", "6-digit hex code like #3B82F6 (blank for random)", false),
                OptionData(OptionType.STRING, "mode", "Color harmony scheme", false)
                    .addChoice("Analogic", "analogic")
                    .addChoice("Complement", "complement")
                    .addChoice("Triad", "triad")
                    .addChoice("Monochrome", "monochrome")
            ),

        // 15. /critter
        funSlash("critter", "Fetch a random dog (by breed!), fox, or duck photo")
            .addOptions(
                OptionData(OptionType.STRING, "kind", "Animal type (random if omitted)", false)
                    .addChoice("Dog", "dog")
                    .addChoice("Fox", "fox")
                    .addChoice("Duck", "duck"),
                OptionData(OptionType.STRING, "breed", "Optional dog breed (e.g. corgi, shiba, husky)", false)
            ),

        // 16. /hn
        funSlash("hn", "Browse live Hacker News stories right now")
            .addOptions(
                OptionData(OptionType.STRING, "feed", "Which Hacker News feed to browse", false)
                    .addChoice("Top Stories", "top")
                    .addChoice("Best Stories", "best")
                    .addChoice("Ask HN", "ask")
                    .addChoice("Show HN", "show")
            ),

        // 17. /trivia
        funSlash("trivia", "Play interactive live trivia across 12+ categories")
            .addOptions(
                OptionData(OptionType.INTEGER, "category", "Trivia category", false)
                    .addChoice("General Knowledge", 9)
                    .addChoice("Video Games", 15)
                    .addChoice("Computers & Tech", 18)
                    .addChoice("Science & Nature", 17)
                    .addChoice("Film", 11)
                    .addChoice("Music", 12)
                    .addChoice("Anime & Manga", 31)
                    .addChoice("History", 23)
                    .addChoice("Geography", 22)
                    .addChoice("Mythology", 20)
                    .addChoice("Sports", 21)
                    .addChoice("Mathematics", 19),
                OptionData(OptionType.STRING, "difficulty", "Difficulty level", false)
                    .addChoice("Any", "any")
                    .addChoice("Easy", "easy")
                    .addChoice("Medium", "medium")
                    .addChoice("Hard", "hard"),
                OptionData(OptionType.BOOLEAN, "solo", "Restrict buttons so only you can answer (default false)", false)
            ),

        // 18. /higherlower
        funSlash("higherlower", "Play Higher or Lower with live Steam players, countries, or Pokémon")
            .addOptions(
                OptionData(OptionType.STRING, "mode", "What to compare", false)
                    .addChoice("Live Steam Players Right Now", "steam")
                    .addChoice("Country Population", "population")
                    .addChoice("Country Land Area (km²)", "area")
                    .addChoice("Pokémon Base Stat Total", "pokemon")
            ),

        // 19. /flagguess
        funSlash("flagguess", "Guess the country from its real flag (or guess world capitals!)")
            .addOptions(
                OptionData(OptionType.STRING, "mode", "Game mode", false)
                    .addChoice("Guess the Flag", "flag")
                    .addChoice("Guess the Capital", "capital"),
                OptionData(OptionType.STRING, "difficulty", "Difficulty tier", false)
                    .addChoice("Easy (Famous)", "easy")
                    .addChoice("Medium (Standard)", "medium")
                    .addChoice("Hard (All 125+ Countries)", "hard")
            ),

        // 20. /wordle
        funSlash("wordle", "Play Wordle with a rendered dark-mode board and live QWERTY keyboard")
            .addOptions(
                OptionData(OptionType.STRING, "mode", "Daily UTC word or unlimited random words", false)
                    .addChoice("Unlimited Random", "unlimited")
                    .addChoice("Daily Puzzle (Same for everyone today)", "daily")
            ),

        // 21. /connect4
        funSlash("connect4", "Play Connect 4 with a rendered board against a friend or smart AI")
            .addOptions(
                OptionData(OptionType.USER, "opponent", "Friend to challenge (leave blank to play against AI)", false),
                OptionData(OptionType.STRING, "difficulty", "AI difficulty when playing solo", false)
                    .addChoice("Easy", "easy")
                    .addChoice("Medium", "medium")
                    .addChoice("Hard (Minimax)", "hard")
            ),

        // 22. /2048
        funSlash("2048", "Play interactive 2048 with a live-rendered tile board"),

        // 23. /blackjack
        funSlash("blackjack", "Play casino Blackjack with rendered playing cards and session chips")
            .addOptions(
                OptionData(OptionType.INTEGER, "bet", "Chips to wager (10 to your bankroll)", false)
                    .setRequiredRange(10, 100000)
            ),

        // 24. /mines
        funSlash("mines", "Play interactive push-your-luck Mines or classic spoiler Minesweeper")
            .addSubcommands(
                SubcommandData("play", "Interactive 4x5 clickable Mines grid with live multiplier & Cash Out")
                    .addOptions(
                        OptionData(OptionType.INTEGER, "bombs", "Number of hidden mines (1-15, default 4)", false)
                            .setRequiredRange(1, 15)
                    ),
                SubcommandData("classic", "Classic spoiler-grid Minesweeper with guaranteed safe center")
                    .addOptions(
                        OptionData(OptionType.INTEGER, "size", "Grid width/height (5-8, default 7)", false)
                            .setRequiredRange(5, 8),
                        OptionData(OptionType.INTEGER, "bombs", "Number of mines", false)
                            .setRequiredRange(3, 40)
                    )
            ),

        // 25. /hangman
        funSlash("hangman", "Play co-op or solo Hangman with a live rendered gallows card")
            .addOptions(
                OptionData(OptionType.STRING, "category", "Word category", false)
                    .addChoice("Random", "random")
                    .addChoice("Movies", "movies")
                    .addChoice("Video Games", "games")
                    .addChoice("Tech & Code", "tech")
                    .addChoice("Space & Astronomy", "space")
                    .addChoice("Animals", "animals")
                    .addChoice("Food & Drink", "food")
            ),

        // 26. /wavelength
        funSlash("wavelength", "Play the Wavelength party mind-reading game with a rendered spectrum dial"),

        // 27. /duel
        funSlash("duel", "Tactical simultaneous-turn arena duel against a friend or the Bot")
            .addOption(OptionType.USER, "opponent", "Friend to duel (omit to fight Arena Bot)", false),

        // 28. /quickdraw
        funSlash("quickdraw", "Wild West millisecond reaction test — wait for GREEN, don't false-start!"),

        // 29. /bracket
        funSlash("bracket", "Run a live 4- or 8-item knockout tournament bracket with server voting")
            .addOptions(
                OptionData(OptionType.STRING, "preset", "Built-in tournament theme", false)
                    .addChoice("Greatest Video Game", "games")
                    .addChoice("Best Programming Language", "languages")
                    .addChoice("Ultimate Comfort Food", "food")
                    .addChoice("Best Beverage", "drinks")
                    .addChoice("Best Superpower", "superpowers")
                    .addChoice("Best Sci-Fi / Action Movie", "movies")
                    .addChoice("Elite Late-Night Snack", "snacks")
                    .addChoice("S-Tier Pet", "pets"),
                OptionData(OptionType.STRING, "items", "Custom 4 or 8 comma-separated contenders", false),
                OptionData(OptionType.STRING, "title", "Custom tournament title", false)
            ),

        // 30. /avatarfx
        funSlash("avatarfx", "Apply crisp visual effects or generate collectible cards from any avatar")
            .addSubcommands(
                SubcommandData("wanted", "Put someone on a classic Wild West Wanted poster")
                    .addOption(OptionType.USER, "user", "Target user (defaults to you)", false),
                SubcommandData("pixelate", "Turn an avatar into a retro 8-bit pixel mosaic")
                    .addOption(OptionType.USER, "user", "Target user (defaults to you)", false)
                    .addOptions(
                        OptionData(OptionType.INTEGER, "blocks", "Grid resolution (8-48, default 20)", false)
                            .setRequiredRange(8, 48)
                    ),
                SubcommandData("glitch", "Apply cyberpunk RGB chromatic aberration & scanline glitch")
                    .addOption(OptionType.USER, "user", "Target user (defaults to you)", false),
                SubcommandData("deepfry", "Maximum saturation, high contrast chaotic deep-fry")
                    .addOption(OptionType.USER, "user", "Target user (defaults to you)", false),
                SubcommandData("ascii", "Render an avatar as phosphor-green terminal ASCII art")
                    .addOption(OptionType.USER, "user", "Target user (defaults to you)", false),
                SubcommandData("palette", "Extract the 5 dominant colors of an avatar into a swatch card")
                    .addOption(OptionType.USER, "user", "Target user (defaults to you)", false),
                SubcommandData("card", "Generate a holographic-style RPG Trading Card with stats & rarity")
                    .addOption(OptionType.USER, "user", "Target user (defaults to you)", false)
            ),

        // 31. /minecraft
        funSlash("minecraft", "Live Minecraft server pings and 3D player skin lookups")
            .addSubcommands(
                SubcommandData("server", "Check live status, players, version, and MOTD of any Minecraft server")
                    .addOption(OptionType.STRING, "address", "Server address (e.g. play.hypixel.net)", true),
                SubcommandData("player", "Look up a Minecraft player's UUID and 3D full-body skin render")
                    .addOption(OptionType.STRING, "username", "Minecraft Java username", true)
            ),

        // 32. /geo
        funSlash("geo", "Great-circle flight distance maps, live USGS earthquakes, and country dossiers")
            .addSubcommands(
                SubcommandData("distance", "Measure distance & draw a great-circle flight path map between two cities")
                    .addOption(OptionType.STRING, "from", "Starting city (e.g. London)", true)
                    .addOption(OptionType.STRING, "to", "Destination city (e.g. Tokyo)", true),
                SubcommandData("quakes", "Plot live global earthquakes from the past 24 hours on a seismic map")
                    .addOptions(
                        OptionData(OptionType.STRING, "feed", "Minimum magnitude threshold", false)
                            .addChoice("Magnitude 4.5+ (Significant)", "4.5")
                            .addChoice("Magnitude 2.5+ (All Moderate)", "2.5")
                    ),
                SubcommandData("country", "View facts, flag, population, and Wikipedia intro for a country")
                    .addOption(OptionType.STRING, "name", "Country name or 2-letter code (blank for random)", false)
            ),

        // 33. /github
        funSlash("github", "Inspect public GitHub repositories and developer profiles live")
            .addSubcommands(
                SubcommandData("repo", "Show live stars, forks, language, and info for a GitHub repository")
                    .addOption(OptionType.STRING, "repo", "Repository in owner/name format (e.g. paintdev/veryGoodBot)", true),
                SubcommandData("user", "Show a GitHub user's profile and top starred repositories")
                    .addOption(OptionType.STRING, "username", "GitHub username", true)
            ),

        // 34. /mtg
        funSlash("mtg", "Search any Magic: The Gathering card or roll a random card via Scryfall")
            .addOption(OptionType.STRING, "card", "Card name to search (leave blank for a random card)", false),

        // 35. /riddle
        funSlash("riddle", "Solve a clever riddle with optional first-letter hint and reveal buttons"),

        // 36. /chess
        funSlash("chess", "Play full legal Chess on a rendered vector board vs a friend or Chess AI")
            .addOptions(
                OptionData(OptionType.USER, "opponent", "Friend to challenge (leave blank to play against Chess Bot)", false),
                OptionData(OptionType.STRING, "difficulty", "AI difficulty when playing solo", false)
                    .addChoice("Easy", "easy")
                    .addChoice("Medium (Minimax)", "medium")
            ),

        // 37. /battleship
        funSlash("battleship", "Play 8x8 Battleship on a live sonar radar against a Hunt/Target AI"),

        // 38. /tictactoe
        funSlash("tictactoe", "Instant clickable 3x3 Tic-Tac-Toe vs a friend or unbeatable AI")
            .addOptions(
                OptionData(OptionType.USER, "opponent", "Friend to challenge (leave blank for AI)", false),
                OptionData(OptionType.STRING, "difficulty", "AI difficulty when playing solo", false)
                    .addChoice("Hard (Unbeatable)", "hard")
                    .addChoice("Casual", "casual")
            ),

        // 39. /memory
        funSlash("memory", "Play interactive 4x4 emoji Memory Match solo or head-to-head")
            .addOption(OptionType.USER, "opponent", "Optional friend for 2-player Memory Match", false),

        // 40. /anagram
        funSlash("anagram", "Unscramble wooden Scrabble tiles as fast as you can with optional dictionary hints")
    )
}
