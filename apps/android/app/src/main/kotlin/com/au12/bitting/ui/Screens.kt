@file:OptIn(ExperimentalMaterial3Api::class)

package com.au12.bitting.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateUtils
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.au12.bitting.AndroidMode
import com.au12.bitting.AppViewModel
import com.au12.bitting.AppleFile
import com.au12.bitting.R
import com.au12.bitting.Screen
import com.au12.bitting.SignIn
import com.au12.bitting.core.GhRepo
import com.au12.bitting.core.GitHub
import com.au12.bitting.core.Keystores
import com.au12.bitting.core.Repo
import com.au12.bitting.core.SecretCatalog
import com.au12.bitting.core.SecretGroup
import java.time.Instant

fun openUrl(context: Context, url: String) {
    runCatching { CustomTabsIntent.Builder().setShowTitle(true).build().launchUrl(context, Uri.parse(url)) }
        .onFailure { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
}

// MARK: - Sign in

@Composable
fun SignInScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    var token by rememberSaveable { mutableStateOf("") }
    var showToken by rememberSaveable { mutableStateOf(!vm.canSignInWithGitHub) }
    val state = vm.signIn
    val working = state is SignIn.Working
    Scaffold(containerColor = MaterialTheme.colorScheme.background) { pad ->
        Column(
            Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(32.dp))
            Image(painterResource(R.drawable.bitting_logo), contentDescription = null, modifier = Modifier.size(104.dp))
            Spacer(Modifier.height(12.dp))
            Text("Bitting", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Adds the signing secrets your GitHub Actions need, from your phone.",
                style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(28.dp))
            if (state is SignIn.Device) {
                DeviceCode(state, onOpen = {
                    clipboard.setText(AnnotatedString(state.code))
                    openUrl(context, state.uri)
                }, onCancel = vm::cancelSignIn)
            } else {
                if (vm.canSignInWithGitHub) {
                    Button(onClick = vm::startDeviceSignIn, enabled = !working, modifier = Modifier.fillMaxWidth().height(52.dp).testTag("signInGitHub")) {
                        Text("Sign in with GitHub", fontSize = 16.sp)
                    }
                    Text(
                        "Approve a short code on github.com. Bitting gets access to your repos (GitHub's repo scope).",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center, modifier = Modifier.padding(top = 8.dp, bottom = 20.dp),
                    )
                    if (!showToken) TextButton(onClick = { showToken = true }) { Text("Use a fine-grained token instead") }
                }
                Expand(showToken) {
                    Group {
                        Column(Modifier.padding(16.dp)) {
                            Text("Fine-grained token", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "Least access: only Secrets and Administration (to create repos). Nothing to register.",
                                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(12.dp))
                            Step(1, "Open GitHub's pre-filled token page.")
                            OutlinedButton(
                                onClick = { openUrl(context, GitHub.tokenTemplateUrl(Build.MODEL ?: "Android")) },
                                modifier = Modifier.padding(start = 30.dp, top = 4.dp, bottom = 10.dp),
                            ) { Icon(BIcons.OpenInNew, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Create a token on GitHub") }
                            Step(2, "Under Repository access choose All repositories, then Generate token and copy it.")
                            Step(3, "Paste it here.")
                        }
                        Field(
                            label = "Token", value = token, onChange = { token = it.trim() }, placeholder = "github_pat_…", mono = true, secret = true, tag = "tokenField",
                            trailing = {
                                IconButton(onClick = { clipboard.getText()?.text?.let { token = it.trim() } }) { Icon(BIcons.Paste, "Paste") }
                            },
                        )
                        Button(
                            onClick = { vm.connectToken(token) }, enabled = token.isNotBlank() && !working,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) { Text("Connect") }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            when (state) {
                is SignIn.Working -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp); Spacer(Modifier.width(10.dp)); Text(state.message)
                }
                is SignIn.Failed -> Notice(state.message, Tone.BAD)
                else -> Unit
            }
        }
    }
}

@Composable
private fun Step(n: Int, text: String) {
    Row(Modifier.padding(vertical = 3.dp)) {
        Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(22.dp)) {
            Text("$n", style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 2.dp))
        }
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun DeviceCode(state: SignIn.Device, onOpen: () -> Unit, onCancel: () -> Unit) {
    Group {
        Column(Modifier.fillMaxWidth().padding(20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Enter this code on GitHub", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(14.dp))
            Text(state.code, fontFamily = Mono, fontSize = 34.sp, letterSpacing = 3.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("deviceCode"))
            Spacer(Modifier.height(18.dp))
            Button(onClick = onOpen, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Copy code and open GitHub") }
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Waiting for you to approve it…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onCancel, modifier = Modifier.padding(top = 8.dp)) { Text("Cancel") }
        }
    }
}

// MARK: - Home

@Composable
fun HomeScreen(vm: AppViewModel) {
    val context = LocalContext.current
    var showProblems by remember { mutableStateOf(false) }
    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(R.drawable.bitting_logo), null, Modifier.size(30.dp))
                        Spacer(Modifier.width(10.dp))
                        Text("Bitting", fontWeight = FontWeight.SemiBold)
                    }
                },
                actions = { IconButton(onClick = { vm.open(Screen.SETTINGS) }, modifier = Modifier.testTag("settings")) { Icon(Icons.Filled.Settings, "Settings") } },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
            )
        },
        bottomBar = { ReviewBar(vm, onShowProblems = { showProblems = true }) },
    ) { pad ->
        LazyColumn(
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = pad.calculateTopPadding() + 4.dp, bottom = pad.calculateBottomPadding() + 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            vm.authProblem?.let { p ->
                item { Notice(p, Tone.BAD) { TextButton(onClick = vm::signOut) { Text("Sign in again") } } }
            }
            vm.tokenExpiresSoon?.let { days ->
                item {
                    Notice("Your GitHub token expires " + (if (days == 0L) "today." else "in $days day${if (days == 1L) "" else "s"}."), Tone.WARN) {
                        TextButton(onClick = { openUrl(context, GitHub.tokenTemplateUrl(Build.MODEL ?: "Android")) }) { Text("Make a new one") }
                    }
                }
            }
            if (vm.vaultLost) item { Notice("Some items stored in Bitting couldn't be opened on this phone and were removed. Import them again.", Tone.WARN) }
            item { RepoCard(vm) }
            item { SectionCard(vm, SecretGroup.ANDROID, BIcons.Phone, Screen.ANDROID) }
            item { SectionCard(vm, SecretGroup.APP_STORE_CONNECT, BIcons.Upload, Screen.ASC) }
            item { SectionCard(vm, SecretGroup.DEVELOPER_ID, BIcons.Laptop, Screen.DEVID) }
        }
    }
    if (showProblems) ProblemsDialog(vm.problems) { showProblems = false }
}

