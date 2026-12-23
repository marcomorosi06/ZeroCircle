package com.cuscus.zerocircle.assist

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.os.Build
import android.os.Bundle
import android.service.voice.VoiceInteractionSession
import android.view.View
import android.widget.Toast
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.cuscus.zerocircle.R
import com.cuscus.zerocircle.data.AppPrefs
import com.cuscus.zerocircle.data.ScreenAccess
import com.cuscus.zerocircle.data.ScreenshotStore
import com.cuscus.zerocircle.haptics.Haptics
import com.cuscus.zerocircle.ocr.OcrClient
import com.cuscus.zerocircle.ocr.OcrResult
import com.cuscus.zerocircle.ui.theme.ZeroCircleTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Screen content and selection, held in memory only while the overlay is visible. */
internal class CapturedScreen {
    /** Changes each time the overlay is opened, to reset the drawing. */
    var id by mutableStateOf(0)
    var image by mutableStateOf<ImageBitmap?>(null)

    /** The same picture as [image], used to save a part of it. */
    var bitmap: Bitmap? = null
    var texts by mutableStateOf<List<TextBlock>>(emptyList())

    /** True when the system or the current app did not provide an image. */
    var imageBlocked by mutableStateOf(false)

    /** The stroke drawn by the user, in overlay coordinates. */
    val stroke = mutableStateListOf<Offset>()

    /** The selected area in screen pixels, or null when nothing is selected. */
    var region by mutableStateOf<Box?>(null)

    /** Changes with each new selection, but not while the same one is adjusted. */
    var selectionId by mutableIntStateOf(0)
        private set

    /** Words read from the image, or null when it was not possible. */
    var readWords by mutableStateOf<List<Word>?>(null)

    /** Why the image could not be read, or null. */
    var readError by mutableStateOf<String?>(null)

    /** Numbers that explain an empty result, to copy when the user reports a problem. */
    var readDetails by mutableStateOf("")

    /** True until the reading ends. Taps made before then wait in [pendingTap]. */
    var isReading by mutableStateOf(false)
    var pendingTap by mutableStateOf<Offset?>(null)

    /** Text that can be selected: read from the image or, without it, given by the app. */
    val words: List<Word> by derivedStateOf {
        readWords?.takeIf { it.isNotEmpty() } ?: wordsFromBlocks(texts)
    }

    /** The selected text. It never exists together with [region]. */
    var selection by mutableStateOf<TextSelection?>(null)

    /** True when the image was read, but nothing was found in it or given by the app. */
    val isWithoutText: Boolean get() = readWords != null && words.isEmpty()

    val hasSelection: Boolean
        get() = region != null || selection != null || pendingTap != null

    fun select(box: Box) {
        region = box
        selection = null
        selectionId++
    }

    fun select(text: TextSelection) {
        clearSelection()
        selection = text
        selectionId++
    }

    fun clearSelection() {
        region = null
        selection = null
        pendingTap = null
        stroke.clear()
    }

    fun clear() {
        clearSelection()
        image = null
        bitmap = null
        texts = emptyList()
        readWords = null
        readError = null
        readDetails = ""
        isReading = false
        imageBlocked = false
    }
}

/**
 * The overlay shown over the current app. The system hands over a screenshot and
 * the on-screen text, so no accessibility or screen recording access is needed.
 */
