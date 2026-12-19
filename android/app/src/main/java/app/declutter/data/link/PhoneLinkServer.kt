package app.declutter.data.link

import android.content.Context
import android.graphics.Bitmap
import android.net.ConnectivityManager
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.provider.Settings
import app.declutter.domain.model.CleanResult
import app.declutter.domain.model.FileCategory
import app.declutter.domain.model.StorageInfo
import app.declutter.ui.components.ThumbnailCache
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.SocketException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import javax.net.ssl.SSLServerSocket

/** A PC asking to connect; the user compares [check] with what the PC shows. */
data class PairRequest(val pcName: String, val check: String)

data class LinkState(
    val running: Boolean = false,
    val addresses: List<String> = emptyList(),
    val pairingCode: String = "",
    val phoneName: String = "",
    val request: PairRequest? = null,
    val connectedTo: String? = null,
    val sentFiles: Int = 0,
    val sentBytes: Long = 0,
    val movedFiles: Int = 0,
    val freedBytes: Long = 0,
    val error: String? = null,
)

/**
 * Lets Declutter on a PC see this phone's storage and copy photos and videos
 * off it, over the local network. Runs only while the "Connect to PC" screen
 * is open. Every connection is TLS with [LinkIdentity]'s key; a PC can only
 * read anything after the user taps Allow on the phone.
 */
