package com.example.finora.ui.auth

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.example.finora.data.model.User
import com.example.finora.data.repository.AuthRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

class AuthViewModel(
    application: Application
) : AndroidViewModel(application) {

    private val repository =
        AuthRepository()

    private val auth =
        FirebaseAuth.getInstance()

    // =========================================================
    // STATES
    // =========================================================

    private val _authState =
        MutableLiveData<AuthState>(
            AuthState.Idle
        )

    val authState: LiveData<AuthState> =
        _authState

    private val _otpVerificationState =
        MutableLiveData<Boolean>()

    val otpVerificationState: LiveData<Boolean> =
        _otpVerificationState

    private val _userRole =
        MutableLiveData<String?>()

    val userRole: LiveData<String?> =
        _userRole

    val currentUser: FirebaseUser?
        get() = auth.currentUser

    // =========================================================
    // LOGIN
    // =========================================================

    fun login(
        email: String,
        password: String
    ) {

        _authState.value =
            AuthState.Loading

        _userRole.value =
            null

        viewModelScope.launch {

            Log.d(
                LOGIN_TAG,
                "Starting Firebase authentication."
            )

            val result =
                withTimeoutOrNull(
                    LOGIN_TIMEOUT_MS
                ) {

                    repository.login(
                        email,
                        password
                    )
                }

            if (result == null) {

                Log.e(
                    LOGIN_TAG,
                    "Firebase authentication timed out."
                )

                _authState.value =
                    AuthState.Error(
                        "Unable to connect to the authentication service. " +
                                "Please check your internet connection and try again."
                    )

                return@launch
            }

            result.fold(

                onSuccess = { firebaseUser ->

                    Log.d(
                        LOGIN_TAG,
                        "Firebase authentication successful. uid=${firebaseUser.uid}"
                    )

                    _authState.value =
                        AuthState.Success(
                            firebaseUser
                        )

                    /*
                     * FCM registration is best-effort only.
                     * It must never block login/navigation.
                     */
                    updateFcmToken(
                        firebaseUser.uid
                    )

                    fetchUserRole(
                        firebaseUser.uid
                    )
                },

                onFailure = { exception ->

                    Log.e(
                        LOGIN_TAG,
                        "Firebase authentication failed.",
                        exception
                    )

                    _authState.value =
                        AuthState.Error(
                            getFriendlyAuthMessage(
                                exception = exception,
                                context = AuthErrorContext.LOGIN
                            )
                        )
                }
            )
        }
    }

    // =========================================================
    // SIGN UP - REQUEST OTP
    // =========================================================

    /**
     * Starts secure Finora signup.
     *
     * Android DOES NOT generate the OTP.
     *
     * Render:
     * 1. Generates OTP
     * 2. Stores hashed OTP
     * 3. Sends OTP through Brevo
     */
    fun signUp(
        user: User,
        password: String
    ) {

        val email =
            user.email
                .trim()
                .lowercase(Locale.ROOT)

        if (email.isBlank()) {

            _authState.value =
                AuthState.Error(
                    "Email address is required."
                )

            return
        }

        val passwordError =
            getStrongPasswordError(
                password
            )

        if (passwordError != null) {

            _authState.value =
                AuthState.Error(
                    passwordError
                )

            return
        }

        _authState.value =
            AuthState.Loading

        OtpSession.clear()

        /*
         * Temporarily keep signup information while the
         * user moves to the OTP screen.
         *
         * OTP itself is NEVER stored here.
         */
        OtpSession.pendingUser =
            user

        OtpSession.pendingPassword =
            password

        OtpSession.purpose =
            AuthRepository.OTP_PURPOSE_SIGNUP

        viewModelScope.launch {

            val result =
                repository.requestOtp(
                    email = email,
                    purpose =
                        AuthRepository
                            .OTP_PURPOSE_SIGNUP
                )

            result.fold(

                onSuccess = {

                    _authState.value =
                        AuthState.OtpSent
                },

                onFailure = { exception ->

                    /*
                     * Request failed, so don't leave stale
                     * signup information in memory.
                     */
                    OtpSession.clear()

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "Failed to send OTP"
                        )
                }
            )
        }
    }

    // =========================================================
    // START PASSWORD RESET
    // =========================================================

    fun startPasswordReset(
        email: String
    ) {

        val normalizedEmail =
            email
                .trim()
                .lowercase(Locale.ROOT)

        if (normalizedEmail.isBlank()) {

            _authState.value =
                AuthState.Error(
                    "Email address is required."
                )

            return
        }

        _authState.value =
            AuthState.Loading

        OtpSession.clear()

        OtpSession.resetEmail =
            normalizedEmail

        OtpSession.purpose =
            AuthRepository
                .OTP_PURPOSE_PASSWORD_RESET

        viewModelScope.launch {

            val result =
                repository.requestOtp(
                    email = normalizedEmail,
                    purpose =
                        AuthRepository
                            .OTP_PURPOSE_PASSWORD_RESET
                )

            result.fold(

                onSuccess = {

                    _authState.value =
                        AuthState.OtpSent
                },

                onFailure = { exception ->

                    OtpSession.clear()

                    _authState.value =
                        AuthState.Error(
                            getFriendlyAuthMessage(
                                exception = exception,
                                context = AuthErrorContext.PASSWORD_RESET
                            )
                        )
                }
            )
        }
    }

    // =========================================================
    // VERIFY OTP
    // =========================================================

    /**
     * Sends the OTP entered by the user to Render.
     *
     * Android does NOT compare OTP strings locally.
     *
     * Render returns a short-lived verificationToken.
     */
    fun verifyOtp(
        enteredOtp: String
    ) {

        val otp =
            enteredOtp.trim()

        if (
            otp.length != 6 ||
            !otp.all { it.isDigit() }
        ) {

            _otpVerificationState.value =
                false

            _authState.value =
                AuthState.Error(
                    "Please enter a valid 6-digit OTP."
                )

            return
        }

        val purpose =
            OtpSession.purpose

        if (purpose.isBlank()) {

            _otpVerificationState.value =
                false

            _authState.value =
                AuthState.Error(
                    "OTP session missing. Please try again."
                )

            return
        }

        val email =
            when (purpose) {

                AuthRepository
                    .OTP_PURPOSE_SIGNUP -> {

                    OtpSession
                        .pendingUser
                        ?.email
                        ?.trim()
                        ?.lowercase(Locale.ROOT)
                        .orEmpty()
                }

                AuthRepository
                    .OTP_PURPOSE_PASSWORD_RESET -> {

                    OtpSession
                        .resetEmail
                        .trim()
                        .lowercase(Locale.ROOT)
                }

                else -> ""
            }

        if (email.isBlank()) {

            _otpVerificationState.value =
                false

            _authState.value =
                AuthState.Error(
                    "OTP session information is missing."
                )

            return
        }

        _authState.value =
            AuthState.Loading

        viewModelScope.launch {

            val result =
                repository.verifyOtp(
                    email = email,
                    otp = otp,
                    purpose = purpose
                )

            result.fold(

                onSuccess = { verificationToken ->

                    OtpSession.verificationToken =
                        verificationToken

                    _otpVerificationState.value =
                        true

                    when (purpose) {

                        AuthRepository
                            .OTP_PURPOSE_SIGNUP -> {

                            createAccountAfterOtp(
                                verificationToken
                            )
                        }

                        AuthRepository
                            .OTP_PURPOSE_PASSWORD_RESET -> {

                            /*
                             * Do NOT reset the password here.
                             *
                             * OTP verification succeeded.
                             * ResetPasswordActivity should now
                             * ask for the NEW password.
                             */
                            _authState.value =
                                AuthState.OtpVerifiedForPasswordReset
                        }

                        else -> {

                            _otpVerificationState.value =
                                false

                            _authState.value =
                                AuthState.Error(
                                    "Unknown OTP purpose."
                                )
                        }
                    }
                },

                onFailure = { exception ->

                    _otpVerificationState.value =
                        false

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "OTP verification failed"
                        )
                }
            )
        }
    }

    // =========================================================
    // CREATE ACCOUNT AFTER OTP
    // =========================================================

    private fun createAccountAfterOtp(
        verificationToken: String
    ) {

        val user =
            OtpSession.pendingUser

        val password =
            OtpSession.pendingPassword

        if (
            user == null ||
            password.isBlank()
        ) {

            _otpVerificationState.value =
                false

            _authState.value =
                AuthState.Error(
                    "Signup information is missing. Please sign up again."
                )

            return
        }

        _authState.value =
            AuthState.Loading

        viewModelScope.launch {

            val result =
                repository.registerViaBackend(
                    user = user,
                    password = password,
                    verificationToken =
                        verificationToken
                )

            result.fold(

                onSuccess = { firebaseUser ->

                    _otpVerificationState.value =
                        true

                    /*
                     * Clear password and verification token
                     * as soon as registration succeeds.
                     */
                    OtpSession.clear()

                    _authState.value =
                        AuthState.Success(
                            firebaseUser
                        )

                    updateFcmToken(
                        firebaseUser.uid
                    )

                    fetchUserRole(
                        firebaseUser.uid
                    )
                },

                onFailure = { exception ->

                    _otpVerificationState.value =
                        false

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "Account creation failed"
                        )
                }
            )
        }
    }

    // =========================================================
    // COMPLETE PASSWORD RESET
    // =========================================================

    /**
     * Called from ResetPasswordActivity after:
     *
     * /otp/request
     * -> /otp/verify
     * -> verificationToken
     *
     * This directly changes the Firebase Auth password through
     * the Render backend.
     */
    fun completePasswordReset(
        newPassword: String
    ) {

        val email =
            OtpSession
                .resetEmail
                .trim()
                .lowercase(Locale.ROOT)

        val verificationToken =
            OtpSession
                .verificationToken
                .trim()

        if (email.isBlank()) {

            _authState.value =
                AuthState.Error(
                    "Password reset session is missing."
                )

            return
        }

        if (verificationToken.isBlank()) {

            _authState.value =
                AuthState.Error(
                    "OTP verification is required."
                )

            return
        }

        val passwordError =
            getStrongPasswordError(
                newPassword
            )

        if (passwordError != null) {

            _authState.value =
                AuthState.Error(
                    passwordError
                )

            return
        }

        _authState.value =
            AuthState.Loading

        viewModelScope.launch {

            val result =
                repository
                    .resetPasswordViaBackend(
                        email = email,
                        newPassword = newPassword,
                        verificationToken =
                            verificationToken
                    )

            result.fold(

                onSuccess = {

                    OtpSession.clear()

                    _otpVerificationState.value =
                        true

                    _authState.value =
                        AuthState.PasswordResetSuccess
                },

                onFailure = { exception ->

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "Failed to reset password"
                        )
                }
            )
        }
    }

    // =========================================================
    // RESEND OTP
    // =========================================================

    fun resendOtp() {

        val purpose =
            OtpSession.purpose

        if (purpose.isBlank()) {

            _authState.value =
                AuthState.Error(
                    "OTP session missing. Please try again."
                )

            return
        }

        val email =
            when (purpose) {

                AuthRepository
                    .OTP_PURPOSE_SIGNUP -> {

                    OtpSession
                        .pendingUser
                        ?.email
                        ?.trim()
                        ?.lowercase(Locale.ROOT)
                        .orEmpty()
                }

                AuthRepository
                    .OTP_PURPOSE_PASSWORD_RESET -> {

                    OtpSession
                        .resetEmail
                        .trim()
                        .lowercase(Locale.ROOT)
                }

                else -> ""
            }

        if (email.isBlank()) {

            _authState.value =
                AuthState.Error(
                    "User information is missing. Please try again."
                )

            return
        }

        _authState.value =
            AuthState.Loading

        viewModelScope.launch {

            val result =
                repository.requestOtp(
                    email = email,
                    purpose = purpose
                )

            result.fold(

                onSuccess = {

                    /*
                     * Previous verification token must not
                     * survive a new OTP request.
                     */
                    OtpSession.verificationToken =
                        ""

                    _authState.value =
                        AuthState.OtpSent
                },

                onFailure = { exception ->

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "Failed to resend OTP"
                        )
                }
            )
        }
    }

    // =========================================================
    // USER ROLE
    // =========================================================

    fun fetchUserRole(
        uid: String
    ) {

        if (uid.isBlank()) {

            _authState.value =
                AuthState.Error(
                    "Unable to load account information."
                )

            return
        }

        viewModelScope.launch {

            Log.d(
                LOGIN_TAG,
                "Loading Finora user profile and role. uid=$uid"
            )

            val result =
                withTimeoutOrNull(
                    ROLE_TIMEOUT_MS
                ) {

                    repository.getUserData(
                        uid
                    )
                }

            if (result == null) {

                Log.e(
                    LOGIN_TAG,
                    "User role loading timed out. uid=$uid"
                )

                _authState.value =
                    AuthState.Error(
                        "Your account was signed in, but Finora could not load " +
                                "your profile. Please check your connection and try again."
                    )

                return@launch
            }

            result.fold(

                onSuccess = { user ->

                    val normalizedRole =
                        user.role.trim()

                    if (
                        normalizedRole.isBlank()
                    ) {

                        Log.e(
                            LOGIN_TAG,
                            "User profile has no role. uid=$uid"
                        )

                        _authState.value =
                            AuthState.Error(
                                "Your Finora account role is missing. Please contact support."
                            )

                        return@fold
                    }

                    Log.d(
                        LOGIN_TAG,
                        "User role loaded successfully. uid=$uid role=$normalizedRole"
                    )

                    _userRole.value =
                        normalizedRole
                },

                onFailure = { exception ->

                    Log.e(
                        LOGIN_TAG,
                        "Failed to load user role. uid=$uid",
                        exception
                    )

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?.takeIf {
                                    it.isNotBlank()
                                }
                                ?: "Failed to load user role."
                        )
                }
            )
        }
    }

    // =========================================================
    // CHANGE PASSWORD - LOGGED-IN USER
    // =========================================================

    /**
     * This is for PrivacyActivity.
     *
     * The user is already logged in and PrivacyActivity
     * reauthenticates them before calling this method.
     */
    fun updateNewPassword(
        password: String
    ) {

        val passwordError =
            getStrongPasswordError(
                password
            )

        if (passwordError != null) {

            _authState.value =
                AuthState.Error(
                    passwordError
                )

            return
        }

        _authState.value =
            AuthState.Loading

        viewModelScope.launch {

            val result =
                repository.updatePassword(
                    password
                )

            result.fold(

                onSuccess = {

                    _authState.value =
                        AuthState.PasswordUpdateSuccess
                },

                onFailure = { exception ->

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "Failed to update password"
                        )
                }
            )
        }
    }

    // =========================================================
    // SEARCHABILITY
    // =========================================================

    // =========================================================