internal class ZeroSession(context: Context) :
    VoiceInteractionSession(context), SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val screen = CapturedScreen()
    private val prefs = AppPrefs.get(context)
    private val ocr = OcrClient(context)
    private val readJobs = mutableListOf<Job>()
    private var saveJob: Job? = null
    private var haptics: Haptics? = null

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onCreateContentView(): View {
        // Compose looks these owners up from the root of the window.
        window?.window?.decorView?.let { root ->
            root.setViewTreeLifecycleOwner(this)
            root.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(context).apply {
            haptics = Haptics(this)
            setViewTreeLifecycleOwner(this@ZeroSession)
            setViewTreeSavedStateRegistryOwner(this@ZeroSession)
            setContent {
                ZeroCircleTheme(
                    dynamicColor = prefs.dynamicColor,
                    calmMotion = prefs.calmMotion
                ) {
                    OverlayScreen(
                        screen = screen,
                        isCalm = prefs.calmMotion,
                        onCopy = ::copyAndClose,
                        onCopyDetails = ::copyDetails,
                        onShare = ::shareAndClose,
                        onSave = ::saveAndClose,
                        onClose = ::close
                    )
                }
            }
        }
    }

    override fun onShow(args: Bundle?, showFlags: Int) {
        super.onShow(args, showFlags)
        forgetScreen()
        screen.id++
        // Without this flag Android never calls onHandleScreenshot, not even with null.
        screen.imageBlocked = showFlags and SHOW_WITH_SCREENSHOT == 0
        ocr.open()
        val disabled = userDisabledShowContext
        prefs.updateScreenAccess(
            ScreenAccess(
                image = disabled and SHOW_WITH_SCREENSHOT == 0,
                text = disabled and SHOW_WITH_ASSIST == 0
            )
        )
        lifecycleRegistry.currentState = Lifecycle.State.RESUMED
    }

    override fun onHandleScreenshot(screenshot: Bitmap?) {
        screen.bitmap = screenshot
        screen.image = screenshot?.asImageBitmap()
        screen.imageBlocked = screenshot == null
        if (screenshot == null) return
        screen.isReading = true
        readJobs += lifecycleScope.launch {
            val scale = displayWidth(context) / screenshot.width
            when (val result = ocr.read(screenshot)) {
                is OcrResult.Done -> {
                    screen.readWords = result.words.map { it.copy(box = it.box.scaled(scale)) }
                    screen.readDetails = result.details
                }

                is OcrResult.Failed -> screen.readError = result.code
            }
            screen.isReading = false
        }
    }

    override fun onHandleAssist(state: AssistState) {
        val structure = state.assistStructure ?: return
        readJobs += lifecycleScope.launch {
            val blocks = withContext(Dispatchers.Default) {
                // The other app can send a broken structure: ignore it instead of crashing.
                runCatching { AssistTextReader.read(structure) }.getOrDefault(emptyList())
            }
            screen.texts += blocks
        }
    }

    /**
     * The first back clears the selection, the next one closes the overlay. Closing
     * destroys the session, so no screen content is kept for later.
     */
    override fun onBackPressed() {
        if (screen.hasSelection) {
            haptics?.release()
            screen.clearSelection()
        } else {
            close()
        }
    }

    private fun close() {
        haptics?.release()
        finish()
    }

    override fun onHide() {
        super.onHide()
        forgetScreen()
        lifecycleRegistry.currentState = Lifecycle.State.CREATED
    }

    override fun onDestroy() {
        forgetScreen()
        lifecycleRegistry.currentState = Lifecycle.State.DESTROYED
        super.onDestroy()
    }

    private fun forgetScreen() {
        readJobs.forEach { it.cancel() }
        readJobs.clear()
        ocr.close()
        screen.clear()
    }

    private fun copyAndClose(text: String) {
        val label = context.getString(R.string.app_name)
        context.getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(label, text))
        haptics?.success()
        finish()
    }

    /** Only numbers, so the user can safely send them to report a problem. */
    private fun copyDetails() {
        val text = "Android API ${Build.VERSION.SDK_INT}, ${Build.MODEL}\n" +
            "${screen.readDetails}\nTexts from the app ${screen.texts.size}"
        copyAndClose(text)
    }

    /** The only way screen content is written to the phone, and only when the user asks. */
    private fun saveAndClose(region: Box) {
        val bitmap = screen.bitmap ?: return
        val scale = bitmap.width / displayWidth(context)
        val area = toPixelArea(region, scale, bitmap.width, bitmap.height) ?: return
        if (saveJob?.isActive == true) return
        saveJob = lifecycleScope.launch {
            val isSaved = withContext(Dispatchers.IO) {
                ScreenshotStore.save(context, bitmap, area)
            }
            if (isSaved) haptics?.success() else haptics?.failure()
            val message = if (isSaved) R.string.overlay_saved else R.string.overlay_save_failed
            Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
            if (isSaved) finish()
        }
    }

    /** Nothing is sent by ZeroCircle: Android asks the user which app gets the text. */
    private fun shareAndClose(text: String) {
        haptics?.click()
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
        context.startActivity(
            Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }
}
