package com.her.data.repository

import androidx.room.withTransaction
import com.her.agent.runner.TurnWrites
import com.her.data.db.LearningRecord

import com.her.core.QuietHours
import com.her.core.ftsQuery
import com.her.core.lexicalOverlap
import com.her.core.newId
import com.her.data.db.ActivityLogEntity
import com.her.data.db.AgentQueueEntity
import com.her.data.db.AgentRunEntity
import com.her.data.db.AgentStateEntity
import com.her.data.db.ApiUsageEntity
import com.her.data.db.CalendarEventEntity
import com.her.data.db.ChatMessageEntity
import com.her.data.db.CommitmentEntity
import com.her.data.db.DebugEventEntity
import com.her.data.db.FeelingEntity
import com.her.data.db.GoalEntity
import com.her.data.db.GroceryEntity
import com.her.data.db.HerDatabase
import com.her.data.db.ImportantDateEntity
import com.her.data.db.LongTermMemoryEntity
import com.her.data.db.MemoryRelationshipEntity
import com.her.data.db.OpenLoopEntity
import com.her.data.db.PendingConfirmationEntity
import com.her.data.db.PersonaTrait
import com.her.data.db.PersonEntity
import com.her.data.db.ProjectEntity
import com.her.data.db.RecurringResponsibilityEntity
import com.her.data.db.ReminderEntity
import com.her.data.db.RoutineEntity
import com.her.data.db.seedTraits
import com.her.data.db.nameKey
import com.her.data.db.specialTraits
import com.her.data.db.stepped
import com.her.data.db.ShortTermMemoryEntity
import com.her.data.db.TRAITS
import com.her.data.db.TaskEntity
import com.her.data.db.UserProfileEntity
import com.her.data.db.UserUnderstandingEntity
import com.her.data.secure.AppSettingsStore
import com.her.domain.ActivityLogEntry
import com.her.domain.AgentQueueItem
import com.her.domain.AgentRun
import com.her.domain.AgentRunType
import com.her.domain.AgentStateEntry
import com.her.domain.ApiUsageDay
import com.her.domain.CalendarEvent
import com.her.domain.ChatMessage
import com.her.domain.Commitment
import com.her.domain.REPEATS
import com.her.domain.FollowUp
import com.her.domain.waitingLoopStatus
import com.her.domain.nextDue
import com.her.domain.DebugEvent
import com.her.domain.CommitmentStatus
import com.her.domain.OpenLoopStatus
import com.her.domain.Feeling
import com.her.domain.Goal
import com.her.domain.HerFeeling
import com.her.domain.GroceryItem
import com.her.domain.GroceryStatus
import com.her.domain.ImportantDate
import com.her.domain.LongTermMemory
import com.her.domain.MAX_ITEM_LENGTH
import com.her.domain.MemoryRelationship
import com.her.domain.MemoryStatus
import com.her.domain.MessageRole
import com.her.domain.MessageStatus
import com.her.domain.OpenLoop
import com.her.domain.PendingConfirmation
import com.her.domain.Person
import com.her.domain.Project
import com.her.domain.RecurringResponsibility
import com.her.domain.Reminder
import com.her.domain.Routine
import com.her.domain.ShortTermMemory
import com.her.domain.TaskItem
import com.her.domain.TaskStatus
import com.her.domain.UserProfile
import com.her.domain.UserUnderstanding
import java.time.LocalDate
import com.her.core.SystemTimeProvider
import com.her.core.TimeProvider
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import com.her.domain.CalendarSource
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import org.json.JSONObject

/** Long-term memory category for Her's dated notes of past days, weeks and months. */
const val EPISODE_CATEGORY = "episode"
/** Verbatim excerpt of a user message, keyed by its source. */
const val MOMENT_CATEGORY = "shared_moment"

private const val LOG_KEEP_MS = 14L * 24 * 60 * 60 * 1000

