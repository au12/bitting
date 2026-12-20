@file:OptIn(ExperimentalMaterial3Api::class)

package com.au12.bitting.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.au12.bitting.AndroidMode
import com.au12.bitting.AppViewModel
import com.au12.bitting.AppleFile
import com.au12.bitting.FolderKeystore
import com.au12.bitting.core.AppleIds
import com.au12.bitting.core.Keystores
import com.au12.bitting.core.SecretGroup

@Composable
private fun SectionScaffold(vm: AppViewModel, title: String, content: @Composable () -> Unit) {
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BarTitle(title, onBack = { vm.back() }) }) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp).navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            content()
            Gap(24)
        }
    }
}

@Composable
private fun IncludeToggle(vm: AppViewModel, group: SecretGroup) {
    Group { ToggleRow("Add ${group.title} secrets", group.subtitle, vm.include(group), { vm.setInclude(group, it) }, tag = "include-${group.name}") }
}

// MARK: - Android

@Composable
fun AndroidScreen(vm: AppViewModel) {
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::chooseKeystoreFolder) }
    val filePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(vm::pickKeystoreFile) }
    var showFolderSheet by remember { mutableStateOf(false) }
    SectionScaffold(vm, "Android") {
        IncludeToggle(vm, SecretGroup.ANDROID)
        Expand(vm.includeAndroid) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (vm.wouldReplaceKeystore) Notice(
                    "${vm.repo} already has a keystore on GitHub. A new one signs with a different key, so installed copies won't update " +
                        "to builds made with it. Only make a new one for a new app; otherwise use the one you have.",
                    Tone.BAD,
                )
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    SegmentedButton(
                        selected = vm.androidMode == AndroidMode.CREATE, onClick = { vm.androidMode = AndroidMode.CREATE },
                        shape = SegmentedButtonDefaults.itemShape(0, 2), modifier = Modifier.testTag("modeCreate"),
                    ) { Text("New keystore") }
                    SegmentedButton(
                        selected = vm.androidMode == AndroidMode.EXISTING, onClick = { vm.androidMode = AndroidMode.EXISTING },
                        shape = SegmentedButtonDefaults.itemShape(1, 2), modifier = Modifier.testTag("modeExisting"),
                    ) { Text("Use one I have") }
                }
                if (vm.androidMode == AndroidMode.CREATE) CreateKeystore(vm, onChooseFolder = { folderPicker.launch(null) })
                else ExistingKeystore(
                    vm,
                    onFromFolder = { vm.loadFolderKeystores(); showFolderSheet = true },
                    onBrowse = { filePicker.launch(arrayOf("*/*")) },
                    onChooseFolder = { folderPicker.launch(null) },
                )
            }
        }
        SecretStatusList(vm, SecretGroup.ANDROID)
    }
    if (showFolderSheet) FolderKeystoreSheet(vm, onPick = { vm.pickFolderKeystore(it); showFolderSheet = false }, onDismiss = { showFolderSheet = false })
}

