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

/** Existing records retain their creation time, sharing choice, and workout set data. */
@Composable
fun EntryActions(entry: DocumentSnapshot, workout: Boolean) {
    var editing by rememberSaveable(entry.id) { mutableStateOf(false) }
    var deleting by rememberSaveable(entry.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    Row {
        TextButton(enabled = !busy, onClick = { editing = true; error = "" }) { Text("Edit") }
        TextButton(enabled = !busy, onClick = { deleting = true; error = "" }) { Text("Delete") }
    }
    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
    if (editing || deleting) {
        var name by rememberSaveable(entry.id) { mutableStateOf(entry.getString("name").orEmpty()) }
        val keys = if (workout) listOf("durationMin") else listOf("kcal", "protein", "carbs", "fat", "servings")
        val values = remember(entry.id, editing) { keys.associateWith { mutableStateOf((entry.get(it) as? Number)?.toString() ?: "0") } }
        AlertDialog(
            onDismissRequest = { if (!busy) { editing = false; deleting = false } },
            title = { Text(if (deleting) "Delete entry?" else "Edit entry") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (deleting) Text("This removes the saved entry and its post in your current crew.")
                    else {
                        OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true)
                        keys.forEach { key ->
                            OutlinedTextField(values.getValue(key).value, { values.getValue(key).value = it }, label = { Text(when (key) { "durationMin" -> "Duration (minutes)"; "kcal" -> "Calories per serving"; "servings" -> "Servings"; else -> "$key (g per serving)" }) }, singleLine = true)
                        }
                    }
                    if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
                }
            },
            confirmButton = {
                TextButton(enabled = !busy, onClick = {
                    val numbers = values.mapValues { it.value.value.toDoubleOrNull() }
                    if (!deleting && (name.trim().length !in 1..80 || numbers.any { (key, number) ->
                        val maximum = when (key) { "kcal" -> 20000.0; "servings" -> 50.0; "durationMin" -> 1440.0; else -> 2000.0 }
                        number == null || !number.isFinite() || number < (if (key == "servings") 0.01 else 0.0) || number > maximum || (key == "durationMin" && number % 1 != 0.0)
                    })) { error = "Check the name and numeric values."; return@TextButton }
                    busy = true
                    scope.launch {
                        try {
                            val db = FirebaseFirestore.getInstance()
                            val uid = entry.reference.parent.parent!!.id
                            val crewId = db.document("users/$uid").get().await().getString("crewId")
                            val post = crewId?.let { db.document("crews/$it/posts/${uid}_${entry.id}") }
                            val postExists = post?.get()?.await()?.exists() == true
                            val batch = db.batch()
                            if (deleting) {
                                batch.delete(entry.reference)
                                if (postExists) batch.delete(post!!)
                            } else {
                                val update = mutableMapOf<String, Any>("name" to name.trim())
                                numbers.forEach { (key, value) -> update[key] = if (key == "durationMin") value!!.toInt() else value!! }
                                batch.update(entry.reference, update)
                                if (postExists) batch.update(post!!, "summary", name.trim())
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
