package io.github.susieethelinuxuser.drip.data

import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.core.Reason
import io.github.susieethelinuxuser.drip.core.ReminderSettings
import java.time.DateTimeException
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

/**
 * Everything the user would lose by uninstalling, as one JSON file.
 *
 * The file has to outlive the database schema, in both directions. Readers ignore fields they don't know and use
 * defaults for missing ones, so adding an optional field needs no new [FORMAT]. Raise it only when an older Drip
 * would misread the file, for example after adding a [Period] or [Status]. Older versions then refuse the file.
 */
data class Backup(
    val created: LocalDate,
    /** Detection rules that made these links. Older ones are checked again after a restore. */
    val rules: Int,
    val subscriptions: List<SubscriptionRow>,
    val payments: List<TransactionRow>,
    val reminders: ReminderSettings,
) {
    /** What the user calls subscriptions, without the remembered "no" answers. */
    val shown get() = subscriptions.count { it.status != Status.REJECTED }

    fun toBytes(): ByteArray = JSONObject()
        .put("app", APP).put("format", FORMAT).put("created", created.toString()).put("rules", rules)
        .put("subscriptions", JSONArray(subscriptions.map(::write)))
        .put("payments", JSONArray(payments.map(::write)))
        .put("reminders", JSONObject().put("enabled", reminders.enabled).put("regular", reminders.regular)
            .put("yearly", reminders.yearly).put("muted", JSONArray(reminders.muted.sorted())))
        .toString().toByteArray()

    sealed interface Result {
        data class Success(val backup: Backup) : Result
        data object NotABackup : Result
        /** Made by a newer Drip in a way this one can't read. */
        data object TooNew : Result
    }

    companion object {
        private const val APP = "drip"
        const val FORMAT = 1

        /** All or nothing: one unreadable row makes the whole file unreadable, so nothing goes missing quietly. */
        fun read(bytes: ByteArray): Result {
            try {
                val root = JSONObject(bytes.decodeToString())
                if (root.optString("app") != APP) return Result.NotABackup
                if (root.getInt("format") > FORMAT) return Result.TooNew
                val subscriptions = root.getJSONArray("subscriptions").objects().map(::subscription)
                val ids = subscriptions.mapTo(HashSet()) { it.id }
                val payments = root.getJSONArray("payments").objects().map(::payment)
                    .map { if (it.subscriptionId in ids) it else it.copy(subscriptionId = null) }
                require(ids.size == subscriptions.size && payments.distinctBy { it.id }.size == payments.size)
                require(ids.all { it > 0 } && payments.all { it.id > 0 })
                return Result.Success(Backup(LocalDate.parse(root.getString("created")), root.optInt("rules"),
                    subscriptions, payments, reminders(root.optJSONObject("reminders") ?: JSONObject(), ids)))
            } catch (_: JSONException) {
                return Result.NotABackup
            } catch (_: IllegalArgumentException) {
                return Result.NotABackup
            } catch (_: DateTimeException) {
                return Result.NotABackup
            }
        }

        private fun write(row: SubscriptionRow) = JSONObject()
            .put("id", row.id).put("name", row.name).put("brandId", row.brandId)
            .put("merchantKey", row.merchantKey).put("isStore", row.isStore)
            .put("minor", row.minor).put("currency", row.currency)
            .put("period", row.period.name).put("periodByUser", row.periodByUser)
            .put("anchor", row.anchor.toString()).put("billingDay", row.billingDay).put("anchorPaid", row.anchorPaid)
            .put("status", row.status.name).put("stopped", row.stopped).put("keptAt", row.keptAt?.toString())
            .put("reasons", JSONArray(row.reasons.map { it.name }))
            .put("email", row.email).put("boughtThrough", row.boughtThrough)
            .put("cancelLink", row.cancelLink).put("cancelNote", row.cancelNote)
            .put("priceMinor", row.priceMinor).put("priceCurrency", row.priceCurrency)
            .put("freeUntil", row.freeUntil?.toString()).put("freeMonths", row.freeMonths).put("gifted", row.gifted)

        private fun subscription(o: JSONObject) = SubscriptionRow(
            id = o.getLong("id"), name = o.getString("name"), brandId = o.text("brandId"),
            merchantKey = o.optString("merchantKey"), isStore = o.optBoolean("isStore"),
            minor = o.money("minor"), currency = o.currency("currency"),
            period = Period.valueOf(o.getString("period")), periodByUser = o.optBoolean("periodByUser"),
            anchor = LocalDate.parse(o.getString("anchor")), billingDay = o.getInt("billingDay").also { require(it in 1..31) },
            anchorPaid = o.getBoolean("anchorPaid"), status = Status.valueOf(o.getString("status")),
            stopped = o.optBoolean("stopped"), keptAt = o.text("keptAt")?.let(LocalDate::parse),
            reasons = o.optJSONArray("reasons").strings().mapNotNull { name -> Reason.entries.find { it.name == name } },
            email = o.optString("email"), boughtThrough = o.optString("boughtThrough"),
            cancelLink = o.text("cancelLink"), cancelNote = o.text("cancelNote"),
            priceMinor = if (o.isNull("priceMinor")) null else o.money("priceMinor"),
            priceCurrency = if (o.isNull("priceCurrency")) null else o.currency("priceCurrency"),
            freeUntil = o.text("freeUntil")?.let(LocalDate::parse), freeMonths = o.optInt("freeMonths"), gifted = o.optBoolean("gifted"),
        ).also { require((it.priceMinor == null) == (it.priceCurrency == null)) }

        private fun write(row: TransactionRow) = JSONObject()
            .put("id", row.id).put("date", row.date.toString()).put("description", row.description)
            .put("minor", row.minor).put("currency", row.currency).put("account", row.account)
            .put("subscriptionId", row.subscriptionId)

        private fun payment(o: JSONObject) = TransactionRow(
            id = o.getLong("id"), date = LocalDate.parse(o.getString("date")), description = o.getString("description"),
            minor = o.money("minor"), currency = o.currency("currency"), account = o.optString("account"),
            subscriptionId = if (o.isNull("subscriptionId")) null else o.getLong("subscriptionId"),
        )

        private fun reminders(o: JSONObject, ids: Set<Long>): ReminderSettings {
            val default = ReminderSettings()
            fun days(name: String, other: Int) = o.optInt(name, other).takeIf { it in 1..7 } ?: other
            return ReminderSettings(
                enabled = o.optBoolean("enabled"), regular = days("regular", default.regular), yearly = days("yearly", default.yearly),
                muted = o.optJSONArray("muted").strings().mapNotNullTo(HashSet()) { it.toLongOrNull()?.takeIf(ids::contains) },
            )
        }

        private fun JSONArray.objects() = List(length()) { getJSONObject(it) }
        private fun JSONArray?.strings() = if (this == null) emptyList() else List(length()) { getString(it) }
        private fun JSONObject.text(name: String) = if (isNull(name)) null else getString(name)
        private fun JSONObject.currency(name: String) = getString(name).also { require(it.isNotBlank()) }

        /** Yearly totals multiply this by up to 52 and add many of them up. */
        private fun JSONObject.money(name: String) = getLong(name).also { require(it in -MAX_MINOR..MAX_MINOR) }
        private const val MAX_MINOR = Long.MAX_VALUE / 1_000_000
    }
}
