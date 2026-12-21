package com.example.finora.ui.settings

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.example.finora.data.local.ReminderPreferencesManager
import com.example.finora.databinding.ActivityNotificationSettingsBinding
import com.example.finora.service.ExpenseReminderScheduler
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withTimeout
import java.util.Locale

class NotificationSettingsActivity : AppCompatActivity() {

    private lateinit var binding:
            ActivityNotificationSettingsBinding

    private lateinit var prefs:
            ReminderPreferencesManager

    private var selectedHour =
        20

    private var selectedMinute =
        0

    /**
     * Prevents the listener from reacting when Finora changes
     * the master switch programmatically.
     */
    private var isUpdatingMasterSwitch =
        false

    // ============================================================
    // ANDROID 13+ NOTIFICATION PERMISSION
    // ============================================================

    private val notificationPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            /*
             * SplashActivity and this screen share this device-level
             * flag. Once Android has shown the permission dialog,
             * Finora should not automatically keep requesting it.
             */
            prefs.notificationPermissionPrompted =
                true

            if (granted) {

                val notificationsAvailable =
                    areSystemNotificationsAvailable()

                setMasterSwitchChecked(
                    notificationsAvailable
                )

                updateEnabledStates(
                    notificationsAvailable
                )

                if (notificationsAvailable) {

                    Toast.makeText(
                        this,
                        "Notification permission granted",
                        Toast.LENGTH_SHORT
                    ).show()

                } else {

                    Toast.makeText(
                        this,
                        "Notifications are disabled in Android settings.",
                        Toast.LENGTH_LONG
                    ).show()
                }

            } else {

                setMasterSwitchChecked(
                    false
                )

                updateEnabledStates(
                    false
                )

                Toast.makeText(
                    this,
                    "Notification permission is required to receive push notifications. In-app alerts will still remain available.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }

    // ============================================================
    // LIFECYCLE
    // ============================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(
            savedInstanceState
        )

        binding =
            ActivityNotificationSettingsBinding
                .inflate(
                    layoutInflater
                )

        setContentView(
            binding.root
        )

        prefs =
            ReminderPreferencesManager(
                applicationContext
            )

        setupToolbar()

        loadPreferences()

        setupListeners()
    }

    override fun onResume() {

        super.onResume()

        if (
            ::binding.isInitialized &&
            ::prefs.isInitialized
        ) {

            syncMasterSwitchWithSystemState()
        }
    }

    // ============================================================
    // TOOLBAR
    // ============================================================

