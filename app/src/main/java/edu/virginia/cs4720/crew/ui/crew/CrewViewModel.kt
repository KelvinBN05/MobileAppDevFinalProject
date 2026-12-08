package edu.virginia.cs4720.crew.ui.crew

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import edu.virginia.cs4720.crew.CrewApplication
import edu.virginia.cs4720.crew.data.AuthRepository
import edu.virginia.cs4720.crew.data.Crew
import edu.virginia.cs4720.crew.data.CrewException
import edu.virginia.cs4720.crew.data.CrewRepository
import edu.virginia.cs4720.crew.data.Dates
import edu.virginia.cs4720.crew.data.Post
import edu.virginia.cs4720.crew.data.Reaction
import edu.virginia.cs4720.crew.data.ReactionType
import edu.virginia.cs4720.crew.data.UserProfile
import edu.virginia.cs4720.crew.data.UserRepository
import edu.virginia.cs4720.crew.data.toFirestoreMessage
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface CrewState {
    data object Loading : CrewState
    data object NoCrew : CrewState
    data class InCrew(val crew: Crew) : CrewState
    /** users/{uid}.crewId points at a crew we can no longer read (deleted or removed). */
    data class Unavailable(val crewId: String, val message: String) : CrewState
}

sealed interface FeedState {
    data object Loading : FeedState
    data class Loaded(val posts: List<Post>) : FeedState
    data class Error(val message: String) : FeedState
}

enum class LeaderboardMetric { WORKOUTS, STEPS }

data class LeaderboardRow(
    val rank: Int,
    val uid: String,
    val name: String,
    val workouts: Int,
    val steps: Int,
    val isMe: Boolean,
)

data class LeaderboardState(
    val loading: Boolean = true,
    val weekLabel: String = Dates.weekLabel(),
    val metric: LeaderboardMetric = LeaderboardMetric.WORKOUTS,
    val rows: List<LeaderboardRow> = emptyList(),
    val error: String? = null,
)

