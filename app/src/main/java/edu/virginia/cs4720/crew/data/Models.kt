package edu.virginia.cs4720.crew.data

import com.google.firebase.firestore.DocumentSnapshot
import java.util.Date

/** users/{uid} */
data class UserProfile(
    val uid: String,
    val displayName: String,
    val crewId: String?,
    val joinCode: String?,
)

/** crews/{crewId} */
data class Crew(
    val id: String,
    val name: String,
    val ownerId: String,
    val members: List<String>,
    val inviteCode: String,
) {
    companion object {
        const val MAX_MEMBERS = 10
    }
}

enum class PostType(val id: String) { MEAL("meal"), WORKOUT("workout") }

/** crews/{crewId}/posts/{uid_sourceId} — a copy of a member's shared meal or workout. */
data class Post(
    val id: String,
    val authorId: String,
    val authorName: String,
    val type: String,
    val sourceId: String,
    val summary: String,
    val day: String,
    val createdAt: Date?,
)

/** Fixed reaction set enforced by the security rules. */
enum class ReactionType(val id: String, val label: String) {
    STRONG("strong", "Strong"),
    FIRE("fire", "Fire"),
    CLAP("clap", "Clap");

    companion object {
        fun fromId(id: String?): ReactionType? = entries.firstOrNull { it.id == id }
    }
}

/** crews/{crewId}/posts/{postId}/reactions/{uid} */
data class Reaction(val uid: String, val type: ReactionType)

/** crews/{crewId}/weekly/{weekId_uid} */
data class WeeklyRow(
    val uid: String,
    val weekId: String,
    val workouts: Int,
    val steps: Int,
)

// ---------- Firestore mapping (manual, so no reflection / no-arg constructors needed) ----------

internal fun DocumentSnapshot.toUserProfile(): UserProfile? {
    if (!exists()) return null
    return UserProfile(
        uid = id,
        displayName = getString("displayName").orEmpty(),
        crewId = getString("crewId"),
        joinCode = getString("joinCode"),
    )
}

@Suppress("UNCHECKED_CAST")
internal fun DocumentSnapshot.toCrew(): Crew? {
    if (!exists()) return null
    return Crew(
        id = id,
        name = getString("name").orEmpty(),
        ownerId = getString("ownerId").orEmpty(),
        members = (get("members") as? List<String>).orEmpty(),
        inviteCode = getString("inviteCode").orEmpty(),
    )
}

internal fun DocumentSnapshot.toPost(): Post = Post(
    id = id,
    authorId = getString("authorId").orEmpty(),
    authorName = getString("authorName").orEmpty(),
    type = getString("type").orEmpty(),
    sourceId = getString("sourceId").orEmpty(),
    summary = getString("summary").orEmpty(),
    day = getString("day").orEmpty(),
    // Pending server timestamps are estimated locally so new posts sort to the top immediately.
    createdAt = getTimestamp("createdAt", DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)?.toDate(),
)

internal fun DocumentSnapshot.toReaction(): Reaction? =
    ReactionType.fromId(getString("emoji"))?.let { Reaction(uid = id, type = it) }

internal fun DocumentSnapshot.toWeeklyRow(): WeeklyRow = WeeklyRow(
    uid = getString("uid").orEmpty(),
    weekId = getString("weekId").orEmpty(),
    workouts = getLong("workouts")?.toInt() ?: 0,
    steps = getLong("steps")?.toInt() ?: 0,
)
