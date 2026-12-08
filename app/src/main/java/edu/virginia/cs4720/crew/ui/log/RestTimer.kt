package edu.virginia.cs4720.crew.ui.log

import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay

/** Store an elapsed-realtime deadline, so a delayed UI tick never lengthens a rest. */
@Composable
fun RestTimer() {
    var durationInput by rememberSaveable { mutableStateOf("90") }
    var remaining by rememberSaveable { mutableLongStateOf(90_000L) }
    var deadline by rememberSaveable { mutableLongStateOf(0L) }
    var finished by rememberSaveable { mutableStateOf(false) }
    val running = deadline != 0L
    val duration = durationInput.toLongOrNull()?.takeIf { it in 1..3600 }

    LaunchedEffect(deadline) {
        while (deadline != 0L) {
            remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
            if (remaining == 0L) {
                deadline = 0L
                finished = true
            } else delay(200)
        }
    }

    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Rest timer", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = durationInput,
                onValueChange = { value ->
                    durationInput = value
                    value.toLongOrNull()?.takeIf { it in 1..3600 }?.let { remaining = it * 1000 }
                    finished = false
                },
                enabled = !running,
                label = { Text("Rest duration (seconds)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                isError = duration == null,
                supportingText = { Text("Choose 1–3600 seconds") },
            )
            val seconds = (remaining + 999) / 1000
            Text("%02d:%02d".format(seconds / 60, seconds % 60), style = MaterialTheme.typography.headlineMedium)
            if (finished) Text("Rest finished. Ready for your next set.")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(enabled = !running && duration != null, onClick = {
                    if (remaining == 0L) remaining = duration!! * 1000
                    finished = false
                    deadline = SystemClock.elapsedRealtime() + remaining
                }) { Text(if (remaining == (duration ?: 90) * 1000) "Start" else "Resume") }
                OutlinedButton(enabled = running, onClick = {
                    remaining = (deadline - SystemClock.elapsedRealtime()).coerceAtLeast(0L)
                    deadline = 0L
                    finished = remaining == 0L
                }) { Text("Pause") }
                TextButton(enabled = duration != null, onClick = {
                    deadline = 0L
                    remaining = duration!! * 1000
                    finished = false
                }) { Text("Reset") }
            }
        }
    }
}
