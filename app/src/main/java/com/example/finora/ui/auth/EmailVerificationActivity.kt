package com.example.finora.ui.auth

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.databinding.ActivityEmailVerificationBinding
import com.example.finora.ui.home.ProviderHomeActivity
import com.example.finora.ui.home.StudentHomeActivity

class EmailVerificationActivity : AppCompatActivity() {

    private lateinit var binding: ActivityEmailVerificationBinding

    private val viewModel: AuthViewModel by viewModels()

    /*
     * Prevent duplicate navigation if LiveData emits again.
     */
    private var hasNavigated = false

    /*
     * Helps us distinguish a normal resend success
     * from other OTP states.
     */
    private var isResendingOtp = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding =
            ActivityEmailVerificationBinding.inflate(
                layoutInflater
            )

        setContentView(binding.root)

        validateOtpSession()
        setupListeners()
        setupObservers()
        setupBackHandling()
    }

    // =========================================================
    // SESSION CHECK
    // =========================================================

    private fun validateOtpSession() {

        if (OtpSession.purpose.isBlank()) {

            Toast.makeText(
                this,
                "OTP session expired or missing. Please try again.",
                Toast.LENGTH_LONG
            ).show()

            finish()
        }
    }

    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        // -----------------------------------------------------
        // VERIFY OTP
        // -----------------------------------------------------

        binding.btnVerifyOtp.setOnClickListener {

            val enteredOtp =
                binding.etOtp
                    .text
                    .toString()
                    .trim()

            if (enteredOtp.isBlank()) {

                binding.etOtp.error =
                    "Enter OTP code"

                return@setOnClickListener
            }

            if (
                enteredOtp.length != 6 ||
                !enteredOtp.all { it.isDigit() }
            ) {

                binding.etOtp.error =
                    "Enter a valid 6-digit OTP"

                return@setOnClickListener
            }

            binding.etOtp.error = null

            viewModel.verifyOtp(
                enteredOtp
            )
        }

        // -----------------------------------------------------
        // RESEND OTP
        // -----------------------------------------------------

        binding.tvResend.setOnClickListener {

            if (
                binding.progressBar.visibility ==
                View.VISIBLE
            ) {
                return@setOnClickListener
            }

            isResendingOtp = true

            viewModel.resendOtp()
        }

        // -----------------------------------------------------
        // BACK TO LOGIN
        // -----------------------------------------------------

        binding.tvBackToLogin.setOnClickListener {

            clearSessionAndFinish()
        }
    }

    // =========================================================
    // OBSERVERS
    // =========================================================

    private fun setupObservers() {

        /*
         * We intentionally do NOT use otpVerificationState
         * for navigation anymore.
         *
         * authState gives us the actual result of the complete
         * flow:
         *
         * Signup:
         * OTP verified
         * -> /auth/register
         * -> Firebase login
         * -> AuthState.Success
         *
         * Password reset:
         * OTP verified
         * -> AuthState.OtpVerifiedForPasswordReset
         */
        viewModel.authState.observe(this) { state ->

            when (state) {

                is AuthViewModel.AuthState.Loading -> {

                    setLoading(true)
                }

                is AuthViewModel.AuthState.OtpSent -> {

                    setLoading(false)

                    if (isResendingOtp) {

                        isResendingOtp = false

                        Toast.makeText(
                            this,
                            "A new OTP was sent to your email.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }

                is AuthViewModel.AuthState.Success -> {

                    /*
                     * Signup flow is now completely finished:
                     *
                     * OTP verified
                     * -> Render registration
                     * -> Firebase account created
                     * -> Android signed in
                     */
                    setLoading(false)

                    if (!hasNavigated) {

                        Toast.makeText(
                            this,
                            "Email verified successfully!",
                            Toast.LENGTH_SHORT
                        ).show()

                        /*
                         * AuthViewModel already calls
                         * fetchUserRole() after successful
                         * registration.
                         *
                         * userRole observer below will perform
                         * the final navigation.
                         */
                    }
                }

                is AuthViewModel.AuthState
                .OtpVerifiedForPasswordReset -> {

                    setLoading(false)

                    if (!hasNavigated) {

                        hasNavigated = true

                        Toast.makeText(
                            this,
                            "OTP verified successfully.",
                            Toast.LENGTH_SHORT
                        ).show()

                        /*
                         * IMPORTANT:
                         *
                         * Do NOT clear OtpSession here.
                         *
                         * ResetPasswordActivity still needs:
                         * - resetEmail
                         * - verificationToken
                         */
                        val intent =
                            Intent(
                                this,
                                ResetPasswordActivity::class.java
                            )

                        startActivity(intent)

                        finish()
                    }
                }

                is AuthViewModel.AuthState.Error -> {

                    setLoading(false)

                    isResendingOtp = false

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

        // -----------------------------------------------------
        // USER ROLE
        // -----------------------------------------------------

        viewModel.userRole.observe(this) { role ->

            if (
                role.isNullOrBlank() ||
                hasNavigated
            ) {
                return@observe
            }

            val destinationIntent =
                when (
                    role.trim().lowercase()
                ) {

                    "student" -> {

                        Intent(
                            this,
                            StudentHomeActivity::class.java
                        )
                    }

                    "provider" -> {

                        Intent(
                            this,
                            ProviderHomeActivity::class.java
                        )
                    }

                    else -> {

                        Toast.makeText(
                            this,
                            "Unknown user role: $role",
                            Toast.LENGTH_LONG
                        ).show()

                        null
                    }
                }

            if (destinationIntent != null) {

                hasNavigated = true

                destinationIntent.flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK

                startActivity(
                    destinationIntent
                )

                finish()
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

        binding.btnVerifyOtp.isEnabled =
            !loading

        binding.etOtp.isEnabled =
            !loading

        binding.tvResend.isEnabled =
            !loading

        binding.tvResend.alpha =
            if (loading) {
                0.5f
            } else {
                1.0f
            }
    }

    // =========================================================
    // BACK HANDLING
    // =========================================================

    private fun setupBackHandling() {

        onBackPressedDispatcher
            .addCallback(
                this,
                object : OnBackPressedCallback(true) {

                    override fun handleOnBackPressed() {

                        clearSessionAndFinish()
                    }
                }
            )
    }

    private fun clearSessionAndFinish() {

        /*
         * Clear any signup password, pending user data,
         * reset email, purpose, and verification token
         * if the user abandons verification.
         */
        OtpSession.clear()

        finish()
    }
}