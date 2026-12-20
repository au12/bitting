package com.au12.bitting.core

import java.time.Instant
import java.util.Base64

/**
 * The three sets of secrets Bitting can add to a repo. The names match the ones the au12 workflows read
 * (Siphon, Tidepool, Tearoff) and the Mac app's catalog, so a repo set up from either app is identical.
 */
enum class SecretGroup(val title: String, val subtitle: String) {
    ANDROID("Android", "Signs release APKs so an update installs over the last one."),
    APP_STORE_CONNECT("App Store Connect", "Uploads iPhone and iPad builds to TestFlight, and notarizes Mac builds."),
    DEVELOPER_ID("Mac Developer ID", "Signs Mac apps and installers that other people download."),
}

data class SecretSpec(
    val name: String,
    val group: SecretGroup,
    /** What the value is, in a few words, for the review list. */
    val summary: String,
    /** True when the value is a file uploaded as base64. */
    val isFile: Boolean,
)

object SecretCatalog {
    val androidKeystore = SecretSpec("ANDROID_KEYSTORE_BASE64", SecretGroup.ANDROID, "Release keystore, base64", true)
    val androidStorePassword = SecretSpec("ANDROID_KEYSTORE_PASSWORD", SecretGroup.ANDROID, "Keystore password", false)
    val androidAlias = SecretSpec("ANDROID_KEY_ALIAS", SecretGroup.ANDROID, "Key alias", false)
    val androidKeyPassword = SecretSpec("ANDROID_KEY_PASSWORD", SecretGroup.ANDROID, "Key password", false)

    val appleTeamId = SecretSpec("APPLE_TEAM_ID", SecretGroup.APP_STORE_CONNECT, "Team ID", false)
    val appleKeyId = SecretSpec("APPLE_API_KEY_ID", SecretGroup.APP_STORE_CONNECT, "API key ID", false)
    val appleIssuerId = SecretSpec("APPLE_API_ISSUER_ID", SecretGroup.APP_STORE_CONNECT, "Issuer ID", false)
    val appleKeyP8 = SecretSpec("APPLE_API_KEY_P8", SecretGroup.APP_STORE_CONNECT, "API key (.p8), base64", true)

    val devIdApp = SecretSpec("DEVELOPER_ID_APP_P12", SecretGroup.DEVELOPER_ID, "Developer ID Application (.p12), base64", true)
    val devIdInstaller = SecretSpec("DEVELOPER_ID_INSTALLER_P12", SecretGroup.DEVELOPER_ID, "Developer ID Installer (.p12), base64", true)
    val devIdPassword = SecretSpec("DEVELOPER_ID_P12_PASSWORD", SecretGroup.DEVELOPER_ID, ".p12 password", false)

    val all: List<SecretSpec> = listOf(
        androidKeystore, androidStorePassword, androidAlias, androidKeyPassword,
        appleTeamId, appleKeyId, appleIssuerId, appleKeyP8,
        devIdApp, devIdInstaller, devIdPassword,
    )

    fun specs(group: SecretGroup): List<SecretSpec> = all.filter { it.group == group }
}

/**
 * Where a secret's value comes from. Text goes up exactly as typed; a file goes up base64-encoded on one line,
 * which is what `base64 --decode` in the workflows expects.
 */
sealed interface SecretValue {
    data class Text(val value: String) : SecretValue

    class File(val name: String, val bytes: ByteArray) : SecretValue {
        override fun equals(other: Any?) = other is File && other.name == name && other.bytes.contentEquals(bytes)
        override fun hashCode() = 31 * name.hashCode() + bytes.contentHashCode()
        override fun toString() = "File($name, ${bytes.size} bytes)"
    }

    fun payload(): ByteArray = when (this) {
        is Text -> value.toByteArray(Charsets.UTF_8)
        is File -> {
            if (bytes.isEmpty()) throw IllegalArgumentException("$name is empty.")
            Base64.getEncoder().encodeToString(bytes).toByteArray(Charsets.US_ASCII)
        }
    }
}

data class RemoteSecret(val name: String, val updatedAt: Instant?)

data class PlannedSecret(val spec: SecretSpec, val value: SecretValue, val existingUpdatedAt: Instant?) {
    val replacesExisting: Boolean get() = existingUpdatedAt != null
}

/** Pairs each secret about to be set with what the repo already has. */
fun plan(values: List<Pair<SecretSpec, SecretValue>>, existing: List<RemoteSecret>): List<PlannedSecret> {
    val byName = existing.associateBy { it.name }
    return values.map { (spec, value) ->
        val e = byName[spec.name]
        PlannedSecret(spec, value, e?.let { it.updatedAt ?: Instant.EPOCH })
    }
}
