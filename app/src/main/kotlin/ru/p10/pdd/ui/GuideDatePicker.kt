package ru.p10.pdd.ui

import android.content.res.Configuration
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDefaults
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

private val russian = Locale.forLanguageTag("ru-RU")
private val eventDateFormat = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(russian)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun GuideDatePicker(date: String, onDateChange: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val selectedDate = date.takeIf(String::isNotEmpty)?.let(LocalDate::parse)
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Дата события (необязательно)", style = MaterialTheme.typography.bodyMedium)
        OutlinedButton(onClick = { open = true }, modifier = Modifier.testTag("guide.date.open")) {
            Text(selectedDate?.format(eventDateFormat) ?: "Выбрать дату")
        }
        if (selectedDate != null) {
            TextButton(onClick = { onDateChange("") }) { Text("Сбросить дату") }
        }
    }
    if (!open) return

    val configuration = LocalConfiguration.current
    val russianConfiguration = remember(configuration) {
        Configuration(configuration).apply { setLocale(russian) }
    }
    CompositionLocalProvider(LocalConfiguration provides russianConfiguration) {
        val picker = rememberDatePickerState(
            initialSelectedDateMillis = selectedDate?.atStartOfDay(ZoneOffset.UTC)?.toInstant()?.toEpochMilli()
        )
        val selectedMillis = picker.selectedDateMillis
        DatePickerDialog(
            onDismissRequest = { open = false },
            modifier = Modifier.testTag("guide.date.dialog"),
            colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
            confirmButton = {
                TextButton(
                    enabled = selectedMillis != null,
                    modifier = Modifier.testTag("guide.date.confirm"),
                    onClick = {
                        selectedMillis?.let {
                            onDateChange(Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate().toString())
                        }
                        open = false
                    }
                ) { Text("Выбрать") }
            },
            dismissButton = { TextButton(onClick = { open = false }) { Text("Отмена") } }
        ) {
            DatePicker(
                state = picker,
                colors = DatePickerDefaults.colors(containerColor = MaterialTheme.colorScheme.surface),
                title = {
                    Text(
                        "Дата события", Modifier.padding(start = 24.dp, top = 16.dp),
                        style = MaterialTheme.typography.labelLarge
                    )
                },
                headline = {
                    val headline = selectedMillis?.let {
                        Instant.ofEpochMilli(it).atOffset(ZoneOffset.UTC).toLocalDate().format(eventDateFormat)
                    }
                    Text(headline ?: "Выберите день", Modifier.padding(start = 24.dp),
                        style = MaterialTheme.typography.headlineSmall)
                }
            )
        }
    }
}
