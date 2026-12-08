package edu.virginia.cs4720.crew

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import edu.virginia.cs4720.crew.data.AuthRepository
import edu.virginia.cs4720.crew.data.CrewRepository
import edu.virginia.cs4720.crew.data.Dates
import edu.virginia.cs4720.crew.data.StepRepository
import edu.virginia.cs4720.crew.data.UserProfile
import edu.virginia.cs4720.crew.data.UserRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

sealed interface AuthState {
    data object SignedOut : AuthState
    data class SignedIn(val uid: String) : AuthState
}

data class StepUiState(
    val sensorAvailable: Boolean = false,
    val permissionGranted: Boolean = false,
    val enabled: Boolean = false,
    val todaySteps: Int = 0,
    val weekSteps: Int = 0,
) {
    val active: Boolean get() = sensorAvailable && permissionGranted && enabled
}

/**
 * Activity-scoped state shared by every screen: who is signed in (R1/R4), their users/{uid}
 * profile, and step counting (XP-3). MainActivity owns the sensor registration and forwards
 * readings here, mirroring the App 3 step logger design.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(
    private val auth: AuthRepository,
    private val users: UserRepository,
    private val crews: CrewRepository,
    private val steps: StepRepository,
) : ViewModel() {

    // Firebase restores the session synchronously, so the start destination is known immediately.
    val authState: StateFlow<AuthState> = auth.authState
        .map { user -> if (user == null) AuthState.SignedOut else AuthState.SignedIn(user.uid) }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, currentAuthState())

    val profile: StateFlow<UserProfile?> = authState
        .flatMapLatest { state ->
            if (state is AuthState.SignedIn) {
                users.observeUser(state.uid).catch { emit(null) }
            } else {
                flowOf(null)
            }
        }
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    // ---------------------------------------------------------------- steps (XP-3)

    private val today = MutableStateFlow(Dates.dayKey())
    private val sensorAvailable = MutableStateFlow(false)
    private val permissionGranted = MutableStateFlow(false)
    private var lastSyncAt = 0L

    val stepState: StateFlow<StepUiState> = combine(
        sensorAvailable,
        permissionGranted,
        steps.enabled,
        today.flatMapLatest { steps.observeDay(it) },
        today.flatMapLatest { steps.observeWeek(Dates.weekStart(LocalDate.parse(it))) },
    ) { available, granted, enabled, todayCount, weekCount ->
        StepUiState(available, granted, enabled, todayCount, weekCount)
    }.stateIn(viewModelScope, SharingStarted.Eagerly, StepUiState())

    val stepCountingActive: StateFlow<Boolean> = stepState
        .map { it.active }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    init {
        // Cold start with a restored session: make sure users/{uid} exists (R2).
        auth.currentUser?.let { user ->
            viewModelScope.launch { runCatching { users.ensureUserDoc(user.uid, user.displayName) } }
        }
        // Publish steps as soon as the user joins / creates a crew.
        viewModelScope.launch {
            profile.map { it?.crewId }.distinctUntilChanged().collect { if (it != null) syncSteps(force = true) }
        }
    }

    fun setStepSensorAvailable(available: Boolean) {
        sensorAvailable.value = available
    }

    fun onResume(hasPermission: Boolean) {
        // Re-check every time: the permission may have been changed in system settings.
        permissionGranted.value = hasPermission
        refreshToday()
    }

    fun onPause() = syncSteps(force = true)

    fun onPermissionResult(granted: Boolean) {
        permissionGranted.value = granted
        if (granted) setStepsEnabled(true)
    }

    fun setStepsEnabled(enabled: Boolean) {
        viewModelScope.launch { steps.setEnabled(enabled) }
    }

    fun onStepCounterChanged(totalSinceBoot: Long) {
        if (!stepCountingActive.value) return
        val day = refreshToday()
        viewModelScope.launch {
            steps.recordHardwareTotal(day, totalSinceBoot)
            syncSteps(force = false)
        }
    }

    /** Writes this week's steps to the crew leaderboard, at most once a minute unless forced. */
    private fun syncSteps(force: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (!force && now - lastSyncAt < SYNC_INTERVAL_MS) return
        val profile = profile.value ?: return
        val crewId = profile.crewId ?: return
        if (!stepState.value.enabled) return
        lastSyncAt = now
        viewModelScope.launch {
            val week = steps.weekSteps()
            runCatching { crews.upsertWeeklySteps(crewId, profile.uid, Dates.weekId(), week) }
        }
    }

    private fun refreshToday(): String {
        val key = Dates.dayKey()
        if (today.value != key) today.value = key
        return key
    }

    // ---------------------------------------------------------------- session

    /** R4: sign-out; every Firestore listener is keyed on authState so it is torn down too. */
    fun signOut() {
        syncSteps(force = true)
        auth.signOut()
    }

    val currentEmail: String? get() = auth.currentUser?.email

    private fun currentAuthState(): AuthState =
        auth.currentUid?.let { AuthState.SignedIn(it) } ?: AuthState.SignedOut

    companion object {
        private const val SYNC_INTERVAL_MS = 60_000L

        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as CrewApplication).container
                AppViewModel(c.authRepository, c.userRepository, c.crewRepository, c.stepRepository)
            }
        }
    }
}