    private fun setupToolbar() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }
    }

    // ============================================================
    // LOAD SETTINGS
    // ============================================================

    private fun loadPreferences() {

        val masterEnabled =
            prefs.masterNotificationsEnabled &&
                    areSystemNotificationsAvailable()

        setMasterSwitchChecked(
            masterEnabled
        )

        binding.switchDailyReminder.isChecked =
            prefs.dailyReminderEnabled

        binding.switchInactivityReminder.isChecked =
            prefs.inactivityReminderEnabled

        selectedHour =
            prefs.getReminderHour()

        selectedMinute =
            prefs.getReminderMinute()

        updateTimeText(
            selectedHour,
            selectedMinute
        )

        binding.switchLowAllowance.isChecked =
            prefs.lowAllowanceAlertEnabled

        binding.switchFinancialRisk.isChecked =
            prefs.financialRiskAlertEnabled

        binding.switchForecastUpdates.isChecked =
            prefs.forecastUpdateAlertEnabled

        binding.switchLinkRequests.isChecked =
            prefs.linkRequestAlertEnabled

        binding.switchApprovalDecline.isChecked =
            prefs.approvalDeclineAlertEnabled

        binding.switchUnlinkAlerts.isChecked =
            prefs.unlinkAlertEnabled

        updateEnabledStates(
            masterEnabled
        )
    }

    // ============================================================
    // LISTENERS
    // ============================================================

    private fun setupListeners() {

        // --------------------------------------------------------
        // Master notifications
        // --------------------------------------------------------

        binding.switchMasterNotifications
            .setOnCheckedChangeListener { _, isChecked ->

                if (isUpdatingMasterSwitch) {

                    return@setOnCheckedChangeListener
                }

                if (isChecked) {

                    requestNotificationPermissionIfNeeded()

                } else {

                    updateEnabledStates(
                        false
                    )
                }
            }

        // --------------------------------------------------------
        // Daily reminder
        // --------------------------------------------------------

        binding.switchDailyReminder
            .setOnCheckedChangeListener { _, isChecked ->

                val masterEnabled =
                    binding
                        .switchMasterNotifications
                        .isChecked

                updateReminderTimeEnabledState(
                    masterEnabled &&
                            isChecked
                )
            }

        // --------------------------------------------------------
        // Reminder time
        // --------------------------------------------------------

        binding.layoutReminderTime
            .setOnClickListener {

                if (
                    binding
                        .switchMasterNotifications
                        .isChecked &&
                    binding
                        .switchDailyReminder
                        .isChecked
                ) {

                    showTimePicker()
                }
            }

        // --------------------------------------------------------
        // Save
        // --------------------------------------------------------

        binding.btnSaveNotificationSettings
            .setOnClickListener {

                savePreferences()
            }
    }

    // ============================================================
    // NOTIFICATION PERMISSION
    // ============================================================

    private fun requestNotificationPermissionIfNeeded() {

        /*
         * Android 12 and below do not require
         * POST_NOTIFICATIONS runtime permission.
         */
        if (
            Build.VERSION.SDK_INT <
            Build.VERSION_CODES.TIRAMISU
        ) {

            if (
                areSystemNotificationsAvailable()
            ) {

                updateEnabledStates(
                    true
                )

            } else {

                setMasterSwitchChecked(
                    false
                )

                updateEnabledStates(
                    false
                )

                Toast.makeText(
                    this,
                    "Notifications are disabled in Android settings.",
                    Toast.LENGTH_LONG
                ).show()
            }

            return
        }

        val permissionGranted =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

        if (permissionGranted) {

            if (
                areSystemNotificationsAvailable()
            ) {

                updateEnabledStates(
                    true
                )

            } else {

                setMasterSwitchChecked(
                    false
                )

                updateEnabledStates(
                    false
                )

                Toast.makeText(
                    this,
                    "Notifications are disabled in Android settings.",
                    Toast.LENGTH_LONG
                ).show()
            }

        } else {

            /*
             * Mark this as prompted before launching the system
             * permission dialog.
             *
             * This keeps SplashActivity from automatically showing
             * the same permission prompt again after the user has
             * already responded.
             */
            prefs.notificationPermissionPrompted =
                true

            notificationPermissionLauncher.launch(
                Manifest.permission.POST_NOTIFICATIONS
            )
        }
    }

    // ============================================================
    // SYSTEM NOTIFICATION STATE
    // ============================================================

    private fun areSystemNotificationsAvailable(): Boolean {

        if (
            Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.TIRAMISU
        ) {

            val permissionGranted =
                ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED

            if (!permissionGranted) {

                return false
            }
        }

        return NotificationManagerCompat
            .from(this)
            .areNotificationsEnabled()
    }

    // ============================================================
    // SAVE SETTINGS
    // ============================================================

    private fun savePreferences() {

        val masterEnabled =
            binding
                .switchMasterNotifications
                .isChecked

        /*
         * Never save Finora's master notification setting as ON
         * when Android itself does not allow notifications.
         */
        if (
            masterEnabled &&
            !areSystemNotificationsAvailable()
        ) {

            Toast.makeText(
                this,
                "Please enable notification permission first to receive push notifications.",
                Toast.LENGTH_LONG
            ).show()

            requestNotificationPermissionIfNeeded()

            return
        }

        // --------------------------------------------------------
        // General
        // --------------------------------------------------------

        prefs.masterNotificationsEnabled =
            masterEnabled

        // --------------------------------------------------------
        // Expense reminders
        // --------------------------------------------------------

        prefs.dailyReminderEnabled =
            binding
                .switchDailyReminder
                .isChecked

        prefs.inactivityReminderEnabled =
            binding
                .switchInactivityReminder
                .isChecked

        prefs.setReminderTime(
            hour = selectedHour,
            minute = selectedMinute
        )

        // --------------------------------------------------------
        // Financial alerts
        //
        // These apply to the authenticated user's OWN finances,
        // whether Student or Provider.
        // --------------------------------------------------------

        prefs.lowAllowanceAlertEnabled =
            binding
                .switchLowAllowance
                .isChecked

        prefs.financialRiskAlertEnabled =
            binding
                .switchFinancialRisk
                .isChecked

        prefs.forecastUpdateAlertEnabled =
            binding
                .switchForecastUpdates
                .isChecked

        // --------------------------------------------------------
        // Linking / monitoring alerts
        // --------------------------------------------------------

        prefs.linkRequestAlertEnabled =
            binding
                .switchLinkRequests
                .isChecked

        prefs.approvalDeclineAlertEnabled =
            binding
                .switchApprovalDecline
                .isChecked

        prefs.unlinkAlertEnabled =
            binding
                .switchUnlinkAlerts
                .isChecked

        // --------------------------------------------------------
        // Apply reminder schedule immediately
        // --------------------------------------------------------

        ExpenseReminderScheduler(
            applicationContext
        ).rescheduleAll()

        /*
         * The local settings above are already persisted.
         *
         * Before reporting full success, wait for the backend-facing
         * push preference to be written to Firestore as well. This keeps
         * FastAPI/FCM delivery aligned with the device's master switch.
         *
         * In-app bell/history notifications remain independent.
         */
        binding.btnSaveNotificationSettings.isEnabled =
            false

        lifecycleScope.launch {

            val pushPreferenceSynced =
                syncPushNotificationPreferenceToFirestore(
                    masterEnabled
                )

            binding.btnSaveNotificationSettings.isEnabled =
                true

            if (pushPreferenceSynced) {

                Toast.makeText(
                    this@NotificationSettingsActivity,
                    "Notification settings saved",
                    Toast.LENGTH_SHORT
                ).show()

                finish()

            } else {

                Toast.makeText(
                    this@NotificationSettingsActivity,
                    "Settings saved on this device, but push preference could not sync. Please try again.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }
    }

    // ============================================================
    // SYNC PUSH PREFERENCE TO FIRESTORE
    // ============================================================

    private suspend fun syncPushNotificationPreferenceToFirestore(
        enabled: Boolean
    ): Boolean {

        val uid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (uid.isNullOrBlank()) {

            android.util.Log.w(
                "NOTIFICATION_SETTINGS",
                "Unable to sync push preference because no user is signed in."
            )

            return false
        }

        return try {

            /*
             * Push delivery happens on the FastAPI backend, so the
             * preference must also be available in Firestore.
             *
             * This field controls FCM only. It does NOT control the
             * notification documents used by Finora's in-app bell.
             *
             * Keep this bounded so a slow/offline connection cannot leave
             * the Save button waiting indefinitely.
             */
            withTimeout(
                5_000L
            ) {

                FirebaseFirestore
                    .getInstance()
                    .collection(
                        "users"
                    )
                    .document(
                        uid
                    )
                    .set(
                        mapOf(
                            "pushNotificationsEnabled" to
                                    enabled
                        ),
                        SetOptions.merge()
                    )
                    .await()
            }

            true

        } catch (exception: Exception) {

            android.util.Log.w(
                "NOTIFICATION_SETTINGS",
                "Unable to sync push preference: ${exception.message}",
                exception
            )

            false
        }
    }




    // ============================================================
    // MASTER SWITCH STATE
    // ============================================================

    private fun setMasterSwitchChecked(
        checked: Boolean
    ) {

        isUpdatingMasterSwitch =
            true

        binding
            .switchMasterNotifications
            .isChecked =
            checked

        isUpdatingMasterSwitch =
            false
    }

    private fun syncMasterSwitchWithSystemState() {

        val savedMasterEnabled =
            prefs.masterNotificationsEnabled

        val effectiveMasterEnabled =
            savedMasterEnabled &&
                    areSystemNotificationsAvailable()

        setMasterSwitchChecked(
            effectiveMasterEnabled
        )

        updateEnabledStates(
            effectiveMasterEnabled
        )
    }

    // ============================================================
    // ENABLE / DISABLE DEPENDENT SETTINGS
    // ============================================================

    private fun updateEnabledStates(
        masterEnabled: Boolean
    ) {

        val alphaValue =
            if (masterEnabled) {
                1.0f
            } else {
                0.5f
            }

        val dependentSwitches =
            listOf(
                binding.switchDailyReminder,
                binding.switchInactivityReminder,
                binding.switchLowAllowance,
                binding.switchFinancialRisk,
                binding.switchForecastUpdates,
                binding.switchLinkRequests,
                binding.switchApprovalDecline,
                binding.switchUnlinkAlerts
            )

        dependentSwitches.forEach {

            it.isEnabled =
                masterEnabled

            it.alpha =
                alphaValue
        }

        val timeEnabled =
            masterEnabled &&
                    binding
                        .switchDailyReminder
                        .isChecked

        updateReminderTimeEnabledState(
            timeEnabled
        )
    }

    private fun updateReminderTimeEnabledState(
        enabled: Boolean
    ) {

        binding
            .layoutReminderTime
            .isEnabled =
            enabled

        binding
            .layoutReminderTime
            .alpha =
            if (enabled) {
                1.0f
            } else {
                0.5f
            }
    }

    // ============================================================
    // TIME PICKER
    // ============================================================

    private fun showTimePicker() {

        val timePickerDialog =
            TimePickerDialog(
                this,
                { _, hour, minute ->

                    selectedHour =
                        hour

                    selectedMinute =
                        minute

                    updateTimeText(
                        hour,
                        minute
                    )
                },
                selectedHour,
                selectedMinute,
                false
            )

        timePickerDialog.show()
    }

    private fun updateTimeText(
        hour: Int,
        minute: Int
    ) {

        val period =
            if (hour >= 12) {
                "PM"
            } else {
                "AM"
            }

        val hour12 =
            if (hour % 12 == 0) {
                12
            } else {
                hour % 12
            }

        binding.tvReminderTime.text =
            String.format(
                Locale.getDefault(),
                "%02d:%02d %s",
                hour12,
                minute,
                period
            )
    }
}
