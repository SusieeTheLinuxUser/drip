package io.github.susieethelinuxuser.drip

import android.content.Context
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import io.github.susieethelinuxuser.drip.core.Period
import io.github.susieethelinuxuser.drip.data.FreeMonths
import io.github.susieethelinuxuser.drip.data.Status
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.ui.DripViewModel
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "en")
class WidgetTest {
    private val context: Context = RuntimeEnvironment.getApplication()
    private val today = LocalDate.of(2027, 1, 2)
    private fun row(id: Long, name: String, minor: Long, days: Long, currency: String = "PLN") = today.plusDays(days).let {
        SubscriptionRow(id, name, null, minor = minor, currency = currency, period = Period.MONTHLY, anchor = it, billingDay = it.dayOfMonth, anchorPaid = false, status = Status.ACTIVE)
    }

    private fun state(vararg rows: SubscriptionRow) = DripViewModel.build(rows.toList(), emptyList(), true, today)
    private fun View.text(id: Int) = findViewById<TextView>(id).text.toString().replace('\u00A0', ' ')

    @Test fun totalSkipsFreeMonthsAndKeepsCurrenciesApart() {
        val free = row(1, "Discord", 4799, 0).startingOn(today, 2, FreeMonths(1, true))
        val view = context.totalWidget(state(free, row(2, "Gym", 9900, 1), row(3, "Music", 500, 5, "USD"))).apply(context, FrameLayout(context))
        assertEquals("99.00 zł", view.text(R.id.widget_amount))
        assertEquals("+ $5.00", view.text(R.id.widget_others))
        assertEquals("Gym · Tomorrow", view.text(R.id.widget_next))
    }

    @Test fun listShowsWhatFitsAndHidesSilentOnes() {
        val rows = arrayOf(row(1, "Gym", 9900, 0), row(2, "Gone", 100, 0).copy(stopped = true), row(3, "Discord", 4799, 1).copy(priceMinor = 985, priceCurrency = "USD"), row(4, "Later", 1, 9))
        val view = context.upcomingWidget(state(*rows), 2, HashMap()).apply(context, FrameLayout(context))
        val lines = view.findViewById<LinearLayout>(R.id.widget_rows)
        assertEquals(listOf("Gym", "Discord"), List(lines.childCount) { lines.getChildAt(it).text(R.id.widget_name) })
        assertEquals("≈ 47.99 zł", lines.getChildAt(1).text(R.id.widget_price))
        assertEquals(View.GONE, view.findViewById<View>(R.id.widget_empty).visibility)
    }

    @Test fun emptyAndSizes() {
        val view = context.upcomingWidget(state(), 3, HashMap()).apply(context, FrameLayout(context))
        assertEquals(View.VISIBLE, view.findViewById<View>(R.id.widget_empty).visibility)
        assertEquals(listOf(2, 1, 2, 8), listOf(0, 50, 110, 900).map { widgetRows(it, 1f) })
        assertEquals(1, widgetRows(110, 2f))
    }
}
