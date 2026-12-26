package app.pinimage.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.pinimage.R
import app.pinimage.data.Group

private enum class Asking { New, Rename, Delete }

@Composable
internal fun GroupRow(groups: List<Group>, current: Group?, side: Dp, actions: HomeActions) {
    var asking by remember { mutableStateOf<Asking?>(null) }
    Row(Modifier.fillMaxWidth().padding(start = side - 8.dp, end = side - 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f, fill = false).horizontalScroll(rememberScrollState())) {
            Choice(stringResource(R.string.group_all), current == null) { actions.showGroup(null) }
            groups.forEach { Choice(it.name, it.id == current?.id) { actions.showGroup(it.id) } }
        }
        IconAction(R.drawable.ic_plus, stringResource(R.string.new_group), { asking = Asking.New })
        if (current != null) {
            IconAction(R.drawable.ic_rename, stringResource(R.string.rename_group), { asking = Asking.Rename })
            IconAction(R.drawable.ic_trash, stringResource(R.string.delete_group), { asking = Asking.Delete })
        }
    }
    val done = { asking = null }
    when (asking) {
        Asking.New -> NameDialog(stringResource(R.string.new_group), "", { actions.showGroup(actions.createGroup(it)); done() }, done)
        Asking.Rename -> current?.let { group ->
            NameDialog(stringResource(R.string.rename_group), group.name, { actions.renameGroup(group.id, it); done() }, done)
        }
        Asking.Delete -> current?.let { group ->
            ConfirmDialog(
                title = stringResource(R.string.delete_group_title, group.name),
                confirm = stringResource(R.string.delete),
                danger = true,
                onConfirm = { actions.deleteGroup(group.id); done() },
                onDismiss = done,
            ) { Text(stringResource(R.string.delete_group_message), style = MaterialTheme.typography.bodyMedium) }
        }
        null -> Unit
    }
}

@Composable
private fun Choice(name: String, chosen: Boolean, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .height(44.dp)
            .clip(MaterialTheme.shapes.small)
            .selectable(chosen, role = Role.Tab, onClick = onClick)
            .padding(horizontal = 8.dp)
            .width(IntrinsicSize.Max),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterVertically),
    ) {
        Text(
            name,
            style = MaterialTheme.typography.bodyLarge,
            fontWeight = if (chosen) FontWeight.SemiBold else FontWeight.Normal,
            color = if (chosen) MaterialTheme.colorScheme.onBackground else MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 160.dp),
        )
        Box(Modifier.fillMaxWidth().height(2.dp).background(if (chosen) MaterialTheme.colorScheme.primary else Color.Transparent))
    }
}

@Composable
internal fun NameDialog(title: String, start: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(start) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    ConfirmDialog(
        title = title,
        confirm = stringResource(R.string.done),
        confirmEnabled = name.isNotBlank(),
        onConfirm = { onDone(name.trim()) },
        onDismiss = onDismiss,
    ) { OutlinedTextField(name, { name = it }, singleLine = true, shape = MaterialTheme.shapes.small, modifier = Modifier.fillMaxWidth().focusRequester(focus)) }
}

/** One group, or a new one, or none when the ticked group is tapped again. */
@Composable
internal fun MoveDialog(groups: List<Group>, current: String?, onMove: (target: String?, newName: String?) -> Unit, onDismiss: () -> Unit) {
    var target by remember { mutableStateOf(current) }
    var name by remember { mutableStateOf("") }
    ConfirmDialog(
        title = stringResource(R.string.move_to_group),
        confirm = stringResource(R.string.done),
        confirmEnabled = name.isNotBlank() || target != current,
        onConfirm = { onMove(target, name.trim().takeIf { it.isNotEmpty() }) },
        onDismiss = onDismiss,
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (groups.isNotEmpty()) {
                Column(Modifier.heightIn(max = 240.dp).verticalScroll(rememberScrollState())) {
                    groups.forEach { group ->
                        val chosen = group.id == target && name.isBlank()
                        Row(
                            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(MaterialTheme.shapes.small)
                                .selectable(chosen, role = Role.RadioButton) { target = if (chosen) null else group.id; name = "" },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(group.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            if (chosen) Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
            OutlinedTextField(
                name, { name = it },
                label = { Text(stringResource(R.string.new_group)) },
                singleLine = true,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
