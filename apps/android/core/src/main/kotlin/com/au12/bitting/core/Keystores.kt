package com.au12.bitting.core

import org.bouncycastle.asn1.ASN1String
import org.bouncycastle.asn1.pkcs.EncryptedPrivateKeyInfo
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500NameBuilder
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.pkcs.PKCS12PfxPdu
import org.bouncycastle.pkcs.PKCS12SafeBag
import org.bouncycastle.pkcs.PKCS12SafeBagFactory
import org.bouncycastle.pkcs.PKCS8EncryptedPrivateKeyInfo
import org.bouncycastle.pkcs.jcajce.JcePKCSPBEInputDecryptorProviderBuilder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.UnrecoverableKeyException
import java.util.Date

/**
 * Bundled Bouncy Castle, used as an unregistered provider for PKCS12 so reading and writing behave the same on
 * every Android version and in the JVM tests. Made once; building it takes a moment.
 */
internal object Bc {
    val provider by lazy { BouncyCastleProvider() }
}

enum class KeystoreType(val label: String) { PKCS12("PKCS12"), JKS("JKS"), JCEKS("JCEKS"), UNKNOWN("unknown") }

object Keystores {
    /**
     * The type written for new keystores: PKCS12 with AES-256 for the key and AES-128 for the certificate,
     * DER-encoded. The JDK (and so Gradle's signing) reads it; the tests prove that with keytool and jarsigner.
     */
    private const val WRITE_TYPE = "PKCS12-DEF-AES256-AES128"

    fun detect(bytes: ByteArray): KeystoreType {
        if (bytes.size < 4) return KeystoreType.UNKNOWN
        val magic = ((bytes[0].toInt() and 0xff) shl 24) or ((bytes[1].toInt() and 0xff) shl 16) or
            ((bytes[2].toInt() and 0xff) shl 8) or (bytes[3].toInt() and 0xff)
        return when {
            magic == 0xFEEDFEED.toInt() -> KeystoreType.JKS
            magic == 0xCECECECE.toInt() -> KeystoreType.JCEKS
            bytes[0] == 0x30.toByte() -> KeystoreType.PKCS12
            else -> KeystoreType.UNKNOWN
        }
    }

    data class NewKey(
        val alias: String,
        val password: String,
        val commonName: String,
        val organization: String,
        val validityDays: Int = 10_000,
    )

    /**
     * A new release keystore: RSA 4096, SHA256withRSA self-signed certificate, valid 10,000 days, one password for
     * the store and the key (PKCS12 has one). The same shape the Mac app makes with keytool.
     */
    fun generate(key: NewKey, random: SecureRandom = SecureRandom(), now: Date = Date()): ByteArray {
        require(key.alias.isNotBlank()) { "The key needs an alias." }
        require(key.password.length >= 6) { "The password needs at least 6 characters." }
        val kpg = KeyPairGenerator.getInstance("RSA")
        kpg.initialize(4096, random)
        val pair = kpg.generateKeyPair()
        // Most significant first, as keytool encodes "CN=…, O=…": the JDK then prints CN first.
        val name = X500NameBuilder(BCStyle.INSTANCE).apply {
            if (key.organization.isNotBlank()) addRDN(BCStyle.O, key.organization)
            addRDN(BCStyle.CN, key.commonName.ifBlank { key.alias })
        }.build()
        val notAfter = Date(now.time + key.validityDays.toLong() * 86_400_000L)
        val serial = BigInteger(63, random).add(BigInteger.ONE)
        val holder = JcaX509v3CertificateBuilder(name, serial, now, notAfter, name, pair.public)
            .build(JcaContentSignerBuilder("SHA256withRSA").build(pair.private))
        val cert = JcaX509CertificateConverter().getCertificate(holder)
        val password = key.password.toCharArray()
        try {
            val ks = KeyStore.getInstance(WRITE_TYPE, Bc.provider)
            ks.load(null, null)
            ks.setKeyEntry(key.alias, pair.private, password, arrayOf(cert))
            return ByteArrayOutputStream().also { ks.store(it, password) }.toByteArray()
        } finally {
            password.fill('\u0000')
        }
    }

    sealed interface Check {
        /** [keyAliases] are the entries holding a private key, the ones that can sign. */
        data class Ok(val type: KeystoreType, val keyAliases: List<String>) : Check
        data object WrongPassword : Check
        data class Failed(val message: String) : Check
    }

