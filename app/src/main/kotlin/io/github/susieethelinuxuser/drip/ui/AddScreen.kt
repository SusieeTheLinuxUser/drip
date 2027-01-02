package io.github.susieethelinuxuser.drip.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.BlockMap
import io.github.susieethelinuxuser.drip.core.ParseResult
import io.github.susieethelinuxuser.drip.ui.theme.DripType
import io.github.susieethelinuxuser.drip.ui.theme.LocalDripColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The first screen anyone sees: the map as it will look, still without names or prices. */
@Composable
fun EmptyScreen(padding: PaddingValues, onImport: () -> Unit, onBackup: () -> Unit, onAdd: () -> Unit) {
    val colors = LocalDripColors.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = Side).padding(top = 14.dp)) {
        BoxWithConstraints(Modifier.fillMaxWidth().clearAndSetSemantics {}) {
            val width = maxWidth.coerceAtMost(560.dp)
            val height = (width * 0.8f).coerceAtMost(380.dp)
            val blocks = remember(width) { BlockMap.layout(listOf(12900, 9999, 4900, 2599, 2399, 1999, 1799), width.value, height.value, 5f, width.value * 0.20f, height.value * 0.18f) }
            Box(Modifier.size(width, height)) {
                for (b in blocks) Box(
                    Modifier.offset(b.left.dp, b.top.dp).size(b.width.dp, b.height.dp)
                        .background(if (b.index < HINTS.size) HINTS[b.index].shownGround() else colors.card, RoundedCornerShape(if (b.height < 90) 14.dp else 18.dp)),
                )
            }
        }
        Text(stringResource(R.string.empty_title), Modifier.padding(top = 26.dp).semantics { heading() }, style = DripType.title, color = colors.ink)
        Text(stringResource(R.string.empty_text), Modifier.padding(top = 10.dp), style = DripType.row.copy(fontWeight = DripType.body.fontWeight), color = colors.muted)
        MainButton(stringResource(R.string.import_button), onImport, Modifier.padding(top = 22.dp).fillMaxWidth())
        QuietButton(stringResource(R.string.add_by_hand), onAdd, Modifier.padding(top = ButtonGap).fillMaxWidth())
        TextAction(stringResource(R.string.backup_restore), onBackup, Modifier.padding(top = ButtonGap))
        Text(stringResource(R.string.offline_note), Modifier.padding(vertical = 16.dp), style = DripType.small, color = colors.muted)
    }
}

/** Only the three biggest blocks have colour, so the picture reads as "waiting for yours". */
private val HINTS by lazy { listOf(Look.of(null, "gym"), Look.of("chatgpt", ""), Look.of("netflix", "")) }

@Composable
fun AddScreen(padding: PaddingValues, lockSetting: @Composable () -> Unit, onImport: () -> Unit, onPayments: (() -> Unit)?, onAdd: () -> Unit, onBackup: () -> Unit, onAbout: () -> Unit, onReport: () -> Unit) {
    val colors = LocalDripColors.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = Side).padding(top = 14.dp)) {
        TopLine(stringResource(R.string.tab_add), "")
        Text(stringResource(R.string.add_title), Modifier.padding(top = 18.dp).semantics { heading() }, style = DripType.title, color = colors.ink)
        Text(stringResource(R.string.add_text), Modifier.padding(top = 10.dp), style = DripType.row.copy(fontWeight = DripType.body.fontWeight), color = colors.muted)
        MainButton(stringResource(R.string.import_button), onImport, Modifier.padding(top = 22.dp).fillMaxWidth())
        QuietButton(stringResource(R.string.add_by_hand), onAdd, Modifier.padding(top = ButtonGap).fillMaxWidth())
        if (onPayments != null) QuietButton(stringResource(R.string.find_payment), onPayments, Modifier.padding(top = ButtonGap).fillMaxWidth())
        Text(stringResource(R.string.how_title), Modifier.padding(top = 34.dp, bottom = 8.dp), style = DripType.top, color = colors.ink)
        Text(stringResource(R.string.how_text), style = DripType.body, color = colors.muted)
        Text(stringResource(R.string.offline_note), Modifier.padding(top = 16.dp), style = DripType.body, color = colors.muted)
        Spacer(Modifier.height(20.dp))
        lockSetting()
        TextAction(stringResource(R.string.backup), onBackup, Modifier.padding(top = 10.dp))
        TextAction(stringResource(R.string.report_problem), onReport)
        TextAction(stringResource(R.string.licences), onAbout)
    }
}