/**
 * 05 / SOCIAL · FEED & WEEKLY RANKING (R21–R24).
 * Inputs (crew name, join code, leaderboard metric) live in [SavedStateHandle] (N1).
 * All Firestore data is live and re-attached by lifecycle-aware collection (N3).
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CrewViewModel(
    private val handle: SavedStateHandle,
    auth: AuthRepository,
    private val users: UserRepository,
    private val crews: CrewRepository,
) : ViewModel() {

    val myUid: String = auth.currentUid.orEmpty()
    private val myAuthName: String? = auth.currentUser?.displayName

    val crewNameInput: StateFlow<String> = handle.getStateFlow(KEY_CREW_NAME, "")
    val joinCodeInput: StateFlow<String> = handle.getStateFlow(KEY_JOIN_CODE, "")
    private val metric: StateFlow<LeaderboardMetric> = handle.getStateFlow(KEY_METRIC, LeaderboardMetric.WORKOUTS)

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy.asStateFlow()

    private val _messages = Channel<String>(Channel.BUFFERED)
    /** One-off snackbar messages (N5). */
    val messages: Flow<String> = _messages.receiveAsFlow()

    /** Latest users/{uid} snapshot, used for the display name on writes. */
    private var latestProfile: UserProfile? = null

    // Not a StateFlow: crewState stays Loading until the first real snapshot arrives, so the
    // create/join UI never flashes for users who are already in a crew.
    private val profile: Flow<UserProfile?> = (if (myUid.isEmpty()) flowOf(null) else users.observeUser(myUid))
        .onEach { latestProfile = it }
        .catch { emit(null) }

    val crewState: StateFlow<CrewState> = profile
        .map { it?.crewId }
        .distinctUntilChanged()
        .flatMapLatest { crewId ->
            if (crewId == null) {
                flowOf(CrewState.NoCrew)
            } else {
                crews.observeCrew(crewId)
                    .map<Crew?, CrewState> { crew ->
                        if (crew == null) CrewState.Unavailable(crewId, "This crew no longer exists.")
                        else CrewState.InCrew(crew)
                    }
                    // Right after joining, the server may not have applied the batch yet; retry briefly.
                    .retryWhen { _, attempt -> attempt < 2 && run { delay(1_000); true } }
                    .catch { e ->
                        emit(CrewState.Unavailable(crewId, e.toFirestoreMessage("You're no longer a member of this crew.")))
                    }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), CrewState.Loading)

    private val crewId: Flow<String?> = crewState
        .map { (it as? CrewState.InCrew)?.crew?.id }
        .distinctUntilChanged()

    /** R22: newest first, live. */
    val feed: StateFlow<FeedState> = crewId
        .flatMapLatest { id ->
            if (id == null) {
                flowOf(FeedState.Loaded(emptyList()))
            } else {
                crews.observePosts(id)
                    .map<List<Post>, FeedState> { FeedState.Loaded(it) }
                    .onStart { emit(FeedState.Loading) }
                    .catch { emit(FeedState.Error(it.toFirestoreMessage("Couldn't load the feed."))) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), FeedState.Loading)

    /** Display names for members, refetched only when the member list changes. */
    private val memberNames: Flow<Map<String, String>> = crewState
        .map { (it as? CrewState.InCrew)?.crew?.members.orEmpty() }
        .distinctUntilChanged()
        .flatMapLatest { members -> flow { emit(emptyMap()); emit(users.displayNames(members)) } }

    /** R24: weekly ranking of members by workouts or steps; resets Monday. */
    val leaderboard: StateFlow<LeaderboardState> = crewState
        .map { it as? CrewState.InCrew }
        .distinctUntilChanged()
        .flatMapLatest { inCrew ->
            val crew = inCrew?.crew ?: return@flatMapLatest flowOf(LeaderboardState(loading = false))
            val weekId = Dates.weekId()
            combine(
                crews.observeWeekly(crew.id, weekId),
                memberNames,
                metric,
            ) { rows, names, metric ->
                val byUid = rows.associateBy { it.uid }
                val ranked = crew.members
                    .map { uid ->
                        val row = byUid[uid]
                        LeaderboardRow(
                            rank = 0,
                            uid = uid,
                            name = if (uid == myUid) "You" else names[uid] ?: "…",
                            workouts = row?.workouts ?: 0,
                            steps = row?.steps ?: 0,
                            isMe = uid == myUid,
                        )
                    }
                    .sortedWith(
                        when (metric) {
                            LeaderboardMetric.WORKOUTS -> compareByDescending<LeaderboardRow> { it.workouts }.thenByDescending { it.steps }
                            LeaderboardMetric.STEPS -> compareByDescending<LeaderboardRow> { it.steps }.thenByDescending { it.workouts }
                        }
                    )
                    .mapIndexed { i, row -> row.copy(rank = i + 1) }
                LeaderboardState(loading = false, metric = metric, rows = ranked, weekLabel = Dates.weekLabel())
            }.catch { emit(LeaderboardState(loading = false, error = it.toFirestoreMessage("Couldn't load the leaderboard."))) }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), LeaderboardState())

    // ---------------------------------------------------------------- reactions (R23)

    private val reactionFlows = mutableMapOf<String, StateFlow<List<Reaction>>>()

    fun reactionsFor(crewId: String, postId: String): StateFlow<List<Reaction>> =
        reactionFlows.getOrPut("$crewId/$postId") {
            crews.observeReactions(crewId, postId)
                .catch { emit(emptyList()) }
                .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT), emptyList())
        }

    /** One reaction per user per post; tapping your current reaction removes it. */
    fun toggleReaction(crewId: String, postId: String, type: ReactionType) {
        val mine = reactionsFor(crewId, postId).value.firstOrNull { it.uid == myUid }?.type
        viewModelScope.launch {
            try {
                if (mine == type) crews.removeReaction(crewId, postId, myUid)
                else crews.setReaction(crewId, postId, myUid, type)
            } catch (e: Exception) {
                _messages.send(e.toFirestoreMessage("Couldn't save your reaction."))
            }
        }
    }

    // ---------------------------------------------------------------- inputs & actions

    fun onCrewNameChange(value: String) {
        handle[KEY_CREW_NAME] = value.take(CrewRepository.MAX_CREW_NAME)
    }

    fun onJoinCodeChange(value: String) {
        handle[KEY_JOIN_CODE] = CrewRepository.normalizeCode(value)
    }

    fun setMetric(metric: LeaderboardMetric) {
        handle[KEY_METRIC] = metric
    }

    fun createCrew() = runAction {
        val crew = crews.createCrew(myUid, displayNameForWrites(), crewNameInput.value)
        handle[KEY_CREW_NAME] = ""
        "Created ${crew.name}. Share code ${crew.inviteCode} with friends."
    }

    fun joinCrew() = runAction {
        crews.joinCrew(myUid, displayNameForWrites(), joinCodeInput.value)
        handle[KEY_JOIN_CODE] = ""
        "Welcome to the crew!"
    }

    fun leaveCrew() {
        val crewId = when (val state = crewState.value) {
            is CrewState.InCrew -> state.crew.id
            is CrewState.Unavailable -> state.crewId
            else -> return
        }
        runAction {
            crews.leaveCrew(myUid, crewId)
            "You left the crew."
        }
    }

    private fun displayNameForWrites(): String? = latestProfile?.displayName ?: myAuthName

    private fun runAction(block: suspend () -> String) {
        if (_busy.value || myUid.isEmpty()) return
        _busy.value = true
        viewModelScope.launch {
            val message = try {
                block()
            } catch (e: CrewException) {
                e.message ?: "Something went wrong."
            } catch (e: Exception) {
                e.toFirestoreMessage()
            } finally {
                _busy.value = false
            }
            _messages.send(message)
        }
    }

    companion object {
        private const val STOP_TIMEOUT = 5_000L
        private const val KEY_CREW_NAME = "crewName"
        private const val KEY_JOIN_CODE = "joinCode"
        private const val KEY_METRIC = "leaderboardMetric"

        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as CrewApplication).container
                CrewViewModel(createSavedStateHandle(), c.authRepository, c.userRepository, c.crewRepository)
            }
        }
    }
}
