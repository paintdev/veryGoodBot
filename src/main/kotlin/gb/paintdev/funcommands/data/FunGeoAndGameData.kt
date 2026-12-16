package gb.paintdev.funcommands.data

internal data class CountryInfo(
    val code: String,
    val name: String,
    val capital: String,
    val region: String,
    val population: Long,
    val areaKm2: Long,
    val tier: Int // 1 = famous, 2 = standard, 3 = hardcore
) {
    val flagUrl: String get() = "https://flagcdn.com/w320/${code.lowercase()}.png"
    val flagSmallUrl: String get() = "https://flagcdn.com/w160/${code.lowercase()}.png"
}

internal data class SteamGameSeed(
    val appId: Int,
    val name: String,
    val genre: String
) {
    val headerUrl: String get() = "https://shared.akamai.steamstatic.com/store_item_assets/steam/apps/$appId/header.jpg"
}

internal object FunGeoAndGameData {
    val countries: List<CountryInfo> = listOf(
        // Tier 1: Famous / recognizable globally
        CountryInfo("us", "United States", "Washington, D.C.", "North America", 339_996_000L, 9_833_517L, 1),
        CountryInfo("gb", "United Kingdom", "London", "Europe", 67_736_000L, 242_495L, 1),
        CountryInfo("ca", "Canada", "Ottawa", "North America", 40_097_000L, 9_984_670L, 1),
        CountryInfo("jp", "Japan", "Tokyo", "Asia", 123_294_000L, 377_975L, 1),
        CountryInfo("de", "Germany", "Berlin", "Europe", 83_294_000L, 357_592L, 1),
        CountryInfo("fr", "France", "Paris", "Europe", 68_170_000L, 551_695L, 1),
        CountryInfo("it", "Italy", "Rome", "Europe", 58_870_000L, 301_340L, 1),
        CountryInfo("es", "Spain", "Madrid", "Europe", 48_345_000L, 505_992L, 1),
        CountryInfo("br", "Brazil", "Brasília", "South America", 216_422_000L, 8_515_767L, 1),
        CountryInfo("mx", "Mexico", "Mexico City", "North America", 128_455_000L, 1_964_375L, 1),
        CountryInfo("cn", "China", "Beijing", "Asia", 1_410_710_000L, 9_596_961L, 1),
        CountryInfo("in", "India", "New Delhi", "Asia", 1_428_627_000L, 3_287_263L, 1),
        CountryInfo("kr", "South Korea", "Seoul", "Asia", 51_784_000L, 100_210L, 1),
        CountryInfo("au", "Australia", "Canberra", "Oceania", 26_638_000L, 7_692_024L, 1),
        CountryInfo("ru", "Russia", "Moscow", "Europe / Asia", 144_444_000L, 17_098_246L, 1),
        CountryInfo("ar", "Argentina", "Buenos Aires", "South America", 46_654_000L, 2_780_400L, 1),
        CountryInfo("ch", "Switzerland", "Bern", "Europe", 8_849_000L, 41_285L, 1),
        CountryInfo("se", "Sweden", "Stockholm", "Europe", 10_551_000L, 450_295L, 1),
        CountryInfo("no", "Norway", "Oslo", "Europe", 5_519_000L, 385_207L, 1),
        CountryInfo("gr", "Greece", "Athens", "Europe", 10_341_000L, 131_957L, 1),
        CountryInfo("tr", "Turkey", "Ankara", "Europe / Asia", 85_816_000L, 783_562L, 1),
        CountryInfo("eg", "Egypt", "Cairo", "Africa", 112_716_000L, 1_002_450L, 1),
        CountryInfo("za", "South Africa", "Pretoria", "Africa", 60_414_000L, 1_221_037L, 1),
        CountryInfo("nl", "Netherlands", "Amsterdam", "Europe", 17_879_000L, 41_850L, 1),
        CountryInfo("pl", "Poland", "Warsaw", "Europe", 36_685_000L, 312_696L, 1),
        CountryInfo("ua", "Ukraine", "Kyiv", "Europe", 36_744_000L, 603_550L, 1),
        CountryInfo("pt", "Portugal", "Lisbon", "Europe", 10_467_000L, 92_212L, 1),
        CountryInfo("ie", "Ireland", "Dublin", "Europe", 5_262_000L, 70_273L, 1),
        CountryInfo("nz", "New Zealand", "Wellington", "Oceania", 5_223_000L, 268_021L, 1),
        CountryInfo("sa", "Saudi Arabia", "Riyadh", "Asia", 36_947_000L, 2_149_690L, 1),
        CountryInfo("il", "Israel", "Jerusalem", "Asia", 9_756_000L, 22_072L, 1),
        CountryInfo("vn", "Vietnam", "Hanoi", "Asia", 98_858_000L, 331_212L, 1),
        CountryInfo("th", "Thailand", "Bangkok", "Asia", 71_801_000L, 513_120L, 1),
        CountryInfo("ph", "Philippines", "Manila", "Asia", 117_337_000L, 300_000L, 1),
        CountryInfo("id", "Indonesia", "Jakarta", "Asia", 277_534_000L, 1_904_569L, 1),
        CountryInfo("fi", "Finland", "Helsinki", "Europe", 5_584_000L, 338_424L, 1),
        CountryInfo("dk", "Denmark", "Copenhagen", "Europe", 5_946_000L, 42_951L, 1),
        CountryInfo("be", "Belgium", "Brussels", "Europe", 11_686_000L, 30_528L, 1),
        CountryInfo("at", "Austria", "Vienna", "Europe", 9_132_000L, 83_879L, 1),
        CountryInfo("jm", "Jamaica", "Kingston", "North America", 2_825_000L, 10_991L, 1),

        // Tier 2: Standard geography challenge
        CountryInfo("co", "Colombia", "Bogotá", "South America", 52_085_000L, 1_141_748L, 2),
        CountryInfo("cl", "Chile", "Santiago", "South America", 19_629_000L, 756_102L, 2),
        CountryInfo("pe", "Peru", "Lima", "South America", 34_352_000L, 1_285_216L, 2),
        CountryInfo("ve", "Venezuela", "Caracas", "South America", 28_838_000L, 916_445L, 2),
        CountryInfo("ec", "Ecuador", "Quito", "South America", 18_190_000L, 276_841L, 2),
        CountryInfo("uy", "Uruguay", "Montevideo", "South America", 3_423_000L, 176_215L, 2),
        CountryInfo("cu", "Cuba", "Havana", "North America", 11_194_000L, 109_884L, 2),
        CountryInfo("is", "Iceland", "Reykjavik", "Europe", 393_000L, 103_000L, 2),
        CountryInfo("cz", "Czechia", "Prague", "Europe", 10_827_000L, 78_866L, 2),
        CountryInfo("hu", "Hungary", "Budapest", "Europe", 9_599_000L, 93_028L, 2),
        CountryInfo("ro", "Romania", "Bucharest", "Europe", 19_051_000L, 238_397L, 2),
        CountryInfo("bg", "Bulgaria", "Sofia", "Europe", 6_447_000L, 110_879L, 2),
        CountryInfo("hr", "Croatia", "Zagreb", "Europe", 3_853_000L, 56_594L, 2),
        CountryInfo("rs", "Serbia", "Belgrade", "Europe", 6_641_000L, 88_361L, 2),
        CountryInfo("sk", "Slovakia", "Bratislava", "Europe", 5_426_000L, 49_035L, 2),
        CountryInfo("si", "Slovenia", "Ljubljana", "Europe", 2_120_000L, 20_273L, 2),
        CountryInfo("ee", "Estonia", "Tallinn", "Europe", 1_366_000L, 45_227L, 2),
        CountryInfo("lv", "Latvia", "Riga", "Europe", 1_883_000L, 64_589L, 2),
        CountryInfo("lt", "Lithuania", "Vilnius", "Europe", 2_871_000L, 65_300L, 2),
        CountryInfo("ng", "Nigeria", "Abuja", "Africa", 223_804_000L, 923_768L, 2),
        CountryInfo("ke", "Kenya", "Nairobi", "Africa", 55_100_000L, 580_367L, 2),
        CountryInfo("ma", "Morocco", "Rabat", "Africa", 37_840_000L, 446_550L, 2),
        CountryInfo("et", "Ethiopia", "Addis Ababa", "Africa", 126_527_000L, 1_104_300L, 2),
        CountryInfo("gh", "Ghana", "Accra", "Africa", 34_121_000L, 238_533L, 2),
        CountryInfo("dz", "Algeria", "Algiers", "Africa", 45_606_000L, 2_381_741L, 2),
        CountryInfo("tz", "Tanzania", "Dodoma", "Africa", 67_438_000L, 945_087L, 2),
        CountryInfo("pk", "Pakistan", "Islamabad", "Asia", 240_485_000L, 881_912L, 2),
        CountryInfo("bd", "Bangladesh", "Dhaka", "Asia", 172_954_000L, 147_570L, 2),
        CountryInfo("my", "Malaysia", "Kuala Lumpur", "Asia", 34_308_000L, 330_803L, 2),
        CountryInfo("sg", "Singapore", "Singapore", "Asia", 5_917_000L, 734L, 2),
        CountryInfo("np", "Nepal", "Kathmandu", "Asia", 30_896_000L, 147_516L, 2),
        CountryInfo("lk", "Sri Lanka", "Sri Jayawardenepura Kotte", "Asia", 21_893_000L, 65_610L, 2),
        CountryInfo("kz", "Kazakhstan", "Astana", "Asia", 19_879_000L, 2_724_900L, 2),
        CountryInfo("ir", "Iran", "Tehran", "Asia", 89_172_000L, 1_648_195L, 2),
        CountryInfo("iq", "Iraq", "Baghdad", "Asia", 45_504_000L, 438_317L, 2),
        CountryInfo("ae", "United Arab Emirates", "Abu Dhabi", "Asia", 9_516_000L, 83_600L, 2),
        CountryInfo("qa", "Qatar", "Doha", "Asia", 2_716_000L, 11_586L, 2),
        CountryInfo("mn", "Mongolia", "Ulaanbaatar", "Asia", 3_447_000L, 1_564_110L, 2),
        CountryInfo("tw", "Taiwan", "Taipei", "Asia", 23_588_000L, 36_197L, 2),
        CountryInfo("pa", "Panama", "Panama City", "North America", 4_468_000L, 75_417L, 2),
        CountryInfo("cr", "Costa Rica", "San José", "North America", 5_212_000L, 51_100L, 2),

        // Tier 3: Hardcore vexillology & geography
        CountryInfo("bt", "Bhutan", "Thimphu", "Asia", 787_000L, 38_394L, 3),
        CountryInfo("al", "Albania", "Tirana", "Europe", 2_832_000L, 28_748L, 3),
        CountryInfo("mk", "North Macedonia", "Skopje", "Europe", 1_832_000L, 25_713L, 3),
        CountryInfo("ba", "Bosnia and Herzegovina", "Sarajevo", "Europe", 3_210_000L, 51_209L, 3),
        CountryInfo("me", "Montenegro", "Podgorica", "Europe", 616_000L, 13_812L, 3),
        CountryInfo("mt", "Malta", "Valletta", "Europe", 535_000L, 316L, 3),
        CountryInfo("cy", "Cyprus", "Nicosia", "Europe", 1_260_000L, 9_251L, 3),
        CountryInfo("lu", "Luxembourg", "Luxembourg", "Europe", 660_000L, 2_586L, 3),
        CountryInfo("ge", "Georgia", "Tbilisi", "Europe / Asia", 3_728_000L, 69_700L, 3),
        CountryInfo("am", "Armenia", "Yerevan", "Asia", 2_777_000L, 29_743L, 3),
        CountryInfo("az", "Azerbaijan", "Baku", "Asia", 10_412_000L, 86_600L, 3),
        CountryInfo("uz", "Uzbekistan", "Tashkent", "Asia", 36_412_000L, 448_978L, 3),
        CountryInfo("kg", "Kyrgyzstan", "Bishkek", "Asia", 7_100_000L, 199_951L, 3),
        CountryInfo("kh", "Cambodia", "Phnom Penh", "Asia", 16_944_000L, 181_035L, 3),
        CountryInfo("la", "Laos", "Vientiane", "Asia", 7_633_000L, 236_800L, 3),
        CountryInfo("mm", "Myanmar", "Naypyidaw", "Asia", 54_577_000L, 676_578L, 3),
        CountryInfo("om", "Oman", "Muscat", "Asia", 4_644_000L, 309_500L, 3),
        CountryInfo("jo", "Jordan", "Amman", "Asia", 11_337_000L, 89_342L, 3),
        CountryInfo("lb", "Lebanon", "Beirut", "Asia", 5_353_000L, 10_452L, 3),
        CountryInfo("sc", "Seychelles", "Victoria", "Africa", 107_000L, 459L, 3),
        CountryInfo("bw", "Botswana", "Gaborone", "Africa", 2_675_000L, 581_730L, 3),
        CountryInfo("na", "Namibia", "Windhoek", "Africa", 2_604_000L, 825_615L, 3),
        CountryInfo("sn", "Senegal", "Dakar", "Africa", 17_763_000L, 196_722L, 3),
        CountryInfo("cm", "Cameroon", "Yaoundé", "Africa", 28_647_000L, 475_442L, 3),
        CountryInfo("rw", "Rwanda", "Kigali", "Africa", 14_094_000L, 26_338L, 3),
        CountryInfo("ug", "Uganda", "Kampala", "Africa", 48_582_000L, 241_550L, 3),
        CountryInfo("mg", "Madagascar", "Antananarivo", "Africa", 30_325_000L, 587_041L, 3),
        CountryInfo("mz", "Mozambique", "Maputo", "Africa", 33_897_000L, 801_590L, 3),
        CountryInfo("ao", "Angola", "Luanda", "Africa", 36_684_000L, 1_246_700L, 3),
        CountryInfo("tn", "Tunisia", "Tunis", "Africa", 12_458_000L, 163_610L, 3),
        CountryInfo("bo", "Bolivia", "Sucre", "South America", 12_388_000L, 1_098_581L, 3),
        CountryInfo("py", "Paraguay", "Asunción", "South America", 6_861_000L, 406_752L, 3),
        CountryInfo("gy", "Guyana", "Georgetown", "South America", 813_000L, 214_969L, 3),
        CountryInfo("sr", "Suriname", "Paramaribo", "South America", 623_000L, 163_820L, 3),
        CountryInfo("bb", "Barbados", "Bridgetown", "North America", 281_000L, 430L, 3),
        CountryInfo("bs", "Bahamas", "Nassau", "North America", 412_000L, 13_943L, 3),
        CountryInfo("tt", "Trinidad and Tobago", "Port of Spain", "North America", 1_534_000L, 5_131L, 3),
        CountryInfo("fj", "Fiji", "Suva", "Oceania", 936_000L, 18_274L, 3),
        CountryInfo("pg", "Papua New Guinea", "Port Moresby", "Oceania", 10_329_000L, 462_840L, 3),
        CountryInfo("ki", "Kiribati", "Tarawa", "Oceania", 133_000L, 811L, 3),
        CountryInfo("li", "Liechtenstein", "Vaduz", "Europe", 39_500L, 160L, 3),
        CountryInfo("ad", "Andorra", "Andorra la Vella", "Europe", 80_000L, 468L, 3),
        CountryInfo("mc", "Monaco", "Monaco", "Europe", 36_300L, 2L, 3),
        CountryInfo("va", "Vatican City", "Vatican City", "Europe", 825L, 1L, 3)
    )

