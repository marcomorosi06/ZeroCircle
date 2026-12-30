package com.cuscus.zerocircle.ocr

import com.cuscus.zerocircle.assist.Box
import com.cuscus.zerocircle.assist.Word

/** Where reading can fail. The name is shown to the user, to make reports useful. */
enum class OcrStage {
    /** Android did not start the isolated process. */
    START,

    /** The screenshot could not be shared with it. */
    SHARE,

    /** The library or the models did not load. */
    LOAD,

    /** The models did not accept the image. */
    READ,

    /** The process ended before answering. */
    CRASH,

    /** No answer in time. */
    TIMEOUT
}

sealed interface OcrResult {
    /**
     * @param shapes where the words of each line seem to be, even when they were not read.
     * @param details numbers about the image and the reading, never its content.
     */
    data class Done(
        val words: List<Word>,
        val shapes: List<List<Box>>,
        val details: String = ""
    ) : OcrResult

    /**
     * @param detail type of the error. It never contains text from the screen.
     * @param trace where the error happened in the code, for the test page.
     */
    data class Failed(
        val stage: OcrStage,
        val detail: String = "",
        val trace: String = ""
    ) : OcrResult {
        val code: String get() = if (detail.isEmpty()) stage.name else "${stage.name} $detail"
    }
}
