package com.her.agent.tools

import com.her.agent.prompt.Identity
import com.her.core.COMMON_DONE
import com.her.core.COMMON_DROPPED
import com.her.core.ToolValidationException
import com.her.core.jsonObjectOf
import com.her.core.newId
import com.her.core.normalizeDateIso
import com.her.core.optDoubleOr
import com.her.core.optStringList
import com.her.core.optStringOrNull
import com.her.core.parseEnum
import com.her.core.requiredString
import com.her.data.repository.toJson
import com.her.domain.Commitment
import com.her.domain.CommitmentStatus
import com.her.domain.DEFAULT_LIST
import com.her.domain.Goal
import com.her.domain.GoalStatus
import com.her.domain.GroceryItem
import com.her.domain.GroceryStatus
import com.her.domain.ImportantDate
import com.her.domain.listName
import com.her.domain.MAX_ITEM_LENGTH
import com.her.domain.REPEATS
import com.her.domain.MemoryRelationship
import com.her.domain.MemorySource
import com.her.domain.OpenLoop
import com.her.domain.OpenLoopStatus
import com.her.domain.Person
import com.her.domain.Project
import com.her.domain.ProjectStatus
import com.her.domain.RecurringResponsibility
import com.her.domain.Routine
import com.her.domain.TaskItem
import com.her.domain.TaskStatus
import org.json.JSONArray
import org.json.JSONObject

