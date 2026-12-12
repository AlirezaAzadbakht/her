package com.her.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.her.domain.AgentRunStatus
import com.her.domain.AgentRunType
import com.her.domain.CalendarSource
import com.her.domain.CommitmentStatus
import com.her.domain.ConfirmationKind
import com.her.domain.Feeling
import com.her.domain.GoalStatus
import com.her.domain.GroceryStatus
import com.her.domain.MemorySource
import com.her.domain.MemoryStatus
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.domain.OpenLoopStatus
import com.her.domain.ProjectStatus
import com.her.domain.QueueStatus
import com.her.domain.ReminderRepeat
import com.her.domain.ReminderStatus
import com.her.domain.ReminderTrigger
import com.her.domain.TaskStatus

const val DB_VERSION = 18

class HerConverters {
    @TypeConverter fun messageRole(v: MessageRole?): String? = v?.name
    @TypeConverter fun toMessageRole(v: String?): MessageRole? = v?.let { MessageRole.valueOf(it) }
    @TypeConverter fun messageStatus(v: MessageStatus?): String? = v?.name
    @TypeConverter fun toMessageStatus(v: String?): MessageStatus? = v?.let { MessageStatus.valueOf(it) }
    @TypeConverter fun memorySource(v: MemorySource?): String? = v?.name
    @TypeConverter fun toMemorySource(v: String?): MemorySource? = v?.let { MemorySource.valueOf(it) }
    @TypeConverter fun memoryStatus(v: MemoryStatus?): String? = v?.name
    @TypeConverter fun toMemoryStatus(v: String?): MemoryStatus? = v?.let { MemoryStatus.valueOf(it) }
    @TypeConverter fun projectStatus(v: ProjectStatus?): String? = v?.name
    @TypeConverter fun toProjectStatus(v: String?): ProjectStatus? = v?.let { ProjectStatus.valueOf(it) }
    @TypeConverter fun goalStatus(v: GoalStatus?): String? = v?.name
    @TypeConverter fun toGoalStatus(v: String?): GoalStatus? = v?.let { GoalStatus.valueOf(it) }
    @TypeConverter fun taskStatus(v: TaskStatus?): String? = v?.name
    @TypeConverter fun toTaskStatus(v: String?): TaskStatus? = v?.let { TaskStatus.valueOf(it) }
    @TypeConverter fun commitmentStatus(v: CommitmentStatus?): String? = v?.name
    @TypeConverter fun toCommitmentStatus(v: String?): CommitmentStatus? = v?.let { CommitmentStatus.valueOf(it) }
    @TypeConverter fun openLoopStatus(v: OpenLoopStatus?): String? = v?.name
    @TypeConverter fun toOpenLoopStatus(v: String?): OpenLoopStatus? = v?.let { OpenLoopStatus.valueOf(it) }
    @TypeConverter fun groceryStatus(v: GroceryStatus?): String? = v?.name
    @TypeConverter fun toGroceryStatus(v: String?): GroceryStatus? = v?.let { GroceryStatus.valueOf(it) }
    @TypeConverter fun queueStatus(v: QueueStatus?): String? = v?.name
    @TypeConverter fun toQueueStatus(v: String?): QueueStatus? = v?.let { QueueStatus.valueOf(it) }
    @TypeConverter fun calendarSource(v: CalendarSource?): String? = v?.name
    @TypeConverter fun toCalendarSource(v: String?): CalendarSource? = v?.let { CalendarSource.valueOf(it) }
    @TypeConverter fun agentRunType(v: AgentRunType?): String? = v?.name
    @TypeConverter fun toAgentRunType(v: String?): AgentRunType? = v?.let { AgentRunType.valueOf(it) }
    @TypeConverter fun agentRunStatus(v: AgentRunStatus?): String? = v?.name
    @TypeConverter fun toAgentRunStatus(v: String?): AgentRunStatus? = v?.let { AgentRunStatus.valueOf(it) }
    @TypeConverter fun confirmationKind(v: ConfirmationKind?): String? = v?.name
    @TypeConverter fun toConfirmationKind(v: String?): ConfirmationKind? = v?.let { ConfirmationKind.valueOf(it) }
    @TypeConverter fun reminderTrigger(v: ReminderTrigger?): String? = v?.name
    @TypeConverter fun toReminderTrigger(v: String?): ReminderTrigger? = v?.let { ReminderTrigger.valueOf(it) }
    @TypeConverter fun reminderStatus(v: ReminderStatus?): String? = v?.name
    @TypeConverter fun toReminderStatus(v: String?): ReminderStatus? = v?.let { ReminderStatus.valueOf(it) }
    @TypeConverter fun reminderRepeat(v: ReminderRepeat?): String? = v?.name
    @TypeConverter fun toReminderRepeat(v: String?): ReminderRepeat? = v?.let { ReminderRepeat.valueOf(it) }
    @TypeConverter fun feeling(v: Feeling?): String? = v?.name
    @TypeConverter fun toFeeling(v: String?): Feeling? = v?.let { Feeling.valueOf(it) }
}

