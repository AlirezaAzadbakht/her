package com.her.agent.tools

import com.her.core.ToolValidationException
import com.her.core.jsonObjectOf
import com.her.core.newId
import com.her.core.optStringOrNull
import com.her.core.requiredString
import com.her.data.db.ExpenseEntity
import org.json.JSONArray
import org.json.JSONObject

private const val DAY_MS = 24 * HOUR_MS

internal fun ToolRegistry.registerMoneyTools() {
    register(
        "log_expense",
        "Record money they say they spent (\"spent 200 on lunch\", \"the taxi was 50\"). One call per amount. Not for prices, budgets, or money they plan to spend.",
        objSchema(
            "amount" to num("Positive number, as they said it"),
            "what" to str("What it was for, in their words"),
            "currency" to str("Only if they named one, e.g. toman, EUR"),
            "category" to str("One lowercase word, e.g. food, transport, home"),
            "when" to str("When it was spent if not now. $WHEN_HINT"),
            required = listOf("amount", "what"),
        ),
    ) { a ->
        val amount = a.getDouble("amount")
        if (amount <= 0) throw ToolValidationException("amount must be positive")
        val now = nowMillis()
        val item = ExpenseEntity(
            id = newId(),
            amount = amount,
            currency = a.optStringOrNull("currency")?.trim(),
            what = a.requiredString("what").trim().take(200),
            category = a.optStringOrNull("category")?.trim()?.lowercase(),
            spentAt = parseWhen(a.optStringOrNull("when")) ?: now,
            createdAt = now,
            updatedAt = now,
            deviceId = repo.deviceId,
            version = 1,
            deletedAt = null,
        )
        repo.saveExpense(item)
        jsonObjectOf("ok" to true, "id" to item.id, "amount" to item.amount, "what" to item.what)
    }
    register(
        "get_expenses",
        "What they logged as spent in a period, with totals. Call before answering how much they spent; never add amounts from memory. Defaults to the last 30 days.",
        objSchema(
            "from" to str("Start of the period. $WHEN_HINT"),
            "to" to str("End of the period, exclusive. $WHEN_HINT"),
            "category" to str(),
        ),
    ) { a ->
        val to = parseWhen(a.optStringOrNull("to")) ?: (nowMillis() + 1)
        val from = parseWhen(a.optStringOrNull("from")) ?: (to - 30 * DAY_MS)
        val category = a.optStringOrNull("category")?.trim()?.lowercase()
        val rows = repo.expensesBetween(from, to).filter { category == null || it.category == category }
        // Amounts in different currencies are never added together.
        fun totals(key: (ExpenseEntity) -> String) = JSONObject().apply {
            rows.groupBy(key).forEach { (name, items) -> put(name, items.sumOf { it.amount }) }
        }
        val zone = nowZoned().zone
        jsonObjectOf(
            "ok" to true,
            "count" to rows.size,
            "totalByCurrency" to totals { it.currency ?: "unspecified" },
            "totalByCategory" to totals { "${it.category ?: "other"} (${it.currency ?: "unspecified"})" },
            "expenses" to JSONArray(rows.take(40).map {
                jsonObjectOf(
                    "id" to it.id, "amount" to it.amount, "currency" to it.currency, "what" to it.what, "category" to it.category,
                    "when" to java.time.Instant.ofEpochMilli(it.spentAt).atZone(zone).toLocalDateTime().toString(),
                )
            }),
            "notShown" to (rows.size - 40).coerceAtLeast(0),
            "limits" to JSONArray(repo.limitStatus(nowZoned())),
        )
    }
}

internal const val LIMIT_KIND = "MONEY_LIMIT"
internal const val DEBT_KIND = "DEBT"

private fun live(kind: String) = { r: com.her.data.db.CompanionRecord -> r.kind == kind && r.deletedAt == null }

/** A number argument, null when absent or zero: providers fill unused optional numbers with zero. */
private fun JSONObject.amountOrNull(key: String): Double? =
    if (!has(key) || isNull(key) || optDouble(key, 0.0) == 0.0) null else getDouble(key).also { if (it < 0) throw ToolValidationException("$key must be positive") }

/**
 * What a limit compares currencies by: "" for money where they live, however they name it or leave it out, else the
 * currency's own name. So "5M" counts "200 toman" in Tehran, and never euros. Rials stay apart: ten to a toman.
 */
internal fun currencyKey(currency: String?, zoneId: String, region: String = java.util.Locale.getDefault().country): String {
    val name = currency?.trim()?.lowercase().orEmpty()
    val home = if (zoneId == "Asia/Tehran" || region == "IR") {
        setOf("toman", "تومان", "تومن", "irt")
    } else {
        runCatching { java.util.Currency.getInstance(java.util.Locale("", region)) }.getOrNull()?.let { c ->
            setOf(c.currencyCode.lowercase(), c.getSymbol(java.util.Locale("en", region)).lowercase()) +
                c.getDisplayName(java.util.Locale.ENGLISH).lowercase().split(" ") + c.displayName.lowercase().split(" ")
        }.orEmpty()
    }
    return if (name in home || name.removeSuffix("s") in home) "" else name
}