class PhoneLinkServer(
    private val context: Context,
    private val identity: LinkIdentity,
    private val media: PhoneMedia,
    private val storage: () -> StorageInfo,
    /** Moves files to Declutter's trash and logs it in History. */
    private val moveToTrash: suspend (List<String>, String) -> CleanResult,
) {
    private val _state = MutableStateFlow(LinkState())
    val state: StateFlow<LinkState> = _state.asStateFlow()

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true // the PC expects every field
    }
    private val tokens = ConcurrentHashMap.newKeySet<String>()
    private val items = ConcurrentHashMap<String, String>() // id -> path, from the last list sent
    private val pairAttempts = AtomicInteger()
    @Volatile private var pending: CompletableDeferred<Boolean>? = null
    private var socket: ServerSocket? = null
    private var job: Job? = null
    private var nsdListener: NsdManager.RegistrationListener? = null

    fun start(scope: CoroutineScope) {
        if (job != null) return
        tokens.clear()
        items.clear()
        pairAttempts.set(0)
        val server = try {
            openSocket()
        } catch (e: Exception) {
            _state.update { it.copy(error = "Couldn't start: ${e.message}") }
            return
        }
        socket = server
        val name = deviceName()
        _state.value = LinkState(
            running = true,
            addresses = localAddresses().map { "$it:${server.localPort}" },
            pairingCode = identity.pairingCode,
            phoneName = name,
        )
        advertise(name, server.localPort)
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val client = try {
                    server.accept()
                } catch (e: SocketException) {
                    break // closed by stop()
                }
                launch {
                    client.use { s ->
                        try {
                            s.soTimeout = 30_000
                            val request = MiniHttp.read(s.getInputStream())
                            MiniHttp.write(s.getOutputStream(), handle(request))
                        } catch (e: MiniHttp.BadRequest) {
                            try {
                                MiniHttp.write(s.getOutputStream(), HttpResponse.error(400, e.message ?: "Bad request"))
                            } catch (ignored: Exception) {
                                // The PC already hung up.
                            }
                        } catch (e: Exception) {
                            // TLS handshake failures, dropped connections: nothing to answer.
                        }
                    }
                }
            }
        }
    }

    fun stop() {
        pending?.complete(false)
        try {
            socket?.close()
        } catch (ignored: Exception) {
            // Already closed.
        }
        socket = null
        job?.cancel()
        job = null
        nsdListener?.let { l ->
            try {
                (context.getSystemService(Context.NSD_SERVICE) as NsdManager).unregisterService(l)
            } catch (ignored: Exception) {
                // Never registered, or already gone.
            }
        }
        nsdListener = null
        tokens.clear()
        items.clear()
        _state.value = LinkState()
    }

    /** The user's answer to the current [LinkState.request]. */
    fun answer(allow: Boolean) {
        pending?.complete(allow)
    }

    private fun openSocket(): ServerSocket {
        val factory = identity.serverSocketFactory()
        val s = try {
            factory.createServerSocket(PORT)
        } catch (e: Exception) {
            factory.createServerSocket(0) // the usual port is taken
        }
        (s as? SSLServerSocket)?.let { ss ->
            ss.enabledProtocols = ss.supportedProtocols.filter { it == "TLSv1.3" || it == "TLSv1.2" }.toTypedArray()
        }
        return s
    }

    internal suspend fun handle(r: HttpRequest): HttpResponse {
        if (r.method == "GET" && r.path == "/hello") {
            return ok(Hello(app = "declutter", protocol = PROTOCOL, name = _state.value.phoneName))
        }
        if (r.method == "POST" && r.path == "/pair") return pair(r)

        val token = r.header("authorization")?.removePrefix("Bearer ")?.trim()
        if (token == null || tokens.none { MessageDigest.isEqual(it.toByteArray(), token.toByteArray()) }) {
            return HttpResponse.error(401, "Not allowed on the phone yet")
        }
        return when {
            r.method == "GET" && r.path == "/storage" -> storage().let { ok(Storage(it.totalBytes, it.freeBytes)) }
            r.method == "GET" && r.path == "/media" -> {
                val list = media.biggest()
                items.clear()
                list.forEach { (item, path) -> items[item.id] = path }
                ok(list.map { it.first })
            }
            r.method == "GET" && r.path == "/thumb" -> thumb(r.query["id"])
            r.method == "GET" && r.path == "/file" -> file(r.query["id"])
            r.method == "POST" && r.path == "/trash" -> trash(r)
            else -> HttpResponse.error(404, "Unknown request")
        }
    }

    private suspend fun pair(r: HttpRequest): HttpResponse {
        val body = runCatching { json.decodeFromString<PairBody>(r.body.decodeToString()) }.getOrNull()
            ?: return HttpResponse.error(400, "Bad pairing request")
        if (body.check.length != 4 || !body.check.all { it.isDigit() }) return HttpResponse.error(400, "Bad check number")
        if (pairAttempts.incrementAndGet() > MAX_PAIR_ATTEMPTS) return HttpResponse.error(429, "Too many attempts; reopen Connect to PC on the phone")
        val answer = CompletableDeferred<Boolean>()
        synchronized(this) {
            if (pending?.isActive == true) return HttpResponse.error(409, "Another PC is already asking")
            pending = answer
        }
        val pcName = body.name.take(60).filter { !it.isISOControl() }.ifBlank { "A PC" }
        _state.update { it.copy(request = PairRequest(pcName, body.check)) }
        val allowed = withTimeoutOrNull(APPROVAL_TIMEOUT_MS) { answer.await() } ?: false
        _state.update { it.copy(request = null, connectedTo = if (allowed) pcName else it.connectedTo) }
        pending = null
        if (!allowed) return HttpResponse.error(403, "Not allowed on the phone")
        val token = ByteArray(32).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        tokens += token
        return ok(PairReply(token))
    }

    private fun thumb(id: String?): HttpResponse {
        val path = id?.let { items[it] } ?: return HttpResponse.error(404, "Unknown item")
        val category = if (id.startsWith("v")) FileCategory.VIDEOS else FileCategory.PICTURES
        val bitmap = ThumbnailCache.get(path) ?: ThumbnailCache.load(path, category) ?: return HttpResponse.error(404, "No preview")
        val out = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, 80, out)
        return HttpResponse.Bytes(200, "image/jpeg", out.toByteArray())
    }

    private fun file(id: String?): HttpResponse {
        val path = id?.let { items[it] } ?: return HttpResponse.error(404, "Unknown item")
        val f = File(path)
        if (!f.isFile) return HttpResponse.error(404, "File is gone")
        return HttpResponse.Stream("application/octet-stream", f.length(), { FileInputStream(f) }) { n ->
            _state.update { it.copy(sentBytes = it.sentBytes + n) }
        }.also { _state.update { s -> s.copy(sentFiles = s.sentFiles + 1) } }
    }

    /** Moves a file to Declutter's trash, but only if the PC received exactly this file. */
    private suspend fun trash(r: HttpRequest): HttpResponse {
        val body = runCatching { json.decodeFromString<TrashBody>(r.body.decodeToString()) }.getOrNull()
            ?: return HttpResponse.error(400, "Bad request")
        val path = items[body.id] ?: return HttpResponse.error(404, "Unknown item")
        val f = File(path)
        if (!f.isFile) return HttpResponse.error(404, "File is gone")
        if (!sha256(f).equals(body.sha256, ignoreCase = true)) {
            return HttpResponse.error(409, "The copy on the PC doesn't match; the file was kept")
        }
        val result = moveToTrash(listOf(path), "Moved to PC")
        if (result.removed == 0) return HttpResponse.error(409, "Couldn't move it to the trash")
        items.remove(body.id)
        _state.update { it.copy(movedFiles = it.movedFiles + 1, freedBytes = it.freedBytes + result.freedBytes) }
        return ok(TrashReply(freed = result.freedBytes))
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        FileInputStream(f).use { ins ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                val n = ins.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    private inline fun <reified T> ok(value: T) = HttpResponse.json(json.encodeToString(value))

    private fun deviceName(): String =
        Settings.Global.getString(context.contentResolver, Settings.Global.DEVICE_NAME)?.takeIf { it.isNotBlank() }
            ?: "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}"

    private fun localAddresses(): List<String> {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return emptyList()
        val props = cm.getLinkProperties(cm.activeNetwork) ?: return emptyList()
        return props.linkAddresses.map { it.address }.filterIsInstance<Inet4Address>().filter { !it.isLoopbackAddress }.mapNotNull { it.hostAddress }
    }

    /** Lets the PC find the phone on the network without typing its address. */
    private fun advertise(name: String, port: Int) {
        val nsd = context.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = "Declutter on $name".take(60)
            serviceType = SERVICE_TYPE
            setPort(port)
        }
        val listener = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(info: NsdServiceInfo) = Unit
            override fun onRegistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
            override fun onServiceUnregistered(info: NsdServiceInfo) = Unit
            override fun onUnregistrationFailed(info: NsdServiceInfo, errorCode: Int) = Unit
        }
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, listener) }.onSuccess { nsdListener = listener }
    }

    @Serializable private data class Hello(val app: String, val protocol: Int, val name: String)
    @Serializable private data class PairBody(val name: String, val check: String)
    @Serializable private data class PairReply(val token: String)
    @Serializable private data class Storage(val total: Long, val free: Long)
    @Serializable private data class TrashBody(val id: String, val sha256: String)
    @Serializable private data class TrashReply(val freed: Long)

    companion object {
        const val PORT = 47231
        const val PROTOCOL = 1
        const val SERVICE_TYPE = "_declutter._tcp"
        private const val MAX_PAIR_ATTEMPTS = 5
        private const val APPROVAL_TIMEOUT_MS = 90_000L
    }
}
