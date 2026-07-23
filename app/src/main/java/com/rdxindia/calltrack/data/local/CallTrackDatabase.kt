package com.rdxindia.calltrack.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters

/**
 * WHAT THIS FILE DOES
 * -------------------
 * The Room database itself: declares which tables exist, which schema version we are
 * on, and hands out the DAO. Room generates the concrete subclass at build time.
 *
 * HOW IT FITS
 * -----------
 * ServiceLocator creates exactly one of these for the whole process and gives it to
 * CallRepository. Nothing else should call [getInstance] directly.
 *
 * KOTLIN NOTE — `abstract class` + generated implementation
 * --------------------------------------------------------
 * You never implement [callRecordDao]. KSP generates `CallTrackDatabase_Impl` during
 * the build. If the IDE shows it as unresolved, run a build — the generated sources
 * appear under app/build/generated/ksp/.
 */
@Database(
    entities = [CallRecordEntity::class],
    // v2: added CallRecordEntity.cachedName. With fallbackToDestructiveMigration below,
    // bumping this simply drops and rebuilds the local DB on first launch of the new
    // build — acceptable because the call log is re-read from the device anyway, so no
    // real data is lost, only the local cache.
    version = 2,
    // Writes a JSON snapshot of the schema to app/schemas on every build (the path is
    // set by the `ksp { arg("room.schemaLocation", ...) }` block in build.gradle.kts).
    // Commit those files: they are what lets you write and test migrations later.
    exportSchema = true
)
@TypeConverters(CallTypeConverters::class)
abstract class CallTrackDatabase : RoomDatabase() {

    abstract fun callRecordDao(): CallRecordDao

    /**
     * KOTLIN NOTE — `companion object` holds what Java would mark `static`.
     * Reached as `CallTrackDatabase.getInstance(context)`.
     */
    companion object {
        private const val DATABASE_NAME = "calltrack.db"

        /**
         * KOTLIN NOTE — `@Volatile` means the same thing as in Java: writes are visible
         * to other threads immediately. Needed because the double-checked lock below
         * is read outside the `synchronized` block.
         */
        @Volatile
        private var instance: CallTrackDatabase? = null

        /**
         * One database per process. Opening a second connection to the same file from
         * a second instance causes locking errors and stale reads — easy to hit here
         * because the WorkManager worker runs in the same process as the UI.
         */
        fun getInstance(context: Context): CallTrackDatabase =
            // `?:` runs the right side only when the left is null.
            instance ?: synchronized(this) {
                instance ?: build(context).also { instance = it }
            }

        private fun build(context: Context): CallTrackDatabase =
            Room.databaseBuilder(
                // applicationContext, never an Activity — holding an Activity in a
                // process-lifetime singleton leaks the whole screen.
                context.applicationContext,
                CallTrackDatabase::class.java,
                DATABASE_NAME
            )
                // TODO: Before your first release that changes the schema, replace this
                //  with a real Migration. `fallbackToDestructiveMigration` DELETES the
                //  user's database when the version number changes — acceptable while
                //  you are still iterating, data loss once staff are relying on it.
                .fallbackToDestructiveMigration(dropAllTables = true)
                .build()
    }
}
