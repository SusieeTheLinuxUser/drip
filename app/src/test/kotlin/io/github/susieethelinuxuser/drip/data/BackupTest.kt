package io.github.susieethelinuxuser.drip.data

import android.app.NotificationManager
import io.github.susieethelinuxuser.drip.DripApp
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.Reason
import io.github.susieethelinuxuser.drip.core.ReminderSettings
import java.time.LocalDate
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
class BackupTest {
    private val day = LocalDate.parse("2027-02-18")

    /** No field has its default value, so a forgotten one shows up as a difference. */
    private val full = SubscriptionRow(
        7, "Discord „Nitro”\n", "discord", "brand:discord", true, 4799, "PLN", Period.QUARTERLY, true, day, 18, true,
        Status.ENDED, true, day.minusDays(3), listOf(Reason.PRICE_CHANGED, Reason.CHECK_PLAN), "someone@example.com", "web",
        "https://example.org", "Ask first", 985, "USD", day.minusMonths(1), 2, true,
    )
    private val plain = SubscriptionRow(9, "Gym", null, minor = 100, currency = "EUR", period = Period.WEEKLY,
        anchor = day, billingDay = 18, anchorPaid = false, status = Status.REJECTED)
    private val payments = listOf(
        TransactionRow(3, day, "DISCORD NITRO żółć", -4799, "PLN", "1234", 7),
        TransactionRow(4, day, "KIOSK", -300, "PLN", "1234"),
    )
    private val backup = Backup(day, 2, listOf(full, plain), payments, ReminderSettings(true, 1, 3, setOf(7)))

    private fun read(text: String) = Backup.read(text.toByteArray())
    private fun edited(change: JSONObject.() -> Unit) = read(JSONObject(backup.toBytes().decodeToString()).apply(change).toString())

    @Test fun `everything comes back`() {
        assertEquals(Backup.Result.Success(backup), Backup.read(backup.toBytes()))
        assertEquals(1, backup.shown)
    }

    @Test fun `every database column is in the file`() {
        val schemas = generateSequence(1) { it + 1 }.map { javaClass.getResource("/${DripDatabase::class.java.name}/$it.json") }.takeWhile { it != null }
        val tables = JSONObject(schemas.last()!!.readText()).getJSONObject("database").getJSONArray("entities")
        val file = JSONObject(backup.toBytes().decodeToString())
        for (i in 0 until tables.length()) {
            val table = tables.getJSONObject(i)
            val fields = table.getJSONArray("fields")
            val columns = List(fields.length()) { fields.getJSONObject(it).getString("columnName") }
            val name = if (table.getString("tableName") == "subscriptions") "subscriptions" else "payments"
            assertEquals(columns.toSet(), file.getJSONArray(name).getJSONObject(0).keys().asSequence().toSet())
        }
    }

    @Test fun `unknown and missing optional fields are fine`() {
        val result = edited {
            put("later", "x")
            remove("reminders")
            getJSONArray("subscriptions").getJSONObject(0).put("colour", "red").put("reasons", org.json.JSONArray(listOf("NEW_REASON", "CHECK_PLAN"))).remove("gifted")
        } as Backup.Result.Success
        assertEquals(full.copy(reasons = listOf(Reason.CHECK_PLAN), gifted = false), result.backup.subscriptions.first())
        assertEquals(ReminderSettings(), result.backup.reminders)
    }

    @Test fun `bad files are refused`() {
        for (text in listOf("", "Data;Opis;Kwota", "{}", "[]", backup.toBytes().decodeToString().dropLast(40))) assertEquals(Backup.Result.NotABackup, read(text))
        assertEquals(Backup.Result.TooNew, edited { put("format", Backup.FORMAT + 1) })
        fun first(change: JSONObject.() -> Unit) = edited { getJSONArray("subscriptions").getJSONObject(0).change() }
        assertEquals(Backup.Result.NotABackup, first { put("billingDay", 0) })
        assertEquals(Backup.Result.NotABackup, first { put("anchor", "2027-02-31") })
        assertEquals(Backup.Result.NotABackup, first { put("period", "DAILY") })
        assertEquals(Backup.Result.NotABackup, first { put("id", 9) })
        assertEquals(Backup.Result.NotABackup, first { remove("priceCurrency") })
    }

    @Test @Config(application = DripApp::class)
    fun `restoring replaces what was there`() = runBlocking {
        val app = RuntimeEnvironment.getApplication() as DripApp
        val prefs = app.getSharedPreferences("renewals", 0)
        app.repository.save(plain.copy(id = 0, name = "Old", status = Status.ACTIVE))
        prefs.edit().putLong("7/2027-02-18", 1).commit()
        shadowOf(app.getSystemService(NotificationManager::class.java)).setNotificationsEnabled(false)

        assertTrue(app.reminders.restore(backup))
        assertFalse(prefs.contains("7/2027-02-18"))
        assertEquals(listOf(full), app.repository.subscriptions.first())
        assertEquals(payments.take(1), app.repository.charges.first())
        val again = app.reminders.backup()
        assertEquals(backup.copy(created = again.created, reminders = backup.reminders.copy(offered = true)), again)
        // New rows must not reuse a restored id.
        assertTrue(app.repository.save(plain.copy(id = 0)) > 9)
    }
}