class HerRepository(
    val db: HerDatabase,
    private val settings: AppSettingsStore,
    val clock: TimeProvider = SystemTimeProvider(),
) {
    private val chatDao get() = db.chatDao()
    private val memoryDao get() = db.memoryDao()
    val deviceId: String get() = settings.read().deviceId

    private fun nowMillis(): Long = clock.nowMillis()

    /** The profile timezone, so "today" means the user's day, not the device's. */
    suspend fun profileZone(): ZoneId =
        runCatching { ZoneId.of(getProfile().timezone ?: clock.zoneId().id) }.getOrDefault(clock.zoneId())

    suspend fun now(): ZonedDateTime = Instant.ofEpochMilli(nowMillis()).atZone(profileZone())

    suspend fun today(): LocalDate = now().toLocalDate()

    /** Quiet hours are read on the user's clock, not the device's. */
    suspend fun inQuietHours(hours: QuietHours): Boolean = hours.contains(now().toLocalTime())

    fun newChatMessage(
        role: MessageRole,
        content: String,
        status: MessageStatus,
        metadataJson: String? = null,
    ): ChatMessage {
        val now = nowMillis()
        return ChatMessage(
            id = newId(),
            role = role,
            content = content,
            createdAt = now,
            updatedAt = now,
            deviceId = deviceId,
            version = 1,
            deletedAt = null,
            status = status,
            metadataJson = metadataJson,
        )
    }

    fun observeLatestAssistant(): Flow<ChatMessage?> =
        chatDao.observeLatestByRole(MessageRole.ASSISTANT).map { it?.toDomain() }

    fun observePendingCount(): Flow<Int> = chatDao.observePendingCount()

    suspend fun pendingUserMessages(): List<ChatMessage> = chatDao.pending().map { it.toDomain() }

    suspend fun markSent(ids: List<String>) {
        if (ids.isEmpty()) return
        val at = nowMillis()
        chatDao.markStatus(ids, MessageStatus.SENT, at)
    }

    suspend fun recentMessages(limit: Int): List<ChatMessage> =
        chatDao.recent(limit).reversed().map { it.toDomain() }

    suspend fun getMessage(id: String): ChatMessage? = chatDao.get(id)?.toDomain()

    suspend fun lastUserMessage(): ChatMessage? = chatDao.latestByRole(MessageRole.USER)?.toDomain()
    suspend fun userMessagesBetween(from: Long, to: Long): List<ChatMessage> = chatDao.between(from, to).map { it.toDomain() }

    suspend fun searchChat(query: String, limit: Int): List<ChatMessage> {
        val match = ftsQuery(query) ?: return emptyList()
        val hits = runCatching { chatDao.search(match, limit * 4) }.getOrDefault(emptyList()).map { it.toDomain() }
        // Any word may match, so messages sharing more of the query come first; recency breaks ties.
        return hits
            .sortedWith(compareByDescending<ChatMessage> { lexicalOverlap(query, it.content) }.thenByDescending { it.createdAt })
            .take(limit)
    }

    suspend fun saveMessage(message: ChatMessage) {
        chatDao.upsert(message.toEntity())
    }

    suspend fun upsertShort(memory: ShortTermMemory) {
        if (memory.deletedAt != null) { forgetKnowledge(memory.id); return }
        if (knowledgeForgotten(memory.id) || memory.sourceMessageId?.let { knowledgeForgotten(it) } == true) return
        db.embeddingDao().deleteFor(memory.id)
        val retiredAt = getCompanionRecord("superseded:${memory.id}")?.createdAt
        val row = if (retiredAt != null) memory.copy(expiresAt = retiredAt) else memory
        memoryDao.upsertShort(row.toEntity())
    }

    suspend fun upsertLong(memory: LongTermMemory) {
        if (memory.deletedAt != null) { forgetKnowledge(memory.id); return }
        if (knowledgeForgotten(memory.id)) return
        if (memoryDependencies(memory).any { knowledgeForgotten(it) }) { forgetKnowledge(memory.id); return }
        db.embeddingDao().deleteFor(memory.id)
        val superseded = getCompanionRecord("superseded:${memory.id}") != null || memoryDependencies(memory).any { getLong(it)?.status == MemoryStatus.HISTORICAL } || allLong().any { it.id != memory.id && runCatching { JSONObject(it.metadataJson ?: "{}").optString("supersedes") == memory.id }.getOrDefault(false) }
        val row = if (superseded && memory.status == MemoryStatus.ACTIVE) memory.copy(status = MemoryStatus.HISTORICAL) else memory
        memoryDao.upsertLong(row.toEntity())
        val previousId = runCatching { JSONObject(row.metadataJson ?: "{}").optString("supersedes") }.getOrDefault("")
        if (previousId.isNotBlank()) getLong(previousId)?.takeIf { it.deletedAt == null && it.status == MemoryStatus.ACTIVE }?.let {
            upsertLong(it.copy(status = MemoryStatus.HISTORICAL, validUntil = row.validFrom, updatedAt = row.updatedAt, version = it.version + 1))
            invalidateKnowledge(it.id)
        }
    }

    /**
     * Marks a memory as brought up again without touching its content, version or embedding.
     * ponytail: device-local; the value travels whenever the row syncs for another reason. Enqueue a sync op if cross-device strength matters.
     */
    suspend fun confirmLong(id: String, at: Long) = memoryDao.confirmLong(id, at)

    suspend fun getShort(id: String) = memoryDao.getShort(id)?.toDomain()
    suspend fun getLong(id: String) = memoryDao.getLong(id)?.toDomain()
    suspend fun allShort() = memoryDao.allShort().map { it.toDomain() }
    suspend fun allUserUnderstandings() = db.userUnderstandingDao().all().map { it.toDomain() }
    suspend fun activeShort(): List<ShortTermMemory> = memoryDao.activeShort(nowMillis()).map { it.toDomain() }
    suspend fun sharedMoments() = memoryDao.sharedMoments().map { it.toDomain() }
    suspend fun activeLong(): List<LongTermMemory> = memoryDao.longByStatus(MemoryStatus.ACTIVE).map { it.toDomain() }
    suspend fun allLong(): List<LongTermMemory> = memoryDao.allLong().map { it.toDomain() }

    suspend fun searchShort(query: String, limit: Int): List<ShortTermMemory> {
        val match = ftsQuery(query) ?: return emptyList()
        return runCatching { memoryDao.searchShort(match, nowMillis(), limit) }.getOrDefault(emptyList()).map { it.toDomain() }
    }

    suspend fun searchLong(query: String, limit: Int): List<LongTermMemory> {
        val match = ftsQuery(query) ?: return emptyList()
        return runCatching { memoryDao.searchLong(match, limit) }.getOrDefault(emptyList()).map { it.toDomain() }
    }

    suspend fun deleteShort(id: String) = forgetKnowledge(id)

    /** Lets past short-term memories go. Expiry is not forgetting: nothing derived from them is touched. */
    suspend fun expireShortTermMemories(): Int = memoryDao.expireShort(clock.nowMillis())
    suspend fun deleteLong(id: String) = forgetKnowledge(id)

    suspend fun knowledgeForgotten(id: String): Boolean =
        getCompanionRecord("forgotten:$id") != null || getLong(id)?.deletedAt != null || getShort(id)?.deletedAt != null

    private fun memoryDependencies(memory: LongTermMemory): Set<String> = buildSet {
        memory.sourceMessageId?.let { add(it) }
        val array = runCatching { org.json.JSONArray(memory.derivedFromJson ?: "[]") }.getOrNull()
        if (array != null) for (i in 0 until array.length()) add(array.optString(i))
    }

    /** Synced, content-free markers also suppress descendants arriving after the deletion. */
    suspend fun forgetKnowledge(id: String): Unit = db.withTransaction {
        // Episodes summarise whole messages, so forgetting a fact also forgets the episodes that retell its message.
        val sourceMessage = getLong(id)?.sourceMessageId ?: getShort(id)?.sourceMessageId ?: getUserUnderstanding(id)?.sourceMessageId
        val markerId = "forgotten:$id"
        if (getCompanionRecord(markerId) == null) {
            val at = nowMillis()
            saveCompanionRecord(com.her.data.db.CompanionRecord(markerId, markerId, "FORGOTTEN",
                JSONObject().put("targetId", id).toString(), at, at, deviceId, 1))
        }
        forgetCompanion(id)
        wonderings().filter { it.id == id || it.sourceId == id || id in it.sourceIds() }.forEach {
            saveWondering(it.copy(content = "{}", deletedAt = nowMillis(), updatedAt = nowMillis(), version = it.version + 1))
        }
        getLong(id)?.takeIf { it.deletedAt == null }?.let {
            memoryDao.upsertLong(it.copy(content = "", deletedAt = nowMillis(), updatedAt = nowMillis(), version = it.version + 1).toEntity())
        }
        getShort(id)?.takeIf { it.deletedAt == null }?.let {
            memoryDao.upsertShort(it.copy(content = "", deletedAt = nowMillis(), updatedAt = nowMillis(), version = it.version + 1).toEntity())
        }
        db.embeddingDao().deleteFor(id)
        allLong().filter { id in memoryDependencies(it) }.forEach { forgetKnowledge(it.id) }
        allShort().filter { it.sourceMessageId == id }.forEach { forgetKnowledge(it.id) }
        if (sourceMessage != null) allLong().filter { it.deletedAt == null && (it.category == EPISODE_CATEGORY || it.category == MOMENT_CATEGORY) && sourceMessage in memoryDependencies(it) }
            .forEach { forgetKnowledge(it.id) }
        allUserUnderstandings().filter { it.id == id || it.sourceMessageId == id }.forEach {
            saveUserUnderstanding(it.copy(content = "", status = MemoryStatus.ARCHIVED, deletedAt = nowMillis(), updatedAt = nowMillis(), version = it.version + 1))
        }
    }

    /** Keep evidence, but remove stale derived summaries from current answers until refreshed. */
    suspend fun invalidateKnowledge(id: String): Unit = db.withTransaction {
        wonderings().filter { it.sourceId == id && it.status in setOf("OPEN", "ASKED") }.forEach {
            saveWondering(it.copy(status = "OBSOLETE", updatedAt = nowMillis(), version = it.version + 1))
        }
        allLong().filter { it.status == MemoryStatus.ACTIVE && id in memoryDependencies(it) }.forEach {
            upsertLong(it.copy(status = MemoryStatus.HISTORICAL, validUntil = nowMillis(), updatedAt = nowMillis(), version = it.version + 1))
            invalidateKnowledge(it.id)
        }
        companionRecords().filter { row ->
            val links = row.data().optJSONArray("relatedIds")
            row.parentId == id || (links != null && (0 until links.length()).any { links.optString(it) == id })
        }.forEach { row ->
            if (!row.data().optBoolean("stale")) {
                saveCompanionRecord(row.copy(content = row.data().put("stale", true).toString(), updatedAt = nowMillis(), version = row.version + 1))
                invalidateKnowledge(row.id)
            }
        }
    }

    suspend fun getProfile(): UserProfile {
        val existing = db.profileDao().get(UserProfile.PROFILE_ID)
        if (existing != null) return existing.toDomain()
        val created = UserProfile(
            userName = null,
            assistantName = null,
            timezone = ZoneId.systemDefault().id,
            preferredLanguage = null,
            country = null,
            typicalWakeTime = null,
            typicalSleepTime = null,
            occupationOrStudyContext = null,
            firstUseDate = nowMillis(),
            updatedAt = nowMillis(),
            deviceId = deviceId,
            version = 1,
        )
        db.profileDao().upsert(created.toEntity())
        return created
    }

    suspend fun saveProfile(profile: UserProfile) {
        val previous = db.profileDao().get(UserProfile.PROFILE_ID)
        val previousZone = previous?.timezone
        db.profileDao().upsert(profile.toEntity())
        // Renamed to a name with a story: she becomes that personality. Any other rename keeps who she has become.
        if (previous != null && nameKey(previous.assistantName) != nameKey(profile.assistantName) &&
            specialTraits(profile.assistantName) != null) db.personaDao().clear()
        if (previousZone != null && previousZone != profile.timezone) companionRecords().filter { it.kind == "SCHEDULE" && it.data().optString("zonePolicy") == "PROFILE" }.forEach {
            com.her.companion.refreshScheduleReminder(this, it, com.her.reminders.ReminderAlarms.NONE)
        }
    }

    fun observeProfile(): Flow<UserProfile> = flow {
        emit(getProfile())
        emitAll(
            db.profileDao().observe(UserProfile.PROFILE_ID).map { entity ->
                entity?.toDomain() ?: getProfile()
            },
        )
    }

    suspend fun activeUserUnderstandings(): List<UserUnderstanding> =
        db.userUnderstandingDao().byStatus(MemoryStatus.ACTIVE).map { it.toDomain() }

    suspend fun getUserUnderstanding(id: String) = db.userUnderstandingDao().get(id)?.toDomain()

    suspend fun activeUserUnderstandingByFacet(facet: String) =
        db.userUnderstandingDao().byFacet(facet, MemoryStatus.ACTIVE)?.toDomain()

    suspend fun saveUserUnderstanding(item: UserUnderstanding) {
        if (item.deletedAt == null && (knowledgeForgotten(item.id) || item.sourceMessageId?.let { knowledgeForgotten(it) } == true)) return
        val row = if (getCompanionRecord("superseded:${item.id}") != null && item.status == MemoryStatus.ACTIVE) item.copy(status = MemoryStatus.HISTORICAL) else item
        db.userUnderstandingDao().upsert(row.toEntity())
    }

    suspend fun people() = db.personDao().allActive().map { it.toDomain() }
    suspend fun getPerson(id: String) = db.personDao().get(id)?.toDomain()
    suspend fun searchPeople(q: String) = db.personDao().search("%$q%").map { it.toDomain() }
    suspend fun savePerson(person: Person) {
        db.personDao().upsert(person.toEntity())
    }

    suspend fun projects() = db.projectDao().allActive().map { it.toDomain() }
    fun observeProjects(): Flow<List<Project>> = db.projectDao().observeActive().map { rows -> rows.map { it.toDomain() } }
    suspend fun getProject(id: String) = db.projectDao().get(id)?.toDomain()
    suspend fun searchProjects(q: String) = db.projectDao().search("%$q%").map { it.toDomain() }
    suspend fun saveProject(project: Project) {
        db.projectDao().upsert(project.toEntity())
    }

    suspend fun goals() = db.goalDao().allActive().map { it.toDomain() }
    suspend fun getGoal(id: String) = db.goalDao().get(id)?.toDomain()
    suspend fun saveGoal(goal: Goal) {
        db.goalDao().upsert(goal.toEntity())
    }

    suspend fun tasks() = db.taskDao().allActive().map { it.toDomain() }
    suspend fun getTask(id: String) = db.taskDao().get(id)?.toDomain()
    suspend fun saveTask(task: TaskItem) {
        // A fresh tick on a repeating task (no doneAt yet) sends it round to its next time; one with no date counts from today.
        val rolled = if (task.status == TaskStatus.DONE && task.doneAt == null && task.repeat in REPEATS) {
            val zone = profileZone()
            val from = task.dueAt ?: LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
            task.copy(status = TaskStatus.OPEN, dueAt = nextDue(from, task.repeat!!, zone, nowMillis()))
        } else task
        db.taskDao().upsert(rolled.copy(doneAt = if (rolled.status == TaskStatus.DONE) rolled.doneAt ?: nowMillis() else null).toEntity())
    }

    fun observeTasks(): Flow<List<TaskItem>> = db.taskDao().observeAll().map { rows -> rows.map { it.toDomain() } }

    /** A task they typed on the Lists tab; one typed on Today is starred for it. */
    suspend fun addTask(title: String, starred: Boolean = false) {
        val text = title.trim().take(MAX_ITEM_LENGTH).ifBlank { return }
        val now = nowMillis()
        saveTask(TaskItem(newId(), text, null, TaskStatus.OPEN, null, null, null, now, now, deviceId, 1, null, starred = starred))
    }

    /** A change made by hand on the Lists tab. A dropped task is deleted. */
    suspend fun editTask(id: String, change: (TaskItem) -> TaskItem): Unit = db.withTransaction {
        val task = getTask(id)?.takeIf { it.deletedAt == null } ?: error("Task $id is gone")
        val now = nowMillis()
        val next = change(task)
        saveTask(next.copy(deletedAt = if (next.status == TaskStatus.DROPPED) now else null, updatedAt = now, version = task.version + 1))
    }

    /** Open promises and open waiting-ons, for the People chip of the Lists tab. */
    fun observeFollowUps(): Flow<List<FollowUp>> =
        kotlinx.coroutines.flow.combine(db.commitmentDao().observeAll(), db.companionDao().observeAll()) { promises, records -> promises to records }
            .map { (promises, records) ->
                val promised = promises.filter { it.status == CommitmentStatus.OPEN }.map { FollowUp(it.id, false, it.title, it.promisedTo, it.dueAt) }
                val waiting = records.filter { it.kind == "WAITING" }.mapNotNull { record ->
                    val data = record.data()
                    if (waitingLoopStatus(data.optString("status")) != OpenLoopStatus.OPEN) return@mapNotNull null
                    val loop = getOpenLoop(record.parentId)?.takeIf { it.deletedAt == null && it.status == OpenLoopStatus.OPEN } ?: return@mapNotNull null
                    FollowUp(
                        record.id, true, data.optString("expectedOutcome").ifBlank { loop.description },
                        data.optString("personId").takeIf { it.isNotBlank() }?.let { getPerson(it)?.name },
                        data.optLong("deadline").takeIf { it > 0 }, data.optLong("followUpAt").takeIf { it > 0 },
                    )
                }
                promised + waiting
            }

    /** Ticks, unticks or drops a promise or a waiting-on from the Lists tab; [status] is DONE, OPEN or DROPPED. */
    suspend fun setFollowUp(id: String, status: String): Unit = db.withTransaction {
        val now = nowMillis()
        val promise = getCommitment(id)
        if (promise != null) {
            saveCommitment(promise.copy(status = CommitmentStatus.valueOf(status), updatedAt = now, version = promise.version + 1))
        } else {
            val record = getCompanionRecord(id)?.takeIf { it.deletedAt == null && it.kind == "WAITING" } ?: error("Follow-up $id is gone")
            val waiting = when (status) { "DONE" -> "RESOLVED"; "DROPPED" -> "CANCELLED"; else -> "OPEN" }
            saveCompanionRecord(record.copy(content = record.data().put("status", waiting).toString(), updatedAt = now, version = record.version + 1))
            getOpenLoop(record.parentId)?.let { saveOpenLoop(it.copy(status = waitingLoopStatus(waiting), updatedAt = now, version = it.version + 1)) }
        }
    }

    /** A promise's or waiting-on's words and date, changed by hand. */
    suspend fun editFollowUp(id: String, title: String, dueAt: Long?): Unit = db.withTransaction {
        val now = nowMillis()
        val promise = getCommitment(id)
        if (promise != null) {
            saveCommitment(promise.copy(title = title, dueAt = dueAt, updatedAt = now, version = promise.version + 1))
        } else {
            val record = getCompanionRecord(id)?.takeIf { it.deletedAt == null } ?: error("Follow-up $id is gone")
            val data = record.data().put("expectedOutcome", title).put("deadline", dueAt ?: JSONObject.NULL)
            saveCompanionRecord(record.copy(content = data.toString(), updatedAt = now, version = record.version + 1))
        }
    }

    suspend fun commitments() = db.commitmentDao().allActive().map { it.toDomain() }
    suspend fun getCommitment(id: String) = db.commitmentDao().get(id)?.toDomain()
    suspend fun saveCommitment(item: Commitment) {
        db.commitmentDao().upsert(item.toEntity())
    }

    suspend fun openLoops() = db.openLoopDao().allActive().map { it.toDomain() }
    suspend fun getOpenLoop(id: String) = db.openLoopDao().get(id)?.toDomain()
    suspend fun saveOpenLoop(item: OpenLoop) {
        db.openLoopDao().upsert(item.toEntity())
    }

    suspend fun routines() = db.routineDao().allActive().map { it.toDomain() }
    suspend fun getRoutine(id: String) = db.routineDao().get(id)?.toDomain()
    suspend fun saveRoutine(item: Routine) {
        db.routineDao().upsert(item.toEntity())
    }

    /** Items on every list; filter on [GroceryItem.list] for one. */
    suspend fun groceries() = db.groceryDao().allActive().map { it.toDomain() }
    suspend fun getGrocery(id: String) = db.groceryDao().get(id)?.toDomain()
    suspend fun saveGrocery(item: GroceryItem) {
        val bought = item.status == GroceryStatus.PURCHASED
        // A fresh tick (no doneAt yet) is one more buy, which is what "buy again" learns from.
        val buys = if (bought && item.doneAt == null) item.recurrenceScore + 1 else item.recurrenceScore
        db.groceryDao().upsert(item.copy(doneAt = if (bought) item.doneAt ?: nowMillis() else null, recurrenceScore = buys).toEntity())
    }

    fun observeList(list: String): Flow<List<GroceryItem>> =
        db.groceryDao().observeList(list).map { rows -> rows.map { it.toDomain() } }

    /** A checkbox tap: no message and no model call; her next turn reads the new state from context. */
    suspend fun setListItemDone(id: String, done: Boolean) =
        editListItem(id) { it.copy(status = if (done) GroceryStatus.PURCHASED else GroceryStatus.ACTIVE) }

    fun observeLists(): Flow<List<GroceryItem>> = db.groceryDao().observeAll().map { rows -> rows.map { it.toDomain() } }

    /** Any change made by hand. A dropped item is deleted; one moved to another list goes to its end. */
    suspend fun editListItem(id: String, change: (GroceryItem) -> GroceryItem): Unit = db.withTransaction {
        val item = getGrocery(id)?.takeIf { it.deletedAt == null } ?: error("List item $id is gone")
        saveByHand(item, change(item))
    }

    private suspend fun saveByHand(before: GroceryItem, after: GroceryItem) {
        val now = nowMillis()
        saveGrocery(
            after.copy(
                position = if (after.list == before.list) after.position else nextListPosition(after.list),
                deletedAt = if (after.status == GroceryStatus.DROPPED) now else null,
                userEditedAt = now,
                updatedAt = now,
                version = before.version + 1,
            ),
        )
    }

    /** An item they typed. One of that name already there, ticked or not, comes back instead of a second copy. */
    suspend fun addListItem(list: String, name: String): Unit = db.withTransaction {
        val text = name.trim().take(MAX_ITEM_LENGTH)
        if (text.isEmpty()) return@withTransaction
        val existing = groceries().firstOrNull { it.list == list && it.name.equals(text, true) }
        val now = nowMillis()
        when {
            existing == null -> saveGrocery(
                GroceryItem(newId(), text, null, null, GroceryStatus.ACTIVE, null, 0.0, null, null, now, now, deviceId, 1, null, list, nextListPosition(list), now),
            )
            // Its old due date belonged to last time.
            existing.status != GroceryStatus.ACTIVE -> saveByHand(existing, existing.copy(status = GroceryStatus.ACTIVE, dueAt = null))
        }
    }

    /**
     * Puts the items of [list] whose ids are in [ids] in that order, ahead of the rest. Positions are ordering,
     * not content, so versions stay.
     */
    suspend fun reorderList(list: String, ids: List<String>): Unit = db.withTransaction {
        val all = listInOrder(list)
        val (moved, rest) = all.partition { it.id in ids }
        (moved.sortedBy { ids.indexOf(it.id) } + rest).forEachIndexed { index, row -> if (row.position != index) saveGrocery(row.copy(position = index)) }
    }

    /** Puts tasks in the order of [ids], from 1: a task added later (position 0) comes first. */
    suspend fun reorderTasks(ids: List<String>): Unit = db.withTransaction {
        ids.forEachIndexed { index, id -> getTask(id)?.takeIf { it.position != index + 1 }?.let { db.taskDao().upsert(it.copy(position = index + 1).toEntity()) } }
    }

    /** Applies [change] to every item on [list], by hand. */
    suspend fun editList(list: String, change: (GroceryItem) -> GroceryItem): Unit = db.withTransaction {
        listInOrder(list).forEach { item -> change(item).let { if (it != item) saveByHand(item, it) } }
    }

    /** False when another list already has that name. */
    suspend fun renameList(from: String, to: String): Boolean = db.withTransaction {
        if (groceries().any { it.list == to }) return@withTransaction false
        editList(from) { it.copy(list = to) }
        true
    }

    /** Undo on the Lists tab: puts rows back as they were, deleted ones too. */
    suspend fun restoreListItems(before: List<GroceryItem>): Unit = db.withTransaction {
        before.forEach { old -> getGrocery(old.id)?.let { now -> saveByHand(now, old) } }
    }

    /** Undo on the Lists tab for tasks. */
    suspend fun restoreTasks(before: List<TaskItem>): Unit = db.withTransaction {
        before.forEach { old -> getTask(old.id)?.let { now -> saveTask(old.copy(deletedAt = null, updatedAt = nowMillis(), version = now.version + 1)) } }
    }

    private suspend fun listInOrder(list: String) = groceries().filter { it.list == list }.sortedWith(compareBy({ it.position }, { it.createdAt }))

    suspend fun nextListPosition(list: String): Int = (groceries().filter { it.list == list }.maxOfOrNull { it.position } ?: -1) + 1

    suspend fun expensesBetween(from: Long, to: Long) = db.expenseDao().between(from, to)
    suspend fun getExpense(id: String) = db.expenseDao().get(id)
    suspend fun saveExpense(item: com.her.data.db.ExpenseEntity) = db.expenseDao().upsert(item)

    suspend fun places() = db.placeDao().all()
    suspend fun placeNamed(name: String) = db.placeDao().byName(name.trim())
    suspend fun savePlace(item: com.her.data.db.PlaceEntity) = db.placeDao().upsert(item)

    suspend fun importantDates() = db.importantDateDao().allActive().map { it.toDomain() }
    suspend fun getImportantDate(id: String) = db.importantDateDao().get(id)?.toDomain()
    suspend fun saveImportantDate(item: ImportantDate) {
        db.importantDateDao().upsert(item.toEntity())
    }

    suspend fun responsibilities() = db.responsibilityDao().allActive().map { it.toDomain() }
    suspend fun getResponsibility(id: String) = db.responsibilityDao().get(id)?.toDomain()
    suspend fun saveResponsibility(item: RecurringResponsibility) {
        db.responsibilityDao().upsert(item.toEntity())
    }

    suspend fun calendarInRange(from: Long, to: Long) = db.calendarDao().inRange(from, to).map { it.toDomain() }
    suspend fun getCalendarEvent(id: String) = db.calendarDao().get(id)?.toDomain()
    suspend fun getCalendarByExternalId(externalId: String) = db.calendarDao().getByExternalId(externalId)?.toDomain()
    suspend fun saveCalendarEvent(item: CalendarEvent) {
        db.calendarDao().upsert(item.toEntity())
    }

    suspend fun deleteCalendarEvent(id: String) {
        db.calendarDao().softDelete(id, nowMillis())
    }

    suspend fun reminders() = db.reminderDao().allActive().map { it.toDomain() }
    suspend fun getReminder(id: String) = db.reminderDao().get(id)?.toDomain()

    /** Clock reminders this device armed that are due by now; other devices fire their own. */
    suspend fun dueTimeReminders(): List<Reminder> = db.reminderDao().dueTime(nowMillis(), deviceId).map { it.toDomain() }

    suspend fun saveReminder(item: Reminder) {
        db.reminderDao().upsert(item.toEntity())
    }

    suspend fun relationships() = db.relationshipDao().allActive().map { it.toDomain() }
    suspend fun saveRelationship(item: MemoryRelationship) {
        db.relationshipDao().upsert(item.toEntity())
    }

    suspend fun agentState() = db.agentDao().stateEntries().map { it.toDomain() }
    suspend fun agentQueue() = db.agentDao().queueItems().map { it.toDomain() }
    suspend fun getAgentState(id: String) = db.agentDao().getState(id)?.toDomain()
    suspend fun getAgentQueue(id: String) = db.agentDao().getQueue(id)?.toDomain()
    suspend fun saveAgentState(item: AgentStateEntry) {
        db.agentDao().upsertState(item.toEntity())
    }

    /** Current source evidence for a question; elapsed time never completes an item. */
    suspend fun wonderingSource(id: String): String? {
        getTask(id)?.takeIf { it.deletedAt == null && it.status == TaskStatus.OPEN }?.let { return it.title }
        getGrocery(id)?.takeIf { it.deletedAt == null && it.status == GroceryStatus.ACTIVE }?.let { return it.name }
        getLong(id)?.takeIf { it.deletedAt == null && it.status == MemoryStatus.ACTIVE }?.let { return it.content }
        getShort(id)?.takeIf { it.deletedAt == null && (it.expiresAt == null || it.expiresAt > nowMillis()) }?.let { return it.content }
        return null
    }

    suspend fun wonderings() = db.wonderingDao().all()
    suspend fun getWondering(id: String) = db.wonderingDao().get(id)
    suspend fun saveWondering(item: com.her.data.db.WonderingRecord) = db.withTransaction {
        val forgotten = knowledgeForgotten(item.id) || knowledgeForgotten(item.sourceId) ||
            item.sourceIds().any { knowledgeForgotten(it) } || getWondering(item.id)?.deletedAt != null
        val row = when {
            forgotten -> item.copy(content = "{}", deletedAt = item.deletedAt ?: nowMillis())
            item.status in setOf("OPEN", "ASKED") && wonderingSource(item.sourceId) == null -> item.copy(status = "OBSOLETE")
            else -> item
        }
        db.wonderingDao().upsert(row)
    }

    fun observeSharedActivities() = db.companionDao().observeActivities()
    suspend fun companionRecords() = db.companionDao().all()
    suspend fun getCompanionRecord(id: String) = db.companionDao().get(id)
    suspend fun saveCompanionRecord(item: com.her.data.db.CompanionRecord) = db.withTransaction {
        val data = item.data()
        val links = data.optJSONArray("relatedIds")
        val dependencies = buildList {
            if (item.parentId != item.id) add(item.parentId)
            addAll(item.sourceIds())
            if (links != null) for (i in 0 until links.length()) add(links.optString(i))
        }
        val forgotten = dependencies.any { id ->
            knowledgeForgotten(id) ||
            db.companionDao().get(id)?.deletedAt != null || getLong(id)?.deletedAt != null ||
                getShort(id)?.deletedAt != null || getMessage(id)?.deletedAt != null
        }
        val staleDependency = dependencies.any { getLong(it)?.status == MemoryStatus.HISTORICAL || getCompanionRecord(it)?.data()?.optBoolean("stale") == true }
        val safeItem = if (staleDependency && !forgotten && item.kind !in setOf("FORGOTTEN", "DELIVERY")) item.copy(content = data.put("stale", true).toString()) else item
        val row = if ((forgotten || (item.kind != "PREFERENCES" && getCompanionRecord(item.id)?.deletedAt != null)) && item.deletedAt == null) item.copy(content = "{}", deletedAt = nowMillis()) else safeItem
        if (row.deletedAt != null) getCompanionRecord(row.id)?.takeIf { it.kind == "SCHEDULE" }?.let { previous ->
            getReminder(previous.data().optString("reminderId"))?.takeIf { it.deletedAt == null && it.status != com.her.domain.ReminderStatus.CANCELLED }?.let { reminder ->
                saveReminder(reminder.copy(status = com.her.domain.ReminderStatus.CANCELLED, updatedAt = nowMillis(), version = reminder.version + 1))
            }
        }
        db.companionDao().upsert(row)
        if (row.kind == "SUPERSESSION" && row.deletedAt == null) {
            val target = row.data().getString("targetId")
            getLong(target)?.takeIf { it.deletedAt == null && it.status == MemoryStatus.ACTIVE }?.let {
                upsertLong(it.copy(status = MemoryStatus.HISTORICAL, validUntil = row.createdAt, updatedAt = maxOf(row.createdAt, it.updatedAt), version = it.version + 1))
            }
            getShort(target)?.takeIf { it.deletedAt == null && (it.expiresAt == null || it.expiresAt > row.createdAt) }?.let {
                upsertShort(it.copy(expiresAt = row.createdAt, updatedAt = maxOf(row.createdAt, it.updatedAt), version = it.version + 1))
            }
            getUserUnderstanding(target)?.takeIf { it.deletedAt == null && it.status == MemoryStatus.ACTIVE }?.let {
                saveUserUnderstanding(it.copy(status = MemoryStatus.HISTORICAL, updatedAt = maxOf(row.createdAt, it.updatedAt), version = it.version + 1))
            }
            invalidateKnowledge(target)
        }
    }

    /** Tombstone the record and all derived records; blank content prevents stale summaries surfacing. Returns the live linked IDs it removed. */
    suspend fun forgetCompanion(id: String): List<String> = db.withTransaction {
        val pending = mutableSetOf(id)
        val rows = companionRecords()
        var changed: Boolean
        do {
            changed = false
            // Expression quotes and understandings describe a whole user message, including when saved before its
            // experience. Forget them with any emotional evidence derived from that message, without deleting the chat.
            val emotionalSources = rows.filter { it.id in pending && it.kind in com.her.feelings.emotionalKinds }
                .flatMap { it.sourceIds() }.toSet()
            rows.forEach { row ->
                val data = row.data()
                val links = data.optJSONArray("relatedIds")
                val derived = (row.kind in setOf("EMOTION_EXPRESSION", "EMOTION_UNDERSTANDING") && row.sourceIds().any { it in emotionalSources }) || row.parentId in pending || row.sourceIds().any { it in pending } ||
                    (links != null && (0 until links.length()).any { links.optString(it) in pending })
                if (derived && pending.add(row.id)) changed = true
            }
        } while (changed)
        // A day's episode retells its messages, so it would keep the feelings they asked to forget.
        val retold = rows.filter { it.id in pending && it.kind in com.her.feelings.emotionalKinds }.flatMap { it.sourceIds() }.toSet()
        rows.filter { it.id in pending }.forEach {
            saveCompanionRecord(it.copy(content = "{}", deletedAt = nowMillis(), updatedAt = nowMillis(), version = it.version + 1))
        }
        if (retold.isNotEmpty()) allLong().filter { it.deletedAt == null && (it.category == EPISODE_CATEGORY || it.category == MOMENT_CATEGORY) && memoryDependencies(it).any { dep -> dep in retold } }
            .forEach { forgetKnowledge(it.id) }
        rows.filter { it.id in pending && it.id != id && it.deletedAt == null }.map { it.id }
    }

    suspend fun learningRecords() = db.learningDao().all()
    suspend fun learningPathRecords(pathId: String) = db.learningDao().forPath(pathId)
    suspend fun getLearningRecord(id: String) = db.learningDao().get(id)
    suspend fun <T> learningTransaction(block: suspend () -> T): T = db.withTransaction { block() }
    suspend fun saveLearningRecord(item: LearningRecord) {
        db.learningDao().upsert(item)
    }

    /** Her six traits in [TRAITS] order. Missing ones are seeded from her name, but only saved once she has a name. */
    suspend fun persona(): List<PersonaTrait> {
        val existing = db.personaDao().all().associateBy { it.trait }
        if (TRAITS.all { it in existing }) return TRAITS.map { existing.getValue(it) }
        val name = getProfile().assistantName
        val seeds = seedTraits(name)
        val added = TRAITS.filter { it !in existing }.map {
            PersonaTrait(it, seeds.getValue(it), seeds.getValue(it), updatedAt = nowMillis())
        }
        if (!name.isNullOrBlank()) db.personaDao().upsert(added)
        val all = existing + added.associateBy { it.trait }
        return TRAITS.map { all.getValue(it) }
    }
    suspend fun savePersonaTrait(row: PersonaTrait) = db.personaDao().upsert(listOf(row))
    suspend fun stepPersonaTargets() {
        val now = nowMillis()
        persona().filter { it.target != null }.map { it.stepped(now) }
            .takeIf { it.isNotEmpty() }?.let { db.personaDao().upsert(it) }
    }
    suspend fun resetPersona() = db.personaDao().clear()
    fun observePersona(): Flow<List<PersonaTrait>> = db.personaDao().observeAll()
        .onStart { persona() }
        .map { rows -> TRAITS.mapNotNull { trait -> rows.firstOrNull { it.trait == trait } } }

    suspend fun recentFeelings(limit: Int = 10) = db.feelingDao().recent(limit).map { it.toDomain() }
    suspend fun openDueAts(): List<Long> =
        tasks().filter { it.status == TaskStatus.OPEN }.mapNotNull { it.dueAt } +
            commitments().filter { it.status == CommitmentStatus.OPEN }.mapNotNull { it.dueAt }
    fun observeFeeling(): Flow<HerFeeling?> = projectedFeeling().map { it.first }
    fun observeEmotionalBlend(): Flow<List<Pair<Feeling, Double>>> = projectedFeeling().map { it.second }
    private fun projectedFeeling(): Flow<Pair<HerFeeling?, List<Pair<Feeling, Double>>>> = kotlinx.coroutines.flow.combine(
        db.feelingDao().observeLatest(),
        db.companionDao().observeAll(),
        db.taskDao().observeAll(),
        db.commitmentDao().observeAll(),
        flow { while (true) { emit(clock.nowMillis()); kotlinx.coroutines.delay(60_000) } },
    ) { legacy, rows, tasks, commitments, now ->
        val events = rows.filter { it.kind == "EMOTION_EVENT" && !it.data().optBoolean("stale") }
        val deadlines = tasks.filter { it.status == TaskStatus.OPEN }.mapNotNull { t -> t.dueAt?.let { t.title to it } } +
            commitments.filter { it.status == CommitmentStatus.OPEN }.mapNotNull { c -> c.dueAt?.let { c.title to it } }
        val dues = deadlines.map { it.second }
        if (events.isEmpty() && dues.none { com.her.feelings.deadlineConcern(it, now) > 0 }) {
            val feeling = legacy?.toDomain()
            feeling to (feeling?.let { listOf(it.feeling to it.intensity) } ?: emptyList())
        } else {
            val state = com.her.feelings.emotionalState(events, now, dues)
            val cause = com.her.feelings.feelingCause(events, now, state.dominant, deadlines)
            HerFeeling("emotional-projection", state.dominant, state.emotions.getValue(state.dominant), cause, null, now, now, deviceId, 1, null) to state.blend()
        }
    }
    suspend fun saveFeeling(item: HerFeeling) {
        db.feelingDao().upsert(item.toEntity())
    }

    suspend fun saveAgentQueue(item: AgentQueueItem) {
        db.agentDao().upsertQueue(item.toEntity())
    }

    suspend fun logActivity(category: String, message: String, details: String? = null) {
        db.logDao().insertActivity(
            ActivityLogEntity(newId(), nowMillis(), category, message, details),
        )
    }

    suspend fun logDebug(kind: String, payload: String) {
        db.logDao().insertDebug(DebugEventEntity(newId(), nowMillis(), kind, payload.take(12_000)))
    }

    suspend fun saveRun(run: AgentRun) {
        db.logDao().upsertRun(run.toEntity())
    }

    /**
     * Logs copy tool arguments and results, so text they forget would otherwise outlive the memory. Settings shows
     * only the latest rows, so two weeks is plenty.
     */
    suspend fun pruneLogs(now: Long = clock.nowMillis()) {
        val before = now - LOG_KEEP_MS
        db.logDao().pruneActivity(before)
        db.logDao().pruneDebug(before)
        db.logDao().pruneRuns(before)
        // A message keeps the same copies for a retry. She drops them as she answers, but not from one they stopped,
        // one an older version answered, or one that came back with an old backup.
        var cleared = 0L
        chatDao.settledWithTurnWrites().forEach { id ->
            val old = chatDao.get(id)?.metadataJson.orEmpty()
            val kept = TurnWrites.drop(old)
            chatDao.setMetadata(id, kept, nowMillis())
            cleared += old.length - kept.orEmpty().length
        }
        // The automatic backup takes a much smaller copy for a wiped database, so it has to know this much went on purpose.
        if (cleared > 0) settings.update { it.copy(autoBackupBytes = (it.autoBackupBytes - cleared).coerceAtLeast(0)) }
    }

    fun observeActivity(limit: Int = 80) = db.logDao().observeActivity(limit).map { it.map { e -> e.toDomain() } }
    fun observeDebug(limit: Int = 40) = db.logDao().observeDebug(limit).map { it.map { e -> e.toDomain() } }
    fun observeRuns(limit: Int = 40) = db.logDao().observeRuns(limit).map { it.map { e -> e.toDomain() } }

    suspend fun recordUsage(
        type: AgentRunType,
        inputTokens: Int,
        outputTokens: Int,
        latencyMs: Long,
        error: Boolean,
        cachedInputTokens: Int = 0,
    ) {
        val day = today().toString()
        // Chat, background runs and image reads record at once; without the transaction one count overwrites another.
        db.withTransaction { addUsage(day, type, inputTokens, outputTokens, latencyMs, error, cachedInputTokens) }
    }

    private suspend fun addUsage(
        day: String,
        type: AgentRunType,
        inputTokens: Int,
        outputTokens: Int,
        latencyMs: Long,
        error: Boolean,
        cachedInputTokens: Int,
    ) {
        val current = db.logDao().usage(day) ?: ApiUsageEntity(day, 0, 0, 0, 0, 0, 0, 0, 0, 0)
        val next = current.copy(
            requests = current.requests + 1,
            inputTokens = current.inputTokens + inputTokens,
            outputTokens = current.outputTokens + outputTokens,
            hourlyCalls = current.hourlyCalls + if (type == AgentRunType.HOURLY || type == AgentRunType.CATCH_UP) 1 else 0,
            nightlyCalls = current.nightlyCalls + if (type == AgentRunType.NIGHTLY) 1 else 0,
            briefingCalls = current.briefingCalls + if (type == AgentRunType.BRIEFING) 1 else 0,
            chatCalls = current.chatCalls + if (type == AgentRunType.CHAT) 1 else 0,
            totalLatencyMs = current.totalLatencyMs + latencyMs,
            errors = current.errors + if (error) 1 else 0,
            cachedInputTokens = current.cachedInputTokens + cachedInputTokens,
            backgroundTokens = current.backgroundTokens + if (type != AgentRunType.CHAT) inputTokens + outputTokens else 0,
        )
        db.logDao().upsertUsage(next)
    }

    suspend fun usageToday(): ApiUsageDay? = db.logDao().usage(today().toString())?.toDomain()

    fun observeUsageToday(): Flow<ApiUsageDay?> = flow {
        emitAll(db.logDao().observeUsage(today().toString()).map { it?.toDomain() })
    }

    suspend fun saveConfirmation(item: PendingConfirmation) {
        db.confirmationDao().upsert(
            PendingConfirmationEntity(item.id, item.kind, item.summary, item.payloadJson, item.createdAt),
        )
    }

    suspend fun getConfirmation(id: String): PendingConfirmation? =
        db.confirmationDao().get(id)?.let {
            PendingConfirmation(it.id, it.kind, it.summary, it.payloadJson, it.createdAt)
        }

    suspend fun pendingConfirmations(): List<PendingConfirmation> =
        db.confirmationDao().all().map {
            PendingConfirmation(it.id, it.kind, it.summary, it.payloadJson, it.createdAt)
        }

    suspend fun deleteConfirmation(id: String) = db.confirmationDao().delete(id)

}

