@file:OptIn(ExperimentalMaterial3Api::class)

package com.au12.bitting.ui

import androidx.compose.animation.Crossfade
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.au12.bitting.AppViewModel
import com.au12.bitting.AppleFile
import com.au12.bitting.IncomingKind
import com.au12.bitting.R
import com.au12.bitting.RowState

// MARK: - Review

@Composable
fun ReviewDialog(vm: AppViewModel) {
    val r = vm.review ?: return
    val context = LocalContext.current
    Dialog(
        onDismissRequest = vm::closeReview,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = !r.running, dismissOnClickOutside = false, decorFitsSystemWindows = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                topBar = {
                    TopAppBar(
                        title = {
                            Text(
                                when {
                                    !r.finished -> "Add to ${r.repo}"
                                    r.failures == 0 && r.error == null -> "Done"
                                    else -> "Finished with problems"
                                },
                            )
                        },
                        navigationIcon = { IconButton(onClick = vm::closeReview, enabled = !r.running) { Icon(Icons.Filled.Close, "Close") } },
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                    )
                },
                bottomBar = {
                    Surface(tonalElevation = 3.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
                        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(16.dp)) {
                            r.error?.let { Notice(it, Tone.BAD, Modifier.padding(bottom = 12.dp)) }
                            if (r.finished) {
                                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    OutlinedButton(onClick = { openUrl(context, "https://github.com/${r.repo}/settings/secrets/actions") }, modifier = Modifier.weight(1f)) {
                                        Text("Open on GitHub")
                                    }
                                    Button(onClick = vm::closeReview, modifier = Modifier.weight(1f).testTag("done")) { Text("Done") }
                                }
                            } else {
                                Button(onClick = vm::runReview, enabled = !r.running, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("addSecrets")) {
                                    if (r.running) { CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(10.dp)); Text("Adding…") }
                                    else Text("Add ${r.secrets.size} secrets")
                                }
                            }
                        }
                    }
                },
            ) { pad ->
                LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding(), bottom = pad.calculateBottomPadding() + 16.dp)) {
                    item {
                        val replacing = r.secrets.count { it.replacesExisting }
                        Text(
                            if (replacing > 0) "$replacing of these replace secrets the repo already has. GitHub doesn't keep the old values."
                            else "Each value is encrypted on this phone with the repo's public key before it's sent.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                        )
                        if (r.replacesKeystore && !r.finished) Notice(
                            "This replaces ${r.repo}'s Android keystore with a new one. Builds signed with it can't update copies people already have installed.",
                            Tone.BAD, Modifier.padding(bottom = 8.dp),
                        )
                    }
                    item {
                        Group {
                            if (r.newKeystore != null) {
                                ReviewRow("Make ${r.newKeystore}", "Saved to ${vm.keystoreFolderLabel ?: "your folder"} and kept in Bitting", true, r.keystoreState, r.errors["keystore"], mono = false)
                                RowDivider()
                            }
                            r.secrets.forEachIndexed { i, s ->
                                ReviewRow(
                                    s.spec.name,
                                    s.spec.summary + if (s.replacesExisting) " · replaces the one set ${s.existingUpdatedAt?.let { vm.friendlyDate(it.toString()) } ?: "before"}" else "",
                                    !s.replacesExisting, r.states[s.spec.name] ?: RowState.WAITING, r.errors[s.spec.name],
                                )
                                if (i < r.secrets.lastIndex) RowDivider()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReviewRow(name: String, detail: String, isNew: Boolean, state: RowState, error: String?, mono: Boolean = true) {
    val s = LocalStatus.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(if (isNew) BIcons.Upload else BIcons.Sync, null, tint = if (isNew) s.good else s.warn, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(name, style = if (mono) MonoSmall.copy(fontWeight = FontWeight.Medium) else MaterialTheme.typography.bodyLarge)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            if (error != null) Text(error, style = MaterialTheme.typography.bodySmall, color = s.bad)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(24.dp), contentAlignment = Alignment.Center) {
            Crossfade(targetState = state, label = "row") { st ->
                when (st) {
                    RowState.WAITING -> Unit
                    RowState.RUNNING -> CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    RowState.DONE -> Icon(Icons.Filled.CheckCircle, "Done", tint = s.good)
                    RowState.FAILED -> Icon(BIcons.Error, "Failed", tint = s.bad)
                }
            }
        }
    }
}

// MARK: - Create a repo

@Composable
fun CreateRepoDialog(vm: AppViewModel) {
    val p = vm.createPrompt ?: return
    AlertDialog(
        onDismissRequest = { if (!p.working) vm.createPrompt = null },
        icon = { Icon(BIcons.NewRepo, null) },
        title = { Text("Create ${p.repo}?") },
        text = {
            Column {
                Text("GitHub doesn't have this repo yet. Bitting can create it as an empty repository, ready for its secrets.")
                Spacer(Modifier.height(12.dp))
                for ((private, title, sub) in listOf(Triple(false, "Public", "Anyone can see it"), Triple(true, "Private", "Only you and people you add"))) {
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = p.private == private, enabled = !p.working, role = Role.RadioButton) { vm.setCreatePrivate(private) }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = p.private == private, onClick = null)
                        Spacer(Modifier.width(10.dp))
                        Column { Text(title, style = MaterialTheme.typography.bodyLarge); Text(sub, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    }
                }
                p.error?.let { Spacer(Modifier.height(8.dp)); Notice(it, Tone.BAD) }
            }
        },
        confirmButton = {
            Button(onClick = vm::createRepo, enabled = !p.working, modifier = Modifier.testTag("createRepo")) {
                if (p.working) { CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = MaterialTheme.colorScheme.onPrimary); Spacer(Modifier.width(8.dp)) }
                Text("Create")
            }
        },
        dismissButton = { TextButton(onClick = { vm.createPrompt = null }, enabled = !p.working) { Text("Not now") } },
    )
}

// MARK: - A file opened from another app

@Composable
fun IncomingDialog(vm: AppViewModel) {
    val i = vm.incoming ?: return
    val dismiss = { vm.incoming = null }
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text("Import ${i.name}?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                when (i.kind) {
                    IncomingKind.P8 -> Text("Keep it as your App Store Connect API key? Bitting stores an encrypted copy; the original stays where it is.")
                    IncomingKind.APPLE_NOTES -> Text("Fill in the Team ID, API key ID and Issuer ID from this file?")
                    IncomingKind.KEYSTORE -> Text(vm.repo?.let { "Use it as the Android keystore for $it? You'll enter its password next." } ?: "Choose a repo first, then open the keystore again.")
                    IncomingKind.P12 -> {
                        Text(i.certName?.let { "This is “$it”. Which is it?" } ?: "Which certificate is this? (Or an Android keystore saved as .p12.)")
                        OutlinedButton(onClick = { vm.acceptIncoming(AppleFile.APP_P12) }, modifier = Modifier.fillMaxWidth()) { Text("Developer ID Application") }
                        OutlinedButton(onClick = { vm.acceptIncoming(AppleFile.INSTALLER_P12) }, modifier = Modifier.fillMaxWidth()) { Text("Developer ID Installer") }
                        OutlinedButton(onClick = { vm.acceptIncoming(null) }, modifier = Modifier.fillMaxWidth()) { Text("Android keystore") }
                    }
                    IncomingKind.UNKNOWN -> Text("Bitting can't tell what this is. It imports App Store Connect .p8 keys, Developer ID .p12 certificates and Android keystores.")
                }
            }
        },
        confirmButton = {
            when (i.kind) {
                IncomingKind.P8 -> TextButton(onClick = { vm.acceptIncoming(AppleFile.P8) }) { Text("Import") }
                IncomingKind.APPLE_NOTES -> TextButton(onClick = { vm.acceptIncoming(null) }) { Text("Fill in") }
                IncomingKind.KEYSTORE -> if (vm.repo != null) TextButton(onClick = { vm.acceptIncoming(null) }) { Text("Use it") }
                else -> Unit
            }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
    )
}

@Composable
fun ProblemsDialog(problems: List<String>, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Still to do") },
        text = { LazyColumn { items(problems) { p -> Row(Modifier.padding(vertical = 4.dp)) { Text("•  "); Text(p) } } } },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}

// MARK: - Lock

@Composable
fun LockScreen(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Image(painterResource(R.drawable.bitting_logo), null, Modifier.size(96.dp))
            Spacer(Modifier.height(16.dp))
            Text("Bitting is locked", style = MaterialTheme.typography.titleLarge)
            Text("Your signing keys are inside.", color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onUnlock, modifier = Modifier.testTag("unlock")) { Text("Unlock") }
        }
    }
}