@Database(
    entities = [
        ChatMessageEntity::class,
        ChatMessageFtsEntity::class,
        ShortTermMemoryEntity::class,
        ShortTermMemoryFtsEntity::class,
        LongTermMemoryEntity::class,
        LongTermMemoryFtsEntity::class,
        UserProfileEntity::class,
        UserUnderstandingEntity::class,
        PersonEntity::class,
        ProjectEntity::class,
        GoalEntity::class,
        TaskEntity::class,
        CommitmentEntity::class,
        OpenLoopEntity::class,
        RoutineEntity::class,
        GroceryEntity::class,
        ImportantDateEntity::class,
        RecurringResponsibilityEntity::class,
        CalendarEventEntity::class,
        MemoryRelationshipEntity::class,
        AgentStateEntity::class,
        AgentQueueEntity::class,
        ActivityLogEntity::class,
        AgentRunEntity::class,
        ApiUsageEntity::class,
        DebugEventEntity::class,
        PendingConfirmationEntity::class,
        MemoryEmbeddingEntity::class,
        ReminderEntity::class,
        FeelingEntity::class,
        LearningRecord::class,
        CompanionRecord::class,
        WonderingRecord::class,
        PersonaTrait::class,
        ExpenseEntity::class,
        PlaceEntity::class,
    ],
    version = DB_VERSION,
    // app/schemas keeps each version's schema, so MigrationTest can build a real old database. Commit the new one on a bump.
    exportSchema = true,
)
@TypeConverters(HerConverters::class)
abstract class HerDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao
    abstract fun memoryDao(): MemoryDao
    abstract fun profileDao(): ProfileDao
    abstract fun userUnderstandingDao(): UserUnderstandingDao
    abstract fun personDao(): PersonDao
    abstract fun projectDao(): ProjectDao
    abstract fun goalDao(): GoalDao
    abstract fun taskDao(): TaskDao
    abstract fun commitmentDao(): CommitmentDao
    abstract fun openLoopDao(): OpenLoopDao
    abstract fun routineDao(): RoutineDao
    abstract fun groceryDao(): GroceryDao
    abstract fun importantDateDao(): ImportantDateDao
    abstract fun responsibilityDao(): ResponsibilityDao
    abstract fun calendarDao(): CalendarDao
    abstract fun relationshipDao(): RelationshipDao
    abstract fun agentDao(): AgentDao
    abstract fun logDao(): LogDao
    abstract fun confirmationDao(): ConfirmationDao
    abstract fun embeddingDao(): EmbeddingDao
    abstract fun reminderDao(): ReminderDao
    abstract fun learningDao(): LearningDao
    abstract fun companionDao(): CompanionDao
    abstract fun wonderingDao(): WonderingDao
    abstract fun feelingDao(): FeelingDao
    abstract fun personaDao(): PersonaDao
    abstract fun expenseDao(): ExpenseDao
    abstract fun placeDao(): PlaceDao

    companion object {
        /** The app's database, or a backup being checked under another file name. */
        fun build(context: Context, name: String = "her.db"): HerDatabase =
            Room.databaseBuilder(context, HerDatabase::class.java, name)
                .addMigrations(*ALL_MIGRATIONS)
                .build()

        /** Skips a column that is already there, so a migration can safely run over a schema that has it. */
        private fun addColumn(db: SupportSQLiteDatabase, table: String, column: String, definition: String) {
            val exists = db.query("PRAGMA table_info(`$table`)").use { c ->
                val name = c.getColumnIndexOrThrow("name")
                generateSequence { if (c.moveToNext()) c.getString(name) else null }.any { it == column }
            }
            if (!exists) db.execSQL("ALTER TABLE `$table` ADD COLUMN `$column` $definition")
        }

        /** Tasks and list items can be starred for Today, and a task can repeat. */
        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumn(db, "tasks", "starred", "INTEGER NOT NULL DEFAULT 0")
                addColumn(db, "tasks", "repeat", "TEXT")
                addColumn(db, "groceries", "starred", "INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** Tasks can be put in their own order on the Lists tab. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumn(db, "tasks", "position", "INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** List items get a due date, and done items and tasks keep the day they were done. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumn(db, "groceries", "dueAt", "INTEGER")
                addColumn(db, "groceries", "doneAt", "INTEGER")
                addColumn(db, "tasks", "doneAt", "INTEGER")
                db.execSQL("UPDATE groceries SET doneAt = updatedAt WHERE status = 'PURCHASED' AND doneAt IS NULL")
                db.execSQL("UPDATE tasks SET doneAt = updatedAt WHERE status = 'DONE' AND doneAt IS NULL")
            }
        }

        /** Named lists become ordered checklists that can be ticked by hand. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumn(db, "groceries", "position", "INTEGER NOT NULL DEFAULT 0")
                addColumn(db, "groceries", "userEditedAt", "INTEGER")
            }
        }

        /** Saved places for place reminders. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `places` (`id` TEXT NOT NULL, `name` TEXT NOT NULL,
                    `lat` REAL NOT NULL, `lng` REAL NOT NULL, `radiusM` REAL NOT NULL, `createdAt` INTEGER NOT NULL,
                    `updatedAt` INTEGER NOT NULL, `deviceId` TEXT NOT NULL, `version` INTEGER NOT NULL,
                    `deletedAt` INTEGER, PRIMARY KEY(`id`))""")
            }
        }

        /** The money log. */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `expenses` (
                        `id` TEXT NOT NULL,
                        `amount` REAL NOT NULL,
                        `currency` TEXT,
                        `what` TEXT NOT NULL,
                        `category` TEXT,
                        `spentAt` INTEGER NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Groceries become one of many named lists; existing rows stay on the groceries list. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumn(db, "groceries", "list", "TEXT NOT NULL DEFAULT 'groceries'")
            }
        }

        /** Her personality traits; rows are seeded from her name on first read, not here. */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `persona_traits` (`trait` TEXT NOT NULL, `value` REAL NOT NULL,
                    `seed` REAL NOT NULL, `target` REAL, `reason` TEXT, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`trait`))""")
            }
        }

        /** Drive sync and Google Tasks are gone: drop their tables, Google calendar mirrors, and the task id column. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS `sync_ops`")
                db.execSQL("DROP TABLE IF EXISTS `sync_cursors`")
                db.execSQL("DELETE FROM `calendar_events` WHERE `source` = 'GOOGLE'")
                // DROP COLUMN needs SQLite 3.35; minSdk 29 ships older, so rebuild the table.
                val columns = "`id`, `title`, `description`, `status`, `dueAt`, `relatedProjectId`, `relatedGoalId`, `createdAt`, `updatedAt`, `deviceId`, `version`, `deletedAt`"
                db.execSQL("""CREATE TABLE IF NOT EXISTS `tasks_new` (`id` TEXT NOT NULL, `title` TEXT NOT NULL,
                    `description` TEXT, `status` TEXT NOT NULL, `dueAt` INTEGER, `relatedProjectId` TEXT,
                    `relatedGoalId` TEXT, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                    `deviceId` TEXT NOT NULL, `version` INTEGER NOT NULL, `deletedAt` INTEGER, PRIMARY KEY(`id`))""")
                db.execSQL("INSERT INTO `tasks_new` ($columns) SELECT $columns FROM `tasks`")
                db.execSQL("DROP TABLE `tasks`")
                db.execSQL("ALTER TABLE `tasks_new` RENAME TO `tasks`")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                addColumn(db, "reminders", "alarm", "INTEGER NOT NULL DEFAULT 0")
                addColumn(db, "api_usage", "cachedInputTokens", "INTEGER NOT NULL DEFAULT 0")
                addColumn(db, "api_usage", "backgroundTokens", "INTEGER NOT NULL DEFAULT 0")
                addColumn(db, "tasks", "googleTaskId", "TEXT")
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `wondering` (
                    `id` TEXT NOT NULL, `sourceId` TEXT NOT NULL, `status` TEXT NOT NULL,
                    `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                    `deviceId` TEXT NOT NULL, `version` INTEGER NOT NULL, `deletedAt` INTEGER,
                    PRIMARY KEY(`id`))""")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `companion_records` (
                    `id` TEXT NOT NULL, `parentId` TEXT NOT NULL, `kind` TEXT NOT NULL,
                    `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                    `deviceId` TEXT NOT NULL, `version` INTEGER NOT NULL, `deletedAt` INTEGER,
                    PRIMARY KEY(`id`))""")
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""CREATE TABLE IF NOT EXISTS `learning_records` (
                    `id` TEXT NOT NULL, `pathId` TEXT NOT NULL, `kind` TEXT NOT NULL,
                    `content` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL,
                    `deviceId` TEXT NOT NULL, `version` INTEGER NOT NULL, `deletedAt` INTEGER,
                    PRIMARY KEY(`id`))""")
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_understandings` (
                        `id` TEXT NOT NULL,
                        `facet` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `confidence` REAL NOT NULL,
                        `importance` REAL NOT NULL,
                        `source` TEXT NOT NULL,
                        `sourceMessageId` TEXT,
                        `status` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `memory_embeddings` (
                        `memoryId` TEXT NOT NULL,
                        `model` TEXT NOT NULL,
                        `contentHash` TEXT NOT NULL,
                        `dimensions` INTEGER NOT NULL,
                        `vector` BLOB NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        PRIMARY KEY(`memoryId`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `reminders` (
                        `id` TEXT NOT NULL,
                        `message` TEXT NOT NULL,
                        `trigger` TEXT NOT NULL,
                        `fireAt` INTEGER,
                        `repeat` TEXT NOT NULL,
                        `personId` TEXT,
                        `place` TEXT,
                        `onlyIfEntityType` TEXT,
                        `onlyIfEntityId` TEXT,
                        `status` TEXT NOT NULL,
                        `firedAt` INTEGER,
                        `sourceMessageId` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feelings` (
                        `id` TEXT NOT NULL,
                        `feeling` TEXT NOT NULL,
                        `intensity` REAL NOT NULL,
                        `note` TEXT,
                        `sourceMessageId` TEXT,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deviceId` TEXT NOT NULL,
                        `version` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
            }
        }

        /** Every step from version 1 up, in order. Add a new one here when DB_VERSION goes up. */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(
            MIGRATION_1_2,
            MIGRATION_2_3,
            MIGRATION_3_4,
            MIGRATION_4_5,
            MIGRATION_5_6,
            MIGRATION_6_7,
            MIGRATION_7_8,
            MIGRATION_8_9,
            MIGRATION_9_10,
            MIGRATION_10_11,
            MIGRATION_11_12,
            MIGRATION_12_13,
            MIGRATION_13_14,
            MIGRATION_14_15,
            MIGRATION_15_16,
            MIGRATION_16_17,
            MIGRATION_17_18,
        )
    }
}
