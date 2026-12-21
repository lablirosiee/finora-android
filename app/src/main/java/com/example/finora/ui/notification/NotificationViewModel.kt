package com.example.finora.ui.notification

import android.util.Log
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.finora.data.model.Notification
import com.example.finora.data.repository.NotificationRepository
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class NotificationViewModel(
    private val repository: NotificationRepository =
        NotificationRepository(),
    private val firestore: FirebaseFirestore =
        FirebaseFirestore.getInstance()
) : ViewModel() {

    // ============================================================
    // NOTIFICATIONS
    // ============================================================

    private val _notifications =
        MutableLiveData<List<Notification>>(emptyList())

    val notifications: LiveData<List<Notification>> =
        _notifications


    // ============================================================
    // UNREAD COUNT
    // ============================================================

    private val _unreadCount =
        MutableLiveData(0)

    val unreadCount: LiveData<Int> =
        _unreadCount


    // ============================================================
    // LOADING
    // ============================================================

    private val _isLoading =
        MutableLiveData(false)

    val isLoading: LiveData<Boolean> =
        _isLoading


    // ============================================================
    // ERROR
    // ============================================================

    private val _error =
        MutableLiveData<String?>(null)

    val error: LiveData<String?> =
        _error


    // ============================================================
    // ACTION RESULT
    // ============================================================

    private val _actionResult =
        MutableLiveData<NotificationActionResult?>(null)

    val actionResult: LiveData<NotificationActionResult?> =
        _actionResult


    // ============================================================
    // FIRESTORE LISTENERS
    // ============================================================

    private var notificationListener: ListenerRegistration? = null

    private var unreadCountListener: ListenerRegistration? = null

    private var activeUserId: String? = null


    // ============================================================
    // LOAD / OBSERVE NOTIFICATIONS
    // ============================================================

    fun loadNotifications(userId: String) {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            removeNotificationListener()

            _notifications.value =
                emptyList()

            _isLoading.value =
                false

            _error.value =
                "Unable to load notifications because the user ID is missing."

            return
        }

        activeUserId =
            normalizedUserId

        /*
         * Remove any existing listener before starting another one.
         */
        removeNotificationListener()

        _isLoading.value =
            true

        _error.value =
            null

        Log.d(
            TAG,
            "Starting notification listener for user: $normalizedUserId"
        )

        notificationListener =
            firestore
                .collection(NOTIFICATIONS_COLLECTION)
                .whereEqualTo(
                    FIELD_USER_ID,
                    normalizedUserId
                )
                .orderBy(
                    FIELD_CREATED_AT,
                    Query.Direction.DESCENDING
                )
                .limit(NOTIFICATION_LIMIT)
                .addSnapshotListener { snapshot, exception ->

                    _isLoading.value =
                        false

                    if (exception != null) {

                        Log.e(
                            TAG,
                            "Notification listener failed for user: $normalizedUserId",
                            exception
                        )

                        _error.value =
                            exception.message
                                ?: "Failed to load notifications."

                        return@addSnapshotListener
                    }

                    if (snapshot == null) {

                        Log.w(
                            TAG,
                            "Notification snapshot is null for user: $normalizedUserId"
                        )

                        _notifications.value =
                            emptyList()

                        return@addSnapshotListener
                    }

                    val notificationList =
                        snapshot.documents
                            .mapNotNull { document ->

                                val notification =
                                    document.toObject(
                                        Notification::class.java
                                    )

                                notification?.copy(
                                    id = document.id,
                                    isRead =
                                        document.getBoolean("read")
                                            ?: false
                                )
                            }

                    Log.d(
                        TAG,
                        "Loaded ${notificationList.size} notifications for user: $normalizedUserId"
                    )

                    _notifications.value =
                        notificationList
                }
    }


    // ============================================================
    // UNREAD COUNT LISTENER
    // ============================================================

    fun startUnreadCountListener(userId: String?) {

        val normalizedUserId =
            userId
                ?.trim()
                .orEmpty()

        /*
         * Prevent multiple Firestore listeners from existing
         * at the same time.
         */
        removeUnreadCountListener()

        if (normalizedUserId.isBlank()) {

            Log.w(
                TAG,
                "Unread listener not started because user ID is blank."
            )

            _unreadCount.value =
                0

            return
        }

        Log.d(
            TAG,
            "Starting unread listener for user: $normalizedUserId"
        )

        unreadCountListener =
            firestore
                .collection(NOTIFICATIONS_COLLECTION)
                .whereEqualTo(
                    FIELD_USER_ID,
                    normalizedUserId
                )
                .whereEqualTo(
                    FIELD_IS_READ,
                    false
                )
                .addSnapshotListener { snapshot, exception ->

                    if (exception != null) {

                        /*
                         * IMPORTANT:
                         *
                         * Previously this error was silently ignored.
                         * That made the badge stay at 0 without telling
                         * us why the Firestore query failed.
                         */
                        Log.e(
                            TAG,
                            "Unread notification listener failed for user: $normalizedUserId",
                            exception
                        )

                        _unreadCount.value =
                            0

                        return@addSnapshotListener
                    }

                    if (snapshot == null) {

                        Log.w(
                            TAG,
                            "Unread notification snapshot is null for user: $normalizedUserId"
                        )

                        _unreadCount.value =
                            0

                        return@addSnapshotListener
                    }

                    val count =
                        snapshot.size()

                    Log.d(
                        TAG,
                        "Unread notification count for user $normalizedUserId = $count"
                    )

                    _unreadCount.value =
                        count
                }
    }


    // ============================================================
    // MARK ONE AS READ
    // ============================================================

    fun markAsRead(notificationId: String) {

        val normalizedId =
            notificationId.trim()

        if (normalizedId.isBlank()) {
            return
        }

        viewModelScope.launch {

            try {

                repository
                    .markAsRead(normalizedId)
                    .onFailure { exception ->

                        Log.e(
                            TAG,
                            "Failed to mark notification as read: $normalizedId",
                            exception
                        )

                        _error.value =
                            exception.message
                                ?: "Failed to mark notification as read."
                    }

            } catch (exception: CancellationException) {

                throw exception

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Unexpected error while marking notification as read.",
                    exception
                )

                _error.value =
                    exception.message
                        ?: "Failed to mark notification as read."
            }
        }
    }


    // ============================================================
    // MARK ALL AS READ
    // ============================================================

    fun markAllAsRead(userId: String) {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            _actionResult.value =
                NotificationActionResult.Error(
                    "Unable to mark notifications as read."
                )

            return
        }

        viewModelScope.launch {

            try {

                repository
                    .markAllAsRead(normalizedUserId)
                    .onSuccess {

                        Log.d(
                            TAG,
                            "All notifications marked as read for user: $normalizedUserId"
                        )

                        _actionResult.value =
                            NotificationActionResult
                                .AllMarkedAsRead
                    }
                    .onFailure { exception ->

                        Log.e(
                            TAG,
                            "Failed to mark all notifications as read.",
                            exception
                        )

                        _actionResult.value =
                            NotificationActionResult.Error(
                                exception.message
                                    ?: "Failed to mark all notifications as read."
                            )
                    }

            } catch (exception: CancellationException) {

                throw exception

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Unexpected error while marking all notifications as read.",
                    exception
                )

                _actionResult.value =
                    NotificationActionResult.Error(
                        exception.message
                            ?: "Failed to mark all notifications as read."
                    )
            }
        }
    }


    // ============================================================
    // CLEAR ALL
    // ============================================================

    fun clearAll(userId: String) {

        val normalizedUserId =
            userId.trim()

        if (normalizedUserId.isBlank()) {

            _actionResult.value =
                NotificationActionResult.Error(
                    "Unable to clear notifications."
                )

            return
        }

        _isLoading.value =
            true

        viewModelScope.launch {

            try {

                repository
                    .clearAllNotifications(normalizedUserId)
                    .onSuccess {

                        Log.d(
                            TAG,
                            "All notifications cleared for user: $normalizedUserId"
                        )

                        /*
                         * The Firestore snapshot listener automatically
                         * updates the notification list after deletion.
                         */
                        _actionResult.value =
                            NotificationActionResult
                                .AllCleared
                    }
                    .onFailure { exception ->

                        Log.e(
                            TAG,
                            "Failed to clear notifications.",
                            exception
                        )

                        _actionResult.value =
                            NotificationActionResult.Error(
                                exception.message
                                    ?: "Failed to clear notifications."
                            )
                    }

            } catch (exception: CancellationException) {

                throw exception

            } catch (exception: Exception) {

                Log.e(
                    TAG,
                    "Unexpected error while clearing notifications.",
                    exception
                )

                _actionResult.value =
                    NotificationActionResult.Error(
                        exception.message
                            ?: "Failed to clear notifications."
                    )

            } finally {

                _isLoading.value =
                    false
            }
        }
    }


    // ============================================================
    // ERROR CONSUMPTION
    // ============================================================

    fun clearError() {

        _error.value =
            null
    }


    // ============================================================
    // ACTION RESULT CONSUMPTION
    // ============================================================

    fun clearActionResult() {

        _actionResult.value =
            null
    }


    // ============================================================
    // REFRESH
    // ============================================================

    fun refreshNotifications() {

        val userId =
            activeUserId
                ?: return

        loadNotifications(userId)
    }


    // ============================================================
    // LISTENER CLEANUP
    // ============================================================

    private fun removeNotificationListener() {

        notificationListener
            ?.remove()

        notificationListener =
            null
    }


    private fun removeUnreadCountListener() {

        unreadCountListener
            ?.remove()

        unreadCountListener =
            null
    }


    override fun onCleared() {

        removeNotificationListener()

        removeUnreadCountListener()

        super.onCleared()
    }


    // ============================================================
    // ACTION RESULT
    // ============================================================

    sealed class NotificationActionResult {

        data object AllMarkedAsRead :
            NotificationActionResult()

        data object AllCleared :
            NotificationActionResult()

        data class Error(
            val message: String
        ) : NotificationActionResult()
    }


    // ============================================================
    // CONSTANTS
    // ============================================================

    companion object {

        private const val TAG =
            "NotificationBadge"

        private const val NOTIFICATIONS_COLLECTION =
            "notifications"

        private const val FIELD_USER_ID =
            "userId"

        private const val FIELD_CREATED_AT =
            "createdAt"

        private const val FIELD_IS_READ =
            "read"

        private const val NOTIFICATION_LIMIT =
            50L
    }
}