    /** Opens a keystore with its store password: proves the password and lists the keys. */
    fun check(bytes: ByteArray, storePassword: String): Check = when (val type = detect(bytes)) {
        KeystoreType.PKCS12 -> try {
            val ks = loadPkcs12(bytes, storePassword)
            Check.Ok(type, ks.aliases().toList().filter { ks.isKeyEntry(it) })
        } catch (e: Exception) {
            if (isWrongPassword(e)) Check.WrongPassword else Check.Failed("Couldn't read this keystore: ${e.message ?: e.javaClass.simpleName}")
        }
        KeystoreType.JKS, KeystoreType.JCEKS -> try {
            val store = Jks.parse(bytes)
            if (!Jks.verifyStorePassword(bytes, storePassword)) Check.WrongPassword
            else Check.Ok(type, store.entries.filter { it.isKey }.map { it.alias })
        } catch (e: Exception) {
            Check.Failed("Couldn't read this ${type.label} keystore: ${e.message ?: e.javaClass.simpleName}")
        }
        KeystoreType.UNKNOWN -> Check.Failed("This isn't a keystore Bitting can read (PKCS12 or JKS).")
    }

    /** True when [keyPassword] unlocks the key [alias]; null when that can't be checked (JCEKS). */
    fun checkKeyPassword(bytes: ByteArray, alias: String, storePassword: String, keyPassword: String): Boolean? =
        when (detect(bytes)) {
            KeystoreType.PKCS12 -> pkcs12KeyOpens(bytes, alias, storePassword, keyPassword)
            KeystoreType.JKS -> Jks.parse(bytes).entries.firstOrNull { it.alias == alias && it.isKey }
                ?.protectedKey?.let { Jks.verifyKeyPassword(it, keyPassword) } ?: false
            else -> null
        }

    /**
     * Bouncy Castle's KeyStore decrypts keys with the store password and ignores the one given to getKey, but the
     * JDK (Gradle's signing) uses the key password. So decrypt the key's own bag with [keyPassword] directly.
     */
    private fun pkcs12KeyOpens(bytes: ByteArray, alias: String, storePassword: String, keyPassword: String): Boolean? = try {
        val pfx = PKCS12PfxPdu(bytes)
        val storeDecryptor = JcePKCSPBEInputDecryptorProviderBuilder().setProvider(Bc.provider).build(storePassword.toCharArray())
        val keyBags = pfx.contentInfos.flatMap { info ->
            val factory = if (info.contentType == PKCSObjectIdentifiers.encryptedData) PKCS12SafeBagFactory(info, storeDecryptor) else PKCS12SafeBagFactory(info)
            factory.safeBags.filter { it.type == PKCSObjectIdentifiers.pkcs8ShroudedKeyBag }.toList()
        }
        fun friendlyName(bag: PKCS12SafeBag) = bag.attributes.orEmpty()
            .firstOrNull { it.attrType == PKCSObjectIdentifiers.pkcs_9_at_friendlyName }
            ?.attrValues?.getObjectAt(0)?.let { (it as? ASN1String)?.string }
        val bag = keyBags.firstOrNull { friendlyName(it).equals(alias, ignoreCase = true) } ?: keyBags.singleOrNull()
        if (bag == null) null else try {
            (bag.bagValue as PKCS8EncryptedPrivateKeyInfo)
                .decryptPrivateKeyInfo(JcePKCSPBEInputDecryptorProviderBuilder().setProvider(Bc.provider).build(keyPassword.toCharArray()))
            true
        } catch (e: Exception) {
            false
        }
    } catch (e: Exception) {
        null
    }

    internal fun loadPkcs12(bytes: ByteArray, password: String): KeyStore {
        val ks = KeyStore.getInstance("PKCS12", Bc.provider)
        ks.load(ByteArrayInputStream(bytes), password.toCharArray())
        return ks
    }

    internal fun isWrongPassword(e: Throwable): Boolean {
        var t: Throwable? = e
        while (t != null) {
            val m = t.message.orEmpty()
            if (t is UnrecoverableKeyException || m.contains("wrong password", true) || m.contains("mac invalid", true) ||
                m.contains("password", true) || m.contains("pad block corrupted", true) || m.contains("Integrity check failed", true)
            ) return true
            t = t.cause
        }
        return false
    }

