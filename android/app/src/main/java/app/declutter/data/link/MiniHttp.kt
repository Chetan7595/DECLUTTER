package app.declutter.data.link

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.URLDecoder

/** One HTTP request; the PC link only needs GET and small JSON POSTs. */
class HttpRequest(
    val method: String,
    val path: String,
    val query: Map<String, String>,
    val headers: Map<String, String>,
    val body: ByteArray,
) {
    fun header(name: String): String? = headers[name.lowercase()]
}

sealed class HttpResponse(val status: Int) {
    class Bytes(status: Int, val type: String, val body: ByteArray) : HttpResponse(status)
    class Stream(val type: String, val length: Long, val open: () -> InputStream, val onSent: (Long) -> Unit = {}) : HttpResponse(200)

    companion object {
        fun json(text: String, status: Int = 200) = Bytes(status, "application/json; charset=utf-8", text.toByteArray())
        fun error(status: Int, message: String) = json("{\"error\":${JsonText.quote(message)}}", status)
    }
}

/** Reads one request and writes one response; every connection closes after it. */
object MiniHttp {
    private const val MAX_LINE = 8 * 1024
    private const val MAX_HEADERS = 64
    const val MAX_BODY = 64 * 1024

    class BadRequest(message: String) : Exception(message)

    fun read(input: InputStream): HttpRequest {
        val ins = BufferedInputStream(input)
        val requestLine = readLine(ins) ?: throw BadRequest("No request")
        val parts = requestLine.split(' ')
        if (parts.size != 3 || !parts[2].startsWith("HTTP/1.")) throw BadRequest("Bad request line")
        val headers = HashMap<String, String>()
        while (true) {
            val line = readLine(ins) ?: throw BadRequest("Headers cut short")
            if (line.isEmpty()) break
            if (headers.size >= MAX_HEADERS) throw BadRequest("Too many headers")
            val colon = line.indexOf(':')
            if (colon <= 0) throw BadRequest("Bad header")
            headers[line.substring(0, colon).trim().lowercase()] = line.substring(colon + 1).trim()
        }
        val length = headers["content-length"]?.toIntOrNull() ?: 0
        if (length < 0 || length > MAX_BODY) throw BadRequest("Body too large")
        val body = ByteArray(length)
        var read = 0
        while (read < length) {
            val n = ins.read(body, read, length - read)
            if (n < 0) throw BadRequest("Body cut short")
            read += n
        }
        val target = parts[1]
        val q = target.indexOf('?')
        val path = if (q < 0) target else target.substring(0, q)
        val query = if (q < 0) emptyMap() else target.substring(q + 1).split('&').filter { it.isNotEmpty() }.associate {
            val eq = it.indexOf('=')
            val k = if (eq < 0) it else it.substring(0, eq)
            val v = if (eq < 0) "" else it.substring(eq + 1)
            URLDecoder.decode(k, "UTF-8") to URLDecoder.decode(v, "UTF-8")
        }
        return HttpRequest(parts[0], path, query, headers, body)
    }

    fun write(out: OutputStream, response: HttpResponse) {
        val (type, length) = when (response) {
            is HttpResponse.Bytes -> response.type to response.body.size.toLong()
            is HttpResponse.Stream -> response.type to response.length
        }
        val head = "HTTP/1.1 ${response.status} ${reason(response.status)}\r\n" +
            "Content-Type: $type\r\nContent-Length: $length\r\nConnection: close\r\nCache-Control: no-store\r\n\r\n"
        out.write(head.toByteArray(Charsets.ISO_8859_1))
        when (response) {
            is HttpResponse.Bytes -> out.write(response.body)
            is HttpResponse.Stream -> response.open().use { src ->
                val buf = ByteArray(256 * 1024)
                var sent = 0L
                while (sent < length) {
                    val n = src.read(buf, 0, minOf(buf.size.toLong(), length - sent).toInt())
                    if (n < 0) break
                    out.write(buf, 0, n)
                    sent += n
                    response.onSent(n.toLong())
                }
            }
        }
        out.flush()
    }

    private fun readLine(ins: InputStream): String? {
        val buf = ByteArrayOutputStream()
        while (true) {
            val b = ins.read()
            if (b < 0) return if (buf.size() == 0) null else throw BadRequest("Line cut short")
            if (b == '\n'.code) break
            if (buf.size() >= MAX_LINE) throw BadRequest("Line too long")
            buf.write(b)
        }
        return buf.toString(Charsets.ISO_8859_1.name()).removeSuffix("\r")
    }

    private fun reason(status: Int) = when (status) {
        200 -> "OK"
        400 -> "Bad Request"
        401 -> "Unauthorized"
        403 -> "Forbidden"
        404 -> "Not Found"
        409 -> "Conflict"
        429 -> "Too Many Requests"
        else -> "Error"
    }
}

/** Tiny JSON string escaping, enough for names and paths. */
object JsonText {
    fun quote(s: String): String = buildString {
        append('"')
        for (c in s) when {
            c == '"' -> append("\\\"")
            c == '\\' -> append("\\\\")
            c == '\n' -> append("\\n")
            c == '\r' -> append("\\r")
            c == '\t' -> append("\\t")
            c < ' ' -> append("\\u%04x".format(c.code))
            else -> append(c)
        }
        append('"')
    }
}
