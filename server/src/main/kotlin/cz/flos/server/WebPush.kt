package cz.flos.server

import kotlinx.serialization.Serializable
import java.math.BigInteger
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.interfaces.ECPrivateKey
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.security.spec.PKCS8EncodedKeySpec
import java.sql.Connection
import java.time.Duration
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/** A browser's push subscription, as PushManager.subscribe() gives it (keys base64url). */
@Serializable data class PushKeys(val p256dh: String, val auth: String)
@Serializable data class PushSubscriptionIn(val endpoint: String, val keys: PushKeys)
@Serializable data class PushEndpoint(val endpoint: String)
@Serializable data class PushInfo(val publicKey: String, val subscribed: Int)

/** What the phone shows; [tag] replaces an older notification with the same tag. */
@Serializable data class PushMessage(val title: String, val body: String, val tag: String = "flos", val url: String = "/#drivers")

/**
 * Notifications on the owner's phone without any outside service: standard Web Push (RFC 8030) with a
 * VAPID signature (RFC 8292) and an encrypted message (RFC 8291, aes128gcm). The server makes its own
 * signing key once and keeps it in the database.
 */
object WebPush {
    private val random = SecureRandom()
    private val b64 = Base64.getUrlEncoder().withoutPadding()
    private val unb64 = Base64.getUrlDecoder()
    private val http by lazy { HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build() }
    private val params: ECParameterSpec by lazy { (newKeyPair().public as ECPublicKey).params }

    fun b64(bytes: ByteArray): String = b64.encodeToString(bytes)
    fun unb64(s: String): ByteArray = unb64.decode(s.trim().replace('+', '-').replace('/', '_').trimEnd('='))

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1"), random) }.generateKeyPair()

    /** The uncompressed point 0x04 || X || Y (65 bytes), as browsers use it. */
    fun raw(key: ECPublicKey): ByteArray {
        fun fixed(n: BigInteger): ByteArray = n.toByteArray().let { b -> if (b.size == 32) b else if (b.size > 32) b.copyOfRange(b.size - 32, b.size) else ByteArray(32 - b.size) + b }
        return byteArrayOf(4) + fixed(key.w.affineX) + fixed(key.w.affineY)
    }

    fun publicKey(raw: ByteArray): ECPublicKey {
        require(raw.size == 65 && raw[0] == 4.toByte()) { "Neplatný klíč" }
        val point = ECPoint(BigInteger(1, raw.copyOfRange(1, 33)), BigInteger(1, raw.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(point, params)) as ECPublicKey
    }

    /** The server's signing key, made on first use. */
    data class Vapid(val privateKey: PrivateKey, val publicRaw: ByteArray) { val publicB64: String get() = b64(publicRaw) }

    fun Connection.vapid(): Vapid {
        val stored = queryOne("SELECT key_value FROM server_keys WHERE key_name = 'vapid'") { it.getString(1) }
        if (stored != null) {
            val (priv, pub) = stored.split(':')
            return Vapid(KeyFactory.getInstance("EC").generatePrivate(PKCS8EncodedKeySpec(unb64(priv))), unb64(pub))
        }
        val kp = newKeyPair()
        val v = Vapid(kp.private, raw(kp.public as ECPublicKey))
        update("INSERT INTO server_keys (key_name, key_value) VALUES ('vapid', ?)", b64(kp.private.encoded) + ":" + v.publicB64)
        return v
    }

    private fun hmac(key: ByteArray, data: ByteArray): ByteArray = Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    /**
     * Encrypts [payload] for a browser (RFC 8291). [uaPublic] = the subscription's p256dh, [authSecret] = its auth.
     * [serverKeys] and [salt] are fresh each time; given only by tests.
     */
    fun encrypt(payload: ByteArray, uaPublic: ByteArray, authSecret: ByteArray, serverKeys: KeyPair = newKeyPair(), salt: ByteArray = ByteArray(16).also(random::nextBytes)): ByteArray {
        val asPublic = raw(serverKeys.public as ECPublicKey)
        val ecdh = KeyAgreement.getInstance("ECDH").run { init(serverKeys.private); doPhase(publicKey(uaPublic), true); generateSecret() }
        val prkKey = hmac(authSecret, ecdh)
        val ikm = hmac(prkKey, "WebPush: info".toByteArray() + byteArrayOf(0) + uaPublic + asPublic + byteArrayOf(1))
        val prk = hmac(salt, ikm)
        val cek = hmac(prk, "Content-Encoding: aes128gcm".toByteArray() + byteArrayOf(0, 1)).copyOf(16)
        val nonce = hmac(prk, "Content-Encoding: nonce".toByteArray() + byteArrayOf(0, 1)).copyOf(12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, SecretKeySpec(cek, "AES"), GCMParameterSpec(128, nonce)) }
        val sealed = cipher.doFinal(payload + byteArrayOf(2))
        return ByteBuffer.allocate(16 + 4 + 1 + asPublic.size + sealed.size)
            .put(salt).putInt(4096).put(asPublic.size.toByte()).put(asPublic).put(sealed).array()
    }

