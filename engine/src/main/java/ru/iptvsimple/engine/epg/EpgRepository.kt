package ru.iptvsimple.engine.epg

import android.util.Xml
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.OkHttpClient
import okhttp3.Request
import org.xmlpull.v1.XmlPullParser
import ru.iptvsimple.engine.net.DefaultUserAgent
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import java.util.zip.GZIPInputStream
import javax.inject.Inject
import javax.inject.Singleton

data class EpgNowNext(val now: String?, val next: String?)

@Singleton
class EpgRepository @Inject constructor(
    private val client: OkHttpClient,
    @param:DefaultUserAgent private val userAgent: String,
) {
    private data class Cached(val expiresAt: Long, val programmes: Map<String, List<Programme>>)
    private data class Programme(val start: Long, val stop: Long, val title: String)
    private val lock = Mutex()
    private val cache = HashMap<String, Cached>()

    suspend fun nowNext(url: String?, channelId: String?): EpgNowNext {
        if (url.isNullOrBlank() || channelId.isNullOrBlank()) return EpgNowNext(null, null)
        val programmes = lock.withLock {
            val now = System.currentTimeMillis()
            val cached = cache[url]
            if (cached != null && cached.expiresAt > now) cached.programmes
            else {
                val loaded = download(url)
                cache[url] = Cached(now + CACHE_MILLIS, loaded)
                loaded
            }
        }
        val list = programmes[channelId].orEmpty().sortedBy { it.start }
        val now = System.currentTimeMillis()
        val current = list.firstOrNull { it.start <= now && it.stop > now }
        val next = list.firstOrNull { it.start >= (current?.stop ?: now) }
        return EpgNowNext(current?.title, next?.title)
    }

    private fun download(url: String): Map<String, List<Programme>> {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("EPG HTTP ${response.code}")
            val body = response.body ?: throw IOException("Empty EPG")
            val bytes = body.bytes()
            val compressed = url.substringBefore('?').endsWith(".gz", true) ||
                (bytes.size >= 2 && bytes[0] == 0x1f.toByte() && bytes[1] == 0x8b.toByte())
            val xml = if (compressed) {
                GZIPInputStream(BufferedInputStream(ByteArrayInputStream(bytes))).use { it.readBytes() }
            } else bytes
            return parse(xml)
        }
    }

    private fun parse(xml: ByteArray): Map<String, List<Programme>> {
        val parser = Xml.newPullParser()
        parser.setInput(ByteArrayInputStream(xml), "UTF-8")
        val result = HashMap<String, MutableList<Programme>>()
        var channel: String? = null
        var start = 0L
        var stop = 0L
        var title: String? = null
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "programme" -> {
                        channel = parser.getAttributeValue(null, "channel")
                        start = parseDate(parser.getAttributeValue(null, "start"))
                        stop = parseDate(parser.getAttributeValue(null, "stop"))
                        title = null
                    }
                    "title" -> if (channel != null) title = parser.nextText().trim()
                }
                XmlPullParser.END_TAG -> if (parser.name == "programme") {
                    val id = channel
                    val name = title
                    if (!id.isNullOrBlank() && !name.isNullOrBlank() && stop > start) {
                        result.getOrPut(id) { ArrayList() }.add(Programme(start, stop, name))
                    }
                    channel = null
                }
            }
            event = parser.next()
        }
        return result
    }

    private fun parseDate(value: String?): Long {
        if (value.isNullOrBlank()) return 0L
        for (pattern in listOf("yyyyMMddHHmmss Z", "yyyyMMddHHmmss")) {
            try {
                val format = SimpleDateFormat(pattern, Locale.US)
                if (pattern.endsWith(" Z")) format.timeZone = TimeZone.getTimeZone("UTC")
                return format.parse(value.trim())?.time ?: 0L
            } catch (_: Exception) { }
        }
        return 0L
    }

    companion object { private const val CACHE_MILLIS = 30 * 60 * 1000L }
}