    /** Lower-case letters and digits only, so it's a safe Gradle and shell value: "Siphon" → "siphon". */
    fun defaultAlias(repo: String): String = Repo.shortName(repo).lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "release" }

    fun defaultFileName(repo: String): String = "${Repo.shortName(repo)}-release.jks"

    /** The notes file kept next to a keystore: `Siphon-release.jks` → `Siphon-release.txt`. */
    fun notesFileName(keystoreFileName: String): String = keystoreFileName.substringBeforeLast('.', keystoreFileName) + ".txt"

    fun looksLikeKeystoreName(name: String): Boolean =
        name.substringAfterLast('.', "").lowercase() in setOf("jks", "keystore", "p12", "pfx", "ks")
}

/**
 * Just enough of Java's old JKS (and JCEKS) format to check a keystore someone already has: aliases, the store
 * password (the SHA-1 "Mighty Aphrodite" integrity check) and, for JKS, a key's own password. Android has no JKS
 * support of its own.
 */
object Jks {
    class Entry(val alias: String, val isKey: Boolean, val protectedKey: ByteArray?)
    class Store(val type: KeystoreType, val entries: List<Entry>)

    fun parse(bytes: ByteArray): Store {
        val input = DataInputStream(ByteArrayInputStream(bytes, 0, bytes.size - 20))
        val type = when (input.readInt()) {
            0xFEEDFEED.toInt() -> KeystoreType.JKS
            0xCECECECE.toInt() -> KeystoreType.JCEKS
            else -> throw IOException("not a JKS file")
        }
        val version = input.readInt()
        if (version != 1 && version != 2) throw IOException("unknown JKS version $version")
        val count = input.readInt()
        if (count < 0 || count > 10_000) throw IOException("bad entry count")
        val entries = ArrayList<Entry>(count)
        repeat(count) {
            when (val tag = input.readInt()) {
                1 -> { // private key + certificate chain
                    val alias = input.readUTF()
                    input.readLong()
                    val key = ByteArray(input.readInt().also { check(it in 0..1_000_000) }).also { input.readFully(it) }
                    val chain = input.readInt()
                    repeat(chain) { skipCert(input, version) }
                    entries += Entry(alias, true, key)
                }
                2 -> { // trusted certificate
                    val alias = input.readUTF()
                    input.readLong()
                    skipCert(input, version)
                    entries += Entry(alias, false, null)
                }
                3 -> throw IOException("JCEKS secret-key entries aren't supported")
                else -> throw IOException("unknown entry type $tag")
            }
        }
        return Store(type, entries)
    }

    private fun skipCert(input: DataInputStream, version: Int) {
        if (version == 2) input.readUTF()
        val len = input.readInt()
        if (len < 0 || len > 1_000_000) throw IOException("bad certificate length")
        input.skipBytes(len)
    }

    private fun passwordBytes(password: String): ByteArray {
        val out = ByteArray(password.length * 2)
        password.forEachIndexed { i, c -> out[2 * i] = (c.code shr 8).toByte(); out[2 * i + 1] = c.code.toByte() }
        return out
    }

    fun verifyStorePassword(bytes: ByteArray, password: String): Boolean {
        if (bytes.size < 20) return false
        val md = MessageDigest.getInstance("SHA-1")
        md.update(passwordBytes(password))
        md.update("Mighty Aphrodite".toByteArray(Charsets.UTF_8))
        md.update(bytes, 0, bytes.size - 20)
        return MessageDigest.isEqual(md.digest(), bytes.copyOfRange(bytes.size - 20, bytes.size))
    }

    /** Sun's JKS key protector: SHA-1 keystream from the password and a 20-byte salt, then a SHA-1 check. */
    fun verifyKeyPassword(protectedKey: ByteArray, password: String): Boolean {
        val info = runCatching { EncryptedPrivateKeyInfo.getInstance(protectedKey) }.getOrNull() ?: return false
        if (info.encryptionAlgorithm.algorithm.id != "1.3.6.1.4.1.42.2.17.1.1") return false
        val data = info.encryptedData
        if (data.size < 41) return false
        val salt = data.copyOfRange(0, 20)
        val encrypted = data.copyOfRange(20, data.size - 20)
        val check = data.copyOfRange(data.size - 20, data.size)
        val pw = passwordBytes(password)
        val plain = ByteArray(encrypted.size)
        var digest = salt
        var i = 0
        val md = MessageDigest.getInstance("SHA-1")
        while (i < encrypted.size) {
            md.update(pw); md.update(digest); digest = md.digest()
            for (j in digest.indices) { if (i + j < encrypted.size) plain[i + j] = (encrypted[i + j].toInt() xor digest[j].toInt()).toByte() }
            i += digest.size
        }
        md.update(pw); md.update(plain)
        return MessageDigest.isEqual(md.digest(), check)
    }
}
