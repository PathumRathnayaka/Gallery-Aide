package com.example.offlinegallery.ui.video

internal data class SubtitleCue(val startMs: Long, val endMs: Long, val text: String)

/** Reads the timestamp and text blocks shared by SubRip and WebVTT. */
internal object SubtitleParser {
    private val timing = Regex(
        """^\s*((?:\d{1,3}:)?\d{2}:\d{2}[,.]\d{3})\s*-->\s*((?:\d{1,3}:)?\d{2}:\d{2}[,.]\d{3})(?:\s+.*)?$"""
    )
    private val tags = Regex("<[^>]*>")

    fun parse(content: String): List<SubtitleCue> {
        val lines = content.removePrefix("\uFEFF").replace("\r\n", "\n").replace('\r', '\n').lines()
        val cues = mutableListOf<SubtitleCue>()
        var i = 0
        while (i < lines.size) {
            val match = timing.matchEntire(lines[i])
            i++
            if (match == null) continue
            val start = millis(match.groupValues[1]) ?: continue
            val end = millis(match.groupValues[2]) ?: continue
            val body = mutableListOf<String>()
            while (i < lines.size && lines[i].isNotBlank()) {
                body.add(lines[i].replace(tags, "").trim())
                i++
            }
            val text = body.joinToString("\n").trim()
            if (end > start && text.isNotEmpty()) cues.add(SubtitleCue(start, end, text))
        }
        return cues.sortedBy { it.startMs }
    }

    private fun millis(timestamp: String): Long? {
        val parts = timestamp.replace(',', '.').split(':')
        val seconds = parts.last().split('.')
        val hours = if (parts.size == 3) parts[0].toLongOrNull() ?: return null else 0L
        val minutes = parts[parts.size - 2].toLongOrNull() ?: return null
        val secs = seconds[0].toLongOrNull() ?: return null
        val fraction = seconds[1].toLongOrNull() ?: return null
        if (minutes >= 60 || secs >= 60) return null
        return ((hours * 60 + minutes) * 60 + secs) * 1000 + fraction
    }

    fun at(cues: List<SubtitleCue>, timeMs: Long): String? {
        var low = 0
        var high = cues.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= timeMs) low = mid + 1 else high = mid
        }
        return cues.getOrNull(low - 1)?.takeIf { timeMs < it.endMs }?.text
    }
}