internal fun ToolRegistry.registerEntityTools() {
    register("get_person", "Get a person by id or name.", objSchema("id" to str(), "name" to str())) { args ->
        val person = args.optStringOrNull("id")?.let { repo.getPerson(it) }
            ?: args.optStringOrNull("name")?.let { q -> repo.searchPeople(q).firstOrNull() }
        jsonObjectOf("ok" to true, "person" to person?.let { JSONObject(it.toJson()) })
    }
    register("search_people", "Search people; omit query or leave it empty to list up to 30 people.", objSchema("query" to str())) { args ->
        jsonObjectOf("ok" to true, "people" to JSONArray(repo.searchPeople(args.optString("query").trim()).take(30).map { JSONObject(it.toJson()) }))
    }
    register(
        "update_person",
        "Create or update a person. What they tell you about someone they know (diet, likes, relationship, birthday) goes here, not in remember.",
        objSchema(
            "id" to str(),
            "name" to str(),
            "relationship" to str(),
            "birthday" to str("Gregorian or Jalali date; it is normalized to ISO before storage"),
            "importantNotes" to str("Added to what is kept"),
            "preferences" to str(),
            "replace" to bool("Overwrite instead of adding"),
            "confidence" to num(),
        ),
    ) { args ->
        val now = nowMillis()
        val birthday = normalizeDateIso(args.optStringOrNull("birthday"), nowZoned())
        val existing = args.optStringOrNull("id")?.let { repo.getPerson(it) }
            ?: args.optStringOrNull("name")?.let { n -> repo.people().firstOrNull { it.name.equals(n, true) } }
        val person = (existing ?: Person(newId(), args.requiredString("name"), null, null, null, null, now, 0.8, now, now, repo.deviceId, 1, null)).copy(
            name = args.optStringOrNull("name") ?: existing?.name ?: args.requiredString("name"),
            relationship = args.optStringOrNull("relationship") ?: existing?.relationship,
            birthday = birthday ?: existing?.birthday,
            importantNotes = if (args.optBoolean("replace")) args.optStringOrNull("importantNotes") ?: existing?.importantNotes else merged(existing?.importantNotes, args.optStringOrNull("importantNotes")),
            preferences = if (args.optBoolean("replace")) args.optStringOrNull("preferences") ?: existing?.preferences else merged(existing?.preferences, args.optStringOrNull("preferences")),
            confidence = args.optDoubleOr("confidence", existing?.confidence ?: 0.8),
            lastMentioned = now,
            updatedAt = now,
            version = (existing?.version ?: 0) + 1,
        )
        repo.savePerson(person)
        birthday?.let { bday ->
            val title = "${person.name}'s birthday"
            val existingDate = repo.importantDates().firstOrNull { it.relatedPersonId == person.id || it.title.equals(title, true) }
            repo.saveImportantDate(
                (existingDate ?: ImportantDate(newId(), title, bday, "yearly", person.id, null, 0.9, now, now, repo.deviceId, 1, null)).copy(
                    title = title,
                    dateIso = bday,
                    relatedPersonId = person.id,
                    updatedAt = now,
                    version = (existingDate?.version ?: 0) + 1,
                ),
            )
        }
        // Someone first saved by role ("my girlfriend") keeps their birthday under the real name once it is known.
        if (birthday == null && existing != null && existing.name != person.name) {
            repo.importantDates().firstOrNull { it.relatedPersonId == person.id }?.let {
                repo.saveImportantDate(it.copy(title = "${person.name}'s birthday", updatedAt = now, version = it.version + 1))
            }
        }
        jsonObjectOf("ok" to true, "id" to person.id)
    }

    register("get_project", "Get a project.", objSchema("id" to str(), "name" to str())) { args ->
        val project = args.optStringOrNull("id")?.let { repo.getProject(it) }
            ?: args.optStringOrNull("name")?.let { n -> repo.searchProjects(n).firstOrNull() }
        jsonObjectOf("ok" to true, "project" to project?.let { JSONObject(it.toJson()) })
    }
    register("search_projects", "Search projects; a blank query lists them.",
        objSchema("query" to str("Optional search text; blank lists projects"))) { args ->
        val query = args.optStringOrNull("query")?.trim()?.takeIf { it.isNotEmpty() }
        val projects = if (query == null) repo.projects() else repo.searchProjects(query)
        jsonObjectOf("ok" to true, "projects" to JSONArray(projects.map { JSONObject(it.toJson()) }))
    }
    register("update_project", "Create or update a project.", objSchema("id" to str(), "name" to str(), "description" to str(), "summary" to str(), "status" to enumField<ProjectStatus>(), "importance" to num())) { args ->
        val now = nowMillis()
        val existing = args.optStringOrNull("id")?.let { repo.getProject(it) }
            ?: args.optStringOrNull("name")?.let { n -> repo.projects().firstOrNull { it.name.equals(n, true) } }
        val project = (existing ?: Project(newId(), args.requiredString("name"), null, ProjectStatus.ACTIVE, null, 0.5, now, now, repo.deviceId, 1, null)).copy(
            name = args.optStringOrNull("name") ?: existing?.name ?: args.requiredString("name"),
            description = args.optStringOrNull("description") ?: existing?.description,
            summary = args.optStringOrNull("summary") ?: existing?.summary,
            status = parseEnum<ProjectStatus>(args.optStringOrNull("status"), COMMON_DONE + COMMON_DROPPED + mapOf("PAUSED" to "PAUSED", "PAUSE" to "PAUSED", "ON_HOLD" to "PAUSED", "HOLD" to "PAUSED")) ?: existing?.status ?: ProjectStatus.ACTIVE,
            importance = args.optDoubleOr("importance", existing?.importance ?: 0.5),
            updatedAt = now,
            version = (existing?.version ?: 0) + 1,
        )
        repo.saveProject(project)
        jsonObjectOf("ok" to true, "id" to project.id, "name" to project.name)
    }

    register("get_goals", "List goals.", objSchema()) { jsonObjectOf("ok" to true, "goals" to JSONArray(repo.goals().map { JSONObject(it.toJson()) })) }
    register("create_goal", "Create a goal.", objSchema("title" to str(), "description" to str(), "targetDate" to str(), "relatedProjectId" to str(), "priority" to num(), required = listOf("title"))) { args ->
        val now = nowMillis()
        val id = newId()
        repo.saveGoal(
            Goal(id, args.requiredString("title"), args.optStringOrNull("description"), GoalStatus.ACTIVE, args.optDoubleOr("priority", 0.6), parseDeadline(args.optStringOrNull("targetDate")), args.optStringOrNull("relatedProjectId"), null, now, now, repo.deviceId, 1, null),
        )
        jsonObjectOf("ok" to true, "id" to id)
    }
    register("update_goal", "Update a goal. Progress they report toward a goal in context (\"ran 12 km\" toward a half marathon) goes in progressSummary here, not in remember.", objSchema("id" to str(), "title" to str(), "status" to enumField<GoalStatus>(), "progressSummary" to str(), "priority" to num(), required = listOf("id"))) { args ->
        val existing = repo.getGoal(args.requiredString("id")) ?: throw ToolValidationException("Goal not found")
        repo.saveGoal(existing.copy(
            title = args.optStringOrNull("title") ?: existing.title,
            status = parseEnum<GoalStatus>(args.optStringOrNull("status"), COMMON_DONE + COMMON_DROPPED) ?: existing.status,
            progressSummary = args.optStringOrNull("progressSummary") ?: existing.progressSummary,
            priority = args.optDoubleOr("priority", existing.priority),
            updatedAt = nowMillis(),
            version = existing.version + 1,
        ))
        jsonObjectOf("ok" to true)
    }

    register("get_tasks", "List tasks.", objSchema()) { jsonObjectOf("ok" to true, "tasks" to JSONArray(repo.tasks().map { JSONObject(it.toJson()) })) }
    register("create_task", "Create a task only when they intend to do something.", objSchema("title" to str(), "description" to str(), "dueAt" to str(WHEN_HINT), "relatedProjectId" to str("Project id or name"), "relatedGoalId" to str(), starField, repeatField, required = listOf("title"))) { args ->
        val now = nowMillis()
        val id = newId()
        val project = args.optStringOrNull("relatedProjectId")?.let { findProject(it) }
        repo.saveTask(TaskItem(id, args.requiredString("title"), args.optStringOrNull("description"), TaskStatus.OPEN, parseDeadline(args.optStringOrNull("dueAt")), project, args.optStringOrNull("relatedGoalId"), now, now, repo.deviceId, 1, null, starred = args.star(false), repeat = args.repeat(null)))
        jsonObjectOf("ok" to true, "id" to id)
    }
    register(
        "update_task",
        "Update a task by id or exact title, including moving its due time. Status DROPPED deletes it.",
        objSchema("id" to str("Task id or title"), "status" to enumField<TaskStatus>(), "title" to str(), "position" to num("1 = first among open tasks"), "description" to str(), "dueAt" to str(WHEN_HINT), "relatedProjectId" to str("Move it under this project (id or name)"), starField, repeatField, required = listOf("id")),
    ) { args ->
        val existing = requireTask(args.requiredString("id"))
        val status = parseEnum<TaskStatus>(
            args.optStringOrNull("status"),
            COMMON_DONE + COMMON_DROPPED + mapOf("TODO" to "OPEN", "PENDING" to "OPEN"),
        ) ?: existing.status
        repo.saveTask(
            existing.copy(
                title = args.optStringOrNull("title") ?: existing.title,
                description = args.optStringOrNull("description") ?: existing.description,
                dueAt = parseDeadline(args.optStringOrNull("dueAt")) ?: existing.dueAt,
                relatedProjectId = args.optStringOrNull("relatedProjectId")?.let { findProject(it) } ?: existing.relatedProjectId,
                starred = args.star(existing.starred),
                repeat = args.repeat(existing.repeat),
                status = status,
                updatedAt = nowMillis(),
                version = existing.version + 1,
                deletedAt = if (status == TaskStatus.DROPPED) nowMillis() else existing.deletedAt,
            ),
        )
        // Models fill unused fields with 0, so only a real place (1 or more) moves it.
        args.optDouble("position").takeIf { it >= 1 }?.let { position ->
            val others = repo.tasks().filter { it.status == TaskStatus.OPEN && it.id != existing.id }.sortedWith(compareBy({ it.position }, { it.createdAt }))
            val at = (position.toInt() - 1).coerceIn(0, others.size)
            repo.reorderTasks((others.take(at).map { it.id } + existing.id + others.drop(at).map { it.id }))
        }
        // A repeating task ticked done is open again, at its next time.
        val saved = repo.getTask(existing.id)!!
        jsonObjectOf("ok" to true, "id" to existing.id, "title" to saved.title, "status" to saved.status.name).apply {
            if (saved.repeat != null && status == TaskStatus.DONE) put("nextDueAt", saved.dueAt)
        }
    }

    register("get_commitments", "List commitments.", objSchema()) { jsonObjectOf("ok" to true, "commitments" to JSONArray(repo.commitments().map { JSONObject(it.toJson()) })) }
    register("create_commitment", "Create a commitment the person actually promised.", objSchema("title" to str(), "description" to str(), "dueAt" to str(WHEN_HINT), "promisedTo" to str(), required = listOf("title"))) { args ->
        val now = nowMillis()
        val id = newId()
        repo.saveCommitment(Commitment(id, args.requiredString("title"), args.optStringOrNull("description"), CommitmentStatus.OPEN, parseDeadline(args.optStringOrNull("dueAt")), args.optStringOrNull("promisedTo"), null, now, now, repo.deviceId, 1, null))
        jsonObjectOf("ok" to true, "id" to id)
    }
    register(
        "update_commitment",
        "Update a commitment by id or exact title, including moving its due time.",
        objSchema(
            "id" to str("Commitment id or title"),
            "status" to enumField<CommitmentStatus>(),
            "title" to str(),
            "description" to str(),
            "dueAt" to str(WHEN_HINT),
            "promisedTo" to str(),
            required = listOf("id"),
        ),
    ) { args ->
        val existing = requireCommitment(args.requiredString("id"))
        val status = parseEnum<CommitmentStatus>(args.optStringOrNull("status"), COMMON_DONE + COMMON_DROPPED) ?: existing.status
        repo.saveCommitment(
            existing.copy(
                title = args.optStringOrNull("title") ?: existing.title,
                description = args.optStringOrNull("description") ?: existing.description,
                dueAt = parseDeadline(args.optStringOrNull("dueAt")) ?: existing.dueAt,
                promisedTo = args.optStringOrNull("promisedTo") ?: existing.promisedTo,
                status = status,
                updatedAt = nowMillis(),
                version = existing.version + 1,
            ),
        )
        jsonObjectOf("ok" to true, "id" to existing.id, "status" to status.name)
    }

    register("get_open_loops", "List unfinished threads.", objSchema()) { jsonObjectOf("ok" to true, "openLoops" to JSONArray(repo.openLoops().map { JSONObject(it.toJson()) })) }
    register("create_open_loop", "Record an unfinished thread worth keeping.", objSchema("description" to str(), "importance" to num(), "confidence" to num(), "relatedEntityType" to str("Optional: person, project, task, commitment"), "relatedEntityId" to str(), required = listOf("description"))) { args ->
        val now = nowMillis()
        val id = newId()
        repo.saveOpenLoop(OpenLoop(id, args.requiredString("description"), OpenLoopStatus.OPEN, args.optDoubleOr("importance", 0.5), args.optDoubleOr("confidence", 0.6), args.optStringOrNull("relatedEntityType"), args.optStringOrNull("relatedEntityId"), now, now, repo.deviceId, 1, null))
        jsonObjectOf("ok" to true, "id" to id)
    }
    register("update_open_loop", "Update an open loop.", objSchema("id" to str(), "status" to enumField<OpenLoopStatus>(), "description" to str(), required = listOf("id"))) { args ->
        val existing = repo.getOpenLoop(args.requiredString("id")) ?: throw ToolValidationException("Open loop not found")
        repo.saveOpenLoop(existing.copy(description = args.optStringOrNull("description") ?: existing.description, status = parseEnum<OpenLoopStatus>(args.optStringOrNull("status"), COMMON_DROPPED + mapOf("CLOSED" to "CLOSED", "DONE" to "CLOSED")) ?: existing.status, updatedAt = nowMillis(), version = existing.version + 1))
        jsonObjectOf("ok" to true)
    }
    register("close_open_loop", "Close an open loop.", objSchema("id" to str(), required = listOf("id"))) { args ->
        val existing = repo.getOpenLoop(args.requiredString("id")) ?: throw ToolValidationException("Open loop not found")
        repo.saveOpenLoop(existing.copy(status = OpenLoopStatus.CLOSED, updatedAt = nowMillis(), version = existing.version + 1))
        jsonObjectOf("ok" to true)
    }

    register("get_routines", "List routines.", objSchema()) { jsonObjectOf("ok" to true, "routines" to JSONArray(repo.routines().map { JSONObject(it.toJson()) })) }
    register("create_routine", "Create a routine; an inferred one should have lower confidence.", objSchema("title" to str(), "description" to str(), "schedule" to str(), "confidence" to num(), "source" to oneOf("USER_EXPLICIT when they said it, AGENT_INFERENCE when you noticed a pattern", "USER_EXPLICIT", "AGENT_INFERENCE"), required = listOf("title"))) { args ->
        val now = nowMillis()
        val id = newId()
        val source = parseEnum<MemorySource>(args.optStringOrNull("source")) ?: MemorySource.AGENT_INFERENCE
        repo.saveRoutine(Routine(id, args.requiredString("title"), args.optStringOrNull("description"), args.optStringOrNull("schedule"), args.optDoubleOr("confidence", 0.55), source, now, now, repo.deviceId, 1, null))
        jsonObjectOf("ok" to true, "id" to id)
    }
    register("update_routine", "Update a routine.", objSchema("id" to str(), "confidence" to num(), "schedule" to str(), "title" to str(), required = listOf("id"))) { args ->
        val existing = repo.getRoutine(args.requiredString("id")) ?: throw ToolValidationException("Routine not found")
        repo.saveRoutine(existing.copy(title = args.optStringOrNull("title") ?: existing.title, schedule = args.optStringOrNull("schedule") ?: existing.schedule, confidence = args.optDoubleOr("confidence", existing.confidence), updatedAt = nowMillis(), version = existing.version + 1))
        jsonObjectOf("ok" to true)
    }

    val listField = "list" to str("Which list, as a short lowercase name such as packing, books or gifts. Omit for groceries.")
    register("get_groceries", "List the items on the grocery list, or on another named list.", objSchema(listField)) { args ->
        val list = listName(args.optStringOrNull("list"))
        jsonObjectOf("ok" to true, "list" to list, "groceries" to JSONArray(repo.groceries().filter { it.list == list }.map { JSONObject(it.toJson()) }))
    }
    register("add_grocery", "Add a grocery, including when they say they are out of something. With list set, add an item to that named list instead; a new name starts a new list. One call per item.", objSchema("name" to str("One item, never several joined by commas"), "quantity" to str(), "category" to str("Aisle, such as dairy or produce"), "reason" to str(), "dueAt" to str(WHEN_HINT), listField, starField, required = listOf("name"))) { args ->
        val now = nowMillis()
        val name = args.requiredString("name")
        val list = listName(args.optStringOrNull("list"))
        repo.learningTransaction {
            // Same name already on the list, ticked or not: bring it back instead of adding a second copy.
            val existing = repo.groceries().firstOrNull { it.name.equals(name, true) && it.list == list }
            val item = (existing ?: GroceryItem(newId(), name, null, null, GroceryStatus.ACTIVE, null, 0.0, null, null, now, now, repo.deviceId, 0, null, list, repo.nextListPosition(list))).copy(
                quantity = args.optStringOrNull("quantity") ?: existing?.quantity,
                category = args.optStringOrNull("category") ?: existing?.category,
                reason = args.optStringOrNull("reason") ?: existing?.reason,
                // A due date on a finished item belonged to last time.
                dueAt = parseDeadline(args.optStringOrNull("dueAt")) ?: existing?.dueAt?.takeIf { existing.status == GroceryStatus.ACTIVE },
                starred = args.star(existing?.starred == true && existing.status == GroceryStatus.ACTIVE),
                status = GroceryStatus.ACTIVE,
            )
            val undo = writeListItem(existing, item)
            jsonObjectOf("ok" to true, "id" to item.id, "created" to (existing == null), "list" to list, "undo" to JSONArray(listOf(undo))).apply {
                if (list == Identity.WATCH_LIST && !settings.read().webSearchEnabled) put("note", "Web search is off, so the morning note can't check this until they turn it on in Settings.")
            }
        }
    }
    register("update_grocery", "Update an item on the grocery list or a named list (PURCHASED ticks it). Set list only to move it to another list.", objSchema("id" to str(), "status" to enumField<GroceryStatus>(), "quantity" to str(), "name" to str("Rename"), "notes" to str(), "category" to str("Aisle, such as dairy or produce"), "dueAt" to str(WHEN_HINT), listField, "position" to num("1 = first"), starField, required = listOf("id"))) { args ->
        repo.learningTransaction {
            val existing = findListItem(args.requiredString("id"), null)
            val list = args.optStringOrNull("list")?.let { listName(it) } ?: existing.list
            val undo = writeListItem(existing, existing.copy(
                status = parseEnum<GroceryStatus>(args.optStringOrNull("status"), COMMON_DROPPED + mapOf("BOUGHT" to "PURCHASED", "PURCHASED" to "PURCHASED", "ACTIVE" to "ACTIVE")) ?: existing.status,
                quantity = args.optStringOrNull("quantity") ?: existing.quantity,
                name = args.optStringOrNull("name")?.trim()?.take(MAX_ITEM_LENGTH) ?: existing.name,
                // Models send unused fields as "", so an empty note keeps the one there ("leave alone" must survive a tick).
                notes = args.optStringOrNull("notes")?.trim() ?: existing.notes,
                category = args.optStringOrNull("category")?.trim()?.lowercase()?.ifEmpty { null } ?: existing.category,
                dueAt = parseDeadline(args.optStringOrNull("dueAt")) ?: existing.dueAt,
                starred = args.star(existing.starred),
                list = list,
            ))
            // ponytail: undo puts back its fields, not its place; keep the old position in the undo entry if that matters.
            // Models fill unused fields with 0 or "", so only a real place (1 or more) moves it.
            args.optDouble("position").takeIf { it >= 1 }?.let { position ->
                val others = repo.groceries().filter { it.list == list && it.id != existing.id }.sortedWith(compareBy({ it.position }, { it.createdAt }))
                val at = (position.toInt() - 1).coerceIn(0, others.size)
                val moved = repo.getGrocery(existing.id)!!
                // Positions are ordering, not content: renumbering leaves versions alone so undo checks stay valid.
                (others.take(at) + moved + others.drop(at)).forEachIndexed { index, item -> if (item.position != index) repo.saveGrocery(item.copy(position = index)) }
            }
            jsonObjectOf("ok" to true, "id" to existing.id, "list" to list, "undo" to JSONArray(listOf(undo)))
        }
    }
    register("remove_grocery", "Remove an item from the grocery list or a named list.", objSchema("id" to str(), listField, required = listOf("id"))) { args ->
        repo.learningTransaction {
            val existing = findListItem(args.requiredString("id"), args.optStringOrNull("list")?.let { listName(it) })
            val undo = writeListItem(existing, existing.copy(status = GroceryStatus.DROPPED))
            jsonObjectOf("ok" to true, "id" to existing.id, "list" to existing.list, "undo" to JSONArray(listOf(undo)))
        }
    }
    register(
        "add_list_items",
        "Make a checklist, add steps to one, or with replace break that item into steps in its place. Names already on it are skipped.",
        objSchema(
            "list" to str("Short name such as room; not groceries"),
            "items" to arr("Steps, in order"),
            "replace" to str("Item id"),
            required = listOf("list", "items"),
        ),
    ) { args ->
        val list = listName(args.requiredString("list"))
        if (list == DEFAULT_LIST) throw ToolValidationException("Use add_grocery for groceries")
        val names = args.optStringList("items").map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
        if (names.isEmpty()) throw ToolValidationException("items needs at least one step")
        if (names.size > MAX_ITEMS_PER_CALL) throw ToolValidationException("At most $MAX_ITEMS_PER_CALL items at a time")
        if (names.any { it.length > MAX_ITEM_LENGTH }) throw ToolValidationException("Keep each item under $MAX_ITEM_LENGTH characters")
        repo.learningTransaction {
            val replaceId = args.optStringOrNull("replace")
            if (replaceId != null) {
                val gone = repo.getGrocery(replaceId) ?: throw ToolValidationException("List item not found: use an id from context")
                if (gone.list != list) throw ToolValidationException("That item is on the ${gone.list} list, not $list")
                // A retried breakdown: the item was already replaced, so nothing is applied twice.
                if (gone.deletedAt != null) return@learningTransaction jsonObjectOf("ok" to true, "list" to list, "alreadyReplaced" to true, "undo" to JSONArray())
            }
            val target = replaceId?.let { findListItem(it, list) }
            val live = repo.groceries().filter { it.list == list }.sortedWith(compareBy({ it.position }, { it.createdAt }))
            val skipped = names.filter { name -> live.any { it.id != target?.id && it.name.equals(name, true) } }
            val now = nowMillis()
            val created = (names - skipped.toSet()).map { name ->
                GroceryItem(newId(), name, null, null, GroceryStatus.ACTIVE, null, 0.0, null, null, now, now, repo.deviceId, 0, null, list)
            }
            val undo = listOfNotNull(target?.let { writeListItem(it, it.copy(status = GroceryStatus.DROPPED)) }).toMutableList()
            val at = target?.let { t -> live.indexOfFirst { it.id == t.id } } ?: live.size
            val ordered = live.take(at) + created + live.drop(if (target != null) at + 1 else at)
            ordered.forEachIndexed { index, item ->
                when {
                    item in created -> undo += writeListItem(null, item.copy(position = index))
                    // Positions are ordering, not content: renumbering leaves versions alone so undo checks stay valid.
                    item.position != index -> repo.saveGrocery(item.copy(position = index))
                }
            }
            jsonObjectOf("ok" to true, "list" to list, "ids" to JSONArray(created.map { it.id }), "skipped" to JSONArray(skipped), "undo" to JSONArray(undo))
        }
    }
    register("show_list", "Show a named list under this reply as a checklist.", objSchema("list" to str(), required = listOf("list"))) { args ->
        val list = listName(args.requiredString("list"))
        // Groceries already bought stay off it: what is shown is what is still to buy, ticked off in the store.
        val items = repo.groceries().filter { it.list == list && (list != DEFAULT_LIST || it.status == GroceryStatus.ACTIVE) }
            .sortedWith(compareBy({ it.position }, { it.createdAt }))
        if (items.isEmpty()) throw ToolValidationException(if (list == DEFAULT_LIST) "Nothing is on the grocery list" else "No list named $list")
        jsonObjectOf("ok" to true, "list" to list, "items" to JSONArray(items.map { JSONObject(it.toJson()) }))
    }
    register(
        "tick_all",
        "Tick off every open grocery, optionally keeping some, as in bought everything except eggs. With list set, tick off that named list instead, as in everything is packed.",
        objSchema("except" to arr("Names to keep"), listField, "untick" to bool("Untick all instead, to reuse the list")),
    ) { args ->
        val (from, to) = if (args.optBoolean("untick")) GroceryStatus.PURCHASED to GroceryStatus.ACTIVE else GroceryStatus.ACTIVE to GroceryStatus.PURCHASED
        changeWholeList(args, listName(args.optStringOrNull("list"))) { if (it.status == from) it.copy(status = to) else null }
    }
    register("rename_list", "Rename a whole list.", objSchema("list" to str(), "to" to str("New short lowercase name"), required = listOf("list", "to"))) { args ->
        val from = listName(args.requiredString("list"))
        val to = listName(args.requiredString("to"))
        // The morning note finds the watch list by name, and groceries is the default list.
        if (setOf(from, to).any { it == DEFAULT_LIST || it == Identity.WATCH_LIST }) throw ToolValidationException("Groceries and the watch list keep their names")
        if (repo.groceries().none { it.list == from }) throw ToolValidationException("No list named $from")
        if (from != to && repo.groceries().any { it.list == to }) throw ToolValidationException("There is already a list named $to: move items one by one with update_grocery")
        changeWholeList(JSONObject(), from) { it.copy(list = to) }.put("list", to).put("from", from)
    }
    register(
        "remove_list",
        "Delete a whole named list and everything on it, when they ask to delete, remove or get rid of a list. They can undo it.",
        objSchema("list" to str(), required = listOf("list")),
    ) { args ->
        val list = namedList(args.requiredString("list"))
        if (list == DEFAULT_LIST) throw ToolValidationException("The grocery list stays, since buy again learns from it: remove items with remove_grocery, or tick_all")
        changeWholeList(args, list) { it.copy(status = GroceryStatus.DROPPED) }
    }
    register(
        "clear_done",
        "Clear the ticked items off a named list, deleting them, or with list tasks, the finished tasks, as in clear the done ones. Open items stay.",
        objSchema("list" to str("A named list, or tasks"), required = listOf("list")),
    ) { args ->
        val raw = listName(args.requiredString("list"))
        if (raw == "tasks" && repo.groceries().none { it.list == raw }) {
            val now = nowMillis()
            val done = repo.tasks().filter { it.status == TaskStatus.DONE }
            done.forEach { repo.saveTask(it.copy(status = TaskStatus.DROPPED, deletedAt = now, updatedAt = now, version = it.version + 1)) }
            return@register jsonObjectOf("ok" to true, "list" to "tasks", "removed" to done.size)
        }
        val list = namedList(raw)
        // Bought groceries are what buy again learns from.
        if (list == DEFAULT_LIST) throw ToolValidationException("Bought groceries stay, since buy again learns from them")
        changeWholeList(args, list) { if (it.status == GroceryStatus.PURCHASED) it.copy(status = GroceryStatus.DROPPED) else null }
    }

    register("get_important_dates", "List important dates.", objSchema()) { jsonObjectOf("ok" to true, "dates" to JSONArray(repo.importantDates().map { JSONObject(it.toJson()) })) }
    register(
        "create_important_date",
        "Save a date to remember, yearly or once: their own birthday or anniversary (recurrence yearly), or another fixed date. Someone else's birthday goes on update_person.",
        objSchema(
            "title" to str(),
            "dateIso" to str("Gregorian or Jalali date; it is normalized to ISO before storage"),
            "relatedPersonId" to str(),
            "recurrence" to str("yearly, monthly, or omit for a one-off date"),
            "notes" to str(),
            "importance" to num("0-1"),
            required = listOf("title", "dateIso"),
        ),
    ) { args ->
        val now = nowMillis()
        val title = args.requiredString("title")
        val dateIso = normalizeDateIso(args.requiredString("dateIso"), nowZoned()) ?: args.requiredString("dateIso")
        val relatedPersonId = args.optStringOrNull("relatedPersonId")
        val existing = repo.importantDates().firstOrNull { date ->
            (relatedPersonId != null && date.relatedPersonId == relatedPersonId) ||
                date.title.equals(title, ignoreCase = true)
        }
        val item = (existing ?: ImportantDate(
            id = newId(),
            title = title,
            dateIso = dateIso,
            recurrence = null,
            relatedPersonId = relatedPersonId,
            notes = null,
            importance = 0.7,
            createdAt = now,
            updatedAt = now,
            deviceId = repo.deviceId,
            version = 1,
            deletedAt = null,
        )).copy(
            title = title,
            dateIso = dateIso,
            recurrence = args.optStringOrNull("recurrence") ?: existing?.recurrence,
            relatedPersonId = relatedPersonId ?: existing?.relatedPersonId,
            notes = args.optStringOrNull("notes") ?: existing?.notes,
            importance = args.optDoubleOr("importance", existing?.importance ?: 0.7),
            updatedAt = now,
            version = (existing?.version ?: 0) + 1,
        )
        repo.saveImportantDate(item)
        jsonObjectOf("ok" to true, "id" to item.id, "created" to (existing == null))
    }
    register("update_important_date", "Update an important date.", objSchema("id" to str(), "title" to str(), "dateIso" to str(), required = listOf("id"))) { args ->
        val existing = repo.getImportantDate(args.requiredString("id")) ?: throw ToolValidationException("Date not found")
        repo.saveImportantDate(existing.copy(title = args.optStringOrNull("title") ?: existing.title, dateIso = normalizeDateIso(args.optStringOrNull("dateIso"), nowZoned()) ?: existing.dateIso, updatedAt = nowMillis(), version = existing.version + 1))
        jsonObjectOf("ok" to true)
    }

    register("get_recurring_responsibilities", "List recurring responsibilities.", objSchema()) { jsonObjectOf("ok" to true, "items" to JSONArray(repo.responsibilities().map { JSONObject(it.toJson()) })) }
    register("create_recurring_responsibility", "Create a recurring responsibility.", objSchema("title" to str(), "cadence" to str(), "nextDueAt" to str(WHEN_HINT), "notes" to str(), required = listOf("title", "cadence"))) { args ->
        val now = nowMillis()
        repo.responsibilities().firstOrNull { com.her.core.lexicalOverlap(args.requiredString("title"), it.title) >= 0.5 }
            ?.let { return@register jsonObjectOf("ok" to true, "id" to it.id, "alreadyExists" to true, "title" to it.title, "note" to "This one is already kept; update it instead of adding another.") }
        val id = newId()
        repo.saveResponsibility(RecurringResponsibility(id, args.requiredString("title"), args.requiredString("cadence"), parseDeadline(args.optStringOrNull("nextDueAt")), null, args.optStringOrNull("notes"), now, now, repo.deviceId, 1, null))
        jsonObjectOf("ok" to true, "id" to id)
    }
    register("update_recurring_responsibility", "Update a recurring responsibility.", objSchema("id" to str(), "title" to str(), "cadence" to str(), required = listOf("id"))) { args ->
        val existing = repo.getResponsibility(args.requiredString("id")) ?: throw ToolValidationException("Not found")
        repo.saveResponsibility(existing.copy(title = args.optStringOrNull("title") ?: existing.title, cadence = args.optStringOrNull("cadence") ?: existing.cadence, updatedAt = nowMillis(), version = existing.version + 1))
        jsonObjectOf("ok" to true)
    }

    register("relate_memories", "Create a lightweight relationship between two entities.", objSchema("sourceType" to str(), "sourceId" to str(), "relationshipType" to str(), "targetType" to str(), "targetId" to str(), required = listOf("sourceType", "sourceId", "relationshipType", "targetType", "targetId"))) { args ->
        val now = nowMillis()
        val id = newId()
        repo.saveRelationship(MemoryRelationship(id, args.requiredString("sourceType"), args.requiredString("sourceId"), args.requiredString("relationshipType"), args.requiredString("targetType"), args.requiredString("targetId"), now, now, repo.deviceId, 1, null))
        jsonObjectOf("ok" to true, "id" to id)
    }
}

