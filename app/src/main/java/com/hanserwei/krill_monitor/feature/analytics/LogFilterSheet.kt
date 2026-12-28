package com.hanserwei.krill_monitor.feature.analytics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TimePickerDialog
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.hanserwei.krill_monitor.R
import com.hanserwei.krill_monitor.core.model.Section
import com.hanserwei.krill_monitor.core.ui.PrivateContent
import com.hanserwei.krill_monitor.core.ui.ReadIssue
import com.hanserwei.krill_monitor.core.ui.dismissOnEscape
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

internal class PickerVisibility {
    val date = mutableStateOf(false)
    val time = mutableStateOf(false)
}

internal class FilterDraft(query: LogQuery) {
    val from = PickerVisibility()
    val until = PickerVisibility()
    val preset = mutableStateOf(query.preset)
    val start = mutableStateOf(query.range.start)
    val end = mutableStateOf(query.range.end)
    val model = mutableStateOf(query.model.orEmpty())
    val token = mutableStateOf(query.tokenId?.toString().orEmpty())
    val charge = mutableStateOf(query.charge)
    val protocol = mutableStateOf(query.protocol)
    val status = mutableStateOf(query.status)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogFilterSheet(
    repository: AnalyticsRepository,
    draft: FilterDraft,
    fixedKey: Boolean,
    onDismiss: () -> Unit,
    apply: (LogQuery) -> Unit,
) {
    var preset by draft.preset
    var start by draft.start
    var end by draft.end
    var model by draft.model
    var token by draft.token
    var charge by draft.charge
    var protocol by draft.protocol
    var status by draft.status
    var result by remember { mutableStateOf<Section<FilterOptions>?>(null) }
    LaunchedEffect(repository) { result = repository.options(includeKeys = !fixedKey) }
    val options = result?.data
    val invalidKey = token.isNotEmpty() && (token.toLongOrNull() ?: 0) <= 0
    val reversed = preset == null && start > end
    fun choosePeriod(choice: LogPreset?) {
        preset = choice
        if (choice != null) {
            val range = choice.range(Instant.now())
            start = range.start
            end = range.end
        }
    }
    ModalBottomSheet(
        contentWindowInsets = { WindowInsets.safeDrawing },
        modifier = Modifier.dismissOnEscape(onDismiss),
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(
            initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded),
        ),
    ) {
        PrivateContent {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                    .padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            ) {
                Text(stringResource(R.string.filter_logs), style = MaterialTheme.typography.headlineSmall)
                Column(
                    Modifier.padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column {
                        Text(stringResource(R.string.time_range), style = MaterialTheme.typography.titleSmall)
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            LogPreset.entries.forEach { choice ->
                                FilterChip(
                                    selected = preset == choice, onClick = { choosePeriod(choice) },
                                    label = { Text(stringResource(choice.label)) },
                                )
                            }
                            FilterChip(
                                selected = preset == null, onClick = { choosePeriod(null) },
                                label = { Text(stringResource(R.string.custom)) },
                            )
                        }
                        if (preset == null) {
                            DateTimeRow(draft.from, R.string.log_range_start, start, false) { start = it }
                            DateTimeRow(draft.until, R.string.log_range_end, end, true) { end = it }
                            if (reversed) Text(stringResource(R.string.range_invalid), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    if (result == null) LinearProgressIndicator(Modifier.fillMaxWidth())
                    ReadIssue(stringResource(R.string.identity), result?.error)
                    val names = options?.models?.data.orEmpty()
                    MenuField(
                        R.string.model, model, names, { it }, { model = it.orEmpty() },
                        edit = { model = it.take(512) },
                    )
                    ReadIssue(stringResource(R.string.model), options?.models?.error)
                    if (!fixedKey) {
                        MenuField(
                            R.string.api_key_id, token, options?.keys?.data.orEmpty(),
                            { key -> listOfNotNull("#" + key.id, key.name).joinToString("  ") },
                            { token = it?.id?.toString().orEmpty() },
                            edit = { if (it.length <= 19 && it.all { c -> c in '0'..'9' }) token = it },
                            numeric = true,
                        )
                        if (invalidKey) Text(stringResource(R.string.invalid_key_id), color = MaterialTheme.colorScheme.error)
                        ReadIssue(stringResource(R.string.api_key), options?.keys?.error)
                        Column {
                            Text(stringResource(R.string.charge_source), style = MaterialTheme.typography.titleSmall)
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                (listOf(null) + ChargeType.entries).forEach { option ->
                                    FilterChip(
                                        selected = charge == option, onClick = { charge = option },
                                        label = { Text(stringResource(option?.label ?: R.string.all)) },
                                    )
                                }
                            }
                        }
                    }
                    MenuField(
                        R.string.protocol, stringResource(protocol?.label ?: R.string.all), Protocol.entries,
                        { stringResource(it.label) }, { protocol = it },
                    )
                    MenuField(
                        R.string.request_status, stringResource(status?.label ?: R.string.all), StatusFilter.entries,
                        { stringResource(it.label) }, { status = it },
                    )
                }
                HorizontalDivider()
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            choosePeriod(LogPreset.Today)
                            model = ""
                            if (!fixedKey) token = ""
                            charge = null
                            protocol = null
                            status = null
                        },
                        modifier = Modifier.weight(1f),
                    ) { Text(stringResource(R.string.reset_filters)) }
                    Button(
                        enabled = !invalidKey && !reversed,
                        onClick = {
                            val range = preset?.range(Instant.now()) ?: TimeRange(start, end)
                            apply(LogQuery(range, preset, model.trim().ifEmpty { null }, token.toLongOrNull(), charge, protocol, status))
                        },
                        modifier = Modifier.weight(2f),
                    ) { Text(stringResource(R.string.apply_filters)) }
                }
            }
        }
    }
}

