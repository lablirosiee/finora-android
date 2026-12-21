package com.example.finora.ui.auth

import com.example.finora.data.model.User

object OtpSession {

    var pendingUser: User? = null

    /*
     * Temporarily kept in memory only while completing signup.
     * Clear this immediately after success, failure, or cancellation.
     */
    var pendingPassword: String = ""

    /*
     * Used by Forgot Password flow.
     */
    var resetEmail: String = ""

    /*
     * Current OTP purpose:
     * - signup
     * - password_reset
     */
    var purpose: String = ""

    /*
     * Short-lived token returned by Render after
     * successful POST /otp/verify.
     *
     * This is then used for:
     * - POST /auth/register
     * - POST /auth/reset-password
     */
    var verificationToken: String = ""

    fun clear() {
        pendingUser = null
        pendingPassword = ""
        resetEmail = ""
        purpose = ""
        verificationToken = ""
    }
}