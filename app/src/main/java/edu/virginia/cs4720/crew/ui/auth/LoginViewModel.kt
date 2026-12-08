package edu.virginia.cs4720.crew.ui.auth

import android.util.Patterns
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import edu.virginia.cs4720.crew.CrewApplication
import edu.virginia.cs4720.crew.data.AuthRepository
import edu.virginia.cs4720.crew.data.UserRepository
import edu.virginia.cs4720.crew.data.toAuthMessage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LoginUiState(
    val loading: Boolean = false,
    val emailError: String? = null,
    val passwordError: String? = null,
    val nameError: String? = null,
    val formError: String? = null,
    val info: String? = null,
)

/**
 * R1–R3. Form inputs live in [SavedStateHandle] so they survive rotation and process death (N1).
 * Navigation to Today happens automatically when the auth state changes (see CrewApp).
 */
class LoginViewModel(
    private val handle: SavedStateHandle,
    private val auth: AuthRepository,
    private val users: UserRepository,
) : ViewModel() {

    val email: StateFlow<String> = handle.getStateFlow(KEY_EMAIL, "")
    val password: StateFlow<String> = handle.getStateFlow(KEY_PASSWORD, "")
    val displayName: StateFlow<String> = handle.getStateFlow(KEY_NAME, "")
    val isSignUp: StateFlow<Boolean> = handle.getStateFlow(KEY_SIGN_UP, false)

    private val _ui = MutableStateFlow(LoginUiState())
    val ui: StateFlow<LoginUiState> = _ui.asStateFlow()

    fun onEmailChange(value: String) {
        handle[KEY_EMAIL] = value.trim()
        _ui.update { it.copy(emailError = null, formError = null, info = null) }
    }

    fun onPasswordChange(value: String) {
        handle[KEY_PASSWORD] = value
        _ui.update { it.copy(passwordError = null, formError = null) }
    }

    fun onNameChange(value: String) {
        handle[KEY_NAME] = value.take(UserRepository.MAX_NAME_LENGTH)
        _ui.update { it.copy(nameError = null, formError = null) }
    }

    fun toggleMode() {
        handle[KEY_SIGN_UP] = !isSignUp.value
        _ui.value = LoginUiState()
    }

    fun submit() {
        if (_ui.value.loading) return
        val signUp = isSignUp.value
        val email = email.value
        val password = password.value
        val name = displayName.value.trim()

        val emailError = when {
            email.isEmpty() -> "Enter your email."
            !Patterns.EMAIL_ADDRESS.matcher(email).matches() -> "Enter a valid email address."
            else -> null
        }
        val passwordError = when {
            password.isEmpty() -> "Enter your password."
            signUp && password.length < AuthRepository.MIN_PASSWORD_LENGTH ->
                "Use at least ${AuthRepository.MIN_PASSWORD_LENGTH} characters."
            else -> null
        }
        val nameError = if (signUp && name.isEmpty()) "Enter a display name for your crew." else null
        if (emailError != null || passwordError != null || nameError != null) {
            _ui.update { it.copy(emailError = emailError, passwordError = passwordError, nameError = nameError) }
            return
        }

        _ui.update { LoginUiState(loading = true) }
        viewModelScope.launch {
            try {
                val user = if (signUp) {
                    auth.signUp(email, password, name)
                } else {
                    auth.signIn(email, password)
                }
                // R2: create users/{uid} on first sign-in. A failure here (e.g. offline) is retried
                // by later crew actions, so it does not block signing in.
                runCatching { users.ensureUserDoc(user.uid, if (signUp) name else user.displayName) }
                handle[KEY_PASSWORD] = ""
                _ui.value = LoginUiState()
            } catch (e: Exception) {
                _ui.value = LoginUiState(formError = e.toAuthMessage())
            }
        }
    }

    fun sendPasswordReset() {
        val email = email.value
        if (email.isEmpty() || !Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            _ui.update { it.copy(emailError = "Enter your account email first, then tap \"Forgot password?\".") }
            return
        }
        _ui.update { LoginUiState(loading = true) }
        viewModelScope.launch {
            _ui.value = try {
                auth.sendPasswordReset(email)
                LoginUiState(info = "If an account exists for $email, a reset link is on its way.")
            } catch (e: Exception) {
                LoginUiState(formError = e.toAuthMessage())
            }
        }
    }

    companion object {
        private const val KEY_EMAIL = "email"
        private const val KEY_PASSWORD = "password"
        private const val KEY_NAME = "displayName"
        private const val KEY_SIGN_UP = "isSignUp"

        val Factory = viewModelFactory {
            initializer {
                val c = (this[APPLICATION_KEY] as CrewApplication).container
                LoginViewModel(createSavedStateHandle(), c.authRepository, c.userRepository)
            }
        }
    }
}
