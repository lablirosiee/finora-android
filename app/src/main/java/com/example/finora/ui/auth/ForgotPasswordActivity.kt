package com.example.finora.ui.auth

import android.content.Intent
import android.os.Bundle
import android.util.Patterns
import android.view.View
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.databinding.ActivityForgotPasswordBinding

class ForgotPasswordActivity : AppCompatActivity() {

    private lateinit var binding: ActivityForgotPasswordBinding

    private val viewModel: AuthViewModel by viewModels()

    private var hasNavigatedToReset =
        false


    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(
            savedInstanceState
        )

        binding =
            ActivityForgotPasswordBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        setupListeners()

        setupObservers()
    }


    private fun setupListeners() {

        binding.btnResetPassword
            .setOnClickListener {

                val email =
                    binding.etEmail.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                binding.etEmail.error =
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

                    else -> {

                        hasNavigatedToReset =
                            false

                        viewModel.startPasswordReset(
                            email
                        )
                    }
                }
            }


        binding.tvBackToLogin
            .setOnClickListener {

                finish()
            }
    }


    private fun setupObservers() {

        viewModel.authState
            .observe(this) { state ->

                when (state) {

                    is AuthViewModel.AuthState.Loading -> {

                        setLoading(
                            true
                        )
                    }


                    is AuthViewModel.AuthState.OtpSent -> {

                        setLoading(
                            false
                        )

                        if (
                            hasNavigatedToReset
                        ) {

                            return@observe
                        }

                        hasNavigatedToReset =
                            true

                        Toast.makeText(
                            this,
                            "OTP sent to your email",
                            Toast.LENGTH_SHORT
                        ).show()

                        startActivity(
                            Intent(
                                this,
                                EmailVerificationActivity::class.java
                            )
                        )
                    }


                    is AuthViewModel.AuthState.Error -> {

                        setLoading(
                            false
                        )

                        val message =
                            state.message

                        /*
                         * Keep the error close to the field when it is
                         * specifically about the email/account.
                         */
                        val normalized =
                            message.lowercase()

                        if (
                            normalized.contains(
                                "email"
                            ) ||
                            normalized.contains(
                                "account"
                            ) ||
                            normalized.contains(
                                "user"
                            )
                        ) {

                            binding.etEmail.error =
                                message

                            binding.etEmail.requestFocus()

                        } else {

                            Toast.makeText(
                                this,
                                message,
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }


                    else -> {

                        setLoading(
                            false
                        )
                    }
                }
            }
    }


    private fun setLoading(
        loading: Boolean
    ) {

        binding.progressBar.visibility =
            if (loading) {
                View.VISIBLE
            } else {
                View.GONE
            }

        binding.btnResetPassword.isEnabled =
            !loading

        binding.etEmail.isEnabled =
            !loading
    }
}
