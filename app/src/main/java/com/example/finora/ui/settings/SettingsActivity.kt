package com.example.finora.ui.settings

import android.content.Intent
import android.os.Bundle
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.bumptech.glide.signature.ObjectKey
import com.example.finora.R
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.data.remote.FirebaseExpenseService
import com.example.finora.data.repository.AllowanceRepository
import com.example.finora.data.repository.AuthRepository
import com.example.finora.data.repository.ExpenseRepository
import com.example.finora.data.repository.NotificationRepository
import com.example.finora.databinding.ActivitySettingsBinding
import com.example.finora.ui.auth.AuthViewModel
import com.example.finora.ui.auth.LoginActivity
import com.example.finora.ui.monitoring.MyProvidersActivity
import com.example.finora.ui.monitoring.ProviderMonitoringActivity
import com.example.finora.utils.NavigationHelper
import com.example.finora.utils.NetworkUtils
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding

    private val authViewModel: AuthViewModel by viewModels()

    private val authRepository =
        AuthRepository()

    /*
     * Prevent repeated menu clear/inflate calls every time
     * onResume() refreshes the user's profile.
     */
    private var configuredNavigationRole: String? =
        null

    private var logoutRequested =
        false


    // =========================================================
    // ACTIVITY
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        binding =
            ActivitySettingsBinding.inflate(
                layoutInflater
            )

        setContentView(
            binding.root
        )

        setupListeners()

        setupAuthObserver()
    }


    override fun onResume() {

        super.onResume()

        NavigationHelper.refreshCurrentSelection(
            this,
            binding.bottomNavigation
        )

        setupUserData()
    }


    // =========================================================
    // USER DATA
    // =========================================================

    private fun setupUserData() {

        val currentUser =
            FirebaseAuth
                .getInstance()
                .currentUser

        currentUser?.let { firebaseUser ->

            binding.tvUserEmail.text =
                firebaseUser.email

            lifecycleScope.launch {

                val result =
                    authRepository
                        .getUserData(
                            firebaseUser.uid
                        )

                if (
                    isFinishing ||
                    isDestroyed
                ) {

                    return@launch
                }

                result.fold(

                    onSuccess = { user ->

                        binding.tvUserName.text =
                            user.name

                        updateUIByRole(
                            user.role
                        )

                        user.profileImageUrl
                            ?.takeIf {
                                it.isNotBlank()
                            }
                            ?.let { url ->

                                Glide.with(
                                    this@SettingsActivity
                                )
                                    .load(
                                        url
                                    )
                                    .signature(
                                        ObjectKey(
                                            System.currentTimeMillis()
                                                .toString()
                                        )
                                    )
                                    .placeholder(
                                        R.drawable.ic_person
                                    )
                                    .error(
                                        R.drawable.ic_person
                                    )
                                    .circleCrop()
                                    .into(
                                        binding.ivProfilePic
                                    )

                            }
                            ?: run {

                                binding.ivProfilePic
                                    .setImageResource(
                                        R.drawable.ic_person
                                    )
                            }
                    },

                    onFailure = {

                        binding.tvUserName.text =
                            getString(
                                R.string.user_default
                            )

                        binding.ivProfilePic
                            .setImageResource(
                                R.drawable.ic_person
                            )
                    }
                )
            }
        }
    }


    // =========================================================
    // ROLE UI + NAVIGATION
    // =========================================================

    private fun updateUIByRole(
        role: String
    ) {

        binding.btnMyProviders.visibility =
            View.VISIBLE

        binding.dividerPrivacy.visibility =
            View.VISIBLE

        binding.btnAllowanceHistory.visibility =
            View.VISIBLE

        binding.dividerTerms.visibility =
            View.VISIBLE


        val labelTv =
            binding.btnMyProviders
                .getChildAt(1) as? TextView


        val navigationRole =
            if (
                role.equals(
                    "Provider",
                    ignoreCase = true
                )
            ) {
                "Provider"
            } else {
                "Student"
            }


        if (
            navigationRole ==
            "Student"
        ) {

            labelTv?.text =
                "My Providers"

            binding.btnMyProviders
                .setOnClickListener {

                    startActivity(
                        Intent(
                            this,
                            MyProvidersActivity::class.java
                        )
                    )
                }

        } else {

            labelTv?.text =
                "My Students"

            binding.btnMyProviders
                .setOnClickListener {

                    startActivity(
                        Intent(
                            this,
                            ProviderMonitoringActivity::class.java
                        )
                    )
                }
        }


        /*
         * setupUserData() runs again in onResume().
         *
         * Do not rebuild the BottomNavigationView unless the role
         * actually changed.
         */
        if (
            configuredNavigationRole ==
            navigationRole
        ) {

            return
        }


        configuredNavigationRole =
            navigationRole


        if (
            navigationRole ==
            "Student"
        ) {

            NavigationHelper
                .setupStudentNavigation(
                    this,
                    binding.bottomNavigation
                )

        } else {

            NavigationHelper
                .setupProviderNavigation(
                    this,
                    binding.bottomNavigation
                )
        }
    }


    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }


        binding.btnLogout
            .setOnClickListener {

                if (logoutRequested) {
                    return@setOnClickListener
                }

                startSafeLogout()
            }


        binding.btnEditProfile
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        PersonalInformationActivity::class.java
                    )
                )
            }


        /*
         * btnMyProviders listener is assigned by updateUIByRole()
         * because its destination depends on the account role.
         */


        binding.btnAllowanceHistory
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        AllowanceCycleHistoryActivity::class.java
                    )
                )
            }


        binding.btnTerms
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        com.example.finora.ui.legal
                            .TermsAndConditionsActivity::class.java
                    )
                )
            }


        binding.btnNotifications
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        NotificationSettingsActivity::class.java
                    )
                )
            }


        binding.btnPrivacy
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        PrivacyActivity::class.java
                    )
                )
            }


        binding.btnHelp
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        HelpSupportActivity::class.java
                    )
                )
            }


        binding.btnAbout
            .setOnClickListener {

                startActivity(
                    Intent(
                        this,
                        AboutFinoraActivity::class.java
                    )
                )
            }
    }


    // =========================================================
    // SAFE LOGOUT
    // =========================================================

    /**
     * Logout is allowed only after pending offline expense changes
     * have been synchronized successfully.
     *
     * This prevents a locally saved expense from being lost when
     * the session/local cache is cleared during logout.
     */
    private fun startSafeLogout() {

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (currentUid.isNullOrBlank()) {

            Toast.makeText(
                this,
                "Session expired. Please sign in again.",
                Toast.LENGTH_LONG
            ).show()

            return
        }

        logoutRequested =
            true

        binding.btnLogout.isEnabled =
            false

        lifecycleScope.launch {

            try {

                val database =
                    AppDatabase.getDatabase(
                        applicationContext
                    )

                /*
                 * Read the two pending queues separately.
                 *
                 * This avoids running a full expense synchronization when
                 * only an allowance is pending, and avoids duplicate allowance
                 * uploads when expense synchronization already updates it.
                 */
                val pendingState =
                    withContext(
                        Dispatchers.IO
                    ) {

                        val pendingExpenses =
                            database
                                .expenseDao()
                                .getUnsyncedExpenses(
                                    currentUid
                                )

                        val pendingAllowances =
                            database
                                .allowanceDao()
                                .getUnsyncedAllowances()
                                .filter { allowance ->
                                    allowance.userId ==
                                            currentUid
                                }

                        Pair(
                            pendingExpenses.isNotEmpty(),
                            pendingAllowances.isNotEmpty()
                        )
                    }

                val hasPendingExpenses =
                    pendingState.first

                val hasPendingAllowances =
                    pendingState.second

                /*
                 * Fast path: there is nothing that can be lost.
                 */
                if (
                    !hasPendingExpenses &&
                    !hasPendingAllowances
                ) {

                    authViewModel.logout()

                    return@launch
                }

                if (
                    !NetworkUtils.hasValidatedInternet(
                        this@SettingsActivity
                    )
                ) {

                    logoutRequested =
                        false

                    binding.btnLogout.isEnabled =
                        true

                    Toast.makeText(
                        this@SettingsActivity,
                        "Pending data needs internet to sync.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@launch
                }

                Toast.makeText(
                    this@SettingsActivity,
                    "Syncing before logout...",
                    Toast.LENGTH_SHORT
                ).show()

                withContext(
                    Dispatchers.IO
                ) {

                    /*
                     * Expense sync already recalculates and uploads the current
                     * allowance. During logout we explicitly skip financial-alert
                     * evaluation because notification generation is not required
                     * for data safety and can involve slower network work.
                     */
                    if (hasPendingExpenses) {

                        val expenseRepository =
                            ExpenseRepository(
                                dao =
                                    database.expenseDao(),
                                firebaseService =
                                    FirebaseExpenseService(),
                                notificationRepository =
                                    NotificationRepository()
                            )

                        expenseRepository.syncExpenses(
                            userId =
                                currentUid,
                            triggerAlerts =
                                false
                        )
                    }

                    /*
                     * Only retry allowance synchronization if an allowance is
                     * still pending after the expense path (or if allowance was
                     * the only pending data from the start).
                     */
                    val allowanceStillPending =
                        database
                            .allowanceDao()
                            .getUnsyncedAllowances()
                            .any { allowance ->
                                allowance.userId ==
                                        currentUid
                            }

                    if (allowanceStillPending) {

                        val allowanceRepository =
                            AllowanceRepository(
                                allowanceDao =
                                    database.allowanceDao(),
                                firebaseService =
                                    FirebaseAllowanceService()
                            )

                        allowanceRepository
                            .syncUnsyncedAllowances()
                    }
                }

                /*
                 * Never clear Room while real pending data remains.
                 */
                val stillPending =
                    withContext(
                        Dispatchers.IO
                    ) {

                        val pendingExpensesAfterSync =
                            database
                                .expenseDao()
                                .getUnsyncedExpenses(
                                    currentUid
                                )

                        val pendingAllowancesAfterSync =
                            database
                                .allowanceDao()
                                .getUnsyncedAllowances()
                                .filter { allowance ->
                                    allowance.userId ==
                                            currentUid
                                }

                        pendingExpensesAfterSync.isNotEmpty() ||
                                pendingAllowancesAfterSync.isNotEmpty()
                    }

                if (stillPending) {

                    logoutRequested =
                        false

                    binding.btnLogout.isEnabled =
                        true

                    Toast.makeText(
                        this@SettingsActivity,
                        "Sync incomplete. Please try again.",
                        Toast.LENGTH_SHORT
                    ).show()

                    return@launch
                }

                authViewModel.logout()

            } catch (exception: Exception) {

                logoutRequested =
                    false

                binding.btnLogout.isEnabled =
                    true

                Toast.makeText(
                    this@SettingsActivity,
                    "Sync failed. Check your connection.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }


    // =========================================================
    // LOGOUT OBSERVER
    // =========================================================

    private fun setupAuthObserver() {

        authViewModel.authState
            .observe(this) { state ->

                if (!logoutRequested) {
                    return@observe
                }

                when (state) {

                    is AuthViewModel.AuthState.Loading -> {

                        binding.btnLogout.isEnabled =
                            false
                    }


                    is AuthViewModel.AuthState.Idle -> {

                        navigateToLoginAfterLogout()
                    }


                    is AuthViewModel.AuthState.Error -> {

                        logoutRequested =
                            false

                        binding.btnLogout.isEnabled =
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
    }


    private fun navigateToLoginAfterLogout() {

        if (
            isFinishing ||
            isDestroyed
        ) {

            return
        }


        val intent =
            Intent(
                this,
                LoginActivity::class.java
            ).apply {

                flags =
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                            Intent.FLAG_ACTIVITY_CLEAR_TASK or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
            }


        startActivity(
            intent
        )


        @Suppress("DEPRECATION")
        overridePendingTransition(
            0,
            0
        )

        finish()
    }
}
