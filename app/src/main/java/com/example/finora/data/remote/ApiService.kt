package com.example.finora.data.remote

import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.POST

interface ApiService {

    // ============================================================
    // NOTIFICATIONS
    // ============================================================

    /**
     * Production endpoint for the authenticated user's
     * own-finance notification events.
     *
     * Supported events:
     *
     * ALLOWANCE_LOW
     * UNUSUAL_SPENDING
     * FINANCIAL_RISK
     * BUDGET_EXCEEDED
     * FORECAST_UPDATE
     *
     * IMPORTANT:
     * The backend determines the recipient from the authenticated
     * Firebase ID token. Android must not choose another user's UID.
     */
    @POST("notifications/event")
    suspend fun triggerNotificationEvent(
        @Body request: NotificationEventRequest
    ): Response<NotificationEventResponse>


    // ============================================================
    // FCM DIAGNOSTIC / TEST ONLY
    // ============================================================

    /**
     * Development/testing endpoint only.
     *
     * This sends a push to the currently authenticated user's
     * own account and does NOT create a Firestore notification.
     *
     * Do not use this for normal production notification flow.
     */
    @POST("fcm/send-test")
    suspend fun sendFcmTestPush(
        @Body request: FcmSendRequest
    ): Response<FcmSendResponse>


    // ============================================================
    // LINKING
    // ============================================================

    @POST("links/notify")
    suspend fun notifyLinkEvent(
        @Body request: LinkNotificationRequest
    ): Response<LinkNotificationResponse>


    @POST("links/unlink")
    suspend fun unlinkAccounts(
        @Body request: UnlinkAccountsRequest
    ): Response<UnlinkAccountsResponse>


    // ============================================================
    // AI EXPENSE CLASSIFICATION
    // ============================================================

    @POST("expense/classify")
    suspend fun classifyExpense(
        @Body request: ExpenseClassificationRequest
    ): Response<ExpenseClassificationResponse>
}