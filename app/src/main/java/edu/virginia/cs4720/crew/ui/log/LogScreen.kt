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

data class SetDraft(val reps: String = "", val weight: String = "") : java.io.Serializable
data class ExerciseDraft(val name: String = "", val sets: List<SetDraft> = listOf(SetDraft())) : java.io.Serializable

class LogViewModel(private val savedState: androidx.lifecycle.SavedStateHandle) : ViewModel() {
    var exercises by mutableStateOf(restoreExercises(savedState.get<String>("exercise_draft"))); private set
    private fun replaceExercises(value: List<ExerciseDraft>) {
        exercises = value.take(30).map { exercise ->
            exercise.copy(name = exercise.name.take(80), sets = exercise.sets.take(50).map { it.copy(reps = it.reps.take(8), weight = it.weight.take(24)) })
        }
        savedState["exercise_draft"] = encodeExercises(exercises)
    }
    fun updateExercise(index: Int, value: ExerciseDraft) { replaceExercises(exercises.mapIndexed { i, old -> if (i == index) value else old }) }
    fun addExercise() { if (exercises.size < 30) replaceExercises(exercises + ExerciseDraft()) }
    fun removeExercise(index: Int) { if (exercises.size > 1) replaceExercises(exercises.filterIndexed { i, _ -> i != index }) }
    var templates by mutableStateOf<List<com.google.firebase.firestore.DocumentSnapshot>>(emptyList()); private set
    fun loadTemplates() {
        viewModelScope.launch {
            try {
                val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return@launch
                templates = FirebaseFirestore.getInstance().collection("users/$uid/templates").get().await().documents
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.toFirestoreMessage() }
        }
    }
    fun useTemplate(template: com.google.firebase.firestore.DocumentSnapshot) {
        if (busy) return
        val items = template.get("exercises") as? List<*> ?: return
        val restored = items.mapNotNull { item ->
            val exercise = item as? Map<*, *> ?: return@mapNotNull null
            val sets = (exercise["sets"] as? List<*>).orEmpty().mapNotNull setRow@ { row ->
                val set = row as? Map<*, *> ?: return@setRow null
                SetDraft(set["reps"].toString(), set["weightKg"].toString())
            }
            ExerciseDraft(exercise["name"]?.toString().orEmpty(), sets.ifEmpty { listOf(SetDraft()) })
        }
        if (restored.isNotEmpty()) { replaceExercises(restored); message = "Template loaded." }
    }
    fun saveTemplate(name: String) {
        if (busy) return
        val draft = exercises
        if (name.trim().length !in 1..80 || draft.any { e -> e.name.trim().length !in 1..80 || e.sets.any {
            val weight = it.weight.toDoubleOrNull()
            (it.reps.toIntOrNull() ?: 0) !in 1..1000 || weight == null || !weight.isFinite() || weight !in 0.0..2000.0
        } }) { message = "Enter a workout name and valid exercises, reps, and weights first."; return }
        busy = true
        viewModelScope.launch {
            try {
                val uid = FirebaseAuth.getInstance().currentUser?.uid ?: error("Sign in first.")
                FirebaseFirestore.getInstance().collection("users/$uid/templates").add(mapOf(
                    "name" to name.trim(), "createdAt" to FieldValue.serverTimestamp(),
                    "exercises" to draft.map { e -> mapOf("name" to e.name.trim(), "sets" to e.sets.map { mapOf("reps" to it.reps.toInt(), "weightKg" to it.weight.toDouble()) }) }
                )).await()
                message = "Template saved."; loadTemplates()
            } catch (e: CancellationException) { throw e }
            catch (e: Exception) { message = e.toFirestoreMessage() }
            finally { busy = false }
        }
    }
    var busy by mutableStateOf(false); private set
    var message by mutableStateOf(""); private set
    var savedCount by mutableIntStateOf(0); private set
    fun save(workout: Boolean, name: String, numbers: List<String>, servings: String, type: String, shared: Boolean, servingSize: String) {
        if (busy) return
        val workoutDraft = exercises
        val values = numbers.map { it.toDoubleOrNull() }
        val count = servings.toDoubleOrNull()
        if (name.trim().length !in 1..80 || values.any { it == null || !it.isFinite() || it < 0 } ||
            (!workout && (count == null || count !in 0.01..50.0)) ||
            (workout && (durationInvalid(numbers.firstOrNull()) || workoutDraft.any { e ->
                e.name.trim().length !in 1..80 || e.sets.isEmpty() || e.sets.size > 50 || e.sets.any {
                    val weight = it.weight.toDoubleOrNull()
                    (it.reps.toIntOrNull() ?: 0) !in 1..1000 || weight == null || !weight.isFinite() || weight !in 0.0..2000.0
                }
            }))) {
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
                    data["exercises"] = workoutDraft.map { e -> mapOf("name" to e.name.trim(), "sets" to e.sets.map { mapOf("reps" to it.reps.toInt(), "weightKg" to it.weight.toDouble()) }) }
                } else {
                    listOf("kcal", "protein", "carbs", "fat").forEachIndexed { i, key -> data[key] = values[i]!! }
                    data["mealType"] = type; data["servings"] = count!!; data["servingSize"] = servingSize.trim()
                }
                val batch = db.batch(); batch.set(ref, data)
                val crew = CrewRepository(db, UserRepository(db))
                if (shared && crewId != null) crew.addPostToBatch(batch, crewId, uid, profile.getString("displayName").orEmpty(), if (workout) PostType.WORKOUT else PostType.MEAL, ref.id, if (workout) "${name.trim()} · ${workoutDraft.size} exercises · ${values[0]!!.toInt()} min" else "${name.trim()} · ${values[0]!! * count!!} kcal · ${values[1]!! * count} g protein", day)
                if (workout && crewId != null) {
                    // Increment only workouts here; preserve steps maintained by StepRepository.
                    batch.set(db.document("crews/$crewId/weekly/${Dates.weekId()}_$uid"), mapOf("uid" to uid, "weekId" to Dates.weekId(), "workouts" to FieldValue.increment(1), "steps" to FieldValue.increment(0), "updatedAt" to FieldValue.serverTimestamp()), com.google.firebase.firestore.SetOptions.merge())
                }
                batch.commit().await(); if (workout) replaceExercises(listOf(ExerciseDraft())); savedCount++; message = if (workout) "Workout saved." else "Meal saved. Find it on Today."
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
    var shared by rememberSaveable { mutableStateOf(false) }
    var showTemplates by rememberSaveable { mutableStateOf(false) }
    val settingsContext = androidx.compose.ui.platform.LocalContext.current
    val settingsRepository = remember { SettingsRepository(settingsContext) }
    val defaults by settingsRepository.settings.collectAsState(initial = null)
    var appliedDefault by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(defaults, workout) {
        defaults?.let { value ->
            val kind = if (workout) "workout" else "meal"
            if (appliedDefault != kind) {
                shared = if (workout) value.shareWorkouts else value.shareMeals
                appliedDefault = kind
            }
        }
    }
    var handledSave by rememberSaveable { mutableIntStateOf(0) }
    LaunchedEffect(vm.savedCount) {
        if (vm.savedCount > handledSave) {
            handledSave = vm.savedCount
            name = ""; kcal = ""; protein = ""; carbs = ""; fat = ""; servings = "1"
            servingSize = "1 serving"; duration = ""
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
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(enabled = !vm.busy, onClick = { vm.loadTemplates(); showTemplates = true }) { Text("Use template") }
                OutlinedButton(enabled = !vm.busy, onClick = { vm.saveTemplate(name) }) { Text("Save template") }
            }
            if (showTemplates) {
                Text("Saved templates", style = MaterialTheme.typography.titleMedium)
                if (vm.templates.isEmpty()) Text("No templates loaded. Save a workout as a template first.")
                vm.templates.forEach { template ->
                    TextButton(enabled = !vm.busy, onClick = { vm.useTemplate(template); name = template.getString("name").orEmpty(); showTemplates = false }) { Text(template.getString("name").orEmpty()) }
                }
                TextButton(onClick = { showTemplates = false }) { Text("Close templates") }
            }
            RestTimer()
            Input("Duration (minutes)", duration) { duration = it }
            vm.exercises.forEachIndexed { index, draft ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Input("Exercise ${index + 1}", draft.name) { vm.updateExercise(index, draft.copy(name = it)) }
                        draft.sets.forEachIndexed { setIndex, set ->
                            Text("Set ${setIndex + 1}")
                            Input("Reps", set.reps) { value -> vm.updateExercise(index, draft.copy(sets = draft.sets.mapIndexed { i, old -> if (i == setIndex) old.copy(reps = value) else old })) }
                            WeightInput(set.weight, defaults?.pounds == true) { value -> vm.updateExercise(index, draft.copy(sets = draft.sets.mapIndexed { i, old -> if (i == setIndex) old.copy(weight = value) else old })) }
                            TextButton(enabled = draft.sets.size > 1 && !vm.busy, onClick = { vm.updateExercise(index, draft.copy(sets = draft.sets.filterIndexed { i, _ -> i != setIndex })) }) { Text("Remove set") }
                        }
                        OutlinedButton(enabled = draft.sets.size < 50 && !vm.busy, onClick = { vm.updateExercise(index, draft.copy(sets = draft.sets + SetDraft())) }) { Text("Add set") }
                        TextButton(enabled = vm.exercises.size > 1 && !vm.busy, onClick = { vm.removeExercise(index) }) { Text("Remove exercise") }
                    }
                }
            }
            OutlinedButton(enabled = vm.exercises.size < 30 && !vm.busy, onClick = vm::addExercise) { Text("Add exercise") }
        } else {
            FoodLookup { food ->
                name = food.name; kcal = food.calories; protein = food.protein
                carbs = food.carbs; fat = food.fat; servings = "1"; servingSize = "100 g/ml (check package)"
            }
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
        Button(enabled = !vm.busy, onClick = { vm.save(workout, name, if (workout) listOf(duration) else listOf(kcal, protein, carbs, fat), servings, type, shared, servingSize) }, modifier = Modifier.fillMaxWidth()) { Text(if (vm.busy) "Saving…" else "Save") }
    }
}