// SEARCHABILITY
// =========================================================

    fun updateSearchability(
        uid: String,
        isSearchable: Boolean,
        onResult: (Boolean) -> Unit
    ) {

        if (uid.isBlank()) {

            onResult(false)

            return
        }

        viewModelScope.launch {

            val result =
                repository.updateSearchability(
                    uid,
                    isSearchable
                )

            result.fold(

                onSuccess = {

                    onResult(true)
                },

                onFailure = { exception ->

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "Failed to update privacy setting"
                        )

                    onResult(false)
                }
            )
        }
    }

    // =========================================================
    // FINORA EMAIL VERIFICATION STATUS
    // =========================================================

    fun checkFinoraEmailVerification(
        uid: String,
        onResult: (Boolean) -> Unit
    ) {

        if (uid.isBlank()) {

            onResult(false)

            return
        }

        viewModelScope.launch {

            val result =
                repository
                    .isFinoraEmailVerified(
                        uid
                    )

            result.fold(

                onSuccess = { verified ->

                    onResult(
                        verified
                    )
                },

                onFailure = {

                    onResult(
                        false
                    )
                }
            )
        }
    }

    // =========================================================
    // DELETE ACCOUNT
    // =========================================================

    fun deleteAccount() {

        _authState.value =
            AuthState.Loading

        viewModelScope.launch {

            val result =
                repository.deleteAccount()

            result.fold(

                onSuccess = {

                    OtpSession.clear()

                    _userRole.value =
                        null

                    _authState.value =
                        AuthState.AccountDeleted
                },

                onFailure = { exception ->

                    _authState.value =
                        AuthState.Error(
                            exception.message
                                ?: "Failed to delete account"
                        )
                }
            )
        }
    }

    // =========================================================
    // LOGOUT
    // =========================================================

    // =========================================================
