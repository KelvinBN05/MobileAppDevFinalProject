package edu.virginia.cs4720.crew.data

import android.content.Context
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.map

private val Context.crewSettings by preferencesDataStore("crew_settings")
data class CrewSettings(val calories: Int = 2200, val protein: Int = 140, val steps: Int = 8000, val shareMeals: Boolean = false, val shareWorkouts: Boolean = true, val pounds: Boolean = false)
class SettingsRepository(context: Context) {
    private val store = context.applicationContext.crewSettings
    private val calories = intPreferencesKey("calories")
    private val protein = intPreferencesKey("protein")
    private val steps = intPreferencesKey("steps")
    private val meals = booleanPreferencesKey("share_meals")
    private val workouts = booleanPreferencesKey("share_workouts")
    private val pounds = booleanPreferencesKey("pounds")
    val settings = store.data.map { CrewSettings(it[calories] ?: 2200, it[protein] ?: 140, it[steps] ?: 8000, it[meals] ?: false, it[workouts] ?: true, it[pounds] ?: false) }
    suspend fun save(value: CrewSettings) {
        require(value.calories in 1..20000 && value.protein in 1..2000 && value.steps in 1..100000)
        store.edit { it[calories] = value.calories; it[protein] = value.protein; it[steps] = value.steps; it[meals] = value.shareMeals; it[workouts] = value.shareWorkouts; it[pounds] = value.pounds }
    }
}