private const val MAX_ITEMS_PER_CALL = 30

/** A live item, on [list] when one is named. */
private suspend fun ToolRegistry.findListItem(id: String, list: String?): GroceryItem {
    val item = repo.getGrocery(id)?.takeIf { it.deletedAt == null } ?: throw ToolValidationException("List item not found: use an id from context")
    if (list != null && list != item.list) throw ToolValidationException("That item is on the ${item.list} list, not $list")
    return item
}

/**
 * Applies [change] to each item on [list] not named in `except`; null leaves an item as it is. An item they tapped
 * this turn keeps its state and is listed in `skipped`.
 */
private suspend fun ToolRegistry.changeWholeList(args: JSONObject, list: String, change: (GroceryItem) -> GroceryItem?): JSONObject {
    val except = args.optStringList("except").map { it.trim().lowercase() }.toSet()
    return repo.learningTransaction {
        val undo = JSONArray()
        val skipped = JSONArray()
        repo.groceries().filter { it.list == list && it.name.trim().lowercase() !in except }.forEach { item ->
            val after = change(item) ?: return@forEach
            if (tappedThisTurn(item)) skipped.put(item.name) else undo.put(writeListItem(item, after))
        }
        jsonObjectOf("ok" to true, "list" to list, "skipped" to skipped, "undo" to undo)
    }
}