@Composable private fun Input(label: String, value: String, change: (String) -> Unit) {
    OutlinedTextField(value, change, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = if (label in listOf("Calories", "Protein (g)", "Carbs (g)", "Fat (g)", "Servings", "Reps", "Weight (kg)", "Duration (minutes)")) KeyboardType.Decimal else KeyboardType.Text))
}

private fun durationInvalid(value: String?) = value?.toIntOrNull()?.let { it !in 0..1440 } ?: true


/** Input uses the selected unit; draft and Firestore always store kilograms. */
@Composable
fun WeightInput(kilograms: String, pounds: Boolean, change: (String) -> Unit) {
    var display by rememberSaveable(pounds) { mutableStateOf(
        if (pounds) kilograms.toDoubleOrNull()?.let { (it * 2.2046226218).toString() }.orEmpty() else kilograms
    ) }
    // A loaded template or a reset can replace the draft without a keyboard event.
    var lastValue by remember { mutableStateOf(kilograms) }
    LaunchedEffect(kilograms, pounds) {
        if (kilograms != lastValue) {
            display = if (pounds) kilograms.toDoubleOrNull()?.let { (it * 2.2046226218).toString() }.orEmpty() else kilograms
            lastValue = kilograms
        }
    }
    OutlinedTextField(display, { value ->
        display = value
        val stored = if (pounds) value.toDoubleOrNull()?.let { (it / 2.2046226218).toString() }.orEmpty() else value
        lastValue = stored
        change(stored)
    }, label = { Text(if (pounds) "Weight (lb)" else "Weight (kg)") }, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.fillMaxWidth())
}


private fun encodeExercises(value: List<ExerciseDraft>): String = org.json.JSONArray().apply {
    value.forEach { exercise -> put(org.json.JSONObject().put("name", exercise.name).put("sets", org.json.JSONArray().apply {
        exercise.sets.forEach { set -> put(org.json.JSONObject().put("reps", set.reps).put("weight", set.weight)) }
    })) }
}.toString()

private fun restoreExercises(encoded: String?): List<ExerciseDraft> {
    if (encoded == null) return listOf(ExerciseDraft())
    return try {
        val array = org.json.JSONArray(encoded)
        (0 until minOf(array.length(), 30)).map { index ->
            val exercise = array.getJSONObject(index)
            val sets = exercise.getJSONArray("sets")
            ExerciseDraft(exercise.getString("name"), (0 until minOf(sets.length(), 50)).map { i ->
                val set = sets.getJSONObject(i)
                SetDraft(set.getString("reps"), set.getString("weight"))
            }.ifEmpty { listOf(SetDraft()) })
        }.ifEmpty { listOf(ExerciseDraft()) }
    } catch (_: org.json.JSONException) { listOf(ExerciseDraft()) }
}
