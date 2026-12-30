package com.cuscus.zerocircle.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.text.format.Formatter
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.haptics.rememberHaptics
import com.cuscus.zerocircle.translate.Import
import com.cuscus.zerocircle.translate.ImportProblem
import com.cuscus.zerocircle.translate.InstalledModel
import com.cuscus.zerocircle.translate.LanguagePack
import com.cuscus.zerocircle.translate.Languages
import com.cuscus.zerocircle.translate.ModelStore
import com.cuscus.zerocircle.translate.OpusMt
import com.cuscus.zerocircle.translate.TranslateClient
import com.cuscus.zerocircle.translate.Translated
import com.cuscus.zerocircle.translate.readLanguagePacks
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Name that the models use for all the languages together. */
private const val MANY = "mul"

/** The translation models: which ones are ready, and how to add others. */
@Composable
internal fun LanguagesScreen(onBack: () -> Unit) {
    val store = ModelStore.get(LocalContext.current)
    var repo by rememberSaveable { mutableStateOf<String?>(null) }
    val close = {
        store.dismiss()
        repo = null
    }
    val haptics = rememberHaptics()
    val state = store.importing
    // Felt here because an import also ends while other pages are open.
    LaunchedEffect(state is Import.Done, state is Import.Failed) {
        if (state is Import.Done) {
            haptics.success()
            store.dismiss()
        }
        if (state is Import.Failed) haptics.failure()
    }
    val current = repo
    if (current == null) {
        LanguageList(store, onOpen = { repo = it }, onBack = onBack)
        return
    }
    BackHandler(onBack = close)
    val installed = store.models.firstOrNull { it.repo == current }
    if (installed == null) {
        AddLanguagePage(store, current, onBack = close)
    } else {
        InstalledLanguagePage(store, installed, onBack = close)
    }
}

@Composable
private fun LanguageList(store: ModelStore, onOpen: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var other by rememberSaveable { mutableStateOf("") }
    val installed = store.models
    val names = installed.map { it.repo }
    val packs by produceState(emptyList<LanguagePack>()) {
        value = withContext(Dispatchers.IO) { readLanguagePacks(context.assets) }
    }
    // Single files are much easier: the separate ones are only for what has no pack.
    val available = if (packs.isEmpty()) OpusMt.SUGGESTED.filter { it !in names } else emptyList()
    Page(title = stringResource(R.string.languages_title), onBack = onBack) { padding ->
        PageColumn(padding) {
            Text(stringResource(R.string.languages_text), style = MaterialTheme.typography.bodyLarge)
            if (installed.isNotEmpty()) {
                Section(stringResource(R.string.languages_ready)) {
                    installed.forEachIndexed { index, model ->
                        LanguageRow(
                            index = index,
                            count = installed.size,
                            name = pairName(model.repo),
                            detail = Formatter.formatShortFileSize(context, model.bytes),
                            onClick = { onOpen(model.repo) }
                        )
                    }
                }
            }
            if (packs.isNotEmpty()) PackSection(store, packs)
            if (available.isNotEmpty()) {
                Section(stringResource(R.string.languages_add)) {
                    available.forEachIndexed { index, repo ->
                        LanguageRow(index, available.size, pairName(repo)) { onOpen(repo) }
                    }
                }
            }
            Section(stringResource(R.string.languages_other)) {
                OutlinedTextField(
                    value = other,
                    onValueChange = { other = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(stringResource(R.string.languages_other_hint)) },
                    singleLine = true
                )
                val name = other.trim()
                if (OpusMt.isRepo(name)) LanguageRow(0, 1, pairName(name)) { onOpen(name) }
            }
        }
    }
}

/** In the order of the names that the user reads. The pack of many languages is last. */
private val packOrder = compareBy<LanguagePack>(
    { it.language == MANY },
    { Locale.forLanguageTag(it.language).displayLanguage }
)

private fun InstalledModel.isFrom(pack: LanguagePack): Boolean {
    val pair = Languages.pairOf(repo) ?: return false
    return pack.language in pair.toList().map { Languages.normalize(it) }
}

/** One tap opens the download. When it ends, its notification opens this app again. */
@Composable
private fun PackSection(store: ModelStore, packs: List<LanguagePack>) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) store.importPack(uri)
    }
    Section(stringResource(R.string.languages_add)) {
        packs.sortedWith(packOrder).forEachIndexed { index, pack ->
            val size = Formatter.formatShortFileSize(context, pack.bytes)
            val detail = when {
                store.models.any { it.isFrom(pack) } -> stringResource(R.string.languages_pack_ready)
                pack.language in opened -> stringResource(R.string.languages_pack_opened)
                pack.language == MANY -> stringResource(R.string.languages_pack_many, size)
                else -> stringResource(R.string.languages_pack_download, size)
            }
            LanguageRow(index, packs.size, languageName(pack.language), detail) {
                if (openLink(context, pack.url)) opened = opened + pack.language
                else haptics.failure()
            }
        }
    }
    ImportArea(store, R.string.languages_pack_import) { picker.launch(arrayOf("*/*")) }
}

/** The progress of an import, or the button that starts it. */
@Composable
private fun ImportArea(store: ModelStore, button: Int, onImport: () -> Unit) {
    when (val state = store.importing) {
        is Import.Working -> {
            Status(
                if (state.progress < 1f) R.string.languages_copying else R.string.languages_checking
            )
            LinearWavyProgressIndicator(
                progress = { state.progress },
                modifier = Modifier.fillMaxWidth()
            )
        }

        else -> {
            if (state is Import.Failed) Text(problemText(state))
            PrimaryButton(text = stringResource(button), onClick = onImport)
        }
    }
}

