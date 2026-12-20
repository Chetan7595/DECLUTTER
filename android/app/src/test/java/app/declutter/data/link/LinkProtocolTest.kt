package app.declutter.data.link

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class LinkProtocolTest {

    /** The Windows app has the same cases: both sides must agree on the code. */
    @Test
    fun `pairing code matches the PC's`() {
        assertEquals("000G4-0R40M", PairingCode.of(ByteArray(32) { it.toByte() }))
        assertEquals("ZZZZZ-ZZZZZ", PairingCode.of(ByteArray(32) { 0xff.toByte() }))
        val fp = ByteArray(32).also { "6c5ee0c3e1fc1359".chunked(2).forEachIndexed { i, h -> it[i] = h.toInt(16).toByte() } }
        assertEquals("DHFE1-GZ1ZG", PairingCode.of(fp))
    }

    @Test
    fun `reads a request with query and body`() {
        val raw = "POST /trash?id=v12&x=a%20b HTTP/1.1\r\nHost: phone\r\nContent-Length: 5\r\nAuthorization: Bearer abc\r\n\r\nhello"
        val r = MiniHttp.read(ByteArrayInputStream(raw.toByteArray()))
        assertEquals("POST", r.method)
        assertEquals("/trash", r.path)
        assertEquals(mapOf("id" to "v12", "x" to "a b"), r.query)
        assertEquals("Bearer abc", r.header("Authorization"))
        assertArrayEquals("hello".toByteArray(), r.body)
    }

    @Test
    fun `refuses oversized or broken requests`() {
        assertThrows(MiniHttp.BadRequest::class.java) {
            MiniHttp.read(ByteArrayInputStream("POST / HTTP/1.1\r\nContent-Length: ${MiniHttp.MAX_BODY + 1}\r\n\r\n".toByteArray()))
        }
        assertThrows(MiniHttp.BadRequest::class.java) { MiniHttp.read(ByteArrayInputStream("GET /\r\n\r\n".toByteArray())) }
        assertThrows(MiniHttp.BadRequest::class.java) { MiniHttp.read(ByteArrayInputStream("GET / HTTP/1.1\r\nHost: x".toByteArray())) }
        assertThrows(MiniHttp.BadRequest::class.java) {
            MiniHttp.read(ByteArrayInputStream(("GET /" + "a".repeat(10_000) + " HTTP/1.1\r\n\r\n").toByteArray()))
        }
    }

    @Test
    fun `writes a response with its length`() {
        val out = ByteArrayOutputStream()
        MiniHttp.write(out, HttpResponse.error(401, "Not \"allowed\""))
        val text = out.toString("UTF-8")
        val body = "{\"error\":\"Not \\\"allowed\\\"\"}"
        assertTrue(text, text.startsWith("HTTP/1.1 401 Unauthorized\r\n"))
        assertTrue(text, text.contains("Content-Length: ${body.length}\r\n"))
        assertTrue(text, text.endsWith("\r\n\r\n$body"))
    }

    @Test
    fun `streams a file response in full`() {
        val data = ByteArray(700_000) { (it % 251).toByte() }
        var counted = 0L
        val out = ByteArrayOutputStream()
        MiniHttp.write(out, HttpResponse.Stream("application/octet-stream", data.size.toLong(), { ByteArrayInputStream(data) }) { counted += it })
        val bytes = out.toByteArray()
        assertArrayEquals(data, bytes.copyOfRange(bytes.size - data.size, bytes.size))
        assertEquals(data.size.toLong(), counted)
    }
}
