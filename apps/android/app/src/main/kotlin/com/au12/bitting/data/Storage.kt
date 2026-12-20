package com.au12.bitting.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import com.au12.bitting.BuildConfig
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.KeyStore
import java.time.Instant
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Bitting's private storage for everything secret: the GitHub token, the Apple .p8 and .p12 files and their password,
 * and each repo's Android keystore with its passwords. Each item is its own file in the app's private folder,
 * encrypted with AES-256-GCM under a key that lives in Android's hardware-backed keystore and never leaves it.
 */
class Vault(context: Context) {
    private val dir = File(context.filesDir, "vault").apply { mkdirs() }
    private val alias = "bitting.vault.v1"

    /** Set when an item couldn't be decrypted (for example after the phone's keystore was reset); it was removed. */
    @Volatile var lostItems = false
        private set

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return gen.generateKey()
    }

    private fun file(name: String): File {
        require(name.matches(Regex("^[a-z0-9._-]+$"))) { "bad vault name $name" }
        return File(dir, name)
    }

    @Synchronized
    fun put(name: String, data: ByteArray) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val sealed = cipher.doFinal(data)
        val out = ByteArrayOutputStream(2 + iv.size + sealed.size).apply { write(1); write(iv.size); write(iv); write(sealed) }.toByteArray()
        val target = file(name)
        val tmp = File(dir, "$name.tmp")
        tmp.writeBytes(out)
        if (!tmp.renameTo(target)) { target.delete(); if (!tmp.renameTo(target)) throw IOException("Couldn't save $name") }
    }

    @Synchronized
    fun get(name: String): ByteArray? {
        val f = file(name)
        if (!f.exists()) return null
        return try {
            val all = f.readBytes()
            require(all.size > 2 && all[0] == 1.toByte())
            val ivLen = all[1].toInt()
            val iv = all.copyOfRange(2, 2 + ivLen)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
            cipher.doFinal(all, 2 + ivLen, all.size - 2 - ivLen)
        } catch (e: Exception) {
            DebugLog.log("vault: couldn't open $name (${e.javaClass.simpleName}); removed")
            f.delete()
            lostItems = true
            null
        }
    }

    fun putString(name: String, value: String?) { if (value.isNullOrEmpty()) delete(name) else put(name, value.toByteArray()) }
    fun getString(name: String): String? = get(name)?.toString(Charsets.UTF_8)

    @Synchronized fun delete(name: String) { file(name).delete() }
    @Synchronized fun names(prefix: String = ""): List<String> = dir.list()?.filter { it.startsWith(prefix) && !it.endsWith(".tmp") }?.sorted() ?: emptyList()
    @Synchronized fun clear() { dir.listFiles()?.forEach { it.delete() } }
}

/** Non-secret settings: choices, folder addresses and IDs that aren't secret (Team ID, key ID, Issuer ID). */
class Prefs(context: Context) {
    private val sp = context.getSharedPreferences("bitting", Context.MODE_PRIVATE)

    fun string(key: String, default: String = ""): String = sp.getString(key, default) ?: default
    fun setString(key: String, value: String?) = sp.edit().apply { if (value == null) remove(key) else putString(key, value) }.apply()
    fun bool(key: String, default: Boolean): Boolean = sp.getBoolean(key, default)
    fun setBool(key: String, value: Boolean) = sp.edit().putBoolean(key, value).apply()
    fun uri(key: String): Uri? = sp.getString(key, null)?.let(Uri::parse)
    fun setUri(key: String, value: Uri?) = setString(key, value?.toString())
}

/**
 * Folders and files through Android's own picker (the Storage Access Framework): Bitting only ever sees the folders
 * you chose, and keeps its permission to them across restarts.
 */
object Folders {
    private const val MAX_FILE = 5 * 1024 * 1024

    fun keep(context: Context, uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }.onFailure { DebugLog.log("folders: couldn't keep permission (${it.javaClass.simpleName})") }
    }

    fun stillAllowed(context: Context, tree: Uri): Boolean =
        context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }

    /** "Documents/Signing" for a folder on the phone; the provider's name for one elsewhere. */
    fun label(context: Context, tree: Uri): String {
        val id = runCatching { DocumentsContract.getTreeDocumentId(tree) }.getOrNull()
        if (id != null && id.contains(':') && tree.authority == "com.android.externalstorage.documents") {
            val (volume, path) = id.split(':', limit = 2)
            val root = if (volume == "primary") "" else "SD card/"
            return (root + path).ifEmpty { "Phone storage" }
        }
        return DocumentFile.fromTreeUri(context, tree)?.name ?: "Chosen folder"
    }

    fun list(context: Context, tree: Uri): List<DocumentFile> =
        DocumentFile.fromTreeUri(context, tree)?.listFiles()?.filter { it.isFile }?.toList() ?: emptyList()

    fun find(context: Context, tree: Uri, name: String): DocumentFile? =
        list(context, tree).firstOrNull { it.name == name }

    /** Writes a new file; fails if one with that name is there and [replace] is false. Returns the file's name. */
    fun write(context: Context, tree: Uri, name: String, mime: String, bytes: ByteArray, replace: Boolean): String {
        val root = DocumentFile.fromTreeUri(context, tree) ?: throw IOException("That folder isn't available any more. Choose it again.")
        val existing = root.findFile(name)
        val target = when {
            existing != null && !replace -> throw IOException("$name is already in that folder.")
            existing != null -> existing
            else -> root.createFile(mime, name) ?: throw IOException("Couldn't create $name in that folder.")
        }
        context.contentResolver.openOutputStream(target.uri, "wt")?.use { it.write(bytes) } ?: throw IOException("Couldn't write $name.")
        return target.name ?: name
    }

    fun read(context: Context, uri: Uri): ByteArray {
        context.contentResolver.openInputStream(uri)?.use { input ->
            val out = ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                if (out.size() > MAX_FILE) throw IOException("That file is too big to be a key or certificate.")
            }
            return out.toByteArray()
        }
        throw IOException("Couldn't open that file.")
    }

    fun displayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}

/**
 * An opt-in log of what Bitting did (GitHub calls with their status, errors, file operations) to send back when
 * something goes wrong. It never holds a secret value: callers log names and outcomes only.
 */
object DebugLog {
    private var file: File? = null
    @Volatile var enabled = false

    fun init(context: Context, on: Boolean) {
        file = File(context.filesDir, "logs/bitting-debug.log").apply { parentFile?.mkdirs() }
        enabled = on
    }

    fun log(message: String) {
        if (!enabled) return
        val f = file ?: return
        synchronized(this) {
            runCatching {
                f.appendText("${Instant.now()} $message\n")
                if (f.length() > 512 * 1024) f.writeText(f.readText().takeLast(256 * 1024))
            }
        }
    }

    fun clear() { synchronized(this) { file?.delete() } }

    fun size(): Long = file?.takeIf { it.exists() }?.length() ?: 0

    /** A share sheet for the log, with a header saying which build and phone it came from. */
    fun shareIntent(context: Context): Intent? {
        val f = file ?: return null
        val out = File(f.parentFile, "bitting-debug-log.txt")
        synchronized(this) {
            out.writeText(
                "Bitting ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE}) on ${Build.MANUFACTURER} ${Build.MODEL}, " +
                    "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n\n" + (if (f.exists()) f.readText() else "(empty)\n"),
            )
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.files", out)
        return Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "Bitting debug log")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }
}
