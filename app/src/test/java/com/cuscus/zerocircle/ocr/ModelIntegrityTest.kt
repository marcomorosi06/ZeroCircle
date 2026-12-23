package com.cuscus.zerocircle.ocr

import java.io.File
import java.security.MessageDigest
import org.junit.Assert.assertEquals
import org.junit.Test

/** The hashes are those published with the models, see the README next to them. */
class ModelIntegrityTest {
    private val folder = File("src/main/assets/ocr")

    private fun hash(name: String): String =
        MessageDigest.getInstance("SHA-256").digest(File(folder, name).readBytes())
            .joinToString("") { "%02x".format(it) }

    @Test
    fun modelsAreTheVerifiedOnes() {
        assertEquals(
            "f42c0fbd294d95eac1a550e131b277dac97462c8025fa4b6c3cec1b7894bd3d5",
            hash("detector.onnx")
        )
        assertEquals(
            "b20bd37c168a570f583afbc8cd7925603890efbcdc000a59e22c269d160b5f5a",
            hash("recognizer.onnx")
        )
    }

    /** If these change on purpose, run tools/make_model_helpers.py and update the hashes. */
    @Test
    fun helpersAreTheOnesInTheTool() {
        assertEquals(
            "2d37f86282decad6bc68357aab0c9acad181e39abca4b7ff7cfe102bf26fd545",
            hash("prepare.onnx")
        )
        assertEquals(
            "13b37ffcd8fdd1b6aeb644c743669c5be9addf3e67ac7f81fe20b33f4e4b6bf1",
            hash("shrink.onnx")
        )
        assertEquals(
            "c232ef483498d8043f68a48804933f3e2d671e3d2240727c7ffba8cfaa99c9d2",
            hash("best.onnx")
        )
        assertEquals(
            "5b7a9c0280fed9659177598f4a07fd67fea1849387d3ae23fa3be1f8d94842b5",
            hash("../translate/choose.onnx")
        )
    }

    @Test
    fun charactersMatchTheModel() {
        // The model has 504 classes: these, the blank and the space.
        assertEquals(502, File(folder, "characters.txt").readLines().size)
    }
}
