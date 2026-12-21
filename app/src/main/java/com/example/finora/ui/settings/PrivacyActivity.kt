package com.example.finora.ui.settings

import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.finora.R
import com.example.finora.databinding.ActivityPrivacyBinding
import com.example.finora.ui.auth.AuthViewModel
import com.example.finora.ui.auth.LoginActivity
import com.example.finora.ui.legal.PrivacyPolicyActivity
import com.example.finora.ui.legal.TermsAndConditionsActivity
import com.google.firebase.auth.EmailAuthProvider
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore

class PrivacyActivity : AppCompatActivity() {

    private lateinit var binding: ActivityPrivacyBinding

    private val authViewModel: AuthViewModel by viewModels()

    private val auth =
        FirebaseAuth.getInstance()

    private val firestore =
        FirebaseFirestore.getInstance()

    private var isLoadingSearchability = false
    private var isUpdatingSearchability = false
    private var isNavigatingToLogin = false

    /*
     * Searchability is a Student-only privacy setting.
     * Provider accounts must not display or modify it.
     */
    private var isStudentAccount = false

    // =========================================================
    // ACTIVITY
    // =========================================================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        binding =
            ActivityPrivacyBinding.inflate(layoutInflater)

        setContentView(binding.root)

        setupToolbar()
        setupListeners()
        observeViewModel()