fun ChatMessageEntity.toDomain() = ChatMessage(id, role, content, createdAt, updatedAt, deviceId, version, deletedAt, status, metadataJson)
fun ChatMessage.toEntity() = ChatMessageEntity(id, role, content, createdAt, updatedAt, deviceId, version, deletedAt, status, metadataJson)

fun ShortTermMemoryEntity.toDomain() = ShortTermMemory(id, content, type, confidence, importance, createdAt, updatedAt, expiresAt, sourceMessageId, source, metadataJson, deviceId, version, deletedAt)
fun ShortTermMemory.toEntity() = ShortTermMemoryEntity(id, content, type, confidence, importance, createdAt, updatedAt, expiresAt, sourceMessageId, source, metadataJson, deviceId, version, deletedAt)

fun LongTermMemoryEntity.toDomain() = LongTermMemory(id, content, category, confidence, importance, createdAt, updatedAt, lastConfirmedAt, source, sourceMessageId, derivedFromJson, validFrom, validUntil, status, metadataJson, deviceId, version, deletedAt)
fun LongTermMemory.toEntity() = LongTermMemoryEntity(id, content, category, confidence, importance, createdAt, updatedAt, lastConfirmedAt, source, sourceMessageId, derivedFromJson, validFrom, validUntil, status, metadataJson, deviceId, version, deletedAt)

