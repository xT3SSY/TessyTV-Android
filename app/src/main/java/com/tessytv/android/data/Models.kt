package com.tessytv.android.data

data class StreamItem(
    val id: Long = 0,
    val title: String,
    val grp: String,
    val url: String,
    val kind: String, // "Channels", "Movies", "Series"
    val logo: String = ""
)

object StreamClassifier {
    private val seriesGroupRegex = Regex("""^(\[SERIE\]|serie\b|series\b|sitcom\b|telenovel|k-?drama)""", RegexOption.IGNORE_CASE)
    private val episodeRegex = Regex("""(?:\bS(\d{1,2})\s*E\d{1,3}\b|\b(\d{1,2})x\d{1,3}\b|\bStagione\s*(\d{1,2})\b)""", RegexOption.IGNORE_CASE)
    private val baseStripRegex = Regex("""\s*[-–|:]?\s*(?:S\d{1,2}\s*E\d{1,3}|\d{1,2}x\d{1,3}|Stagione\s*\d{1,2}.*)$""", RegexOption.IGNORE_CASE)
    private val separatorRegex = Regex("""^(-{3,}|={3,}|\*{3,}|#{3,})""")

    fun isSeparator(title: String): Boolean = separatorRegex.containsMatchIn(title.trim())

    fun classify(title: String, grp: String, url: String): String {
        val u = url.lowercase()
        val g = grp.trim()
        val upG = g.uppercase()
        if (u.contains("/series/") || seriesGroupRegex.containsMatchIn(g) || episodeRegex.containsMatchIn(title)) {
            return "Series"
        }
        if (u.contains("/movie/") || upG.startsWith("[VOD]") || upG.startsWith("VOD ") || upG.startsWith("FILM ") ||
            u.endsWith(".mp4") || u.endsWith(".mkv") || u.endsWith(".avi") || u.endsWith(".mov")) {
            return "Movies"
        }
        return "Channels"
    }

    fun getBaseTitle(title: String): String {
        val cleaned = baseStripRegex.replace(title, "").trim()
        return cleaned.ifEmpty { title }
    }

    fun extractSeasonNumber(title: String): Int {
        val m = episodeRegex.find(title) ?: return 1
        val numStr = m.groups[1]?.value ?: m.groups[2]?.value ?: m.groups[3]?.value
        return numStr?.toIntOrNull() ?: 1
    }
}
