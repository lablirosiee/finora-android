package com.example.finora.ui.auth

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.data.repository.AuthRepository
import com.example.finora.databinding.ActivitySetNewPasswordBinding

class ResetPasswordActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySetNewPasswordBinding

    private val viewModel: AuthViewModel by viewModels()

    private var hasNavigated = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding =
            ActivitySetNewPasswordBinding.inflate(layoutInflater)

        setContentView(binding.root)

        validateResetSession()
        setupListeners()
        setupObservers()
        setupBackHandling()
    }

    // =========================================================
    // SESSION VALIDATION
    // =========================================================

    private fun validateResetSession() {

        if (
            OtpSession.resetEmail.isBlank() ||
            OtpSession.verificationToken.isBlank() ||
            OtpSession.purpose !=
            AuthRepository.OTP_PURPOSE_PASSWORD_RESET
        ) {

            Toast.makeText(
                this,
                "Password reset session is missing or expired. Please try again.",
                Toast.LENGTH_LONG
            ).show()

            navigateToForgotPassword()
        }
    }

    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        binding.btnUpdatePassword
            .setOnClickListener {

                val newPassword =
                    binding.etNewPassword.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                val confirmPassword =
                    binding.etConfirmPassword.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                binding.etNewPassword.error =
                    null

                binding.etConfirmPassword.error =
                    null

                if (newPassword.isBlank()) {

                    binding.etNewPassword.error =
                        "Enter your new password"

                    binding.etNewPassword.requestFocus()

                    return@setOnClickListener
                }

                /*
                 * Finora password policy:
                 * - at least 8 characters
                 * - at least one uppercase letter
                 * - at least one lowercase letter
                 * - at least one number
                 * - at least one special character
                 */
                val passwordError =
                    validateStrongPassword(
                        newPassword
                    )

                if (passwordError != null) {

                    binding.etNewPassword.error =
                        passwordError

                    binding.etNewPassword.requestFocus()

                    return@setOnClickListener
                }

                if (confirmPassword.isBlank()) {

                    binding.etConfirmPassword.error =
                        "Confirm your new password"

                    binding.etConfirmPassword.requestFocus()

                    return@setOnClickListener
                }

                if (newPassword != confirmPassword) {

                    binding.etConfirmPassword.error =
                        "Passwords do not match"

                    binding.etConfirmPassword.requestFocus()

                    return@setOnClickListener
                }

                viewModel.completePasswordReset(
                    newPassword
                )
            }
    }

    // =========================================================
    // PASSWORD VALIDATION
    // =========================================================

    private fun validateStrongPassword(
        password: String
    ): String? {

        if (password.length < 8) {
            return "Password must contain at least 8 characters"
        }

        if (!password.any { it.isUpperCase() }) {
            return "Password must include at least one uppercase letter"
        }

        if (!password.any { it.isLowerCase() }) {
            return "Password must include at least one lowercase letter"
        }

        if (!password.any { it.isDigit() }) {
            return "Password must include at least one number"
        }

        if (!password.any { !it.isLetterOrDigit() }) {
            return "Password must include at least one special character"
        }

        return null
    }

    // =========================================================
    // OBSERVERS
    // =========================================================

    private fun setupObservers() {

        viewModel.authState.observe(this) { state ->

            when (state) {

                is AuthViewModel.AuthState.Loading -> {

                    setLoading(true)
                }

                is AuthViewModel.AuthState.PasswordResetSuccess -> {

                    setLoading(false)

                    if (hasNavigated) {
                        return@observe
                    }

                    hasNavigated =
                        true

                    Toast.makeText(
                        this,
                        "Password updated successfully. You can now log in using your new password.",
                        Toast.LENGTH_LONG
                    ).show()

                    /*
                     * AuthViewModel clears OtpSession
                     * after a successful password reset.
                     */
                    navigateToLogin()
                }

                is AuthViewModel.AuthState.Error -> {

                    setLoading(false)

                    Toast.makeText(
                        this,
                        state.message,
                        Toast.LENGTH_LONG
                    ).show()
                }

                else -> {

                    setLoading(false)
                }
            }
        }
    }

    // =========================================================
    // LOADING STATE
    // =========================================================

    private fun setLoading(
        loading: Boolean
    ) {

        binding.progressBar.visibility =
            if (loading) {
                View.VISIBLE
            } else {
                View.GONE
            }

        binding.btnUpdatePassword.isEnabled =
            !loading

        binding.etNewPassword.isEnabled =
            !loading

        binding.etConfirmPassword.isEnabled =
            !loading
    }

    // =========================================================
    // BACK HANDLING
    // =========================================================

    private fun setupBackHandling() {

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {

                override fun handleOnBackPressed() {

                    /*
                     * User abandoned the reset process,
                     * so clear the temporary OTP session.
                     */
                    OtpSession.clear()

                    finish()
                }
            }
        )
    }

    // =========================================================
    // NAVIGATION
    // =========================================================

    private fun navigateToLogin() {

        val intent =
            Intent(
                this,
                LoginActivity::class.java
            ).apply {

                /*
                 * Clear Forgot Password, OTP verification,
                 * and Reset Password screens from the stack.
                 */
                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
            }

        startActivity(intent)

        finish()
    }

    private fun navigateToForgotPassword() {

        OtpSession.clear()

        val intent =
            Intent(
                this,
                ForgotPasswordActivity::class.java
            ).apply {

                flags =
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_NEW_TASK
            }

        startActivity(intent)

        finish()
    }
}
