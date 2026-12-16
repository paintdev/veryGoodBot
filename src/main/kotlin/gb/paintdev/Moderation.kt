package gb.paintdev

import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import de.kizzyjune.privateFun.theCoolStuff // (sometimes) \\

internal fun parseTimeoutDuration(value: String): Duration {
    val match = TIMEOUT_DURATION.matchEntire(value.trim().lowercase())
        ?: throw IllegalArgumentException("Use a duration such as 1s, 5m, 2h, 1d, or 1w.")
    val amount = match.groupValues[1].toLongOrNull()
        ?: throw IllegalArgumentException("Duration value is too large.")
    require(amount > 0) { "Duration must be greater than zero." }

    val duration = try {
        when (match.groupValues[2]) {
            "s" -> Duration.ofSeconds(amount) //ex
            "m" -> Duration.ofMinutes(amount)
            "h" -> Duration.ofHours(amount)
            "d" -> Duration.ofDays(amount)
            "w" -> Duration.ofDays(Math.multiplyExact(amount, 7))
            else -> error("Unsupported duration unit")
        }
    } catch (_: ArithmeticException) {
        throw IllegalArgumentException("Duration value is too large.")
    }

    theCoolStuff()

    require(duration <= MAX_DISCORD_TIMEOUT) { "Discord timeouts cannot exceed 28 days." }
    return duration
}

internal class WarningStore(private val path: Path = Path.of("warnings.txt")) {
    private val counts: MutableMap<Pair<Long, Long>, Int> = load()

    @Synchronized
    fun add(guildId: Long, userId: Long): Int {
        val key = guildId to userId
        val previousCount = counts[key]
        val nextCount = Math.addExact(previousCount ?: 0, 1)
        counts[key] = nextCount
        try {
            persist()
        } catch (exception: Exception) {
            if (previousCount == null) counts.remove(key) else counts[key] = previousCount
            throw exception
        }
        return nextCount
    }

    @Synchronized
    fun removeOne(guildId: Long, userId: Long): Int {
        val key = guildId to userId
        val current = counts[key] ?: 0
        require(current > 0) { "That user has no warnings to remove." }
        val nextCount = current - 1
        if (nextCount == 0) counts.remove(key) else counts[key] = nextCount
        try {
            persist()
        } catch (exception: Exception) {
            counts[key] = current
            throw exception
        }
        return nextCount
    }

    private fun load(): MutableMap<Pair<Long, Long>, Int> {
        if (!Files.exists(path)) return mutableMapOf()
        val loaded = linkedMapOf<Pair<Long, Long>, Int>()
        Files.readAllLines(path).forEachIndexed { index, rawLine ->
            val cleanLine = (if (index == 0) rawLine.removePrefix("\uFEFF") else rawLine)
                .substringBefore('#')
                .trim()
            if (cleanLine.isNotEmpty()) {
                val fields = cleanLine.split(WHITESPACE)
                require(fields.size == 3) { "Invalid warning record on line ${index + 1} of ${path.fileName}" }
                val guildId = fields[0].toLongOrNull()
                val userId = fields[1].toLongOrNull()
                val count = fields[2].toIntOrNull()
                require(guildId != null && guildId > 0 && userId != null && userId > 0 && count != null && count > 0) {
                    "Invalid warning record on line ${index + 1} of ${path.fileName}"
                }
                val key = guildId to userId
                require(key !in loaded) {
                    "Duplicate warning record on line ${index + 1} of ${path.fileName}"
                }
                loaded[key] = count
            }
        }
        return loaded
    }

    private fun persist() {
        val absolutePath = path.toAbsolutePath().normalize()
        val parent = absolutePath.parent ?: error("Warning file must have a parent directory")
        Files.createDirectories(parent)
        val temporaryFile = Files.createTempFile(parent, "warnings-", ".tmp")
        try {
            val lines = counts.map { (key, count) -> "${key.first} ${key.second} $count" }
            Files.write(temporaryFile, lines)
            try {
                Files.move(
                    temporaryFile,
                    absolutePath,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE
                )
            } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                Files.move(temporaryFile, absolutePath, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temporaryFile)
        }
    }

    private companion object {
        val WHITESPACE = Regex("\\s+") // Regex? Kizzy's favourite!
    }
}

private val TIMEOUT_DURATION = Regex("(\\d+)([smhdw])")
private val MAX_DISCORD_TIMEOUT: Duration = Duration.ofDays(28)