@Composable
private fun <T> MenuField(
    label: Int,
    value: String,
    options: List<T>,
    name: @Composable (T) -> String,
    choose: (T?) -> Unit,
    edit: ((String) -> Unit)? = null,
    numeric: Boolean = false,
) {
    var expanded by remember { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    fun select(item: T?) {
        choose(item)
        expanded = false
        focus.clearFocus()
    }
    val anchor = if (edit == null) ExposedDropdownMenuAnchorType.PrimaryNotEditable else ExposedDropdownMenuAnchorType.PrimaryEditable
    ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
        OutlinedTextField(
            value = value, readOnly = edit == null,
            onValueChange = { edit?.invoke(it); expanded = true },
            modifier = Modifier.fillMaxWidth().menuAnchor(anchor),
            singleLine = true, label = { Text(stringResource(label)) },
            placeholder = { Text(stringResource(R.string.all)) },
            keyboardOptions = KeyboardOptions(
                keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Ascii,
                autoCorrectEnabled = false,
            ),
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(
                    expanded = expanded,
                    modifier = if (edit == null) Modifier else Modifier.menuAnchor(ExposedDropdownMenuAnchorType.SecondaryEditable),
                )
            },
        )
        ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.heightIn(max = 280.dp)) {
            DropdownMenuItem(
                text = { Text(stringResource(R.string.all)) },
                onClick = { select(null) },
            )
            options.forEach { item ->
                val title = name(item)
                if (edit == null || title.contains(value, ignoreCase = true)) {
                    DropdownMenuItem(text = { Text(title) }, onClick = { select(item) })
                }
            }
        }
    }
}

@Composable
private fun DateTimeRow(
    picker: PickerVisibility, label: Int, value: LocalDateTime, isEnd: Boolean, change: (LocalDateTime) -> Unit,
) {
    var dateDialog by picker.date
    var timeDialog by picker.time
    FlowRow(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(stringResource(label), style = MaterialTheme.typography.labelLarge)
        OutlinedButton(onClick = { dateDialog = true }) { Text(value.toLocalDate().toString()) }
        OutlinedButton(onClick = { timeDialog = true }) { Text(DateTimeFormatter.ISO_LOCAL_TIME.format(value)) }
    }
    if (dateDialog) {
        // DatePicker encodes calendar days at UTC midnight, independent of the device zone.
        val state = rememberDatePickerState(value.toLocalDate().atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            modifier = Modifier.dismissOnEscape { dateDialog = false },
            onDismissRequest = { dateDialog = false },
            confirmButton = {
                TextButton(
                    enabled = state.selectedDateMillis != null,
                    onClick = {
                        val date = Instant.ofEpochMilli(requireNotNull(state.selectedDateMillis)).atOffset(ZoneOffset.UTC).toLocalDate()
                        change(date.atTime(value.toLocalTime()))
                        dateDialog = false
                    },
                ) { Text(stringResource(R.string.confirm_time)) }
            },
            dismissButton = { TextButton(onClick = { dateDialog = false }) { Text(stringResource(R.string.cancel)) } },
        ) { DatePicker(state, modifier = Modifier.verticalScroll(rememberScrollState())) }
    }
    if (timeDialog) {
        val state = rememberTimePickerState(value.hour, value.minute, is24Hour = true)
        TimePickerDialog(
            modifier = Modifier.dismissOnEscape { timeDialog = false },
            onDismissRequest = { timeDialog = false },
            title = { Text(stringResource(R.string.time_range)) },
            confirmButton = {
                TextButton(onClick = {
                    change(value.toLocalDate().atTime(LocalTime.of(state.hour, state.minute, if (isEnd) 59 else 0)))
                    timeDialog = false
                }) { Text(stringResource(R.string.confirm_time)) }
            },
            dismissButton = { TextButton(onClick = { timeDialog = false }) { Text(stringResource(R.string.cancel)) } },
        ) {
            val height = LocalWindowInfo.current.containerDpSize.height
            if (height < 480.dp * LocalDensity.current.fontScale) {
                TimeInput(state, Modifier.verticalScroll(rememberScrollState()))
            } else TimePicker(state)
        }
    }
}