        loadPrivacySettingsByRole()
        loadFinoraEmailVerificationStatus()
    }

    // =========================================================
    // TOOLBAR
    // =========================================================

    private fun setupToolbar() {

        binding.toolbar.setNavigationOnClickListener {
            finish()
        }
    }

    // =========================================================
    // FINORA EMAIL VERIFICATION STATUS
    // =========================================================

    private fun loadFinoraEmailVerificationStatus() {

        val uid =
            auth.currentUser?.uid

        if (uid.isNullOrBlank()) {
            navigateToLogin()
            return
        }

        binding.tvVerificationStatus.text =
            getString(R.string.status_loading)

        authViewModel.checkFinoraEmailVerification(
            uid
        ) { verified ->

            if (isFinishing || isDestroyed) {
                return@checkFinoraEmailVerification
            }

            binding.tvVerificationStatus.text =
                if (verified) {

                    getString(
                        R.string.status_verified
                    )

                } else {

                    getString(
                        R.string.status_not_verified
                    )
                }
        }
    }

    // =========================================================
    // SEARCHABILITY
    // Student-only privacy setting
    // =========================================================

    private fun loadPrivacySettingsByRole() {

        val uid =
            auth.currentUser?.uid

        if (uid.isNullOrBlank()) {
            navigateToLogin()
            return
        }

        isLoadingSearchability =
            true

        binding.switchSearchable.isEnabled =
            false

        firestore
            .collection("users")
            .document(uid)
            .get()
            .addOnSuccessListener { document ->

                if (isFinishing || isDestroyed) {
                    return@addOnSuccessListener
                }

                val role =
                    document.getString("role")
                        ?.trim()
                        .orEmpty()

                isStudentAccount =
                    role.equals(
                        "Student",
                        ignoreCase = true
                    )

                if (!isStudentAccount) {

                    setSearchabilitySectionVisible(
                        false
                    )

                    isLoadingSearchability =
                        false

                    binding.switchSearchable.isEnabled =
                        false

                    return@addOnSuccessListener
                }

                setSearchabilitySectionVisible(
                    true
                )

                val isSearchable =
                    document.getBoolean(
                        "isSearchable"
                    ) ?: true

                binding.switchSearchable.isChecked =
                    isSearchable

                isLoadingSearchability =
                    false

                binding.switchSearchable.isEnabled =
                    true
            }
            .addOnFailureListener { exception ->

                if (isFinishing || isDestroyed) {
                    return@addOnFailureListener
                }

                isLoadingSearchability =
                    false

                isStudentAccount =
                    false

                binding.switchSearchable.isEnabled =
                    false

                Toast.makeText(
                    this,
                    exception.localizedMessage
                        ?: "Unable to load privacy settings.",
                    Toast.LENGTH_SHORT
                ).show()
            }
    }


    private fun setSearchabilitySectionVisible(
        visible: Boolean
    ) {

        val searchabilityRow =
            binding.switchSearchable.parent
                    as? View

        searchabilityRow?.visibility =
            if (visible) {
                View.VISIBLE
            } else {
                View.GONE
            }

        val parent =
            searchabilityRow?.parent
                    as? ViewGroup

        if (
            parent != null &&
            searchabilityRow != null
        ) {

            val rowIndex =
                parent.indexOfChild(
                    searchabilityRow
                )

            val dividerIndex =
                rowIndex + 1

            if (
                rowIndex >= 0 &&
                dividerIndex < parent.childCount
            ) {

                parent
                    .getChildAt(
                        dividerIndex
                    )
                    ?.visibility =
                    if (visible) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
            }
        }
    }


    private fun updateSearchability(
        isChecked: Boolean
    ) {

        if (!isStudentAccount) {
            return
        }

        if (
            isLoadingSearchability ||
            isUpdatingSearchability
        ) {
            return
        }

        val uid =
            auth.currentUser?.uid

        if (uid.isNullOrBlank()) {
            navigateToLogin()
            return
        }

        val previousValue =
            !isChecked

        isUpdatingSearchability =
            true

        binding.switchSearchable.isEnabled =
            false

        authViewModel.updateSearchability(
            uid = uid,
            isSearchable = isChecked
        ) { success ->

            if (isFinishing || isDestroyed) {
                return@updateSearchability
            }

            if (!success) {

                isLoadingSearchability =
                    true

                binding.switchSearchable.isChecked =
                    previousValue

                isLoadingSearchability =
                    false
            }

            isUpdatingSearchability =
                false

            binding.switchSearchable.isEnabled =
                isStudentAccount
        }
    }


    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        binding.switchSearchable
            .setOnCheckedChangeListener { _, isChecked ->

                updateSearchability(
                    isChecked
                )
            }

        binding.btnChangePassword
            .setOnClickListener {

                showChangePasswordDialog()
            }

        binding.btnPrivacyPolicy
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        PrivacyPolicyActivity::class.java
                    )
                )
            }

        binding.btnTermsConditions
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        TermsAndConditionsActivity::class.java
                    )
                )
            }

        binding.btnDeleteAccount
            .setOnClickListener {

                showDeleteAccountConfirmation()
            }
    }

    // =========================================================
    // AUTH STATE
    // =========================================================

    private fun observeViewModel() {

        authViewModel.authState
            .observe(this) { state ->

                when (state) {

                    is AuthViewModel.AuthState.Loading -> {

                        setSensitiveActionsEnabled(
                            false
                        )
                    }

                    is AuthViewModel.AuthState.PasswordUpdateSuccess -> {

                        setSensitiveActionsEnabled(
                            true
                        )

                        Toast.makeText(
                            this,
                            "Password updated successfully.",
                            Toast.LENGTH_SHORT
                        ).show()
                    }

                    is AuthViewModel.AuthState.AccountDeleted -> {

                        setSensitiveActionsEnabled(
                            true
                        )

                        Toast.makeText(
                            this,
                            "Account deleted successfully.",
                            Toast.LENGTH_SHORT
                        ).show()

                        navigateToLogin()
                    }

                    is AuthViewModel.AuthState.Error -> {

                        setSensitiveActionsEnabled(
                            true
                        )

                        Toast.makeText(
                            this,
                            state.message,
                            Toast.LENGTH_LONG
                        ).show()
                    }

                    else -> {

                        setSensitiveActionsEnabled(
                            true
                        )
                    }
                }
            }
    }

    private fun setSensitiveActionsEnabled(
        enabled: Boolean
    ) {

        binding.btnChangePassword.isEnabled =
            enabled

        binding.btnDeleteAccount.isEnabled =
            enabled
    }

    // =========================================================
    // CHANGE PASSWORD
    // =========================================================

    private fun showChangePasswordDialog() {

        val user =
            auth.currentUser

        if (user == null) {
            navigateToLogin()
            return
        }

        val email =
            user.email

        if (email.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Unable to verify your account email.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        // -----------------------------------------------------
        // Dialog Container
        // -----------------------------------------------------

        val container =
            LinearLayout(this).apply {

                orientation =
                    LinearLayout.VERTICAL

                val horizontalPadding =
                    (24 * resources.displayMetrics.density)
                        .toInt()

                val verticalPadding =
                    (8 * resources.displayMetrics.density)
                        .toInt()

                setPadding(
                    horizontalPadding,
                    verticalPadding,
                    horizontalPadding,
                    verticalPadding
                )
            }

        // -----------------------------------------------------
        // Current Password
        // -----------------------------------------------------

        val currentPasswordInput =
            EditText(this).apply {

                hint =
                    "Current Password"

                inputType =
                    InputType.TYPE_CLASS_TEXT or
                            InputType.TYPE_TEXT_VARIATION_PASSWORD

                isSingleLine =
                    true
            }

        // -----------------------------------------------------
        // New Password
        // -----------------------------------------------------

        val newPasswordInput =
            EditText(this).apply {

                hint =
                    "New Password"

                inputType =
                    InputType.TYPE_CLASS_TEXT or
                            InputType.TYPE_TEXT_VARIATION_PASSWORD

                isSingleLine =
                    true
            }

        // -----------------------------------------------------
        // Confirm New Password
        // -----------------------------------------------------

        val confirmPasswordInput =
            EditText(this).apply {

                hint =
                    "Confirm New Password"

                inputType =
                    InputType.TYPE_CLASS_TEXT or
                            InputType.TYPE_TEXT_VARIATION_PASSWORD

                isSingleLine =
                    true
            }

        container.addView(
            currentPasswordInput
        )

        container.addView(
            newPasswordInput
        )

        container.addView(
            confirmPasswordInput
        )

        // -----------------------------------------------------
        // Dialog
        // -----------------------------------------------------

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(
                    getString(
                        R.string.change_password
                    )
                )
                .setMessage(
                    "Enter your current password and choose a new password."
                )
                .setView(
                    container
                )
                .setPositiveButton(
                    getString(
                        R.string.update
                    ),
                    null
                )
                .setNegativeButton(
                    getString(
                        R.string.cancel
                    ),
                    null
                )
                .create()

        dialog.setOnShowListener {

            val positiveButton =
                dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
                )

            positiveButton.setOnClickListener {

                val currentPassword =
                    currentPasswordInput
                        .text
                        .toString()

                val newPassword =
                    newPasswordInput
                        .text
                        .toString()

                val confirmPassword =
                    confirmPasswordInput
                        .text
                        .toString()

                currentPasswordInput.error =
                    null

                newPasswordInput.error =
                    null

                confirmPasswordInput.error =
                    null

                // -------------------------------------------------
                // Validation
                // -------------------------------------------------

                if (currentPassword.isBlank()) {

                    currentPasswordInput.error =
                        "Current password is required."

                    currentPasswordInput.requestFocus()

                    return@setOnClickListener
                }

                if (newPassword.isBlank()) {

                    newPasswordInput.error =
                        "New password is required."

                    newPasswordInput.requestFocus()

                    return@setOnClickListener
                }

                if (newPassword.length < 6) {

                    newPasswordInput.error =
                        getString(
                            R.string.password_min_length_error
                        )

                    newPasswordInput.requestFocus()

                    return@setOnClickListener
                }

                if (confirmPassword.isBlank()) {

                    confirmPasswordInput.error =
                        "Please confirm your new password."

                    confirmPasswordInput.requestFocus()

                    return@setOnClickListener
                }

                if (newPassword != confirmPassword) {

                    confirmPasswordInput.error =
                        "Passwords do not match."

                    confirmPasswordInput.requestFocus()

                    return@setOnClickListener
                }

                if (currentPassword == newPassword) {

                    newPasswordInput.error =
                        "New password must be different from your current password."

                    newPasswordInput.requestFocus()

                    return@setOnClickListener
                }

                // -------------------------------------------------
                // Disable while verifying
                // -------------------------------------------------

                positiveButton.isEnabled =
                    false

                currentPasswordInput.isEnabled =
                    false

                newPasswordInput.isEnabled =
                    false

                confirmPasswordInput.isEnabled =
                    false

                // -------------------------------------------------
                // Reauthenticate Current Password
                // -------------------------------------------------

                val credential =
                    EmailAuthProvider
                        .getCredential(
                            email,
                            currentPassword
                        )

                user
                    .reauthenticate(
                        credential
                    )
                    .addOnSuccessListener {

                        if (isFinishing || isDestroyed) {
                            return@addOnSuccessListener
                        }

                        dialog.dismiss()

                        authViewModel
                            .updateNewPassword(
                                newPassword
                            )
                    }
                    .addOnFailureListener {

                        if (isFinishing || isDestroyed) {
                            return@addOnFailureListener
                        }

                        positiveButton.isEnabled =
                            true

                        currentPasswordInput.isEnabled =
                            true

                        newPasswordInput.isEnabled =
                            true

                        confirmPasswordInput.isEnabled =
                            true

                        currentPasswordInput.error =
                            "Unable to verify your current password. Please try again."

                        currentPasswordInput.requestFocus()
                    }
            }
        }

        dialog.show()
    }

    // =========================================================
    // DELETE ACCOUNT
    // =========================================================

    private fun showDeleteAccountConfirmation() {

        AlertDialog.Builder(this)
            .setTitle(
                getString(
                    R.string.delete_account_title
                )
            )
            .setMessage(
                getString(
                    R.string.delete_account_message
                )
            )
            .setPositiveButton(
                getString(
                    R.string.confirm
                )
            ) { _, _ ->

                performSensitiveAction {

                    authViewModel
                        .deleteAccount()
                }
            }
            .setNegativeButton(
                getString(
                    R.string.cancel
                ),
                null
            )
            .setIcon(
                android.R.drawable.ic_dialog_alert
            )
            .show()
    }

    // =========================================================
    // REAUTHENTICATION
    // Used by sensitive actions such as account deletion.
    // =========================================================

    private fun performSensitiveAction(
        action: () -> Unit
    ) {

        val user =
            auth.currentUser

        if (user == null) {
            navigateToLogin()
            return
        }

        val email =
            user.email

        if (email.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Unable to verify your account email.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val reAuthInput =
            EditText(this).apply {

                hint =
                    getString(
                        R.string.current_password
                    )

                inputType =
                    InputType.TYPE_CLASS_TEXT or
                            InputType.TYPE_TEXT_VARIATION_PASSWORD

                isSingleLine =
                    true
            }

        val dialog =
            AlertDialog.Builder(this)
                .setTitle(
                    getString(
                        R.string.re_authenticate_title
                    )
                )
                .setMessage(
                    getString(
                        R.string.re_authenticate_message
                    )
                )
                .setView(
                    reAuthInput
                )
                .setPositiveButton(
                    getString(
                        R.string.proceed
                    ),
                    null
                )
                .setNegativeButton(
                    getString(
                        R.string.cancel
                    ),
                    null
                )
                .create()

        dialog.setOnShowListener {

            val positiveButton =
                dialog.getButton(
                    AlertDialog.BUTTON_POSITIVE
                )

            positiveButton.setOnClickListener {

                val password =
                    reAuthInput
                        .text
                        .toString()

                if (password.isBlank()) {

                    reAuthInput.error =
                        "Current password is required."

                    return@setOnClickListener
                }

                positiveButton.isEnabled =
                    false

                val credential =
                    EmailAuthProvider
                        .getCredential(
                            email,
                            password
                        )

                user
                    .reauthenticate(
                        credential
                    )
                    .addOnSuccessListener {

                        if (isFinishing || isDestroyed) {
                            return@addOnSuccessListener
                        }

                        dialog.dismiss()

                        action()
                    }
                    .addOnFailureListener {

                        if (isFinishing || isDestroyed) {
                            return@addOnFailureListener
                        }

                        positiveButton.isEnabled =
                            true

                        reAuthInput.error =
                            "Unable to verify your current password. Please try again."
                    }
            }
        }

        dialog.show()
    }

    // =========================================================
    // NAVIGATION
    // =========================================================

    private fun navigateToLogin() {

        if (isNavigatingToLogin) {
            return
        }

        isNavigatingToLogin =
            true

        val intent =
            Intent(
                this,
                LoginActivity::class.java
            ).apply {

                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK
            }

        startActivity(intent)

        finish()
    }
}
