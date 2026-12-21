package com.example.finora.utils

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities

object NetworkUtils {

    /**
     * Returns true only if the device has a validated internet connection.
     * This prevents false positives when connected to Wi-Fi without internet.
     */
    fun isInternetAvailable(context: Context): Boolean {
        val connectivityManager =
            context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

        val network = connectivityManager.activeNetwork ?: return false

        val capabilities =
            connectivityManager.getNetworkCapabilities(network) ?: return false

        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    /**
     * Alias for backward compatibility.
     * Existing code using hasValidatedInternet() will continue to work.
     */
    fun hasValidatedInternet(context: Context): Boolean {
        return isInternetAvailable(context)
    }

    /**
     * Alias for older code using isOnline().
     */
    fun isOnline(context: Context): Boolean {
        return isInternetAvailable(context)
    }
}