    /** The VAPID JWT for the push service at [endpoint] (ES256, valid 12 h). */
    fun jwt(endpoint: String, vapid: Vapid, subject: String, now: Long = System.currentTimeMillis()): String {
        val u = URI(endpoint)
        val aud = u.scheme + "://" + u.host + (if (u.port > 0) ":" + u.port else "")
        val header = b64("""{"typ":"JWT","alg":"ES256"}""".toByteArray())
        val claims = b64("""{"aud":"$aud","exp":${now / 1000 + 12 * 3600},"sub":"${subject.replace("\"", "")}"}""".toByteArray())
        val der = Signature.getInstance("SHA256withECDSA").run { initSign(vapid.privateKey); update("$header.$claims".toByteArray()); sign() }
        return "$header.$claims.${b64(derToRaw(der))}"
    }

    /** ECDSA signature from DER (SEQUENCE of two INTEGERs) to the 64-byte r || s that JWT wants. */
    internal fun derToRaw(der: ByteArray): ByteArray {
        var i = 2
        if (der[1].toInt() and 0x80 != 0) i = 2 + (der[1].toInt() and 0x7f)
        fun int(): ByteArray {
            require(der[i] == 0x02.toByte()); val len = der[i + 1].toInt(); val v = der.copyOfRange(i + 2, i + 2 + len); i += 2 + len
            val t = v.dropWhile { it == 0.toByte() }.toByteArray()
            return ByteArray(32 - t.size) + t
        }
        return int() + int()
    }

    /** Sends [message] to one browser. Returns the push service's HTTP status (404/410 = gone, delete it). */
    fun send(sub: PushSubscriptionIn, message: PushMessage, vapid: Vapid, subject: String): Int {
        val body = encrypt(FlosJson.encodeToString(PushMessage.serializer(), message).toByteArray(), unb64(sub.keys.p256dh), unb64(sub.keys.auth))
        val req = HttpRequest.newBuilder(URI(sub.endpoint))
            .timeout(Duration.ofSeconds(10))
            .header("Authorization", "vapid t=${jwt(sub.endpoint, vapid, subject)}, k=${vapid.publicB64}")
            .header("Content-Encoding", "aes128gcm")
            .header("Content-Type", "application/octet-stream")
            .header("TTL", "600")
            .header("Urgency", "high")
            .header("Topic", message.tag.filter { it.isLetterOrDigit() }.take(32).ifEmpty { "flos" })
            .POST(HttpRequest.BodyPublishers.ofByteArray(body))
            .build()
        return runCatching { http.send(req, HttpResponse.BodyHandlers.discarding()).statusCode() }.getOrDefault(0)
    }

    /** Only well-known push services (Google, Mozilla, Apple, Microsoft), so the server is never sent elsewhere. */
    fun allowedEndpoint(endpoint: String): Boolean {
        val u = runCatching { URI(endpoint) }.getOrNull() ?: return false
        if (u.scheme != "https" || u.host == null) return false
        val h = u.host.lowercase()
        return listOf("fcm.googleapis.com", "updates.push.services.mozilla.com", "push.apple.com", "notify.windows.com", "push.services.mozilla.com")
            .any { h == it || h.endsWith(".$it") }
    }

    /** Sends [message] to every phone of the company that switched notifications on; forgets the gone ones. */
    fun notifyOrg(db: Db, orgId: Long, message: PushMessage, sender: (PushSubscriptionIn, PushMessage, Vapid, String) -> Int = ::send) {
        val (subs, vapid, subject) = db.txBlocking {
            Triple(
                query("SELECT id, endpoint, p256dh, auth FROM push_subscriptions WHERE org_id = ?", orgId) { it.getLong(1) to PushSubscriptionIn(it.getString(2), PushKeys(it.getString(3), it.getString(4))) },
                vapid(),
                queryOne("SELECT key_value FROM server_keys WHERE key_name = 'push_subject'") { it.getString(1) } ?: "https://flos.gnocco.cz",
            )
        }
        for ((id, sub) in subs) {
            val status = sender(sub, message, vapid, subject)
            if (status == 404 || status == 410) db.txBlocking { update("DELETE FROM push_subscriptions WHERE id = ?", id) }
        }
    }
}
