package edu.virginia.cs4720.crew.data

import com.google.firebase.FirebaseNetworkException
import com.google.firebase.FirebaseTooManyRequestsException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthInvalidCredentialsException
import com.google.firebase.auth.FirebaseAuthInvalidUserException
import com.google.firebase.auth.FirebaseAuthUserCollisionException
import com.google.firebase.auth.FirebaseAuthWeakPasswordException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.UserProfileChangeRequest
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

/** Firebase Authentication (email + password) — R1–R4. */
class AuthRepository(private val auth: FirebaseAuth) {

    val currentUser: FirebaseUser? get() = auth.currentUser
    val currentUid: String? get() = auth.currentUser?.uid

    /** Emits the signed-in user (or null) now and on every sign-in / sign-out. */
    val authState: Flow<FirebaseUser?> = callbackFlow {
        val listener = FirebaseAuth.AuthStateListener { trySend(it.currentUser) }
        auth.addAuthStateListener(listener)
        awaitClose { auth.removeAuthStateListener(listener) }
    }

    suspend fun signIn(email: String, password: String): FirebaseUser =
        checkNotNull(auth.signInWithEmailAndPassword(email, password).await().user)

    suspend fun signUp(email: String, password: String, displayName: String): FirebaseUser {
        val user = checkNotNull(auth.createUserWithEmailAndPassword(email, password).await().user)
        user.updateProfile(
            UserProfileChangeRequest.Builder().setDisplayName(displayName).build()
        ).await()
        return user
    }

    suspend fun sendPasswordReset(email: String) {
        auth.sendPasswordResetEmail(email).await()
    }

    fun signOut() = auth.signOut()

    companion object {
        const val MIN_PASSWORD_LENGTH = 8
    }
}

/** Maps Firebase Auth failures to the inline messages required by R3. */
fun Throwable.toAuthMessage(): String = when (this) {
    // WeakPassword extends InvalidCredentials, so it must come first.
    is FirebaseAuthWeakPasswordException ->
        "Password is too weak. Use at least ${AuthRepository.MIN_PASSWORD_LENGTH} characters."
    is FirebaseAuthInvalidUserException -> "No account found for that email."
    is FirebaseAuthInvalidCredentialsException -> "Wrong email or password."
    is FirebaseAuthUserCollisionException -> "An account with that email already exists."
    is FirebaseNetworkException -> "No network connection. Check your connection and try again."
    is FirebaseTooManyRequestsException -> "Too many attempts. Please wait and try again."
    else -> message ?: "Something went wrong. Please try again."
}