fun UserProfileEntity.toDomain() = UserProfile(id, userName, assistantName, timezone, preferredLanguage, country, typicalWakeTime, typicalSleepTime, occupationOrStudyContext, firstUseDate, updatedAt, deviceId, version)
fun UserProfile.toEntity() = UserProfileEntity(id, userName, assistantName, timezone, preferredLanguage, country, typicalWakeTime, typicalSleepTime, occupationOrStudyContext, firstUseDate, updatedAt, deviceId, version)

fun UserUnderstandingEntity.toDomain() = UserUnderstanding(
    id, facet, content, confidence, importance, source, sourceMessageId, status,
    createdAt, updatedAt, deviceId, version, deletedAt,
)
fun UserUnderstanding.toEntity() = UserUnderstandingEntity(
    id, facet, content, confidence, importance, source, sourceMessageId, status,
    createdAt, updatedAt, deviceId, version, deletedAt,
)

fun PersonEntity.toDomain() = Person(id, name, relationship, birthday, importantNotes, preferences, lastMentioned, confidence, createdAt, updatedAt, deviceId, version, deletedAt)
fun Person.toEntity() = PersonEntity(id, name, relationship, birthday, importantNotes, preferences, lastMentioned, confidence, createdAt, updatedAt, deviceId, version, deletedAt)
fun Person.toJson() = JSONObject()
    .put("id", id).put("name", name).put("relationship", relationship).put("birthday", birthday)
    .put("importantNotes", importantNotes).put("preferences", preferences).put("lastMentioned", lastMentioned)
    .put("confidence", confidence).put("createdAt", createdAt).put("updatedAt", updatedAt)
    .put("deviceId", deviceId).put("version", version).put("deletedAt", deletedAt).toString()

