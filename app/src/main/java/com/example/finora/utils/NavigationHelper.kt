package com.example.finora.utils

import android.app.Activity
import android.app.ActivityOptions
import android.content.Intent
import android.os.Build
import com.example.finora.R
import com.example.finora.ui.analytics.AnalyticsActivity
import com.example.finora.ui.expense.ExpenseActivity
import com.example.finora.ui.home.ProviderHomeActivity
import com.example.finora.ui.home.StudentHomeActivity
import com.example.finora.ui.settings.SettingsActivity
import com.example.finora.ui.simulation.SimulationActivity
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.navigation.NavigationBarView
import java.util.WeakHashMap


object NavigationHelper {

    const val EXTRA_NAVIGATION_ROLE =
        "com.example.finora.extra.NAVIGATION_ROLE"


    /*
     * Used when Finora changes the selected bottom-navigation
     * item programmatically.
     *
     * This prevents that visual change from triggering actual
     * navigation.
     */
    private val silentSelection =
        WeakHashMap<BottomNavigationView, Boolean>()


    // =========================================================
    // STUDENT BOTTOM NAVIGATION
    // =========================================================

    fun setupStudentNavigation(
        activity: Activity,
        bottomNav: BottomNavigationView
    ) {

        setupNavigation(
            activity = activity,
            bottomNav = bottomNav,
            menuRes = R.menu.student_bottom_nav_menu,
            homeDestination = StudentHomeActivity::class.java
        )
    }


    // =========================================================
    // PROVIDER BOTTOM NAVIGATION
    // =========================================================

    fun setupProviderNavigation(
        activity: Activity,
        bottomNav: BottomNavigationView
    ) {

        setupNavigation(
            activity = activity,
            bottomNav = bottomNav,
            menuRes = R.menu.provider_bottom_nav_menu,
            homeDestination = ProviderHomeActivity::class.java
        )
    }


    // =========================================================
    // COMMON NAVIGATION SETUP
    // =========================================================

    private fun setupNavigation(
        activity: Activity,
        bottomNav: BottomNavigationView,
        menuRes: Int,
        homeDestination: Class<out Activity>
    ) {

        /*
         * Disable Activity animation immediately.
         *
         * This makes Home, Expenses, Analytics, Simulation and
         * Settings behave like fixed bottom-navigation screens
         * instead of separate sliding Activities.
         */
        disableActivityTransitions(activity)


        /*
         * Keep all navigation items permanently in the same place.
         *
         * Only the selected blue icon/text should change.
         */
        bottomNav.isItemHorizontalTranslationEnabled = false

        bottomNav.labelVisibilityMode =
            NavigationBarView.LABEL_VISIBILITY_LABELED


        /*
         * Remove old listeners before rebuilding/configuring
         * the BottomNavigationView.
         */
        bottomNav.setOnItemSelectedListener(null)
        bottomNav.setOnItemReselectedListener(null)


        /*
         * Rebuild the proper menu for Student or Provider.
         */
        bottomNav.menu.clear()

        bottomNav.inflateMenu(menuRes)


        /*
         * Set the correct selected item BEFORE adding the listener.
         *
         * Example:
         *
         * StudentHomeActivity  -> Home
         * ExpenseActivity      -> Expenses
         * AnalyticsActivity    -> Analytics
         * SimulationActivity   -> Simulation
         * SettingsActivity     -> Settings
         */
        setSelectedItemSilently(
            bottomNav = bottomNav,
            itemId = getSelectedItemId(activity)
        )


        /*
         * Tapping the tab that is already selected should do nothing.
         */
        bottomNav.setOnItemReselectedListener {

            // Intentionally empty.
        }


        /*
         * Handle actual user navigation.
         */
        bottomNav.setOnItemSelectedListener { item ->


            /*
             * Ignore programmatic selection changes.
             */
            if (silentSelection[bottomNav] == true) {

                return@setOnItemSelectedListener true
            }


            /*
             * Determine destination based on clicked tab.
             */
            val destination: Class<out Activity>? =
                when (item.itemId) {

                    R.id.nav_home ->
                        homeDestination

                    R.id.nav_expenses ->
                        ExpenseActivity::class.java

                    R.id.nav_analytics ->
                        AnalyticsActivity::class.java

                    R.id.nav_simulation ->
                        SimulationActivity::class.java

                    R.id.nav_settings ->
                        SettingsActivity::class.java

                    else ->
                        null
                }


            /*
             * Unknown menu item.
             */
            if (destination == null) {

                return@setOnItemSelectedListener false
            }


            /*
             * Don't launch the Activity that is already visible.
             *
             * Example:
             * If we're already in Analytics and Analytics is tapped,
             * nothing happens.
             */
            if (activity::class.java == destination) {

                return@setOnItemSelectedListener true
            }


            /*
             * Determine whether this navigation belongs to
             * Student or Provider.
             */
            val navigationRole =
                if (
                    homeDestination ==
                    ProviderHomeActivity::class.java
                ) {

                    "Provider"

                } else {

                    "Student"
                }


            /*
             * Open destination WITHOUT Activity transition.
             */
            navigateToDestination(
                activity = activity,
                destination = destination,
                navigationRole = navigationRole
            )


            /*
             * IMPORTANT:
             *
             * Return FALSE here.
             *
             * We do NOT allow the OLD Activity's BottomNavigationView
             * to immediately move its selected highlight.
             *
             * Instead, the destination Activity will show its own
             * correct selected item.
             *
             * This prevents:
             *
             * Analytics -> Home
             *
             * from briefly showing Home selected on Analytics before
             * the Home screen appears.
             *
             * It also removes the "bal-is-bal-is" visual effect.
             */
            false
        }
    }


