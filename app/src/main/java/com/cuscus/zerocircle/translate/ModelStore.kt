package com.cuscus.zerocircle.translate

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.zip.ZipFile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal sealed interface Import {
    data object Idle : Import

    /** @param progress part of the files already copied, then the check begins. */
    data class Working(val progress: Float) : Import
    data object Done : Import
    data class Failed(val problem: ImportProblem, val detail: String = "") : Import
}

internal enum class ImportProblem { MISSING_FILES, NO_SPACE, UNKNOWN_PACK, BROKEN }

/**
 * The translation models on this phone, in the private files of the app. A model takes
 * its place only after it has really translated something in the isolated process, so a
 * failed or stopped import leaves everything as it was.
 */
internal class ModelStore private constructor(private val context: Context) {
    private val root = File(context.noBackupFilesDir, "translate")
    private val scope = MainScope()

    var models by mutableStateOf(emptyList<InstalledModel>())
        private set
    var importing by mutableStateOf<Import>(Import.Idle)
        private set

    init {
        scope.launch { refresh() }
    }

    fun folder(model: InstalledModel): File = File(root, model.id)

    /** Imports the four files of one model. */
    fun import(repo: String, uris: List<Uri>) {
        if (OpusMt.isRepo(repo)) start { temporary -> add(repo, uris, temporary) }
    }

    /** Imports a file with all the models of a language, if this app knows it. */
    fun importPack(uri: Uri) = start { temporary -> addPack(uri, temporary) }

    /** Continues even if the page is closed, because copying big files takes time. */
    private fun start(action: suspend (File) -> Import) {
        if (importing is Import.Working) return
        importing = Import.Working(0f)
        scope.launch {
            val temporary = File(root, TEMPORARY)
            importing = try {
                withContext(Dispatchers.IO) {
                    temporary.deleteRecursively()
                    if (!temporary.mkdirs()) throw IOException("No folder")
                }
                action(temporary)
            } catch (error: CancellationException) {
                throw error
            } catch (error: Exception) {
                Import.Failed(ImportProblem.BROKEN, error.javaClass.simpleName)
            } finally {
                withContext(Dispatchers.IO) { temporary.deleteRecursively() }
            }
            refresh()
        }
    }

    /** The result was seen. */
    fun dismiss() {
        if (importing !is Import.Working) importing = Import.Idle
    }

    fun remove(model: InstalledModel) {
        scope.launch {
            withContext(Dispatchers.IO) { folder(model).deleteRecursively() }
            refresh()
        }
    }

    private suspend fun add(repo: String, uris: List<Uri>, temporary: File): Import {
        val picked = withContext(Dispatchers.IO) {
            uris.mapNotNull { uri -> info(uri) }.associateBy { it.kind }
        }
        val missing = OpusMt.Kind.entries - picked.keys
        if (missing.isNotEmpty()) {
            return Import.Failed(ImportProblem.MISSING_FILES, missing.joinToString { it.fileName })
        }
        val total = picked.values.sumOf { it.size }
        if (total > root.usableSpace - SPARE_BYTES) return Import.Failed(ImportProblem.NO_SPACE)
        var copied = 0L
        for ((kind, file) in picked) {
            withContext(Dispatchers.IO) {
                copy(file.uri, File(temporary, kind.fileName), MAX_BYTES - copied) { count ->
                    copied += count
                    showProgress(copied, total)
                }
            }
        }
        importing = Import.Working(1f)
        return check(repo, temporary, copied) ?: Import.Done
    }

    private suspend fun addPack(uri: Uri, temporary: File): Import {
        val size = withContext(Dispatchers.IO) { sizeOf(uri) }
        // The archive and its content are on the phone together for a moment.
        if (size * 2 > root.usableSpace - SPARE_BYTES) return Import.Failed(ImportProblem.NO_SPACE)
        val archive = File(temporary, "pack.zip")
        val digest = MessageDigest.getInstance("SHA-256")
        withContext(Dispatchers.IO) {
            var copied = 0L
            copy(uri, archive, MAX_BYTES, digest) { count ->
                copied += count
                showProgress(copied, size)
            }
        }
        val hash = digest.digest().joinToString("") { "%02x".format(Locale.ROOT, it) }
        // Nothing reads the archive before this: only the packs of the project go on.
        val isKnown = withContext(Dispatchers.IO) {
            readLanguagePacks(context.assets).any { it.sha256 == hash }
        }
        if (!isKnown) return Import.Failed(ImportProblem.UNKNOWN_PACK)
        importing = Import.Working(1f)
        val folders = withContext(Dispatchers.IO) { unpack(archive, temporary) }
        if (folders.isEmpty()) return Import.Failed(ImportProblem.BROKEN, "EMPTY")
        for (folder in folders) {
            val repo = folder.name.replaceFirst('_', '/')
            val bytes = withContext(Dispatchers.IO) { folder.listFiles().orEmpty().sumOf { it.length() } }
            check(repo, folder, bytes)?.let { return it }
        }
        return Import.Done
    }

