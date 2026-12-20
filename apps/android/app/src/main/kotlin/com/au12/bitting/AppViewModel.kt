package com.au12.bitting

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.au12.bitting.core.AppleIds
import com.au12.bitting.core.AppleNotes
import com.au12.bitting.core.DeviceFlow
import com.au12.bitting.core.GhRepo
import com.au12.bitting.core.GitHub
import com.au12.bitting.core.GitHubException
import com.au12.bitting.core.KeystoreNotes
import com.au12.bitting.core.KeystoreType
import com.au12.bitting.core.Keystores
import com.au12.bitting.core.P12
import com.au12.bitting.core.Password
import com.au12.bitting.core.PlannedSecret
import com.au12.bitting.core.RemoteSecret
import com.au12.bitting.core.Repo
import com.au12.bitting.core.SecretCatalog
import com.au12.bitting.core.SecretGroup
import com.au12.bitting.core.SecretSpec
import com.au12.bitting.core.SecretValue
import com.au12.bitting.core.TokenInfo
import com.au12.bitting.core.plan
import com.au12.bitting.data.DebugLog
import com.au12.bitting.data.Folders
import com.au12.bitting.data.Prefs
import com.au12.bitting.data.Vault
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.IOException
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.util.Base64

enum class Screen { HOME, REPOS, ANDROID, ASC, DEVID, SETTINGS }
enum class AndroidMode { CREATE, EXISTING }

enum class AppleFile(val vaultName: String, val label: String, val ext: String, val backupName: String?) {
    P8("apple.p8", "API key (.p8)", "p8", null),
    APP_P12("apple.app.p12", "Application (.p12)", "p12", "DeveloperID-Application.p12"),
    INSTALLER_P12("apple.installer.p12", "Installer (.p12)", "p12", "DeveloperID-Installer.p12"),
}

data class StoredFile(val name: String, val size: Int)
data class CertInfo(val commonName: String, val notAfter: Instant)
data class PickedKeystore(val name: String, val bytes: ByteArray, val from: String, val type: KeystoreType)
data class FolderKeystore(val name: String, val uri: Uri, val notes: KeystoreNotes.Parsed?)
data class Check(val message: String, val ok: Boolean)

@Serializable
data class AndroidRecord(
    val repo: String,
    val fileName: String,
    val keystore: String,
    val alias: String,
    val storePassword: String,
    val keyPassword: String,
    val created: String? = null,
    val folder: String? = null,
)

@Serializable
data class AccountInfo(val login: String, val name: String? = null, val kind: String = "", val expiresAt: String? = null, val scopes: List<String> = emptyList()) {
    val expiry: Instant? get() = expiresAt?.let { runCatching { Instant.parse(it) }.getOrNull() }
    val tokenKind: TokenInfo.Kind get() = runCatching { TokenInfo.Kind.valueOf(kind) }.getOrDefault(TokenInfo.Kind.OTHER)
}

sealed interface SignIn {
    data object Idle : SignIn
    data class Working(val message: String) : SignIn
    data class Failed(val message: String) : SignIn
    data class Device(val code: String, val uri: String) : SignIn
}

data class CreatePrompt(val repo: String, val isOrg: Boolean, val private: Boolean, val working: Boolean = false, val error: String? = null)

enum class RowState { WAITING, RUNNING, DONE, FAILED }

data class Review(
    val repo: String,
    val secrets: List<PlannedSecret>,
    val newKeystore: String?,
    val replacesKeystore: Boolean,
    val states: Map<String, RowState> = emptyMap(),
    val errors: Map<String, String> = emptyMap(),
    val keystoreState: RowState = RowState.WAITING,
    val running: Boolean = false,
    val finished: Boolean = false,
    val error: String? = null,
) {
    val failures: Int get() = states.values.count { it == RowState.FAILED } + if (keystoreState == RowState.FAILED) 1 else 0
}

