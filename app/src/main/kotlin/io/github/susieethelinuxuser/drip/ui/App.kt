@file:OptIn(ExperimentalSharedTransitionApi::class)

package io.github.susieethelinuxuser.drip.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.susieethelinuxuser.drip.AppLock
import io.github.susieethelinuxuser.drip.OwnerWants
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.ReminderTarget
import io.github.susieethelinuxuser.drip.ui.theme.DripTheme
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import java.io.Serializable

/** One page of the app. The open ones are kept when Android restarts it. */
sealed interface Place : Serializable {
    data class Main(val tab: Tab, val chargeDay: Long? = null, val tap: Long = 0) : Place
    data class Detail(val id: Long) : Place
    data class Payments(val stopped: Boolean, val selected: Long? = null) : Place
    /** Null adds a new one. */
    data class Edit(val id: Long?) : Place
    data object Review : Place { private fun readResolve(): Any = Review }
    data object Reminders : Place { private fun readResolve(): Any = Reminders }
    data object Backup : Place { private fun readResolve(): Any = Backup }
    data object Licences : Place { private fun readResolve(): Any = Licences }
}

internal fun Place.defersReminder() = this is Place.Edit || this is Place.Payments && selected != null

private class Shared(val layout: SharedTransitionScope, val content: AnimatedVisibilityScope)

private val LocalShared = compositionLocalOf<Shared?> { null }

private const val MOVE_MS = 320

/** Makes a block on the map grow into the coloured top of its detail page. */
@Composable
fun Modifier.sharedBlock(id: Long): Modifier {
    val shared = LocalShared.current ?: return this
    return with(shared.layout) {
        this@sharedBlock.sharedBounds(
            rememberSharedContentState("block-$id"), shared.content,
            boundsTransform = { _, _ -> tween(MOVE_MS, easing = FastOutSlowInEasing) },
        )
    }
}

@Composable
fun DripApp(model: DripViewModel, lock: AppLock, ask: (OwnerWants) -> Unit, destination: ReminderTarget?, consumed: () -> Unit) = DripTheme {
    val configuration = LocalConfiguration.current
    val formats = remember(configuration) { Formats(configuration.locales[0]) }
    CompositionLocalProvider(LocalFormats provides formats, LocalFontScale provides configuration.fontScale) {
        val state by model.state.collectAsStateWithLifecycle()
        val locked by lock.locked.collectAsStateWithLifecycle()
        val open = rememberSaveableStateHolder()
        Box(Modifier.fillMaxSize().background(LocalDripColors.current.ground)) {
            // Taken away, not covered, so nothing can read or tap it. What was typed and open comes back, as after a rotation.
            if (locked) {
                StatusBarIcons(null)
                LockScreen { ask(OwnerWants.OPEN) }
            } else open.SaveableStateProvider("app") {
                state?.let { Screens(it, model, { LockSetting(lock, ask) }, destination, consumed) }
            }
        }
    }
}

@Composable
private fun Screens(state: DripState, model: DripViewModel, lockSetting: @Composable () -> Unit, destination: ReminderTarget?, consumed: () -> Unit) {
    var stack by rememberSaveable { mutableStateOf(listOf<Place>(Place.Main(Tab.HOME))) }
    val importing by model.import.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) model.import(context.contentResolver, uri)
    }
    // Phones disagree on the type of a CSV file, so every file can be picked and the reader checks what is inside.
    val pick = {
        try {
            picker.launch(arrayOf("*/*"))
        } catch (_: ActivityNotFoundException) {
            // A phone without any file app. Nothing can be picked there.
        }
    }
    val saved = rememberSaveableStateHolder()
    /** A screen that is left forgets what was typed in it. The tabs keep their place. */
    fun show(places: List<Place>) {
        for (left in stack - places.toSet()) if (left !is Place.Main || left.chargeDay != null) saved.removeState(left)
        stack = places
    }
    fun back() = show(if (stack.size > 1) stack.dropLast(1) else listOf(Place.Main(Tab.HOME)))

    BackHandler(stack != listOf(Place.Main(Tab.HOME)) || importing != null) {
        if (importing != null) { if (importing != ImportState.Working) model.closeImport() } else back()
    }
    val detail = (stack.last() as? Place.Detail)?.takeIf { importing == null }?.let { state.find(it.id) }
    StatusBarIcons(detail)

    // Keep the clock outside the scrolling viewport, including during shared transitions.
    val top = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
    val barColor = detail?.look?.shownGround() ?: LocalDripColors.current.ground
    Spacer(Modifier.fillMaxWidth().height(top).background(barColor))
    val viewport = Modifier.fillMaxSize().padding(top = top).clipToBounds()
    val safe = WindowInsets.safeDrawing.only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom).asPaddingValues()

    ReminderNavigation(destination, state, importing != null || stack.last().defersReminder(), model::reminderExists, ::show, consumed)

    val job = importing
    if (job != null) {
        Box(viewport) {
            ImportScreen(
                job, safe,
                onClose = { model.closeImport(); show(listOf(Place.Main(Tab.HOME))) },
                onReview = { model.closeImport(); show(listOf(Place.Main(Tab.HOME), Place.Review)) },
                onPayments = { stopped ->
                    model.stoppedIds = (job as? ImportState.Done)?.result?.stoppedIds.orEmpty()
                    model.closeImport()
                    show(listOf(Place.Main(Tab.HOME), Place.Payments(stopped)))
                },
                onRetry = { model.closeImport(); pick() },
            )
        }
        return
    }

    SharedTransitionLayout(viewport) {
        AnimatedContent(
            stack.last(),
            transitionSpec = { fadeIn(tween(MOVE_MS)) togetherWith fadeOut(tween(MOVE_MS / 2)) },
            label = "screen",
        ) { place ->
            CompositionLocalProvider(LocalShared provides Shared(this@SharedTransitionLayout, this@AnimatedContent)) {
                saved.SaveableStateProvider(place) {
                    // A screen that is fading out still gets taps. A second tap on "Save" must not save twice.
                    val once = { action: () -> Unit -> if (stack.last() == place) action() }
                    Screen(place, state, model, lockSetting, safe, { once { show(stack + it) } }, { once(::back) }, pick, once) { once { show(listOf(Place.Main(it))) } }
                }
            }
        }
    }
}