/** Each live spending limit with what was spent against it since the start of its week or month. */
internal suspend fun com.her.data.repository.HerRepository.limitStatus(now: java.time.ZonedDateTime): List<JSONObject> {
    val limits = companionRecords().filter(live(LIMIT_KIND)).map { it.data() }
    if (limits.isEmpty()) return emptyList()
    val day = now.toLocalDate().atStartOfDay(now.zone)
    // ponytail: weeks start on Saturday, as in Iran; make it a setting if people elsewhere ask.
    fun start(period: String) = (if (period == "week") day.with(java.time.temporal.TemporalAdjusters.previousOrSame(java.time.DayOfWeek.SATURDAY)) else day.withDayOfMonth(1)).toInstant().toEpochMilli()
    val rows = expensesBetween(minOf(start("week"), start("month")), now.toInstant().toEpochMilli() + 1)
    return limits.map { l ->
        val period = l.optString("period", "month")
        val category = l.optString("category").ifBlank { null }
        val currency = currencyKey(l.optString("currency"), now.zone.id)
        val spent = rows.filter { it.spentAt >= start(period) && currencyKey(it.currency, now.zone.id) == currency && (category == null || it.category == category) }
            .sumOf { it.amount }
        JSONObject(l.toString()).put("spent", spent).put("left", l.getDouble("limit") - spent)
    }
}

internal suspend fun com.her.data.repository.HerRepository.openDebts(): List<com.her.data.db.CompanionRecord> =
    companionRecords().filter { live(DEBT_KIND)(it) && !it.data().has("settledAt") }.sortedBy { it.createdAt }