    // =========================================================
    // GET CURRENT ACTIVITY'S TAB
    // =========================================================

    private fun getSelectedItemId(
        activity: Activity
    ): Int {

        return when (activity) {

            is StudentHomeActivity,
            is ProviderHomeActivity ->
                R.id.nav_home


            is ExpenseActivity ->
                R.id.nav_expenses


            is AnalyticsActivity ->
                R.id.nav_analytics


            is SimulationActivity ->
                R.id.nav_simulation


            is SettingsActivity ->
                R.id.nav_settings


            else ->
                R.id.nav_home
        }
    }


    // =========================================================
    // REFRESH CURRENT TAB
    // =========================================================

    fun refreshCurrentSelection(
        activity: Activity,
        bottomNav: BottomNavigationView
    ) {

        /*
         * Also disable transitions again when the Activity resumes.
         *
         * This is useful when CLEAR_TOP or SINGLE_TOP reuses an
         * Activity that already exists in the back stack.
         */
        disableActivityTransitions(activity)


        val expectedItemId =
            getSelectedItemId(activity)


        /*
         * Only correct the item if:
         *
         * 1. The menu contains the expected item
         * 2. The currently selected item is wrong
         */
        if (
            bottomNav.menu.findItem(expectedItemId) != null &&
            bottomNav.selectedItemId != expectedItemId
        ) {

            setSelectedItemSilently(
                bottomNav = bottomNav,
                itemId = expectedItemId
            )
        }
    }


    // =========================================================
    // SILENT SELECTION
    // =========================================================

    private fun setSelectedItemSilently(
        bottomNav: BottomNavigationView,
        itemId: Int
    ) {

        /*
         * Make sure the target item exists.
         */
        if (
            bottomNav.menu.findItem(itemId) == null
        ) {

            return
        }


        /*
         * Already selected.
         */
        if (
            bottomNav.selectedItemId == itemId
        ) {

            return
        }


        /*
         * Mark this as a programmatic selection.
         */
        silentSelection[bottomNav] = true


        try {

            bottomNav.selectedItemId = itemId

        } finally {

            silentSelection.remove(bottomNav)
        }
    }


    // =========================================================
    // NAVIGATE BETWEEN MODULES
    // =========================================================

    private fun navigateToDestination(
        activity: Activity,
        destination: Class<out Activity>,
        navigationRole: String
    ) {

        /*
         * Disable transition on the current/source Activity first.
         */
        disableActivityTransitions(activity)


        val intent =
            Intent(
                activity,
                destination
            ).apply {


                /*
                 * Pass Student / Provider role.
                 *
                 * This allows destinations such as Analytics to
                 * immediately configure the proper menu instead of
                 * waiting for an asynchronous role check.
                 */
                putExtra(
                    EXTRA_NAVIGATION_ROLE,
                    navigationRole
                )


                /*
                 * CLEAR_TOP:
                 * Reuse an Activity already in the task when possible.
                 *
                 * SINGLE_TOP:
                 * Do not create another copy if destination is already
                 * at the top.
                 *
                 * NO_ANIMATION:
                 * Prevent Android from applying normal Activity
                 * transition animation.
                 */
                addFlags(
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP or
                            Intent.FLAG_ACTIVITY_NO_ANIMATION
                )
            }


        /*
         * Explicit zero-animation options.
         *
         * This provides another layer of protection against Activity
         * slide/fade animations.
         */
        val noAnimationOptions =
            ActivityOptions.makeCustomAnimation(
                activity,
                0,
                0
            )


        /*
         * Start destination Activity.
         */
        activity.startActivity(
            intent,
            noAnimationOptions.toBundle()
        )


        /*
         * Legacy fallback for older Android versions.
         */
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(
            0,
            0
        )
    }


    // =========================================================
    // DISABLE ACTIVITY TRANSITIONS
    // =========================================================

    fun disableActivityTransitions(
        activity: Activity
    ) {

        /*
         * Disable Activity window animations.
         */
        activity.window.setWindowAnimations(0)


        /*
         * Legacy transition override.
         *
         * Still useful for Android versions before Android 14
         * and as an additional fallback.
         */
        @Suppress("DEPRECATION")
        activity.overridePendingTransition(
            0,
            0
        )


        /*
         * Android 14+ supports explicitly overriding Activity
         * OPEN and CLOSE transitions.
         *
         * Setting both to 0 prevents:
         *
         * - slide
         * - fade
         * - transition when opening destination
         * - transition when returning/reusing Activities
         */
        if (
            Build.VERSION.SDK_INT >=
            Build.VERSION_CODES.UPSIDE_DOWN_CAKE
        ) {

            activity.overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_OPEN,
                0,
                0
            )

            activity.overrideActivityTransition(
                Activity.OVERRIDE_TRANSITION_CLOSE,
                0,
                0
            )
        }
    }
}