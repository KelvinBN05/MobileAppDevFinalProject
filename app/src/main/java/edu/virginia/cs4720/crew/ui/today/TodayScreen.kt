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
import androidx.compose.runtime.collectAsState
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
    val settingsContext = androidx.compose.ui.platform.LocalContext.current
    val settingsRepository = androidx.compose.runtime.remember { edu.virginia.cs4720.crew.data.SettingsRepository(settingsContext) }
    val settings by settingsRepository.settings.collectAsState(initial = edu.virginia.cs4720.crew.data.CrewSettings())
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
            StepCard(steps = steps, goal = settings.steps, onEnable = onEnableSteps)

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
    val context = androidx.compose.ui.platform.LocalContext.current
    val settingsRepository = androidx.compose.runtime.remember { edu.virginia.cs4720.crew.data.SettingsRepository(context) }
    val settings by settingsRepository.settings.collectAsState(initial = edu.virginia.cs4720.crew.data.CrewSettings())
    var day by rememberSaveable { mutableStateOf(Dates.dayKey()) }
    var meals by androidx.compose.runtime.remember { mutableStateOf<List<com.google.firebase.firestore.DocumentSnapshot>>(emptyList()) }
    var workouts by androidx.compose.runtime.remember { mutableStateOf<List<com.google.firebase.firestore.DocumentSnapshot>>(emptyList()) }
    var mealLoaded by androidx.compose.runtime.remember { mutableStateOf(false) }
    var workoutLoaded by androidx.compose.runtime.remember { mutableStateOf(false) }
    var error by androidx.compose.runtime.remember { mutableStateOf("") }
    val uid = com.google.firebase.auth.FirebaseAuth.getInstance().currentUser?.uid
    androidx.compose.runtime.DisposableEffect(day, uid) {
        meals = emptyList(); workouts = emptyList(); error = ""
        mealLoaded = false; workoutLoaded = false
        val registrations = mutableListOf<com.google.firebase.firestore.ListenerRegistration>()
        if (uid == null) error = "Sign in to see your entries."
        else listOf("meals", "workouts").forEach { collection ->
            registrations += com.google.firebase.firestore.FirebaseFirestore.getInstance()
                .collection("users/$uid/$collection").whereEqualTo("day", day)
                .addSnapshotListener { snapshot, failure ->
                    if (failure != null) error = "Unable to load entries. Check your connection and try another date."
                    else if (snapshot != null) {
                        val entries = snapshot.documents.sortedByDescending { it.getTimestamp("createdAt") }
                        if (collection == "meals") { meals = entries; mealLoaded = true }
                        else { workouts = entries; workoutLoaded = true }
                    }
                }
        }
        onDispose { registrations.forEach { it.remove() } }
    }
    val ready = mealLoaded && workoutLoaded && error.isEmpty()
    val calories = meals.sumOf { (it.getDouble("kcal") ?: 0.0) * (it.getDouble("servings") ?: 1.0) }
    val protein = meals.sumOf { (it.getDouble("protein") ?: 0.0) * (it.getDouble("servings") ?: 1.0) }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedDateButton(day) {
            val selected = java.time.LocalDate.parse(day)
            android.app.DatePickerDialog(context, { _, year, month, date ->
                day = java.time.LocalDate.of(year, month + 1, date).toString()
            }, selected.year, selected.monthValue - 1, selected.dayOfMonth).show()
        }
        TextButton(onClick = { day = Dates.dayKey() }) { Text("Today") }
    }
    when {
        error.isNotEmpty() -> Text(error, color = MaterialTheme.colorScheme.error)
        !ready -> Text("Loading entries…")
        else -> {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("%.0f kcal · %.1f g protein".format(calories, protein), style = MaterialTheme.typography.titleLarge)
                    Text("Goals: ${settings.calories} kcal · ${settings.protein} g protein")
                    Text("${meals.size} meals · ${workouts.size} workouts")
                }
            }
            if (meals.isEmpty() && workouts.isEmpty()) Text("No entries for this date.")
            meals.forEach { meal ->
                androidx.compose.runtime.key(meal.reference.path) {
                val servings = meal.getDouble("servings") ?: 1.0
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(meal.getString("name").orEmpty(), style = MaterialTheme.typography.titleMedium)
                        Text("${meal.getString("mealType").orEmpty()} · $servings servings")
                        Text("%.0f kcal · %.1f g protein".format((meal.getDouble("kcal") ?: 0.0) * servings, (meal.getDouble("protein") ?: 0.0) * servings))
                        Text(if (meal.getBoolean("shared") == true) "Shared with crew" else "Private")
                        EntryActions(meal, workout = false)
                    }
                }
                }
            }
            workouts.forEach { workout ->
                androidx.compose.runtime.key(workout.reference.path) {
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(16.dp)) {
                        Text(workout.getString("name") ?: "Workout", style = MaterialTheme.typography.titleMedium)
                        Text("${workout.getLong("durationMin") ?: 0} min · ${(workout.get("exercises") as? List<*>)?.size ?: 0} exercises")
                        Text(if (workout.getBoolean("shared") == true) "Shared with crew" else "Private")
                        EntryActions(workout, workout = true)
                    }
                }
                }
            }
            Button(onClick = {
                val summary = "Crew summary · $day\n" +
                    "%.0f kcal · %.1f g protein\n".format(calories, protein) +
                    "${meals.size} meals · ${workouts.size} workouts"
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(android.content.Intent.EXTRA_TEXT, summary)
                }
                context.startActivity(android.content.Intent.createChooser(send, "Share daily summary"))
            }) { Text("Share this day's summary") }
        }
    }
}

@Composable
private fun OutlinedDateButton(day: String, onClick: () -> Unit) {
    androidx.compose.material3.OutlinedButton(onClick = onClick) { Text(day) }
}
