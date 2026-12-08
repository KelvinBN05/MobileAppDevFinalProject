package edu.virginia.cs4720.crew.ui.crew

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import edu.virginia.cs4720.crew.data.Crew
import edu.virginia.cs4720.crew.data.CrewRepository
import edu.virginia.cs4720.crew.data.Post
import edu.virginia.cs4720.crew.data.Reaction
import edu.virginia.cs4720.crew.data.ReactionType
import edu.virginia.cs4720.crew.ui.theme.CrewTheme
import java.util.Date

/** 05 / SOCIAL · FEED & WEEKLY RANKING */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CrewScreen(viewModel: CrewViewModel = viewModel(factory = CrewViewModel.Factory)) {
    val crewState by viewModel.crewState.collectAsStateWithLifecycle()
    val feed by viewModel.feed.collectAsStateWithLifecycle()
    val leaderboard by viewModel.leaderboard.collectAsStateWithLifecycle()
    val crewName by viewModel.crewNameInput.collectAsStateWithLifecycle()
    val joinCode by viewModel.joinCodeInput.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(viewModel) { viewModel.messages.collect { snackbar.showSnackbar(it) } }

    var confirmLeave by rememberSaveable { mutableStateOf(false) }
    val context = LocalContext.current

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Crew") },
                actions = {
                    if (crewState is CrewState.InCrew) {
                        TextButton(onClick = { confirmLeave = true }, enabled = !busy) { Text("Leave") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            when (val state = crewState) {
                CrewState.Loading -> CenteredProgress()
                CrewState.NoCrew -> NoCrewContent(
                    crewName = crewName,
                    joinCode = joinCode,
                    busy = busy,
                    onCrewNameChange = viewModel::onCrewNameChange,
                    onJoinCodeChange = viewModel::onJoinCodeChange,
                    onCreate = viewModel::createCrew,
                    onJoin = viewModel::joinCrew,
                )
                is CrewState.Unavailable -> UnavailableContent(
                    message = state.message,
                    busy = busy,
                    onLeave = viewModel::leaveCrew,
                )
                is CrewState.InCrew -> InCrewContent(
                    crew = state.crew,
                    myUid = viewModel.myUid,
                    feed = feed,
                    leaderboard = leaderboard,
                    reactionsFor = { postId ->
                        viewModel.reactionsFor(state.crew.id, postId).collectAsStateWithLifecycle().value
                    },
                    onReact = { postId, type -> viewModel.toggleReaction(state.crew.id, postId, type) },
                    onMetricChange = viewModel::setMetric,
                    onCopyCode = {
                        copyToClipboard(context, state.crew.inviteCode)
                    },
                )
            }
        }
    }

    if (confirmLeave) {
        val crew = (crewState as? CrewState.InCrew)?.crew
        AlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text("Leave ${crew?.name ?: "crew"}?") },
            text = {
                Text(
                    when {
                        crew == null -> "You'll stop seeing this crew's feed and leaderboard."
                        crew.members.size == 1 -> "You're the last member, so the crew will be deleted."
                        crew.ownerId == viewModel.myUid -> "Ownership passes to another member. You can rejoin with the invite code."
                        else -> "You can rejoin later with the invite code."
                    }
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmLeave = false; viewModel.leaveCrew() }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { confirmLeave = false }) { Text("Cancel") } },
        )
    }
}

// ------------------------------------------------------------------------------ no crew

@Composable
private fun NoCrewContent(
    crewName: String,
    joinCode: String,
    busy: Boolean,
    onCrewNameChange: (String) -> Unit,
    onJoinCodeChange: (String) -> Unit,
    onCreate: () -> Unit,
    onJoin: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(
            "Crews are small groups (up to ${Crew.MAX_MEMBERS}) that see each other's shared logs, " +
                "react, and compete on a weekly leaderboard.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Create crew", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = crewName,
                    onValueChange = onCrewNameChange,
                    label = { Text("Crew name") },
                    placeholder = { Text("The Early Crew") },
                    singleLine = true,
                    supportingText = { Text("${crewName.length} / ${CrewRepository.MAX_CREW_NAME}") },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Words,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { if (crewName.isNotBlank()) onCreate() }),
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = onCreate,
                    enabled = !busy && crewName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) { ButtonLabel(busy, "Create crew") }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Join by code", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    value = joinCode,
                    onValueChange = onJoinCodeChange,
                    label = { Text("Invite code") },
                    placeholder = { Text("CRW246") },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = FontFamily.Monospace),
                    supportingText = { Text("${joinCode.length} / ${CrewRepository.CODE_LENGTH}") },
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = {
                        if (joinCode.length == CrewRepository.CODE_LENGTH) onJoin()
                    }),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedButton(
                    onClick = onJoin,
                    enabled = !busy && joinCode.length == CrewRepository.CODE_LENGTH,
                    modifier = Modifier.fillMaxWidth(),
                ) { ButtonLabel(busy, "Join crew") }
            }
        }
    }
}

