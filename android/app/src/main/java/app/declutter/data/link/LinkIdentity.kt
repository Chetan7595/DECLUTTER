package app.declutter.data.link

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.math.BigInteger
import java.net.Socket
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.Principal
import java.security.PrivateKey
import java.security.cert.X509Certificate
import java.security.spec.ECGenParameterSpec
import java.util.Date
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLServerSocketFactory
import javax.net.ssl.X509ExtendedKeyManager
import javax.security.auth.x500.X500Principal

/**
 * The phone's identity for the PC link: an EC key that never leaves Android's
 * key store, with a self-signed certificate. The PC checks the certificate
 * against the [pairingCode] the user types once, then remembers it.
 */
class LinkIdentity {
    private val keyStore = KeyStore.getInstance(ANDROID_KEY_STORE).apply { load(null) }

    val certificate: X509Certificate by lazy {
        if (!keyStore.containsAlias(ALIAS)) generate()
        keyStore.getCertificate(ALIAS) as X509Certificate
    }

    private val privateKey: PrivateKey by lazy {
        certificate // makes sure the key exists
        keyStore.getKey(ALIAS, null) as PrivateKey
    }

    /** SHA-256 of the certificate, as the PC sees it. */
    val fingerprint: ByteArray by lazy { MessageDigest.getInstance("SHA-256").digest(certificate.encoded) }

    /** Ten characters the user types on the PC once, e.g. "K7QF2-MXD9P". */
    val pairingCode: String by lazy { PairingCode.of(fingerprint) }

    fun serverSocketFactory(): SSLServerSocketFactory {
        val keyManager = object : X509ExtendedKeyManager() {
            override fun chooseServerAlias(keyType: String?, issuers: Array<out Principal>?, socket: Socket?) = ALIAS
            override fun chooseEngineServerAlias(keyType: String?, issuers: Array<out Principal>?, engine: SSLEngine?) = ALIAS
            override fun getCertificateChain(alias: String?) = arrayOf(certificate)
            override fun getPrivateKey(alias: String?) = privateKey
            override fun getServerAliases(keyType: String?, issuers: Array<out Principal>?) = arrayOf(ALIAS)
            override fun getClientAliases(keyType: String?, issuers: Array<out Principal>?) = null
            override fun chooseClientAlias(keyType: Array<out String>?, issuers: Array<out Principal>?, socket: Socket?) = null
        }
        return SSLContext.getInstance("TLS").apply { init(arrayOf(keyManager), null, null) }.serverSocketFactory
    }

    private fun generate() {
        val now = System.currentTimeMillis()
        val spec = KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            // NONE: the TLS stack hashes the handshake itself before signing.
            .setDigests(KeyProperties.DIGEST_NONE, KeyProperties.DIGEST_SHA256, KeyProperties.DIGEST_SHA384, KeyProperties.DIGEST_SHA512)
            .setCertificateSubject(X500Principal("CN=Declutter phone"))
            .setCertificateSerialNumber(BigInteger.valueOf(now))
            .setCertificateNotBefore(Date(now - DAY_MS))
            .setCertificateNotAfter(Date(now + 20 * 365 * DAY_MS))
            .build()
        KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, ANDROID_KEY_STORE).apply { initialize(spec) }.generateKeyPair()
    }

    private companion object {
        const val ANDROID_KEY_STORE = "AndroidKeyStore"
        const val ALIAS = "declutter-pc-link"
        const val DAY_MS = 24L * 60 * 60 * 1000
    }
}

/** Turns a certificate fingerprint into a short code people can read and type. */
object PairingCode {
    /** Crockford's base32: no I, L, O or U, so nothing is easily misread. */
    private const val ALPHABET = "0123456789ABCDEFGHJKMNPQRSTVWXYZ"
    const val LENGTH = 10 // 50 bits

    fun of(fingerprint: ByteArray): String {
        var bits = 0L
        for (i in 0 until 7) bits = (bits shl 8) or (fingerprint[i].toLong() and 0xff) // 56 bits
        val chars = (0 until LENGTH).map { i -> ALPHABET[((bits ushr (51 - 5 * i)) and 31).toInt()] }
        return chars.take(5).joinToString("") + "-" + chars.drop(5).joinToString("")
    }
}
