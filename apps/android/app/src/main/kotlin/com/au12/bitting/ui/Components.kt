@file:OptIn(ExperimentalMaterial3Api::class)

package com.au12.bitting.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.au12.bitting.AppViewModel
import com.au12.bitting.core.SecretCatalog
import com.au12.bitting.core.SecretGroup

@Composable
fun BarTitle(title: String, onBack: (() -> Unit)?, actions: @Composable () -> Unit = {}) {
    TopAppBar(
        title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        navigationIcon = {
            if (onBack != null) IconButton(onClick = onBack, modifier = Modifier.testTag("back")) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
        },
        actions = { actions() },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
    )
}

@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier.padding(start = 4.dp, top = 8.dp, bottom = 6.dp),
    )
}

/** A white (or raised, in dark mode) card holding rows, separated by thin lines. */
@Composable
fun Group(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        border = CardDefaults.outlinedCardBorder(enabled = true).copy(width = 0.5.dp),
    ) { Column(Modifier.padding(vertical = 4.dp), content = content) }
}

@Composable
fun RowDivider() = HorizontalDivider(Modifier.padding(start = 16.dp), thickness = 0.5.dp, color = MaterialTheme.colorScheme.outlineVariant)

@Composable
fun ItemRow(
    title: String,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconTint: Color = MaterialTheme.colorScheme.primary,
    onClick: (() -> Unit)? = null,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    tag: String? = null,
    trailing: @Composable (() -> Unit)? = null,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .let { if (tag != null) it.testTag(tag) else it }
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = iconTint, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(14.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = subtitleColor, maxLines = 3, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        else if (onClick != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, onChange: (Boolean) -> Unit, tag: String? = null) {
    ItemRow(title = title, subtitle = subtitle, onClick = { onChange(!checked) }, tag = tag) {
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
fun FolderRow(title: String, label: String?, placeholder: String, tag: String? = null, onChoose: () -> Unit) {
    ItemRow(
        title = title,
        subtitle = label ?: placeholder,
        subtitleColor = if (label == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
        icon = BIcons.Folder,
        onClick = onChoose,
        tag = tag,
    ) { TextButton(onClick = onChoose) { Text(if (label == null) "Choose" else "Change") } }
}

/** A text field inside a group, with consistent padding. */
@Composable
fun Field(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    placeholder: String? = null,
    mono: Boolean = false,
    caps: Boolean = false,
    secret: Boolean = false,
    visible: Boolean = false,
    supporting: String? = null,
    isError: Boolean = false,
    tag: String? = null,
    keyboard: KeyboardType = KeyboardType.Text,
    trailing: @Composable (() -> Unit)? = null,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } },
        singleLine = true,
        isError = isError,
        textStyle = if (mono) MaterialTheme.typography.bodyLarge.copy(fontFamily = Mono, fontSize = 15.sp) else MaterialTheme.typography.bodyLarge,
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = if (caps) KeyboardCapitalization.Characters else KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = if (secret) KeyboardType.Password else keyboard,
        ),
        supportingText = supporting?.let { { Text(it) } },
        trailingIcon = trailing,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp)
            .let { if (tag != null) it.testTag(tag) else it },
    )
}

/** A green check, a hollow circle or an amber mark, for a field that has to look a certain way. */
@Composable
fun ValidMark(ok: Boolean, empty: Boolean) {
    val s = LocalStatus.current
    when {
        ok -> Icon(Icons.Filled.CheckCircle, "Looks right", tint = s.good)
        empty -> Icon(BIcons.Circle, null, tint = MaterialTheme.colorScheme.outline)
        else -> Icon(Icons.Filled.Warning, "Doesn't look right", tint = s.warn)
    }
}

enum class Tone { INFO, GOOD, WARN, BAD }

@Composable
fun Notice(text: String, tone: Tone = Tone.INFO, modifier: Modifier = Modifier, action: (@Composable () -> Unit)? = null) {
    val s = LocalStatus.current
    val (icon, tint) = when (tone) {
        Tone.INFO -> Icons.Filled.Info to MaterialTheme.colorScheme.primary
        Tone.GOOD -> Icons.Filled.CheckCircle to s.good
        Tone.WARN -> Icons.Filled.Warning to s.warn
        Tone.BAD -> BIcons.Error to s.bad
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = tint.copy(alpha = 0.10f),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(icon, null, tint = tint, modifier = Modifier.size(20.dp).padding(top = 1.dp))
                Spacer(Modifier.width(10.dp))
                Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            }
            if (action != null) Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.End) { action() }
        }
    }
}

@Composable
fun StatusText(text: String, ok: Boolean?, modifier: Modifier = Modifier) {
    val s = LocalStatus.current
    Row(modifier.padding(horizontal = 16.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        val (icon, tint) = when (ok) {
            true -> Icons.Filled.CheckCircle to s.good
            false -> Icons.Filled.Warning to s.warn
            null -> Icons.Filled.Info to MaterialTheme.colorScheme.onSurfaceVariant
        }
        Icon(icon, null, tint = tint, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium, color = if (ok == false) s.warn else MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Which of a section's secrets the repo already has, with the date GitHub last saw each. */
@Composable
fun SecretStatusList(vm: AppViewModel, group: SecretGroup) {
    val repo = vm.repo ?: return
    SectionLabel("On $repo")
    Group {
        val specs = SecretCatalog.specs(group)
        specs.forEachIndexed { i, spec ->
            val r = vm.remote(spec.name)
            val s = LocalStatus.current
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(if (r != null) Icons.Filled.CheckCircle else BIcons.Circle, null, tint = if (r != null) s.good else MaterialTheme.colorScheme.outline, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(10.dp))
                Text(spec.name, style = MonoSmall, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    r?.updatedAt?.let { "Set " + vm.friendlyDate(it.toString()) } ?: if (r != null) "Set" else "Not set",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (i < specs.lastIndex) RowDivider()
        }
    }
}

/** Little dots for a section card: one per secret, filled when the repo has it. */
@Composable
fun SecretDots(vm: AppViewModel, group: SecretGroup) {
    val specs = SecretCatalog.specs(group)
    val have = specs.count { vm.remote(it.name) != null }
    val s = LocalStatus.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        specs.forEach { spec ->
            Box(
                Modifier
                    .padding(end = 4.dp)
                    .size(7.dp)
                    .background(if (vm.remote(spec.name) != null) s.good else MaterialTheme.colorScheme.outlineVariant, CircleShape),
            )
        }
        Spacer(Modifier.width(4.dp))
        Text("$have of ${specs.size} on GitHub", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Gap(h: Int = 12) = Spacer(Modifier.height(h.dp))

val ScreenPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp)

@Composable
fun Expand(visible: Boolean, content: @Composable () -> Unit) = AnimatedVisibility(visible) { Column { content() } }

@Composable
fun Bold(text: String) = Text(text, fontWeight = FontWeight.SemiBold)
