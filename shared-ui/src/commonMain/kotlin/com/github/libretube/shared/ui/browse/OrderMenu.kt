package com.github.libretube.shared.ui.browse

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.github.libretube.shared.ui.resources.Res
import com.github.libretube.shared.ui.resources.ic_sort
import com.github.libretube.shared.ui.resources.tooltip_sort
import org.jetbrains.compose.resources.DrawableResource
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.painterResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun IconAndText(icon: DrawableResource, text: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(18.dp))
        Text(text)
    }
}

/** Shows how a list is sorted, and lets the user change that. */
@Composable
internal fun <T> OrderMenu(
    all: List<T>,
    selected: T,
    title: (T) -> StringResource,
    onSelect: (T) -> Unit,
) {
    var isOpen by remember { mutableStateOf(false) }
    val sort = stringResource(Res.string.tooltip_sort)
    Box {
        TextButton({ isOpen = true }, Modifier.semantics { onClick(sort, null) }) {
            IconAndText(Res.drawable.ic_sort, stringResource(title(selected)))
        }
        DropdownMenu(isOpen, { isOpen = false }) {
            all.forEach { order ->
                DropdownMenuItem(
                    { Text(stringResource(title(order))) },
                    {
                        isOpen = false
                        onSelect(order)
                    },
                    leadingIcon = { RadioButton(order == selected, onClick = null) },
                )
            }
        }
    }
}
