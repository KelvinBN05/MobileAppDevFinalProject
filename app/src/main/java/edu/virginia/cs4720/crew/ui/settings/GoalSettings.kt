package edu.virginia.cs4720.crew.ui.settings

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import edu.virginia.cs4720.crew.data.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@Composable
fun GoalSettings() {
    val context = LocalContext.current
    val repository = remember { SettingsRepository(context) }
    val settings by repository.settings.collectAsState(initial = null)
    val current = settings ?: return
    var calories by rememberSaveable(current.calories) { mutableStateOf(current.calories.toString()) }
    var protein by rememberSaveable(current.protein) { mutableStateOf(current.protein.toString()) }
    var steps by rememberSaveable(current.steps) { mutableStateOf(current.steps.toString()) }
    var meals by rememberSaveable(current.shareMeals) { mutableStateOf(current.shareMeals) }
    var workouts by rememberSaveable(current.shareWorkouts) { mutableStateOf(current.shareWorkouts) }
    var pounds by rememberSaveable(current.pounds) { mutableStateOf(current.pounds) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Row { Text("Show weights in pounds"); Switch(pounds, { pounds = it }) }
    Text("Daily goals", style = MaterialTheme.typography.titleMedium)
    OutlinedTextField(calories, { calories = it }, label = { Text("Calories (1–20000)") }, singleLine = true)
    OutlinedTextField(protein, { protein = it }, label = { Text("Protein grams (1–2000)") }, singleLine = true)
    OutlinedTextField(steps, { steps = it }, label = { Text("Steps (1–100000)") }, singleLine = true)
    Row { Text("Share meals by default"); Switch(meals, { meals = it }) }
    Row { Text("Share workouts by default"); Switch(workouts, { workouts = it }) }
    Text("Sharing still requires crew membership.", style = MaterialTheme.typography.bodySmall)
    Text(message)
    Button(enabled = !busy, onClick = {
        val c = calories.toIntOrNull(); val p = protein.toIntOrNull(); val s = steps.toIntOrNull()
        if (c == null || c !in 1..20000 || p == null || p !in 1..2000 || s == null || s !in 1..100000) message = "Enter whole numbers within the listed ranges."
        else {
            busy = true
            scope.launch {
                try { repository.save(CrewSettings(c, p, s, meals, workouts, pounds)); message = "Settings saved." }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { message = "Couldn't save settings. Try again." }
                finally { busy = false }
            }
        }
    }) { Text(if (busy) "Saving…" else "Save settings") }
}
