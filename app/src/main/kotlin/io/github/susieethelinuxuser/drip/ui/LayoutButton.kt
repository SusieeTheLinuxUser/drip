package io.github.susieethelinuxuser.drip.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import io.github.susieethelinuxuser.drip.R
import io.github.susieethelinuxuser.drip.core.FileLayout

@Composable
internal fun LayoutButton(layout: FileLayout) =
    PreviewButton(R.string.copy_layout, R.string.layout_info, R.string.layout_warning, layout.words, layout::preview)

@Composable
internal fun PreviewButton(
    title: Int, info: Int, warning: Int, choices: List<String>, render: (Set<Int>) -> String, includeAll: Boolean = false,
) {
    var open by rememberSaveable(choices) { mutableStateOf(false) }
    QuietButton(stringResource(title), { open = true }, Modifier.padding(top = ButtonGap).fillMaxWidth())
    if (!open) return
    val context = LocalContext.current
    var selected by rememberSaveable(choices) { mutableStateOf(if (includeAll) choices.indices.toSet() else emptySet<Int>()) }
    val preview = render(selected)
    AlertDialog(
        onDismissRequest = { open = false },
        title = { Text(stringResource(title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(stringResource(info))
                if (choices.isNotEmpty()) Text(stringResource(warning), Modifier.padding(top = 12.dp))
                choices.forEachIndexed { index, word ->
                    val checked = index in selected
                    Row(
                        Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox) {
                            selected = if (it) selected + index else selected - index
                        }.padding(vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked, onCheckedChange = null)
                        Text(word, Modifier.padding(start = 12.dp))
                    }
                }
                Text(preview, Modifier.padding(top = 12.dp))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(ClipData.newPlainText("Drip", preview))
                if (android.os.Build.VERSION.SDK_INT < 33) Toast.makeText(context, R.string.preview_copied, Toast.LENGTH_SHORT).show()
                open = false
            }) { Text(stringResource(R.string.copy_preview)) }
        },
        dismissButton = { TextButton(onClick = { open = false }) { Text(stringResource(R.string.back)) } },
    )
}