@Composable
private fun UnavailableContent(message: String, busy: Boolean, onLeave: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("Crew unavailable", style = MaterialTheme.typography.titleLarge)
        Text(message, style = MaterialTheme.typography.bodyMedium)
        Button(onClick = onLeave, enabled = !busy) { ButtonLabel(busy, "Create or join another crew") }
    }
}

// ------------------------------------------------------------------------------ in crew

@Composable
private fun InCrewContent(
    crew: Crew,
    myUid: String,
    feed: FeedState,
    leaderboard: LeaderboardState,
    reactionsFor: @Composable (postId: String) -> List<Reaction>,
    onReact: (postId: String, ReactionType) -> Unit,
    onMetricChange: (LeaderboardMetric) -> Unit,
    onCopyCode: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item(key = "header") { CrewHeaderCard(crew, onCopyCode) }

        item(key = "feedTitle") {
            Text(
                "Live feed · Newest first",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        when (feed) {
            FeedState.Loading -> item(key = "feedLoading") { CenteredProgress(Modifier.height(96.dp)) }
            is FeedState.Error -> item(key = "feedError") {
                Text(feed.message, color = MaterialTheme.colorScheme.error)
            }
            is FeedState.Loaded -> if (feed.posts.isEmpty()) {
                item(key = "feedEmpty") {
                    EmptyCard("No shared logs yet. Meals and workouts your crew shares will show up here.")
                }
            } else {
                items(feed.posts, key = { it.id }) { post ->
                    PostCard(
                        post = post,
                        isMine = post.authorId == myUid,
                        myUid = myUid,
                        reactions = reactionsFor(post.id),
                        onReact = { type -> onReact(post.id, type) },
                    )
                }
            }
        }

        item(key = "leaderboard") {
            LeaderboardCard(leaderboard, onMetricChange, Modifier.padding(top = 8.dp))
        }
    }
}

@Composable
private fun CrewHeaderCard(crew: Crew, onCopyCode: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "${crew.name} · ${crew.members.size} / ${Crew.MAX_MEMBERS} members",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Invite code: ", style = MaterialTheme.typography.bodyMedium)
                Text(
                    crew.inviteCode,
                    style = MaterialTheme.typography.titleMedium,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onCopyCode) { Text("Copy") }
            }
        }
    }
}

@Composable
private fun PostCard(
    post: Post,
    isMine: Boolean,
    myUid: String,
    reactions: List<Reaction>,
    onReact: (ReactionType) -> Unit,
) {
    val mine = reactions.firstOrNull { it.uid == myUid }?.type
    val counts = reactions.groupingBy { it.type }.eachCount()

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                buildString {
                    append(if (isMine) "You" else post.authorName.ifBlank { "Member" })
                    append(" · ")
                    append(if (post.type == "meal") "Meal" else "Workout")
                    append(" · ")
                    append(relativeTime(post.createdAt))
                },
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(post.summary, style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ReactionType.entries.forEach { type ->
                    FilterChip(
                        selected = mine == type,
                        onClick = { onReact(type) },
                        label = { Text("${type.label} ${counts[type] ?: 0}") },
                    )
                }
            }
        }
    }
}

