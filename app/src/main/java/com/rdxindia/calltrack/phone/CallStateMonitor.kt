package com.rdxindia.calltrack.phone

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.PhoneStateListener
import android.telephony.TelephonyCallback
import android.telephony.TelephonyManager
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.rdxindia.calltrack.sync.CallSyncWorker

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Watches the phone's call state so the app can capture a call within seconds of it
 * ending, instead of waiting up to 15 minutes for [CallSyncWorker]'s next run.
 *
 * WHY WE ACT ON CALL_STATE_IDLE AND NOTHING ELSE
 * ----------------------------------------------
 * The three states are RINGING -> OFFHOOK -> IDLE. The system writes its call log row
 * when the call *terminates*, because only then does it know the final type (was it
 * answered, or does it become a MISSED call?) and the duration. Reading the log during
 * RINGING or OFFHOOK finds either no row at all or an incomplete one. IDLE is the first
 * moment the data we want exists.
 *
 * Even then the provider write can lag by a moment, which is why we hand off to
 * `CallSyncWorker.syncNow(delaySeconds = ...)` rather than querying immediately.
 *
 * TWO IMPLEMENTATIONS, ONE BEHAVIOUR
 * ----------------------------------
 * TelephonyCallback is the modern API (Android 12 / API 31+). PhoneStateListener is the
 * deprecated predecessor, kept because minSdk is 26. Both funnel into [onCallStateChanged].
 *
 * IMPORTANT LIMITATION
 * --------------------
 * This only works while our process is alive. Android will kill a backgrounded app, and
 * then no callback fires. That is not a bug to fix here — it is precisely why the
 * periodic worker exists as the safety net.
 *
 * TODO: If the office needs genuinely immediate capture, promote this into a foreground
 *  Service with an ongoing notification (and FOREGROUND_SERVICE_PHONE_CALL). That is a
 *  visible, battery-relevant change, so confirm it is wanted before building it.
 */
class CallStateMonitor(private val context: Context) {

    private val telephonyManager: TelephonyManager? =
        ContextCompat.getSystemService(context, TelephonyManager::class.java)

    /**
     * KOTLIN NOTE — `Any?` is Kotlin's `Object`, and `?` allows null. We store the
     * registered listener loosely-typed because its class differs by API level
     * (TelephonyCallback vs PhoneStateListener) and the two share no common supertype.
     */
    private var registeredCallback: Any? = null

    private var lastState: Int = TelephonyManager.CALL_STATE_IDLE

    /**
     * Begins listening. Idempotent — calling it twice does not double-register.
     * Requires READ_PHONE_STATE; quietly does nothing if it is missing, so the app still
     * functions on the periodic worker alone.
     */
    @SuppressLint("MissingPermission") // guarded by hasPermission() immediately below
    fun start() {
        if (registeredCallback != null) return
        if (!hasPermission()) {
            Log.w(TAG, "READ_PHONE_STATE not granted; real-time detection disabled.")
            return
        }

        val manager = telephonyManager ?: return

        // KOTLIN NOTE — `if` is an expression here too, but we use the statement form
        // because the two branches register different objects.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val callback = ModernCallStateCallback()
            manager.registerTelephonyCallback(
                // ContextCompat rather than context.mainExecutor: the latter is API 28+
                // and minSdk here is 26.
                ContextCompat.getMainExecutor(context),
                callback
            )
            registeredCallback = callback
        } else {
            @Suppress("DEPRECATION")
            val listener = LegacyCallStateListener()
            @Suppress("DEPRECATION")
            manager.listen(listener, PhoneStateListener.LISTEN_CALL_STATE)
            registeredCallback = listener
        }

        Log.d(TAG, "Call state monitoring started.")
    }

    /**
     * Stops listening. MUST be called when the owner goes away (see MainActivity's
     * DisposableEffect) — a registered telephony callback keeps a strong reference back
     * to this object and through it to the Context.
     */
    fun stop() {
        val manager = telephonyManager ?: return

        // KOTLIN NOTE — `when` over a *type* using `is`. Inside each branch the compiler
        // smart-casts the value, so `callback` is already the right type with no
        // explicit cast. This is Java's `instanceof` + cast, minus the cast.
        when (val callback = registeredCallback) {
            is TelephonyCallback -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    manager.unregisterTelephonyCallback(callback)
                }
            }

            is PhoneStateListener -> {
                @Suppress("DEPRECATION")
                manager.listen(callback, PhoneStateListener.LISTEN_NONE)
            }
        }

        registeredCallback = null
        Log.d(TAG, "Call state monitoring stopped.")
    }

    fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_PHONE_STATE) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * The single place both API paths converge. Fires a sync only on the transition
     * *into* IDLE from a live call — subscribing can deliver a spurious IDLE right after
     * registration, and without the transition check every app start would queue a sync.
     */
    private fun onCallStateChanged(state: Int) {
        val wasInCall = lastState == TelephonyManager.CALL_STATE_RINGING ||
            lastState == TelephonyManager.CALL_STATE_OFFHOOK

        lastState = state

        if (state == TelephonyManager.CALL_STATE_IDLE && wasInCall) {
            Log.d(TAG, "Call ended; queueing capture.")
            // The short delay gives the telephony stack time to finish writing its row.
            CallSyncWorker.syncNow(context, delaySeconds = CAPTURE_DELAY_SECONDS)
        }
    }

    /**
     * Android 12+ implementation.
     *
     * KOTLIN NOTE — `inner class` can see the outer instance's members (here:
     * onCallStateChanged). Without `inner`, a nested class in Kotlin is static, like
     * Java's `static class`. This is the opposite of Java's default and is a common
     * surprise — in Java a nested class is inner unless marked static.
     *
     * The `: TelephonyCallback(), TelephonyCallback.CallStateListener` syntax is
     * "extends TelephonyCallback implements CallStateListener" — Kotlin uses one comma
     * list for both, with the superclass distinguished by its `()`.
     */
    @RequiresApi(Build.VERSION_CODES.S)
    private inner class ModernCallStateCallback :
        TelephonyCallback(), TelephonyCallback.CallStateListener {

        override fun onCallStateChanged(state: Int) {
            this@CallStateMonitor.onCallStateChanged(state)
        }
    }

    /**
     * Pre-Android-12 implementation.
     *
     * KOTLIN NOTE — `this@CallStateMonitor` is qualified-this: plain `this` inside an
     * inner class refers to the inner instance, so we name the outer class to reach it.
     * Java writes the same thing as `CallStateMonitor.this`.
     */
    @Suppress("DEPRECATION")
    private inner class LegacyCallStateListener : PhoneStateListener() {

        @Deprecated("Overrides a deprecated API; kept for devices below API 31.")
        override fun onCallStateChanged(state: Int, phoneNumber: String?) {
            // `phoneNumber` is ignored on purpose. It arrives empty on modern Android
            // without extra privileged permissions, and we do not need it: the call log
            // is our source of truth, and it has the number already.
            this@CallStateMonitor.onCallStateChanged(state)
        }
    }

    companion object {
        private const val TAG = "CallStateMonitor"

        /** Grace period for the system to commit its call log row. Tune if calls slip. */
        private const val CAPTURE_DELAY_SECONDS = 5L
    }
}
