package io.github.susieethelinuxuser.drip

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.os.Bundle
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.asAndroidPath
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withScale
import io.github.susieethelinuxuser.drip.data.SubscriptionRow
import io.github.susieethelinuxuser.drip.ui.DripState
import io.github.susieethelinuxuser.drip.ui.DripViewModel
import io.github.susieethelinuxuser.drip.ui.Formats
import io.github.susieethelinuxuser.drip.ui.Look
import io.github.susieethelinuxuser.drip.ui.SubUi
import io.github.susieethelinuxuser.drip.ui.logo
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private const val NEW_DAY = "io.github.susieethelinuxuser.drip.NEW_DAY"
private const val OPEN = "io.github.susieethelinuxuser.drip.OPEN"
private const val MAX_ROWS = 8

/** Plain RemoteViews: the Glance library would bring WorkManager and its network permission. */
abstract class DripWidget : AppWidgetProvider() {
    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == NEW_DAY) refresh(context)
    }

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context)

    override fun onDisabled(context: Context) = refresh(context)

    private fun refresh(context: Context) {
        val pending = goAsync()
        (context.applicationContext as DripApp).widgets.refresh { pending?.finish() }
    }
}

class TotalWidget : DripWidget()
class UpcomingWidget : DripWidget()

/** Redraws the widgets after a change in the app and at midnight, when "tomorrow" becomes "today". */
class Widgets(private val app: DripApp) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val lock = Mutex()
    private var observer: Job? = null

    /** Called from the main thread whenever the app opens. */
    fun watch() {
        if (observer == null) observer = scope.launch { app.repository.subscriptionChanges.collect { draw() } }
    }

    fun refresh(finished: () -> Unit = {}) = scope.launch {
        try {
            draw()
        } finally {
            finished()
        }
    }

    private suspend fun draw() = lock.withLock {
        // Some phones, such as work profiles on old versions, have no widgets at all.
        val manager = AppWidgetManager.getInstance(app) ?: return@withLock
        val totals = manager.getAppWidgetIds(ComponentName(app, TotalWidget::class.java))
        val lists = manager.getAppWidgetIds(ComponentName(app, UpcomingWidget::class.java))
        val alarms = app.getSystemService(AlarmManager::class.java)!!
        val midnight = PendingIntent.getBroadcast(app, 0, Intent(app, UpcomingWidget::class.java).setAction(NEW_DAY), PendingIntent.FLAG_IMMUTABLE)
        if (totals.isEmpty() && lists.isEmpty()) {
            alarms.cancel(midnight)
            return@withLock
        }
        val today = LocalDate.now()
        alarms.set(AlarmManager.RTC, today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(), midnight)

        val state = DripViewModel.build(app.repository.reminderRows(), emptyList(), true, today)
        for (id in totals) manager.updateAppWidget(id, app.totalWidget(state))
        if (lists.isEmpty()) return@withLock
        val tiles = HashMap<Long, Bitmap>()
        for (id in lists) {
            val size = manager.getAppWidgetOptions(id)
            // Launchers report the height when held sideways as the smallest one, and upright as the largest.
            val (wide, tall) = listOf(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT)
                .map { app.upcomingWidget(state, widgetRows(size.getInt(it), app.resources.configuration.fontScale), tiles) }
            manager.updateAppWidget(id, RemoteViews(wide, tall))
        }
    }
}

/** How many charges fit. Some launchers report no height at first. */
internal fun widgetRows(height: Int, fontScale: Float): Int =
    (((if (height > 0) height else 110) - 16) / (maxOf(34f, 37f * fontScale) + 10)).toInt().coerceIn(1, MAX_ROWS)

private fun DripState.comingCharges() = upcoming.filter { it.row.canRemind() }

private fun Context.formats() = Formats(resources.configuration.locales[0])