@Composable
private fun Screen(place: Place, state: DripState, model: DripViewModel, lockSetting: @Composable () -> Unit, safe: PaddingValues, go: (Place) -> Unit, back: () -> Unit, pick: () -> Unit, once: (() -> Unit) -> Unit, onTab: (Tab) -> Unit) {
    val context = LocalContext.current
    fun openLink(url: String) {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, url.toUri().normalizeScheme()))
        } catch (_: ActivityNotFoundException) {
            android.widget.Toast.makeText(context, R.string.no_browser, android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    when (place) {
        is Place.Main -> Box(Modifier.fillMaxSize()) {
            val bars = PaddingValues(bottom = safe.calculateBottomPadding() + 66.dp)
            val backup = { model.closeBackup(); go(Place.Backup) }
            when (place.tab) {
                Tab.HOME ->
                    if (state.isEmpty && !state.hasStatement) EmptyScreen(bars, pick, backup) { go(Place.Edit(null)) }
                    else HomeScreen(state, bars, { go(Place.Detail(it)) }, { go(Place.Review) }, { onTab(Tab.ADD) }, { go(Place.Payments(false)) }) { go(Place.Reminders) }
                Tab.CALENDAR -> CalendarScreen(state, bars, place.chargeDay) { go(Place.Detail(it)) }
                Tab.ADD -> AddScreen(bars, lockSetting, pick, if (state.hasStatement) ({ go(Place.Payments(false)) }) else null, { go(Place.Edit(null)) }, backup, { go(Place.Licences) }) { openLink(ISSUE_CHOOSER) }
            }
            NavBar(place.tab, onTab, Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(LocalDripColors.current.ground).navigationBarsPadding())
        }
        is Place.Detail -> {
            val sub = state.find(place.id)
            if (sub == null) LaunchedEffect(Unit) { back() } else {
                DetailScreen(sub, state.today, safe, back, { go(Place.Edit(place.id)) }, ::openLink)
            }
        }
        is Place.Edit -> {
            val sub = place.id?.let(state::find)
            if (place.id != null && sub == null) LaunchedEffect(Unit) { back() } else {
                val local = remember { runCatching { java.util.Currency.getInstance(java.util.Locale.getDefault()).currencyCode }.getOrNull() }
                EditScreen(
                    sub, state.today, state.wallets.firstOrNull()?.currency ?: local ?: "PLN", safe, back,
                    onSave = { once { model.save(it); back() } },
                    onRemove = { model.remove(place.id!!); onTab(Tab.HOME) },
                    onEnd = { model.end(place.id!!); back() },
                )
            }
        }
        is Place.Payments -> PaymentsScreen(
            model, state, safe, place, back, { go(Place.Detail(it)) }, { go(place.copy(selected = it)) },
        ) { group, row ->
            once { model.link(group, row); onTab(Tab.HOME) }
        }
        Place.Review -> ReviewScreen(state, safe, back, model::confirm, model::reject, model::end)
        Place.Reminders -> ReminderScreen(safe, back)
        Place.Backup -> BackupScreen(model, state, safe, back) { go(Place.Reminders) }
        Place.Licences -> LicencesScreen(safe, back)
    }
}

/** Dark clock and battery icons on a light top, light ones on a dark top. */
@Composable
private fun StatusBarIcons(open: SubUi?) {
    val view = LocalView.current
    val dark = LocalDripColors.current.isDark
    val lightTop = open?.look?.let { it.text.luminance() < 0.5f } ?: !dark
    LaunchedEffect(lightTop) {
        val window = (view.context as? Activity)?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = lightTop
    }
}

@Composable
internal fun ReminderNavigation(
    destination: ReminderTarget?,
    state: DripState,
    deferred: Boolean,
    exists: suspend (Long) -> Boolean,
    show: (List<Place>) -> Unit,
    consumed: () -> Unit,
) {
    var calendarTap by rememberSaveable { mutableStateOf(0L) }
    LaunchedEffect(destination, deferred, state) {
        if (destination == null || deferred) return@LaunchedEffect
        if (destination.id == 0L) {
            calendarTap++
            show(listOf(Place.Main(Tab.CALENDAR, destination.day, calendarTap)))
        } else if (state.find(destination.id) != null) {
            show(listOf(Place.Main(Tab.HOME), Place.Detail(destination.id)))
        } else if (exists(destination.id)) {
            // Room has committed the row. Wait for the UI flow to catch up.
            return@LaunchedEffect
        }
        consumed()
    }
}
