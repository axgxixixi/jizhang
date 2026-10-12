package app.axg.test.data.db

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * 本地账本数据库（替代原 pending / ledger 两个 DataStore；会话仍走 DataStore）。
 *
 * v1 是首版（从 DataStore 切换时旧数据不导入，直接以空库启动）。
 * v2 增加预算提醒设置表（budget_settings）。
 * `exportSchema` 保留在 `app/schemas/`，将来升版本时照着写迁移。
 */
@Database(
    entities = [
        PendingItemEntity::class,
        QueueMetaEntity::class,
        CachedTransactionEntity::class,
        CacheMetaEntity::class,
        BudgetSettingEntity::class,
    ],
    version = 2,
    exportSchema = true,
)
abstract class LedgerDatabase : RoomDatabase() {

    abstract fun pendingDao(): PendingQueueDao

    abstract fun cacheDao(): LedgerCacheDao

    abstract fun budgetDao(): BudgetDao

    companion object {
        @Volatile
        private var instance: LedgerDatabase? = null

        /**
         * v1 → v2：新增预算设置表。纯增表，旧数据无迁移动作。
         * DDL 与导出的 2.json 逐字一致（schema 校验按它比对）。
         */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `budget_settings` (" +
                        "`kind` TEXT NOT NULL, " +
                        "`amount_cents` INTEGER NOT NULL, " +
                        "`period` TEXT NOT NULL, " +
                        "`threshold` INTEGER NOT NULL, " +
                        "`last_notified_key` TEXT NOT NULL, " +
                        "PRIMARY KEY(`kind`))"
                )
            }
        }

        /** 进程唯一实例（Room 的 builder 每调一次都会开新的连接池，必须单例）。 */
        fun get(context: Context): LedgerDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    LedgerDatabase::class.java,
                    "ledger.db",
                )
                    .addMigrations(MIGRATION_1_2)
                    .build()
                    .also { instance = it }
            }
    }
}