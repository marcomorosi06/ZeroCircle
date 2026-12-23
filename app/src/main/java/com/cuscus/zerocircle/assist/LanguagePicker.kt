package com.cuscus.zerocircle.assist

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.translate.Direction
import java.util.Locale

private enum class Side { FROM, TO }

/**
 * The two languages in use. Touching one shows the others in the same panel, because the
 * window of an assistant is not a safe place for menus.
 */
@Composable
internal fun LanguagePicker(state: TranslationState, onChoose: (Direction) -> Unit) {
    val direction = state.direction ?: return
    val haptics = rememberHaptics()
    var open by remember(direction) { mutableStateOf<Side?>(null) }
    fun toggle(side: Side) {
        haptics.click()
        open = if (open == side) null else side
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (state.isWorking) {
            LinearWavyProgressIndicator(
                progress = { state.progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp)
            )
        }
        Row(
            modifier = Modifier.padding(horizontal = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            FilterChip(
                selected = open == Side.FROM,
                onClick = { toggle(Side.FROM) },
                label = {
                    Text(stringResource(R.string.overlay_from, languageName(direction.from)))
                }
            )
            FilterChip(
                selected = open == Side.TO,
                onClick = { toggle(Side.TO) },
                label = { Text(stringResource(R.string.overlay_to, languageName(direction.to))) }
            )
        }
        val choices = when (open) {
            Side.FROM -> state.sources.filter { it != direction.from }
            Side.TO -> state.targets.filter { it != direction.to }
            null -> emptyList()
        }
        if (choices.isNotEmpty()) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(choices) { language ->
                    FilterChip(
                        selected = false,
                        onClick = {
                            haptics.pick()
                            onChoose(
                                if (open == Side.TO && language != null) direction.copy(to = language)
                                else direction.copy(from = language)
                            )
                        },
                        label = { Text(languageName(language)) }
                    )
                }
            }
        }
    }
}

@Composable
private fun languageName(code: String?): String {
    if (code == null) return stringResource(R.string.overlay_other_language)
    return Locale.forLanguageTag(code).displayLanguage.replaceFirstChar { it.titlecase() }
}