internal fun ToolRegistry.registerMoneyExtras() {
    register(
        "update_expense",
        "Fix a logged expense they correct (\"it was 150\") or remove a wrong one. id from get_expenses.",
        objSchema(
            "id" to str(), "amount" to num(), "what" to str(), "currency" to str(), "category" to str(),
            "when" to str(WHEN_HINT), "remove" to bool("True to remove it"),
            required = listOf("id"),
        ),
    ) { a ->
        val item = repo.getExpense(a.requiredString("id"))?.takeIf { it.deletedAt == null } ?: throw ToolValidationException("No such expense")
        val now = nowMillis()
        val next = if (a.optBoolean("remove")) item.copy(deletedAt = now) else item.copy(
            amount = a.amountOrNull("amount") ?: item.amount,
            what = a.optStringOrNull("what")?.trim()?.take(200) ?: item.what,
            currency = a.optStringOrNull("currency")?.trim() ?: item.currency,
            category = a.optStringOrNull("category")?.trim()?.lowercase() ?: item.category,
            spentAt = parseWhen(a.optStringOrNull("when")) ?: item.spentAt,
        )
        repo.saveExpense(next.copy(updatedAt = now, version = item.version + 1))
        jsonObjectOf("ok" to true, "id" to item.id, "removed" to (next.deletedAt != null), "amount" to next.amount, "what" to next.what)
    }
    register(
        "set_spending_limit",
        "A spending limit they set (\"keep food under 5M this month\"). Replaces the one for the same category and currency.",
        objSchema(
            "limit" to num("Positive amount"),
            "category" to str("As in log_expense; omit for all spending"),
            "currency" to str("Only if they named one"),
            "period" to oneOf("Default month", "week", "month"),
            "remove" to bool("True to drop it"),
            required = emptyList(),
        ),
    ) { a ->
        val category = a.optStringOrNull("category")?.trim()?.lowercase()
        val currency = a.optStringOrNull("currency")?.trim()
        val now = nowMillis()
        val zone = nowZoned().zone.id
        // Checked before the old limit goes, so a bad amount never loses it.
        val limit = a.amountOrNull("limit")
        if (limit == null && !a.optBoolean("remove")) throw ToolValidationException("limit must be positive")
        repo.companionRecords().filter(live(LIMIT_KIND)).filter {
            val d = it.data()
            d.optString("category").ifBlank { null } == category && currencyKey(d.optString("currency"), zone) == currencyKey(currency, zone)
        }.forEach { repo.saveCompanionRecord(it.copy(deletedAt = now, updatedAt = now, version = it.version + 1)) }
        if (a.optBoolean("remove")) return@register jsonObjectOf("ok" to true, "removed" to true)
        val data = JSONObject().put("limit", limit).put("period", a.optStringOrNull("period") ?: "month")
        category?.let { data.put("category", it) }
        currency?.let { data.put("currency", it) }
        val id = "$LIMIT_KIND:${newId()}"
        repo.saveCompanionRecord(com.her.data.db.CompanionRecord(id, id, LIMIT_KIND, data.toString(), now, now, repo.deviceId, 1))
        jsonObjectOf("ok" to true, "id" to id, "limits" to JSONArray(repo.limitStatus(nowZoned())))
    }
    register(
        "log_debt",
        "Money owed between them and someone (\"I lent Reza 2M\", \"I owe Sara 300\").",
        objSchema(
            "person" to str(),
            "amount" to num(),
            "direction" to oneOf("Who owes whom", "THEY_OWE_ME", "I_OWE"),
            "currency" to str("Only if they named one"),
            "what" to str(),
            required = listOf("person", "amount", "direction"),
        ),
    ) { a -> jsonObjectOf("ok" to true, "id" to saveDebt(a.requiredString("person"), a.amountOrNull("amount") ?: throw ToolValidationException("amount must be positive"), a.requiredString("direction"), a.optStringOrNull("currency"), a.optStringOrNull("what"))) }
    register(
        "settle_debt",
        "Money owed was paid back. id from get_debts or context; amount only for a partial payment.",
        objSchema("id" to str(), "amount" to num(), required = listOf("id")),
    ) { a ->
        val row = repo.getCompanionRecord(a.requiredString("id"))?.takeIf { live(DEBT_KIND)(it) && !it.data().has("settledAt") } ?: throw ToolValidationException("No open debt with that id")
        val data = row.data()
        val now = nowMillis()
        val paid = a.amountOrNull("amount")
        val left = data.getDouble("amount") - (paid ?: data.getDouble("amount"))
        if (left > 0) data.put("amount", left) else data.put("settledAt", now)
        repo.saveCompanionRecord(row.copy(content = data.toString(), updatedAt = now, version = row.version + 1))
        jsonObjectOf("ok" to true, "id" to row.id, "left" to left.coerceAtLeast(0.0))
    }
    register(
        "get_debts",
        "Open money owed between them and others, net per person and currency.",
        objSchema("person" to str("Only this person")),
    ) { a ->
        val person = a.optStringOrNull("person")?.trim()
        val rows = repo.openDebts().map { it.id to it.data() }.filter { person == null || it.second.optString("person").equals(person, true) }
        val totals = JSONObject()
        rows.groupBy { (_, d) -> "${d.optString("person")} (${d.optString("currency").ifBlank { "unspecified" }})" }.forEach { (key, items) ->
            // Positive: they owe the user. Negative: the user owes them.
            totals.put(key, items.sumOf { (_, d) -> d.getDouble("amount") * if (d.optString("direction") == "I_OWE") -1 else 1 })
        }
        jsonObjectOf("ok" to true, "count" to rows.size, "netByPerson" to totals, "debts" to JSONArray(rows.map { (id, d) -> JSONObject(d.toString()).put("id", id) }))
    }
    register(
        "split_bill",
        "They paid a shared bill: logs their equal share as an expense and what each other person owes them.",
        objSchema(
            "total" to num(),
            "people" to arr("The others, by name"),
            "what" to str(), "currency" to str("Only if they named one"), "category" to str(),
            required = listOf("total", "people", "what"),
        ),
    ) { a ->
        val total = a.amountOrNull("total") ?: throw ToolValidationException("total must be positive")
        val people = a.getJSONArray("people").let { arr -> (0 until arr.length()).map { arr.getString(it).trim() }.filter { it.isNotEmpty() } }
        if (people.isEmpty()) throw ToolValidationException("Name at least one other person")
        val share = Math.round(total / (people.size + 1) * 100) / 100.0
        val what = a.requiredString("what").trim().take(200)
        val currency = a.optStringOrNull("currency")?.trim()
        val now = nowMillis()
        repo.saveExpense(ExpenseEntity(newId(), share, currency, what, a.optStringOrNull("category")?.trim()?.lowercase(), now, now, now, repo.deviceId, 1, null))
        val ids = people.map { saveDebt(it, share, "THEY_OWE_ME", currency, what) }
        jsonObjectOf("ok" to true, "share" to share, "people" to JSONArray(people), "debtIds" to JSONArray(ids))
    }
}

private suspend fun ToolRegistry.saveDebt(person: String, amount: Double, direction: String, currency: String?, what: String?): String {
    if (direction !in setOf("THEY_OWE_ME", "I_OWE")) throw ToolValidationException("direction must be THEY_OWE_ME or I_OWE")
    val data = JSONObject().put("person", person.trim().take(80)).put("amount", amount).put("direction", direction)
    currency?.trim()?.let { data.put("currency", it) }
    what?.trim()?.let { data.put("what", it.take(200)) }
    val now = nowMillis()
    val id = "$DEBT_KIND:${newId()}"
    repo.saveCompanionRecord(com.her.data.db.CompanionRecord(id, id, DEBT_KIND, data.toString(), now, now, repo.deviceId, 1))
    return id
}
