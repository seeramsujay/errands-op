package io.github.seeramsujay.errands.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import io.github.seeramsujay.errands.core.Categories
import io.github.seeramsujay.errands.model.TodoItem
import io.github.seeramsujay.errands.ui.components.CategoryBlob
import kotlinx.coroutines.launch

data class ItemDraft(val summary: String, val description: String?, val category: String, val perishable: Boolean)

/**
 * Add / edit sheet. While adding, the category and cold flag follow what you
 * type (same classifier as Home Assistant items) until you pick one yourself.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun ItemEditorSheet(existing: TodoItem?, onDismiss: () -> Unit, onSave: (ItemDraft) -> Unit) {
    val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    var summary by remember { mutableStateOf(existing?.summary.orEmpty()) }
    var description by remember { mutableStateOf(existing?.description.orEmpty()) }
    var category by remember { mutableStateOf(existing?.category ?: Categories.GENERIC) }
    var perishable by remember { mutableStateOf(existing?.isPerishable ?: false) }
    var userPicked by remember { mutableStateOf(existing != null) }
    val focus = remember { FocusRequester() }

    LaunchedEffect(Unit) { if (existing == null) focus.requestFocus() }

    fun close(save: Boolean) {
        if (save && summary.isNotBlank()) onSave(ItemDraft(summary, description, category, perishable))
        scope.launch { sheet.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheet, containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp)
                .navigationBarsPadding()
                .imePadding(),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CategoryBlob(category, size = 48.dp)
                Spacer(Modifier.size(14.dp))
                Text(if (existing == null) "New errand" else "Edit errand", style = MaterialTheme.typography.headlineSmall)
            }
            OutlinedTextField(
                value = summary,
                onValueChange = {
                    summary = it
                    if (!userPicked) {
                        val guess = Categories.classify(it)
                        category = guess.id
                        perishable = guess.perishableByDefault
                    }
                },
                placeholder = { Text("What do you need?") },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { close(true) }),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                placeholder = { Text("Notes (optional)") },
                shape = MaterialTheme.shapes.medium,
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Category", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                if (!userPicked && category != Categories.GENERIC) {
                    Icon(Icons.Rounded.AutoAwesome, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.size(4.dp))
                    Text("Guessed from the name", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Categories.all.forEach { c ->
                    FilterChip(
                        selected = category == c.id,
                        onClick = {
                            category = c.id; userPicked = true
                            if (existing == null) perishable = c.perishableByDefault
                        },
                        label = { Text(c.label) },
                        leadingIcon = { Icon(io.github.seeramsujay.errands.ui.components.categoryLook(c.id).icon, null, Modifier.size(18.dp)) },
                        shape = MaterialTheme.shapes.small,
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Rounded.AcUnit, null, tint = MaterialTheme.colorScheme.tertiary)
                Spacer(Modifier.size(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Keep cold", style = MaterialTheme.typography.titleSmall)
                    Text("Picked up late in the route so it doesn't melt", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = perishable, onCheckedChange = { perishable = it; userPicked = true })
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { close(false) }) { Text("Cancel") }
                Spacer(Modifier.size(8.dp))
                Button(onClick = { close(true) }, enabled = summary.isNotBlank()) {
                    Text(if (existing == null) "Add" else "Save")
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}