    val steamGames: List<SteamGameSeed> = listOf(
        SteamGameSeed(730, "Counter-Strike 2", "FPS"),
        SteamGameSeed(570, "Dota 2", "MOBA"),
        SteamGameSeed(578080, "PUBG: BATTLEGROUNDS", "Battle Royale"),
        SteamGameSeed(1172470, "Apex Legends", "Battle Royale"),
        SteamGameSeed(440, "Team Fortress 2", "FPS"),
        SteamGameSeed(252490, "Rust", "Survival"),
        SteamGameSeed(271590, "Grand Theft Auto V", "Action"),
        SteamGameSeed(105600, "Terraria", "Sandbox"),
        SteamGameSeed(413150, "Stardew Valley", "Farming RPG"),
        SteamGameSeed(1245620, "ELDEN RING", "Action RPG"),
        SteamGameSeed(1086940, "Baldur's Gate 3", "CRPG"),
        SteamGameSeed(1091500, "Cyberpunk 2077", "RPG"),
        SteamGameSeed(292030, "The Witcher 3", "RPG"),
        SteamGameSeed(489830, "Skyrim Special Edition", "RPG"),
        SteamGameSeed(377160, "Fallout 4", "RPG"),
        SteamGameSeed(1174180, "Red Dead Redemption 2", "Action"),
        SteamGameSeed(553850, "HELLDIVERS 2", "Co-op Shooter"),
        SteamGameSeed(1623730, "Palworld", "Survival"),
        SteamGameSeed(230410, "Warframe", "Action"),
        SteamGameSeed(1085660, "Destiny 2", "Looter Shooter"),
        SteamGameSeed(359550, "Rainbow Six Siege", "Tactical FPS"),
        SteamGameSeed(381210, "Dead by Daylight", "Horror"),
        SteamGameSeed(739630, "Phasmophobia", "Co-op Horror"),
        SteamGameSeed(1966720, "Lethal Company", "Co-op Horror"),
        SteamGameSeed(2379780, "Balatro", "Roguelike Deckbuilder"),
        SteamGameSeed(367520, "Hollow Knight", "Metroidvania"),
        SteamGameSeed(504230, "Celeste", "Platformer"),
        SteamGameSeed(1145360, "Hades", "Roguelike"),
        SteamGameSeed(646570, "Slay the Spire", "Deckbuilder"),
        SteamGameSeed(632360, "Risk of Rain 2", "Roguelike"),
        SteamGameSeed(548430, "Deep Rock Galactic", "Co-op FPS"),
        SteamGameSeed(427520, "Factorio", "Automation"),
        SteamGameSeed(526870, "Satisfactory", "Automation"),
        SteamGameSeed(294100, "RimWorld", "Colony Sim"),
        SteamGameSeed(289070, "Civilization VI", "Strategy"),
        SteamGameSeed(394360, "Hearts of Iron IV", "Grand Strategy"),
        SteamGameSeed(1158310, "Crusader Kings III", "Grand Strategy"),
        SteamGameSeed(281990, "Stellaris", "Grand Strategy"),
        SteamGameSeed(4000, "Garry's Mod", "Sandbox"),
        SteamGameSeed(550, "Left 4 Dead 2", "Co-op FPS"),
        SteamGameSeed(620, "Portal 2", "Puzzle"),
        SteamGameSeed(220, "Half-Life 2", "FPS"),
        SteamGameSeed(264710, "Subnautica", "Survival"),
        SteamGameSeed(892970, "Valheim", "Survival"),
        SteamGameSeed(322330, "Don't Starve Together", "Survival"),
        SteamGameSeed(108600, "Project Zomboid", "Survival"),
        SteamGameSeed(275850, "No Man's Sky", "Exploration"),
        SteamGameSeed(227300, "Euro Truck Simulator 2", "Simulation"),
        SteamGameSeed(284160, "BeamNG.drive", "Simulation"),
        SteamGameSeed(322170, "Geometry Dash", "Rhythm"),
        SteamGameSeed(945360, "Among Us", "Social Deduction"),
        SteamGameSeed(391540, "Undertale", "RPG"),
        SteamGameSeed(250900, "The Binding of Isaac: Rebirth", "Roguelike"),
        SteamGameSeed(582010, "Monster Hunter: World", "Action RPG"),
        SteamGameSeed(236390, "War Thunder", "Vehicular Combat"),
        SteamGameSeed(1599340, "Lost Ark", "MMORPG"),
        SteamGameSeed(39210, "FINAL FANTASY XIV Online", "MMORPG"),
        SteamGameSeed(306130, "The Elder Scrolls Online", "MMORPG")
    )

