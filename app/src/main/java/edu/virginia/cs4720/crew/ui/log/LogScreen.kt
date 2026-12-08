package edu.virginia.cs4720.crew.ui.log

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import kotlinx.coroutines.CancellationException
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import edu.virginia.cs4720.crew.data.*
import kotlinx.coroutines.launch

class LogViewModel : ViewModel() {
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf(""); private set
    var savedCount by mutableIntStateOf(0); private set
    fun save(workout: Boolean, name: String, numbers: List<String>, servings: String, type: String, shared: Boolean, exercise: String, reps: String, weight: String, servingSize: String) {
        if (busy) return
        val values = numbers.map { it.toDoubleOrNull() }
        val count = servings.toDoubleOrNull()
        if (name.trim().length !in 1..80 || values.any { it == null || !it.isFinite() || it < 0 } ||
            (!workout && (count == null || count !in 0.01..50.0)) ||
            (workout && (exercise.isBlank() || reps.toIntOrNull() == null || reps.toInt() < 1 || weight.toDoubleOrNull() == null || weight.toDouble() < 0))) {
            message = "Enter a name and valid, nonnegative numbers."; return
        }
        if ((!workout && (values[0]!! > 20000 || values.drop(1).any { it!! > 2000 })) || (workout && values[0]!! > 1440)) {
            message = "One or more values exceed the allowed limit."; return
        }
        if (!workout && (type !in listOf("breakfast", "lunch", "dinner", "snack") || servingSize.trim().length !in 1..80)) {
            message = "Enter a serving size (for example, 100 g)."; return
        }
        busy = true; message = ""
        viewModelScope.launch {
            try {
                val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("Sign in first.")
                val db = FirebaseFirestore.getInstance()
                val profile = db.document("users/$uid").get().await()
                val crewId = profile.getString("crewId")
                require(!shared || crewId != null) { "Join a crew before sharing, or save privately." }
                val collection = if (workout) "workouts" else "meals"
                val ref = db.collection("users/$uid/$collection").document()
                val day = Dates.dayKey()
                val data = mutableMapOf<String, Any>("name" to name.trim(), "shared" to shared, "day" to day, "createdAt" to FieldValue.serverTimestamp())
                if (workout) {
                    data["durationMin"] = values[0]!!.toInt()
                    data["exercises"] = listOf(mapOf("name" to exercise.trim(), "sets" to listOf(mapOf("reps" to reps.toInt(), "weightKg" to weight.toDouble()))))
                } else {
                    listOf("kcal", "protein", "carbs", "fat").forEachIndexed { i, key -> data[key] = values[i]!! }
                    data["mealType"] = type; data["servings"] = count!!; data["servingSize"] = servingSize.trim()
                }
                val batch = db.batch(); batch.set(ref, data)
                val crew = CrewRepository(db, UserRepository(db))
                if (shared && crewId != null) crew.addPostToBatch(batch, crewId, uid, profile.getString("displayName").orEmpty(), if (workout) PostType.WORKOUT else PostType.MEAL, ref.id, if (workout) name.trim() else "${name.trim()} · ${values[0]!! * count!!} kcal · ${values[1]!! * count} g protein", day)
                if (workout && crewId != null) {
                    // Increment only workouts here; preserve steps maintained by StepRepository.
                    batch.set(db.document("crews/$crewId/weekly/${Dates.weekId()}_$uid"), mapOf("uid" to uid, "weekId" to Dates.weekId(), "workouts" to FieldValue.increment(1), "steps" to FieldValue.increment(0), "updatedAt" to FieldValue.serverTimestamp()), com.google.firebase.firestore.SetOptions.merge())
                }
                batch.commit().await(); savedCount++; message = if (workout) "Workout saved." else "Meal saved. Find it on Today."
            } catch (e: CancellationException) { throw e } catch (e: Exception) { message = e.toFirestoreMessage() }
            finally { busy = false }
        }
    }
}

@Composable
fun LogScreen(vm: LogViewModel = viewModel()) {
    var workout by rememberSaveable { mutableStateOf(false) }
    var name by rememberSaveable { mutableStateOf("") }
    var kcal by rememberSaveable { mutableStateOf("") }
    var protein by rememberSaveable { mutableStateOf("") }
    var carbs by rememberSaveable { mutableStateOf("") }
    var fat by rememberSaveable { mutableStateOf("") }
    var servingSize by rememberSaveable { mutableStateOf("1 serving") }
    var servings by rememberSaveable { mutableStateOf("1") }
    var type by rememberSaveable { mutableStateOf("breakfast") }
    var duration by rememberSaveable { mutableStateOf("") }
    var exercise by rememberSaveable { mutableStateOf("") }
    var reps by rememberSaveable { mutableStateOf("") }
    var weight by rememberSaveable { mutableStateOf("") }
    var shared by rememberSaveable { mutableStateOf(false) }
    var handledSave by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(vm.savedCount) {
        if (vm.savedCount > handledSave) {
            handledSave = vm.savedCount
            name = ""; kcal = ""; protein = ""; carbs = ""; fat = ""; servings = "1"
            servingSize = "1 serving"; exercise = ""; reps = ""; weight = ""; duration = ""
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Log", style = MaterialTheme.typography.headlineMedium)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!workout, { workout = false }, label = { Text("Meal") })
            FilterChip(workout, { workout = true }, label = { Text("Workout") })
        }
        Input("Name", name) { name = it }
        if (workout) {
            Input("Duration (minutes)", duration) { duration = it }
            Input("Exercise", exercise) { exercise = it }
            Input("Reps", reps) { reps = it }
            Input("Weight (kg)", weight) { weight = it }
        } else {
            Text("Nutrition per serving")
            Input("Calories", kcal) { kcal = it }; Input("Protein (g)", protein) { protein = it }
            Input("Carbs (g)", carbs) { carbs = it }; Input("Fat (g)", fat) { fat = it }
            Input("Serving size (for example, 100 g)", servingSize) { servingSize = it }
            Input("Servings", servings) { servings = it }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) { listOf("breakfast", "lunch", "dinner", "snack").forEach { value -> FilterChip(type == value, { type = value }, label = { Text(value) }) } }
        }
        Row { Text("Share with crew", Modifier.weight(1f)); Switch(shared, { shared = it }) }
        if (!workout) {
            val quantity = servings.toDoubleOrNull() ?: 0.0
            val totalKcal = (kcal.toDoubleOrNull() ?: 0.0) * quantity
            val totalProtein = (protein.toDoubleOrNull() ?: 0.0) * quantity
            Text("Meal total: %.1f kcal · %.1f g protein".format(totalKcal, totalProtein))
            Text("Meals stay private unless you turn on sharing.", style = MaterialTheme.typography.bodySmall)
        }
        Text(vm.message, modifier = Modifier.fillMaxWidth())
        Button(enabled = !vm.busy, onClick = { vm.save(workout, name, if (workout) listOf(duration) else listOf(kcal, protein, carbs, fat), servings, type, shared, exercise, reps, weight, servingSize) }, modifier = Modifier.fillMaxWidth()) { Text(if (vm.busy) "Saving…" else "Save") }
    }
}

@Composable private fun Input(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = if (label in listOf("Calories", "Protein (g)", "Carbs (g)", "Fat (g)", "Servings", "Reps", "Weight (kg)", "Duration (minutes)")) KeyboardType.Decimal else KeyboardType.Text))
}