/** A list that exists, or an error naming the ones that do, so a near miss isn't reported as done. */
private suspend fun ToolRegistry.namedList(raw: String): String {
    val list = listName(raw)
    val names = repo.groceries().map { it.list }.distinct()
    if (list !in names) throw ToolValidationException("No list named $list; lists: ${names.joinToString()}")
    return list
}

/** They changed it by hand after this turn began, so her change, written before she saw theirs, must not land. */
private fun ToolRegistry.tappedThisTurn(item: GroceryItem): Boolean = item.userEditedAt?.let { it >= turnStartedAt } == true

/**
 * The one way her tools change a list item ([before] null when she creates it): a tap made during this turn wins,
 * a dropped item is deleted so it never lingers as an open row, and the version moves on. Returns what undo needs
 * to put it back: its state before and the version her change left.
 */
private suspend fun ToolRegistry.writeListItem(before: GroceryItem?, after: GroceryItem): JSONObject {
    if (before != null && tappedThisTurn(before)) {
        val state = if (before.status == GroceryStatus.PURCHASED) "ticked" else "unticked"
        throw ToolValidationException("They just changed “${before.name}” by hand while you were replying (it is now $state); leave it as they set it")
    }
    val now = nowMillis()
    val saved = after.copy(
        deletedAt = if (after.status == GroceryStatus.DROPPED) after.deletedAt ?: now else null,
        updatedAt = now,
        version = (before?.version ?: 0) + 1,
    )
    repo.saveGrocery(saved)
    return JSONObject()
        .put("id", saved.id)
        .put("before", before?.let { JSONObject().put("name", it.name).put("status", it.status.name).put("notes", it.notes).put("deletedAt", it.deletedAt).put("list", it.list).put("quantity", it.quantity).put("dueAt", it.dueAt) } ?: JSONObject.NULL)
        .put("versionAfter", saved.version)
}

/** A note about someone adds to what was kept: a full rewrite that already holds the old text replaces it, a repeat is dropped. */
internal fun merged(old: String?, new: String?): String? = when {
    new.isNullOrBlank() -> old
    old.isNullOrBlank() || new.contains(old, ignoreCase = true) -> new
    old.contains(new, ignoreCase = true) -> old
    else -> "$old; $new"
}

/** STAR or UNSTAR; models fill unused fields with "" or false, so a plain boolean would unstar by accident. */
private val starField = "star" to oneOf("Pin to Today", "", "STAR", "UNSTAR")

private fun JSONObject.star(old: Boolean): Boolean = when (optStringOrNull("star")?.uppercase()) {
    "STAR" -> true
    "UNSTAR" -> false
    else -> old
}

private val repeatField = "repeat" to oneOf("A tick moves dueAt on", "", "DAILY", "WEEKLY", "MONTHLY", "YEARLY", "NONE")

private fun JSONObject.repeat(old: String?): String? = when (val r = optStringOrNull("repeat")?.uppercase()) {
    "NONE" -> null
    in REPEATS -> r
    else -> old
}
