package com.jianji.app.data.db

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
 * v3 增加分类列与账单页分页索引（分类目前只存本地，不发服务端）。
 * `exportSchema` 保留在 `app/schemas/`，将来升版本时照着写迁移。
 */
@Database(
    entities = [
        PendingItemEntity::class,
        QueueMetaEntity::class,
        CachedTransactionEntity::class,
        CacheMetaEntity::class,
        BudgetSettingEntity::class,
        CategoryOverrideEntity::class,
    ],
    version = 3,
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

        /**
         * v2 → v3：两张条目表新增分类列，并补上查询索引。
         *
         * - `ADD COLUMN ... NOT NULL DEFAULT 'pending'`：SQLite 对 NOT NULL 新列的硬性
         *   要求；**实体侧 `@ColumnInfo(defaultValue = "'pending'")` 必须与此逐字一致**，
         *   否则 Room 打开库时逐列校验不过（defaultValue 也在比对范围内）。
         * - 存量行按 origin 回溯：手动记的归「其他」（当时没有分类可选，不是"待确认"），
         *   通知记的保持「待确认」——与新版的语义一致。
         * - 索引照 Room 的命名规则 `index_<表>_<列>`（schema 校验按名字逐字比对）。
         */
        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    "ALTER TABLE `cached_transactions` " +
                        "ADD COLUMN `category` TEXT NOT NULL DEFAULT 'pending'"
                )
                connection.execSQL(
                    "ALTER TABLE `pending_items` " +
                        "ADD COLUMN `category` TEXT NOT NULL DEFAULT 'pending'"
                )
                connection.execSQL(
                    "UPDATE `cached_transactions` SET `category` = 'other' " +
                        "WHERE `origin` = 'manual'"
                )
                connection.execSQL(
                    "UPDATE `pending_items` SET `category` = 'other' " +
                        "WHERE `origin` = 'manual'"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cached_transactions_occurred_at` " +
                        "ON `cached_transactions` (`occurred_at`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cached_transactions_client_key` " +
                        "ON `cached_transactions` (`client_key`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_cached_transactions_category` " +
                        "ON `cached_transactions` (`category`)"
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_pending_items_occurred_at` " +
                        "ON `pending_items` (`occurred_at`)"
                )
                // 分类覆盖表：显式分类的固化存储（上传出队后刷新回填的依据）
                connection.execSQL(
                    "CREATE TABLE IF NOT EXISTS `category_overrides` (" +
                        "`client_key` TEXT NOT NULL, " +
                        "`category` TEXT NOT NULL, " +
                        "`updated_at` INTEGER NOT NULL, " +
                        "PRIMARY KEY(`client_key`))"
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
                    .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
                    .build()
                    .also { instance = it }
            }
    }
}