fun ProjectEntity.toDomain() = Project(id, name, description, status, summary, importance, createdAt, updatedAt, deviceId, version, deletedAt)
fun Project.toEntity() = ProjectEntity(id, name, description, status, summary, importance, createdAt, updatedAt, deviceId, version, deletedAt)
fun Project.toJson() = JSONObject()
    .put("id", id).put("name", name).put("description", description).put("status", status.name)
    .put("summary", summary).put("importance", importance).put("createdAt", createdAt)
    .put("updatedAt", updatedAt).put("deviceId", deviceId).put("version", version).put("deletedAt", deletedAt)
    .toString()

fun GoalEntity.toDomain() = Goal(id, title, description, status, priority, targetDate, relatedProjectId, progressSummary, createdAt, updatedAt, deviceId, version, deletedAt)
fun Goal.toEntity() = GoalEntity(id, title, description, status, priority, targetDate, relatedProjectId, progressSummary, createdAt, updatedAt, deviceId, version, deletedAt)
fun Goal.toJson() = JSONObject()
    .put("id", id).put("title", title).put("description", description).put("status", status.name)
    .put("priority", priority).put("targetDate", targetDate).put("relatedProjectId", relatedProjectId)
    .put("progressSummary", progressSummary).put("createdAt", createdAt).put("updatedAt", updatedAt)
    .put("deviceId", deviceId).put("version", version).put("deletedAt", deletedAt).toString()