    /** Takes only the files that the app uses, whatever else the archive contains. */
    private fun unpack(archive: File, target: File): List<File> = ZipFile(archive).use { zip ->
        val repos = zip.entries().asSequence()
            .map { it.name.substringBefore('/') }
            .distinct()
            .filter { OpusMt.isRepo(it.replaceFirst('_', '/')) }
            .toList()
        repos.map { name ->
            val folder = File(target, name)
            if (!folder.mkdirs()) throw IOException("No folder")
            for (kind in OpusMt.Kind.entries) {
                val entry = zip.getEntry("$name/${kind.fileName}") ?: throw IOException("Missing")
                zip.getInputStream(entry).use { input ->
                    File(folder, kind.fileName).outputStream().use { input.copyTo(it) }
                }
            }
            folder
        }
    }

    private suspend fun showProgress(copied: Long, total: Long) {
        // The size comes from another app, so it can be wrong or unknown.
        val progress = if (total > 0) copied.toFloat() / total else 0f
        withContext(Dispatchers.Main) { importing = Import.Working(progress.coerceIn(0f, 1f)) }
    }

    /** Moves the model to its place when it works, or returns what is wrong. */
    private suspend fun check(repo: String, temporary: File, bytes: Long): Import? {
        val (from, to) = Languages.pairOf(repo) ?: return Import.Failed(ImportProblem.BROKEN)
        val client = TranslateClient(context)
        val result = try {
            client.translate(repo, temporary, listOf(SAMPLE), to)
        } finally {
            client.close()
        }
        val written = when (result) {
            is Translated.Failed -> return Import.Failed(ImportProblem.BROKEN, result.code)
            is Translated.Done -> result.targets
        }
        if (written.isEmpty() && Languages.isGroup(to)) {
            return Import.Failed(ImportProblem.BROKEN, "LANGUAGES")
        }
        val model = InstalledModel(
            id = repo.replace('/', '_'),
            repo = repo,
            sources = if (Languages.isGroup(from)) emptySet() else setOf(Languages.normalize(from)),
            targets = written.ifEmpty { setOf(Languages.normalize(to)) },
            bytes = bytes
        )
        withContext(Dispatchers.IO) {
            File(temporary, META).writeText(write(model))
            folder(model).deleteRecursively()
            if (!temporary.renameTo(folder(model))) throw IOException("Not moved")
        }
        return null
    }

    private suspend fun refresh() {
        models = withContext(Dispatchers.IO) {
            root.listFiles().orEmpty()
                .filter { it.name != TEMPORARY }
                .mapNotNull { folder -> runCatching { read(folder) }.getOrNull() }
                .sortedBy { it.repo }
        }
    }

    private class Picked(val kind: OpusMt.Kind, val uri: Uri, val size: Long)

    private fun info(uri: Uri): Picked? {
        val columns = arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        return context.contentResolver.query(uri, columns, null, null, null)?.use { cursor ->
            if (!cursor.moveToFirst()) return null
            val kind = OpusMt.Kind.of(cursor.getString(0).orEmpty()) ?: return null
            Picked(kind, uri, if (cursor.isNull(1)) 0L else cursor.getLong(1))
        }
    }

    private fun sizeOf(uri: Uri): Long =
        context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length }
            ?.coerceAtLeast(0L) ?: 0L

    private suspend fun copy(
        uri: Uri,
        target: File,
        limit: Long,
        digest: MessageDigest? = null,
        onCopied: suspend (Long) -> Unit
    ) {
        val input = context.contentResolver.openInputStream(uri) ?: throw IOException("Not opened")
        input.use {
            target.outputStream().use { output ->
                val buffer = ByteArray(BUFFER_BYTES)
                var done = 0L
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    done += count
                    if (done > limit) throw IOException("Too big")
                    output.write(buffer, 0, count)
                    digest?.update(buffer, 0, count)
                    onCopied(count.toLong())
                }
            }
        }
    }

    private fun write(model: InstalledModel): String = JSONObject()
        .put("repo", model.repo)
        .put("sources", JSONArray(model.sources))
        .put("targets", JSONArray(model.targets))
        .put("bytes", model.bytes)
        .toString()

    private fun read(folder: File): InstalledModel {
        val meta = JSONObject(File(folder, META).readText())
        fun languages(name: String): Set<String> {
            val values = meta.getJSONArray(name)
            return (0 until values.length()).map { values.getString(it) }.toSet()
        }
        return InstalledModel(
            id = folder.name,
            repo = meta.getString("repo"),
            sources = languages("sources"),
            targets = languages("targets"),
            bytes = meta.getLong("bytes")
        )
    }

    companion object {
        private const val META = "model.json"
        private const val TEMPORARY = "importing"
        private const val SAMPLE = "Hello"
        private const val BUFFER_BYTES = 1024 * 1024
        private const val MAX_BYTES = 2L * 1024 * 1024 * 1024
        private const val SPARE_BYTES = 200L * 1024 * 1024

        private var instance: ModelStore? = null

        /** Shared by the app and the overlay. Call it from the main thread. */
        fun get(context: Context): ModelStore =
            instance ?: ModelStore(context.applicationContext).also { instance = it }
    }
}
