package com.spreedly.example.screens.googlepay

import android.annotation.SuppressLint
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.window.Dialog
import com.spreedly.example.screens.common.PaymentProviderMultiSelector
import com.spreedly.example.screens.common.PaymentProviderSelector
import com.spreedly.example.ui.theme.Spacing
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset

@Composable
internal fun SectionTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier = modifier, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
}

/** How a [SectionCard] behaves: a group with required fields stays open, the others can be folded. */
internal enum class SectionExpansion { ALWAYS_OPEN, START_OPEN, START_CLOSED }

/**
 * One group of related controls on an outlined card, with a title and an optional one-line hint. A
 * [SectionExpansion.START_OPEN] or [SectionExpansion.START_CLOSED] group folds when its header is tapped. The
 * group is held open, with no fold control, while [hasError] is true so a problem is never hidden.
 */
@Composable
internal fun SectionCard(
    title: String,
    modifier: Modifier = Modifier,
    hint: String? = null,
    expansion: SectionExpansion = SectionExpansion.ALWAYS_OPEN,
    hasError: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    var open by rememberSaveable(title) { mutableStateOf(expansion != SectionExpansion.START_CLOSED) }
    val locked = expansion == SectionExpansion.ALWAYS_OPEN || hasError
    val expanded = locked || open
    OutlinedCard(modifier = modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier.padding(Spacing.md),
            verticalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (locked) {
                SectionTitle(title)
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(
                            mergeDescendants = true,
                        ) { stateDescription = if (expanded) "Expanded" else "Collapsed" }
                        .clickable(
                            onClickLabel = if (expanded) "Collapse $title" else "Expand $title",
                            role = Role.Button,
                        ) { open = !open },
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    SectionTitle(title)
                    Icon(
                        imageVector = Icons.Filled.ArrowDropDown,
                        contentDescription = null,
                        modifier = Modifier.rotate(if (expanded) EXPANDED_ARROW_DEGREES else 0f),
                    )
                }
            }
            if (expanded) {
                hint?.let {
                    Text(
                        it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                content()
            }
        }
    }
}

private const val EXPANDED_ARROW_DEGREES = 180f

/** The SDK's message for a field that has no text field of its own to show it; nothing when there is none. */
@Composable
internal fun GooglePayFieldError(message: String?) {
    message?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
}

/** Small caption above a control. */
@Composable
internal fun FieldLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun GooglePayTextField(
    label: String,
    value: String,
    error: String?,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    capitalization: KeyboardCapitalization = KeyboardCapitalization.None,
    hint: String? = null,
    masked: Boolean = false,
    onFocusLost: (() -> Unit)? = null,
    onValueChange: (String) -> Unit,
) {
    var hadFocus by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = (error ?: hint)?.let { { Text(it) } },
        singleLine = true,
        visualTransformation = if (masked) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType, capitalization = capitalization),
        // Material's default error text is generic; say what is wrong so a screen reader announces it.
        modifier = modifier
            .fillMaxWidth()
            .onFocusChanged { state ->
                if (hadFocus && !state.isFocused) onFocusLost?.invoke()
                hadFocus = state.isFocused
            }
            .semantics { error?.let { error(it) } },
    )
}

/** Exclusive choices as the app's shared chip selector, under a caption. */
@SuppressLint("ComposeUnstableCollections") // small static option lists
@Composable
internal fun <T> ChoiceRow(
    label: String,
    options: List<Pair<T, String>>,
    selected: T,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(label)
        PaymentProviderSelector(
            providers = options.map { it.first },
            selectedProvider = selected,
            getLabel = { value -> options.first { it.first == value }.second },
            onProviderSelected = onSelect,
            enabled = true,
        )
    }
}

/** Several independent choices as the app's shared multi-select chips, under a caption. */
@SuppressLint("ComposeUnstableCollections") // small static option lists
@Composable
internal fun <T> ChipGroup(
    label: String,
    options: List<Pair<T, String>>,
    selected: Set<T>,
    modifier: Modifier = Modifier,
    onToggle: (T, Boolean) -> Unit,
) {
    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.xs)) {
        FieldLabel(label)
        PaymentProviderMultiSelector(
            providers = options.map { it.first },
            selectedProviders = selected,
            getLabel = { value -> options.first { it.first == value }.second },
            onProviderToggled = { value -> onToggle(value, value !in selected) },
            enabled = true,
        )
    }
}

