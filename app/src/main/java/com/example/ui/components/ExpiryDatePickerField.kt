package com.example.ui.components

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.PdfDocumentGenerator
import java.util.Calendar
import java.util.TimeZone

/**
 * Pure timezone-safe conversion helpers between Material 3 DatePicker UTC midnight
 * timestamps and local epoch milliseconds displayed by [PdfDocumentGenerator.formatDate].
 */
object ExpiryDateHelper {

    private val utcTimeZone: TimeZone
        get() = TimeZone.getTimeZone("UTC")

    /**
     * Converts the UTC date selected in Material 3 [DatePicker] into local end-of-day
     * epoch milliseconds in [timeZone], so [PdfDocumentGenerator.formatDate] always
     * formats the exact same calendar date without timezone off-by-one shifts and
     * selecting today does not immediately mark newly received stock as expired.
     */
    fun utcPickerMillisToLocalEpoch(
        utcPickerMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val utcCal = Calendar.getInstance(utcTimeZone).apply {
            timeInMillis = utcPickerMillis
        }
        val year = utcCal.get(Calendar.YEAR)
        val month = utcCal.get(Calendar.MONTH)
        val day = utcCal.get(Calendar.DAY_OF_MONTH)

        return Calendar.getInstance(timeZone).apply {
            clear()
            set(year, month, day, 23, 59, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis
    }

    /**
     * Converts a stored [epochMillis] (`0L` = no expiry) back into UTC midnight
     * millis suitable for Material 3 [rememberDatePickerState].
     */
    fun localEpochToUtcPickerMillis(
        epochMillis: Long,
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long? {
        if (epochMillis <= 0L) return null
        val localCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = epochMillis
        }
        val year = localCal.get(Calendar.YEAR)
        val month = localCal.get(Calendar.MONTH)
        val day = localCal.get(Calendar.DAY_OF_MONTH)

        return Calendar.getInstance(utcTimeZone).apply {
            clear()
            set(year, month, day, 0, 0, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /**
     * Returns today's local calendar date expressed as UTC midnight millis for
     * comparison against Material 3 [DatePicker] UTC timestamps.
     */
    fun todayUtcPickerMillis(
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long = localEpochToUtcPickerMillis(nowMillis.coerceAtLeast(1L), timeZone)!!

    /**
     * Returns true when [utcPickerMillis] represents a calendar day strictly before today
     * in [timeZone].
     */
    fun isPastUtcPickerDate(
        utcPickerMillis: Long,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Boolean {
        val utcCal = Calendar.getInstance(utcTimeZone).apply {
            timeInMillis = utcPickerMillis
        }
        val pickedDayUtc = Calendar.getInstance(utcTimeZone).apply {
            clear()
            set(
                utcCal.get(Calendar.YEAR),
                utcCal.get(Calendar.MONTH),
                utcCal.get(Calendar.DAY_OF_MONTH),
                0,
                0,
                0
            )
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        return pickedDayUtc < todayUtcPickerMillis(nowMillis, timeZone)
    }

    /**
     * Computes a default future expiry timestamp [days] calendar days from [nowMillis]
     * in [timeZone], normalized to end-of-day.
     */
    fun daysFromTodayEpoch(
        days: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault()
    ): Long {
        val nowCal = Calendar.getInstance(timeZone).apply {
            timeInMillis = nowMillis
        }
        return Calendar.getInstance(timeZone).apply {
            clear()
            set(
                nowCal.get(Calendar.YEAR),
                nowCal.get(Calendar.MONTH),
                nowCal.get(Calendar.DAY_OF_MONTH),
                23,
                59,
                59
            )
            set(Calendar.MILLISECOND, 999)
            add(Calendar.DAY_OF_YEAR, days)
        }.timeInMillis
    }
}

/**
 * Read-only expiry date field that opens a Material 3 [DatePickerDialog] when tapped,
 * displays the date using [PdfDocumentGenerator.formatDate], and includes a Clear action
 * to reset the batch to no expiry (`0L`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExpiryDatePickerField(
    expiryEpochMillis: Long,
    onExpiryEpochMillisChange: (Long) -> Unit,
    dateFormat: String,
    allowPastDates: Boolean = false,
    modifier: Modifier = Modifier,
    label: String = stringResource(R.string.expiry_date_label),
    testTagPrefix: String = "expiry_date"
) {
    var showPicker by remember { mutableStateOf(false) }
    var showPastDateError by remember { mutableStateOf(false) }

    val displayValue = if (expiryEpochMillis > 0L) {
        PdfDocumentGenerator.formatDate(expiryEpochMillis, dateFormat)
    } else {
        stringResource(R.string.expiry_date_none)
    }

    val interactionSource = remember { MutableInteractionSource() }
    LaunchedEffect(interactionSource) {
        interactionSource.interactions.collect { interaction ->
            if (interaction is PressInteraction.Release) {
                showPicker = true
            }
        }
    }

    OutlinedTextField(
        value = displayValue,
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        label = { Text(label) },
        interactionSource = interactionSource,
        isError = showPastDateError,
        supportingText = if (showPastDateError) {
            { Text(stringResource(R.string.expiry_date_past_blocked)) }
        } else null,
        trailingIcon = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (expiryEpochMillis > 0L) {
                    IconButton(
                        onClick = {
                            showPastDateError = false
                            onExpiryEpochMillisChange(0L)
                        },
                        modifier = Modifier.testTag("${testTagPrefix}_clear_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Close,
                            contentDescription = stringResource(R.string.expiry_date_clear_cd)
                        )
                    }
                }
                IconButton(
                    onClick = { showPicker = true },
                    modifier = Modifier.testTag("${testTagPrefix}_calendar_btn")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CalendarMonth,
                        contentDescription = stringResource(R.string.expiry_date_open_picker_cd)
                    )
                }
            }
        },
        modifier = modifier
            .fillMaxWidth()
            .testTag("${testTagPrefix}_field")
    )

    if (showPicker) {
        val todayUtc = ExpiryDateHelper.todayUtcPickerMillis()
        val initialUtc = ExpiryDateHelper.localEpochToUtcPickerMillis(expiryEpochMillis) ?: todayUtc
        val currentYear = Calendar.getInstance().get(Calendar.YEAR)

        val datePickerState = rememberDatePickerState(
            initialSelectedDateMillis = initialUtc,
            selectableDates = object : SelectableDates {
                override fun isSelectableDate(utcTimeMillis: Long): Boolean {
                    return allowPastDates || !ExpiryDateHelper.isPastUtcPickerDate(utcTimeMillis)
                }

                override fun isSelectableYear(year: Int): Boolean {
                    return allowPastDates || year >= currentYear
                }
            }
        )

        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedUtc = datePickerState.selectedDateMillis
                        if (selectedUtc == null) {
                            showPicker = false
                        } else if (!allowPastDates && ExpiryDateHelper.isPastUtcPickerDate(selectedUtc)) {
                            showPastDateError = true
                            showPicker = false
                        } else {
                            showPastDateError = false
                            onExpiryEpochMillisChange(
                                ExpiryDateHelper.utcPickerMillisToLocalEpoch(selectedUtc)
                            )
                            showPicker = false
                        }
                    },
                    modifier = Modifier.testTag("${testTagPrefix}_dialog_confirm_btn")
                ) {
                    Text(stringResource(R.string.expiry_date_select_action))
                }
            },
            dismissButton = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            showPastDateError = false
                            onExpiryEpochMillisChange(0L)
                            showPicker = false
                        },
                        modifier = Modifier.testTag("${testTagPrefix}_dialog_clear_btn")
                    ) {
                        Text(stringResource(R.string.expiry_date_clear))
                    }
                    TextButton(onClick = { showPicker = false }) {
                        Text(stringResource(R.string.action_cancel))
                    }
                }
            }
        ) {
            DatePicker(
                state = datePickerState,
                title = {
                    Text(
                        text = stringResource(R.string.expiry_date_pick_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(start = 24.dp, top = 16.dp, end = 12.dp)
                    )
                }
            )
        }
    }
}
