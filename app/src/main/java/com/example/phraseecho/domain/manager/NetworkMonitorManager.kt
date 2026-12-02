package com.example.phraseecho.domain.manager

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Phase 141: Network Monitor Manager
 * 
 * Responsibilities:
 * - Monitor network connectivity changes
 * - Provide reactive StateFlow for network availability
 * - Centralized network monitoring (avoid duplicate NetworkCallbacks)
 * 
 * Benefits:
 * - ViewModels no longer need applicationContext
 * - Single source of truth for network state
 * - Automatic cleanup on app termination
 * 
 * Lifecycle:
 * - Singleton with Application-scoped coroutine
 * - Starts monitoring immediately (Eagerly)
 * - Persists across ViewModel lifecycle changes
 */
@Singleton
class NetworkMonitorManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "NetworkMonitor"
    }
    
    /**
     * Application-scoped coroutine (survives ViewModel lifecycle)
     */
    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    
    /**
     * Global network availability state
     * 
     * - Eagerly started (begins monitoring immediately)
     * - Persists in memory (not affected by ViewModel recreation)
     * - Automatically updates when network state changes
     * 
     * Usage:
     * ```
     * networkMonitor.isNetworkAvailable.collect { isAvailable ->
     *     if (isAvailable) {
     *         // Perform network operation
     *     } else {
     *         // Show offline UI
     *     }
     * }
     * ```
     */
    val isNetworkAvailable: StateFlow<Boolean> = callbackFlow {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                trySend(true)
                Log.d(TAG, "Network state changed: available")
            }
            
            override fun onLost(network: Network) {
                trySend(false)
                Log.d(TAG, "Network state changed: lost")
            }
        }
        
        // Send initial network state
        val initialState = isNetworkAvailableNow()
        trySend(initialState)
        Log.d(TAG, "NetworkMonitorManager initialized, initial state: $initialState")
        
        // Register callback
        cm.registerDefaultNetworkCallback(callback)
        
        // Cleanup on flow collection cancellation
        awaitClose {
            cm.unregisterNetworkCallback(callback)
            Log.d(TAG, "NetworkMonitorManager callback unregistered")
        }
    }.stateIn(
        scope = applicationScope,
        started = SharingStarted.Eagerly,  // Start immediately
        initialValue = false
    )
    
    /**
     * Check current network availability synchronously
     * 
     * This is used for initial state before callback registration.
     */
    private fun isNetworkAvailableNow(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            val network = cm.activeNetwork ?: return false
            val capabilities = cm.getNetworkCapabilities(network) ?: return false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            Log.e(TAG, "Error checking network availability", e)
            false
        }
    }
}
