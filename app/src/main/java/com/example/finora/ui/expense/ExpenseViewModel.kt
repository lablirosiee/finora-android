package com.example.finora.ui.expense

import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.switchMap
import androidx.lifecycle.viewModelScope
import com.example.finora.data.local.ExpenseEntity
import com.example.finora.data.repository.ExpenseRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class ExpenseViewModel(
    private val repository: ExpenseRepository
) : ViewModel() {

    /*
     * Stores the ID of the user whose expenses are currently displayed.
     *
     * For a normal Student or Provider personal account, this contains
     * the authenticated user's ID.
     *
     * For provider monitoring, this may contain the linked student's ID.
     */
    private val _userId =
        MutableLiveData<String>()

    val currentUserId: LiveData<String>
        get() = _userId

    /**
     * Automatically observes the expenses associated with the currently
     * selected user.
     *
     * switchMap stops observing the previous user's expenses whenever
     * another user ID is loaded. This prevents expense information from
     * different users from being mixed.
     */
    val expenses: LiveData<List<ExpenseEntity>> =
        _userId.switchMap { userId ->
            repository.getExpensesByUser(userId)
        }

    /*
     * ExpenseActivity intentionally performs Current Cycle vs History
     * presentation filtering on top of this complete Room-backed list.
     *
     * Keeping this LiveData unfiltered preserves full expense history for:
     * - edit/delete lookup
     * - Analytics
     * - historical review
     * - allowance-cycle transitions
     */
    private val _loading =
        MutableLiveData(false)

    val loading: LiveData<Boolean>
        get() = _loading

    private val _errorMessage =
        MutableLiveData<String?>(null)

    val errorMessage: LiveData<String?>
        get() = _errorMessage

    /**
     * Used only for successful or failed save/update operations.
     *
     * Delete operations are intentionally excluded because
     * ExpenseActivity currently uses this value to clear the form
     * and display "Expense saved" or "Expense updated".
     */
    private val _operationStatus =
        MutableLiveData<Boolean?>(null)

    val operationStatus: LiveData<Boolean?>
        get() = _operationStatus

    /*
     * Optional status specifically for deletion.
     *
     * This can be observed in ExpenseActivity later if you want the
     * deletion success message to appear only after the repository
     * confirms that deletion was successful.
     */
    private val _deleteStatus =
        MutableLiveData<Boolean?>(null)

    val deleteStatus: LiveData<Boolean?>
        get() = _deleteStatus

    // -----------------------------------------------------------------
    // OCR result fields
    // -----------------------------------------------------------------

    /**
     * Detected name from the scanned receipt.
     */
    val detectedProductName =
        MutableLiveData<String?>(null)

    /**
     * Detected total amount from the scanned receipt.
     */
    val detectedAmount =
        MutableLiveData<Double?>(null)

    /**
     * Detected transaction date represented in milliseconds.
     */
    val detectedDate =
        MutableLiveData<Long?>(null)

    /**
     * AI-detected main category, such as Essential or Non-Essential.
     */
    val detectedCategory =
        MutableLiveData<String?>(null)

    /**
     * Loads the expenses belonging to the provided user.
     *
     * This updates the Room LiveData source and attempts to retrieve
     * the latest expense records from Firestore.
     */
    fun loadExpenses(userId: String) {
        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {
            _errorMessage.value =
                "Unable to load expenses because the user ID is missing."

            return
        }

        val isDifferentUser =
            _userId.value != normalizedUserId

        if (isDifferentUser) {
            _userId.value =
                normalizedUserId
        }

        /*
         * Fetch remote records even when the same user is loaded again.
         * This allows Activity recreation or manual reload operations
         * to retrieve the latest cloud data.
         */
        fetchRemoteExpenses(normalizedUserId)
    }

    /**
     * Retrieves the user's expense records from Firestore and allows
     * the repository to update the local Room database.
     */
    fun fetchRemoteExpenses(userId: String) {
        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {
            _errorMessage.value =
                "Unable to fetch expenses because the user ID is missing."

            return
        }

        viewModelScope.launch {
            _loading.value = true

            try {
                repository.fetchExpensesFromRemote(
                    normalizedUserId
                )
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _errorMessage.value =
                    buildErrorMessage(
                        prefix = "Failed to fetch remote expenses",
                        exception = exception
                    )
            } finally {
                _loading.value = false
            }
        }
    }

    /**
     * Saves a newly created expense.
     */
    fun saveExpense(expense: ExpenseEntity) {
        if (!isExpenseValid(expense)) {
            _operationStatus.value = false

            return
        }

        viewModelScope.launch {
            _loading.value = true
            _operationStatus.value = null
            _errorMessage.value = null

            try {
                repository.saveExpense(expense)

                _operationStatus.value = true
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _errorMessage.value =
                    buildErrorMessage(
                        prefix = "Failed to save expense",
                        exception = exception
                    )

                _operationStatus.value = false
            } finally {
                _loading.value = false
            }
        }
    }


    /**
     * Saves all reviewed OCR receipt items as one batch operation.
     *
     * The repository performs the Room transaction and allowance deduction
     * atomically so the Activity receives only one success/failure result.
     */
    fun saveReceiptExpenses(
        expenses: List<ExpenseEntity>
    ) {

        if (expenses.isEmpty()) {

            _errorMessage.value =
                "No receipt expenses are available to save."

            _operationStatus.value =
                false

            return
        }

        val invalidExpense =
            expenses.firstOrNull {
                !isExpenseValid(it)
            }

        if (invalidExpense != null) {

            _operationStatus.value =
                false

            return
        }

        val userIds =
            expenses
                .map {
                    it.userId.trim()
                }
                .distinct()

        if (
            userIds.size != 1 ||
            userIds.first().isBlank()
        ) {

            _errorMessage.value =
                "All receipt expenses must belong to the same user."

            _operationStatus.value =
                false

            return
        }

        viewModelScope.launch {

            _loading.value =
                true

            _operationStatus.value =
                null

            _errorMessage.value =
                null

            try {

                repository.saveReceiptExpenses(
                    expenses
                )

                _operationStatus.value =
                    true

            } catch (exception: CancellationException) {

                throw exception

            } catch (exception: Exception) {

                _errorMessage.value =
                    buildErrorMessage(
                        prefix =
                            "Failed to save receipt expenses",
                        exception =
                            exception
                    )

                _operationStatus.value =
                    false

            } finally {

                _loading.value =
                    false
            }
        }
    }


    /**
     * Updates an existing expense.
     */
    fun updateExpense(expense: ExpenseEntity) {
        if (expense.expenseId.isBlank()) {
            _errorMessage.value =
                "Unable to update the expense because its ID is missing."

            _operationStatus.value = false

            return
        }

        if (!isExpenseValid(expense)) {
            _operationStatus.value = false

            return
        }

        viewModelScope.launch {
            _loading.value = true
            _operationStatus.value = null
            _errorMessage.value = null

            try {
                repository.updateExpense(expense)

                _operationStatus.value = true
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _errorMessage.value =
                    buildErrorMessage(
                        prefix = "Failed to update expense",
                        exception = exception
                    )

                _operationStatus.value = false
            } finally {
                _loading.value = false
            }
        }
    }

    /**
     * Deletes an expense.
     *
     * This uses deleteStatus instead of operationStatus so a deletion
     * does not accidentally trigger the save/update success behavior
     * inside ExpenseActivity.
     */
    fun deleteExpense(expense: ExpenseEntity) {
        if (expense.expenseId.isBlank()) {
            _errorMessage.value =
                "Unable to delete the expense because its ID is missing."

            _deleteStatus.value = false
            return
        }

        viewModelScope.launch {
            _loading.value = true
            _deleteStatus.value = null
            _errorMessage.value = null

            try {
                repository.deleteExpense(expense)

                _deleteStatus.value = true
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _errorMessage.value =
                    "Failed to delete expense: ${e.message ?: "Unknown error"}"

                _deleteStatus.value = false
            } finally {
                _loading.value = false
            }
        }
    }
    /**
     * Synchronizes locally stored expenses with Firestore.
     */
    fun syncExpenses() {
        val userId =
            _userId.value

        if (userId.isNullOrBlank()) {
            _errorMessage.value =
                "Unable to synchronize because no user is currently loaded."

            return
        }

        viewModelScope.launch {
            _loading.value = true
            _errorMessage.value = null

            try {
                repository.syncExpenses(userId)
            } catch (exception: CancellationException) {
                throw exception
            } catch (exception: Exception) {
                _errorMessage.value =
                    buildErrorMessage(
                        prefix = "Expense synchronization failed",
                        exception = exception
                    )
            } finally {
                _loading.value = false
            }
        }
    }

    /**
     * Clears all values extracted from the previous receipt scan.
     */
    fun clearOCRResults() {
        detectedProductName.value = null
        detectedAmount.value = null
        detectedDate.value = null
        detectedCategory.value = null
    }

    /**
     * Clears save/update, delete, and error states after the Activity
     * has handled them.
     */
    fun resetStatus() {
        _operationStatus.value = null
        _deleteStatus.value = null
        _errorMessage.value = null
    }

    /**
     * Clears only the displayed error message.
     */
    fun clearErrorMessage() {
        _errorMessage.value = null
    }

    /**
     * Performs basic defensive validation before sending an expense
     * to the repository.
     */
    private fun isExpenseValid(
        expense: ExpenseEntity
    ): Boolean {
        return when {
            expense.expenseId.isBlank() -> {
                _errorMessage.value =
                    "Unable to save the expense because its ID is missing."
                false
            }

            expense.userId.isBlank() -> {
                _errorMessage.value =
                    "Unable to save the expense because the user ID is missing."

                false
            }

            expense.productName.isBlank() -> {
                _errorMessage.value =
                    "Expense name is required."

                false
            }

            !expense.amount.isFinite() || expense.amount <= 0.0 -> {
                _errorMessage.value =
                    "Expense amount must be greater than zero."

                false
            }

            expense.category.isBlank() -> {
                _errorMessage.value =
                    "Expense category is required."

                false
            }

            expense.subcategory.isBlank() -> {
                _errorMessage.value =
                    "Expense subcategory is required."

                false
            }

            expense.expenseDate <= 0L -> {
                _errorMessage.value =
                    "A valid expense date is required."

                false
            }

            else -> true
        }
    }

    /**
     * Produces a user-friendly message without displaying the word
     * "null" when an exception does not contain a message.
     */
    private fun buildErrorMessage(
        prefix: String,
        exception: Exception
    ): String {
        val details =
            exception.message
                ?.takeIf { it.isNotBlank() }
                ?: "An unexpected error occurred."

        return "$prefix: $details"
    }
}
