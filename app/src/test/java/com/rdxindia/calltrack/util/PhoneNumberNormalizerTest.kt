package com.rdxindia.calltrack.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * WHAT THIS FILE DOES
 * -------------------
 * Proves that every way an Indian number can be written collapses to one canonical
 * string. If these tests break, CallMatcher starts missing callbacks — so treat a
 * failure here as a product bug, not a test bug.
 *
 * These run on the JVM (`./gradlew test`), not on a device, because
 * PhoneNumberNormalizer has no Android dependencies. Seconds, not minutes.
 *
 * KOTLIN NOTE — backtick-quoted function names
 * --------------------------------------------
 * `fun \`bare 10-digit mobile gets +91\`()` is legal Kotlin: backticks let an identifier
 * contain spaces. Only do this in tests, where a readable failure message beats a
 * conventional name.
 */
class PhoneNumberNormalizerTest {

    private val canonical = "+919876543210"

    @Test
    fun `bare 10-digit mobile gets +91`() {
        assertEquals(canonical, PhoneNumberNormalizer.normalize("9876543210"))
    }

    @Test
    fun `leading zero trunk prefix is stripped`() {
        assertEquals(canonical, PhoneNumberNormalizer.normalize("09876543210"))
    }

    @Test
    fun `already E164 is unchanged`() {
        assertEquals(canonical, PhoneNumberNormalizer.normalize("+919876543210"))
    }

    @Test
    fun `spaces and dashes are ignored`() {
        assertEquals(canonical, PhoneNumberNormalizer.normalize("+91 98765-43210"))
        assertEquals(canonical, PhoneNumberNormalizer.normalize("98765 43210"))
    }

    @Test
    fun `international access code becomes plus`() {
        assertEquals(canonical, PhoneNumberNormalizer.normalize("00919876543210"))
    }

    @Test
    fun `country code without plus is recognised`() {
        assertEquals(canonical, PhoneNumberNormalizer.normalize("919876543210"))
    }

    /**
     * The four formats above are the ones that actually appear in a single handset's
     * call log for one contact — this is the test that matters most.
     */
    @Test
    fun `all common formats collapse to one value`() {
        val variants = listOf(
            "+91 98765 43210",
            "09876543210",
            "9876543210",
            "0091-98765-43210",
            "+919876543210"
        )

        val normalized = variants.map { PhoneNumberNormalizer.normalize(it) }.toSet()

        assertEquals("Expected exactly one canonical form, got $normalized", 1, normalized.size)
        assertEquals(canonical, normalized.first())
    }

    // ------------------------------------------------------------- withheld numbers

    @Test
    fun `null input returns null`() {
        assertNull(PhoneNumberNormalizer.normalize(null))
    }

    @Test
    fun `blank input returns null`() {
        assertNull(PhoneNumberNormalizer.normalize(""))
        assertNull(PhoneNumberNormalizer.normalize("   "))
    }

    @Test
    fun `call log withheld sentinels return null`() {
        // The platform's PRESENTATION_RESTRICTED / UNKNOWN / PAYPHONE markers.
        assertNull(PhoneNumberNormalizer.normalize("-1"))
        assertNull(PhoneNumberNormalizer.normalize("-2"))
        assertNull(PhoneNumberNormalizer.normalize("-3"))
    }

    @Test
    fun `text placeholders return null`() {
        assertNull(PhoneNumberNormalizer.normalize("Unknown"))
        assertNull(PhoneNumberNormalizer.normalize("private"))
        assertNull(PhoneNumberNormalizer.normalize("Restricted"))
    }

    @Test
    fun `strings with no digits return null`() {
        assertNull(PhoneNumberNormalizer.normalize("abcdef"))
    }

    // ------------------------------------------------------------------ edge cases

    /**
     * Short codes are not valid E.164 and libphonenumber rejects them. We keep them as
     * digits rather than dropping the record — consistency is what matters, so that two
     * calls to 121 still compare equal.
     */
    @Test
    fun `short codes survive as digits`() {
        assertEquals("121", PhoneNumberNormalizer.normalize("121"))
    }

    @Test
    fun `display name falls back sensibly`() {
        assertEquals(canonical, PhoneNumberNormalizer.displayName(canonical, "9876543210"))
        assertEquals("9876543210", PhoneNumberNormalizer.displayName(null, "9876543210"))
        assertEquals("Private / withheld", PhoneNumberNormalizer.displayName(null, null))
    }
}