enum class IncomingKind { P8, P12, KEYSTORE, APPLE_NOTES, UNKNOWN }
data class Incoming(val name: String, val bytes: ByteArray, val kind: IncomingKind, val certName: String? = null)

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val ctx: Context get() = getApplication()
    private val prefs = Prefs(app)
    private val vault = Vault(app)
    private val json = Json { ignoreUnknownKeys = true }

    var demo by mutableStateOf(false)
        private set

    // MARK: Navigation and messages

    val stack = mutableStateListOf(Screen.HOME)
    val screen: Screen get() = stack.last()
    fun open(s: Screen) { if (stack.last() != s) stack.add(s) }
    fun back(): Boolean = if (stack.size > 1) { stack.removeAt(stack.lastIndex); true } else false

    var message by mutableStateOf<String?>(null)
    fun say(text: String) { message = text }

    // MARK: Settings

    var lockEnabled by mutableStateOf(prefs.bool(Keys.LOCK, true))
        private set
    var secureScreens by mutableStateOf(prefs.bool(Keys.SECURE, true))
        private set
    var debugLog by mutableStateOf(DebugLog.enabled)
        private set

    fun setLock(on: Boolean) { lockEnabled = on; prefs.setBool(Keys.LOCK, on); if (!on) AppLock.locked = false }
    fun setSecure(on: Boolean) { secureScreens = on; prefs.setBool(Keys.SECURE, on) }
    fun changeDebugLog(on: Boolean) { debugLog = on; DebugLog.enabled = on; prefs.setBool(Keys.DEBUG_LOG, on); if (on) DebugLog.log("debug log on") }

    // MARK: Account

    private var token: String? = null
    var account by mutableStateOf<AccountInfo?>(null)
        private set
    var signIn by mutableStateOf<SignIn>(SignIn.Idle)
    var authProblem by mutableStateOf<String?>(null)
        private set
    val canSignInWithGitHub: Boolean get() = BuildConfig.GITHUB_CLIENT_ID.isNotEmpty()
    val signedIn: Boolean get() = account != null && (token != null || demo)
    private var deviceJob: Job? = null

    // MARK: Repos

    var repos by mutableStateOf<List<GhRepo>>(emptyList())
        private set
    var reposLoading by mutableStateOf(false)
        private set
    var reposError by mutableStateOf<String?>(null)
        private set
    var repo by mutableStateOf<String?>(null)
        private set
    var repoPrivate by mutableStateOf<Boolean?>(null)
        private set
    var remote by mutableStateOf<List<RemoteSecret>>(emptyList())
        private set
    var repoLoading by mutableStateOf(false)
        private set
    var repoError by mutableStateOf<String?>(null)
        private set
    var createPrompt by mutableStateOf<CreatePrompt?>(null)
    /** The repo that wasn't found but can be created, kept after the dialog is dismissed so Home can offer it again. */
    var missing by mutableStateOf<CreatePrompt?>(null)
        private set
    private var repoJob: Job? = null
    private var orgs: List<String>? = null

    fun remote(name: String): RemoteSecret? = remote.firstOrNull { it.name == name }

    // MARK: Sections

    var includeAndroid by mutableStateOf(prefs.bool(Keys.INCLUDE_ANDROID, true))
        private set
    var includeAsc by mutableStateOf(prefs.bool(Keys.INCLUDE_ASC, true))
        private set
    var includeDevId by mutableStateOf(prefs.bool(Keys.INCLUDE_DEVID, true))
        private set

    fun include(group: SecretGroup): Boolean = when (group) {
        SecretGroup.ANDROID -> includeAndroid
        SecretGroup.APP_STORE_CONNECT -> includeAsc
        SecretGroup.DEVELOPER_ID -> includeDevId
    }

    fun setInclude(group: SecretGroup, on: Boolean) {
        when (group) {
            SecretGroup.ANDROID -> { includeAndroid = on; prefs.setBool(Keys.INCLUDE_ANDROID, on) }
            SecretGroup.APP_STORE_CONNECT -> { includeAsc = on; prefs.setBool(Keys.INCLUDE_ASC, on) }
            SecretGroup.DEVELOPER_ID -> { includeDevId = on; prefs.setBool(Keys.INCLUDE_DEVID, on) }
        }
    }

    // MARK: Android

    var androidMode by mutableStateOf(AndroidMode.CREATE)
    var keystoreFolder by mutableStateOf<Uri?>(null)
        private set
    var keystoreFolderLabel by mutableStateOf<String?>(null)
        private set
    var alias by mutableStateOf("")
    var password by mutableStateOf(Password.generate())
    var showPassword by mutableStateOf(false)
    var commonName by mutableStateOf("")
    var organization by mutableStateOf(prefs.string(Keys.ORGANIZATION))
        private set
    var saveNotes by mutableStateOf(prefs.bool(Keys.SAVE_NOTES, true))
        private set
    var newKeystoreExists by mutableStateOf(false)
        private set
    var existing by mutableStateOf<PickedKeystore?>(null)
        private set
    var existingStorePassword by mutableStateOf("")
    var existingKeyPassword by mutableStateOf("")
    var existingAlias by mutableStateOf("")
    var existingAliases by mutableStateOf<List<String>>(emptyList())
        private set
    var existingCheck by mutableStateOf<Check?>(null)
        private set
    var checkingExisting by mutableStateOf(false)
        private set
    var notesUsed by mutableStateOf<String?>(null)
        private set
    var record by mutableStateOf<AndroidRecord?>(null)
        private set
    var folderKeystores by mutableStateOf<List<FolderKeystore>?>(null)

    fun updateOrganization(v: String) { organization = v; prefs.setString(Keys.ORGANIZATION, v) }
    fun updateSaveNotes(v: Boolean) { saveNotes = v; prefs.setBool(Keys.SAVE_NOTES, v) }

    // MARK: Apple

    var teamId by mutableStateOf(prefs.string(Keys.TEAM_ID))
        private set
    var keyId by mutableStateOf(prefs.string(Keys.KEY_ID))
        private set
    var issuerId by mutableStateOf(prefs.string(Keys.ISSUER_ID))
        private set
    var stored by mutableStateOf<Map<AppleFile, StoredFile>>(emptyMap())
        private set
    var p12Password by mutableStateOf("")
        private set
    var certs by mutableStateOf<Map<AppleFile, CertInfo>>(emptyMap())
        private set
    var p12Problem by mutableStateOf<String?>(null)
        private set
    var appleFolder by mutableStateOf<Uri?>(null)
        private set
    var appleFolderLabel by mutableStateOf<String?>(null)
        private set
    var appleSaved by mutableStateOf<String?>(null)
        private set
    private var p12Job: Job? = null

    fun updateTeamId(v: String) { teamId = v.trim().uppercase(); prefs.setString(Keys.TEAM_ID, teamId) }
    fun updateKeyId(v: String) { keyId = v.trim().uppercase(); prefs.setString(Keys.KEY_ID, keyId) }
    fun updateIssuerId(v: String) { issuerId = v.trim().lowercase(); prefs.setString(Keys.ISSUER_ID, issuerId) }

    // MARK: Review and incoming files

    var review by mutableStateOf<Review?>(null)
    var incoming by mutableStateOf<Incoming?>(null)
    var vaultLost by mutableStateOf(false)
        private set

    init {
        restore()
    }

    private fun restore() {
        keystoreFolder = prefs.uri(Keys.KEYSTORE_FOLDER)?.takeIf { Folders.stillAllowed(ctx, it) }
        keystoreFolderLabel = keystoreFolder?.let { Folders.label(ctx, it) }
        appleFolder = prefs.uri(Keys.APPLE_FOLDER)?.takeIf { Folders.stillAllowed(ctx, it) }
        appleFolderLabel = appleFolder?.let { Folders.label(ctx, it) }
        token = vault.getString(TOKEN)
        account = if (token != null) prefs.string(Keys.ACCOUNT).takeIf { it.isNotEmpty() }
            ?.let { runCatching { json.decodeFromString(AccountInfo.serializer(), it) }.getOrNull() } else null
        p12Password = vault.getString(P12_PASSWORD).orEmpty()
        refreshStored()
        vaultLost = vault.lostItems
        if (token != null && account != null) {
            prefs.string(Keys.REPO).takeIf { it.isNotEmpty() }?.let { selectRepo(it) }
            refreshAccount()
            refreshRepos()
        } else {
            token = null
            account = null
        }
    }

    // MARK: - Sign-in

    fun connectToken(input: String) {
        val t = input.trim().removePrefix("Bearer ").trim()
        if (t.length < 20 || t.any { it.isWhitespace() }) { signIn = SignIn.Failed("That doesn't look like a GitHub token. Copy the whole thing from GitHub."); return }
        viewModelScope.launch { finishSignIn(t) }
    }

    fun startDeviceSignIn() {
        deviceJob?.cancel()
        deviceJob = viewModelScope.launch {
            signIn = SignIn.Working("Asking GitHub for a code…")
            try {
                val flow = DeviceFlow(BuildConfig.GITHUB_CLIENT_ID)
                val code = io { flow.start("repo") }
                DebugLog.log("sign-in: device code issued")
                signIn = SignIn.Device(code.userCode, code.verificationUri)
                var interval = maxOf(code.intervalSeconds, 5)
                val deadline = SystemClock.elapsedRealtime() + code.expiresInSeconds * 1000L
                while (isActive && SystemClock.elapsedRealtime() < deadline) {
                    delay(interval * 1000L)
                    when (val r = io { flow.poll(code.deviceCode) }) {
                        DeviceFlow.Poll.Pending -> Unit
                        is DeviceFlow.Poll.SlowDown -> interval = r.intervalSeconds
                        is DeviceFlow.Poll.Token -> { finishSignIn(r.token); return@launch }
                        DeviceFlow.Poll.Expired -> { signIn = SignIn.Failed("The code expired. Start again."); return@launch }
                        DeviceFlow.Poll.Denied -> { signIn = SignIn.Failed("Sign-in was cancelled on GitHub."); return@launch }
                        is DeviceFlow.Poll.Failed -> { signIn = SignIn.Failed(r.message); return@launch }
                    }
                }
                if (isActive) signIn = SignIn.Failed("The code expired. Start again.")
            } catch (e: CancellationException) {
                throw e
            } catch (e: GitHubException) {
                signIn = SignIn.Failed(e.message ?: "Sign-in didn't start.")
            } catch (e: IOException) {
                signIn = SignIn.Failed("Couldn't reach GitHub. Check your connection and try again.")
            }
        }
    }

    fun cancelSignIn() {
        deviceJob?.cancel()
        signIn = SignIn.Idle
    }

    private suspend fun finishSignIn(t: String) {
        signIn = SignIn.Working("Checking the sign-in…")
        try {
            val gh = github(t)
            val user = io { gh.user() }
            token = t
            vault.putString(TOKEN, t)
            saveAccount(user.login, user.name, gh.tokenInfo)
            authProblem = null
            signIn = SignIn.Idle
            DebugLog.log("sign-in: signed in (${gh.tokenInfo?.kind})")
            refreshRepos()
            repo?.let { loadRepo() }
        } catch (e: GitHubException) {
            signIn = SignIn.Failed(
                if (e.kind == GitHubException.Kind.UNAUTHORIZED) "GitHub didn't accept that token. Check you copied all of it." else e.message ?: "Sign-in failed.",
            )
        }
    }

    private fun saveAccount(login: String, name: String?, info: TokenInfo?) {
        val a = AccountInfo(login, name, (info?.kind ?: TokenInfo.Kind.OTHER).name, info?.expiresAt?.toString(), info?.scopes ?: emptyList())
        account = a
        prefs.setString(Keys.ACCOUNT, json.encodeToString(AccountInfo.serializer(), a))
    }

    private fun refreshAccount() {
        if (demo) return
        val t = token ?: return
        viewModelScope.launch {
            try {
                val gh = github(t)
                val user = io { gh.user() }
                saveAccount(user.login, user.name, gh.tokenInfo)
                authProblem = null
            } catch (e: GitHubException) {
                noteAuth(e)
            }
        }
    }

    fun signOut() {
        deviceJob?.cancel()
        repoJob?.cancel()
        token = null
        vault.delete(TOKEN)
        prefs.setString(Keys.ACCOUNT, null)
        account = null
        repos = emptyList()
        remote = emptyList()
        authProblem = null
        signIn = SignIn.Idle
        stack.clear(); stack.add(Screen.HOME)
        DebugLog.log("signed out")
    }

    private fun noteAuth(e: GitHubException) {
        if (e.kind == GitHubException.Kind.UNAUTHORIZED) authProblem = e.message
    }

    val tokenExpiresSoon: Long?
        get() {
            val at = account?.expiry ?: return null
            val days = Duration.between(Instant.now(), at).toDays()
            return if (days <= 14) maxOf(days, 0) else null
        }

    // MARK: - Repos

    fun refreshRepos() {
        if (demo) return
        val t = token ?: return
        viewModelScope.launch {
            reposLoading = true
            reposError = null
            try {
                val gh = github(t)
                repos = io { gh.repos() }
                orgs = io { gh.orgs() }
            } catch (e: GitHubException) {
                reposError = e.message
                noteAuth(e)
            } finally {
                reposLoading = false
            }
        }
    }

    /** From the picker: a repo from the list, or anything typed or pasted (owner/name or a GitHub address). */
    fun chooseRepo(input: String) {
        val name = Repo.normalize(input)
        if (name == null) { say("“${input.trim()}” isn't a repo. Use owner/name, like au12/Siphon."); return }
        if (screen == Screen.REPOS) back()
        selectRepo(name)
    }

    private fun selectRepo(name: String) {
        val changed = repo?.lowercase() != name.lowercase()
        repo = name
        prefs.setString(Keys.REPO, name)
        if (changed) {
            remote = emptyList()
            repoPrivate = null
            applyRepoDefaults(name)
        }
        loadRepo()
    }

    fun loadRepo() {
        val name = repo ?: return
        if (demo) return
        val t = token ?: return
        repoJob?.cancel()
        repoJob = viewModelScope.launch {
            repoLoading = true
            repoError = null
            missing = null
            try {
                val gh = github(t)
                val info = io { gh.repo(name) }
                if (info == null) {
                    remote = emptyList()
                    repoPrivate = null
                    val owner = Repo.owner(name)
                    val mine = owner.equals(account?.login, ignoreCase = true)
                    val org = !mine && (orgs ?: io { gh.orgs() }.also { orgs = it }).any { it.equals(owner, ignoreCase = true) }
                    if (mine || org) {
                        repoError = "$name isn't on GitHub yet."
                        missing = CreatePrompt(name, isOrg = org, private = prefs.bool(Keys.NEW_REPO_PRIVATE, false))
                        createPrompt = missing
                    } else {
                        repoError = "Can't see $name. It doesn't exist, or this sign-in doesn't include it."
                    }
                    return@launch
                }
                if (info.fullName != name) { repo = info.fullName; prefs.setString(Keys.REPO, info.fullName) }
                repoPrivate = info.isPrivate
                remote = io { gh.secrets(info.fullName) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: GitHubException) {
                repoError = e.message
                noteAuth(e)
            } finally {
                repoLoading = false
            }
        }
    }

    fun setCreatePrivate(private: Boolean) { createPrompt = createPrompt?.copy(private = private) }
    fun offerCreate() { createPrompt = missing }

    fun createRepo() {
        val p = createPrompt ?: return
        val t = token ?: return
        createPrompt = p.copy(working = true, error = null)
        prefs.setBool(Keys.NEW_REPO_PRIVATE, p.private)
        viewModelScope.launch {
            try {
                val made = io { github(t).createRepo(Repo.owner(p.repo), Repo.shortName(p.repo), p.private, p.isOrg) }
                DebugLog.log("created repo (${if (p.private) "private" else "public"})")
                createPrompt = null
                missing = null
                repoError = null
                repos = listOf(made) + repos.filterNot { it.fullName.equals(made.fullName, ignoreCase = true) }
                say("Created ${made.fullName}.")
                repo = made.fullName
                prefs.setString(Keys.REPO, made.fullName)
                repoPrivate = made.isPrivate
                remote = emptyList()
            } catch (e: GitHubException) {
                createPrompt = p.copy(working = false, error = e.message)
            }
        }
    }

    // MARK: - Android

    /** New repo picked: fill alias and names from it, and bring back the keystore Bitting set up for it before. */
    private fun applyRepoDefaults(name: String) {
        if (demo) return
        alias = Keystores.defaultAlias(name)
        commonName = Repo.shortName(name)
        password = Password.generate()
        showPassword = false
        clearExisting()
        record = loadRecord(name)
        val rec = record
        if (rec != null) {
            val bytes = runCatching { Base64.getDecoder().decode(rec.keystore) }.getOrNull()
            if (bytes != null) {
                androidMode = AndroidMode.EXISTING
                existing = PickedKeystore(rec.fileName, bytes, "Saved in Bitting", Keystores.detect(bytes))
                existingStorePassword = rec.storePassword
                existingKeyPassword = rec.keyPassword
                existingAlias = rec.alias
                existingAliases = listOf(rec.alias)
                existingCheck = Check("Bitting set this up for $name" + (rec.created?.let { " on ${friendlyDate(it)}" } ?: "") + ".", true)
            }
        } else {
            androidMode = AndroidMode.CREATE
        }
        refreshNewKeystoreExists()
    }

    private fun clearExisting() {
        existing = null
        existingStorePassword = ""
        existingKeyPassword = ""
        existingAlias = ""
        existingAliases = emptyList()
        existingCheck = null
        notesUsed = null
    }

    fun chooseKeystoreFolder(uri: Uri) {
        Folders.keep(ctx, uri)
        keystoreFolder = uri
        keystoreFolderLabel = Folders.label(ctx, uri)
        prefs.setUri(Keys.KEYSTORE_FOLDER, uri)
        refreshNewKeystoreExists()
    }

    fun refreshNewKeystoreExists() {
        val folder = keystoreFolder
        val r = repo
        if (demo || folder == null || r == null) { newKeystoreExists = false; return }
        viewModelScope.launch {
            newKeystoreExists = runCatching { io { Folders.find(ctx, folder, Keystores.defaultFileName(r)) != null } }.getOrDefault(false)
        }
    }

    /** The keystores in the keystore folder, each with its notes file read if there is one. */
    fun loadFolderKeystores() {
        val folder = keystoreFolder ?: return
        folderKeystores = null
        viewModelScope.launch {
            folderKeystores = try {
                io {
                    val files = Folders.list(ctx, folder)
                    files.filter { Keystores.looksLikeKeystoreName(it.name.orEmpty()) }.map { f ->
                        val notesName = Keystores.notesFileName(f.name.orEmpty())
                        val notes = files.firstOrNull { it.name == notesName }?.let { n ->
                            runCatching { KeystoreNotes.parse(Folders.read(ctx, n.uri).toString(Charsets.UTF_8)) }.getOrNull()
                        }
                        FolderKeystore(f.name.orEmpty(), f.uri, notes)
                    }.sortedBy { it.name.lowercase() }
                }
            } catch (e: Exception) {
                say("Couldn't read that folder: ${e.message}")
                emptyList()
            }
        }
    }

    fun pickFolderKeystore(item: FolderKeystore) {
        viewModelScope.launch {
            try {
                val bytes = io { Folders.read(ctx, item.uri) }
                useKeystore(item.name, bytes, "From ${keystoreFolderLabel ?: "the keystore folder"}", item.notes)
            } catch (e: Exception) {
                say("Couldn't open ${item.name}: ${e.message}")
            }
        }
    }

    fun pickKeystoreFile(uri: Uri) {
        viewModelScope.launch {
            try {
                val name = io { Folders.displayName(ctx, uri) } ?: "keystore"
                val bytes = io { Folders.read(ctx, uri) }
                useKeystore(name, bytes, "Picked file", null)
            } catch (e: Exception) {
                say("Couldn't open that file: ${e.message}")
            }
        }
    }

    /** Switch to the keystore already at the save location instead of making (and refusing to overwrite) one. */
    fun useKeystoreAtSaveLocation() {
        val folder = keystoreFolder ?: return
        val r = repo ?: return
        viewModelScope.launch {
            val name = Keystores.defaultFileName(r)
            try {
                val (bytes, notes) = io {
                    val f = Folders.find(ctx, folder, name) ?: throw IOException("$name isn't there any more.")
                    val n = Folders.find(ctx, folder, Keystores.notesFileName(name))?.let { KeystoreNotes.parse(Folders.read(ctx, it.uri).toString(Charsets.UTF_8)) }
                    Folders.read(ctx, f.uri) to n
                }
                useKeystore(name, bytes, "From ${keystoreFolderLabel ?: "the keystore folder"}", notes)
            } catch (e: Exception) {
                say(e.message ?: "Couldn't open $name.")
            }
        }
    }

    private fun useKeystore(name: String, bytes: ByteArray, from: String, notes: KeystoreNotes.Parsed?) {
        val type = Keystores.detect(bytes)
        if (type == KeystoreType.UNKNOWN) { say("$name isn't a keystore Bitting can read (PKCS12 or JKS)."); return }
        androidMode = AndroidMode.EXISTING
        existing = PickedKeystore(name, bytes, from, type)
        existingAliases = emptyList()
        existingCheck = null
        notesUsed = null
        if (notes != null) {
            existingAlias = notes.alias.orEmpty()
            existingStorePassword = notes.storePassword.orEmpty()
            existingKeyPassword = notes.keyPassword.orEmpty()
            notesUsed = Keystores.notesFileName(name)
        } else if (existing?.name != name) {
            existingStorePassword = ""
            existingKeyPassword = ""
        }
        if (existingStorePassword.isNotEmpty()) checkExisting()
    }

    fun checkExisting() {
        val ks = existing ?: return
        if (existingStorePassword.isEmpty()) { existingCheck = Check("Enter the keystore password, then check it.", false); return }
        checkingExisting = true
        viewModelScope.launch {
            try {
                val storePw = existingStorePassword
                when (val r = io { Keystores.check(ks.bytes, storePw) }) {
                    is Keystores.Check.Ok -> {
                        existingAliases = r.keyAliases
                        if (r.keyAliases.isEmpty()) {
                            existingCheck = Check("The password is right, but there's no key in this keystore.", false)
                            return@launch
                        }
                        if (existingAlias !in r.keyAliases) existingAlias = r.keyAliases.first()
                        if (existingKeyPassword.isEmpty()) existingKeyPassword = storePw
                        val keyOk = io { Keystores.checkKeyPassword(ks.bytes, existingAlias, storePw, existingKeyPassword) }
                        existingCheck = when (keyOk) {
                            false -> Check("The keystore password is right, but the key password doesn't open “$existingAlias”.", false)
                            else -> Check(
                                if (r.keyAliases.size == 1) "Password is right. Key: ${r.keyAliases[0]}." else "Password is right. ${r.keyAliases.size} keys; pick one.",
                                true,
                            )
                        }
                    }
                    Keystores.Check.WrongPassword -> { existingAliases = emptyList(); existingCheck = Check("Wrong keystore password.", false) }
                    is Keystores.Check.Failed -> { existingAliases = emptyList(); existingCheck = Check(r.message, false) }
                }
            } finally {
                checkingExisting = false
            }
        }
    }

    fun regeneratePassword() { password = Password.generate() }
    fun invalidateCheck() { existingCheck = null }

    fun copyToClipboard(label: String, text: String, sensitive: Boolean = true) {
        val cm = ctx.getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText(label, text)
        if (sensitive) {
            clip.description.extras = PersistableBundle().apply {
                putBoolean(if (Build.VERSION.SDK_INT >= 33) ClipDescription.EXTRA_IS_SENSITIVE else "android.content.extra.IS_SENSITIVE", true)
            }
        }
        cm.setPrimaryClip(clip)
        if (Build.VERSION.SDK_INT < 33) say("$label copied.")
        if (sensitive) viewModelScope.launch {
            delay(60_000)
            val current = cm.primaryClip?.getItemAt(0)?.text?.toString()
            if (current == text) runCatching { cm.clearPrimaryClip() }
        }
    }

    private fun recordName(repo: String): String {
        val h = MessageDigest.getInstance("SHA-256").digest(repo.lowercase().toByteArray()).joinToString("") { "%02x".format(it) }
        return "android.${h.take(24)}"
    }

    private fun loadRecord(repo: String): AndroidRecord? =
        vault.getString(recordName(repo))?.let { runCatching { json.decodeFromString(AndroidRecord.serializer(), it) }.getOrNull() }

    private fun saveRecord(r: AndroidRecord) {
        vault.putString(recordName(r.repo), json.encodeToString(AndroidRecord.serializer(), r))
        if (r.repo.equals(repo, ignoreCase = true)) record = r
    }

    fun forgetRecord() {
        val r = repo ?: return
        vault.delete(recordName(r))
        record = null
        clearExisting()
        androidMode = AndroidMode.CREATE
        say("Bitting forgot the keystore for $r. The file in your folder is untouched.")
    }

    val savedKeystoreCount: Int get() = vault.names("android.").size

    // MARK: - Apple files

    fun refreshStored() {
        if (demo) return
        stored = AppleFile.entries.mapNotNull { f ->
            vault.get(f.vaultName)?.let { bytes -> f to StoredFile(prefs.string("${f.vaultName}.name", f.backupName ?: "AuthKey.p8"), bytes.size) }
        }.toMap()
        inspectP12s()
    }

    fun importApple(file: AppleFile, uri: Uri) {
        viewModelScope.launch {
            try {
                val name = io { Folders.displayName(ctx, uri) } ?: "file.${file.ext}"
                val bytes = io { Folders.read(ctx, uri) }
                storeApple(file, name, bytes)
            } catch (e: Exception) {
                say("Couldn't import that file: ${e.message}")
            }
        }
    }

    /** Validates and keeps an Apple file in the vault. Returns true when it was stored. */
    private fun storeApple(file: AppleFile, name: String, bytes: ByteArray, quiet: Boolean = false): Boolean {
        when (file) {
            AppleFile.P8 -> if (!AppleIds.looksLikeP8(bytes)) { say("$name isn't an App Store Connect .p8 key."); return false }
            else -> if (Keystores.detect(bytes) != KeystoreType.PKCS12) { say("$name isn't a .p12 certificate."); return false }
        }
        vault.put(file.vaultName, bytes)
        prefs.setString("${file.vaultName}.name", name)
        if (file == AppleFile.P8) AppleIds.keyIdFromFileName(name)?.let { updateKeyId(it) }
        DebugLog.log("stored ${file.name} (${bytes.size} bytes)")
        refreshStored()
        if (!quiet) {
            say("Imported $name. It's kept encrypted in Bitting; your original is untouched.")
            if (appleFolder != null) saveAppleCopies(quiet = true)
        }
        return true
    }

    fun removeApple(file: AppleFile) {
        vault.delete(file.vaultName)
        prefs.setString("${file.vaultName}.name", null)
        refreshStored()
    }

    fun updateP12Password(v: String) {
        p12Password = v
        if (demo) return
        p12Job?.cancel()
        p12Job = viewModelScope.launch {
            delay(350)
            vault.putString(P12_PASSWORD, v)
            inspectP12s()
        }
    }

    fun inspectP12s() {
        if (demo) return
        val pw = p12Password
        viewModelScope.launch {
            val found = mutableMapOf<AppleFile, CertInfo>()
            var problem: String? = null
            for (f in listOf(AppleFile.APP_P12, AppleFile.INSTALLER_P12)) {
                val bytes = vault.get(f.vaultName) ?: continue
                if (pw.isEmpty()) { problem = "Enter the .p12 password."; break }
                when (val r = io { P12.inspect(bytes, pw) }) {
                    is P12.Result.Ok -> {
                        found[f] = CertInfo(r.commonName, r.notAfter)
                        val parsed = AppleIds.parseDeveloperIdName(r.commonName)
                        val want = if (f == AppleFile.APP_P12) AppleIds.DeveloperIdName.Kind.APPLICATION else AppleIds.DeveloperIdName.Kind.INSTALLER
                        if (parsed?.kind != want) problem = "The ${want.label.lowercase()} file holds “${r.commonName}”, not a Developer ID ${want.label} certificate."
                        if (parsed != null && teamId.isEmpty()) updateTeamId(parsed.teamId)
                        if (r.notAfter.isBefore(Instant.now())) problem = "“${r.commonName}” expired on ${friendlyDate(r.notAfter.toString().take(10))}."
                    }
                    P12.Result.WrongPassword -> { problem = "Wrong password for the ${if (f == AppleFile.APP_P12) "Application" else "Installer"} certificate."; break }
                    is P12.Result.Failed -> { problem = r.message; break }
                }
            }
            certs = found
            p12Problem = problem
        }
    }

    fun chooseAppleFolder(uri: Uri) {
        Folders.keep(ctx, uri)
        appleFolder = uri
        appleFolderLabel = Folders.label(ctx, uri)
        prefs.setUri(Keys.APPLE_FOLDER, uri)
        saveAppleCopies(quiet = false)
    }

    /** Copies the .p8 and .p12 files plus `Apple signing.txt` (IDs, no password) into the Apple backup folder. */
    fun saveAppleCopies(quiet: Boolean) {
        val folder = appleFolder ?: return
        if (demo) return
        viewModelScope.launch {
            try {
                val names = io {
                    val out = mutableListOf<String>()
                    for (f in AppleFile.entries) {
                        val bytes = vault.get(f.vaultName) ?: continue
                        val name = f.backupName ?: prefs.string("${f.vaultName}.name", "AuthKey.p8")
                        out += Folders.write(ctx, folder, name, if (f == AppleFile.P8) "application/octet-stream" else "application/x-pkcs12", bytes, replace = true)
                    }
                    Folders.write(ctx, folder, AppleNotes.FILE_NAME, "text/plain",
                        AppleNotes.text(teamId, keyId, issuerId, out).toByteArray(), replace = true)
                    out
                }
                appleSaved = "Saved ${names.size} file${if (names.size == 1) "" else "s"} and notes to ${appleFolderLabel}."
                if (!quiet) say(appleSaved!!)
            } catch (e: Exception) {
                appleSaved = null
                say("Couldn't save the Apple files: ${e.message}")
            }
        }
    }

    /**
     * Reads a backup folder written by this app or the Mac app: the newest AuthKey_*.p8, the two Developer ID .p12
     * files and the IDs from `Apple signing.txt`.
     */
    fun restoreFromFolder(uri: Uri) {
        Folders.keep(ctx, uri)
        viewModelScope.launch {
            try {
                val files = io { Folders.list(ctx, uri) }
                var restored = 0
                files.filter { it.name.orEmpty().let { n -> n.startsWith("AuthKey_") && n.endsWith(".p8", true) } }
                    .maxByOrNull { it.lastModified() }?.let { f -> if (storeApple(AppleFile.P8, f.name!!, io { Folders.read(ctx, f.uri) }, quiet = true)) restored++ }
                for (file in listOf(AppleFile.APP_P12, AppleFile.INSTALLER_P12)) {
                    files.firstOrNull { it.name.equals(file.backupName, ignoreCase = true) }
                        ?.let { f -> if (storeApple(file, f.name!!, io { Folders.read(ctx, f.uri) }, quiet = true)) restored++ }
                }
                var ids = false
                files.firstOrNull { it.name.equals(AppleNotes.FILE_NAME, ignoreCase = true) }?.let { f ->
                    val p = AppleNotes.parse(io { Folders.read(ctx, f.uri) }.toString(Charsets.UTF_8))
                    p.teamId?.let { updateTeamId(it); ids = true }
                    p.keyId?.let { updateKeyId(it); ids = true }
                    p.issuerId?.let { updateIssuerId(it); ids = true }
                }
                say(when {
                    restored == 0 && !ids -> "No Apple files found in that folder."
                    else -> "Restored $restored file${if (restored == 1) "" else "s"}" + (if (ids) " and the IDs" else "") + "." +
                        if (stored.containsKey(AppleFile.APP_P12) && p12Password.isEmpty()) " Enter the .p12 password." else ""
                })
            } catch (e: Exception) {
                say("Couldn't read that folder: ${e.message}")
            }
        }
    }

    // MARK: - Files opened from other apps

    fun receiveFile(name: String, bytes: ByteArray) {
        val type = Keystores.detect(bytes)
        val kind = when {
            name.endsWith(".p8", ignoreCase = true) || AppleIds.looksLikeP8(bytes) -> IncomingKind.P8
            name.equals(AppleNotes.FILE_NAME, ignoreCase = true) -> IncomingKind.APPLE_NOTES
            type == KeystoreType.JKS || type == KeystoreType.JCEKS -> IncomingKind.KEYSTORE
            name.endsWith(".jks", true) || name.endsWith(".keystore", true) -> IncomingKind.KEYSTORE
            type == KeystoreType.PKCS12 -> IncomingKind.P12
            else -> IncomingKind.UNKNOWN
        }
        val cert = if (kind == IncomingKind.P12 && p12Password.isNotEmpty()) (P12.inspect(bytes, p12Password) as? P12.Result.Ok)?.commonName else null
        incoming = Incoming(name, bytes, kind, cert)
        DebugLog.log("received a file to import (${kind.name})")
    }

    fun acceptIncoming(asFile: AppleFile?) {
        val i = incoming ?: return
        incoming = null
        when {
            asFile != null -> storeApple(asFile, i.name, i.bytes)
            i.kind == IncomingKind.APPLE_NOTES -> {
                val p = AppleNotes.parse(i.bytes.toString(Charsets.UTF_8))
                p.teamId?.let(::updateTeamId); p.keyId?.let(::updateKeyId); p.issuerId?.let(::updateIssuerId)
                say("Filled in the Apple IDs.")
            }
            else -> {
                if (repo == null) { say("Choose a repo first, then open the keystore again."); return }
                useKeystore(i.name, i.bytes, "Opened from another app", null)
                open(Screen.ANDROID)
            }
        }
    }

    // MARK: - What's missing, and the plan

    fun problems(group: SecretGroup): List<String> {
        val out = mutableListOf<String>()
        when (group) {
            SecretGroup.ANDROID -> when (androidMode) {
                AndroidMode.CREATE -> {
                    if (keystoreFolder == null) out += "Choose where to save the keystore"
                    if (alias.isBlank()) out += "Enter a key alias"
                    if (password.length < 6) out += "The keystore password needs 6+ characters"
                    if (newKeystoreExists) out += "${repo?.let(Keystores::defaultFileName) ?: "That keystore"} is already in the folder"
                }
                AndroidMode.EXISTING -> {
                    if (existing == null) out += "Choose the keystore"
                    else if (existingStorePassword.isEmpty()) out += "Enter the keystore password"
                    else if (existingCheck?.ok != true) out += "Check the keystore password"
                }
            }
            SecretGroup.APP_STORE_CONNECT -> {
                if (!AppleIds.isTeamId(teamId)) out += "Enter the Team ID"
                if (!AppleIds.isKeyId(keyId)) out += "Enter the API key ID"
                if (!AppleIds.isIssuerId(issuerId)) out += "Enter the Issuer ID"
                if (!stored.containsKey(AppleFile.P8)) out += "Import the .p8 key"
            }
            SecretGroup.DEVELOPER_ID -> {
                if (!stored.containsKey(AppleFile.APP_P12)) out += "Import the Application .p12"
                if (!stored.containsKey(AppleFile.INSTALLER_P12)) out += "Import the Installer .p12"
                if (p12Password.isEmpty()) out += "Enter the .p12 password"
                else p12Problem?.let { out += it }
            }
        }
        return out
    }

    val problems: List<String>
        get() {
            val out = mutableListOf<String>()
            if (repo == null) out += "Choose a repo"
            else if (repoError != null) out += repoError!!
            if (!includeAndroid && !includeAsc && !includeDevId) out += "Turn on at least one section"
            for (g in SecretGroup.entries) if (include(g)) out += problems(g)
            return out
        }

    private fun values(): List<Pair<SecretSpec, SecretValue>> {
        val v = mutableListOf<Pair<SecretSpec, SecretValue>>()
        if (includeAndroid) when (androidMode) {
            AndroidMode.CREATE -> repo?.let { r ->
                v += SecretCatalog.androidKeystore to SecretValue.File(Keystores.defaultFileName(r), ByteArray(0))
                v += SecretCatalog.androidStorePassword to SecretValue.Text(password)
                v += SecretCatalog.androidAlias to SecretValue.Text(alias.trim())
                v += SecretCatalog.androidKeyPassword to SecretValue.Text(password)
            }
            AndroidMode.EXISTING -> existing?.let { ks ->
                v += SecretCatalog.androidKeystore to SecretValue.File(ks.name, ks.bytes)
                v += SecretCatalog.androidStorePassword to SecretValue.Text(existingStorePassword)
                v += SecretCatalog.androidAlias to SecretValue.Text(existingAlias)
                v += SecretCatalog.androidKeyPassword to SecretValue.Text(existingKeyPassword.ifEmpty { existingStorePassword })
            }
        }
        if (includeAsc) {
            v += SecretCatalog.appleTeamId to SecretValue.Text(teamId)
            v += SecretCatalog.appleKeyId to SecretValue.Text(keyId)
            v += SecretCatalog.appleIssuerId to SecretValue.Text(issuerId.lowercase())
            v += SecretCatalog.appleKeyP8 to SecretValue.File(stored[AppleFile.P8]?.name ?: "AuthKey.p8", appleBytes(AppleFile.P8))
        }
        if (includeDevId) {
            v += SecretCatalog.devIdApp to SecretValue.File("DeveloperID-Application.p12", appleBytes(AppleFile.APP_P12))
            v += SecretCatalog.devIdInstaller to SecretValue.File("DeveloperID-Installer.p12", appleBytes(AppleFile.INSTALLER_P12))
            v += SecretCatalog.devIdPassword to SecretValue.Text(p12Password)
        }
        return v
    }

    private fun appleBytes(f: AppleFile): ByteArray = if (demo) ByteArray(64) { it.toByte() } else vault.get(f.vaultName) ?: ByteArray(0)

    val readyCount: Int get() = if (repo == null) 0 else values().size
    val replacingCount: Int get() = plan(values(), remote).count { it.replacesExisting }

    /** Making a new keystore for a repo that already has one would change the app's signing key. */
    val wouldReplaceKeystore: Boolean
        get() = includeAndroid && androidMode == AndroidMode.CREATE && remote(SecretCatalog.androidKeystore.name) != null

    fun startReview() {
        val r = repo ?: return
        if (problems.isNotEmpty()) return
        val planned = plan(values(), remote)
        val newKs = if (includeAndroid && androidMode == AndroidMode.CREATE) Keystores.defaultFileName(r) else null
        review = Review(r, planned, newKs, wouldReplaceKeystore, states = planned.associate { it.spec.name to RowState.WAITING })
    }

    fun closeReview() { if (review?.running != true) review = null }

    private fun updateReview(f: (Review) -> Review) { review?.let { review = f(it) } }

    fun runReview() {
        val r = review ?: return
        if (r.running || r.finished) return
        review = r.copy(running = true)
        viewModelScope.launch {
            if (demo) {
                if (r.newKeystore != null) { updateReview { it.copy(keystoreState = RowState.RUNNING) }; delay(900); updateReview { it.copy(keystoreState = RowState.DONE) } }
                for (s in r.secrets) {
                    updateReview { it.copy(states = it.states + (s.spec.name to RowState.RUNNING)) }
                    delay(140)
                    updateReview { it.copy(states = it.states + (s.spec.name to RowState.DONE)) }
                }
                updateReview { it.copy(running = false, finished = true) }
                return@launch
            }
            val t = token ?: return@launch
            val gh = github(t)
            var secrets = r.secrets
            if (r.newKeystore != null) {
                updateReview { it.copy(keystoreState = RowState.RUNNING) }
                val made = try {
                    io { makeAndSaveKeystore(r.repo) }
                } catch (e: Exception) {
                    DebugLog.log("keystore not made: ${e.javaClass.simpleName}: ${e.message}")
                    updateReview {
                        it.copy(keystoreState = RowState.FAILED, errors = it.errors + ("keystore" to (e.message ?: "Couldn't make the keystore.")),
                            error = "The keystore wasn't made, so nothing was sent to GitHub.", running = false, finished = true)
                    }
                    return@launch
                }
                secrets = secrets.map { if (it.spec == SecretCatalog.androidKeystore) it.copy(value = SecretValue.File(made.first, made.second)) else it }
                updateReview { it.copy(keystoreState = RowState.DONE) }
            }
            val key = try {
                io { gh.publicKey(r.repo) }
            } catch (e: GitHubException) {
                noteAuth(e)
                updateReview {
                    it.copy(states = it.states.mapValues { RowState.FAILED }, errors = it.secrets.associate { s -> s.spec.name to (e.message ?: "Failed") },
                        error = e.message, running = false, finished = true)
                }
                return@launch
            }
            for (s in secrets) {
                updateReview { it.copy(states = it.states + (s.spec.name to RowState.RUNNING)) }
                try {
                    val payload = s.value.payload()
                    io { gh.setSecret(r.repo, s.spec.name, payload, key) }
                    payload.fill(0)
                    updateReview { it.copy(states = it.states + (s.spec.name to RowState.DONE)) }
                } catch (e: Exception) {
                    if (e is GitHubException) noteAuth(e)
                    updateReview { it.copy(states = it.states + (s.spec.name to RowState.FAILED), errors = it.errors + (s.spec.name to (e.message ?: "Failed"))) }
                }
            }
            updateReview { it.copy(running = false, finished = true) }
            val ok = review?.failures == 0
            DebugLog.log("set ${secrets.size} secrets, ${review?.failures ?: 0} failed")
            if (ok && includeAndroid && androidMode == AndroidMode.EXISTING) existing?.let { ks ->
                saveRecord(AndroidRecord(r.repo, ks.name, Base64.getEncoder().encodeToString(ks.bytes), existingAlias, existingStorePassword,
                    existingKeyPassword.ifEmpty { existingStorePassword }, record?.created ?: LocalDate.now().toString(), keystoreFolderLabel))
            }
            if (appleFolder != null && (includeAsc || includeDevId)) saveAppleCopies(quiet = true)
            if (r.newKeystore != null) applyRepoDefaults(r.repo)
            loadRepo()
        }
    }

    /**
     * Makes the keystore, proves it opens, saves it and its notes file to the keystore folder, and remembers it for
     * this repo. Never overwrites a file; nothing goes to GitHub unless all of that worked.
     */
    private fun makeAndSaveKeystore(repo: String): Pair<String, ByteArray> {
        val folder = keystoreFolder ?: throw IOException("Choose where to save the keystore first.")
        val fileName = Keystores.defaultFileName(repo)
        if (Folders.find(ctx, folder, fileName) != null) throw IOException("$fileName is already in that folder. Bitting never overwrites a keystore.")
        val pw = password
        val a = alias.trim()
        val bytes = Keystores.generate(Keystores.NewKey(a, pw, commonName.ifBlank { Repo.shortName(repo) }, organization.trim()))
        if (Keystores.check(bytes, pw) !is Keystores.Check.Ok) throw IOException("The new keystore didn't open with its password.")
        val written = Folders.write(ctx, folder, fileName, "application/octet-stream", bytes, replace = false)
        if (saveNotes) runCatching {
            Folders.write(ctx, folder, Keystores.notesFileName(written), "text/plain", KeystoreNotes.text(repo, written, a, pw).toByteArray(), replace = true)
        }.onFailure { DebugLog.log("notes file not written: ${it.message}") }
        saveRecord(AndroidRecord(repo, written, Base64.getEncoder().encodeToString(bytes), a, pw, pw, LocalDate.now().toString(), keystoreFolderLabel))
        DebugLog.log("made and saved a keystore (${bytes.size} bytes)")
        return written to bytes
    }

    // MARK: - Settings: wipe

    fun deleteEverything() {
        vault.clear()
        for (f in AppleFile.entries) prefs.setString("${f.vaultName}.name", null)
        p12Password = ""
        record = null
        clearExisting()
        refreshStored()
        signOut()
        say("Everything Bitting stored on this phone is gone. Files in your folders are untouched.")
    }

    // MARK: - Helpers

    private fun github(t: String) = GitHub(t, userAgent = "Bitting-Android/${BuildConfig.VERSION_NAME}", log = DebugLog::log)

    private suspend fun <T> io(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    fun friendlyDate(iso: String): String = runCatching {
        val d = LocalDate.parse(iso.take(10))
        d.format(java.time.format.DateTimeFormatter.ofPattern(if (d.year == LocalDate.now().year) "MMM d" else "MMM d, yyyy"))
    }.getOrDefault(iso)

    // MARK: - Demo (debug builds only; screenshots and the emulator UI test)

    fun enterDemo() {
        if (!BuildConfig.DEBUG) return
        demo = true
        token = null
        account = AccountInfo("au12", "Adam", TokenInfo.Kind.FINE_GRAINED.name, null)
        repos = listOf(
            GhRepo("au12/Siphon", pushedAt = Instant.now().minusSeconds(3600).toString()),
            GhRepo("au12/bitting", pushedAt = Instant.now().minusSeconds(7200).toString()),
            GhRepo("au12/Tidepool", pushedAt = Instant.now().minusSeconds(86400 * 2).toString()),
            GhRepo("au12/DogEar", pushedAt = Instant.now().minusSeconds(86400 * 3).toString()),
            GhRepo("au12/Fond", pushedAt = Instant.now().minusSeconds(86400 * 6).toString()),
            GhRepo("au12/Hyperfocal", isPrivate = true, pushedAt = Instant.now().minusSeconds(86400 * 9).toString()),
        )
        repo = "au12/Siphon"
        repoPrivate = false
        val old = Instant.now().minusSeconds(86400 * 3)
        remote = listOf(RemoteSecret("APPLE_TEAM_ID", old), RemoteSecret("APPLE_API_KEY_ID", old))
        includeAndroid = true; includeAsc = true; includeDevId = true
        androidMode = AndroidMode.CREATE
        keystoreFolder = Uri.parse("content://demo/tree/signing-android")
        keystoreFolderLabel = "Documents/Signing/Android"
        appleFolder = Uri.parse("content://demo/tree/signing-apple")
        appleFolderLabel = "Documents/Signing/Apple"
        appleSaved = "Saved 3 files and notes to Documents/Signing/Apple."
        alias = "siphon"; commonName = "Siphon"; organization = "au12"
        password = "Rk7mQx2VhTn9pWc4ZsLb8YdFgJ3e"
        teamId = "ABCDE12345"; keyId = "2X9R4HXF34"; issuerId = "69a6de7e-1a2b-47e3-e053-5b8c7c11a4d1"
        stored = mapOf(
            AppleFile.P8 to StoredFile("AuthKey_2X9R4HXF34.p8", 257),
            AppleFile.APP_P12 to StoredFile("DeveloperID-Application.p12", 3187),
            AppleFile.INSTALLER_P12 to StoredFile("DeveloperID-Installer.p12", 3171),
        )
        p12Password = "demo-password"
        val expires = Instant.now().plusSeconds(86400L * 365 * 4)
        certs = mapOf(
            AppleFile.APP_P12 to CertInfo("Developer ID Application: Example Dev (ABCDE12345)", expires),
            AppleFile.INSTALLER_P12 to CertInfo("Developer ID Installer: Example Dev (ABCDE12345)", expires),
        )
        p12Problem = null
        repoError = null
        authProblem = null
        // Shown as they are by default; demo mode doesn't enforce them (screenshots need an unlocked, capturable window).
        lockEnabled = true
        secureScreens = true
        AppLock.locked = false
        stack.clear(); stack.add(Screen.HOME)
    }

    companion object {
        private const val TOKEN = "github.token"
        private const val P12_PASSWORD = "apple.p12password"
    }
}
