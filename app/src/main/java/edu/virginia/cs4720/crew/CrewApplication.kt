package edu.virginia.cs4720.crew

import android.app.Application
import android.content.Context
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import edu.virginia.cs4720.crew.data.AuthRepository
import edu.virginia.cs4720.crew.data.CrewRepository
import edu.virginia.cs4720.crew.data.StepRepository
import edu.virginia.cs4720.crew.data.UserRepository

class CrewApplication : Application() {

    /**
     * False when app/google-services.json was not added before building; the UI then shows
     * setup instructions instead of crashing.
     */
    val firebaseReady: Boolean by lazy { FirebaseApp.getApps(this).isNotEmpty() }

    val container: AppContainer by lazy { AppContainer(this) }
}

/** Simple manual dependency container (one instance per process). */
class AppContainer(context: Context) {
    private val firestore: FirebaseFirestore by lazy { FirebaseFirestore.getInstance() }

    val authRepository by lazy { AuthRepository(FirebaseAuth.getInstance()) }
    val userRepository by lazy { UserRepository(firestore) }
    val crewRepository by lazy { CrewRepository(firestore, userRepository) }
    val stepRepository by lazy { StepRepository.from(context) }
}
