package com.rdxindia.calltrack.data.local

import androidx.room.TypeConverter
import com.rdxindia.calltrack.data.model.CallType

/**
 * WHAT THIS FILE DOES
 * -------------------
 * SQLite only understands a handful of primitive types, so Room cannot store a
 * [CallType] directly. These two methods teach it how: enum -> String on the way in,
 * String -> enum on the way out.
 *
 * HOW IT FITS
 * -----------
 * Registered once via `@TypeConverters(CallTypeConverters::class)` on
 * [CallTrackDatabase]; after that every DAO handles [CallType] transparently.
 *
 * We store the enum NAME rather than its ordinal on purpose — see the note on
 * CallRecordEntity.type. The cost is that raw SQL in the DAO has to compare against
 * string literals like 'MISSED'.
 */
class CallTypeConverters {

    @TypeConverter
    fun fromCallType(value: CallType): String = value.name

    /**
     * Falls back to UNKNOWN rather than throwing, so a row written by a newer build
     * (with a call type this build has never heard of) cannot make the whole query
     * blow up on a staff member's phone.
     *
     * KOTLIN NOTE — `runCatching { }` returns a Result object instead of using
     * try/catch. `.getOrDefault(x)` unwraps it, substituting x on failure.
     */
    @TypeConverter
    fun toCallType(value: String): CallType =
        runCatching { CallType.valueOf(value) }.getOrDefault(CallType.UNKNOWN)
}
