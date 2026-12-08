package edu.virginia.cs4720.crew.data

import com.google.android.gms.tasks.Task
import com.google.firebase.firestore.DocumentReference
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestoreException
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.QuerySnapshot
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Suspends until a Play Services [Task] completes (avoids an extra coroutines-play-services dependency). */
suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { cont ->
    addOnCompleteListener { task ->
        val error = task.exception
        when {
            error != null -> cont.resumeWithException(error)
            task.isCanceled -> cont.cancel()
            else -> cont.resume(task.result)
        }
    }
}

/**
 * Live document listener as a Flow. The listener is attached when collection starts and removed
 * when it stops, so screens collecting with lifecycle awareness re-attach after background/return.
 */
fun DocumentReference.observe(): Flow<DocumentSnapshot> = callbackFlow {
    val registration = addSnapshotListener { snapshot, error ->
        if (error != null) close(error) else if (snapshot != null) trySend(snapshot)
    }
    awaitClose { registration.remove() }
}

/** Live query listener as a Flow. See [DocumentReference.observe]. */
fun Query.observe(): Flow<QuerySnapshot> = callbackFlow {
    val registration = addSnapshotListener { snapshot, error ->
        if (error != null) close(error) else if (snapshot != null) trySend(snapshot)
    }
    awaitClose { registration.remove() }
}

/** Short, user-facing message for Firestore failures. */
fun Throwable.toFirestoreMessage(permissionDenied: String = "You don't have access to that."): String =
    when ((this as? FirebaseFirestoreException)?.code) {
        FirebaseFirestoreException.Code.PERMISSION_DENIED -> permissionDenied
        FirebaseFirestoreException.Code.UNAVAILABLE -> "You're offline. Check your connection and try again."
        FirebaseFirestoreException.Code.NOT_FOUND -> "That item no longer exists."
        else -> message ?: "Something went wrong. Please try again."
    }
