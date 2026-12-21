package com.example.finora.ui.auth

import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.util.Patterns
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.databinding.ActivityLoginBinding
import com.example.finora.ui.home.ProviderHomeActivity
import com.example.finora.ui.home.StudentHomeActivity
import com.google.firebase.auth.FirebaseAuth

class LoginActivity : AppCompatActivity() {

    private lateinit var binding: ActivityLoginBinding

    private val viewModel: AuthViewModel by viewModels()


    private var navigationHandled = false


    // ============================================================
    // ON CREATE
    // ============================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding = ActivityLoginBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setupObservers()
        setupListeners()
    }


    // ============================================================
    // LISTENERS
    // ============================================================

    private fun setupListeners() {

        binding.btnLogin.setOnClickListener {

            val email =
                binding.etEmail
                    .text
                    .toString()
                    .trim()

            val password =
                binding.etPassword
                    .text
                    .toString()

            binding.etEmail.error =
                null

            binding.etPassword.error =
                null

            when {

                email.isBlank() -> {

                    binding.etEmail.error =
                        "Email address is required"

                    binding.etEmail.requestFocus()
                }

                !Patterns.EMAIL_ADDRESS
                    .matcher(email)
                    .matches() -> {

                    binding.etEmail.error =
                        "Please enter a valid email address"

                    binding.etEmail.requestFocus()
                }

                password.isBlank() -> {

                    binding.etPassword.error =
                        "Password is required"

                    binding.etPassword.requestFocus()
                }

                else -> {

                    navigationHandled =
                        false

                    viewModel.login(
                        email,
                        password
                    )
                }
            }
        }


        binding.tvSignUp.setOnClickListener {

            startActivity(
                Intent(
                    this,
                    SignUpActivity::class.java
                )
            )
        }


        binding.tvForgotPassword.setOnClickListener {

            startActivity(
                Intent(
                    this,
                    ForgotPasswordActivity::class.java
                )
            )
        }
    }


    // ============================================================
    // OBSERVERS
    // ============================================================

    private fun setupObservers() {

        viewModel.authState.observe(this) { state ->

            when (state) {

                is AuthViewModel.AuthState.Loading -> {

                    binding.progressBar.visibility =
                        View.VISIBLE

                    binding.btnLogin.isEnabled =
                        false
                }


                is AuthViewModel.AuthState.Success -> {

                    binding.progressBar.visibility =
                        View.GONE

                    binding.btnLogin.isEnabled =
                        true

                    /*
                     * Navigation is handled by the userRole observer.
                     */
                }


                is AuthViewModel.AuthState.Error -> {

                    binding.progressBar.visibility =
                        View.GONE

                    binding.btnLogin.isEnabled =
                        true

                    Toast.makeText(
                        this,
                        state.message,
                        Toast.LENGTH_LONG
                    ).show()
                }


                else -> Unit
            }
        }


        viewModel.userRole.observe(this) { role ->

            if (
                role.isNullOrBlank() ||
                navigationHandled
            ) {
                return@observe
            }

            /*
             * Login completion must depend only on:
             * 1. successful Firebase Authentication, and
             * 2. a valid Student / Provider role.
             *
             * FCM token retrieval is intentionally NOT a navigation
             * requirement because devices with unavailable, missing,
             * or slow Google Play services may never return a token.
             *
             * AuthViewModel already performs best-effort FCM token
             * refresh in the background after successful login.
             */
            val currentUser =
                FirebaseAuth
                    .getInstance()
                    .currentUser

            if (currentUser == null) {

                navigationHandled =
                    false

                Log.e(
                    TAG_LOGIN,
                    "Login role resolved, but Firebase user is unavailable."
                )

                binding.progressBar.visibility =
                    View.GONE

                binding.btnLogin.isEnabled =
                    true

                Toast.makeText(
                    this,
                    "Unable to complete login. Please try again.",
                    Toast.LENGTH_LONG
                ).show()

                return@observe
            }

            navigationHandled =
                true

            Log.d(
                TAG_LOGIN,
                "Authentication and role resolved. Navigating without waiting for FCM."
            )

            /*
             * Do not wait for:
             * - FirebaseMessaging.getToken()
             * - Firestore FCM-token update
             * - Firebase ID-token debug requests
             *
             * Notifications remain best-effort and must never block
             * access to Finora.
             */
            navigateToHome(
                role
            )
        }
    }


    // ============================================================
    // NAVIGATION
    // ============================================================

    private fun navigateToHome(
        role: String
    ) {

        if (isFinishing || isDestroyed) {
            return
        }


        val intent =

            if (
                role.equals(
                    ROLE_STUDENT,
                    ignoreCase = true
                )
            ) {

                Intent(
                    this,
                    StudentHomeActivity::class.java
                )

            } else {

                Intent(
                    this,
                    ProviderHomeActivity::class.java
                )
            }


        intent.flags =
            Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TASK


        startActivity(intent)

        finish()
    }


    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val TAG_LOGIN =
            "LOGIN_FLOW"

        private const val ROLE_STUDENT =
            "Student"
    }
}
