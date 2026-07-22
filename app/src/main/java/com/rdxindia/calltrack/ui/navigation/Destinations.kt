package com.rdxindia.calltrack.ui.navigation

import android.net.Uri

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Every screen address in the app, in one place. Navigation-Compose identifies screens
 * by string route, and scattering those strings across files is how you end up with a
 * typo that only crashes on one navigation path.
 *
 * HOW IT FITS
 * -----------
 * CallTrackNavHost registers these routes; screens call [history] to build a link.
 */
object Destinations {

    const val DASHBOARD = "dashboard"
    const val UNRETURNED = "unreturned"
    const val SETTINGS = "settings"

    /** Name of the phone-number argument embedded in the history route. */
    const val ARG_NUMBER = "number"

    /**
     * Route *pattern* — the `{number}` placeholder is filled in at navigation time.
     *
     * KOTLIN NOTE — string templates: `"$ARG_NUMBER"` inserts the constant's value, and
     * `"${expr}"` does the same for an arbitrary expression. Java would write
     * `"history/{" + ARG_NUMBER + "}"`.
     */
    const val HISTORY_PATTERN = "history/{$ARG_NUMBER}"

    /**
     * Builds a concrete history route for one number.
     *
     * Uri.encode matters here and is easy to miss: normalized numbers are E.164, so they
     * start with "+" ("+919876543210"). An unencoded "+" in a URL path is ambiguous and
     * the argument arrives mangled or empty. Encoding turns it into "%2B"; the
     * navigation library decodes it on the way out.
     */
    fun history(normalizedNumber: String): String = "history/${Uri.encode(normalizedNumber)}"
}