@Composable
private fun CreateKeystore(vm: AppViewModel, onChooseFolder: () -> Unit) {
    val file = vm.repo?.let(Keystores::defaultFileName) ?: "the keystore"
    Group {
        FolderRow("Save to", vm.keystoreFolderLabel, "Choose a folder for keystores", tag = "keystoreFolder", onChoose = onChooseFolder)
        RowDivider()
        Gap(6)
        Field("Key alias", vm.alias, { vm.alias = it }, mono = true, tag = "alias")
        Field(
            "Password", vm.password, { vm.password = it }, mono = true, secret = true, visible = vm.showPassword, tag = "password",
            trailing = {
                IconButton(onClick = { vm.showPassword = !vm.showPassword }) {
                    Icon(if (vm.showPassword) BIcons.VisibilityOff else BIcons.Visibility, if (vm.showPassword) "Hide" else "Show")
                }
            },
        )
        Row(Modifier.padding(start = 8.dp)) {
            TextButton(onClick = vm::regeneratePassword) { Icon(BIcons.Sync, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("New password") }
            TextButton(onClick = { vm.copyToClipboard("Keystore password", vm.password) }) { Icon(BIcons.Copy, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp)); Text("Copy") }
        }
        Field("Name on certificate", vm.commonName, { vm.commonName = it }, placeholder = vm.repo?.substringAfter('/'))
        Field("Organization", vm.organization, vm::updateOrganization, placeholder = "Optional")
        Gap(4)
        RowDivider()
        ToggleRow("Save a notes file next to it", "${Keystores.notesFileName(file)}, with the alias and password", vm.saveNotes, vm::updateSaveNotes)
    }
    if (vm.newKeystoreExists) {
        Notice("$file is already in that folder. Bitting won't overwrite it.", Tone.WARN) {
            TextButton(onClick = vm::useKeystoreAtSaveLocation) { Text("Use that one") }
        }
    } else {
        Text(
            "Bitting makes $file (RSA 4096, PKCS12, valid 27 years) when you add the secrets, saves it to the folder and keeps an " +
                "encrypted copy. Every future update has to be signed with it, so keep it backed up.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun ExistingKeystore(vm: AppViewModel, onFromFolder: () -> Unit, onBrowse: () -> Unit, onChooseFolder: () -> Unit) {
    val ks = vm.existing
    if (vm.record != null && ks?.from == "Saved in Bitting") {
        Notice("Bitting set this keystore up for ${vm.repo} and sends the same one again.", Tone.GOOD) {
            TextButton(onClick = vm::forgetRecord) { Text("Forget it") }
        }
    }
    Group {
        ItemRow(
            title = ks?.name ?: "No keystore chosen",
            subtitle = ks?.let { "${it.from} · ${it.type.label}" } ?: "Pick one from your keystore folder or anywhere on the phone.",
            icon = BIcons.Key,
            iconTint = if (ks != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        )
        Row(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (vm.keystoreFolder != null) OutlinedButton(onClick = onFromFolder, modifier = Modifier.testTag("fromFolder")) { Text("From keystore folder") }
            else OutlinedButton(onClick = onChooseFolder) { Text("Choose keystore folder") }
            OutlinedButton(onClick = onBrowse) { Text("Browse") }
        }
        if (ks != null) {
            RowDivider()
            Gap(6)
            vm.notesUsed?.let { StatusText("Filled in from $it", null) }
            var visible by remember { mutableStateOf(false) }
            Field(
                "Keystore password", vm.existingStorePassword, { vm.existingStorePassword = it; vm.invalidateCheck() }, mono = true, secret = true, visible = visible,
                tag = "existingPassword",
                trailing = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) BIcons.VisibilityOff else BIcons.Visibility, if (visible) "Hide" else "Show") } },
            )
            if (vm.existingAliases.size > 1) AliasMenu(vm) else Field("Key alias", vm.existingAlias, { vm.existingAlias = it; vm.invalidateCheck() }, mono = true)
            Field(
                "Key password", vm.existingKeyPassword, { vm.existingKeyPassword = it; vm.invalidateCheck() }, mono = true, secret = true, visible = visible,
                placeholder = "Same as the keystore password",
            )
            Row(Modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(onClick = vm::checkExisting, enabled = vm.existingStorePassword.isNotEmpty() && !vm.checkingExisting, modifier = Modifier.testTag("check")) { Text("Check") }
                if (vm.checkingExisting) { Spacer(Modifier.width(12.dp)); CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) }
            }
            vm.existingCheck?.let { StatusText(it.message, it.ok) }
            Gap(6)
        }
    }
}

@Composable
private fun AliasMenu(vm: AppViewModel) {
    var open by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = open, onExpandedChange = { open = it }, modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
        OutlinedTextField(
            value = vm.existingAlias, onValueChange = {}, readOnly = true, label = { Text("Key alias") },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = open) },
            textStyle = MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono),
            modifier = Modifier.fillMaxWidth().menuAnchor(MenuAnchorType.PrimaryNotEditable, true),
        )
        ExposedDropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            vm.existingAliases.forEach { a ->
                DropdownMenuItem(text = { Text(a, fontFamily = Mono) }, onClick = { vm.existingAlias = a; open = false; vm.checkExisting() })
            }
        }
    }
}

@Composable
private fun FolderKeystoreSheet(vm: AppViewModel, onPick: (FolderKeystore) -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp)) {
            Text("Keystores in ${vm.keystoreFolderLabel ?: "the folder"}", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(bottom = 12.dp))
            val list = vm.folderKeystores
            when {
                list == null -> Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text("Reading the folder…")
                }
                list.isEmpty() -> Text("No .jks, .keystore or .p12 files there.", color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp))
                else -> Group {
                    list.forEachIndexed { i, k ->
                        ItemRow(
                            title = k.name,
                            subtitle = k.notes?.let { "Notes found · alias ${it.alias}" } ?: "No notes file; you'll type the password",
                            icon = if (k.notes != null) BIcons.Notes else BIcons.Key,
                            onClick = { onPick(k) },
                        )
                        if (i < list.lastIndex) RowDivider()
                    }
                }
            }
        }
    }
}

// MARK: - App Store Connect

