package com.example.data.offline

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [QueuedOperationEntity::class, ApmcQueuedOperationEntity::class],
    version = 2,
    exportSchema = false
)
abstract class OfflineQueueDatabase : RoomDatabase() {
    abstract fun queueDao(): OfflineQueueDao
    abstract fun apmcQueueDao(): ApmcOfflineQueueDao

    companion object {
        @Volatile
        private var INSTANCE: OfflineQueueDatabase? = null

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `offline_apmc_queue` (
                        `operationId` TEXT NOT NULL,
                        `ownerId` TEXT NOT NULL,
                        `idempotencyKey` TEXT NOT NULL,
                        `collection` TEXT NOT NULL,
                        `opType` TEXT NOT NULL,
                        `targetDocId` TEXT NOT NULL,
                        `summaryLabel` TEXT NOT NULL,
                        `payloadJson` TEXT NOT NULL,
                        `expectedUpdatedAtMs` INTEGER NOT NULL,
                        `expectedVersionHash` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `conflictMessage` TEXT NOT NULL,
                        `serverDocCode` TEXT NOT NULL,
                        `serverSnapshotJson` TEXT NOT NULL,
                        `attemptCount` INTEGER NOT NULL,
                        `lastError` TEXT NOT NULL,
                        `createdAtMs` INTEGER NOT NULL,
                        `updatedAtMs` INTEGER NOT NULL,
                        PRIMARY KEY(`operationId`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_offline_apmc_queue_idempotencyKey` ON `offline_apmc_queue` (`idempotencyKey`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_offline_apmc_queue_ownerId_status_createdAtMs` ON `offline_apmc_queue` (`ownerId`, `status`, `createdAtMs`)"
                )
            }
        }

        fun getInstance(context: Context): OfflineQueueDatabase =
            INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    OfflineQueueDatabase::class.java,
                    "bharat_hisab_outbox.db"
                ).addMigrations(MIGRATION_1_2).build().also { INSTANCE = it }
            }
    }
}