fun TaskEntity.toDomain() = TaskItem(id, title, description, status, dueAt, relatedProjectId, relatedGoalId, createdAt, updatedAt, deviceId, version, deletedAt, doneAt, position, starred, repeat)
fun TaskItem.toEntity() = TaskEntity(id, title, description, status, dueAt, relatedProjectId, relatedGoalId, createdAt, updatedAt, deviceId, version, deletedAt, doneAt, position, starred, repeat)
fun TaskItem.toJson() = JSONObject()
    .put("id", id).put("title", title).put("description", description).put("status", status.name)
    .put("dueAt", dueAt).put("doneAt", doneAt).put("relatedProjectId", relatedProjectId).put("relatedGoalId", relatedGoalId)
    .put("starred", starred).put("repeat", repeat)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).toString()

fun CommitmentEntity.toDomain() = Commitment(id, title, description, status, dueAt, promisedTo, relatedTaskId, createdAt, updatedAt, deviceId, version, deletedAt)
fun Commitment.toEntity() = CommitmentEntity(id, title, description, status, dueAt, promisedTo, relatedTaskId, createdAt, updatedAt, deviceId, version, deletedAt)
fun Commitment.toJson() = JSONObject()
    .put("id", id).put("title", title).put("description", description).put("status", status.name)
    .put("dueAt", dueAt).put("promisedTo", promisedTo).put("relatedTaskId", relatedTaskId)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).toString()

