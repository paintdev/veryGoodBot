package gb.paintdev.funcommands.core

import java.net.URI
import java.text.NumberFormat
import java.util.Locale

internal object FunTextUtils {
    private val HTML_TAG_REGEX = Regex("<[^>]+>")
    private val LINE_BREAK_TAG_REGEX = Regex("(?i)<br\\s*/?>|</p>|</div>")
    private val MULTI_NEWLINE_REGEX = Regex("\\n{3,}")
    private val MULTI_SPACE_REGEX = Regex("[ \\t]{2,}")
    private val ENTITY_REGEX = Regex("&(?:#(x?[0-9a-fA-F]+)|([a-zA-Z]+));")

    private val NAMED_ENTITIES = mapOf(
        "&quot;" to "\"",
        "&apos;" to "'",
        "&amp;" to "&",
        "&lt;" to "<",
        "&gt;" to ">",
        "&nbsp;" to " ",
        "&mdash;" to "—",
        "&ndash;" to "–",
        "&hellip;" to "…",
        "&rsquo;" to "’",
        "&lsquo;" to "‘",
        "&rdquo;" to "”",
        "&ldquo;" to "“",
        "&eacute;" to "é",
        "&egrave;" to "è",
        "&aacute;" to "á",
        "&agrave;" to "à",
        "&iacute;" to "í",
        "&oacute;" to "ó",
        "&uacute;" to "ú",
        "&uuml;" to "ü",
        "&ouml;" to "ö",
        "&auml;" to "ä",
        "&ntilde;" to "ñ",
        "&ccedil;" to "ç",
        "&deg;" to "°",
        "&times;" to "×",
        "&divide;" to "÷",
        "&bull;" to "•",
        "&copy;" to "©",
        "&reg;" to "®",
        "&trade;" to "™",
        "&pi;" to "π",
        "&shy;" to ""
    )

    fun decodeHtmlEntities(input: String): String {
        if (!input.contains('&')) return input
        return ENTITY_REGEX.replace(input) { match ->
            val numeric = match.groupValues[1]
            if (numeric.isNotEmpty()) {
                val codePoint = if (numeric.startsWith("x", ignoreCase = true)) {
                    numeric.substring(1).toIntOrNull(16)
                } else {
                    numeric.toIntOrNull(10)
                }
                if (codePoint != null && codePoint > 0 && Character.isValidCodePoint(codePoint) &&
                    codePoint !in 0xD800..0xDFFF
                ) {
                    String(Character.toChars(codePoint))
                } else {
                    match.value
                }
            } else {
                NAMED_ENTITIES[match.value] ?: match.value
            }
        }
    }

    fun stripHtml(input: String): String {
        if (input.isBlank()) return ""
        val withBreaks = LINE_BREAK_TAG_REGEX.replace(input, "\n")
        val noTags = HTML_TAG_REGEX.replace(withBreaks, "")
        val decoded = decodeHtmlEntities(noTags)
        return MULTI_NEWLINE_REGEX.replace(decoded, "\n\n")
            .lines()
            .joinToString("\n") { MULTI_SPACE_REGEX.replace(it.trim(), " ") }
            .trim()
    }

    fun truncate(text: String, maxLength: Int, ellipsis: String = "…"): String {
        if (maxLength <= 0) return ""
        if (text.length <= maxLength) return text
        if (maxLength <= ellipsis.length) {
            var end = maxLength
            if (end > 0 && Character.isHighSurrogate(text[end - 1])) {
                end--
            }
            return text.substring(0, end)
        }
        var end = maxLength - ellipsis.length
        if (end > 0 && Character.isHighSurrogate(text[end - 1])) {
            end--
        }
        return text.substring(0, end).trimEnd() + ellipsis
    }

    fun sanitizeHttpUrl(url: String?, maxLength: Int = 2048): String? {
        val raw = url?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val encoded = raw.replace(" ", "%20")
        if (encoded.length > maxLength) return null
        return try {
            val uri = URI.create(encoded)
            val scheme = uri.scheme?.lowercase(Locale.ENGLISH)
            if ((scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()) encoded else null
        } catch (_: IllegalArgumentException) {
            null
        }
    }

    fun escapeMarkdownLinkLabel(text: String): String =
        text.replace("\\", "\\\\").replace("[", "\\[").replace("]", "\\]")

    fun sanitizeMentions(text: String): String =
        text.replace("@everyone", "@\u200Beveryone")
            .replace("@here", "@\u200Bhere")

    fun progressBar(value: Double, max: Double, segments: Int = 12): String {
        val safeSegments = segments.coerceAtLeast(1)
        val ratio = if (max <= 0.0) 0.0 else (value / max).coerceIn(0.0, 1.0)
        val filled = kotlin.math.round(ratio * safeSegments).toInt().coerceIn(0, safeSegments)
        return "█".repeat(filled) + "░".repeat(safeSegments - filled)
    }

    fun formatNumber(value: Long): String =
        NumberFormat.getIntegerInstance(Locale.US).format(value)

    fun formatCompact(value: Long): String {
        val absValue = if (value == Long.MIN_VALUE) Long.MAX_VALUE else kotlin.math.abs(value)
        val sign = if (value < 0) "-" else ""
        return when {
            absValue >= 1_000_000_000L -> String.format(Locale.US, "%s%.2fB", sign, absValue / 1_000_000_000.0)
            absValue >= 1_000_000L -> String.format(Locale.US, "%s%.2fM", sign, absValue / 1_000_000.0)
            absValue >= 10_000L -> String.format(Locale.US, "%s%.1fK", sign, absValue / 1_000.0)
            else -> formatNumber(value)
        }
    }

    fun formatDurationSeconds(totalSeconds: Int): String {
        val clamped = totalSeconds.coerceAtLeast(0)
        val hours = clamped / 3600
        val minutes = (clamped % 3600) / 60
        val seconds = clamped % 60
        return if (hours > 0) {
            String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
        } else {
            String.format(Locale.US, "%d:%02d", minutes, seconds)
        }
    }

    fun titleCase(text: String): String =
        text.split('-', '_', ' ')
            .filter { it.isNotBlank() }
            .joinToString(" ") { part ->
                part.lowercase(Locale.ENGLISH).replaceFirstChar { it.titlecase(Locale.ENGLISH) }
            }

    fun escapeJsonString(text: String): String = buildString(text.length + 16) {
        for (ch in text) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (ch.code < 0x20) {
                    append(String.format(Locale.US, "\\u%04x", ch.code))
                } else {
                    append(ch)
                }
            }
        }
    }
}