@Composable
private fun LeaderboardCard(
    state: LeaderboardState,
    onMetricChange: (LeaderboardMetric) -> Unit,
    modifier: Modifier = Modifier,
) {
    Card(modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Weekly leaderboard · ${state.weekLabel}", style = MaterialTheme.typography.titleMedium)

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                LeaderboardMetric.entries.forEachIndexed { index, metric ->
                    SegmentedButton(
                        selected = state.metric == metric,
                        onClick = { onMetricChange(metric) },
                        shape = SegmentedButtonDefaults.itemShape(index, LeaderboardMetric.entries.size),
                    ) { Text(if (metric == LeaderboardMetric.WORKOUTS) "Workouts" else "Steps") }
                }
            }

            when {
                state.loading -> CenteredProgress(Modifier.height(72.dp))
                state.error != null -> Text(state.error, color = MaterialTheme.colorScheme.error)
                else -> Column {
                    LeaderboardRowView("Rank", "Member", "Workouts", "Steps", header = true, metric = state.metric)
                    HorizontalDivider()
                    state.rows.forEach { row ->
                        LeaderboardRowView(
                            rank = row.rank.toString(),
                            name = row.name,
                            workouts = row.workouts.toString(),
                            steps = "%,d".format(row.steps),
                            highlight = row.isMe,
                            metric = state.metric,
                        )
                    }
                }
            }

            Text(
                "Resets Monday. Tap a selected reaction to remove it.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun LeaderboardRowView(
    rank: String,
    name: String,
    workouts: String,
    steps: String,
    metric: LeaderboardMetric,
    header: Boolean = false,
    highlight: Boolean = false,
) {
    val style = if (header) MaterialTheme.typography.labelMedium else MaterialTheme.typography.bodyMedium
    val bg = if (highlight) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface.copy(alpha = 0f)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(bg, RoundedCornerShape(8.dp))
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(rank, style = style, modifier = Modifier.width(44.dp))
        Text(
            name,
            style = style,
            fontWeight = if (highlight) FontWeight.Bold else null,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            workouts,
            style = style,
            fontWeight = if (!header && metric == LeaderboardMetric.WORKOUTS) FontWeight.Bold else null,
            modifier = Modifier.width(76.dp),
        )
        Text(
            steps,
            style = style,
            fontWeight = if (!header && metric == LeaderboardMetric.STEPS) FontWeight.Bold else null,
            modifier = Modifier.width(76.dp),
        )
    }
}

// ------------------------------------------------------------------------------ helpers

@Composable
private fun CenteredProgress(modifier: Modifier = Modifier.fillMaxSize()) {
    Box(modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
private fun EmptyCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Text(text, modifier = Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun ButtonLabel(busy: Boolean, text: String) {
    if (busy) {
        CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(8.dp))
    }
    Text(text)
}

private fun relativeTime(date: Date?): String =
    if (date == null) "just now"
    else DateUtils.getRelativeTimeSpanString(
        date.time, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS,
    ).toString()

private fun copyToClipboard(context: Context, code: String) {
    context.getSystemService(ClipboardManager::class.java)
        ?.setPrimaryClip(ClipData.newPlainText("Crew invite code", code))
}


// ------------------------------------------------------------------------------ previews

private val previewCrew = Crew("c1", "The Early Crew", "u1", listOf("u1", "u2", "u3"), "CRW246")

@Preview(showBackground = true, heightDp = 1100)
@Composable
private fun InCrewPreview() {
    CrewTheme {
        InCrewContent(
            crew = previewCrew,
            myUid = "u1",
            feed = FeedState.Loaded(
                listOf(
                    Post("p1", "u2", "Kelvin", "workout", "w1", "Upper body · 45 min · 3 exercises", "2026-11-10", Date(System.currentTimeMillis() - 600_000)),
                    Post("p2", "u1", "Shreyes", "meal", "m1", "Greek yogurt · Snack · 100 kcal · 17 g protein", "2026-11-10", Date(System.currentTimeMillis() - 2_100_000)),
                )
            ),
            leaderboard = LeaderboardState(
                loading = false,
                rows = listOf(
                    LeaderboardRow(1, "u2", "Kelvin", 4, 28400, false),
                    LeaderboardRow(2, "u1", "You", 3, 24100, true),
                    LeaderboardRow(3, "u3", "Maya", 2, 19600, false),
                ),
            ),
            reactionsFor = { if (it == "p1") listOf(Reaction("u1", ReactionType.STRONG), Reaction("u2", ReactionType.STRONG), Reaction("u3", ReactionType.FIRE)) else emptyList() },
            onReact = { _, _ -> },
            onMetricChange = {},
            onCopyCode = {},
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun NoCrewPreview() {
    CrewTheme {
        NoCrewContent("", "CRW2", false, {}, {}, {}, {})
    }
}