fun OpenLoopEntity.toDomain() = OpenLoop(id, description, status, importance, confidence, relatedEntityType, relatedEntityId, createdAt, updatedAt, deviceId, version, deletedAt)
fun OpenLoop.toEntity() = OpenLoopEntity(id, description, status, importance, confidence, relatedEntityType, relatedEntityId, createdAt, updatedAt, deviceId, version, deletedAt)
fun OpenLoop.toJson() = JSONObject()
    .put("id", id).put("description", description).put("status", status.name).put("importance", importance)
    .put("confidence", confidence).put("relatedEntityType", relatedEntityType).put("relatedEntityId", relatedEntityId)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).toString()

fun RoutineEntity.toDomain() = Routine(id, title, description, schedule, confidence, source, createdAt, updatedAt, deviceId, version, deletedAt)
fun Routine.toEntity() = RoutineEntity(id, title, description, schedule, confidence, source, createdAt, updatedAt, deviceId, version, deletedAt)
fun Routine.toJson() = JSONObject()
    .put("id", id).put("title", title).put("description", description).put("schedule", schedule)
    .put("confidence", confidence).put("source", source.name).put("createdAt", createdAt)
    .put("updatedAt", updatedAt).put("deviceId", deviceId).put("version", version).put("deletedAt", deletedAt)
    .toString()

