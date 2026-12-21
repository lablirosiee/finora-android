package com.example.finora.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ExpenseEntity::class,
        AllowanceEntity::class,
        ForecastEntity::class
    ],
    version = 13,
    exportSchema = false
)
@TypeConverters(Converters::class)
abstract class AppDatabase : RoomDatabase() {

    abstract fun expenseDao(): ExpenseDao

    abstract fun allowanceDao(): AllowanceDao

    abstract fun forecastDao(): ForecastDao

    companion object {

        @Volatile
        private var INSTANCE: AppDatabase? = null


        // =====================================================
        // MIGRATION 10 -> 11
        // =====================================================

        private val MIGRATION_10_11 =
            object : Migration(10, 11) {

                override fun migrate(
                    database: SupportSQLiteDatabase
                ) {

                    database.execSQL(
                        """
                        ALTER TABLE allowances
                        ADD COLUMN essentialBudget REAL NOT NULL DEFAULT 0
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        ALTER TABLE allowances
                        ADD COLUMN nonEssentialBudget REAL NOT NULL DEFAULT 0
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        ALTER TABLE allowances
                        ADD COLUMN allocationMethod TEXT NOT NULL DEFAULT 'Amount'
                        """.trimIndent()
                    )
                }
            }


        // =====================================================
        // MIGRATION 11 -> 12
        // =====================================================

        private val MIGRATION_11_12 =
            object : Migration(11, 12) {

                override fun migrate(
                    database: SupportSQLiteDatabase
                ) {

                    database.execSQL(
                        """
                        ALTER TABLE allowances
                        ADD COLUMN setBy TEXT NOT NULL DEFAULT 'Student'
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        ALTER TABLE allowances
                        ADD COLUMN setByUserId TEXT NOT NULL DEFAULT ''
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        ALTER TABLE allowances
                        ADD COLUMN categoryAllocationConfigured INTEGER NOT NULL DEFAULT 0
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        UPDATE allowances
                        SET setBy = 'Student'
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        UPDATE allowances
                        SET setByUserId = userId
                        WHERE setByUserId = ''
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        UPDATE allowances
                        SET categoryAllocationConfigured =
                            CASE
                                WHEN allowanceAmount > 0
                                 AND ABS(
                                     (essentialBudget + nonEssentialBudget)
                                     - allowanceAmount
                                 ) <= 0.01
                                THEN 1
                                ELSE 0
                            END
                        """.trimIndent()
                    )
                }
            }


        // =====================================================
        // MIGRATION 12 -> 13
        // =====================================================
        //
        // Version 13 adds a stable cycleId.
        //
        // Existing records are NOT deleted. Older cycles receive
        // a deterministic legacy ID based on values already stored
        // in the row so they can be matched with old Firebase data.
        // =====================================================

        private val MIGRATION_12_13 =
            object : Migration(12, 13) {

                override fun migrate(
                    database: SupportSQLiteDatabase
                ) {

                    database.execSQL(
                        """
                        ALTER TABLE allowances
                        ADD COLUMN cycleId TEXT NOT NULL DEFAULT ''
                        """.trimIndent()
                    )

                    database.execSQL(
                        """
                        UPDATE allowances
                        SET cycleId =
                            'legacy_' ||
                            userId || '_' ||
                            cycleStartDate || '_' ||
                            createdAt
                        WHERE cycleId = ''
                        """.trimIndent()
                    )
                }
            }


        // =====================================================
        // DATABASE INSTANCE
        // =====================================================

        fun getDatabase(
            context: Context
        ): AppDatabase {

            return INSTANCE
                ?: synchronized(this) {

                    val instance =
                        Room.databaseBuilder(
                            context.applicationContext,
                            AppDatabase::class.java,
                            "finora_db"
                        )
                            .addMigrations(
                                MIGRATION_10_11,
                                MIGRATION_11_12,
                                MIGRATION_12_13
                            )
                            /*
                             * Kept for compatibility with older,
                             * unsupported database versions.
                             *
                             * IMPORTANT:
                             * Supported 12 -> 13 upgrades now use an
                             * explicit non-destructive migration.
                             */
                            .fallbackToDestructiveMigration()
                            .build()

                    INSTANCE = instance

                    instance
                }
        }
    }
}