    val pokemonTypeColors: Map<String, Int> = mapOf(
        "normal" to 0xA8A77A,
        "fire" to 0xEE8130,
        "water" to 0x6390F0,
        "electric" to 0xF7D02C,
        "grass" to 0x7AC74C,
        "ice" to 0x96D9D6,
        "fighting" to 0xC22E28,
        "poison" to 0xA33EA1,
        "ground" to 0xE2BF65,
        "flying" to 0xA98FF3,
        "psychic" to 0xF95587,
        "bug" to 0xA6B91A,
        "rock" to 0xB6A136,
        "ghost" to 0x735797,
        "dragon" to 0x6F35FC,
        "dark" to 0x705746,
        "steel" to 0xB7B7CE,
        "fairy" to 0xD685AD
    )

    // Complete Gen 6+ 18-type effectiveness chart: attackType -> (defendType -> multiplier)
    private val typeChart: Map<String, Map<String, Double>> = mapOf(
        "normal" to mapOf("rock" to 0.5, "ghost" to 0.0, "steel" to 0.5),
        "fire" to mapOf("fire" to 0.5, "water" to 0.5, "grass" to 2.0, "ice" to 2.0, "bug" to 2.0, "rock" to 0.5, "dragon" to 0.5, "steel" to 2.0),
        "water" to mapOf("fire" to 2.0, "water" to 0.5, "grass" to 0.5, "ground" to 2.0, "rock" to 2.0, "dragon" to 0.5),
        "electric" to mapOf("water" to 2.0, "electric" to 0.5, "grass" to 0.5, "ground" to 0.0, "flying" to 2.0, "dragon" to 0.5),
        "grass" to mapOf("fire" to 0.5, "water" to 2.0, "grass" to 0.5, "poison" to 0.5, "ground" to 2.0, "flying" to 0.5, "bug" to 0.5, "rock" to 2.0, "dragon" to 0.5, "steel" to 0.5),
        "ice" to mapOf("fire" to 0.5, "water" to 0.5, "grass" to 2.0, "ice" to 0.5, "ground" to 2.0, "flying" to 2.0, "dragon" to 2.0, "steel" to 0.5),
        "fighting" to mapOf("normal" to 2.0, "ice" to 2.0, "poison" to 0.5, "flying" to 0.5, "psychic" to 0.5, "bug" to 0.5, "rock" to 2.0, "ghost" to 0.0, "dark" to 2.0, "steel" to 2.0, "fairy" to 0.5),
        "poison" to mapOf("grass" to 2.0, "poison" to 0.5, "ground" to 0.5, "rock" to 0.5, "ghost" to 0.5, "steel" to 0.0, "fairy" to 2.0),
        "ground" to mapOf("fire" to 2.0, "electric" to 2.0, "grass" to 0.5, "poison" to 2.0, "flying" to 0.0, "bug" to 0.5, "rock" to 2.0, "steel" to 2.0),
        "flying" to mapOf("electric" to 0.5, "grass" to 2.0, "fighting" to 2.0, "bug" to 2.0, "rock" to 0.5, "steel" to 0.5),
        "psychic" to mapOf("fighting" to 2.0, "poison" to 2.0, "psychic" to 0.5, "dark" to 0.0, "steel" to 0.5),
        "bug" to mapOf("fire" to 0.5, "grass" to 2.0, "fighting" to 0.5, "poison" to 0.5, "flying" to 0.5, "psychic" to 2.0, "ghost" to 0.5, "dark" to 2.0, "steel" to 0.5, "fairy" to 0.5),
        "rock" to mapOf("fire" to 2.0, "ice" to 2.0, "fighting" to 0.5, "ground" to 0.5, "flying" to 2.0, "bug" to 2.0, "steel" to 0.5),
        "ghost" to mapOf("normal" to 0.0, "psychic" to 2.0, "ghost" to 2.0, "dark" to 0.5),
        "dragon" to mapOf("dragon" to 2.0, "steel" to 0.5, "fairy" to 0.0),
        "dark" to mapOf("fighting" to 0.5, "psychic" to 2.0, "ghost" to 2.0, "dark" to 0.5, "fairy" to 0.5),
        "steel" to mapOf("fire" to 0.5, "water" to 0.5, "electric" to 0.5, "ice" to 2.0, "rock" to 2.0, "steel" to 0.5, "fairy" to 2.0),
        "fairy" to mapOf("fire" to 0.5, "fighting" to 2.0, "poison" to 0.5, "dragon" to 2.0, "dark" to 2.0, "steel" to 0.5)
    )