@Composable
internal fun SwitchRow(
    label: String,
    checked: Boolean,
    modifier: Modifier = Modifier,
    description: String? = null,
    onCheckedChange: (Boolean) -> Unit,
) {
    // The whole row is the switch, so a screen reader reads the label and description with the state.
    Row(
        modifier = modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Spacing.xxs)) {
            Text(label)
            description?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

/** A short status line that a screen reader announces when it appears or changes. */
@Composable
internal fun PoliteNote(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = MaterialTheme.typography.bodyMedium,
) {
    Text(text = text, style = style, modifier = modifier.semantics { liveRegion = LiveRegionMode.Polite })
}

/** A read-only field with a chevron that opens a menu of [options]; it looks like a field, not a button. */
@OptIn(ExperimentalMaterial3Api::class)
@SuppressLint("ComposeUnstableCollections") // small static option lists
@Composable
internal fun <T> GooglePayDropdown(
    label: String,
    selected: String,
    options: List<Pair<T, String>>,
    modifier: Modifier = Modifier,
    onSelect: (T) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }, modifier = modifier) {
        OutlinedTextField(
            value = selected,
            onValueChange = {},
            readOnly = true,
            singleLine = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            modifier = Modifier
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth(),
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            options.forEach { (value, text) ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        expanded = false
                        onSelect(value)
                    },
                )
            }
        }
    }
}

/**
 * A date-time field for Google's RFC 3339 values. The shopper taps Pick, chooses a day and a time in their own
 * time zone, and the field fills in the UTC text Google wants. Typing the text still works, and clearing it
 * leaves an optional field empty. Under the field, a valid value is shown again in plain local words.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GooglePayDateTimeField(
    label: String,
    value: String,
    error: String?,
    hint: String?,
    modifier: Modifier = Modifier,
    onValueChange: (String) -> Unit,
) {
    val zone = remember { ZoneId.systemDefault() }
    val locale = LocalConfiguration.current.locales[0]
    var picking by remember { mutableStateOf(PickStep.None) }
    var pickedDate by remember { mutableStateOf<LocalDate?>(null) }
    val readable = GooglePayDateTime.readable(value, zone, locale)
    val supporting = error ?: listOfNotNull(
        readable?.let { "Local time: $it" },
        hint,
    ).joinToString("\n").ifBlank { null }
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        isError = error != null,
        supportingText = supporting?.let { { Text(it) } },
        singleLine = true,
        trailingIcon = { TextButton(onClick = { picking = PickStep.Date }) { Text("Pick") } },
        modifier = modifier.fillMaxWidth(),
    )
    val start = GooglePayDateTime.pickerStart(value, Instant.now(), zone)
    when (picking) {
        PickStep.Date -> {
            val state = rememberDatePickerState(
                initialSelectedDateMillis = start.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            )
            DatePickerDialog(
                onDismissRequest = { picking = PickStep.None },
                confirmButton = {
                    TextButton(
                        enabled = state.selectedDateMillis != null,
                        onClick = {
                            pickedDate = state.selectedDateMillis?.let {
                                Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
                            }
                            picking = PickStep.Time
                        },
                    ) { Text("Next") }
                },
                dismissButton = { TextButton(onClick = { picking = PickStep.None }) { Text("Cancel") } },
            ) { DatePicker(state = state) }
        }
        PickStep.Time -> {
            val state = rememberTimePickerState(
                initialHour = start.hour,
                initialMinute = start.minute,
                is24Hour = false,
            )
            Dialog(onDismissRequest = { picking = PickStep.None }) {
                OutlinedCard {
                    Column(
                        modifier = Modifier.padding(Spacing.md),
                        verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                    ) {
                        Text("Pick a time (your time zone)", style = MaterialTheme.typography.titleSmall)
                        TimePicker(state = state)
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.sm)) {
                            TextButton(onClick = { picking = PickStep.None }) { Text("Cancel") }
                            TextButton(
                                onClick = {
                                    pickedDate?.let {
                                        onValueChange(GooglePayDateTime.toRfc3339(it, state.hour, state.minute, zone))
                                    }
                                    picking = PickStep.None
                                },
                            ) { Text("Set") }
                        }
                    }
                }
            }
        }
        PickStep.None -> Unit
    }
}

private enum class PickStep { None, Date, Time }
