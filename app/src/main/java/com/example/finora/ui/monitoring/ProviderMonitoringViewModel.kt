package com.example.finora.ui.monitoring

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.finora.data.model.LinkRequest
import com.example.finora.data.model.MonitoringSummary
import com.example.finora.data.model.User
import com.example.finora.data.repository.MonitoringRepository
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import kotlinx.coroutines.launch
import java.util.Locale

class ProviderMonitoringViewModel(
    private val repository: MonitoringRepository = MonitoringRepository()
) : ViewModel() {

    companion object {
        private const val SEARCH_TAG = "SEARCH_DEBUG"
        private const val LINK_TAG = "LINK_REQUEST_DEBUG"
    }

    private val auth = FirebaseAuth.getInstance()

    private val firestore =
        FirebaseFirestore.getInstance()

    /*
     * One Firestore listener per linked Student allowance document.
     * This keeps the My Students cards synchronized even while the
     * Provider remains on ProviderMonitoringActivity.
     */
    private val linkedStudentAllowanceListeners =
        mutableMapOf<String, ListenerRegistration>()

    /*
     * Prevent an older fetchLinkedStudents() request from overwriting
     * a newer refresh when onCreate/onResume/realtime updates overlap.
     */
    private var linkedStudentsFetchVersion: Long =
        0L

    private val _summary = MutableLiveData<MonitoringSummary?>()
    val summary: LiveData<MonitoringSummary?> = _summary

    /*
     * General loading state used by the existing Activity.
     * Search is not blocked when another operation is loading.
     */
    private val _loading = MutableLiveData(false)
    val loading: LiveData<Boolean> = _loading

    private val _error = MutableLiveData<String?>()
    val error: LiveData<String?> = _error

    private val _searchResults = MutableLiveData<List<User>?>()
    val searchResults: LiveData<List<User>?> = _searchResults

    private val _pendingRequests =
        MutableLiveData<List<LinkRequest>>(emptyList())
    val pendingRequests: LiveData<List<LinkRequest>> = _pendingRequests

    private val _linkedStudentsUI =
        MutableLiveData<List<LinkedStudentUIModel>>(emptyList())
    val linkedStudentsUI: LiveData<List<LinkedStudentUIModel>> =
        _linkedStudentsUI

    private val _toastMessage = MutableLiveData<String?>()
    val toastMessage: LiveData<String?> = _toastMessage

    fun loadStudentSummary(studentId: String) {
        if (studentId.isBlank()) {
            _error.value = "Invalid student account."
            return
        }

        _loading.value = true
        _error.value = null

        viewModelScope.launch {
            try {
                repository.getStudentMonitoringSummary(studentId)
                    .onSuccess { result ->
                        _summary.value = result
                        _error.value = null
                    }
                    .onFailure { throwable ->
                        _error.value =
                            throwable.message
                                ?: "Failed to load student summary."
                    }
            } catch (e: Exception) {
                _error.value =
                    e.message ?: "Unexpected error while loading the summary."
            } finally {
                _loading.value = false
            }
        }
    }

    // =========================================================
    // PROVIDER SET STUDENT ALLOWANCE
    // =========================================================

    fun setStudentAllowance(
        studentId: String,
        amount: Double,
        cycle: String
    ) {

        if (studentId.isBlank()) {
            _error.value = "Invalid student account."
            return
        }

        if (
            !amount.isFinite() ||
            amount <= 0.0
        ) {
            _error.value =
                "Allowance amount must be greater than zero."
            return
        }

        if (_loading.value == true) {
            return
        }

        _loading.value = true
        _error.value = null

        viewModelScope.launch {

            try {

                repository
                    .setStudentAllowanceByProvider(
                        studentId = studentId,
                        amount = amount,
                        cycle = cycle
                    )
                    .onSuccess {

                        _toastMessage.value =
                            "Allowance assigned successfully."

                        repository
                            .getStudentMonitoringSummary(
                                studentId
                            )
                            .onSuccess { refreshed ->
                                _summary.value = refreshed

                                /*
                                 * Keep the Linked Students card synchronized
                                 * with the newly assigned active cycle.
                                 */
                                fetchLinkedStudents()
                            }
                            .onFailure { throwable ->
                                _error.value =
                                    throwable.message
                                        ?: "Allowance saved, but the summary could not be refreshed."
                            }
                    }
                    .onFailure { throwable ->

                        _error.value =
                            throwable.message
                                ?: "Unable to assign the Student allowance."
                    }

            } catch (e: Exception) {

                Log.e(
                    LINK_TAG,
                    "Unexpected Provider allowance error.",
                    e
                )

                _error.value =
                    e.message
                        ?: "Unexpected error while assigning the allowance."

            } finally {

                _loading.value = false
            }
        }
    }


    // =========================================================
    // PROVIDER ADD / TOP-UP ACTIVE STUDENT ALLOWANCE
    // =========================================================

    fun addStudentAllowance(
        studentId: String,
        additionalAmount: Double
    ) {

        if (studentId.isBlank()) {
            _error.value = "Invalid student account."
            return
        }

        if (
            !additionalAmount.isFinite() ||
            additionalAmount <= 0.0
        ) {
            _error.value =
                "Additional allowance must be greater than zero."
            return
        }

        if (_loading.value == true) {
            return
        }

        _loading.value = true
        _error.value = null

        viewModelScope.launch {

            try {

                repository
                    .addStudentAllowanceByProvider(
                        studentId = studentId,
                        additionalAmount = additionalAmount
                    )
                    .onSuccess {

                        _toastMessage.value =
                            "Additional allowance added successfully."

                        repository
                            .getStudentMonitoringSummary(
                                studentId
                            )
                            .onSuccess { refreshed ->

                                _summary.value =
                                    refreshed

                                /*
                                 * Keep the Provider's linked-student card
                                 * synchronized with the updated allowance.
                                 */
                                fetchLinkedStudents()
                            }
                            .onFailure { throwable ->

                                _error.value =
                                    throwable.message
                                        ?: "Allowance was added, but the summary could not be refreshed."
                            }
                    }
                    .onFailure { throwable ->

                        _error.value =
                            throwable.message
                                ?: "Unable to add to the Student allowance."
                    }

            } catch (e: Exception) {

                Log.e(
                    LINK_TAG,
                    "Unexpected Provider allowance top-up error.",
                    e
                )

                _error.value =
                    e.message
                        ?: "Unexpected error while adding the allowance."

            } finally {

                _loading.value = false
            }
        }
    }


    // =========================================================
    // REAL-TIME LINKED STUDENT ALLOWANCE CARDS
    // =========================================================

    private fun syncLinkedStudentAllowanceListeners(
        studentIds: Set<String>
    ) {

        val normalizedIds =
            studentIds
                .map {
                    it.trim()
                }
                .filter {
                    it.isNotBlank()
                }
                .toSet()

        /* Remove listeners for Students who are no longer linked. */
        linkedStudentAllowanceListeners
            .keys
            .filter {
                it !in normalizedIds
            }
            .toList()
            .forEach { removedStudentId ->

                linkedStudentAllowanceListeners
                    .remove(
                        removedStudentId
                    )
                    ?.remove()
            }

        /* Add one listener for each currently linked Student. */
        normalizedIds.forEach { studentId ->

            if (
                linkedStudentAllowanceListeners
                    .containsKey(
                        studentId
                    )
            ) {
                return@forEach
            }

            val registration =
                firestore
                    .collection(
                        "allowances"
                    )
                    .document(
                        studentId
                    )
                    .addSnapshotListener { snapshot, error ->

                        if (error != null) {

                            Log.e(
                                LINK_TAG,
                                "Allowance listener failed for studentId=$studentId",
                                error
                            )

                            return@addSnapshotListener
                        }

                        if (
                            snapshot == null ||
                            !snapshot.exists()
                        ) {
                            return@addSnapshotListener
                        }

                        Log.d(
                            LINK_TAG,
                            "Linked Student allowance changed. " +
                                    "studentId=$studentId, " +
                                    "amount=${snapshot.get("allowanceAmount")}, " +
                                    "remaining=${snapshot.get("remainingAllowance")}, " +
                                    "configured=${snapshot.get("categoryAllocationConfigured")}"
                        )

                        refreshLinkedStudentCard(
                            studentId
                        )
                    }

            linkedStudentAllowanceListeners[
                studentId
            ] = registration
        }
    }


    private fun refreshLinkedStudentCard(
        studentId: String
    ) {

        if (studentId.isBlank()) {
            return
        }

        viewModelScope.launch {

            try {

                repository
                    .getStudentMonitoringSummary(
                        studentId
                    )
                    .onSuccess { refreshedSummary ->

                        val currentList =
                            _linkedStudentsUI.value
                                .orEmpty()

                        val updatedList =
                            currentList.map { item ->

                                if (
                                    item.account.studentId ==
                                    studentId
                                ) {

                                    LinkedStudentUIModel(
                                        account =
                                            item.account,
                                        summary =
                                            refreshedSummary
                                    )

                                } else {

                                    item
                                }
                            }

                        _linkedStudentsUI.value =
                            updatedList

                        Log.d(
                            LINK_TAG,
                            "Linked Student card refreshed in real time. " +
                                    "studentId=$studentId"
                        )
                    }
                    .onFailure { throwable ->

                        Log.e(
                            LINK_TAG,
                            "Unable to refresh linked Student card for studentId=$studentId",
                            throwable
                        )
                    }

            } catch (exception: Exception) {

                Log.e(
                    LINK_TAG,
                    "Unexpected realtime card refresh error for studentId=$studentId",
                    exception
                )
            }
        }
    }


    fun searchStudents(name: String) {
        val query = name
            .trim()
            .replace("\\s+".toRegex(), " ")

        Log.d(
            SEARCH_TAG,
            "ViewModel: Received query='$query'"
        )

        if (query.length < 2) {

            _searchResults.value = null
            _error.value = "Please enter at least 2 characters."

            Log.d(
                SEARCH_TAG,
                "ViewModel: Query ignored because it is too short."
            )

            return
        }

        /*
         * Do not block searching because pending requests or linked students
         * may still be loading through the shared loading state.
         */
        _loading.value = true
        _error.value = null

        viewModelScope.launch {
            try {
                Log.d(
                    SEARCH_TAG,
                    "ViewModel: Calling repository.searchStudents('$query')"
                )

                repository.searchStudents(query)
                    .onSuccess { students ->
                        Log.d(
                            SEARCH_TAG,
                            "ViewModel: Repository returned ${students.size} result(s)."
                        )

                        students.forEach { student ->
                            Log.d(
                                SEARCH_TAG,
                                "ViewModel result: name=${student.name}, uid=${student.uid}, lower=${student.nameLowercase}"
                            )
                        }

                        _searchResults.value = students

                        _error.value =
                            if (students.isEmpty()) {
                                "No students found matching '$query'."
                            } else {
                                null
                            }
                    }
                    .onFailure { throwable ->
                        Log.e(
                            SEARCH_TAG,
                            "ViewModel: Search failed: ${throwable.message}",
                            throwable
                        )

                        _searchResults.value = emptyList()

                        _error.value = when {
                            throwable.message
                                ?.contains(
                                    "Unable to resolve host",
                                    ignoreCase = true
                                ) == true -> {
                                "Unable to connect to Firestore. Please check your internet connection."
                            }

                            throwable.message
                                ?.contains(
                                    "UNAVAILABLE",
                                    ignoreCase = true
                                ) == true -> {
                                "Search service is temporarily unavailable. Please try again."
                            }

                            throwable.message
                                ?.contains(
                                    "FAILED_PRECONDITION",
                                    ignoreCase = true
                                ) == true -> {
                                "Student search index is not ready yet."
                            }

                            else -> {
                                throwable.message ?: "Search failed."
                            }
                        }
                    }

            } catch (e: Exception) {
                Log.e(
                    SEARCH_TAG,
                    "ViewModel: Unexpected search error: ${e.message}",
                    e
                )

                _searchResults.value = emptyList()
                _error.value =
                    e.message ?: "Unexpected error while searching."

            } finally {
                _loading.value = false

                Log.d(
                    SEARCH_TAG,
                    "ViewModel: Search finished."
                )
            }
        }
    }

    fun fetchPendingRequests() {
        val providerId = auth.currentUser?.uid

        if (providerId.isNullOrBlank()) {
            _pendingRequests.value = emptyList()
            _error.value = "Provider account not found."
            return
        }

        _loading.value = true

        viewModelScope.launch {
            try {
                repository.getPendingRequestsForProvider(providerId)
                    .onSuccess { requests ->
                        _pendingRequests.value = requests
                        _error.value = null

                        Log.d(
                            LINK_TAG,
                            "ViewModel: Loaded ${requests.size} pending request(s)."
                        )
                    }
                    .onFailure { throwable ->
                        _pendingRequests.value = emptyList()
                        _error.value =
                            throwable.message
                                ?: "Failed to fetch pending requests."

                        Log.e(
                            LINK_TAG,
                            "Failed to fetch pending requests.",
                            throwable
                        )
                    }
            } catch (e: Exception) {
                _pendingRequests.value = emptyList()
                _error.value =
                    e.message ?: "Unexpected error loading pending requests."

                Log.e(
                    LINK_TAG,
                    "Unexpected pending-request error.",
                    e
                )
            } finally {
                _loading.value = false
            }
        }
    }

    fun fetchLinkedStudents() {
        val providerId = auth.currentUser?.uid

        if (providerId.isNullOrBlank()) {
            _linkedStudentsUI.value = emptyList()
            _error.value = "Provider account not found."
            syncLinkedStudentAllowanceListeners(
                emptySet()
            )
            return
        }

        val fetchVersion =
            ++linkedStudentsFetchVersion

        _loading.value = true

        viewModelScope.launch {
            try {
                repository.getLinkedStudents(providerId)
                    .onSuccess { accounts ->

                        val studentsWithSummaries =
                            accounts.map { account ->
                                val studentSummary =
                                    repository
                                        .getStudentMonitoringSummary(
                                            account.studentId
                                        )
                                        .getOrNull()

                                LinkedStudentUIModel(
                                    account = account,
                                    summary = studentSummary
                                )
                            }

                        /*
                         * onCreate + onResume + realtime events can overlap.
                         * Only the newest full refresh may replace the list.
                         */
                        if (
                            fetchVersion !=
                            linkedStudentsFetchVersion
                        ) {

                            Log.d(
                                LINK_TAG,
                                "Ignoring stale linked-student fetch. " +
                                        "version=$fetchVersion, " +
                                        "latest=$linkedStudentsFetchVersion"
                            )

                            return@onSuccess
                        }

                        _linkedStudentsUI.value =
                            studentsWithSummaries

                        _error.value = null

                        syncLinkedStudentAllowanceListeners(
                            accounts
                                .map {
                                    it.studentId
                                }
                                .toSet()
                        )

                        Log.d(
                            LINK_TAG,
                            "ViewModel: Loaded ${studentsWithSummaries.size} linked student(s) " +
                                    "and synchronized realtime allowance listeners."
                        )
                    }
                    .onFailure { throwable ->

                        if (
                            fetchVersion ==
                            linkedStudentsFetchVersion
                        ) {
                            _linkedStudentsUI.value = emptyList()

                            _error.value =
                                throwable.message
                                    ?: "Failed to fetch linked students."
                        }

                        Log.e(
                            LINK_TAG,
                            "Failed to fetch linked students.",
                            throwable
                        )
                    }
            } catch (e: Exception) {

                if (
                    fetchVersion ==
                    linkedStudentsFetchVersion
                ) {
                    _linkedStudentsUI.value = emptyList()

                    _error.value =
                        e.message ?: "Unexpected error loading linked students."
                }

                Log.e(
                    LINK_TAG,
                    "Unexpected linked-student error.",
                    e
                )
            } finally {

                if (
                    fetchVersion ==
                    linkedStudentsFetchVersion
                ) {
                    _loading.value = false
                }
            }
        }
    }


    fun sendLinkRequest(
        student: User,
        relationship: String
    ) {
        val providerId = auth.currentUser?.uid

        if (providerId.isNullOrBlank()) {
            _error.value = "Provider account not found."
            return
        }

        if (student.uid.isBlank()) {
            _error.value = "Student account not found."
            return
        }

        if (providerId == student.uid) {
            _error.value =
                "You cannot send a link request to yourself."
            return
        }

        if (_loading.value == true) {
            return
        }

        _loading.value = true
        _error.value = null

        viewModelScope.launch {
            try {
                /*
                 * Only minimal trusted identifiers are passed.
                 * MonitoringRepository hydrates the names from Firestore.
                 */
                val request = LinkRequest(
                    providerId = providerId,
                    studentId = student.uid,
                    relationship = relationship
                        .trim()
                        .ifBlank { "Provider" }
                )

                repository.sendLinkRequest(request)
                    .onSuccess {
                        _toastMessage.value =
                            "Request sent to ${student.name.trim()}."

                        _error.value = null
                        fetchPendingRequests()

                        Log.d(
                            LINK_TAG,
                            "ViewModel: Request sent to studentId=${student.uid}"
                        )
                    }
                    .onFailure { throwable ->
                        _error.value =
                            throwable.message
                                ?: "Failed to send request."

                        Log.e(
                            LINK_TAG,
                            "Failed to send request.",
                            throwable
                        )
                    }

            } catch (e: Exception) {
                _error.value =
                    e.message ?: "Unexpected error sending request."

                Log.e(
                    LINK_TAG,
                    "Unexpected send-request error.",
                    e
                )
            } finally {
                _loading.value = false
            }
        }
    }

    fun cancelLinkRequest(requestId: String) {
        if (requestId.isBlank()) {
            _error.value = "Invalid request."
            return
        }

        if (_loading.value == true) {
            return
        }

        _loading.value = true
        _error.value = null

        viewModelScope.launch {
            try {
                repository.updateRequestStatus(
                    requestId = requestId,
                    status = "Cancelled"
                ).onSuccess {
                    _toastMessage.value = "Request cancelled."
                    _error.value = null
                    fetchPendingRequests()
                }.onFailure { throwable ->
                    _error.value =
                        throwable.message
                            ?: "Failed to cancel request."
                }
            } catch (e: Exception) {
                _error.value =
                    e.message ?: "Unexpected error cancelling request."
            } finally {
                _loading.value = false
            }
        }
    }

    fun unlinkStudent(studentId: String) {
        val providerId = auth.currentUser?.uid

        if (providerId.isNullOrBlank()) {
            _error.value = "Provider account not found."
            return
        }

        if (studentId.isBlank()) {
            _error.value = "Student account not found."
            return
        }

        if (_loading.value == true) {
            return
        }

        _loading.value = true
        _error.value = null

        viewModelScope.launch {
            try {
                repository.unlinkAccount(
                    providerId = providerId,
                    studentId = studentId
                ).onSuccess {
                    _toastMessage.value =
                        "Student unlinked successfully."

                    _error.value = null
                    _summary.value = null

                    fetchLinkedStudents()
                }.onFailure { throwable ->
                    _error.value =
                        throwable.message
                            ?: "Failed to unlink student."
                }
            } catch (e: Exception) {
                _error.value =
                    e.message ?: "Unexpected error unlinking student."
            } finally {
                _loading.value = false
            }
        }
    }

    fun fetchUserById(
        uid: String,
        onResult: (User?) -> Unit
    ) {
        if (uid.isBlank()) {
            _error.value = "Invalid user ID."
            onResult(null)
            return
        }

        viewModelScope.launch {
            try {
                val user = repository.getUserById(uid)

                if (user == null) {
                    _error.value = "Student account not found."
                }

                onResult(user)

            } catch (e: Exception) {
                Log.e(
                    SEARCH_TAG,
                    "Failed to fetch userId=$uid",
                    e
                )

                _error.value =
                    e.message ?: "Failed to fetch user."

                onResult(null)
            }
        }
    }

    fun getWeeklyTrend(): Map<String, Double> {
        return _summary.value?.weeklyTrend ?: emptyMap()
    }

    fun getMonthlyTrend(): Map<String, Double> {
        return _summary.value?.monthlyTrend ?: emptyMap()
    }

    fun getYearlyTrend(): Map<String, Double> {
        return _summary.value?.yearlyTrend ?: emptyMap()
    }

    fun clearSearchResults() {
        _searchResults.value = emptyList()
    }

    fun clearMessages() {
        _error.value = null
        _toastMessage.value = null
    }

    override fun onCleared() {

        linkedStudentAllowanceListeners
            .values
            .forEach {
                it.remove()
            }

        linkedStudentAllowanceListeners.clear()

        super.onCleared()
    }
}