fun GroceryEntity.toDomain() = GroceryItem(id, name, quantity, category, status, reason, recurrenceScore, notes, store, createdAt, updatedAt, deviceId, version, deletedAt, list, position, userEditedAt, dueAt, doneAt, starred)
fun GroceryItem.toEntity() = GroceryEntity(id, name, quantity, category, status, reason, recurrenceScore, notes, store, createdAt, updatedAt, deviceId, version, deletedAt, list, position, userEditedAt, dueAt, doneAt, starred)
fun GroceryItem.toJson() = JSONObject()
    .put("id", id).put("name", name).put("quantity", quantity).put("category", category)
    .put("status", status.name).put("reason", reason).put("recurrenceScore", recurrenceScore)
    .put("notes", notes).put("store", store).put("createdAt", createdAt).put("updatedAt", updatedAt)
    .put("deviceId", deviceId).put("version", version).put("deletedAt", deletedAt).put("list", list)
    .put("position", position).put("dueAt", dueAt).put("doneAt", doneAt).put("starred", starred).toString()

fun ImportantDateEntity.toDomain() = ImportantDate(id, title, dateIso, recurrence, relatedPersonId, notes, importance, createdAt, updatedAt, deviceId, version, deletedAt)
fun ImportantDate.toEntity() = ImportantDateEntity(id, title, dateIso, recurrence, relatedPersonId, notes, importance, createdAt, updatedAt, deviceId, version, deletedAt)
fun ImportantDate.toJson() = JSONObject()
    .put("id", id).put("title", title).put("dateIso", dateIso).put("recurrence", recurrence)
    .put("relatedPersonId", relatedPersonId).put("notes", notes).put("importance", importance)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).toString()

fun RecurringResponsibilityEntity.toDomain() = RecurringResponsibility(id, title, cadence, nextDueAt, lastCompletedAt, notes, createdAt, updatedAt, deviceId, version, deletedAt)
fun RecurringResponsibility.toEntity() = RecurringResponsibilityEntity(id, title, cadence, nextDueAt, lastCompletedAt, notes, createdAt, updatedAt, deviceId, version, deletedAt)
fun RecurringResponsibility.toJson() = JSONObject()
    .put("id", id).put("title", title).put("cadence", cadence).put("nextDueAt", nextDueAt)
    .put("lastCompletedAt", lastCompletedAt).put("notes", notes).put("createdAt", createdAt)
    .put("updatedAt", updatedAt).put("deviceId", deviceId).put("version", version).put("deletedAt", deletedAt)
    .toString()

fun CalendarEventEntity.toDomain() = CalendarEvent(id, title, startAt, endAt, location, notes, externalId, source, calendarId, createdAt, updatedAt, deviceId, version, deletedAt)
fun CalendarEvent.toEntity() = CalendarEventEntity(id, title, startAt, endAt, location, notes, externalId, source, calendarId, createdAt, updatedAt, deviceId, version, deletedAt)
fun CalendarEvent.toJson() = JSONObject()
    .put("id", id).put("title", title).put("startAt", startAt).put("endAt", endAt).put("location", location)
    .put("notes", notes).put("externalId", externalId).put("source", source.name).put("calendarId", calendarId)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).toString()

fun ReminderEntity.toDomain() = Reminder(id, message, trigger, fireAt, repeat, personId, place, onlyIfEntityType, onlyIfEntityId, status, firedAt, sourceMessageId, createdAt, updatedAt, deviceId, version, deletedAt, alarm)
fun Reminder.toEntity() = ReminderEntity(id, message, trigger, fireAt, repeat, personId, place, onlyIfEntityType, onlyIfEntityId, status, firedAt, sourceMessageId, createdAt, updatedAt, deviceId, version, deletedAt, alarm)
fun Reminder.toJson() = JSONObject()
    .put("id", id).put("message", message).put("trigger", trigger.name).put("fireAt", fireAt)
    .put("repeat", repeat.name).put("personId", personId).put("place", place)
    .put("onlyIfEntityType", onlyIfEntityType).put("onlyIfEntityId", onlyIfEntityId)
    .put("status", status.name).put("firedAt", firedAt).put("sourceMessageId", sourceMessageId)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).put("alarm", alarm).toString()

fun MemoryRelationshipEntity.toDomain() = MemoryRelationship(id, sourceType, sourceId, relationshipType, targetType, targetId, createdAt, updatedAt, deviceId, version, deletedAt)
fun MemoryRelationship.toEntity() = MemoryRelationshipEntity(id, sourceType, sourceId, relationshipType, targetType, targetId, createdAt, updatedAt, deviceId, version, deletedAt)

fun AgentStateEntity.toDomain() = AgentStateEntry(id, kind, content, confidence, createdAt, updatedAt, deviceId, version, deletedAt)
fun AgentStateEntry.toEntity() = AgentStateEntity(id, kind, content, confidence, createdAt, updatedAt, deviceId, version, deletedAt)
fun AgentStateEntry.toJson() = JSONObject()
    .put("id", id).put("kind", kind).put("content", content).put("confidence", confidence)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).toString()

fun FeelingEntity.toDomain() = HerFeeling(id, feeling, intensity, note, sourceMessageId, createdAt, updatedAt, deviceId, version, deletedAt)
fun HerFeeling.toEntity() = FeelingEntity(id, feeling, intensity, note, sourceMessageId, createdAt, updatedAt, deviceId, version, deletedAt)

fun AgentQueueEntity.toDomain() = AgentQueueItem(id, description, status, priority, dueAt, relatedEntityType, relatedEntityId, createdAt, updatedAt, deviceId, version, deletedAt)
fun AgentQueueItem.toEntity() = AgentQueueEntity(id, description, status, priority, dueAt, relatedEntityType, relatedEntityId, createdAt, updatedAt, deviceId, version, deletedAt)
fun AgentQueueItem.toJson() = JSONObject()
    .put("id", id).put("description", description).put("status", status.name).put("priority", priority)
    .put("dueAt", dueAt).put("relatedEntityType", relatedEntityType).put("relatedEntityId", relatedEntityId)
    .put("createdAt", createdAt).put("updatedAt", updatedAt).put("deviceId", deviceId)
    .put("version", version).put("deletedAt", deletedAt).toString()

fun ActivityLogEntity.toDomain() = ActivityLogEntry(id, createdAt, category, message, detailsJson)
fun DebugEventEntity.toDomain() = DebugEvent(id, createdAt, kind, payload)
fun AgentRunEntity.toDomain() = AgentRun(id, type, startedAt, finishedAt, callsUsed, status, error, notes)
fun AgentRun.toEntity() = AgentRunEntity(id, type, startedAt, finishedAt, callsUsed, status, error, notes)
fun ApiUsageEntity.toDomain() = ApiUsageDay(day, requests, inputTokens, outputTokens, hourlyCalls, nightlyCalls, briefingCalls, chatCalls, totalLatencyMs, errors, cachedInputTokens, backgroundTokens)
