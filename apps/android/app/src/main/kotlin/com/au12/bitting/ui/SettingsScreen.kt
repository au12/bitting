@file:OptIn(ExperimentalMaterial3Api::class)

package com.au12.bitting.ui

import android.app.KeyguardManager
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.au12.bitting.AppViewModel
import com.au12.bitting.AppleFile
import com.au12.bitting.BuildConfig
import com.au12.bitting.core.TokenInfo
import com.au12.bitting.data.DebugLog

@Composable
fun SettingsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val keystorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::chooseKeystoreFolder) }
    val applePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::chooseAppleFolder) }
    var confirmWipe by remember { mutableStateOf(false) }
    var confirmSignOut by remember { mutableStateOf(false) }
    var showLicences by remember { mutableStateOf(false) }
    var logSize by remember { mutableStateOf(DebugLog.size()) }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BarTitle("Settings", onBack = { vm.back() }) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            val a = vm.account
            SectionLabel("GitHub")
            Group {
                val kind = a?.tokenKind ?: TokenInfo.Kind.OTHER
                val expiry = a?.expiry?.let { "expires ${vm.friendlyDate(it.toString())}" } ?: if (kind == TokenInfo.Kind.FINE_GRAINED || kind == TokenInfo.Kind.CLASSIC) "doesn't expire" else null
                ItemRow(
                    title = a?.let { it.name?.let { n -> "$n (${it.login})" } ?: it.login } ?: "Not signed in",
                    subtitle = listOfNotNull(kind.label, expiry, a?.scopes?.takeIf { it.isNotEmpty() }?.joinToString(", ", prefix = "scopes: ")).joinToString(" · "),
                    icon = Icons.Filled.Person,
                )
                RowDivider()
                ItemRow(
                    "Manage access on GitHub",
                    if (kind == TokenInfo.Kind.OAUTH) "Authorized OAuth apps" else "Your fine-grained tokens",
                    icon = BIcons.OpenInNew,
                    onClick = {
                        openUrl(context, if (kind == TokenInfo.Kind.OAUTH) "https://github.com/settings/applications" else "https://github.com/settings/personal-access-tokens")
                    },
                )
                RowDivider()
                ItemRow("Sign out", "Removes the sign-in from this phone", icon = Icons.AutoMirrored.Filled.ExitToApp, onClick = { confirmSignOut = true })
            }

            SectionLabel("Folders")
            Group {
                FolderRow("Keystores", vm.keystoreFolderLabel, "Not chosen yet") { keystorePicker.launch(vm.keystoreFolder) }
                RowDivider()
                FolderRow("Apple backup", vm.appleFolderLabel, "Not chosen yet") { applePicker.launch(vm.appleFolder) }
            }

            SectionLabel("Security")
            Group {
                ToggleRow(
                    "Unlock with fingerprint, face or screen lock", "When Bitting opens, and after 3 minutes away",
                    vm.lockEnabled,
                    { on ->
                        val secure = context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
                        if (on && !secure) vm.say("Set a screen lock on the phone first, then turn this on.") else vm.setLock(on)
                    },
                    tag = "lockToggle",
                )
                RowDivider()
                ToggleRow("Hide from screenshots and recent apps", "Keeps passwords and keys out of captures and the app switcher", vm.secureScreens, vm::setSecure)
            }

            SectionLabel("Stored in Bitting")
            Group {
                val files = vm.stored.keys.map { if (it == AppleFile.P8) ".p8 key" else it.label.substringBefore(" (").lowercase() }
                val keystores = vm.savedKeystoreCount
                ItemRow(
                    "Encrypted on this phone",
                    listOfNotNull(
                        if (vm.account != null) "GitHub sign-in" else null,
                        files.takeIf { it.isNotEmpty() }?.joinToString(", "),
                        if (keystores > 0) "$keystores keystore${if (keystores == 1) "" else "s"}" else null,
                    ).joinToString(" · ").ifEmpty { "Nothing yet" },
                    icon = Icons.Filled.Lock,
                )
                RowDivider()
                ItemRow(
                    "Delete everything stored in Bitting", "Sign-in, Apple files, saved keystores and passwords. Your folders aren't touched.",
                    icon = Icons.Filled.Delete, iconTint = LocalStatus.current.bad, onClick = { confirmWipe = true },
                )
            }

            SectionLabel("Debug log")
            Group {
                ToggleRow("Keep a debug log", "What Bitting did and what GitHub answered, never secret values", vm.debugLog, { vm.changeDebugLog(it); logSize = DebugLog.size() })
                RowDivider()
                ItemRow("Share the log", if (logSize > 0) "${(logSize + 1023) / 1024} KB" else "Empty", icon = BIcons.Bug, onClick = {
                    DebugLog.shareIntent(context)?.let { context.startActivity(Intent.createChooser(it, "Share the debug log")) }
                })
                RowDivider()
                ItemRow("Clear the log", null, onClick = { DebugLog.clear(); logSize = 0; vm.say("Debug log cleared.") })
            }

            SectionLabel("About")
            Group {
                ItemRow("Bitting ${BuildConfig.VERSION_NAME}", "github.com/au12/bitting", icon = BIcons.OpenInNew, onClick = { openUrl(context, "https://github.com/au12/bitting") })
                RowDivider()
                ItemRow("Open-source licences", null, onClick = { showLicences = true })
            }
            Gap(24)
        }
    }
    if (confirmSignOut) AlertDialog(
        onDismissRequest = { confirmSignOut = false },
        title = { Text("Sign out of GitHub?") },
        text = { Text("Bitting forgets the sign-in on this phone. Your Apple files and saved keystores stay. To revoke the token itself, use Manage access on GitHub.") },
        confirmButton = { TextButton(onClick = { confirmSignOut = false; vm.signOut() }) { Text("Sign out") } },
        dismissButton = { TextButton(onClick = { confirmSignOut = false }) { Text("Cancel") } },
    )
    if (confirmWipe) AlertDialog(
        onDismissRequest = { confirmWipe = false },
        icon = { Icon(Icons.Filled.Delete, null, tint = LocalStatus.current.bad) },
        title = { Text("Delete everything stored in Bitting?") },
        text = { Text("The GitHub sign-in, the Apple .p8 and .p12 files, their password and every saved keystore go. This can't be undone. Keystores and copies in your folders stay.") },
        confirmButton = { TextButton(onClick = { confirmWipe = false; vm.deleteEverything() }) { Text("Delete everything", color = LocalStatus.current.bad) } },
        dismissButton = { TextButton(onClick = { confirmWipe = false }) { Text("Cancel") } },
    )
    if (showLicences) AlertDialog(
        onDismissRequest = { showLicences = false },
        title = { Text("Open-source licences") },
        text = {
            Text(
                "Bitting is MIT licensed.\n\n" +
                    "Bouncy Castle (MIT-style Bouncy Castle licence): X25519, XSalsa20, Poly1305, BLAKE2b, PKCS12 and certificates.\n\n" +
                    "Kotlin, kotlinx.coroutines and kotlinx.serialization (Apache 2.0).\n\n" +
                    "AndroidX and Jetpack Compose, including Material 3 and Material Icons (Apache 2.0).",
            )
        },
        confirmButton = { TextButton(onClick = { showLicences = false }) { Text("Close") } },
    )
}