// LOGOUT
// =========================================================

    fun logout() {

        if (
            auth.currentUser == null
        ) {

            OtpSession.clear()

            _userRole.value =
                null

            _authState.value =
                AuthState.Idle

            return
        }

        _authState.value =
            AuthState.Loading

        viewModelScope.launch {

            try {

                /*
                 * AuthRepository.logout() is the single authority for
                 * logout cleanup.
                 *
                 * It performs:
                 *
                 * 1. Safe FCM token detachment from the outgoing user
                 * 2. FirebaseMessaging.deleteToken()
                 * 3. Room database cleanup
                 * 4. FirebaseAuth.signOut()
                 *
                 * Do not separately remove the FCM token here because
                 * doing so in multiple places can cause token races.
                 */
                repository.logout(
                    getApplication()
                )

            } catch (exception: Exception) {

                /*
                 * Repository.logout() already treats its cleanup as
                 * best-effort and signs out in finally.
                 *
                 * This is only a final safety fallback for an
                 * unexpected exception outside that normal flow.
                 */
                if (
                    auth.currentUser != null
                ) {

                    auth.signOut()
                }

            } finally {

                /*
                 * Authentication-only temporary data must never survive
                 * a logout/account switch.
                 */
                OtpSession.clear()

                _userRole.value =
                    null

                _otpVerificationState.value =
                    false

                _authState.value =
                    AuthState.Idle
            }
        }
    }

    // =========================================================
    // FCM TOKEN
    // =========================================================

    private fun updateFcmToken(
        uid: String
    ) {

        if (uid.isBlank()) {
            return
        }

        FirebaseMessaging
            .getInstance()
            .token
            .addOnCompleteListener { task ->

                if (!task.isSuccessful) {
                    return@addOnCompleteListener
                }

                val token =
                    task.result

                if (token.isBlank()) {
                    return@addOnCompleteListener
                }

                viewModelScope.launch {

                    repository.updateFcmToken(
                        uid,
                        token
                    )
                }
            }
    }

    // =========================================================
    // STRONG PASSWORD POLICY
    // =========================================================

    /*
     * Finora uses the same password requirements for:
     * - account registration
     * - password reset
     * - logged-in password changes
     *
     * Required:
     * - at least 8 characters
     * - at least one uppercase letter
     * - at least one lowercase letter
     * - at least one number
     * - at least one special character
     */
    private fun getStrongPasswordError(
        password: String
    ): String? {

        return when {

            password.length < 8 ->
                "Password must contain at least 8 characters."

            password.none { it.isUpperCase() } ->
                "Password must include at least one uppercase letter."

            password.none { it.isLowerCase() } ->
                "Password must include at least one lowercase letter."

            password.none { it.isDigit() } ->
                "Password must include at least one number."

            password.none { !it.isLetterOrDigit() } ->
                "Password must include at least one special character."

            else ->
                null
        }
    }


    // =========================================================
    // USER-FRIENDLY AUTHENTICATION ERRORS
    // =========================================================

    private enum class AuthErrorContext {
        LOGIN,
        PASSWORD_RESET,
        GENERAL
    }


    private fun getFriendlyAuthMessage(
        exception: Throwable,
        context: AuthErrorContext =
            AuthErrorContext.GENERAL
    ): String {

        val rawMessage =
            exception.message
                ?.trim()
                .orEmpty()

        val normalized =
            rawMessage.lowercase(
                Locale.ROOT
            )

        /*
         * Firebase may expose different error text/codes depending
         * on SDK version and whether Email Enumeration Protection
         * is enabled.
         *
         * When Firebase can safely distinguish the cause, Finora
         * gives the specific message. When Firebase intentionally
         * combines wrong-email/wrong-password into INVALID_CREDENTIAL,
         * Finora must not guess which one was wrong.
         */
        return when {

            normalized.contains(
                "error_invalid_email"
            ) ||
                    normalized.contains(
                        "badly formatted"
                    ) ||
                    normalized.contains(
                        "invalid email"
                    ) -> {

                "Please enter a valid email address."
            }


            normalized.contains(
                "error_user_not_found"
            ) ||
                    normalized.contains(
                        "user not found"
                    ) ||
                    normalized.contains(
                        "no user record"
                    ) ||
                    normalized.contains(
                        "account not found"
                    ) ||
                    normalized.contains(
                        "email not found"
                    ) -> {

                "No account was found with this email address."
            }


            normalized.contains(
                "error_wrong_password"
            ) ||
                    normalized.contains(
                        "wrong password"
                    ) ||
                    normalized.contains(
                        "password is invalid"
                    ) -> {

                "Incorrect password. Please try again."
            }


            normalized.contains(
                "error_invalid_credential"
            ) ||
                    normalized.contains(
                        "invalid credential"
                    ) ||
                    normalized.contains(
                        "invalid login credentials"
                    ) -> {

                if (
                    context ==
                    AuthErrorContext.LOGIN
                ) {

                    "Incorrect email or password. Please try again."

                } else {

                    "The account information could not be verified."
                }
            }


            normalized.contains(
                "too many requests"
            ) ||
                    normalized.contains(
                        "error_too_many_requests"
                    ) -> {

                "Too many attempts. Please wait a moment and try again."
            }


            normalized.contains(
                "network"
            ) ||
                    normalized.contains(
                        "unable to resolve host"
                    ) ||
                    normalized.contains(
                        "failed to connect"
                    ) ||
                    normalized.contains(
                        "timeout"
                    ) ||
                    normalized.contains(
                        "timed out"
                    ) -> {

                "Unable to connect. Please check your internet connection and try again."
            }


            context ==
                    AuthErrorContext.PASSWORD_RESET &&
                    (
                            normalized.contains(
                                "not registered"
                            ) ||
                                    normalized.contains(
                                        "does not exist"
                                    ) ||
                                    normalized.contains(
                                        "couldn't find"
                                    ) ||
                                    normalized.contains(
                                        "could not find"
                                    )
                            ) -> {

                "No account was found with this email address."
            }


            rawMessage.isNotBlank() -> {

                rawMessage
            }


            context ==
                    AuthErrorContext.LOGIN -> {

                "Unable to sign in. Please try again."
            }


            context ==
                    AuthErrorContext.PASSWORD_RESET -> {

                "Unable to send a verification code. Please try again."
            }


            else -> {

                "Something went wrong. Please try again."
            }
        }
    }


    companion object {

        private const val LOGIN_TAG =
            "LOGIN_FLOW"

        private const val LOGIN_TIMEOUT_MS =
            32_000L

        private const val ROLE_TIMEOUT_MS =
            12_000L
    }

    // =========================================================
    // AUTH STATE
    // =========================================================

    sealed class AuthState {

        object Idle :
            AuthState()

        object Loading :
            AuthState()

        object OtpSent :
            AuthState()

        /**
         * OTP was verified for password reset.
         *
         * UI should navigate to ResetPasswordActivity.
         */
        object OtpVerifiedForPasswordReset :
            AuthState()

        data class Success(
            val user: FirebaseUser
        ) : AuthState()

        object PasswordResetSuccess :
            AuthState()

        object PasswordUpdateSuccess :
            AuthState()

        object AccountDeleted :
            AuthState()

        data class Error(
            val message: String
        ) : AuthState()
    }
}
