package com.rdxindia.calltrack.util

import com.google.i18n.phonenumbers.NumberParseException
import com.google.i18n.phonenumbers.PhoneNumberUtil

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Turns the many ways one phone number can be written into ONE canonical string, so
 * that two records can be compared with `==`.
 *
 * The same office landline can appear in the call log as any of:
 *
 *     +91 98765 43210      (saved contact, international format)
 *     09876543210          (dialled with the national trunk prefix "0")
 *     9876543210           (bare 10-digit mobile)
 *     0091-98765-43210     (international access code)
 *
 * All four normalize to  "+919876543210".
 *
 * WHY IT MATTERS
 * --------------
 * This is the foundation of the whole product. CallMatcher decides "was this missed
 * call returned?" by comparing normalized numbers. If normalization is wrong, a
 * returned call looks unreturned and the audit is worthless.
 *
 * HOW IT FITS
 * -----------
 * CallLogReader calls this once per row and stores the result in
 * CallRecord.normalizedNumber. Nothing else should normalize numbers.
 *
 * This file is deliberately free of Android imports so it can be unit-tested on the
 * JVM — see app/src/test/.../PhoneNumberNormalizerTest.kt.
 *
 * KOTLIN NOTE (vs Java) — `object`
 * --------------------------------
 * `object X { ... }` declares a singleton: one instance, created lazily, thread-safely,
 * by the runtime. It is Kotlin's replacement for a Java class full of `static` methods
 * (`final class X { private X(){} static ... }`). Call it as
 * `PhoneNumberNormalizer.normalize(...)`.
 */
object PhoneNumberNormalizer {

    /**
     * Region used to interpret numbers that carry no country code (a bare "9876543210").
     * An ISO 3166-1 alpha-2 code, as libphonenumber expects.
     *
     * TODO: If this tool is ever deployed outside India, make this a setting rather
     *  than a constant, and store the region alongside the staff id.
     */
    const val DEFAULT_REGION: String = "IN"

    /**
     * KOTLIN NOTE — `by lazy`
     * The right-hand block runs on first access only, and the result is cached; later
     * reads are just a field read. It is thread-safe by default. This is the idiomatic
     * replacement for Java's double-checked-locking singleton boilerplate.
     *
     * We do this because PhoneNumberUtil.getInstance() parses a metadata bundle, which
     * is too slow to repeat and pointless to do at class-load time.
     */
    private val phoneUtil: PhoneNumberUtil by lazy { PhoneNumberUtil.getInstance() }

    /**
     * Sentinel values the Android call log uses when there is no real number to show.
     * "-1", "-2" and "-3" are the platform's PRESENTATION_RESTRICTED / UNKNOWN /
     * PAYPHONE markers, which arrive in the NUMBER column as literal text on many
     * devices. The words show up on OEM dialers.
     */
    private val WITHHELD_TOKENS: Set<String> = setOf(
        "-1", "-2", "-3",
        "unknown", "private", "restricted", "anonymous", "withheld", "blocked",
        "unknown number", "private number"
    )

    /**
     * Normalizes [raw] to E.164 ("+919876543210"), or returns null when there is no
     * usable number.
     *
     * Returns null for: null input, blank input, withheld/private callers, and strings
     * with no digits at all. Callers must treat null as "cannot be matched to anything"
     * — see CallMatcher, which never pairs two null numbers.
     *
     * KOTLIN NOTE — default arguments
     * `defaultRegion: String = DEFAULT_REGION` means callers can write
     * `normalize(number)` and omit the second argument. Java needs overloads for this.
     */
    fun normalize(raw: String?, defaultRegion: String = DEFAULT_REGION): String? {
        // KOTLIN NOTE — `?.` is the safe call: if `raw` is null the whole expression is
        // null instead of throwing a NullPointerException. `raw.trim()` alone would not
        // even compile on a nullable String, which is the point of Kotlin null-safety.
        val candidate = raw?.trim()

        // `isNullOrEmpty()` also convinces the compiler that `candidate` is non-null
        // below this line ("smart cast"), so no `!!` is ever needed.
        if (candidate.isNullOrEmpty()) return null
        if (candidate.lowercase() in WITHHELD_TOKENS) return null
        if (candidate.none { it.isDigit() }) return null

        // Preferred path: let Google's library do it. It knows Indian numbering rules
        // (which prefixes are mobile, which STD codes exist, valid lengths).
        try {
            val parsed = phoneUtil.parse(candidate, defaultRegion)
            if (phoneUtil.isValidNumber(parsed)) {
                return phoneUtil.format(parsed, PhoneNumberUtil.PhoneNumberFormat.E164)
            }
        } catch (e: NumberParseException) {
            // Not parseable at all — fall through to the heuristics below rather than
            // discarding the record. An un-normalizable number is still evidence that
            // a call happened.
            // KOTLIN NOTE: no checked exceptions in Kotlin. There is no `throws` clause
            // and the compiler never forces you to catch — we catch here by choice.
        }

        return fallbackNormalize(candidate, defaultRegion)
    }

    /**
     * Last-resort normalization for numbers libphonenumber rejects: short codes (121,
     * 198), customer-care numbers, misdialled entries, and OEM-mangled log rows.
     *
     * The goal here is NOT correctness-by-the-standard, it is *consistency*: the same
     * input must always produce the same output, so that two log rows for the same
     * number still compare equal in CallMatcher.
     */
    private fun fallbackNormalize(raw: String, defaultRegion: String): String? {
        val hadPlus = raw.startsWith("+")

        // KOTLIN NOTE — `filter` on a String yields a String (a CharSequence op), and
        // `it` is the implicit name of a single-parameter lambda's argument.
        // Strips spaces, dashes, brackets, and any "p"/"," pause characters.
        val digits = raw.filter { it.isDigit() }
        if (digits.isEmpty()) return null

        // An explicit "+" already told us the country code is present.
        if (hadPlus) return "+$digits"

        // "00" is the international access code dialled from India: 0091... -> +91...
        if (digits.length > 2 && digits.startsWith("00")) return "+${digits.drop(2)}"

        // The remaining rules are India-specific, so only apply them when that is the
        // region we were told to assume.
        if (defaultRegion == DEFAULT_REGION) {
            // "0" is India's national trunk prefix. 09876543210 -> 9876543210
            val national = if (digits.length == 11 && digits.startsWith("0")) {
                digits.drop(1)
            } else {
                digits
            }

            // 919876543210 -> +919876543210 (country code present, "+" missing)
            if (national.length == 12 && national.startsWith("91")) return "+$national"

            // Bare 10-digit number: the common case for Indian mobiles.
            if (national.length == 10) return "+91$national"

            return national
        }

        return digits
    }

    /**
     * Convenience for the UI: a compact, human-readable form of a normalized number.
     * Falls back to the raw text when [normalized] is null, and finally to a label for
     * withheld callers so a list row is never blank.
     *
     * KOTLIN NOTE — `?:` is the "elvis operator": `a ?: b` means "a, unless a is null,
     * in which case b". It is Java's `a != null ? a : b` with less noise.
     */
    fun displayName(normalized: String?, raw: String?): String =
        normalized ?: raw?.takeIf { it.isNotBlank() } ?: "Private / withheld"
}
