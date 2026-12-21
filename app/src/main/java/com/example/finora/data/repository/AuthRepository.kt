package com.example.finora.data.repository

import android.content.Context
import android.util.Log
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.model.User
import com.google.firebase.Timestamp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.messaging.FirebaseMessaging
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Date
import java.util.Locale

class AuthRepository(
    private val auth: FirebaseAuth =
        FirebaseAuth.getInstance(),
    private val firestore: FirebaseFirestore =
        FirebaseFirestore.getInstance()
) {

    val currentUser: FirebaseUser?
        get() =
            auth.currentUser

    companion object {

        private const val TAG =
            "AuthRepository"

        private const val USERS_COLLECTION =
            "users"

        private const val FIELD_FCM_TOKEN =
            "fcmToken"

        private const val FIELD_FCM_TOKEN_UPDATED_AT =
            "fcmTokenUpdatedAt"

        private const val BASE_URL =
            "https://finora-backend-1.onrender.com"

        private const val OTP_REQUEST_URL =
            "$BASE_URL/otp/request"

        private const val OTP_VERIFY_URL =
            "$BASE_URL/otp/verify"

        private const val REGISTER_URL =
            "$BASE_URL/auth/register"

        private const val RESET_PASSWORD_URL =
            "$BASE_URL/auth/reset-password"

        private const val CONNECT_TIMEOUT =
            90_000

        private const val READ_TIMEOUT =
            90_000

        /*
         * Authentication/profile calls must fail cleanly instead of
         * leaving the Login screen spinning indefinitely.
         */
        private const val FIREBASE_AUTH_TIMEOUT_MS =
            30_000L

        private const val FIRESTORE_PROFILE_TIMEOUT_MS =
            12_000L

        private const val PROFILE_MIGRATION_TIMEOUT_MS =
            5_000L

        /*
         * Logout cleanup is best-effort and must never make the user
         * wait for slow Firebase Messaging / Firestore calls.
         *
         * Pending financial data is already handled safely by
         * SettingsActivity before AuthRepository.logout() is called.
         */
        private const val LOGOUT_FCM_TOKEN_TIMEOUT_MS =
            500L

        private const val LOGOUT_FCM_DETACH_TIMEOUT_MS =
            1_000L

        private const val LOGOUT_FCM_DELETE_TIMEOUT_MS =
            1_000L

        const val OTP_PURPOSE_SIGNUP =
            "signup"

        const val OTP_PURPOSE_PASSWORD_RESET =
            "password_reset"
    }

    // =========================================================
    // LOGIN
    // =========================================================

    suspend fun login(
        email: String,
        password: String
    ): Result<FirebaseUser> {

        return try {

            val normalizedEmail =
                email
                    .trim()
                    .lowercase(
                        Locale.ROOT
                    )

            require(
                normalizedEmail.isNotBlank()
            ) {
                "Email address is required."
            }

            require(
                password.isNotBlank()
            ) {
                "Password is required."
            }

            Log.d(
                TAG,
                "Firebase sign-in request started."
            )

            val authResult =
                withTimeoutOrNull(
                    FIREBASE_AUTH_TIMEOUT_MS
                ) {

                    auth
                        .signInWithEmailAndPassword(
                            normalizedEmail,
                            password
                        )
                        .await()
                }
                    ?: return Result.failure(
                        Exception(
                            "Unable to connect to the authentication service. " +
                                    "Please check your internet connection and try again."
                        )
                    )

            val firebaseUser =
                authResult.user
                    ?: throw Exception(
                        "Login failed."
                    )

            Log.d(
                TAG,
                "Firebase sign-in completed. uid=${firebaseUser.uid}"
            )

            Result.success(
                firebaseUser
            )

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Firebase sign-in failed.",
                exception
            )

            val friendlyException =
                mapLoginException(
                    exception
                )

            Result.failure(
                friendlyException
            )
        }
    }


    private fun mapLoginException(
        exception: Exception
    ): Exception {

        if (
            exception is FirebaseAuthException
        ) {

            return when (
                exception.errorCode
            ) {

                "ERROR_INVALID_EMAIL" -> {
                    Exception(
                        "Please enter a valid email address.",
                        exception
                    )
                }

                "ERROR_USER_NOT_FOUND" -> {
                    Exception(
                        "No account was found with this email address.",
                        exception
                    )
                }

                "ERROR_WRONG_PASSWORD" -> {
                    Exception(
                        "Incorrect password. Please try again.",
                        exception
                    )
                }

                /*
                 * Newer Firebase projects may enable Email Enumeration
                 * Protection. In that configuration, Firebase can return
                 * ERROR_INVALID_CREDENTIAL for both an unknown email and
                 * a wrong password. Finora must not falsely tell the user
                 * which field was incorrect.
                 */
                "ERROR_INVALID_CREDENTIAL" -> {
                    Exception(
                        "Incorrect email or password. Please try again.",
                        exception
                    )
                }

                "ERROR_TOO_MANY_REQUESTS" -> {
                    Exception(
                        "Too many attempts. Please wait a moment and try again.",
                        exception
                    )
                }

                "ERROR_NETWORK_REQUEST_FAILED" -> {
                    Exception(
                        "Unable to connect. Please check your internet connection and try again.",
                        exception
                    )
                }

                else -> {
                    Exception(
                        exception.localizedMessage
                            ?: "Unable to sign in. Please try again.",
                        exception
                    )
                }
            }
        }

        val message =
            exception.message
                ?.lowercase(
                    Locale.ROOT
                )
                .orEmpty()

        return when {

            message.contains(
                "network"
            ) ||
                    message.contains(
                        "unable to resolve host"
                    ) ||
                    message.contains(
                        "failed to connect"
                    ) ||
                    message.contains(
                        "timeout"
                    ) -> {

                Exception(
                    "Unable to connect. Please check your internet connection and try again.",
                    exception
                )
            }

            else -> {
                exception
            }
        }
    }

    // =========================================================
    // REQUEST OTP
    // =========================================================

    suspend fun requestOtp(
        email: String,
        purpose: String
    ): Result<Unit> =
        withContext(
            Dispatchers.IO
        ) {

            try {

                val normalizedEmail =
                    email
                        .trim()
                        .lowercase(
                            Locale.ROOT
                        )

                val normalizedPurpose =
                    normalizeOtpPurpose(
                        purpose
                    )

                require(
                    normalizedEmail.isNotBlank()
                ) {
                    "Email address is required."
                }

                val requestBody =
                    JSONObject().apply {

                        put(
                            "email",
                            normalizedEmail
                        )

                        put(
                            "purpose",
                            normalizedPurpose
                        )
                    }

                postJson(
                    url = OTP_REQUEST_URL,
                    requestBody = requestBody
                )

                Result.success(Unit)

            } catch (exception: Exception) {

                Result.failure(
                    exception
                )
            }
        }

    // =========================================================
    // VERIFY OTP
    // =========================================================

    suspend fun verifyOtp(
        email: String,
        otp: String,
        purpose: String
    ): Result<String> =
        withContext(
            Dispatchers.IO
        ) {

            try {

                val normalizedEmail =
                    email
                        .trim()
                        .lowercase(
                            Locale.ROOT
                        )

                val normalizedOtp =
                    otp.trim()

                val normalizedPurpose =
                    normalizeOtpPurpose(
                        purpose
                    )

                require(
                    normalizedEmail.isNotBlank()
                ) {
                    "Email address is required."
                }

                require(
                    normalizedOtp.length == 6 &&
                            normalizedOtp.all {
                                it.isDigit()
                            }
                ) {
                    "OTP must contain exactly 6 digits."
                }

                val requestBody =
                    JSONObject().apply {

                        put(
                            "email",
                            normalizedEmail
                        )

                        put(
                            "otp",
                            normalizedOtp
                        )

                        put(
                            "purpose",
                            normalizedPurpose
                        )
                    }

                val response =
                    postJson(
                        url = OTP_VERIFY_URL,
                        requestBody = requestBody
                    )

                val verificationToken =
                    response
                        .optString(
                            "verificationToken",
                            ""
                        )
                        .trim()

                if (
                    verificationToken.isBlank()
                ) {

                    throw Exception(
                        "Verification succeeded but no verification token was returned."
                    )
                }

                Result.success(
                    verificationToken
                )

            } catch (exception: Exception) {

                Result.failure(
                    exception
                )
            }
        }

    // =========================================================
    // REGISTER THROUGH RENDER
    // =========================================================

    suspend fun registerViaBackend(
        user: User,
        password: String,
        verificationToken: String
    ): Result<FirebaseUser> {

        return try {

            val normalizedEmail =
                user.email
                    .trim()
                    .lowercase(
                        Locale.ROOT
                    )

            val normalizedName =
                user.name
                    .trim()
                    .replace(
                        "\\s+".toRegex(),
                        " "
                    )

            val normalizedRole =
                normalizeRole(
                    user.role
                )

            require(
                normalizedEmail.isNotBlank()
            ) {
                "Email address is required."
            }

            require(
                normalizedName.isNotBlank()
            ) {
                "Name is required."
            }

            require(
                user.age in 15..100
            ) {
                "Age must be between 15 and 100."
            }

            require(
                password.length >= 6
            ) {
                "Password must contain at least 6 characters."
            }

            require(
                verificationToken.isNotBlank()
            ) {
                "Verification token is required."
            }

            val requestBody =
                JSONObject().apply {

                    put(
                        "email",
                        normalizedEmail
                    )

                    put(
                        "password",
                        password
                    )

                    put(
                        "verificationToken",
                        verificationToken.trim()
                    )

                    put(
                        "name",
                        normalizedName
                    )

                    put(
                        "age",
                        user.age
                    )

                    put(
                        "role",
                        normalizedRole
                    )
                }

            withContext(
                Dispatchers.IO
            ) {

                postJson(
                    url = REGISTER_URL,
                    requestBody = requestBody
                )
            }

            val authResult =
                auth
                    .signInWithEmailAndPassword(
                        normalizedEmail,
                        password
                    )
                    .await()

            val firebaseUser =
                authResult.user
                    ?: throw Exception(
                        "Account was created, but automatic sign-in failed."
                    )

            Result.success(
                firebaseUser
            )

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // RESET PASSWORD THROUGH RENDER
    // =========================================================

    suspend fun resetPasswordViaBackend(
        email: String,
        newPassword: String,
        verificationToken: String
    ): Result<Unit> =
        withContext(
            Dispatchers.IO
        ) {

            try {

                val normalizedEmail =
                    email
                        .trim()
                        .lowercase(
                            Locale.ROOT
                        )

                require(
                    normalizedEmail.isNotBlank()
                ) {
                    "Email address is required."
                }

                require(
                    newPassword.length >= 6
                ) {
                    "Password must contain at least 6 characters."
                }

                require(
                    verificationToken.isNotBlank()
                ) {
                    "Verification token is required."
                }

                val requestBody =
                    JSONObject().apply {

                        put(
                            "email",
                            normalizedEmail
                        )

                        put(
                            "newPassword",
                            newPassword
                        )

                        put(
                            "verificationToken",
                            verificationToken.trim()
                        )
                    }

                postJson(
                    url = RESET_PASSWORD_URL,
                    requestBody = requestBody
                )

                Result.success(Unit)

            } catch (exception: Exception) {

                Result.failure(
                    exception
                )
            }
        }

    // =========================================================
    // CHANGE PASSWORD - LOGGED-IN USER
    // =========================================================

    suspend fun updatePassword(
        newPassword: String
    ): Result<Unit> {

        return try {

            require(
                newPassword.length >= 6
            ) {
                "Password must contain at least 6 characters."
            }

            val user =
                auth.currentUser
                    ?: throw Exception(
                        "No active session found."
                    )

            user
                .updatePassword(
                    newPassword
                )
                .await()

            Result.success(Unit)

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // GET USER DATA
    // =========================================================

    suspend fun getUserData(
        uid: String
    ): Result<User> {

        return try {

            require(
                uid.isNotBlank()
            ) {
                "User ID is required."
            }

            Log.d(
                TAG,
                "Loading Firestore user profile. uid=$uid"
            )

            val document =
                withTimeoutOrNull(
                    FIRESTORE_PROFILE_TIMEOUT_MS
                ) {

                    firestore
                        .collection(
                            USERS_COLLECTION
                        )
                        .document(
                            uid
                        )
                        .get()
                        .await()
                }
                    ?: return Result.failure(
                        Exception(
                            "Unable to load your Finora profile. " +
                                    "Please check your internet connection and try again."
                        )
                    )

            if (!document.exists()) {

                return Result.failure(
                    Exception(
                        "User profile not found."
                    )
                )
            }

            val user =
                document
                    .toObject(
                        User::class.java
                    )
                    ?: return Result.failure(
                        Exception(
                            "User data not found."
                        )
                    )

            Log.d(
                TAG,
                "Firestore user profile loaded. uid=$uid role=${user.role}"
            )

            /*
             * IMPORTANT:
             *
             * Older accounts may not have nameLowercase yet.
             *
             * Previously this migration used update(...).await() BEFORE
             * returning the User object. On a slow/unavailable Firestore
             * write, login could appear to load forever even though the
             * user's role had already been read successfully.
             *
             * The migration is now best-effort only. A failed/slow
             * nameLowercase update must NEVER prevent login.
             */
            if (
                uid ==
                auth.currentUser?.uid &&
                user.nameLowercase.isBlank() &&
                user.name.isNotBlank()
            ) {

                val normalizedName =
                    user.name
                        .trim()
                        .replace(
                            "\\s+".toRegex(),
                            " "
                        )

                val lowercaseName =
                    normalizedName
                        .lowercase(
                            Locale.ROOT
                        )

                try {

                    val migrationCompleted =
                        withTimeoutOrNull(
                            PROFILE_MIGRATION_TIMEOUT_MS
                        ) {

                            firestore
                                .collection(
                                    USERS_COLLECTION
                                )
                                .document(
                                    uid
                                )
                                .update(
                                    mapOf(
                                        "name" to
                                                normalizedName,

                                        "nameLowercase" to
                                                lowercaseName
                                    )
                                )
                                .await()

                            true
                        }
                            ?: false

                    if (!migrationCompleted) {

                        Log.w(
                            TAG,
                            "Legacy nameLowercase migration timed out. " +
                                    "Login will continue. uid=$uid"
                        )

                    } else {

                        Log.d(
                            TAG,
                            "Legacy nameLowercase migration completed. uid=$uid"
                        )
                    }

                } catch (exception: Exception) {

                    Log.w(
                        TAG,
                        "Legacy nameLowercase migration failed. " +
                                "Login will continue. uid=$uid",
                        exception
                    )
                }

                return Result.success(
                    user.copy(
                        name =
                            normalizedName,

                        nameLowercase =
                            lowercaseName
                    )
                )
            }

            Result.success(
                user
            )

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to load Firestore user profile. uid=$uid",
                exception
            )

            Result.failure(
                exception
            )
        }
    }


    // =========================================================
    // LOGOUT
    // =========================================================

    /**
     * Safely logs out the current Finora account.
     *
     * Order:
     *
     * 1. Remember the authenticated UID.
     * 2. Remove this device's FCM token from that account, but only
     *    if Firestore still contains this exact device token.
     * 3. Invalidate this installation's FCM token.
     * 4. Clear locally cached Room data.
     * 5. Sign out from Firebase Auth.
     *
     * All cleanup is best-effort. Firebase sign-out still happens
     * even if one of the cleanup operations fails.
     */
    suspend fun logout(
        context: Context
    ) {

        val uid =
            auth.currentUser
                ?.uid
                ?.trim()
                ?.takeIf {
                    it.isNotBlank()
                }

        /*
         * SettingsActivity already protects pending expenses and
         * allowances before this method is called.
         *
         * Logout cleanup is intentionally time-limited. The FCM
         * device token is resolved once, then Firestore detachment
         * and local token deletion run in parallel. This avoids the
         * old sequential wait while still protecting account privacy.
         */

        val currentDeviceToken =
            try {

                withTimeoutOrNull(
                    LOGOUT_FCM_TOKEN_TIMEOUT_MS
                ) {

                    FirebaseMessaging
                        .getInstance()
                        .token
                        .await()
                        ?.trim()
                        ?.takeIf {
                            it.isNotBlank()
                        }
                }

            } catch (exception: Exception) {

                Log.w(
                    TAG,
                    "Unable to resolve FCM token during logout.",
                    exception
                )

                null
            }

        // --------------------------------------------------------
        // FCM CLEANUP - PARALLEL + STRICTLY TIME LIMITED
        // --------------------------------------------------------

        try {

            coroutineScope {

                val detachJob =
                    async {

                        if (
                            uid != null &&
                            currentDeviceToken != null
                        ) {

                            val detachCompleted =
                                withTimeoutOrNull(
                                    LOGOUT_FCM_DETACH_TIMEOUT_MS
                                ) {

                                    clearCurrentDeviceFcmToken(
                                        uid = uid,
                                        currentDeviceToken =
                                            currentDeviceToken
                                    )

                                    true
                                }
                                    ?: false

                            if (!detachCompleted) {

                                Log.w(
                                    TAG,
                                    "FCM account detach timed out. Continuing logout."
                                )
                            }
                        }
                    }

                val deleteTokenJob =
                    async {

                        val deleteCompleted =
                            withTimeoutOrNull(
                                LOGOUT_FCM_DELETE_TIMEOUT_MS
                            ) {

                                FirebaseMessaging
                                    .getInstance()
                                    .deleteToken()
                                    .await()

                                true
                            }
                                ?: false

                        if (deleteCompleted) {

                            Log.d(
                                TAG,
                                "Local FCM token deleted during logout."
                            )

                        } else {

                            Log.w(
                                TAG,
                                "FCM token deletion timed out. Continuing logout."
                            )
                        }
                    }

                detachJob.await()
                deleteTokenJob.await()
            }

        } catch (exception: Exception) {

            /*
             * FCM cleanup is best-effort only. It must never keep
             * the authenticated session open.
             */
            Log.w(
                TAG,
                "FCM cleanup failed during logout. Continuing logout.",
                exception
            )
        }

        // --------------------------------------------------------
        // CLEAR LOCAL ROOM DATA
        // --------------------------------------------------------

        try {

            withContext(
                Dispatchers.IO
            ) {

                AppDatabase
                    .getDatabase(
                        context.applicationContext
                    )
                    .clearAllTables()
            }

        } catch (exception: Exception) {

            Log.w(
                TAG,
                "Unable to clear Room database during logout.",
                exception
            )

        } finally {

            // ----------------------------------------------------
            // AUTH MUST ALWAYS BE CLEARED
            // ----------------------------------------------------

            auth.signOut()

            Log.d(
                TAG,
                "Firebase session signed out."
            )
        }
    }

    // =========================================================
    // CLEAR CURRENT DEVICE FCM TOKEN
    // =========================================================

    /**
     * Removes the outgoing account's FCM token only when the token
     * currently stored in Firestore still matches this device.
     *
     * The device token is resolved once by logout() so this helper
     * does not perform another Firebase Messaging request.
     */
    private suspend fun clearCurrentDeviceFcmToken(
        uid: String,
        currentDeviceToken: String
    ) {

        try {

            val userReference =
                firestore
                    .collection(
                        USERS_COLLECTION
                    )
                    .document(
                        uid
                    )

            val snapshot =
                userReference
                    .get()
                    .await()

            if (!snapshot.exists()) {
                return
            }

            val storedToken =
                snapshot
                    .getString(
                        FIELD_FCM_TOKEN
                    )
                    ?.trim()

            if (
                storedToken.isNullOrBlank() ||
                storedToken != currentDeviceToken
            ) {

                return
            }

            userReference
                .update(
                    mapOf(
                        FIELD_FCM_TOKEN to
                                FieldValue.delete(),

                        FIELD_FCM_TOKEN_UPDATED_AT to
                                FieldValue.delete()
                    )
                )
                .await()

            Log.d(
                TAG,
                "Current device FCM token removed from UID=$uid"
            )

        } catch (exception: Exception) {

            Log.w(
                TAG,
                "Unable to remove FCM token during logout.",
                exception
            )
        }
    }

    // =========================================================
    // UPDATE FCM TOKEN
    // =========================================================

    /**
     * Registers this device's FCM token under the CURRENT
     * authenticated Finora account.
     *
     * The supplied UID must always match FirebaseAuth.currentUser.
     */
    suspend fun updateFcmToken(
        uid: String,
        token: String
    ): Result<Unit> {

        return try {

            val normalizedUid =
                uid.trim()

            val normalizedToken =
                token.trim()

            require(
                normalizedUid.isNotBlank()
            ) {
                "User ID is required."
            }

            require(
                normalizedToken.isNotBlank()
            ) {
                "FCM token is required."
            }

            val currentUid =
                auth.currentUser
                    ?.uid
                    ?: throw IllegalStateException(
                        "No authenticated user is available."
                    )

            if (
                currentUid !=
                normalizedUid
            ) {

                throw SecurityException(
                    "FCM token cannot be registered for another account."
                )
            }

            firestore
                .collection(
                    USERS_COLLECTION
                )
                .document(
                    normalizedUid
                )
                .update(
                    mapOf(
                        FIELD_FCM_TOKEN to
                                normalizedToken,

                        FIELD_FCM_TOKEN_UPDATED_AT to
                                FieldValue.serverTimestamp()
                    )
                )
                .await()

            Log.d(
                TAG,
                "FCM token registered for authenticated UID=$normalizedUid"
            )

            Result.success(Unit)

        } catch (exception: Exception) {

            Log.e(
                TAG,
                "Failed to update FCM token.",
                exception
            )

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // UPDATE ALLOWANCE
    // =========================================================

    suspend fun updateUserAllowance(
        uid: String,
        allowance: Double,
        cycle: String,
        nextDate: Long
    ): Result<Unit> {

        return try {

            require(
                uid.isNotBlank()
            ) {
                "User ID is required."
            }

            val updates =
                mapOf(
                    "allowance" to
                            allowance,

                    "allowanceCycle" to
                            cycle,

                    "allowanceDate" to
                            Timestamp(
                                Date(
                                    nextDate
                                )
                            )
                )

            firestore
                .collection(
                    USERS_COLLECTION
                )
                .document(
                    uid
                )
                .update(
                    updates
                )
                .await()

            Result.success(Unit)

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // UPDATE PROFILE
    // =========================================================

    suspend fun updateProfile(
        uid: String,
        name: String,
        age: Int
    ): Result<Unit> {

        return try {

            require(
                uid.isNotBlank()
            ) {
                "User ID is required."
            }

            require(
                name.isNotBlank()
            ) {
                "Name is required."
            }

            require(
                age in 15..100
            ) {
                "Age must be between 15 and 100."
            }

            val normalizedName =
                name
                    .trim()
                    .replace(
                        "\\s+".toRegex(),
                        " "
                    )

            val updates =
                mapOf(
                    "name" to
                            normalizedName,

                    "nameLowercase" to
                            normalizedName
                                .lowercase(
                                    Locale.ROOT
                                ),

                    "age" to
                            age,

                    "updatedAt" to
                            FieldValue
                                .serverTimestamp()
                )

            firestore
                .collection(
                    USERS_COLLECTION
                )
                .document(
                    uid
                )
                .update(
                    updates
                )
                .await()

            Result.success(Unit)

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // DELETE ACCOUNT
    // =========================================================

    suspend fun deleteAccount(): Result<Unit> {

        return try {

            val user =
                auth.currentUser
                    ?: throw Exception(
                        "No active session found."
                    )

            val uid =
                user.uid

            try {

                firestore
                    .collection(
                        USERS_COLLECTION
                    )
                    .document(
                        uid
                    )
                    .delete()
                    .await()

            } catch (exception: Exception) {

                return Result.failure(
                    Exception(
                        "Unable to remove account data: " +
                                (
                                        exception.message
                                            ?: "Unknown error"
                                        )
                    )
                )
            }

            try {

                user
                    .delete()
                    .await()

            } catch (exception: Exception) {

                return Result.failure(
                    exception
                )
            }

            Result.success(Unit)

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // SEARCHABILITY
    // =========================================================

    suspend fun updateSearchability(
        uid: String,
        isSearchable: Boolean
    ): Result<Unit> {

        return try {

            require(
                uid.isNotBlank()
            ) {
                "User ID is required."
            }

            firestore
                .collection(
                    USERS_COLLECTION
                )
                .document(
                    uid
                )
                .update(
                    "isSearchable",
                    isSearchable
                )
                .await()

            Result.success(Unit)

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // FINORA EMAIL VERIFICATION STATUS
    // =========================================================

    suspend fun isFinoraEmailVerified(
        uid: String
    ): Result<Boolean> {

        return try {

            require(
                uid.isNotBlank()
            ) {
                "User ID is required."
            }

            val document =
                firestore
                    .collection(
                        USERS_COLLECTION
                    )
                    .document(
                        uid
                    )
                    .get()
                    .await()

            if (
                !document.exists()
            ) {

                throw Exception(
                    "User profile not found."
                )
            }

            val verified =
                document.getBoolean(
                    "emailVerified"
                ) ?: false

            Result.success(
                verified
            )

        } catch (exception: Exception) {

            Result.failure(
                exception
            )
        }
    }

    // =========================================================
    // HTTP POST HELPER
    // =========================================================

    private fun postJson(
        url: String,
        requestBody: JSONObject
    ): JSONObject {

        val connection =
            URL(
                url
            )
                .openConnection()
                    as HttpURLConnection

        try {

            connection.requestMethod =
                "POST"

            connection.connectTimeout =
                CONNECT_TIMEOUT

            connection.readTimeout =
                READ_TIMEOUT

            connection.doInput =
                true

            connection.doOutput =
                true

            connection.useCaches =
                false

            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=UTF-8"
            )

            connection.setRequestProperty(
                "Accept",
                "application/json"
            )

            connection.outputStream
                .use { output ->

                    output.write(
                        requestBody
                            .toString()
                            .toByteArray(
                                Charsets.UTF_8
                            )
                    )

                    output.flush()
                }

            val responseCode =
                connection.responseCode

            val responseText =
                if (
                    responseCode in
                    200..299
                ) {

                    connection
                        .inputStream
                        .bufferedReader()
                        .use {
                            it.readText()
                        }

                } else {

                    connection
                        .errorStream
                        ?.bufferedReader()
                        ?.use {
                            it.readText()
                        }
                        ?: ""
                }

            if (
                responseCode !in
                200..299
            ) {

                val readableError =
                    extractBackendError(
                        responseText
                    )

                throw Exception(
                    readableError.ifBlank {
                        "Finora server returned HTTP $responseCode."
                    }
                )
            }

            if (
                responseText.isBlank()
            ) {

                return JSONObject()
            }

            return try {

                JSONObject(
                    responseText
                )

            } catch (_: Exception) {

                JSONObject()
            }

        } finally {

            connection.disconnect()
        }
    }

    // =========================================================
    // BACKEND ERROR PARSING
    // =========================================================

    private fun extractBackendError(
        responseText: String
    ): String {

        if (
            responseText.isBlank()
        ) {

            return ""
        }

        return try {

            val json =
                JSONObject(
                    responseText
                )

            val detail =
                json.opt(
                    "detail"
                )

            when (detail) {

                is String ->
                    detail

                null ->
                    json.optString(
                        "message",
                        responseText
                    )

                else ->
                    detail.toString()
            }

        } catch (_: Exception) {

            responseText
        }
    }

    // =========================================================
    // OTP PURPOSE
    // =========================================================

    private fun normalizeOtpPurpose(
        purpose: String
    ): String {

        return when (
            purpose
                .trim()
                .lowercase(
                    Locale.ROOT
                )
        ) {

            OTP_PURPOSE_SIGNUP ->
                OTP_PURPOSE_SIGNUP

            OTP_PURPOSE_PASSWORD_RESET ->
                OTP_PURPOSE_PASSWORD_RESET

            else ->
                throw IllegalArgumentException(
                    "Invalid OTP purpose."
                )
        }
    }

    // =========================================================
    // ROLE
    // =========================================================

    private fun normalizeRole(
        role: String
    ): String {

        return when (
            role
                .trim()
                .lowercase(
                    Locale.ROOT
                )
        ) {

            "student" ->
                "Student"

            "provider" ->
                "Provider"

            else ->
                throw IllegalArgumentException(
                    "Role must be Student or Provider."
                )
        }
    }
}
