package edu.virginia.cs4720.crew.data

import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** users/{uid} */
class UserRepository(private val db: FirebaseFirestore) {

    fun userRef(uid: String): DocumentReference = db.collection(USERS).document(uid)

    /** R2: creates users/{uid} on first sign-in. Safe to call repeatedly. */
    suspend fun ensureUserDoc(uid: String, displayName: String?) {
        val ref = userRef(uid)
        if (ref.get().await().exists()) return
        ref.set(
            mapOf(
                "displayName" to cleanName(displayName),
                "crewId" to null,
                "joinCode" to null,
                "createdAt" to FieldValue.serverTimestamp(),
            )
        ).await()
    }

    fun observeUser(uid: String): Flow<UserProfile?> = userRef(uid).observe().map { it.toUserProfile() }

    /** Display names for crew-mates (rules allow a single-doc get for members of your crew). */
    suspend fun displayNames(uids: List<String>): Map<String, String> = coroutineScope {
        uids.map { uid ->
            async {
                val name = runCatching { userRef(uid).get().await().getString("displayName") }.getOrNull()
                uid to (name?.takeIf { it.isNotBlank() } ?: "Member")
            }
        }.awaitAll().toMap()
    }

    companion object {
        const val USERS = "users"
        const val MAX_NAME_LENGTH = 40

        fun cleanName(name: String?): String =
            name?.trim()?.take(MAX_NAME_LENGTH)?.takeIf { it.isNotEmpty() } ?: "Crew member"
    }
}