@Composable
fun AppStoreScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val p8Picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importApple(AppleFile.P8, u) } }
    var confirmRemove by remember { mutableStateOf<AppleFile?>(null) }
    SectionScaffold(vm, "App Store Connect") {
        IncludeToggle(vm, SecretGroup.APP_STORE_CONNECT)
        Expand(vm.includeAsc) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Team and key")
                Group {
                    Gap(6)
                    Field("Team ID", vm.teamId, vm::updateTeamId, placeholder = "ABCDE12345", mono = true, caps = true, tag = "teamId",
                        trailing = { ValidMark(AppleIds.isTeamId(vm.teamId), vm.teamId.isEmpty()) })
                    Field("API key ID", vm.keyId, vm::updateKeyId, placeholder = "Read from AuthKey_….p8", mono = true, caps = true,
                        trailing = { ValidMark(AppleIds.isKeyId(vm.keyId), vm.keyId.isEmpty()) })
                    Field("Issuer ID", vm.issuerId, vm::updateIssuerId, placeholder = "xxxxxxxx-xxxx-xxxx-xxxx-xxxxxxxxxxxx", mono = true,
                        trailing = { ValidMark(AppleIds.isIssuerId(vm.issuerId), vm.issuerId.isEmpty()) })
                    Gap(4)
                    RowDivider()
                    StoredFileRow(vm, AppleFile.P8, vm.stored[AppleFile.P8]?.let { "${it.name} · kept encrypted in Bitting" },
                        onImport = { p8Picker.launch(arrayOf("*/*")) }, onRemove = { confirmRemove = AppleFile.P8 })
                }
                Notice("The key needs the Admin role, or TestFlight signing fails with a cloud signing permission error.") {
                    TextButton(onClick = { openUrl(context, "https://appstoreconnect.apple.com/access/integrations/api") }) { Text("Open App Store Connect") }
                }
                AppleBackup(vm)
            }
        }
        SecretStatusList(vm, SecretGroup.APP_STORE_CONNECT)
    }
    confirmRemove?.let { f -> RemoveDialog(vm, f) { confirmRemove = null } }
}

// MARK: - Developer ID

@Composable
fun DeveloperIdScreen(vm: AppViewModel) {
    var pending by remember { mutableStateOf(AppleFile.APP_P12) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let { u -> vm.importApple(pending, u) } }
    var confirmRemove by remember { mutableStateOf<AppleFile?>(null) }
    var visible by remember { mutableStateOf(false) }
    SectionScaffold(vm, "Mac Developer ID") {
        IncludeToggle(vm, SecretGroup.DEVELOPER_ID)
        Expand(vm.includeDevId) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionLabel("Certificates")
                Group {
                    for ((i, f) in listOf(AppleFile.APP_P12, AppleFile.INSTALLER_P12).withIndex()) {
                        val cert = vm.certs[f]
                        StoredFileRow(
                            vm, f, cert?.let { "${it.commonName.removePrefix("Developer ID Application: ").removePrefix("Developer ID Installer: ")} · expires ${vm.friendlyDate(it.notAfter.toString())}" },
                            onImport = { pending = f; picker.launch(arrayOf("*/*")) }, onRemove = { confirmRemove = f },
                        )
                        if (i == 0) RowDivider()
                    }
                    RowDivider()
                    Gap(6)
                    Field(
                        ".p12 password", vm.p12Password, vm::updateP12Password, mono = true, secret = true, visible = visible,
                        placeholder = "Set when you exported them", tag = "p12Password",
                        trailing = { IconButton(onClick = { visible = !visible }) { Icon(if (visible) BIcons.VisibilityOff else BIcons.Visibility, if (visible) "Hide" else "Show") } },
                    )
                    when {
                        vm.p12Problem != null && vm.p12Password.isNotEmpty() -> StatusText(vm.p12Problem!!, false)
                        vm.certs.size == 2 -> StatusText("Both certificates open with this password. It's kept encrypted in Bitting.", true)
                        else -> Unit
                    }
                    Gap(6)
                }
                Text(
                    "Export each from Keychain Access on your Mac (My Certificates, right-click, Export) as a .p12, both with the same password.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(horizontal = 4.dp),
                )
                AppleBackup(vm)
            }
        }
        SecretStatusList(vm, SecretGroup.DEVELOPER_ID)
    }
    confirmRemove?.let { f -> RemoveDialog(vm, f) { confirmRemove = null } }
}

@Composable
private fun AppleBackup(vm: AppViewModel) {
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::chooseAppleFolder) }
    val restorePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(vm::restoreFromFolder) }
    SectionLabel("Backup")
    Group {
        FolderRow("Keep copies in", vm.appleFolderLabel, "Choose a backup folder") { folderPicker.launch(null) }
        if (vm.appleFolder != null) {
            RowDivider()
            ItemRow("Save copies now", vm.appleSaved ?: "The .p8, both .p12 files and Apple signing.txt (IDs, no password)", icon = BIcons.Upload, onClick = { vm.saveAppleCopies(quiet = false) })
        }
        RowDivider()
        ItemRow(
            "Restore from a backup folder", "Reads the files and IDs this app or the Mac app saved",
            icon = BIcons.Restore, onClick = { restorePicker.launch(vm.appleFolder) },
        )
    }
}

@Composable
private fun RemoveDialog(vm: AppViewModel, file: AppleFile, onDone: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDone,
        icon = { Icon(Icons.Filled.Delete, null) },
        title = { Text("Remove ${vm.stored[file]?.name ?: file.label}?") },
        text = { Text("Bitting deletes its encrypted copy. Copies in your folders and the secrets already on GitHub stay as they are.") },
        confirmButton = { TextButton(onClick = { vm.removeApple(file); onDone() }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onDone) { Text("Cancel") } },
    )
}
