package edu.virginia.cs4720.crew.data

import com.google.firebase.firestore.CollectionReference
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.security.SecureRandom

/** A failure with a message that is safe to show to the user as-is. */
class CrewException(message: String) : Exception(message)

/**
 * Crews, invite codes, the live feed, reactions and the weekly leaderboard (R21–R24).
 *
 * Every multi-document change is a single [com.google.firebase.firestore.WriteBatch] so the
 * security rules can verify the whole change with getAfter() (see firestore.rules).
 */
class CrewRepository(
    private val db: FirebaseFirestore,
    private val users: UserRepository,
) {
    private fun crews(): CollectionReference = db.collection(CREWS)
    private fun crewRef(crewId: String): DocumentReference = crews().document(crewId)
    private fun codeRef(code: String): DocumentReference = db.collection(INVITE_CODES).document(code)
    private fun posts(crewId: String): CollectionReference = crewRef(crewId).collection(POSTS)
    private fun reactions(crewId: String, postId: String): CollectionReference =
        posts(crewId).document(postId).collection(REACTIONS)
    private fun weekly(crewId: String): CollectionReference = crewRef(crewId).collection(WEEKLY)

    // ------------------------------------------------------------------ reads (live)

    fun observeCrew(crewId: String): Flow<Crew?> = crewRef(crewId).observe().map { it.toCrew() }

    /** R22: newest first, updating live. */
    fun observePosts(crewId: String, limit: Long = FEED_LIMIT): Flow<List<Post>> =
        posts(crewId)
            .orderBy("createdAt", Query.Direction.DESCENDING)
            .limit(limit)
            .observe()
            .map { snap -> snap.documents.map { it.toPost() } }

    fun observeReactions(crewId: String, postId: String): Flow<List<Reaction>> =
        reactions(crewId, postId).observe().map { snap -> snap.documents.mapNotNull { it.toReaction() } }

    /** R24: this week's rows (weekId = Monday), one per member who has logged anything. */
    fun observeWeekly(crewId: String, weekId: String): Flow<List<WeeklyRow>> =
        weekly(crewId)
            .whereEqualTo("weekId", weekId)
            .observe()
            .map { snap -> snap.documents.map { it.toWeeklyRow() } }

    // ------------------------------------------------------------------ create / join / leave

    /**
     * R21: creates a crew with you as owner and sole member, plus a unique 6-character invite
     * code, and points users/{uid}.crewId at it — atomically.
     */
    suspend fun createCrew(uid: String, displayName: String?, name: String): Crew {
        val crewName = name.trim()
        if (crewName.isEmpty() || crewName.length > MAX_CREW_NAME) {
            throw CrewException("Crew name must be 1–$MAX_CREW_NAME characters.")
        }
        users.ensureUserDoc(uid, displayName)

        repeat(CODE_ATTEMPTS) {
            val code = generateInviteCode()
            // Codes are never overwritten; pick another if this one is taken.
            if (codeRef(code).get().await().exists()) return@repeat

            val crew = crews().document()
            val batch = db.batch()
            batch.set(
                crew,
                mapOf(
                    "name" to crewName,
                    "ownerId" to uid,
                    "members" to listOf(uid),
                    "inviteCode" to code,
                    "createdAt" to FieldValue.serverTimestamp(),
                )
            )
            batch.set(codeRef(code), mapOf("crewId" to crew.id))
            batch.update(users.userRef(uid), mapOf("crewId" to crew.id, "joinCode" to null))
            try {
                batch.commit().await()
            } catch (e: FirebaseFirestoreException) {
                throw CrewException(
                    e.toFirestoreMessage(permissionDenied = "Couldn't create the crew. Leave your current crew first.")
                )
            }
            return Crew(crew.id, crewName, uid, listOf(uid), code)
        }
        throw CrewException("Couldn't generate a unique invite code. Please try again.")
    }

    /** R21: join by invite code; the rules enforce the 10-member cap and the code match. */
    suspend fun joinCrew(uid: String, displayName: String?, rawCode: String): String {
        val code = normalizeCode(rawCode)
        if (!INVITE_CODE_REGEX.matches(code)) {
            throw CrewException("Invite codes are 6 letters or numbers.")
        }
        users.ensureUserDoc(uid, displayName)

        val crewId = try {
            codeRef(code).get().await().getString("crewId")
        } catch (e: FirebaseFirestoreException) {
            throw CrewException(e.toFirestoreMessage())
        } ?: throw CrewException("No crew found for code $code.")

        val batch = db.batch()
        batch.update(users.userRef(uid), mapOf("joinCode" to code, "crewId" to crewId))
        batch.update(crewRef(crewId), "members", FieldValue.arrayUnion(uid))
        try {
            batch.commit().await()
        } catch (e: FirebaseFirestoreException) {
            throw CrewException(
                e.toFirestoreMessage(
                    permissionDenied = "Couldn't join: the crew is full (max ${Crew.MAX_MEMBERS}), " +
                        "the code is no longer valid, or you're already in a crew."
                )
            )
        }
        return crewId
    }

    /**
     * R26: leave the current crew. Owners hand the crew to the next member; the last member
     * deletes it. If the crew can no longer be read (deleted / removed), only the user's
     * crewId is cleared.
     */
    suspend fun leaveCrew(uid: String, crewId: String) {
        val crew = runCatching { crewRef(crewId).get().await().toCrew() }.getOrNull()
        val batch = db.batch()
        if (crew != null && uid in crew.members) {
            when {
                crew.ownerId != uid ->
                    batch.update(crewRef(crewId), "members", FieldValue.arrayRemove(uid))
                crew.members == listOf(uid) ->
                    batch.delete(crewRef(crewId))
                else -> {
                    val newOwner = crew.members.first { it != uid }
                    batch.update(
                        crewRef(crewId),
                        mapOf("ownerId" to newOwner, "members" to FieldValue.arrayRemove(uid)),
                    )
                }
            }
        }
        batch.update(users.userRef(uid), mapOf("crewId" to null, "joinCode" to null))
        try {
            batch.commit().await()
        } catch (e: FirebaseFirestoreException) {
            throw CrewException(e.toFirestoreMessage(permissionDenied = "Couldn't leave the crew."))
        }
    }

    // ------------------------------------------------------------------ reactions (R23)

    suspend fun setReaction(crewId: String, postId: String, uid: String, type: ReactionType) {
        reactions(crewId, postId).document(uid)
            .set(mapOf("emoji" to type.id, "createdAt" to FieldValue.serverTimestamp()))
            .await()
    }

    suspend fun removeReaction(crewId: String, postId: String, uid: String) {
        reactions(crewId, postId).document(uid).delete().await()
    }

    // ------------------------------------------------------------------ posts & weekly rows

    /**
     * Copies a shared log into the crew feed. Call this from Log Meal / Log Workout in the same
     * batch as the log itself (the rule checks that users/{uid}/{type}s/{sourceId}.shared == true).
     */
    fun addPostToBatch(
        batch: com.google.firebase.firestore.WriteBatch,
        crewId: String,
        authorId: String,
        authorName: String,
        type: PostType,
        sourceId: String,
        summary: String,
        day: String,
    ) {
        batch.set(
            posts(crewId).document("${authorId}_$sourceId"),
            mapOf(
                "authorId" to authorId,
                "authorName" to UserRepository.cleanName(authorName),
                "type" to type.id,
                "sourceId" to sourceId,
                "summary" to summary.trim().take(MAX_SUMMARY),
                "day" to day,
                "createdAt" to FieldValue.serverTimestamp(),
            )
        )
    }

    suspend fun deletePost(crewId: String, authorId: String, sourceId: String) {
        posts(crewId).document("${authorId}_$sourceId").delete().await()
    }

    /** Adds one workout to this week's leaderboard row (and refreshes steps). */
    fun addWorkoutToBatch(
        batch: com.google.firebase.firestore.WriteBatch,
        crewId: String,
        uid: String,
        weekId: String,
        weekSteps: Int,
    ) {
        batch.set(weeklyRef(crewId, weekId, uid), weeklyData(uid, weekId, weekSteps, workoutsDelta = 1), SetOptions.merge())
    }

    /**
     * XP-3: publishes this week's step total. Not awaited on purpose: Firestore queues the write
     * while offline and sends it when the connection returns.
     */
    fun upsertWeeklySteps(crewId: String, uid: String, weekId: String, weekSteps: Int) {
        weeklyRef(crewId, weekId, uid)
            .set(weeklyData(uid, weekId, weekSteps, workoutsDelta = 0), SetOptions.merge())
    }

    private fun weeklyRef(crewId: String, weekId: String, uid: String) =
        weekly(crewId).document("${weekId}_$uid")

    private fun weeklyData(uid: String, weekId: String, weekSteps: Int, workoutsDelta: Long) = mapOf(
        "uid" to uid,
        "weekId" to weekId,
        // increment(0) creates the field as 0 on a brand-new row without overwriting an existing count.
        "workouts" to FieldValue.increment(workoutsDelta),
        "steps" to weekSteps.coerceIn(0, MAX_WEEKLY_STEPS),
        "updatedAt" to FieldValue.serverTimestamp(),
    )

    companion object {
        const val CREWS = "crews"
        const val INVITE_CODES = "inviteCodes"
        const val POSTS = "posts"
        const val REACTIONS = "reactions"
        const val WEEKLY = "weekly"

        const val MAX_CREW_NAME = 40
        const val MAX_SUMMARY = 280
        const val MAX_WEEKLY_STEPS = 1_000_000
        const val FEED_LIMIT = 30L
        const val CODE_LENGTH = 6
        private const val CODE_ATTEMPTS = 5

        // No 0/O or 1/I so codes are easy to read aloud and type.
        private const val CODE_ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        private val INVITE_CODE_REGEX = Regex("^[A-Z0-9]{6}$")
        private val random = SecureRandom()

        fun generateInviteCode(): String =
            (1..CODE_LENGTH).map { CODE_ALPHABET[random.nextInt(CODE_ALPHABET.length)] }.joinToString("")

        fun normalizeCode(raw: String): String =
            raw.filter { it.isLetterOrDigit() }.uppercase().take(CODE_LENGTH)
    }
}
