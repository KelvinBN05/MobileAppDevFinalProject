package edu.virginia.cs4720.crew.ui.log

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Navigation placeholder for the "Log" tab. Log Meal (R10–R14) and Log Workout (R15–R20) are
 * owned by the partner work stream. To publish a shared log to the crew feed / leaderboard, add
 * the log write and these calls to one WriteBatch:
 *   CrewRepository.addPostToBatch(...)    // crews/{crewId}/posts/{uid_sourceId}
 *   CrewRepository.addWorkoutToBatch(...) // crews/{crewId}/weekly/{weekId_uid} (workouts only)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LogScreen() {
    Scaffold(topBar = { TopAppBar(title = { Text("Log") }) }) { padding ->
        Text(
            "Log Meal and Log Workout are coming soon.",
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.fillMaxSize().padding(padding).padding(16.dp),
        )
    }
}
