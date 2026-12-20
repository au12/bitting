package com.au12.bitting.core

import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x500.style.BCStyle
import org.bouncycastle.asn1.x500.style.IETFUtils
import java.security.cert.X509Certificate
import java.time.Instant
import java.util.UUID

object AppleIds {
    /** A Team ID is 10 upper-case letters and digits. */
    fun isTeamId(s: String) = Regex("^[A-Z0-9]{10}$").matches(s)

    /** An App Store Connect API key ID is 10 upper-case letters and digits. */
    fun isKeyId(s: String) = Regex("^[A-Z0-9]{10}$").matches(s)

    fun isIssuerId(s: String) = runCatching { UUID.fromString(s); s.length == 36 }.getOrDefault(false)

    /** Apple names downloaded keys `AuthKey_<KEYID>.p8`; read the key ID back out of the name. */
    fun keyIdFromFileName(name: String): String? {
        val base = name.substringBeforeLast('.')
        if (!base.startsWith("AuthKey_")) return null
        return base.removePrefix("AuthKey_").takeIf(::isKeyId)
    }

    /** A .p8 key is a PEM private key. */
    fun looksLikeP8(bytes: ByteArray): Boolean {
        val s = runCatching { bytes.toString(Charsets.UTF_8) }.getOrNull() ?: return false
        return s.contains("-----BEGIN PRIVATE KEY-----") && s.contains("-----END PRIVATE KEY-----")
    }

    data class DeveloperIdName(val kind: Kind, val teamId: String) {
        enum class Kind(val label: String) { APPLICATION("Application"), INSTALLER("Installer") }
    }

    /** "Developer ID Application: Jane Doe (ABCDE12345)" → Application, ABCDE12345. */
    fun parseDeveloperIdName(name: String): DeveloperIdName? {
        val m = Regex("""^Developer ID (Application|Installer): .+ \(([A-Z0-9]{10})\)$""").find(name) ?: return null
        val kind = if (m.groupValues[1] == "Application") DeveloperIdName.Kind.APPLICATION else DeveloperIdName.Kind.INSTALLER
        return DeveloperIdName(kind, m.groupValues[2])
    }
}

object P12 {
    sealed interface Result {
        data class Ok(val commonName: String, val notAfter: Instant) : Result
        data object WrongPassword : Result
        data class Failed(val message: String) : Result
    }

    /**
     * Opens a .p12 in memory to prove the password and read its certificate's name. Reads both the older
     * 3DES/RC2 files Keychain Access exports and newer AES ones.
     */
    fun inspect(bytes: ByteArray, password: String): Result = try {
        val ks = Keystores.loadPkcs12(bytes, password)
        val alias = ks.aliases().toList().firstOrNull { ks.isKeyEntry(it) }
            ?: return Result.Failed("No private key in this .p12. Export the certificate with its key from Keychain Access.")
        val cert = ks.getCertificate(alias) as? X509Certificate ?: return Result.Failed("No certificate in this .p12.")
        val cn = X500Name.getInstance(cert.subjectX500Principal.encoded).getRDNs(BCStyle.CN).firstOrNull()
            ?.first?.value?.let { IETFUtils.valueToString(it) } ?: cert.subjectX500Principal.name
        // The key must open with the same password (Keychain Access uses one); a wrong one is caught here.
        ks.getKey(alias, password.toCharArray())
        Result.Ok(cn, cert.notAfter.toInstant())
    } catch (e: Exception) {
        if (Keystores.isWrongPassword(e)) Result.WrongPassword else Result.Failed(e.message ?: e.javaClass.simpleName)
    }
}
