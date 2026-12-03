package com.her

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.her.agent.tools.ToolRegistry
import com.her.core.FakeClock
import com.her.data.calendar.CalendarDataSource
import com.her.data.db.HerDatabase
import com.her.data.remote.WebSearchClient
import com.her.data.repository.HerRepository
import com.her.data.retrieval.HybridRanker
import com.her.data.secure.AppSettingsStore
import java.time.Instant
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class MoneyLogTest {
    private val context = ApplicationProvider.getApplicationContext<Application>()
    private val db = Room.inMemoryDatabaseBuilder(context, HerDatabase::class.java).allowMainThreadQueries().build()
    private val settings = AppSettingsStore(context, "money_${System.nanoTime()}")
    private val repo = HerRepository(db, settings, FakeClock(Instant.parse("2026-10-07T10:00:00Z").toEpochMilli()))
    private val tools = ToolRegistry(repo, HybridRanker(repo), settings, CalendarDataSource(context), WebSearchClient())

    @After
    fun tearDown() {
        db.close()
    }

    private suspend fun call(name: String, args: String) = tools.execute(name, args).also { assertTrue(it.payloadJson, it.ok) }.let { JSONObject(it.payloadJson) }

    @Test
    fun totalsAddUpPerCurrencyAndUndoRemovesOne() = runBlocking {
        val lunch = call("log_expense", """{"amount":200,"what":"lunch","category":"Food"}""")
        call("log_expense", """{"amount":50,"what":"taxi","category":"transport"}""")
        call("log_expense", """{"amount":12.5,"what":"book","currency":"EUR"}""")

        val all = call("get_expenses", "{}")
        assertEquals(3, all.getInt("count"))
        assertEquals(250.0, all.getJSONObject("totalByCurrency").getDouble("unspecified"), 0.0)
        assertEquals(12.5, all.getJSONObject("totalByCurrency").getDouble("EUR"), 0.0)
        assertEquals(1, call("get_expenses", """{"category":"food"}""").getInt("count"))

        assertTrue(tools.undo("expenses", lunch.getString("id")))
        assertEquals(50.0, call("get_expenses", "{}").getJSONObject("totalByCurrency").getDouble("unspecified"), 0.0)
    }

    @Test
    fun aZeroOrNegativeAmountIsRefused() = runBlocking {
        assertFalse(tools.execute("log_expense", """{"amount":0,"what":"nothing"}""").ok)
        assertFalse(tools.execute("log_expense", """{"amount":-5,"what":"refund"}""").ok)
    }

    @Test
    fun aCorrectionFixesAndARemovalDrops() = runBlocking {
        val lunch = call("log_expense", """{"amount":200,"what":"lunch","category":"food"}""").getString("id")
        call("update_expense", """{"id":"$lunch","amount":150,"category":"transport"}""")
        val all = call("get_expenses", "{}")
        assertEquals(150.0, all.getJSONObject("totalByCurrency").getDouble("unspecified"), 0.0)
        assertEquals("transport", all.getJSONArray("expenses").getJSONObject(0).getString("category"))
        call("update_expense", """{"id":"$lunch","remove":true}""")
        assertEquals(0, call("get_expenses", "{}").getInt("count"))
    }

    @Test
    fun aLimitCountsOnlyItsCategoryAndCurrencyAndIsReplaced() = runBlocking {
        call("set_spending_limit", """{"limit":1000,"category":"food"}""")
        call("set_spending_limit", """{"limit":500,"category":"food"}""")
        call("log_expense", """{"amount":200,"what":"lunch","category":"food"}""")
        call("log_expense", """{"amount":50,"what":"taxi","category":"transport"}""")
        call("log_expense", """{"amount":9,"what":"cake","category":"food","currency":"EUR"}""")
        val limits = call("get_expenses", "{}").getJSONArray("limits")
        assertEquals(1, limits.length())
        assertEquals(200.0, limits.getJSONObject(0).getDouble("spent"), 0.0)
        assertEquals(300.0, limits.getJSONObject(0).getDouble("left"), 0.0)
        assertFalse(tools.execute("set_spending_limit", """{"category":"food","limit":-5}""").ok)
        assertFalse(tools.execute("set_spending_limit", """{"category":"food"}""").ok)
        assertEquals("a bad limit must not lose the old one", 1, call("get_expenses", "{}").getJSONArray("limits").length())
        call("set_spending_limit", """{"category":"food","remove":true}""")
        assertEquals(0, call("get_expenses", "{}").getJSONArray("limits").length())
    }

    @Test
    fun aLimitCountsHomeMoneyHoweverItIsNamed() = runBlocking {
        repo.saveProfile(repo.getProfile().copy(timezone = "Asia/Tehran"))
        call("set_spending_limit", """{"limit":1000,"category":"food"}""")
        call("log_expense", """{"amount":200,"what":"lunch","category":"food","currency":"toman"}""")
        call("log_expense", """{"amount":100,"what":"نان","category":"food","currency":"تومان"}""")
        call("log_expense", """{"amount":50,"what":"tea","category":"food"}""")
        call("log_expense", """{"amount":9,"what":"cake","category":"food","currency":"EUR"}""")
        call("log_expense", """{"amount":7,"what":"gum","category":"food","currency":"rial"}""")
        assertEquals(350.0, call("get_expenses", "{}").getJSONArray("limits").getJSONObject(0).getDouble("spent"), 0.0)
        // Naming the currency later replaces the same limit instead of adding a second.
        val limits = call("set_spending_limit", """{"limit":2000,"category":"food","currency":"Toman"}""").getJSONArray("limits")
        assertEquals(1, limits.length())
        assertEquals(350.0, limits.getJSONObject(0).getDouble("spent"), 0.0)
    }

    @Test
    fun homeMoneyFollowsTheCountry() {
        fun key(name: String?, region: String) = com.her.agent.tools.currencyKey(name, "Europe/Berlin", region)
        listOf(null, "", "EUR", "euros", "€").forEach { assertEquals("$it", "", key(it, "DE")) }
        listOf("USD", "dollars", "$").forEach { assertEquals(it, "", key(it, "US")) }
        assertEquals("toman", key("Toman", "DE"))
        assertEquals("eur", key("EUR", ""))
    }

    @Test
    fun debtsNetPerPersonAndSettleInParts() = runBlocking {
        val lent = call("log_debt", """{"person":"Reza","amount":2000,"direction":"THEY_OWE_ME"}""").getString("id")
        call("log_debt", """{"person":"Reza","amount":500,"direction":"I_OWE"}""")
        assertEquals(1500.0, call("get_debts", """{"person":"reza"}""").getJSONObject("netByPerson").getDouble("Reza (unspecified)"), 0.0)
        assertEquals(1500.0, call("settle_debt", """{"id":"$lent","amount":500}""").getDouble("left"), 0.0)
        call("settle_debt", """{"id":"$lent"}""")
        assertEquals(1, call("get_debts", "{}").getInt("count"))
        assertFalse(tools.execute("settle_debt", """{"id":"$lent"}""").ok)
    }

    @Test
    fun aSplitBillLogsTheirShareAndWhatEachOwes() = runBlocking {
        val split = call("split_bill", """{"total":1200,"people":["Sara","Ali","Mina"],"what":"dinner"}""")
        assertEquals(300.0, split.getDouble("share"), 0.0)
        assertEquals(300.0, call("get_expenses", "{}").getJSONObject("totalByCurrency").getDouble("unspecified"), 0.0)
        val debts = call("get_debts", "{}")
        assertEquals(3, debts.getInt("count"))
        assertEquals(300.0, debts.getJSONObject("netByPerson").getDouble("Sara (unspecified)"), 0.0)
    }
}
