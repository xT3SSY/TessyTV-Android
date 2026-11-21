package com.tessytv.android.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object PlaylistImporter {
    private val groupRegex = Regex("""group-title="([^"]*)"""", RegexOption.IGNORE_CASE)
    private val logoRegex = Regex("""tvg-logo="([^"]*)"""", RegexOption.IGNORE_CASE)

    suspend fun importFromUrl(
        db: DatabaseHelper,
        playlistUrl: String,
        onProgress: (Int) -> Unit
    ): Int = withContext(Dispatchers.IO) {
        val conn = (URL(playlistUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 20000
            readTimeout = 45000
            setRequestProperty("User-Agent", "VLC/3.0.20")
        }
        if (conn.responseCode !in 200..299) {
            throw IllegalStateException("Errore HTTP ${conn.responseCode}")
        }

        db.clearChannels()

        val batch = ArrayList<StreamItem>(2500)
        var total = 0
        var curGrp = "Generale"
        var curTitle = ""
        var curLogo = ""

        BufferedReader(InputStreamReader(conn.inputStream, Charsets.UTF_8), 65536).use { reader ->
            var rawLine: String? = reader.readLine()
            while (rawLine != null) {
                val line = rawLine.trim()
                if (line.startsWith("#EXTINF:")) {
                    curGrp = groupRegex.find(line)?.groupValues?.get(1)?.trim().orEmpty().ifEmpty { "Generale" }
                    curLogo = logoRegex.find(line)?.groupValues?.get(1)?.trim().orEmpty()
                    val comma = line.lastIndexOf(',')
                    curTitle = if (comma >= 0) line.substring(comma + 1).trim() else "Canale"
                } else if (line.isNotEmpty() && !line.startsWith("#")) {
                    if (curTitle.isNotEmpty() && !StreamClassifier.isSeparator(curTitle)) {
                        val kind = StreamClassifier.classify(curTitle, curGrp, line)
                        batch.add(StreamItem(title = curTitle, grp = curGrp, url = line, kind = kind, logo = curLogo))
                        if (batch.size >= 2500) {
                            db.insertBatch(batch)
                            total += batch.size
                            batch.clear()
                            onProgress(total)
                        }
                    }
                    curTitle = ""
                    curLogo = ""
                }
                rawLine = reader.readLine()
            }
        }

        if (batch.isNotEmpty()) {
            db.insertBatch(batch)
            total += batch.size
            batch.clear()
            onProgress(total)
        }
        conn.disconnect()
        total
    }
}
