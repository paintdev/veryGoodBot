package gb.paintdev.funcommands.core

import java.lang.ref.WeakReference
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit

internal class FunSessionStore<T : Any>(
    ttlMillis: Long = TimeUnit.MINUTES.toMillis(25),
    private val maxEntries: Int = 512
) {
    private val ttlNanos: Long = TimeUnit.MILLISECONDS.toNanos(ttlMillis.coerceAtLeast(1L))
    private data class Entry<T>(val value: T, @Volatile var lastTouchedNanos: Long)

    private val entries = ConcurrentHashMap<String, Entry<T>>()

    init {
        val weakSelf = WeakReference(this)
        lateinit var future: ScheduledFuture<*>
        future = CLEANUP_SCHEDULER.scheduleAtFixedRate({
            val store = weakSelf.get()
            if (store == null) {
                future.cancel(false)
            } else {
                runCatching { store.evictExpired() }
            }
        }, 5L, 5L, TimeUnit.MINUTES)
    }

    fun create(value: T): String {
        evictIfOversized()
        val id = generateId()
        entries[id] = Entry(value, System.nanoTime())
        return id
    }

    fun put(id: String, value: T): String {
        evictIfOversized()
        entries[id] = Entry(value, System.nanoTime())
        return id
    }

    fun get(id: String): T? {
        val entry = entries[id] ?: return null
        val now = System.nanoTime()
        if (now - entry.lastTouchedNanos > ttlNanos) {
            entries.remove(id, entry)
            return null
        }
        entry.lastTouchedNanos = now
        return entry.value
    }

    fun remove(id: String): T? = entries.remove(id)?.value

    fun size(): Int = entries.size

    fun evictExpired() {
        val now = System.nanoTime()
        entries.entries.removeIf { now - it.value.lastTouchedNanos > ttlNanos }
    }

    private fun evictIfOversized() {
        if (entries.size < maxEntries) return
        evictExpired()
        if (entries.size >= maxEntries) {
            val now = System.nanoTime()
            val snapshot = entries.entries.map { it.key to (now - it.value.lastTouchedNanos) }
            val toRemove = (snapshot.size - (maxEntries * 3 / 4)).coerceAtLeast(1)
            snapshot.sortedByDescending { it.second }
                .take(toRemove)
                .forEach { (key, _) -> entries.remove(key) }
        }
    }

    private companion object {
        private val RANDOM = SecureRandom()
        private const val ALPHABET = "0123456789abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ"
        private val CLEANUP_SCHEDULER = Executors.newSingleThreadScheduledExecutor { r ->
            Thread(r, "fun-session-cleanup").apply { isDaemon = true }
        }

        fun generateId(): String {
            val chars = CharArray(10)
            for (i in chars.indices) {
                chars[i] = ALPHABET[RANDOM.nextInt(ALPHABET.length)]
            }
            return String(chars)
        }
    }
}
