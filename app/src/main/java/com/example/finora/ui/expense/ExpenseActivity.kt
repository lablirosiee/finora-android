package com.example.finora.ui.expense

import android.Manifest

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.example.finora.R
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.local.AllowanceEntity
import com.example.finora.data.local.AppDatabase
import com.example.finora.data.remote.FirebaseAllowanceService
import com.example.finora.data.repository.AllowanceRepository
import com.example.finora.data.repository.AuthRepository
import com.example.finora.data.repository.ExpenseClassificationRepository
import com.example.finora.databinding.ActivityExpenseBinding
import com.example.finora.ml.OcrManager
import com.example.finora.ml.HumanImageDetectedException
import com.example.finora.ui.analytics.AnalyticsActivity
import com.example.finora.ui.home.ExpenseAdapter
import com.example.finora.ui.settings.SettingsActivity
import com.example.finora.ui.simulation.SimulationActivity
import com.example.finora.utils.NavigationHelper
import com.example.finora.utils.NetworkUtils
import com.example.finora.utils.ExpenseCategoryClassifier
import com.example.finora.utils.ReceiptParser
import com.google.android.material.datepicker.MaterialDatePicker
import com.google.firebase.auth.FirebaseAuth
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.UUID

class ExpenseActivity : AppCompatActivity() {

    private lateinit var binding: ActivityExpenseBinding

    private val authRepository by lazy {
        AuthRepository()
    }

    private val viewModel: ExpenseViewModel by viewModels {
        ExpenseViewModelFactory(application)
    }

    private lateinit var adapter: ExpenseAdapter

    private val ocrManager = OcrManager()

    private val classificationRepository by lazy {
        ExpenseClassificationRepository()
    }

    private var manualClassificationJob: Job? = null
    private var lastManualClassificationText = ""

    // =========================================================
    // STATE
    // =========================================================

    private var photoUri: Uri? = null

    private var isEditMode = false

    private var selectedExpense: ExpenseEntity? = null

    private var selectedDateMillis: Long =
        System.currentTimeMillis()

    private var selectedOcrDateMillis: Long =
        System.currentTimeMillis()

    private var isReadOnly = false

    private var studentId: String? = null

    // =========================================================
    // EXPENSE LIST MODE / ALLOWANCE CYCLE
    // =========================================================

    private lateinit var allowanceRepository:
            AllowanceRepository

    private var displayedExpenses:
            List<ExpenseEntity> =
        emptyList()

    private var latestAllowance:
            AllowanceEntity? =
        null

    /*
     * True only while Finora is restoring the authenticated user's
     * cloud-backed allowance cycles into Room.
     *
     * This prevents the Expense screen from briefly telling the user
     * to set an allowance while the existing allowance is still being
     * restored after login/logout.
     */
    private var allowanceRestoreInProgress =
        false

    private var expenseListMode =
        ExpenseListMode.CURRENT_CYCLE

    private enum class ExpenseListMode {
        CURRENT_CYCLE,
        HISTORY
    }

    // =========================================================
    // STRUCTURED OCR STATE
    // =========================================================

    private var parsedReceiptRawText: String =
        ""

    private lateinit var ocrItemAdapter:
            OcrExpenseItemAdapter

    private var pendingReceiptBatchSave =
        false

    private var pendingReceiptBatchCount =
        0

    private val receiptAmountTolerance =
        0.05

    // =========================================================
    // CATEGORIES
    // =========================================================

    private val categories = listOf(
        "Essential",
        "Non-Essential"
    )

    private val essentialSubcategories = listOf(
        "Food",
        "Rent",
        "Electricity",
        "Transportation",
        "School",
        "Medicine",
        "Bills",
        "Others"
    )

    private val nonEssentialSubcategories = listOf(
        "Entertainment",
        "Shopping",
        "Gaming",
        "Dining Out",
        "Travel",
        "Subscriptions",
        "Lifestyle",
        "Others"
    )


    // =========================================================
// COMMON EXPENSE SUGGESTIONS
// =========================================================

    private val commonExpenseSuggestions = listOf(

        // FOOD
        "Rice",
        "Viand",
        "Breakfast",
        "Lunch",
        "Dinner",
        "Snack",
        "Bread",
        "Water",
        "Coffee",
        "Soft Drinks",
        "Milk Tea",
        "Fast Food",

        // TRANSPORTATION
        "Fare",
        "Jeepney Fare",
        "Tricycle Fare",
        "Bus Fare",
        "Van Fare",
        "Ferry Fare",
        "Motorcycle Fare",

        // SCHOOL
        "Ballpen",
        "Pencil",
        "Notebook",
        "Paper",
        "Bond Paper",
        "Printing",
        "Photocopy",
        "School Supplies",
        "Project Materials",
        "Internet Data",
        "Mobile Load",

        // PERSONAL / DAILY NEEDS
        "Toiletries",
        "Soap",
        "Shampoo",
        "Toothpaste",
        "Medicine",
        "Laundry",

        // HOUSEHOLD / BILLS
        "Groceries",
        "Rent",
        "Electricity",
        "Water Bill",
        "Internet Bill",

        // NON-ESSENTIAL
        "Gaming",
        "Entertainment",
        "Online Shopping",
        "Clothes",
        "Accessories",
        "Subscription"
    )
    // =========================================================
    // IMAGE PICKER
    // =========================================================

    private val pickImageLauncher =
        registerForActivityResult(
            ActivityResultContracts.PickVisualMedia()
        ) { uri ->

            uri?.let {

                showSelectedReceiptImage(it)

                processReceiptImage(it)
            }
        }

    // =========================================================
    // CAMERA
    // =========================================================

    private val cameraPermissionLauncher =
        registerForActivityResult(
            ActivityResultContracts.RequestPermission()
        ) { granted ->

            if (granted) {

                android.util.Log.d(
                    "FINORA_CAMERA",
                    "Camera permission granted."
                )

                openCamera()

            } else {

                android.util.Log.w(
                    "FINORA_CAMERA",
                    "Camera permission denied."
                )

                Toast.makeText(
                    this,
                    "Camera permission is required to scan a receipt.",
                    Toast.LENGTH_LONG
                ).show()
            }
        }


