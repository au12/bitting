package com.au12.bitting.core

import java.time.LocalDate
import java.time.ZoneId

/**
 * The notes file saved next to a new keystore, word for word what the Mac app writes, so either app can fill in a
 * keystore's alias and passwords from a notes file the other one made.
 */
object KeystoreNotes {
    fun text(repo: String, keystoreFile: String, alias: String, password: String, created: LocalDate = LocalDate.now(ZoneId.systemDefault())): String = """
        |Android release keystore for $repo
        |Created by Bitting on $created
        |
        |File:            $keystoreFile
        |Key alias:       $alias
        |Store password:  $password
        |Key password:    $password
        |
        |GitHub secrets:
        |  ANDROID_KEYSTORE_BASE64    base64 of $keystoreFile
        |  ANDROID_KEYSTORE_PASSWORD  the store password
        |  ANDROID_KEY_ALIAS          $alias
        |  ANDROID_KEY_PASSWORD       the key password
        |
        |Keep this file and the keystore together, somewhere backed up and private.
        |Every future update of the app must be signed with this exact key. If it is lost,
        |installed copies can't be updated; people would have to uninstall and reinstall.
        |
        """.trimMargin()

    data class Parsed(val repo: String?, val file: String?, val alias: String?, val storePassword: String?, val keyPassword: String?)

    /** Reads a notes file back. Null unless it has at least an alias and a store password. */
    fun parse(text: String): Parsed? {
        val fields = mutableMapOf<String, String>()
        var repo: String? = null
        for (raw in text.lineSequence()) {
            val line = raw.trimEnd()
            if (repo == null && line.startsWith("Android release keystore for ")) repo = line.removePrefix("Android release keystore for ").trim()
            val m = Regex("""^\s*(File|Key alias|Store password|Key password):\s*(.*)$""").find(line) ?: continue
            fields.putIfAbsent(m.groupValues[1], m.groupValues[2].trim())
        }
        val alias = fields["Key alias"]?.takeIf { it.isNotEmpty() } ?: return null
        val store = fields["Store password"]?.takeIf { it.isNotEmpty() } ?: return null
        return Parsed(repo, fields["File"], alias, store, fields["Key password"]?.takeIf { it.isNotEmpty() } ?: store)
    }
}

/** `Apple signing.txt` in the Apple backup folder: IDs and file names, never the .p12 password. Same as the Mac app's. */
object AppleNotes {
    const val FILE_NAME = "Apple signing.txt"

    fun text(teamId: String, keyId: String, issuerId: String, files: List<String>, created: LocalDate = LocalDate.now(ZoneId.systemDefault())): String {
        val list = if (files.isEmpty()) "  (none)" else files.joinToString("\n") { "  $it" }
        return "Apple signing files\n" +
            "Saved by Bitting on $created\n\n" +
            "Team ID:     ${teamId.ifEmpty { "-" }}\n" +
            "API key ID:  ${keyId.ifEmpty { "-" }}\n" +
            "Issuer ID:   ${issuerId.ifEmpty { "-" }}\n\n" +
            "Files:\n$list\n\n" +
            "The .p12 password is not written here; it is in your login Keychain under \"Bitting\" on the Mac,\n" +
            "and in Bitting's encrypted storage on Android.\n" +
            "Apple lets you download an App Store Connect .p8 key only once. Keep this folder private and backed up.\n"
    }

    data class Parsed(val teamId: String?, val keyId: String?, val issuerId: String?)

    fun parse(text: String): Parsed {
        fun field(label: String) = Regex("""^\s*${Regex.escape(label)}:\s*(\S+)\s*$""", RegexOption.MULTILINE).find(text)
            ?.groupValues?.get(1)?.takeIf { it != "-" }
        return Parsed(
            field("Team ID")?.takeIf(AppleIds::isTeamId),
            field("API key ID")?.takeIf(AppleIds::isKeyId),
            field("Issuer ID")?.takeIf(AppleIds::isIssuerId),
        )
    }
}