@Composable
private fun LanguageRow(
    index: Int,
    count: Int,
    name: String,
    detail: String? = null,
    onClick: () -> Unit
) {
    val haptics = rememberHaptics()
    SegmentedListItem(
        onClick = {
            haptics.click()
            onClick()
        },
        shapes = ListItemDefaults.segmentedShapes(index, count),
        colors = sectionColors(),
        supportingContent = detail?.let { { Text(it) } }
    ) {
        Text(name)
    }
}

/** Two steps: the browser downloads the files, then the user picks them all together. */
@Composable
private fun AddLanguagePage(store: ModelStore, repo: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    var opened by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) store.import(repo, uris)
    }
    Page(title = pairName(repo), onBack = onBack) { padding ->
        PageColumn(padding) {
            Section(stringResource(R.string.languages_download)) {
                val kinds = OpusMt.Kind.entries
                kinds.forEachIndexed { index, kind ->
                    val detail = when {
                        kind.name in opened -> R.string.languages_opened
                        kind == OpusMt.Kind.VOCAB -> R.string.languages_json_hint
                        else -> null
                    }
                    LanguageRow(index, kinds.size, kind.fileName, detail?.let { stringResource(it) }) {
                        if (openLink(context, OpusMt.link(repo, kind))) {
                            opened = opened + kind.name
                        } else {
                            haptics.failure()
                        }
                    }
                }
            }
            // Browsers and file managers do not agree on the type of these files.
            ImportArea(store, R.string.languages_import) { picker.launch(arrayOf("*/*")) }
        }
    }
}

/** Lets the user try the model, or remove it. */
@Composable
private fun InstalledLanguagePage(store: ModelStore, model: InstalledModel, onBack: () -> Unit) {
    val context = LocalContext.current
    val haptics = rememberHaptics()
    val scope = rememberCoroutineScope()
    val client = remember { TranslateClient(context) }
    var text by rememberSaveable { mutableStateOf("") }
    var isWorking by remember { mutableStateOf(false) }
    var isRemoving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<Translated?>(null) }
    DisposableEffect(Unit) { onDispose { client.close() } }
    LaunchedEffect(Unit) {
        store.dismiss()
    }
    Page(title = pairName(model.repo), onBack = onBack) { padding ->
        PageColumn(padding) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.languages_try_hint)) }
            )
            when (val current = result) {
                is Translated.Done -> Text(
                    text = current.texts.joinToString("\n"),
                    style = MaterialTheme.typography.titleLargeEmphasized,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )

                is Translated.Failed ->
                    Text(stringResource(R.string.languages_try_failed, current.code))

                null -> Unit
            }
            if (isWorking) Status(R.string.languages_translating)
            PrimaryButton(
                text = stringResource(R.string.languages_try),
                onClick = {
                    if (text.isNotBlank() && !isWorking) {
                        isWorking = true
                        scope.launch {
                            val target = if (Locale.getDefault().language in model.targets) {
                                Locale.getDefault().language
                            } else {
                                model.targets.first()
                            }
                            val done = client.translate(
                                model.id, store.folder(model), text.lines(), target
                            )
                            result = done
                            isWorking = false
                            if (done is Translated.Done) haptics.success() else haptics.failure()
                        }
                    }
                }
            )
            TextButton(
                onClick = {
                    haptics.click()
                    isRemoving = true
                },
                shapes = ButtonDefaults.shapes()
            ) {
                Text(stringResource(R.string.languages_remove))
            }
        }
    }
    if (isRemoving) {
        AlertDialog(
            onDismissRequest = {
                haptics.release()
                isRemoving = false
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        haptics.release()
                        client.close()
                        store.remove(model)
                        onBack()
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.languages_remove))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        haptics.click()
                        isRemoving = false
                    },
                    shapes = ButtonDefaults.shapes()
                ) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
            title = { Text(stringResource(R.string.languages_remove_title)) },
            text = { Text(stringResource(R.string.languages_remove_text)) }
        )
    }
}

@Composable
private fun Status(text: Int) {
    Text(
        text = stringResource(text),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun problemText(state: Import.Failed): String = when (state.problem) {
    ImportProblem.MISSING_FILES -> stringResource(R.string.languages_missing, state.detail)
    ImportProblem.UNKNOWN_PACK -> stringResource(R.string.languages_unknown_pack)
    ImportProblem.NO_SPACE -> stringResource(R.string.languages_no_space)
    ImportProblem.BROKEN -> stringResource(R.string.languages_broken, state.detail)
}

/** For example "English to Italian", in the language of the phone. */
@Composable
private fun pairName(repo: String): String {
    val (from, to) = Languages.pairOf(repo) ?: return repo
    return stringResource(R.string.languages_pair, languageName(from), languageName(to))
}

@Composable
private fun languageName(code: String): String = when {
    code == MANY -> stringResource(R.string.languages_many)
    Languages.isGroup(code) -> code
    else -> Locale.forLanguageTag(Languages.normalize(code)).displayLanguage
        .replaceFirstChar { it.titlecase() }
}

private fun openLink(context: Context, link: String): Boolean = try {
    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(link)))
    true
} catch (_: ActivityNotFoundException) {
    false
}
