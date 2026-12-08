package edu.virginia.cs4720.crew.ui.today

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import edu.virginia.cs4720.crew.data.await
import edu.virginia.cs4720.crew.data.toFirestoreMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import edu.virginia.cs4720.crew.ui.log.ExerciseDraft
import edu.virginia.cs4720.crew.ui.log.SetDraft

/** Existing records retain their creation time, sharing choice, and workout set data. */
@Composable
fun EntryActions(entry: DocumentSnapshot, workout: Boolean) {
    var editing by rememberSaveable(entry.id) { mutableStateOf(false) }
    var deleting by rememberSaveable(entry.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    val preferences = remember { edu.virginia.cs4720.crew.data.SettingsRepository(context) }
    val settings by preferences.settings.collectAsState(initial = edu.virginia.cs4720.crew.data.CrewSettings())
    Row {
        TextButton(enabled = !busy, onClick = { editing = true; error = "" }) { Text("Edit") }
        TextButton(enabled = !busy, onClick = { deleting = true; error = "" }) { Text("Delete") }
    }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    if (editing || deleting) {
        var name by rememberSaveable(entry.id) { mutableStateOf(entry.getString("name").orEmpty()) }
        var shared by rememberSaveable(entry.id) { mutableStateOf(entry.getBoolean("shared") == true) }
        var servingSize by rememberSaveable(entry.id) { mutableStateOf(entry.getString("servingSize") ?: "1 serving") }
        var mealType by rememberSaveable(entry.id) { mutableStateOf(entry.getString("mealType") ?: "breakfast") }
        val keys = if (workout) listOf("durationMin") else listOf("kcal", "protein", "carbs", "fat", "servings")
        var values by rememberSaveable(entry.id, editing) { mutableStateOf(keys.associateWith { (entry.get(it) as? Number)?.toString() ?: "0" }) }
        var exercises by rememberSaveable(entry.id, editing) {
            mutableStateOf((entry.get("exercises") as? List<*>).orEmpty().mapNotNull { item ->
                val exercise = item as? Map<*, *> ?: return@mapNotNull null
                ExerciseDraft(exercise["name"]?.toString().orEmpty(), (exercise["sets"] as? List<*>).orEmpty().mapNotNull setRow@ { row ->
                    val set = row as? Map<*, *> ?: return@setRow null
                    SetDraft(set["reps"].toString(), set["weightKg"].toString())
                })
            })
        }
        fun updateExercise(index: Int, value: ExerciseDraft) { exercises = exercises.mapIndexed { i, old -> if (i == index) value else old } }
        AlertDialog(
            onDismissRequest = { if (!busy) { editing = false; deleting = false } },
            title = { Text(if (deleting) "Delete entry?" else "Edit entry") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (deleting) Text("This removes the saved entry and its post in your current crew.")
                    else {
                        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                        keys.forEach { key ->
                            OutlinedTextField(values.getValue(key), { values = values + (key to it) }, label = { Text(when (key) { "durationMin" -> "Duration (minutes)"; "kcal" -> "Calories per serving"; "servings" -> "Servings"; else -> "$key (g per serving)" }) }, singleLine = true)
                        }
                    }
                    if (!deleting) { Row { Text("Share with current crew"); Switch(shared, { shared = it }, enabled = !busy) } }
                    if (!workout && !deleting) {
                        OutlinedTextField(servingSize, { servingSize = it }, label = { Text("Serving size") }, singleLine = true)
                        Text("Meal type")
                        listOf("breakfast", "lunch", "dinner", "snack").forEach { type ->
                            FilterChip(selected = mealType == type, onClick = { mealType = type }, label = { Text(type) })
                        }
                    }
                    if (workout && !deleting) {
                        exercises.forEachIndexed { index, exercise ->
                            OutlinedTextField(exercise.name, { updateExercise(index, exercise.copy(name = it)) }, label = { Text("Exercise ${index + 1}") })
                            exercise.sets.forEachIndexed { setIndex, set ->
                                Text("Set ${setIndex + 1}")
                                OutlinedTextField(set.reps, { value -> updateExercise(index, exercise.copy(sets = exercise.sets.mapIndexed { i, old -> if (i == setIndex) old.copy(reps = value) else old })) }, label = { Text("Reps") })
                                edu.virginia.cs4720.crew.ui.log.WeightInput(set.weight, settings.pounds) { value -> updateExercise(index, exercise.copy(sets = exercise.sets.mapIndexed { i, old -> if (i == setIndex) old.copy(weight = value) else old })) }
                                TextButton(enabled = !busy && exercise.sets.size > 1, onClick = { updateExercise(index, exercise.copy(sets = exercise.sets.filterIndexed { i, _ -> i != setIndex })) }) { Text("Remove set") }
                            }
                            TextButton(enabled = !busy && exercise.sets.size < 50, onClick = { updateExercise(index, exercise.copy(sets = exercise.sets + SetDraft())) }) { Text("Add set") }
                            TextButton(enabled = !busy && exercises.size > 1, onClick = { exercises = exercises.filterIndexed { i, _ -> i != index } }) { Text("Remove exercise") }
                        }
                        TextButton(enabled = !busy && exercises.size < 30, onClick = { exercises = exercises + ExerciseDraft() }) { Text("Add exercise") }
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val numbers = values.mapValues { it.value.toDoubleOrNull() }
                    if (!deleting && (name.trim().length !in 1..80 || numbers.any { (key, number) ->
                        val maximum = when (key) { "kcal" -> 20000.0; "servings" -> 50.0; "durationMin" -> 1440.0; else -> 2000.0 }
                        number == null || !number.isFinite() || number < (if (key == "servings") 0.01 else 0.0) || number > maximum || (key == "durationMin" && number % 1 != 0.0)
                    })) { error = "Check the name and numeric values."; return@TextButton }
                    if (!deleting && workout && (exercises.size !in 1..30 || exercises.any { e ->
                        e.name.trim().length !in 1..80 || e.sets.size !in 1..50 || e.sets.any {
                            val weight = it.weight.toDoubleOrNull()
                            (it.reps.toIntOrNull() ?: 0) !in 1..1000 || weight == null || !weight.isFinite() || weight !in 0.0..2000.0
                        }
                    })) { error = "Check exercise names, reps (1–1000), and weights (0–2000 kg)."; return@TextButton }
                    if (!deleting && !workout && (servingSize.trim().length !in 1..80 || mealType !in listOf("breakfast", "lunch", "dinner", "snack"))) {
                        error = "Enter a serving size and select a meal type."; return@TextButton
                    }
                    val savedServingSize = servingSize.trim()
                    val savedMealType = mealType
                    val savedName = name.trim()
                    val savedShared = shared
                    val exerciseSnapshot = exercises
                    busy = true
                    scope.launch {
                        try {
                            val db = FirebaseFirestore.getInstance()
                            val uid = entry.reference.parent.parent!!.id
                            val profile = db.document("users/$uid").get().await()
                            val crewId = profile.getString("crewId")
                            require(deleting || !savedShared || crewId != null) { "Join a crew before sharing, or save privately." }
                            val post = crewId?.let { db.document("crews/$it/posts/${uid}_${entry.id}") }
                            val postExists = post?.get()?.await()?.exists() == true
                            val batch = db.batch()
                            if (deleting) {
                                batch.delete(entry.reference)
                                if (postExists) batch.delete(post!!)
                            } else {
                                val update = mutableMapOf<String, Any>("name" to savedName, "shared" to savedShared)
                                numbers.forEach { (key, value) -> update[key] = if (key == "durationMin") value!!.toInt() else value!! }
                                if (workout) update["exercises"] = exerciseSnapshot.map { e -> mapOf("name" to e.name.trim(), "sets" to e.sets.map { mapOf("reps" to it.reps.toInt(), "weightKg" to it.weight.toDouble()) }) }
                                if (!workout) { update["servingSize"] = savedServingSize; update["mealType"] = savedMealType }
                                batch.update(entry.reference, update)
                                val summary = if (workout) "$savedName · ${exerciseSnapshot.size} exercises · ${numbers.getValue("durationMin")!!.toInt()} min"
                                    else "$savedName · ${numbers.getValue("kcal")!! * numbers.getValue("servings")!!} kcal · ${numbers.getValue("protein")!! * numbers.getValue("servings")!!} g protein"
                                if (!savedShared && postExists) batch.delete(post!!)
                                else if (savedShared && postExists) batch.update(post!!, "summary", summary.take(280))
                                else if (savedShared && crewId != null) {
                                    edu.virginia.cs4720.crew.data.CrewRepository(db, edu.virginia.cs4720.crew.data.UserRepository(db)).addPostToBatch(
                                        batch, crewId, uid, profile.getString("displayName").orEmpty(),
                                        if (workout) edu.virginia.cs4720.crew.data.PostType.WORKOUT else edu.virginia.cs4720.crew.data.PostType.MEAL,
                                        entry.id, summary, entry.getString("day").orEmpty(),
                                    )
                                }
                            }
                            batch.commit().await()
                            editing = false; deleting = false; error = ""
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { error = e.toFirestoreMessage() }
                        finally { busy = false }
                    }
                }) { Text(if (busy) "Saving…" else if (deleting) "Delete" else "Save") }
            },
            dismissButton = { TextButton(enabled = !busy, onClick = { editing = false; deleting = false }) { Text("Cancel") } },
        )
    }
}
