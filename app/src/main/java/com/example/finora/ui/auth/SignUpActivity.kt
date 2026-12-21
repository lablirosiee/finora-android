package com.example.finora.ui.auth

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.text.style.ForegroundColorSpan
import android.text.style.UnderlineSpan
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.example.finora.R
import com.example.finora.data.model.User
import com.example.finora.databinding.ActivitySignUpBinding
import com.example.finora.ui.legal.TermsAndConditionsActivity

class SignUpActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySignUpBinding

    private val viewModel: AuthViewModel by viewModels()

    private var termsAccepted: Boolean = false


    // =========================================================
    // TERMS RESULT
    // =========================================================

    private val termsLauncher =
        registerForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { result ->

            if (
                result.resultCode ==
                Activity.RESULT_OK
            ) {

                val accepted =
                    result.data
                        ?.getBooleanExtra(
                            TermsAndConditionsActivity.EXTRA_TERMS_ACCEPTED,
                            false
                        )
                        ?: false

                if (accepted) {

                    termsAccepted =
                        true

                    binding.cbTerms.isChecked =
                        true

                    binding.btnSignUp.isEnabled =
                        true

                    Toast.makeText(
                        this,
                        "Terms and Conditions accepted.",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
        }


    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        binding =
            ActivitySignUpBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        termsAccepted =
            savedInstanceState
                ?.getBoolean(
                    KEY_TERMS_ACCEPTED,
                    false
                )
                ?: false

        setupRoleDropdown()

        setupListeners()

        setupObservers()

        setupTermsSpannable()

        applyTermsAcceptedState()
    }


    // =========================================================
    // STATE
    // =========================================================

    override fun onSaveInstanceState(
        outState: Bundle
    ) {

        outState.putBoolean(
            KEY_TERMS_ACCEPTED,
            termsAccepted
        )

        super.onSaveInstanceState(
            outState
        )
    }


    private fun applyTermsAcceptedState() {

        /*
         * The checkbox is tappable so users receive guidance if they
         * try to accept the Terms without opening them first.
         *
         * It does NOT grant acceptance by itself. The checked state
         * becomes true only after the user reads the Terms page and
         * taps "Accept & Continue".
         */
        binding.cbTerms.isEnabled =
            true

        binding.cbTerms.isClickable =
            true

        binding.cbTerms.isFocusable =
            true

        binding.cbTerms.isChecked =
            termsAccepted

        binding.btnSignUp.isEnabled =
            true
    }


    // =========================================================
    // TERMS & CONDITIONS LINK
    // =========================================================

    private fun setupTermsSpannable() {

        val fullText =
            getString(
                R.string.i_agree_to_the_terms_amp_conditions_and_privacy_policy
            )

        val spannableString =
            SpannableString(
                fullText
            )

        val termsLabel =
            "Terms & Conditions"

        val termsStart =
            fullText.indexOf(
                termsLabel
            )

        if (termsStart >= 0) {

            val termsEnd =
                termsStart +
                        termsLabel.length

            val clickableSpan =
                object : ClickableSpan() {

                    override fun onClick(
                        widget: View
                    ) {

                        openTermsForAcceptance()
                    }
                }

            spannableString.setSpan(
                clickableSpan,
                termsStart,
                termsEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )

            spannableString.setSpan(
                ForegroundColorSpan(
                    ContextCompat.getColor(
                        this,
                        R.color.finora_primary
                    )
                ),
                termsStart,
                termsEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )

            spannableString.setSpan(
                UnderlineSpan(),
                termsStart,
                termsEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
        }

        binding.tvTerms.text =
            spannableString

        binding.tvTerms.movementMethod =
            LinkMovementMethod.getInstance()

        binding.tvTerms.highlightColor =
            android.graphics.Color.TRANSPARENT
    }


    private fun openTermsForAcceptance() {

        val intent =
            Intent(
                this,
                TermsAndConditionsActivity::class.java
            ).apply {

                putExtra(
                    TermsAndConditionsActivity.EXTRA_ACCEPT_MODE,
                    true
                )
            }

        termsLauncher.launch(
            intent
        )
    }


    // =========================================================
    // READ TERMS FIRST DIALOG
    // =========================================================

    private fun showReadTermsFirstDialog() {

        AlertDialog
            .Builder(this)
            .setTitle(
                "Please Review the Terms"
            )
            .setMessage(
                "Kindly read and review the Terms & Conditions before creating your Finora account. " +
                        "After reading, tap \"Accept & Continue\" to confirm your agreement."
            )
            .setPositiveButton(
                "Read Terms"
            ) { _, _ ->

                openTermsForAcceptance()
            }
            .setNegativeButton(
                "Not Now",
                null
            )
            .show()
    }


    // =========================================================
    // TERMS REQUIRED DIALOG
    // =========================================================

    private fun showTermsRequiredDialog() {

        AlertDialog
            .Builder(this)
            .setTitle(
                "Terms and Conditions Required"
            )
            .setMessage(
                "Kindly read and review the Terms & Conditions before creating your Finora account. After reading, tap \"Accept & Continue\" to proceed with registration."
            )
            .setPositiveButton(
                "Review Terms"
            ) { _, _ ->

                openTermsForAcceptance()
            }
            .setNegativeButton(
                "Not Now",
                null
            )
            .show()
    }


    // =========================================================
    // ROLE
    // =========================================================

    private fun setupRoleDropdown() {

        val roles =
            listOf(
                "Student",
                "Provider"
            )

        val roleAdapter =
            ArrayAdapter(
                this,
                android.R.layout.simple_dropdown_item_1line,
                roles
            )

        binding.actvRole.setAdapter(
            roleAdapter
        )

        binding.actvRole.setOnClickListener {

            binding.actvRole.showDropDown()
        }

        binding.actvRole.setOnFocusChangeListener {
                _, hasFocus ->

            if (hasFocus) {

                binding.actvRole.showDropDown()
            }
        }
    }


    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        /*
         * Do not let the checkbox itself grant acceptance.
         * The checkbox changes only after the user taps
         * Accept & Continue on the Terms screen.
         */
        binding.cbTerms
            .setOnClickListener {

                /*
                 * The checkbox itself must never approve the Terms.
                 * Restore the true accepted state immediately.
                 */
                binding.cbTerms.isChecked =
                    termsAccepted

                if (!termsAccepted) {

                    showReadTermsFirstDialog()
                }
            }


        binding.tvToLogin
            .setOnClickListener {

                android.util.Log.d(
                    "AUTH_DEBUG",
                    "Login link clicked"
                )

                val intent =
                    Intent(
                        this,
                        LoginActivity::class.java
                    )

                startActivity(
                    intent
                )
            }


        binding.btnSignUp
            .setOnClickListener {

                if (!termsAccepted) {

                    showTermsRequiredDialog()

                    return@setOnClickListener
                }

                val name =
                    binding.etName.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                val ageStr =
                    binding.etAge.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                val role =
                    binding.actvRole.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                val email =
                    binding.etEmail.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                val password =
                    binding.etPassword.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()

                val confirmPassword =
                    binding.etConfirmPassword.text
                        ?.toString()
                        ?.trim()
                        .orEmpty()


                if (
                    validateInputs(
                        name,
                        ageStr,
                        role,
                        email,
                        password,
                        confirmPassword
                    )
                ) {

                    val age =
                        ageStr.toIntOrNull()

                    if (age == null) {

                        Toast.makeText(
                            this,
                            "Please enter a valid age.",
                            Toast.LENGTH_SHORT
                        ).show()

                        return@setOnClickListener
                    }

                    val user =
                        User(
                            name = name,
                            age = age,
                            role = role,
                            email = email
                        )

                    viewModel.signUp(
                        user,
                        password
                    )
                }
            }
    }


    // =========================================================
    // AGE REQUIREMENT DIALOG
    // =========================================================

    private fun showAgeRequirementDialog(
        title: String,
        message: String
    ) {

        AlertDialog
            .Builder(this)
            .setTitle(
                title
            )
            .setMessage(
                message
            )
            .setPositiveButton(
                "OK",
                null
            )
            .show()
    }


    // =========================================================
    // VALIDATION
    // =========================================================

    private fun validateInputs(
        name: String,
        age: String,
        role: String,
        email: String,
        pass: String,
        confirm: String
    ): Boolean {

        if (
            name.isEmpty() ||
            age.isEmpty() ||
            role.isEmpty() ||
            email.isEmpty() ||
            pass.isEmpty() ||
            confirm.isEmpty()
        ) {

            Toast.makeText(
                this,
                "Please fill all fields",
                Toast.LENGTH_SHORT
            ).show()

            return false
        }


        if (
            !android.util.Patterns
                .EMAIL_ADDRESS
                .matcher(email)
                .matches()
        ) {

            Toast.makeText(
                this,
                "Please enter a valid email address.",
                Toast.LENGTH_SHORT
            ).show()

            return false
        }


        val parsedAge =
            age.toIntOrNull()

        if (parsedAge == null) {

            Toast.makeText(
                this,
                "Please enter a valid age.",
                Toast.LENGTH_SHORT
            ).show()

            return false
        }


        if (
            parsedAge <= 0 ||
            parsedAge > 120
        ) {

            Toast.makeText(
                this,
                "Please enter a realistic age between 1 and 120.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }


        /*
         * Age eligibility:
         *
         * Student accounts are restricted to users aged 15 and above.
         * Provider accounts represent a parent/guardian or other adult
         * financial provider, so they are restricted to users aged 18+.
         */
        if (
            role.equals(
                "Student",
                ignoreCase = true
            ) &&
            parsedAge < 15
        ) {

            showAgeRequirementDialog(
                title =
                    "Student Age Requirement",
                message =
                    "Student accounts are available only to users aged 15 years or older."
            )

            return false
        }


        if (
            role.equals(
                "Provider",
                ignoreCase = true
            ) &&
            parsedAge < 18
        ) {

            showAgeRequirementDialog(
                title =
                    "Provider Age Requirement",
                message =
                    "Provider accounts are intended for adult parents or guardians and require an age of 18 years or older."
            )

            return false
        }


        if (
            pass != confirm
        ) {

            Toast.makeText(
                this,
                "Passwords do not match",
                Toast.LENGTH_SHORT
            ).show()

            return false
        }


        /*
         * Strong password policy for a finance-related application.
         *
         * Required:
         * - at least 8 characters
         * - at least one uppercase letter
         * - at least one lowercase letter
         * - at least one number
         * - at least one special character
         */
        if (pass.length < 8) {

            Toast.makeText(
                this,
                "Password must contain at least 8 characters.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }

        if (!pass.any { it.isUpperCase() }) {

            Toast.makeText(
                this,
                "Password must include at least one uppercase letter.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }

        if (!pass.any { it.isLowerCase() }) {

            Toast.makeText(
                this,
                "Password must include at least one lowercase letter.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }

        if (!pass.any { it.isDigit() }) {

            Toast.makeText(
                this,
                "Password must include at least one number.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }

        if (!pass.any { !it.isLetterOrDigit() }) {

            Toast.makeText(
                this,
                "Password must include at least one special character.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }


        if (!termsAccepted) {

            showTermsRequiredDialog()

            return false
        }

        return true
    }


    // =========================================================
    // OBSERVERS
    // =========================================================

    private fun setupObservers() {

        viewModel.authState
            .observe(this) { state ->

                when (state) {

                    is AuthViewModel.AuthState.Loading -> {

                        binding.progressBar.visibility =
                            View.VISIBLE

                        binding.btnSignUp.isEnabled =
                            false
                    }


                    is AuthViewModel.AuthState.OtpSent -> {

                        binding.progressBar.visibility =
                            View.GONE

                        Toast.makeText(
                            this,
                            "OTP code sent to your email",
                            Toast.LENGTH_LONG
                        ).show()

                        startActivity(
                            Intent(
                                this,
                                EmailVerificationActivity::class.java
                            )
                        )

                        finish()
                    }


                    is AuthViewModel.AuthState.Success -> {

                        binding.progressBar.visibility =
                            View.GONE

                        Toast.makeText(
                            this,
                            "Account created successfully!",
                            Toast.LENGTH_LONG
                        ).show()
                    }


                    is AuthViewModel.AuthState.Error -> {

                        binding.progressBar.visibility =
                            View.GONE

                        binding.btnSignUp.isEnabled =
                            true

                        Toast.makeText(
                            this,
                            state.message,
                            Toast.LENGTH_LONG
                        ).show()
                    }


                    else -> {

                        binding.progressBar.visibility =
                            View.GONE

                        binding.btnSignUp.isEnabled =
                            true
                    }
                }
            }
    }


    companion object {

        private const val KEY_TERMS_ACCEPTED =
            "key_terms_accepted"
    }
}
