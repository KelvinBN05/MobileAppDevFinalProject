package edu.virginia.cs4720.crew.ui.today

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import edu.virginia.cs4720.crew.R
import edu.virginia.cs4720.crew.StepUiState
import edu.virginia.cs4720.crew.data.Dates
import edu.virginia.cs4720.crew.ui.theme.CrewTheme
import java.time.format.DateTimeFormatter

/** Daily step goal until the Settings screen (R25, DataStore) provides one. */
const val DEFAULT_STEP_GOAL = 8_000

/**
 * 02 / TODAY — navigation placeholder. Only the step card (XP-3 integration) lives here; the
 * calorie/protein summary, entries, date picker and share (R5–R9) are owned by the partner work
 * stream, which can drop [StepCard] into the finished screen.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TodayScreen(
    steps: StepUiState,
    onEnableSteps: (permissionGranted: Boolean) -> Unit,
    onOpenSettings: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("Today")
                        Text(
                            Dates.today().format(DateTimeFormatter.ofPattern("EEE, MMM d yyyy")),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onOpenSettings) {
                        Icon(painterResource(R.drawable.ic_settings), contentDescription = "Settings")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            StepCard(steps = steps, goal = DEFAULT_STEP_GOAL, onEnable = onEnableSteps)

            DailyLogs()


        }
    }
}

/**
 * XP-3 / N9: the ACTIVITY_RECOGNITION permission is requested only when the user taps
 * "Count my steps", with a rationale. If denied, the card explains and stays out of the way.
 */
@Composable
fun StepCard(steps: StepUiState, goal: Int, onEnable: (permissionGranted: Boolean) -> Unit) {
    var denied by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        onEnable(granted)
    }

    if (!steps.sensorAvailable) return // No step counter (e.g. most emulators): hide the card.

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (steps.active) {
                Row {
                    Text("Steps", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text(
                        "%,d / %,d".format(steps.todaySteps, goal),
                        style = MaterialTheme.typography.titleMedium,
                    )
                }
                LinearProgressIndicator(
                    progress = { (steps.todaySteps.toFloat() / goal).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    "This week: %,d steps · shared with your crew leaderboard".format(steps.weekSteps),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Text("Count your steps", style = MaterialTheme.typography.titleMedium)
                Text(
                    if (denied) {
                        "Physical activity permission was denied. You can still log workouts; " +
                            "enable it in system settings to add steps to the crew leaderboard."
                    } else {
                        "Crew uses your phone's step counter to show daily steps and rank your crew " +
                            "by steps each week. Only your weekly total is shared."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        if (steps.permissionGranted || Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
                            onEnable(true)
                        } else {
                            launcher.launch(Manifest.permission.ACTIVITY_RECOGNITION)
                        }
                    }) { Text("Count my steps") }
                    if (denied) TextButton(onClick = { denied = false }) { Text("Dismiss") }
                }
            }
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun TodayPreview() {
    CrewTheme {
        TodayScreen(
            steps = StepUiState(sensorAvailable = true, permissionGranted = true, enabled = true, todaySteps = 6420, weekSteps = 24100),
            onEnableSteps = {}, onOpenSettings = {},
        )
    }
}


@Composable
private fun DailyLogs() {
    var text by rememberSaveable { mutableStateOf("Loading entries…") }
    androidx.compose.runtime.DisposableEffect(Unit) {
        val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
        val registrations = mutableListOf<com.google.firebase.firestore.ListenerRegistration>()
        val meals = mutableListOf<com.google.firebase.firestore.DocumentSnapshot>()
        val workouts = mutableListOf<com.google.firebase.firestore.DocumentSnapshot>()
        fun refresh() {
            val kcal = meals.sumOf { (it.getDouble("kcal") ?: 0.0) * (it.getDouble("servings") ?: 1.0) }
            val protein = meals.sumOf { (it.getDouble("protein") ?: 0.0) * (it.getDouble("servings") ?: 1.0) }
            text = "%.0f kcal · %.0f g protein\n\n".format(kcal, protein) +
                (meals + workouts).joinToString("\n") { it.getString("name") ?: "Workout" }.ifEmpty { "No entries today." }
        }
        if (uid != null) {
            listOf("meals" to meals, "workouts" to workouts).forEach { (collection, target) ->
                registrations += com.google.firebase.firestore.FirebaseFirestore.getInstance()
                    .collection("users/$uid/$collection").whereEqualTo("day", Dates.dayKey())
                    .addSnapshotListener { snapshot, error ->
                        if (error != null) text = "Unable to load entries: ${error.localizedMessage}"
                        else if (snapshot != null) { target.clear(); target.addAll(snapshot.documents); refresh() }
                    }
            }
        }
        onDispose { registrations.forEach { it.remove() } }
    }
    Card(Modifier.fillMaxWidth()) { Text(text, Modifier.padding(16.dp)) }
}