@Composable
private fun RepoCard(vm: AppViewModel) {
    val s = LocalStatus.current
    Card(
        onClick = { vm.open(Screen.REPOS) },
        modifier = Modifier.fillMaxWidth().testTag("repoCard"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = CardDefaults.outlinedCardBorder().copy(width = 0.5.dp),
    ) {
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp)) {
            Text("Repository", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(BIcons.Code, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(10.dp))
                Text(
                    vm.repo ?: "Choose a repository", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                    color = if (vm.repo == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                )
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(6.dp))
            when {
                vm.repo == null -> Text(
                    "Pick one of yours, paste a GitHub address, or type a new name to create it.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                vm.repoLoading -> Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Loading its secrets…", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                vm.repoError != null -> Column {
                    Text(vm.repoError!!, style = MaterialTheme.typography.bodyMedium, color = s.warn)
                    Row {
                        vm.missing?.let { TextButton(onClick = vm::offerCreate, contentPadding = PaddingValues(0.dp)) { Text("Create it on GitHub") } }
                        TextButton(onClick = vm::loadRepo) { Text("Try again") }
                    }
                }
                else -> {
                    val have = SecretCatalog.all.count { vm.remote(it.name) != null }
                    Text(
                        "$have of ${SecretCatalog.all.size} signing secrets set" + when (vm.repoPrivate) { true -> " · Private"; false -> " · Public"; null -> "" },
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionCard(vm: AppViewModel, group: SecretGroup, icon: ImageVector, screen: Screen) {
    val on = vm.include(group)
    val problems = vm.problems(group)
    val s = LocalStatus.current
    val (status, color) = when {
        !on -> "Off" to MaterialTheme.colorScheme.onSurfaceVariant
        group == SecretGroup.ANDROID && vm.wouldReplaceKeystore -> "Would replace this repo's keystore" to s.bad
        problems.isNotEmpty() -> (problems.first() + if (problems.size > 1) " (+${problems.size - 1})" else "") to s.warn
        else -> summary(vm, group) to s.good
    }
    Card(
        onClick = { vm.open(screen) },
        modifier = Modifier.fillMaxWidth().testTag("section-${group.name}"),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = CardDefaults.outlinedCardBorder().copy(width = 0.5.dp),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 12.dp, top = 14.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.secondaryContainer, modifier = Modifier.size(42.dp).alpha(if (on) 1f else 0.55f)) {
                    Icon(icon, null, tint = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(10.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f).alpha(if (on) 1f else 0.7f)) {
                    Text(group.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(status, style = MaterialTheme.typography.bodyMedium, color = color, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Switch(checked = on, onCheckedChange = { vm.setInclude(group, it) }, modifier = Modifier.testTag("toggle-${group.name}"))
            }
            if (vm.repo != null && vm.repoError == null) {
                Spacer(Modifier.height(10.dp))
                Row(Modifier.padding(start = 56.dp)) { SecretDots(vm, group) }
            }
        }
    }
}

private fun summary(vm: AppViewModel, group: SecretGroup): String = when (group) {
    SecretGroup.ANDROID -> when (vm.androidMode) {
        AndroidMode.CREATE -> "New keystore: ${vm.repo?.let(Keystores::defaultFileName) ?: ""}"
        AndroidMode.EXISTING -> "${vm.existing?.name} · ${vm.existingAlias}"
    }
    SecretGroup.APP_STORE_CONNECT -> "Team ${vm.teamId} · key ${vm.keyId}"
    SecretGroup.DEVELOPER_ID -> {
        val soonest = vm.certs.values.minOfOrNull { it.notAfter }
        "Ready" + (soonest?.let { " · expire " + java.time.format.DateTimeFormatter.ofPattern("MMM yyyy").format(it.atZone(java.time.ZoneId.systemDefault())) } ?: "")
    }
}

@Composable
private fun ReviewBar(vm: AppViewModel, onShowProblems: () -> Unit) {
    val problems = vm.problems
    Surface(tonalElevation = 3.dp, shadowElevation = 8.dp, color = MaterialTheme.colorScheme.surfaceContainer) {
        Row(
            Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.navigationBars).padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                if (problems.isEmpty()) {
                    Text("Ready", style = MaterialTheme.typography.labelLarge, color = LocalStatus.current.good)
                    val replacing = vm.replacingCount
                    Text(
                        "${vm.readyCount} secrets" + if (replacing > 0) ", $replacing replace existing" else "",
                        style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                } else {
                    Text("To do", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    TextButton(onClick = onShowProblems, contentPadding = PaddingValues(0.dp), modifier = Modifier.height(24.dp)) {
                        Text(
                            problems.first() + if (problems.size > 1) "  +${problems.size - 1}" else "",
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Button(onClick = vm::startReview, enabled = problems.isEmpty(), modifier = Modifier.height(48.dp).testTag("review")) {
                Text("Review & add")
            }
        }
    }
}

// MARK: - Repo picker

@Composable
fun RepoPickerScreen(vm: AppViewModel) {
    var query by rememberSaveable { mutableStateOf("") }
    val typed = Repo.normalize(query)
    val q = query.trim()
    val list = if (q.isEmpty()) vm.repos else vm.repos.filter { it.fullName.contains(q, ignoreCase = true) }
    // Leaving the picker (back, or choosing a repo) puts the keyboard away rather than carrying it to the next screen.
    val keyboard = LocalSoftwareKeyboardController.current
    DisposableEffect(Unit) { onDispose { keyboard?.hide() } }
    Scaffold(containerColor = MaterialTheme.colorScheme.background, topBar = { BarTitle("Repository", onBack = { vm.back() }) }) { pad ->
        Column(Modifier.padding(pad)) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                placeholder = { Text("Search, or paste owner/name") },
                leadingIcon = { Icon(Icons.Filled.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Filled.Clear, "Clear") } },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { if (q.isNotEmpty()) vm.chooseRepo(q) }),
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp).testTag("repoSearch"),
            )
            PullToRefreshBox(isRefreshing = vm.reposLoading, onRefresh = vm::refreshRepos, modifier = Modifier.fillMaxSize()) {
                LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (typed != null && list.none { it.fullName.equals(typed, ignoreCase = true) }) item {
                        Group {
                            ItemRow("Use $typed", "Not in your list. If it doesn't exist yet, Bitting offers to create it.", icon = BIcons.NewRepo, onClick = { vm.chooseRepo(typed) }, tag = "useTyped")
                        }
                    }
                    vm.reposError?.let { e -> item { Notice(e, Tone.BAD) } }
                    if (list.isNotEmpty()) item {
                        Group {
                            list.forEachIndexed { i, r ->
                                RepoRow(r, selected = r.fullName.equals(vm.repo, ignoreCase = true)) { vm.chooseRepo(r.fullName) }
                                if (i < list.lastIndex) RowDivider()
                            }
                        }
                    }
                    if (list.isEmpty() && typed == null && !vm.reposLoading) item {
                        Text(
                            if (vm.repos.isEmpty()) "No repos yet. Pull down to refresh, or type owner/name." else "No repos match “$q”. Type owner/name to use or create one.",
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(8.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RepoRow(r: GhRepo, selected: Boolean, onClick: () -> Unit) {
    val pushed = r.pushed?.let { DateUtils.getRelativeTimeSpanString(it.toEpochMilli(), Instant.now().toEpochMilli(), DateUtils.MINUTE_IN_MILLIS).toString() }
    ItemRow(
        title = Repo.shortName(r.fullName),
        subtitle = listOfNotNull(Repo.owner(r.fullName), pushed?.let { "pushed $it" }, if (r.isPrivate) "Private" else null).joinToString(" · "),
        icon = if (r.isPrivate) Icons.Filled.Lock else BIcons.Code,
        onClick = onClick,
        tag = "repo-${r.fullName}",
    ) { if (selected) Icon(Icons.Filled.Check, "Selected", tint = MaterialTheme.colorScheme.primary) }
}

// MARK: - Shared bits for the Apple screens

@Composable
fun StoredFileRow(vm: AppViewModel, file: AppleFile, detail: String?, onImport: () -> Unit, onRemove: () -> Unit) {
    val stored = vm.stored[file]
    ItemRow(
        title = file.label,
        subtitle = when {
            stored == null -> "Not imported"
            detail != null -> detail
            else -> stored.name
        },
        icon = if (stored != null) BIcons.Badge else BIcons.Key,
        iconTint = if (stored != null) LocalStatus.current.good else MaterialTheme.colorScheme.outline,
        tag = "file-${file.name}",
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onImport) { Text(if (stored == null) "Import" else "Replace") }
            if (stored != null) IconButton(onClick = onRemove) { Icon(androidx.compose.material.icons.Icons.Filled.Clear, "Remove from Bitting", tint = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}
