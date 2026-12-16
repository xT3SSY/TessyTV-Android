package com.tessytv.android.data

import android.content.Context
import android.net.Uri
import android.util.Xml
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.io.FileInputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap

/** Un programma della guida EPG (orari in millisecondi). */
data class EpgProgramme(val start: Long, val stop: Long, val title: String)

/** Indice immutabile costruito dal file XMLTV. */
private class EpgIndex(
    val programmes: Map<String, List<EpgProgramme>> = emptyMap(), // id canale -> programmi ordinati
    val byName: Map<String, String> = emptyMap()                   // nome normalizzato -> id canale
) {
    val isEmpty get() = programmes.isEmpty()
}

/**
 * EPG "in onda ora" per i canali Live.
 * - Ricava l'URL XMLTV dalla lista M3U salvata (endpoint Xtream `xmltv.php`).
 * - Scarica la guida in background, la salva nella memoria dell'app e la riscarica ogni 6 ore.
 */
object EpgService {
    private const val PREFS = "tessytv_prefs"
    private const val LAST_SYNC_KEY = "epg_last_sync"
    private const val REFRESH_MS = 6 * 3600 * 1000L

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var index = EpgIndex()
    private val resolveCache = ConcurrentHashMap<String, String>()
    @Volatile private var syncing = false
    private var started = false

    /** Cambia ogni minuto e dopo ogni aggiornamento: serve a ridisegnare la voce "in onda". */
    private val _tick = MutableStateFlow(0L)
    val tick: StateFlow<Long> = _tick

    fun start(context: Context) {
        if (started) return
        started = true
        val app = context.applicationContext
        scope.launch {
            loadCached(app)
            delay(2500)
            while (isActive) {
                syncIfNeeded(app)
                _tick.value = System.currentTimeMillis()
                delay(60_000)
            }
        }
    }

