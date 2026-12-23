package com.cuscus.zerocircle.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.ocr.OcrSelfTest
import com.cuscus.zerocircle.ocr.SelfTestResult

/** Runs the text recognition test and shows a report that can be copied. */
@Composable
internal fun OcrTestScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var result by remember { mutableStateOf<SelfTestResult?>(null) }
    LaunchedEffect(Unit) {
        val done = OcrSelfTest.run(context)
        result = done
        if (done.isWorking) haptics.success() else haptics.failure()
    }
    Page(title = stringResource(R.string.ocr_test_title), onBack = onBack) { padding ->
        PageColumn(padding) {
            val current = result
            Text(
                text = stringResource(
                    when {
                        current == null -> R.string.ocr_test_running
                        current.isWorking -> R.string.ocr_test_ok
                        else -> R.string.ocr_test_failed
                    }
                ),
                style = MaterialTheme.typography.titleMediumEmphasized,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
            )
            if (current != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceBright
                ) {
                    Text(
                        text = current.report,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(20.dp)
                    )
                }
                PrimaryButton(
                    text = stringResource(R.string.ocr_test_copy),
                    onClick = {
                        context.getSystemService(ClipboardManager::class.java)
                            .setPrimaryClip(ClipData.newPlainText("OCR", current.report))
                    }
                )
            }
        }
    }
}