@Composable
fun ImportScreen(state: ImportState, padding: PaddingValues, onClose: () -> Unit, onReview: () -> Unit, onRetry: () -> Unit, onPayments: (Boolean) -> Unit) {
    val colors = LocalDripColors.current
    val formats = LocalFormats.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = Side, vertical = 14.dp), Arrangement.Center) {
        when (state) {
            ImportState.Working -> Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                CircularProgressIndicator(color = colors.ink, trackColor = colors.line)
                Text(stringResource(R.string.reading), Modifier.padding(top = 18.dp), style = DripType.row, color = colors.muted)
            }
            is ImportState.Done -> {
                val r = state.result
                val title = when {
                    r.added > 0 -> pluralStringResource(R.plurals.found, r.added, formats.number(r.added))
                    r.questions > 0 -> pluralStringResource(R.plurals.to_check, r.questions, formats.number(r.questions))
                    r.matched > 0 -> stringResource(R.string.matched)
                    else -> stringResource(R.string.found_none)
                }
                Text(title, Modifier.semantics { heading() }, style = DripType.title, color = colors.ink)
                Column(Modifier.padding(top = 20.dp)) {
                    Fact(stringResource(R.string.read_count), formats.number(r.newTransactions + r.alreadyKnown))
                    Text("${formats.date(r.first)} – ${formats.date(r.last)}", style = DripType.small, color = colors.muted)
                    Fact(stringResource(R.string.new_transactions), formats.number(r.newTransactions))
                    if (r.alreadyKnown > 0) Fact(stringResource(R.string.already_there), formats.number(r.alreadyKnown))
                    if (r.possibleOverlap) Text(stringResource(R.string.overlap), style = DripType.small, color = colors.danger)
                    Text(stringResource(R.string.all_history), Modifier.padding(top = 12.dp), style = DripType.small, color = colors.muted)
                    Fact(stringResource(R.string.added_count), formats.number(r.added))
                    Fact(stringResource(R.string.matched), formats.number(r.matched))
                    Fact(stringResource(R.string.questions), formats.number(r.questions))
                    if (r.unreadableRows.isNotEmpty()) {
                        Fact(stringResource(R.string.unreadable), formats.number(r.unreadableRows.size))
                        val shown = r.unreadableRows.take(8).joinToString(", ") { formats.number(it) } + if (r.unreadableRows.size > 8) "…" else ""
                        Text(stringResource(R.string.unreadable_lines, shown), style = DripType.small, color = colors.danger)
                    }
                }
                if (r.stoppedIds.isNotEmpty()) TextAction(stringResource(R.string.view_stopped, r.stoppedCount), { onPayments(true) })
                QuietButton(stringResource(R.string.find_payment), { onPayments(false) }, Modifier.padding(top = ButtonGap).fillMaxWidth())
                PreviewButton(R.string.copy_detection, R.string.detection_info, R.string.brand_warning, r.report.brands, r.report::preview, true)
                if (r.questions > 0) {
                    MainButton(stringResource(R.string.check_now), onReview, Modifier.padding(top = ButtonGap).fillMaxWidth())
                    QuietButton(stringResource(R.string.later), onClose, Modifier.padding(top = ButtonGap).fillMaxWidth())
                } else MainButton(stringResource(R.string.done), onClose, Modifier.padding(top = ButtonGap).fillMaxWidth())
            }
            is ImportState.Failed -> {
                Text(stringResource(R.string.failed_title), Modifier.semantics { heading() }, style = DripType.title, color = colors.ink)
                val why = when {
                    state.tooBig -> R.string.failed_big
                    else -> when (state.reason) {
                        null -> R.string.failed_open
                        ParseResult.Reason.EMPTY_FILE -> R.string.failed_empty
                        ParseResult.Reason.PDF -> R.string.failed_pdf
                        ParseResult.Reason.ARCHIVE -> R.string.failed_zip
                        ParseResult.Reason.MULTIPLE_TABLES -> R.string.failed_multiple
                        ParseResult.Reason.NOT_TEXT -> R.string.failed_not_text
                        ParseResult.Reason.NO_TABLE -> R.string.failed_no_table
                        ParseResult.Reason.MISSING_COLUMNS -> R.string.failed_columns
                        ParseResult.Reason.NO_CURRENCY -> R.string.failed_currency
                        ParseResult.Reason.NO_TRANSACTIONS -> R.string.failed_none
                    }
                }
                Text(stringResource(why), Modifier.padding(top = 10.dp), style = DripType.row.copy(fontWeight = DripType.body.fontWeight), color = colors.muted)
                Text(stringResource(R.string.failed_safe), Modifier.padding(top = 10.dp), style = DripType.body, color = colors.muted)
                MainButton(stringResource(R.string.other_file), onRetry, Modifier.padding(top = 22.dp).fillMaxWidth())
                state.layout?.let { LayoutButton(it) }
                QuietButton(stringResource(R.string.back), onClose, Modifier.padding(top = ButtonGap).fillMaxWidth())
            }
        }
    }
}

@Composable
fun LicencesScreen(padding: PaddingValues, onBack: () -> Unit) {
    val colors = LocalDripColors.current
    val context = LocalContext.current
    var text by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        text = withContext(Dispatchers.IO) {
            listOf("Onest-OFL.txt", "simple-icons.md").joinToString("\n\n\n") { f -> context.assets.open(f).bufferedReader().use { it.readText() } }
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(padding).padding(horizontal = Side)) {
        TextAction(stringResource(R.string.back), onBack)
        Text(stringResource(R.string.licences), Modifier.padding(vertical = 12.dp).semantics { heading() }, style = DripType.title, color = colors.ink)
        Text(text, style = DripType.tiny, color = colors.muted)
        Spacer(Modifier.height(16.dp))
    }
}