    fun typeEffectiveness(attackType: String, defenderTypes: List<String>): Double {
        val atk = attackType.lowercase()
        val row = typeChart[atk] ?: return 1.0
        var mult = 1.0
        for (def in defenderTypes) {
            mult *= row[def.lowercase()] ?: 1.0
        }
        return mult
    }

    val pokemonGenRanges: Map<String, IntRange> = mapOf(
        "gen1" to 1..151,
        "gen2" to 152..251,
        "gen3" to 252..386,
        "gen4" to 387..493,
        "gen5" to 494..649,
        "gen6" to 650..721,
        "gen7" to 722..809,
        "gen8" to 810..905,
        "gen9" to 906..1025,
        "all" to 1..1025
    )

    // Curated notable Pokémon IDs for Higher-or-Lower BST mode (well-known across generations)
    val iconicPokemonIds: List<Int> = listOf(
        1, 4, 6, 7, 9, 25, 26, 39, 52, 54, 59, 65, 68, 79, 94, 129, 130, 131, 132, 133, 143, 149, 150, 151,
        152, 155, 158, 175, 196, 197, 212, 248, 249, 250, 252, 255, 258, 282, 302, 330, 359, 373, 376,
        382, 383, 384, 392, 395, 445, 448, 470, 471, 483, 484, 487, 493, 571, 609, 635, 637, 658, 700,
        724, 727, 778, 815, 823, 887, 908, 937, 959, 1000, 1007, 1008
    )

    // Curated Wikipedia race start/target articles (interesting, well-connected, non-obscure)
    val wikiRaceTopics: List<String> = listOf(
        "Pizza", "Video game", "Black hole", "Coffee", "Ancient Egypt", "Guitar", "Minecraft",
        "Moon", "Penguin", "Chess", "Samurai", "Chocolate", "Internet", "Dinosaur", "Volcano",
        "Jazz", "Viking", "Robot", "Sushi", "Albert Einstein", "Antarctica", "Origami",
        "Shakespeare", "Solar System", "Cat", "Coffeehouse", "Olympics", "Laser", "Pirate",
        "Bananas", "Submarine", "Anime", "Quantum mechanics", "Board game", "Leonardo da Vinci",
        "Mount Everest", "Ramen", "Tornado", "Electric guitar", "Roman Empire", "Octopus",
        "SpaceX", "Cinema", "Tea", "Bread", "Coral reef", "Kangaroo", "Espresso", "Mars"
    )
}