private fun Context.dayOf(date: LocalDate, today: LocalDate, formats: Formats): String = when (date) {
    today -> getString(R.string.today)
    today.plusDays(1) -> getString(R.string.tomorrow)
    else -> if (date < today.plusMonths(10)) formats.day(date) else formats.date(date)
}

private fun Context.openApp(row: SubscriptionRow? = null): PendingIntent {
    val intent = Intent(this, MainActivity::class.java).setAction(OPEN)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    if (row != null) intent.putExtra(OPEN_RENEWAL, row.id)
    return PendingIntent.getActivity(this, row?.id?.hashCode() ?: 0, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
}

internal fun Context.totalWidget(state: DripState): RemoteViews {
    val formats = formats()
    val views = RemoteViews(packageName, R.layout.widget_total)
    val main = state.wallets.firstOrNull()
    val others = state.wallets.drop(1).joinToString("") { " + " + formats.money(it.monthly, it.currency) }
    val next = state.comingCharges().firstOrNull()
    views.setTextViewText(R.id.widget_amount, main?.let { wallet ->
        val sum = formats.money(wallet.monthly, wallet.currency)
        if (wallet.paying.any { it.row.priceMinor != null }) "≈\u00A0$sum" else sum
    } ?: "–")
    views.setTextViewText(R.id.widget_others, others.removePrefix(" "))
    views.setViewVisibility(R.id.widget_others, if (others.isEmpty()) View.GONE else View.VISIBLE)
    views.setTextViewText(R.id.widget_next, next?.let { it.row.name + " · " + dayOf(it.next, state.today, formats) } ?: getString(R.string.widget_empty))
    views.setOnClickPendingIntent(android.R.id.background, openApp())
    return views
}

internal fun Context.upcomingWidget(state: DripState, rows: Int, tiles: MutableMap<Long, Bitmap>): RemoteViews {
    val formats = formats()
    val views = RemoteViews(packageName, R.layout.widget_upcoming)
    val coming = state.comingCharges().take(rows)
    views.removeAllViews(R.id.widget_rows)
    views.setViewVisibility(R.id.widget_empty, if (coming.isEmpty()) View.VISIBLE else View.GONE)
    views.setOnClickPendingIntent(android.R.id.background, openApp())
    for (sub in coming) {
        val line = RemoteViews(packageName, R.layout.widget_row)
        line.setImageViewBitmap(R.id.widget_logo, tiles.getOrPut(sub.id) { tile(sub) })
        line.setTextViewText(R.id.widget_name, sub.row.name)
        line.setTextViewText(R.id.widget_day, dayOf(sub.next, state.today, formats))
        line.setTextViewText(R.id.widget_price, formats.about(formats.money(sub.row.minor, sub.currency), sub.row))
        line.setOnClickPendingIntent(R.id.widget_line, openApp(sub.row))
        views.addView(R.id.widget_rows, line)
    }
    return views
}

/** The same rounded logo tile as in the app, as a picture, because a widget cannot draw paths. */
private fun Context.tile(sub: SubUi): Bitmap {
    val look: Look = sub.look
    val size = (34 * resources.displayMetrics.density).toInt().coerceAtLeast(1)
    val dark = resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES
    val bitmap = createBitmap(size, size)
    val canvas = Canvas(bitmap)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = look.ground(dark).toArgb() }
    canvas.drawRoundRect(0f, 0f, size.toFloat(), size.toFloat(), size * 0.32f, size * 0.32f, paint)
    paint.color = look.icon.toArgb()
    if (look.iconId != null) {
        val scale = size * 0.53f / 24
        canvas.translate(size * 0.235f, size * 0.235f)
        canvas.withScale(scale, scale) { drawPath(logo(look.iconId).asAndroidPath(), paint) }
    } else {
        paint.typeface = ResourcesCompat.getFont(this, R.font.onest)
        paint.fontVariationSettings = "'wght' 600"
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = size * 0.5f
        canvas.drawText(look.letter, size / 2f, size / 2f - (paint.ascent() + paint.descent()) / 2, paint)
    }
    return bitmap
}