    private val takePictureLauncher =
        registerForActivityResult(
            ActivityResultContracts.TakePicture()
        ) { success ->

            if (success) {

                photoUri?.let {

                    showSelectedReceiptImage(it)

                    processReceiptImage(it)
                }

            } else {

                Toast.makeText(
                    this,
                    "Receipt capture was cancelled.",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }

    /*
     * Camera permission is requested only when the user
     * chooses Camera from the image source dialog.
     *
     * This prevents SecurityException when CAMERA permission
     * has been denied or revoked at the Android system level.
     */
    // =========================================================
    // ON CREATE
    // =========================================================

    override fun onCreate(
        savedInstanceState: Bundle?
    ) {

        super.onCreate(savedInstanceState)

        binding =
            ActivityExpenseBinding.inflate(layoutInflater)

        setContentView(binding.root)

        allowanceRepository =
            AllowanceRepository(
                AppDatabase
                    .getDatabase(this)
                    .allowanceDao(),
                FirebaseAllowanceService()
            )

        isReadOnly =
            intent.getBooleanExtra(
                "EXTRA_READ_ONLY",
                false
            )

        studentId =
            intent.getStringExtra(
                "EXTRA_STUDENT_ID"
            )

        setupToolbar()

        setupExpenseNameSuggestions()
        setupAutomaticManualClassification()
        setupReceiptTotalWatcher()

        setupCategoryDropdown()

        setupDatePicker()

        setupOcrDatePicker()

        setupRecyclerView()
        setupOcrItemsRecyclerView()
        setupExpenseListMode()

        setupListeners()
        setupReceiptImageControls()

        setupBottomNavigation()

        observeViewModel()

        updateDateLabel(
            selectedDateMillis
        )

        updateOcrDateLabel(
            selectedOcrDateMillis
        )

        val currentUserId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        val targetUid =
            if (
                isReadOnly &&
                !studentId.isNullOrBlank()
            ) {
                studentId
            } else {
                currentUserId
            }

        if (targetUid != null) {

            /*
             * Observe Room first so any local/offline allowance is available
             * immediately. Then, for the authenticated user's own Expense
             * screen, restore the cloud-backed allowance when internet is
             * available. The Room LiveData observer will update
             * latestAllowance automatically after restore.
             */
            observeAllowanceCycle(
                targetUid
            )

            restoreOwnAllowanceIfNeeded(
                targetUid = targetUid,
                currentUserId = currentUserId
            )

            viewModel.loadExpenses(
                targetUid
            )

        } else {

            Toast.makeText(
                this,
                "User not logged in",
                Toast.LENGTH_SHORT
            ).show()

            finish()

            return
        }

        if (isReadOnly) {
            applyReadOnlyState()
        }

        handleIntentExtras()
    }

    override fun onResume() {

        super.onResume()

        if (!isReadOnly) {

            NavigationHelper.refreshCurrentSelection(
                this,
                binding.bottomNavigation
            )
        }
    }


    // =========================================================
    // READ-ONLY MODE
    // =========================================================

    private fun applyReadOnlyState() {

        binding.btnScan.visibility =
            View.GONE

        binding.btnConfirmScan.visibility =
            View.GONE

        binding.btnRemoveReceiptImage.visibility =
            View.GONE

        binding.btnManualSave.visibility =
            View.GONE

        /*
         * Hide the input cards for provider monitoring.
         */
        (binding.btnScan.parent?.parent?.parent as? View)
            ?.visibility = View.GONE

        (binding.btnManualSave.parent?.parent as? View)
            ?.visibility = View.GONE

        binding.toolbar.title =
            "Student Expenses"
    }

    // =========================================================
    // INTENT / EDIT MODE
    // =========================================================

    private fun handleIntentExtras() {

        /*
         * Providers in read-only mode must never
         * enter expense editing mode.
         */
        if (isReadOnly) {
            return
        }

        val expenseId =
            intent.getStringExtra(
                "EXTRA_EXPENSE_ID"
            )

        val editMode =
            intent.getBooleanExtra(
                "EXTRA_EDIT_MODE",
                false
            )

        if (
            editMode &&
            !expenseId.isNullOrBlank()
        ) {

            viewModel.expenses.observe(
                this
            ) { expenses ->

                val expense =
                    expenses.find {
                        it.expenseId == expenseId
                    }

                if (
                    expense != null &&
                    !isEditMode
                ) {

                    setupEditMode(
                        expense
                    )
                }
            }
        }
    }

    // =========================================================
    // SETUP EDIT MODE
    // =========================================================

    private fun setupEditMode(
        expense: ExpenseEntity
    ) {

        if (isReadOnly) {
            return
        }

        /*
         * Completed allowance-cycle expenses are historical records.
         * Even if this method is reached through an old Intent or a
         * stale RecyclerView click, do not allow editing.
         */
        if (!isExpenseModifiable(expense)) {

            Toast.makeText(
                this,
                "Expenses from completed allowance cycles cannot be edited.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        isEditMode = true

        selectedExpense = expense

        binding.etProductName.setText(
            expense.productName
        )

        binding.etAmount.setText(
            expense.amount.toString()
        )

        binding.etNote.setText(
            expense.note
        )

        selectedDateMillis =
            expense.expenseDate

        updateDateLabel(
            selectedDateMillis
        )

        binding.actvCategory.setText(
            expense.category,
            false
        )

        updateSubcategories(
            category = expense.category,
            clearSelection = false
        )

        binding.actvSubcategory.setText(
            expense.subcategory,
            false
        )

        binding.btnManualSave.setText(
            R.string.update_expense
        )
    }

    // =========================================================
    // DATE PICKER
    // =========================================================

    private fun setupDatePicker() {

        binding.etDate.setOnClickListener {

            if (isReadOnly) {
                return@setOnClickListener
            }

            val picker =
                MaterialDatePicker.Builder
                    .datePicker()
                    .setTitleText(
                        "Select Date"
                    )
                    .setSelection(
                        selectedDateMillis
                    )
                    .build()

            picker.addOnPositiveButtonClickListener {
                    selection ->

                selectedDateMillis =
                    selection

                updateDateLabel(
                    selection
                )
            }

            picker.show(
                supportFragmentManager,
                "DATE_PICKER"
            )
        }
    }

    private fun setupOcrDatePicker() {

        binding.etOcrDate.setOnClickListener {

            if (isReadOnly) {
                return@setOnClickListener
            }

            val picker =
                MaterialDatePicker.Builder
                    .datePicker()
                    .setTitleText(
                        "Select Date"
                    )
                    .setSelection(
                        selectedOcrDateMillis
                    )
                    .build()

            picker.addOnPositiveButtonClickListener {
                    selection ->

                selectedOcrDateMillis =
                    selection

                updateOcrDateLabel(
                    selection
                )
            }

            picker.show(
                supportFragmentManager,
                "OCR_DATE_PICKER"
            )
        }
    }

    private fun updateDateLabel(
        selection: Long
    ) {

        val formatter =
            SimpleDateFormat(
                "MMM dd, yyyy",
                Locale.getDefault()
            )

        formatter.timeZone =
            TimeZone.getTimeZone("UTC")

        binding.etDate.setText(
            formatter.format(
                Date(selection)
            )
        )
    }

    private fun updateOcrDateLabel(
        selection: Long
    ) {

        val formatter =
            SimpleDateFormat(
                "MMM dd, yyyy",
                Locale.getDefault()
            )

        formatter.timeZone =
            TimeZone.getTimeZone("UTC")

        binding.etOcrDate.setText(
            formatter.format(
                Date(selection)
            )
        )
    }

    // =========================================================
    // TOOLBAR
    // =========================================================

    private fun setupToolbar() {

        binding.toolbar
            .setNavigationOnClickListener {

                finish()
            }
    }




    // =========================================================
// EXPENSE NAME AUTOCOMPLETE
// =========================================================

    private fun setupExpenseNameSuggestions() {

        val suggestionAdapter = ArrayAdapter(
            this,
            android.R.layout.simple_dropdown_item_1line,
            commonExpenseSuggestions
        )

        binding.etProductName.apply {

            setAdapter(suggestionAdapter)

            threshold = 2

            setOnFocusChangeListener { _, hasFocus ->

                if (hasFocus && text.isNullOrBlank()) {

                    post {
                        if (
                            !isFinishing &&
                            !isDestroyed &&
                            isAttachedToWindow &&
                            windowToken != null &&
                            hasFocus() &&
                            text.isNullOrBlank()
                        ) {
                            showDropDown()
                        }
                    }
                }
            }
        }
    }


    // =========================================================
// AI-ASSISTED MANUAL EXPENSE CLASSIFICATION
// =========================================================

    private fun setupAutomaticManualClassification() {

        binding.etProductName.addTextChangedListener(
            object : android.text.TextWatcher {

                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {

                    if (isReadOnly || isEditMode) {
                        return
                    }

                    val productName =
                        s
                            ?.toString()
                            ?.trim()
                            .orEmpty()

                    val note =
                        binding.etNote
                            .text
                            ?.toString()
                            ?.trim()
                            .orEmpty()

                    scheduleManualClassification(
                        productName = productName,
                        note = note
                    )
                }

                override fun afterTextChanged(
                    s: android.text.Editable?
                ) = Unit
            }
        )


        /*
         * Note is OPTIONAL.
         *
         * If the user already entered an expense name and later
         * adds/changes a note, re-run classification so the note
         * can provide additional context.
         *
         * But a note by itself should NOT trigger classification.
         */
        binding.etNote.addTextChangedListener(
            object : android.text.TextWatcher {

                override fun beforeTextChanged(
                    s: CharSequence?,
                    start: Int,
                    count: Int,
                    after: Int
                ) = Unit

                override fun onTextChanged(
                    s: CharSequence?,
                    start: Int,
                    before: Int,
                    count: Int
                ) {

                    if (isReadOnly || isEditMode) {
                        return
                    }

                    val productName =
                        binding.etProductName
                            .text
                            ?.toString()
                            ?.trim()
                            .orEmpty()

                    /*
                     * Expense name is the primary classification input.
                     *
                     * Do not classify from note alone.
                     */
                    if (productName.isBlank()) {
                        return
                    }

                    val note =
                        s
                            ?.toString()
                            ?.trim()
                            .orEmpty()

                    scheduleManualClassification(
                        productName = productName,
                        note = note
                    )
                }

                override fun afterTextChanged(
                    s: android.text.Editable?
                ) = Unit
            }
        )
    }


    private fun scheduleManualClassification(
        productName: String,
        note: String
    ) {

        manualClassificationJob?.cancel()


        /*
         * Expense name is REQUIRED.
         *
         * Note is optional and is only used as supporting context.
         */
        if (productName.isBlank()) {

            lastManualClassificationText = ""

            return
        }


        manualClassificationJob =
            lifecycleScope.launch {

                /*
                 * Wait briefly until the user pauses typing.
                 *
                 * This avoids sending one API request for every letter.
                 */
                delay(700)


                classifyManualExpense(
                    productName = productName,
                    note = note
                )
            }
    }


    private suspend fun classifyManualExpense(
        productName: String,
        note: String
    ) {

        /*
         * Expense name must always exist for manual classification.
         */
        if (productName.isBlank()) {
            return
        }


        val classificationKey =
            "${productName.trim()}|${note.trim()}"
                .lowercase(
                    Locale.ROOT
                )


        /*
         * Avoid sending the exact same classification request twice.
         */
        if (
            classificationKey ==
            lastManualClassificationText
        ) {

            return
        }


        lastManualClassificationText =
            classificationKey


        /*
         * Manual expense:
         *
         * productName = REQUIRED primary signal
         * note        = OPTIONAL supporting signal
         * ocrText     = EMPTY because this is not a receipt scan
         */
        val suggestion =
            classificationRepository.classifyExpense(
                productName = productName,
                note = note,
                ocrText = ""
            )


        /*
         * Ignore invalid classifier results.
         */
        if (
            suggestion.category.isBlank() ||
            suggestion.subcategory.isBlank() ||
            suggestion.category !in categories ||
            !isValidSubcategory(
                suggestion.category,
                suggestion.subcategory
            )
        ) {

            return
        }


        /*
         * Automatically fill the main category.
         */
        binding.actvCategory.setText(
            suggestion.category,
            false
        )


        /*
         * Load the appropriate subcategory choices.
         */
        updateSubcategories(
            category = suggestion.category,
            clearSelection = false
        )


        /*
         * Automatically fill the suggested subcategory.
         */
        binding.actvSubcategory.setText(
            suggestion.subcategory,
            false
        )
    }

    // =========================================================
    // OCR RECEIPT TOTAL WATCHER
    // =========================================================

    private fun setupReceiptTotalWatcher() {

        binding.etOcrAmount
            .addTextChangedListener(
                object : android.text.TextWatcher {

                    override fun beforeTextChanged(
                        s: CharSequence?,
                        start: Int,
                        count: Int,
                        after: Int
                    ) = Unit

                    override fun onTextChanged(
                        s: CharSequence?,
                        start: Int,
                        before: Int,
                        count: Int
                    ) {

                        if (::ocrItemAdapter.isInitialized) {
                            updateReceiptTotals(
                                ocrItemAdapter.getItems()
                            )
                        }
                    }

                    override fun afterTextChanged(
                        s: android.text.Editable?
                    ) = Unit
                }
            )
    }


    // =========================================================
    // CATEGORY DROPDOWNS
    // =========================================================

    private fun setupCategoryDropdown() {

        val categoryAdapter =
            ArrayAdapter(
                this,
                android.R.layout
                    .simple_dropdown_item_1line,
                categories
            )

        binding.actvCategory
            .setAdapter(
                categoryAdapter
            )

        binding.actvCategory
            .setOnItemClickListener {
                    _, _, position, _ ->

                updateSubcategories(
                    categories[position]
                )
            }
    }

    private fun updateSubcategories(
        category: String,
        clearSelection: Boolean = true
    ) {

        val list =
            when (category) {

                "Essential" ->
                    essentialSubcategories

                "Non-Essential" ->
                    nonEssentialSubcategories

                else ->
                    emptyList()
            }

        val subAdapter =
            ArrayAdapter(
                this,
                android.R.layout.simple_dropdown_item_1line,
                list
            )

        binding.actvSubcategory
            .setAdapter(
                subAdapter
            )

        if (clearSelection) {

            binding.actvSubcategory
                .setText(
                    "",
                    false
                )
        }
    }


    // =========================================================
    // RECYCLER VIEW
    // =========================================================

    private fun setupRecyclerView() {

        adapter =
            ExpenseAdapter(

                onDeleteClick = { expense ->

                    if (!isReadOnly) {

                        showDeleteConfirmationDialog(
                            expense
                        )
                    }
                },

                onEditClick = { expense ->

                    if (!isReadOnly) {

                        setupEditMode(
                            expense
                        )
                    }
                },

                isReadOnly =
                    isReadOnly,

                canModifyExpense = { expense ->

                    isExpenseModifiable(
                        expense
                    )
                }
            )

        binding.rvExpenses.layoutManager =
            LinearLayoutManager(this)

        binding.rvExpenses.adapter =
            adapter
    }

    // =========================================================
    // OCR ITEM REVIEW RECYCLER VIEW
    // =========================================================

    private fun setupOcrItemsRecyclerView() {

        ocrItemAdapter =
            OcrExpenseItemAdapter { items ->
                updateReceiptTotals(items)
            }

        binding.rvOcrItems.layoutManager =
            LinearLayoutManager(this)

        binding.rvOcrItems.adapter =
            ocrItemAdapter

        binding.btnAddOcrItem
            .setOnClickListener {

                if (isReadOnly) {
                    return@setOnClickListener
                }

                ocrItemAdapter.addItem()

                binding.layoutDetectedItems.visibility =
                    View.VISIBLE
            }
    }


    // =========================================================
    // EXPENSE LIST MODE
    // =========================================================

    private fun setupExpenseListMode() {

        binding.toggleExpenseListMode
            .check(
                R.id.btnCurrentCycle
            )

        binding.toggleExpenseListMode
            .addOnButtonCheckedListener {
                    _,
                    checkedId,
                    isChecked ->

                if (!isChecked) {
                    return@addOnButtonCheckedListener
                }

                expenseListMode =
                    when (checkedId) {

                        R.id.btnExpenseHistory ->
                            ExpenseListMode.HISTORY

                        else ->
                            ExpenseListMode.CURRENT_CYCLE
                    }

                renderExpenseList()
            }
    }


    private fun observeAllowanceCycle(
        userId: String
    ) {

        allowanceRepository
            .getAllowance(
                userId
            )
            .observe(this) { allowance ->

                latestAllowance =
                    allowance

                renderExpenseList()
            }
    }


    /**
     * Restore the authenticated user's allowance cycles from Firebase
     * when the Expense screen is opened online.
     *
     * Important:
     * - Room remains the immediate/offline source.
     * - Provider read-only monitoring is not changed here.
     * - Only the authenticated user's own allowance is restored.
     */
    private fun restoreOwnAllowanceIfNeeded(
        targetUid: String,
        currentUserId: String?
    ) {

        if (
            isReadOnly ||
            currentUserId.isNullOrBlank() ||
            targetUid != currentUserId ||
            !NetworkUtils.hasValidatedInternet(this)
        ) {

            return
        }

        if (allowanceRestoreInProgress) {
            return
        }

        allowanceRestoreInProgress =
            true

        lifecycleScope.launch {

            try {

                allowanceRepository
                    .fetchAndRestoreAllowance(
                        targetUid
                    )

            } finally {

                allowanceRestoreInProgress =
                    false
            }
        }
    }


    /**
     * Requires the authenticated user to have an active allowance cycle
     * before a new manual or OCR expense can be created.
     *
     * Returns true only when an allowance exists and the current time is
     * within its active cycle.
     */
    private fun requireActiveAllowance(): Boolean {

        val allowance =
            getActiveAllowance()

        if (allowance != null) {
            return true
        }

        /*
         * Do not incorrectly tell the user to set an allowance while
         * Finora is still restoring an already-existing cloud allowance
         * into Room.
         */
        if (allowanceRestoreInProgress) {

            Toast.makeText(
                this,
                "Finora is checking your current allowance. Please wait a moment and try again.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }

        /*
         * latestAllowance != null but getActiveAllowance() == null means
         * the latest cycle exists but is already outside its active dates.
         */
        if (latestAllowance != null) {

            Toast.makeText(
                this,
                "Your allowance cycle has ended. Please set a new allowance before adding an expense.",
                Toast.LENGTH_LONG
            ).show()

            return false
        }

        Toast.makeText(
            this,
            "Please set your allowance first before adding an expense.",
            Toast.LENGTH_LONG
        ).show()

        return false
    }


    private fun isExpenseModifiable(
        expense: ExpenseEntity
    ): Boolean {

        if (isReadOnly) {
            return false
        }

        val activeAllowance =
            getActiveAllowance()
                ?: return false

        return expense.expenseDate >=
                activeAllowance.cycleStartDate &&
                expense.expenseDate <=
                activeAllowance.cycleEndDate
    }


    private fun getActiveAllowance():
            AllowanceEntity? {

        val allowance =
            latestAllowance
                ?: return null

        val now =
            System.currentTimeMillis()

        return if (
            now >= allowance.cycleStartDate &&
            now <= allowance.cycleEndDate
        ) {
            allowance
        } else {
            null
        }
    }


    private fun renderExpenseList() {

        val allExpenses =
            displayedExpenses
                .filter { expense ->
                    !expense.isDeleted
                }
                .sortedByDescending { expense ->
                    expense.expenseDate
                }

        val activeAllowance =
            getActiveAllowance()

        /*
         * Re-evaluate the More/Edit/Delete controls whenever the
         * allowance cycle or displayed expense list changes.
         */
        if (::adapter.isInitialized) {
            adapter.refreshAccessRules()
        }

        val visibleExpenses =
            when (expenseListMode) {

                ExpenseListMode.CURRENT_CYCLE -> {

                    if (activeAllowance == null) {

                        emptyList()

                    } else {

                        allExpenses.filter { expense ->

                            expense.expenseDate >=
                                    activeAllowance.cycleStartDate &&
                                    expense.expenseDate <=
                                    activeAllowance.cycleEndDate
                        }
                    }
                }

                ExpenseListMode.HISTORY ->
                    allExpenses
            }

        adapter.submitList(
            visibleExpenses
        )

        binding.tvExpenseListTitle.text =
            when (expenseListMode) {

                ExpenseListMode.CURRENT_CYCLE ->
                    "Current Cycle Expenses"

                ExpenseListMode.HISTORY ->
                    "All Transactions"
            }

        binding.tvExpenseListSubtitle.text =
            when (expenseListMode) {

                ExpenseListMode.CURRENT_CYCLE -> {

                    if (activeAllowance == null) {

                        "No active allowance cycle. Your previous expenses are still available in History."

                    } else {

                        val formatter =
                            SimpleDateFormat(
                                "MMM dd, yyyy",
                                Locale.getDefault()
                            )

                        "Showing expenses from ${
                            formatter.format(
                                Date(
                                    activeAllowance.cycleStartDate
                                )
                            )
                        } to ${
                            formatter.format(
                                Date(
                                    activeAllowance.cycleEndDate
                                )
                            )
                        }."
                    }
                }

                ExpenseListMode.HISTORY ->
                    "Complete expense history, newest first."
            }

        binding.tvEmpty.text =
            when {

                expenseListMode ==
                        ExpenseListMode.CURRENT_CYCLE &&
                        activeAllowance == null ->
                    "No active allowance cycle. Tap History to view previous transactions."

                expenseListMode ==
                        ExpenseListMode.CURRENT_CYCLE ->
                    "No expenses recorded in the current allowance cycle."

                else ->
                    "No expense history yet."
            }

        binding.tvEmpty.visibility =
            if (visibleExpenses.isEmpty()) {
                View.VISIBLE
            } else {
                View.GONE
            }

        binding.rvExpenses.visibility =
            if (visibleExpenses.isEmpty()) {
                View.GONE
            } else {
                View.VISIBLE
            }
    }


    // =========================================================
    // DELETE DIALOG
    // =========================================================

    private fun showDeleteConfirmationDialog(
        expense: ExpenseEntity
    ) {

        if (isReadOnly) {
            return
        }

        /*
         * Do not allow deletion of completed-cycle history.
         * This is enforced here as well as in ExpenseAdapter so
         * stale UI state cannot bypass the rule.
         */
        if (!isExpenseModifiable(expense)) {

            Toast.makeText(
                this,
                "Expenses from completed allowance cycles cannot be deleted.",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        AlertDialog
            .Builder(this)
            .setTitle(
                "Delete Expense"
            )
            .setMessage(
                "Are you sure you want to delete this expense?"
            )
            .setPositiveButton(
                "Delete"
            ) { _, _ ->

                viewModel.deleteExpense(
                    expense
                )
            }
            .setNegativeButton(
                "Cancel",
                null
            )
            .show()
    }

    // =========================================================
    // LISTENERS
    // =========================================================

    private fun setupListeners() {

        // -----------------------------------------------------
        // OCR SCAN
        // -----------------------------------------------------

        binding.btnScan
            .setOnClickListener {

                if (isReadOnly) {
                    return@setOnClickListener
                }

                /*
                 * Do not allow a new receipt scan when there is no
                 * active allowance. This prevents the user from going
                 * through the OCR flow when the resulting expense
                 * cannot be recorded yet.
                 */
                if (!requireActiveAllowance()) {
                    return@setOnClickListener
                }

                showImagePickerOptions()
            }


        // -----------------------------------------------------
        // OCR CONFIRM / SAVE
        // -----------------------------------------------------

        binding.btnConfirmScan
            .setOnClickListener {

                if (isReadOnly) {
                    return@setOnClickListener
                }

                if (!requireActiveAllowance()) {
                    return@setOnClickListener
                }

                saveOcrExpense()
            }


        // -----------------------------------------------------
        // MANUAL SAVE / UPDATE
        // -----------------------------------------------------

        binding.btnManualSave
            .setOnClickListener {

                if (isReadOnly) {
                    return@setOnClickListener
                }

                if (isEditMode) {

                    updateExpense()

                } else {

                    if (!requireActiveAllowance()) {
                        return@setOnClickListener
                    }

                    saveExpense()
                }
            }
    }



    // =========================================================
    // IMAGE SOURCE
    // =========================================================

    private fun showImagePickerOptions() {

        if (isReadOnly) {
            return
        }

        val options =
            arrayOf(
                "Camera",
                "Gallery"
            )

        AlertDialog
            .Builder(this)
            .setTitle(
                "Choose Image Source"
            )
            .setItems(
                options
            ) { _, which ->

                when (which) {

                    0 ->
                        requestCameraAccess()

                    1 ->
                        pickImageLauncher.launch(
                            PickVisualMediaRequest(
                                ActivityResultContracts
                                    .PickVisualMedia
                                    .ImageOnly
                            )
                        )
                }
            }
            .show()
    }

    private fun requestCameraAccess() {

        val permissionState =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            )

        if (
            permissionState ==
            PackageManager.PERMISSION_GRANTED
        ) {

            android.util.Log.d(
                "FINORA_CAMERA",
                "Camera permission already granted."
            )

            openCamera()

            return
        }

        if (
            shouldShowRequestPermissionRationale(
                Manifest.permission.CAMERA
            )
        ) {

            AlertDialog.Builder(this)
                .setTitle(
                    "Camera Permission"
                )
                .setMessage(
                    "Finora needs Camera access so you can take a photo of your receipt."
                )
                .setPositiveButton(
                    "Allow"
                ) { _, _ ->

                    cameraPermissionLauncher.launch(
                        Manifest.permission.CAMERA
                    )
                }
                .setNegativeButton(
                    "Cancel",
                    null
                )
                .show()

        } else {

            cameraPermissionLauncher.launch(
                Manifest.permission.CAMERA
            )
        }
    }


    private fun openCamera() {

        /*
         * Double-check the permission before launching IMAGE_CAPTURE.
         * This protects Finora from the SecurityException shown by the
         * device when CAMERA permission has been revoked.
         */
        val permissionState =
            ContextCompat.checkSelfPermission(
                this,
                Manifest.permission.CAMERA
            )

        if (
            permissionState !=
            PackageManager.PERMISSION_GRANTED
        ) {

            android.util.Log.w(
                "FINORA_CAMERA",
                "Camera launch blocked because permission is not granted."
            )

            cameraPermissionLauncher.launch(
                Manifest.permission.CAMERA
            )

            return
        }

        try {

            val file =
                File(
                    cacheDir,
                    "temp_image_${System.currentTimeMillis()}.jpg"
                )

            photoUri =
                FileProvider.getUriForFile(
                    this,
                    "${packageName}.fileprovider",
                    file
                )

            val uri =
                photoUri

            if (uri == null) {

                Toast.makeText(
                    this,
                    "Unable to create receipt image.",
                    Toast.LENGTH_SHORT
                ).show()

                return
            }

            android.util.Log.d(
                "FINORA_CAMERA",
                "Opening camera with URI: $uri"
            )

            takePictureLauncher.launch(
                uri
            )

        } catch (exception: SecurityException) {

            android.util.Log.e(
                "FINORA_CAMERA",
                "Camera launch blocked by Android security.",
                exception
            )

            Toast.makeText(
                this,
                "Camera access was blocked. Please allow Camera permission for Finora.",
                Toast.LENGTH_LONG
            ).show()

        } catch (exception: Exception) {

            android.util.Log.e(
                "FINORA_CAMERA",
                "Unable to launch camera.",
                exception
            )

            Toast.makeText(
                this,
                "Unable to open camera: ${exception.message ?: "Unknown error"}",
                Toast.LENGTH_LONG
            ).show()
        }
    }


    // =========================================================
    // BOTTOM NAVIGATION
    // =========================================================

    private fun setupBottomNavigation() {

        val currentUser =
            FirebaseAuth
                .getInstance()
                .currentUser

        currentUser?.let { user ->

            lifecycleScope.launch {

                val result =
                    authRepository
                        .getUserData(
                            user.uid
                        )

                result.fold(

                    onSuccess = { userData ->

                        if (
                            userData.role ==
                            "Student"
                        ) {

                            NavigationHelper
                                .setupStudentNavigation(
                                    this@ExpenseActivity,
                                    binding.bottomNavigation
                                )

                        } else {

                            NavigationHelper
                                .setupProviderNavigation(
                                    this@ExpenseActivity,
                                    binding.bottomNavigation
                                )
                        }
                    },

                    onFailure = {

                        NavigationHelper
                            .setupStudentNavigation(
                                this@ExpenseActivity,
                                binding.bottomNavigation
                            )
                    }
                )
            }
        }
    }

    // =========================================================
    // VIEWMODEL OBSERVERS
    // =========================================================

    private fun observeViewModel() {

        viewModel.expenses
            .observe(this) { expenses ->

                displayedExpenses =
                    expenses ?: emptyList()

                renderExpenseList()
            }

        viewModel.loading
            .observe(this) { loading ->

                binding.progressBar.visibility =
                    if (loading) {
                        View.VISIBLE
                    } else {
                        View.GONE
                    }
            }

        viewModel.errorMessage
            .observe(this) { message ->

                message?.let {

                    Toast.makeText(
                        this,
                        it,
                        Toast.LENGTH_SHORT
                    ).show()

                    /*
                     * Re-enable controls because the operation
                     * may have failed validation or synchronization.
                     */
                    binding.btnManualSave.isEnabled =
                        true

                    binding.btnConfirmScan.isEnabled =
                        true

                    viewModel.resetStatus()
                }
            }

        viewModel.operationStatus
            .observe(this) { isSuccess ->

                if (isSuccess != null) {

                    binding.btnManualSave.isEnabled =
                        true

                    binding.btnConfirmScan.isEnabled =
                        true
                }

                if (isSuccess == true) {

                    val message =
                        when {

                            pendingReceiptBatchSave ->
                                getString(R.string.batch_save_success_format, pendingReceiptBatchCount)

                            isEditMode ->
                                getString(R.string.expense_updated_msg)

                            else ->
                                getString(R.string.expense_saved_msg)
                        }

                    Toast.makeText(
                        this,
                        message,
                        Toast.LENGTH_SHORT
                    ).show()

                    clearForm()

                    pendingReceiptBatchSave =
                        false

                    pendingReceiptBatchCount =
                        0

                    isEditMode =
                        false

                    selectedExpense =
                        null

                    binding.btnManualSave
                        .setText(
                            R.string.save_expense
                        )

                    viewModel.resetStatus()
                }
            }

        viewModel.deleteStatus
            .observe(this) { isDeleted ->

                when (isDeleted) {

                    true -> {

                        Toast.makeText(
                            this,
                            "Expense deleted successfully",
                            Toast.LENGTH_SHORT
                        ).show()

                        /*
                         * If the expense currently being edited
                         * was deleted, leave edit mode.
                         */
                        isEditMode = false
                        selectedExpense = null

                        binding.btnManualSave
                            .setText(
                                R.string.save_expense
                            )

                        viewModel.resetStatus()
                    }

                    false -> {

                        viewModel.resetStatus()
                    }

                    null -> Unit
                }
            }

        // -----------------------------------------------------
        // OCR RESULTS
        // -----------------------------------------------------

        viewModel.detectedProductName
            .observe(this) { name ->

                name?.let {

                    binding.etOcrMerchant
                        .setText(it)
                }
            }

        viewModel.detectedAmount
            .observe(this) { amount ->

                amount?.let {

                    binding.etOcrAmount
                        .setText(
                            it.toString()
                        )
                }
            }

        viewModel.detectedDate
            .observe(this) { date ->

                date?.let {

                    selectedOcrDateMillis =
                        it

                    updateOcrDateLabel(
                        it
                    )
                }
            }

    }

    // =========================================================
    // MANUAL SAVE
    // =========================================================

    private fun saveExpense() {

        if (isReadOnly) {
            return
        }

        /*
         * Defensive safeguard.
         *
         * setupListeners() already checks this, but keep the same rule
         * inside the save method so a future caller cannot bypass it.
         */
        if (!requireActiveAllowance()) {
            return
        }

        val productName =
            binding.etProductName
                .text
                .toString()
                .trim()

        val amountText =
            binding.etAmount
                .text
                .toString()
                .trim()

        val category =
            binding.actvCategory
                .text
                .toString()
                .trim()

        val subcategory =
            binding.actvSubcategory
                .text
                .toString()
                .trim()

        val note =
            binding.etNote
                .text
                .toString()
                .trim()

        // -----------------------------------------------------
        // REQUIRED FIELD VALIDATION
        // -----------------------------------------------------

        if (
            productName.isBlank() ||
            amountText.isBlank() ||
            category.isBlank() ||
            subcategory.isBlank()
        ) {

            Toast.makeText(
                this,
                "Please complete required fields",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        // -----------------------------------------------------
        // SAFE AMOUNT VALIDATION
        // -----------------------------------------------------

        val amount =
            amountText.toDoubleOrNull()

        if (
            amount == null ||
            !amount.isFinite() ||
            amount <= 0.0
        ) {

            Toast.makeText(
                this,
                "Please enter a valid amount greater than zero",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        if (category !in categories) {

            Toast.makeText(
                this,
                "Please select a valid category",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        if (
            !isValidSubcategory(
                category,
                subcategory
            )
        ) {

            Toast.makeText(
                this,
                "Please select a valid subcategory",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val userId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (userId.isNullOrBlank()) {

            Toast.makeText(
                this,
                "User not logged in",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        /*
         * Disable only after all local validation succeeds.
         */
        binding.btnManualSave.isEnabled =
            false

        val currentTime =
            System.currentTimeMillis()

        val expense =
            ExpenseEntity(

                expenseId =
                    UUID.randomUUID()
                        .toString(),

                userId =
                    userId,

                productName =
                    productName,

                amount =
                    amount,

                category =
                    category,

                subcategory =
                    subcategory,

                note =
                    note,

                receiptImageUrl =
                    "",

                riskLevel =
                    "Low",

                isSynced =
                    false,

                isUpdated =
                    false,

                isDeleted =
                    false,

                createdAt =
                    currentTime,

                expenseDate =
                    selectedDateMillis
            )

        viewModel.saveExpense(
            expense
        )
    }

    // =========================================================
    // MANUAL UPDATE
    // =========================================================

    private fun updateExpense() {

        if (isReadOnly) {
            return
        }

        val oldExpense =
            selectedExpense
                ?: return

        /*
         * Final safeguard: historical expenses from completed cycles
         * must never be updated, even if edit mode was entered from
         * a stale Intent before the cycle state refreshed.
         */
        if (!isExpenseModifiable(oldExpense)) {

            Toast.makeText(
                this,
                "This expense belongs to a completed allowance cycle and can no longer be edited.",
                Toast.LENGTH_SHORT
            ).show()

            clearForm()

            isEditMode =
                false

            selectedExpense =
                null

            binding.btnManualSave
                .setText(
                    R.string.save_expense
                )

            return
        }

        val currentUid =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        /*
         * Extra Activity-level ownership protection.
         */
        if (
            currentUid.isNullOrBlank() ||
            oldExpense.userId != currentUid
        ) {

            Toast.makeText(
                this,
                "You cannot modify this expense",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val productName =
            binding.etProductName
                .text
                .toString()
                .trim()

        val amountText =
            binding.etAmount
                .text
                .toString()
                .trim()

        val category =
            binding.actvCategory
                .text
                .toString()
                .trim()

        val subcategory =
            binding.actvSubcategory
                .text
                .toString()
                .trim()

        val note =
            binding.etNote
                .text
                .toString()
                .trim()

        if (
            productName.isBlank() ||
            amountText.isBlank() ||
            category.isBlank() ||
            subcategory.isBlank()
        ) {

            Toast.makeText(
                this,
                "Please complete required fields",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val amount =
            amountText.toDoubleOrNull()

        if (
            amount == null ||
            !amount.isFinite() ||
            amount <= 0.0
        ) {

            Toast.makeText(
                this,
                "Please enter a valid amount greater than zero",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        if (category !in categories) {

            Toast.makeText(
                this,
                "Please select a valid category",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        if (
            !isValidSubcategory(
                category,
                subcategory
            )
        ) {

            Toast.makeText(
                this,
                "Please select a valid subcategory",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        binding.btnManualSave.isEnabled =
            false

        /*
         * copy() intentionally preserves:
         *
         * expenseId
         * userId
         * createdAt
         * receiptImageUrl
         * riskLevel
         *
         * Repository will manage synchronization flags.
         */
        val updatedExpense =
            oldExpense.copy(

                productName =
                    productName,

                amount =
                    amount,

                category =
                    category,

                subcategory =
                    subcategory,

                note =
                    note,

                expenseDate =
                    selectedDateMillis
            )

        viewModel.updateExpense(
            updatedExpense
        )
    }

    // =========================================================
    // OCR SAVE
    // =========================================================

    private fun saveOcrExpense() {

        if (isReadOnly) {
            return
        }

        /*
         * Defensive safeguard.
         *
         * OCR expenses must never be saved unless the user currently
         * has an active allowance cycle.
         */
        if (!requireActiveAllowance()) {
            return
        }

        // An OCR receipt must belong to the active allowance cycle.
        // Compare whole calendar days, consistent with ExpenseRepository,
        // so a valid receipt on the first/last day is not rejected.
        val activeAllowance = getActiveAllowance() ?: return
        val cycleStart = Calendar.getInstance().apply {
            timeInMillis = activeAllowance.cycleStartDate
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
        val cycleEnd = Calendar.getInstance().apply {
            timeInMillis = activeAllowance.cycleEndDate
            set(Calendar.HOUR_OF_DAY, 23)
            set(Calendar.MINUTE, 59)
            set(Calendar.SECOND, 59)
            set(Calendar.MILLISECOND, 999)
        }.timeInMillis

        if (selectedOcrDateMillis !in cycleStart..cycleEnd) {
            val formatter = SimpleDateFormat("MMM dd, yyyy", Locale.getDefault())
            AlertDialog.Builder(this)
                .setTitle("Receipt Date Outside Allowance Cycle")
                .setMessage(
                    "The receipt date (${formatter.format(Date(selectedOcrDateMillis))}) " +
                            "is outside your current allowance cycle " +
                            "(${formatter.format(Date(cycleStart))} – ${formatter.format(Date(cycleEnd))}). " +
                            "This receipt will not be saved. Please review the receipt date."
                )
                .setPositiveButton("OK", null)
                .show()
            return
        }

        val merchant =
            binding.etOcrMerchant.text
                ?.toString()
                ?.trim()
                .orEmpty()
                .ifBlank {
                    "Receipt Purchase"
                }

        val reviewedItems =
            ocrItemAdapter.getItems()

        if (reviewedItems.isEmpty()) {

            Toast.makeText(
                this,
                getString(R.string.no_receipt_expense_to_save),
                Toast.LENGTH_LONG
            ).show()

            return
        }

        val invalidItemIndex =
            reviewedItems.indexOfFirst { item ->

                item.productName.isBlank() ||
                        item.amount <= 0.0 ||
                        !item.amount.isFinite() ||
                        item.category !in categories ||
                        !isValidSubcategory(
                            item.category,
                            item.subcategory
                        )
            }

        if (invalidItemIndex >= 0) {

            Toast.makeText(
                this,
                getString(R.string.review_expense_validation_error, invalidItemIndex + 1),
                Toast.LENGTH_LONG
            ).show()

            return
        }

        val itemsTotal =
            reviewedItems.sumOf {
                it.amount
            }

        /*
         * OCR receipt total is an assisted suggestion only.
         * If OCR missed the total, use the sum of reviewed items.
         * Do not block saving just because OCR total and item sum differ.
         */
        val enteredReceiptTotal =
            binding.etOcrAmount.text
                ?.toString()
                ?.trim()
                ?.toDoubleOrNull()
                ?.takeIf {
                    it.isFinite() &&
                            it > 0.0
                }

        if (enteredReceiptTotal == null) {

            binding.etOcrAmount.setText(
                String.format(
                    Locale.US,
                    "%.2f",
                    itemsTotal
                )
            )
        }

        val effectiveReceiptTotal =
            enteredReceiptTotal
                ?: itemsTotal

        val userId =
            FirebaseAuth
                .getInstance()
                .currentUser
                ?.uid

        if (userId.isNullOrBlank()) {

            Toast.makeText(
                this,
                "User not logged in",
                Toast.LENGTH_SHORT
            ).show()

            return
        }

        val currentTime =
            System.currentTimeMillis()

        val expenses =
            reviewedItems.mapIndexed { index, item ->

                ExpenseEntity(
                    expenseId =
                        UUID.randomUUID().toString(),

                    userId =
                        userId,

                    productName =
                        item.productName.trim(),

                    amount =
                        item.amount,

                    category =
                        item.category,

                    subcategory =
                        item.subcategory,

                    note =
                        buildString {
                            append(
                                "Receipt from $merchant"
                            )

                            if (
                                reviewedItems.size > 1
                            ) {
                                append(
                                    getString(
                                        R.string.expense_item_count_format,
                                        index + 1,
                                        reviewedItems.size
                                    )
                                )
                            }

                            append(
                                getString(
                                    R.string.receipt_total_format,
                                    effectiveReceiptTotal
                                )
                            )
                        },

                    receiptImageUrl =
                        "",

                    riskLevel =
                        "Low",

                    isSynced =
                        false,

                    isUpdated =
                        false,

                    isDeleted =
                        false,

                    createdAt =
                        currentTime + index,

                    expenseDate =
                        selectedOcrDateMillis
                )
            }

        pendingReceiptBatchSave =
            true

        pendingReceiptBatchCount =
            expenses.size

        binding.btnConfirmScan.isEnabled =
            false

        viewModel.saveReceiptExpenses(
            expenses
        )
    }


    // =========================================================
    // RECEIPT IMAGE CONTROLS
    // =========================================================

    private fun setupReceiptImageControls() {

        binding.btnRemoveReceiptImage
            .setOnClickListener {

                clearReceiptScanState(
                    clearImage = true
                )
            }
    }


    private fun showSelectedReceiptImage(
        uri: Uri
    ) {

        binding.ivReceipt.setPadding(
            0,
            0,
            0,
            0
        )

        binding.ivReceipt.setImageURI(
            uri
        )

        binding.btnRemoveReceiptImage.visibility =
            View.VISIBLE

        binding.btnScan.text =
            "Scan Again"
    }


    private fun clearReceiptScanState(
        clearImage: Boolean
    ) {

        parsedReceiptRawText =
            ""

        clearDetectedReceiptItems()

        binding.etOcrMerchant
            .text
            ?.clear()

        binding.etOcrAmount
            .text
            ?.clear()

        selectedOcrDateMillis =
            System.currentTimeMillis()

        updateOcrDateLabel(
            selectedOcrDateMillis
        )

        viewModel.clearOCRResults()

        binding.progressBar.visibility =
            View.GONE

        binding.progressScan.visibility =
            View.GONE

        binding.btnConfirmScan.isEnabled =
            false

        if (clearImage) {

            photoUri =
                null

            binding.ivReceipt.setImageResource(
                R.drawable.ic_receipt
            )

            binding.ivReceipt.setPadding(
                20,
                20,
                20,
                20
            )

            binding.btnRemoveReceiptImage.visibility =
                View.GONE

            binding.btnScan.text =
                "Scan Receipt"
        }
    }


    private fun showReceiptRejectedDialog(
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
            .setNegativeButton(
                "Cancel"
            ) { dialog, _ ->

                dialog.dismiss()
            }
            .setPositiveButton(
                "Scan Again"
            ) { _, _ ->

                clearReceiptScanState(
                    clearImage = true
                )

                binding.btnScan.performClick()
            }
            .show()
    }


    // =========================================================
    // OCR PROCESSING
    // =========================================================

    private fun processReceiptImage(
        uri: Uri
    ) {

        /*
         * Clear the previous structured receipt preview before
         * processing a newly selected/captured receipt.
         */

        parsedReceiptRawText =
            ""

        clearDetectedReceiptItems()

        binding.progressBar.visibility =
            View.VISIBLE

        ocrManager.scanReceipt(

            context = this,

            imageUri = uri,

            onResult = { text ->

                binding.progressBar.visibility =
                    View.GONE

                parseReceiptText(
                    text
                )
            },

            onError = { error ->

                binding.progressBar.visibility =
                    View.GONE

                binding.progressScan.visibility =
                    View.GONE

                /*
                 * Never allow a rejected image to proceed to saving.
                 */
                binding.btnConfirmScan.isEnabled =
                    false

                parsedReceiptRawText =
                    ""

                clearDetectedReceiptItems()

                when (error) {

                    is HumanImageDetectedException -> {

                        showReceiptRejectedDialog(
                            title =
                                "Receipt Required",
                            message =
                                "A person was detected in the image. " +
                                        "Finora only scans receipts. " +
                                        "Please take or select a clear photo of a receipt."
                        )
                    }

                    else -> {

                        Toast.makeText(
                            this,
                            "Scan failed: ${error.message}",
                            Toast.LENGTH_SHORT
                        ).show()
                    }
                }
            }
        )
    }

    // =========================================================
    // OCR TEXT PARSING
    // =========================================================

    private fun parseReceiptText(
        text: String
    ) {

        if (text.isBlank()) {

            Toast.makeText(
                this,
                "No text detected in receipt",
                Toast.LENGTH_SHORT
            ).show()

            clearDetectedReceiptItems()
            return
        }

        val parsedReceipt =
            ReceiptParser.parse(
                text
            )

        val receiptValidation =
            ReceiptParser.validateReceipt(
                rawText = text,
                parsedReceipt = parsedReceipt
            )

        android.util.Log.d(
            "FINORA_RECEIPT_VALIDATION",
            "valid=${receiptValidation.isValid}, " +
                    "score=${receiptValidation.score}, " +
                    "lines=${receiptValidation.readableLineCount}, " +
                    "amounts=${receiptValidation.monetaryValueCount}, " +
                    "keywords=${receiptValidation.receiptKeywordHits}"
        )

        if (!receiptValidation.isValid) {

            parsedReceiptRawText =
                ""

            clearDetectedReceiptItems()

            /*
             * Clear any values left from a previous successful scan.
             * Keep the captured image visible so the user can understand
             * which image was rejected.
             */
            binding.etOcrMerchant
                .text
                ?.clear()

            binding.etOcrAmount
                .text
                ?.clear()

            viewModel.clearOCRResults()

            binding.progressScan.visibility =
                View.GONE

            binding.btnConfirmScan.isEnabled =
                false

            showReceiptRejectedDialog(
                title =
                    "Receipt Not Detected",
                message =
                    "The selected image does not appear to be a valid receipt. " +
                            "Please scan a clear and readable receipt."
            )

            return
        }

        /*
         * Only validated receipt text is allowed to continue to
         * parsing/classification/saving.
         */
        parsedReceiptRawText =
            text

        val merchant =
            parsedReceipt.merchant
                .ifBlank {
                    "Receipt Purchase"
                }

        viewModel.detectedProductName.value =
            merchant

        /*
         * Prefer parser total.
         * If no reliable total was found but item prices were extracted,
         * use the sum of item prices as a fallback.
         */
        val parsedItemsTotal =
            parsedReceipt.items
                .sumOf {
                    it.price
                }
                .takeIf {
                    it.isFinite() &&
                            it > 0.0
                }

        val resolvedReceiptTotal =
            parsedReceipt.total
                ?.takeIf {
                    it.isFinite() &&
                            it > 0.0
                }
                ?: parsedItemsTotal

        if (resolvedReceiptTotal != null) {

            viewModel.detectedAmount.value =
                resolvedReceiptTotal

        } else {

            binding.etOcrAmount
                .setText("")
        }

        val detectedDate =
            parsedReceipt.dateMillis

        viewModel.detectedDate.value =
            detectedDate

        if (detectedDate == null) {

            selectedOcrDateMillis =
                System.currentTimeMillis()

            updateOcrDateLabel(
                selectedOcrDateMillis
            )
        }

        val reviewItems =
            when {

                parsedReceipt.items.isNotEmpty() -> {

                    parsedReceipt.items
                        .map { item ->

                            OcrExpenseItem(
                                productName =
                                    item.name,

                                amount =
                                    item.price
                            )
                        }
                }

                resolvedReceiptTotal != null -> {

                    listOf(
                        OcrExpenseItem(
                            productName =
                                merchant,

                            amount =
                                resolvedReceiptTotal
                        )
                    )
                }

                else -> {

                    listOf(
                        OcrExpenseItem(
                            productName =
                                merchant,

                            amount =
                                0.0
                        )
                    )
                }
            }

        binding.layoutDetectedItems.visibility =
            View.VISIBLE

        ocrItemAdapter.submitItems(
            reviewItems
        )

        updateReceiptTotals(
            reviewItems
        )

        classifyDetectedReceiptItems(
            merchant =
                merchant,

            items =
                reviewItems
        )

        Toast.makeText(
            this,
            if (resolvedReceiptTotal != null) {
                getString(R.string.receipt_scanned_review_msg)
            } else {
                getString(R.string.receipt_unclear_total_msg)
            },
            Toast.LENGTH_LONG
        ).show()
    }


    // =========================================================
    // OCR ITEM-LEVEL CLASSIFICATION
    // =========================================================

    private fun classifyDetectedReceiptItems(
        merchant: String,
        items: List<OcrExpenseItem>
    ) {

        if (
            isReadOnly ||
            items.isEmpty()
        ) {
            return
        }

        /*
         * IMPORTANT:
         * Do not keep the OCR screen/save button waiting on the network.
         *
         * 1. Apply the local weighted-keyword fallback immediately.
         * 2. Re-enable Save immediately.
         * 3. Try the TF-IDF + Logistic Regression API only as a short,
         *    best-effort enhancement.
         */
        val locallyClassifiedItems =
            items.map { item ->

                if (item.productName.isBlank()) {

                    item

                } else {

                    val localSuggestion =
                        ExpenseCategoryClassifier
                            .classify(
                                productName =
                                    item.productName,

                                note =
                                    merchant,

                                ocrText =
                                    parsedReceiptRawText
                            )

                    if (
                        localSuggestion.category in categories &&
                        isValidSubcategory(
                            localSuggestion.category,
                            localSuggestion.subcategory
                        )
                    ) {

                        item.copy(
                            category =
                                localSuggestion.category,

                            subcategory =
                                localSuggestion.subcategory
                        )

                    } else {

                        item
                    }
                }
            }

        ocrItemAdapter.submitItems(
            locallyClassifiedItems
        )

        updateReceiptTotals(
            locallyClassifiedItems
        )

        binding.progressScan.visibility =
            View.GONE

        binding.btnConfirmScan.isEnabled =
            true

        /*
         * Remote ML enhancement.
         *
         * This no longer controls loading state or Save availability.
         * A slow/unreachable Render API therefore cannot trap the user
         * on a loading screen.
         */
        lifecycleScope.launch {

            val remotelyClassifiedItems =
                locallyClassifiedItems.map { item ->

                    if (item.productName.isBlank()) {

                        item

                    } else {

                        val remoteSuggestion =
                            withTimeoutOrNull(
                                5_000L
                            ) {

                                try {

                                    classificationRepository
                                        .classifyExpense(
                                            productName =
                                                item.productName,

                                            note =
                                                merchant,

                                            ocrText =
                                                parsedReceiptRawText
                                        )

                                } catch (
                                    exception: Exception
                                ) {

                                    android.util.Log.w(
                                        "FINORA_OCR_CLASSIFY",
                                        "Remote OCR classification failed. Keeping local suggestion.",
                                        exception
                                    )

                                    null
                                }
                            }

                        if (
                            remoteSuggestion != null &&
                            remoteSuggestion.category in categories &&
                            isValidSubcategory(
                                remoteSuggestion.category,
                                remoteSuggestion.subcategory
                            )
                        ) {

                            item.copy(
                                category =
                                    remoteSuggestion.category,

                                subcategory =
                                    remoteSuggestion.subcategory
                            )

                        } else {

                            item
                        }
                    }
                }

            /*
             * Only refresh the suggestions if the user has not started
             * saving yet. Never overwrite a batch while Save is running.
             */
            if (
                binding.btnConfirmScan.isEnabled &&
                !pendingReceiptBatchSave
            ) {

                ocrItemAdapter.submitItems(
                    remotelyClassifiedItems
                )

                updateReceiptTotals(
                    remotelyClassifiedItems
                )
            }
        }
    }


    // =========================================================
    // OCR TOTAL VALIDATION UI
    // =========================================================

    private fun updateReceiptTotals(
        items: List<OcrExpenseItem>
    ) {

        val itemsTotal =
            items.sumOf { it.amount }

        val receiptTotal =
            binding.etOcrAmount.text
                .toString()
                .trim()
                .toDoubleOrNull()

        binding.tvDetectedItemsTotal.text =
            String.format(
                Locale.getDefault(),
                "₱%,.2f",
                itemsTotal
            )

        binding.tvReceiptTotalSummary.text =
            if (
                receiptTotal != null &&
                receiptTotal.isFinite() &&
                receiptTotal > 0.0
            ) {
                String.format(
                    Locale.getDefault(),
                    "₱%,.2f",
                    receiptTotal
                )
            } else {
                "—"
            }

        if (
            receiptTotal == null ||
            !receiptTotal.isFinite() ||
            receiptTotal <= 0.0
        ) {
            binding.tvReceiptMatchStatus.text =
                getString(R.string.enter_receipt_total_msg)
            return
        }

        val difference =
            itemsTotal - receiptTotal

        if (
            kotlin.math.abs(difference) <=
            receiptAmountTolerance
        ) {

            binding.tvReceiptMatchStatus.text =
                getString(R.string.expense_match_success)

        } else {

            val formattedDifference =
                String.format(
                    Locale.getDefault(),
                    "₱%,.2f",
                    kotlin.math.abs(difference)
                )

            binding.tvReceiptMatchStatus.text =
                if (difference < 0.0) {
                    getString(R.string.expenses_short_error, formattedDifference)
                } else {
                    getString(R.string.expenses_exceed_error, formattedDifference)
                }
        }
    }


    private fun clearDetectedReceiptItems() {

        if (::ocrItemAdapter.isInitialized) {
            ocrItemAdapter.submitItems(
                emptyList()
            )
        }

        binding.layoutDetectedItems.visibility =
            View.GONE

        binding.tvDetectedItemsTotal.text =
            "₱0.00"

        binding.tvReceiptTotalSummary.text =
            "₱0.00"

        binding.tvReceiptMatchStatus.text =
            "Review receipt totals."
    }


    // =========================================================
    // CATEGORY VALIDATION
    // =========================================================

    private fun isValidSubcategory(
        category: String,
        subcategory: String
    ): Boolean {

        return when (category) {

            "Essential" ->
                subcategory in
                        essentialSubcategories

            "Non-Essential" ->
                subcategory in
                        nonEssentialSubcategories

            else ->
                false
        }
    }

    // =========================================================
    // CLEAR FORM
    // =========================================================

    private fun clearForm() {

        // Manual fields

        binding.etProductName
            .text
            ?.clear()

        binding.etAmount
            .text
            ?.clear()

        binding.etNote
            .text
            ?.clear()

        binding.actvCategory
            .setText(
                "",
                false
            )

        binding.actvSubcategory
            .setText(
                "",
                false
            )

        selectedDateMillis =
            System.currentTimeMillis()

        updateDateLabel(
            selectedDateMillis
        )

        // OCR fields

        binding.etOcrMerchant
            .text
            ?.clear()

        binding.etOcrAmount
            .text
            ?.clear()

        selectedOcrDateMillis =
            System.currentTimeMillis()

        updateOcrDateLabel(
            selectedOcrDateMillis
        )

        binding.ivReceipt
            .setImageResource(
                R.drawable.ic_receipt
            )

        photoUri =
            null

        parsedReceiptRawText =
            ""

        clearDetectedReceiptItems()

        manualClassificationJob?.cancel()
        lastManualClassificationText = ""

        viewModel.clearOCRResults()
    }
}
