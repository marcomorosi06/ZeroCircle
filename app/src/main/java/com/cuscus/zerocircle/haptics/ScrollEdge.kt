package com.cuscus.zerocircle.haptics

import androidx.compose.foundation.gestures.ScrollableState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.snapshotFlow

private enum class Edge { NONE, START, END }

/** A soft touch when a list that is moving arrives at its start or at its end. */
@Composable
internal fun ScrollEdgeHaptics(state: ScrollableState) {
    val haptics = rememberHaptics()
    LaunchedEffect(state, haptics) {
        var last: Edge? = null
        snapshotFlow {
            when {
                !state.canScrollBackward -> Edge.START
                !state.canScrollForward -> Edge.END
                else -> Edge.NONE
            }
        }.collect { edge ->
            // A page that opens at its start, or changes its size, is not an arrival.
            if (last == Edge.NONE && edge != Edge.NONE && state.isScrollInProgress) haptics.edge()
            last = edge
        }
    }
}
