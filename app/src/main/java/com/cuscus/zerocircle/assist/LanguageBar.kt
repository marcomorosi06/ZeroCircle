package com.cuscus.zerocircle.assist

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.haptics.ScrollEdgeHaptics
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.translate.Direction
import java.util.Locale

private enum class Side { FROM, TO }

/**
 * The two languages in use. Touching one opens the list of the others in the same panel,
 * because the window of an assistant is not a safe place for menus.
 */
@Composable
internal fun LanguageBar(
    languages: LanguageChoice,
    modifier: Modifier = Modifier,
    onChoose: (Direction) -> Unit
) {
    val direction = languages.direction
    val haptics = rememberHaptics()
    var open by remember(direction) { mutableStateOf<Side?>(null) }
    // The list keeps its content while it closes.
    var last by remember { mutableStateOf(Side.TO) }
    fun toggle(side: Side) {
        haptics.click()
        last = side
        open = if (open == side) null else side
    }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AnimatedVisibility(visible = open != null) {
            LanguageList(
                choices = if (last == Side.FROM) languages.sources else languages.targets,
                current = if (last == Side.FROM) direction.from else direction.to,
                onChoose = { language ->
                    haptics.pick()
                    open = null
                    onChoose(
                        if (last == Side.TO && language != null) direction.copy(to = language)
                        else direction.copy(from = language)
                    )
                }
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            LanguageButton(
                name = languageName(direction.from),
                description = stringResource(R.string.overlay_from, languageName(direction.from)),
                isOpen = open == Side.FROM,
                modifier = Modifier.weight(1f)
            ) { toggle(Side.FROM) }
            Icon(
                painter = painterResource(R.drawable.ic_forward),
                contentDescription = null,
                modifier = Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LanguageButton(
                name = languageName(direction.to),
                description = stringResource(R.string.overlay_to, languageName(direction.to)),
                isOpen = open == Side.TO,
                modifier = Modifier.weight(1f)
            ) { toggle(Side.TO) }
        }
    }
}

@Composable
private fun LanguageButton(
    name: String,
    description: String,
    isOpen: Boolean,
    modifier: Modifier,
    onClick: () -> Unit
) {
    ToggleButton(
        checked = isOpen,
        onCheckedChange = { onClick() },
        modifier = modifier.semantics { contentDescription = description }
    ) {
        Text(
            text = name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false)
        )
        Icon(
            painter = painterResource(R.drawable.ic_expand),
            contentDescription = null,
            modifier = Modifier.padding(start = 4.dp).size(20.dp).rotate(if (isOpen) 0f else 180f)
        )
    }
}

@Composable
private fun LanguageList(choices: List<String?>, current: String?, onChoose: (String?) -> Unit) {
    val list = rememberLazyListState()
    ScrollEdgeHaptics(list)
    LazyColumn(
        state = list,
        modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp),
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
    ) {
        itemsIndexed(choices) { index, language ->
            val isCurrent = language == current
            SegmentedListItem(
                selected = isCurrent,
                onClick = { onChoose(language) },
                shapes = ListItemDefaults.segmentedShapes(index, choices.size),
                trailingContent = if (!isCurrent) null else {
                    { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                }
            ) {
                Text(languageName(language))
            }
        }
    }
}

@Composable
internal fun languageName(code: String?): String {
    if (code == null) return stringResource(R.string.overlay_other_language)
    return Locale.forLanguageTag(code).displayLanguage.replaceFirstChar { it.titlecase() }
}