    /** Forza il riscaricamento (es. dopo aver importato una nuova lista). */
    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch { syncIfNeeded(app, force = true) }
    }

    // ---- Interrogazione ----

    fun nowNext(channelTitle: String, now: Long = System.currentTimeMillis()): Pair<EpgProgramme?, EpgProgramme?> {
        val idx = index
        if (idx.isEmpty) return null to null
        val cid = resolve(idx, channelTitle) ?: return null to null
        val list = idx.programmes[cid] ?: return null to null
        // ricerca binaria: ultimo programma con start <= now
        var lo = 0
        var hi = list.size
        while (lo < hi) {
            val mid = (lo + hi) ushr 1
            if (list[mid].start <= now) lo = mid + 1 else hi = mid
        }
        val i = lo - 1
        val current = if (i >= 0 && list[i].start <= now && now < list[i].stop) list[i] else null
        val next = if (i + 1 < list.size) list[i + 1] else null
        return current to next
    }

    fun nowPlaying(channelTitle: String): EpgProgramme? = nowNext(channelTitle).first

    private fun resolve(idx: EpgIndex, title: String): String? {
        resolveCache[title]?.let { return it.ifEmpty { null } }
        val cid = idx.byName[normalizeName(title)]
        resolveCache[title] = cid ?: ""
        return cid
    }

    // ---- Sincronizzazione ----

    private fun cacheFile(context: Context) = File(context.filesDir, "tessytv_epg.xml")

    private fun loadCached(context: Context) {
        val f = cacheFile(context)
        if (!f.exists() || !index.isEmpty) return
        runCatching { FileInputStream(f).use { parse(it) } }.getOrNull()?.let { if (!it.isEmpty) apply(it) }
    }

    private fun syncIfNeeded(context: Context, force: Boolean = false) {
        if (syncing) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val last = prefs.getLong(LAST_SYNC_KEY, 0L)
        val stale = System.currentTimeMillis() - last > REFRESH_MS
        if (!force && !stale && !index.isEmpty) return
        val url = epgUrl(prefs.getString("m3u_url", "") ?: "") ?: return

        syncing = true
        try {
            val conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000
                readTimeout = 120_000
                setRequestProperty("User-Agent", "IPTVSmartersPro")
            }
            if (conn.responseCode !in 200..299) return
            val tmp = File(context.filesDir, "tessytv_epg.xml.part")
            conn.inputStream.use { input -> tmp.outputStream().use { input.copyTo(it, 65536) } }
            conn.disconnect()
            val parsed = FileInputStream(tmp).use { parse(it) }
            if (!parsed.isEmpty) {
                tmp.renameTo(cacheFile(context).also { it.delete() })
                prefs.edit().putLong(LAST_SYNC_KEY, System.currentTimeMillis()).apply()
                apply(parsed)
            } else {
                tmp.delete()
            }
        } catch (e: Exception) {
            android.util.Log.w("TessyEPG", "Aggiornamento guida non riuscito: ${e.message}")
        } finally {
            syncing = false
        }
    }

    private fun apply(newIndex: EpgIndex) {
        index = newIndex
        resolveCache.clear()
        _tick.value = System.currentTimeMillis()
    }

    /** URL XMLTV derivato dalla lista M3U salvata (formato Xtream `get.php?username=..&password=..`). */
    fun epgUrl(saved: String): String? {
        val uri = runCatching { Uri.parse(saved.trim()) }.getOrNull() ?: return null
        val path = uri.path ?: return null
        if (!path.lowercase().endsWith("get.php")) return null
        val user = uri.getQueryParameter("username")?.takeIf { it.isNotEmpty() } ?: return null
        val pass = uri.getQueryParameter("password") ?: ""
        return uri.buildUpon()
            .path(path.dropLast("get.php".length) + "xmltv.php")
            .clearQuery()
            .appendQueryParameter("username", user)
            .appendQueryParameter("password", pass)
            .build()
            .toString()
    }

    // ---- Normalizzazione nomi ----

    private val prefixRegex = Regex("""^[a-z]{2}\s*[:|\-]\s*""")
    private val qualityRegex = Regex("""\b(fhd|uhd|hd|sd|4k|hevc|h265|1080p?|720p?|backup|bk)\b""")
    private val nonAlnumRegex = Regex("[^a-z0-9]+")
    private val idSuffixRegex = Regex("""\.[A-Za-z]{2,3}$""")

    fun normalizeName(name: String): String {
        var s = name.lowercase().trim()
        s = prefixRegex.replace(s, "")
        s = qualityRegex.replace(s, " ")
        return nonAlnumRegex.replace(s, "")
    }

    private fun normalizeId(cid: String): String = normalizeName(idSuffixRegex.replace(cid.trim(), ""))

    // ---- Parsing XMLTV (in streaming) ----

    private fun parseTime(s: String?): Long? {
        if (s.isNullOrBlank()) return null
        val t = s.trim()
        if (t.length < 14) return null
        return runCatching {
            val y = t.substring(0, 4).toInt()
            val mo = t.substring(4, 6).toInt()
            val d = t.substring(6, 8).toInt()
            val h = t.substring(8, 10).toInt()
            val mi = t.substring(10, 12).toInt()
            val se = t.substring(12, 14).toInt()
            val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
            cal.clear()
            cal.set(y, mo - 1, d, h, mi, se)
            var ms = cal.timeInMillis
            val tz = t.substring(14).trim()
            if (tz.length >= 5 && (tz[0] == '+' || tz[0] == '-')) {
                val off = tz.substring(1, 3).toInt() * 60 + tz.substring(3, 5).toInt()
                ms -= (if (tz[0] == '+') 1 else -1) * off * 60_000L
            }
            ms
        }.getOrNull()
    }

    private fun parse(input: java.io.InputStream): EpgIndex {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        val now = System.currentTimeMillis()
        val windowStart = now - 3600_000L
        val windowEnd = now + 36 * 3600_000L
        val progs = HashMap<String, MutableList<EpgProgramme>>()
        val channelNames = ArrayList<Pair<String, String>>()

        var curChannelId: String? = null
        var curProgChannel: String? = null
        var curStart = 0L
        var curStop = 0L
        var inProgTitle = false
        var inDisplayName = false
        val text = StringBuilder()

        var ev = parser.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            when (ev) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "channel" -> curChannelId = parser.getAttributeValue(null, "id")
                    "display-name" -> if (curChannelId != null) { inDisplayName = true; text.setLength(0) }
                    "programme" -> {
                        val st = parseTime(parser.getAttributeValue(null, "start"))
                        val sp = parseTime(parser.getAttributeValue(null, "stop"))
                        val ch = parser.getAttributeValue(null, "channel")
                        if (st != null && sp != null && ch != null && sp > windowStart && st < windowEnd) {
                            curProgChannel = ch; curStart = st; curStop = sp
                        } else {
                            curProgChannel = null
                        }
                    }
                    "title" -> if (curProgChannel != null) { inProgTitle = true; text.setLength(0) }
                }
                XmlPullParser.TEXT -> if (inProgTitle || inDisplayName) text.append(parser.text)
                XmlPullParser.END_TAG -> when (parser.name) {
                    "display-name" -> if (inDisplayName) {
                        inDisplayName = false
                        val id = curChannelId
                        val name = text.toString().trim()
                        if (id != null && name.isNotEmpty()) channelNames.add(id to name)
                    }
                    "channel" -> curChannelId = null
                    "title" -> if (inProgTitle) {
                        inProgTitle = false
                        val ch = curProgChannel
                        val title = text.toString().trim()
                        if (ch != null && title.isNotEmpty()) {
                            progs.getOrPut(ch) { ArrayList() }.add(EpgProgramme(curStart, curStop, title))
                            curProgChannel = null // solo il primo titolo
                        }
                    }
                    "programme" -> curProgChannel = null
                }
            }
            ev = parser.next()
        }

        val programmes = HashMap<String, List<EpgProgramme>>(progs.size)
        for ((cid, list) in progs) programmes[cid] = list.sortedBy { it.start }
        val byName = HashMap<String, String>()
        for (cid in programmes.keys) {
            val n = normalizeId(cid)
            if (n.isNotEmpty()) byName.putIfAbsent(n, cid)
        }
        for ((cid, name) in channelNames) {
            if (!programmes.containsKey(cid)) continue
            val n = normalizeName(name)
            if (n.isNotEmpty()) byName.putIfAbsent(n, cid)
        }
        return EpgIndex(programmes, byName)
    }
}
