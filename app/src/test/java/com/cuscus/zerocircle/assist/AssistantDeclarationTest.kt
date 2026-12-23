package com.cuscus.zerocircle.assist

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Android 17 gives nothing to an assistant that does not declare what it uses, and
 * reports no error: the overlay opens but it cannot read or save the screen.
 */
class AssistantDeclarationTest {
    private val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }

    @Test
    fun declaresTheScreenContentItUses() {
        val service = File(main, "res/xml/voice_interaction.xml").readText()
        for (name in listOf(
            "usesAssistData", "usesAssistScreenshots", "usesAssistStructureScreenContent"
        )) {
            assertTrue(name, service.contains("android:$name=\"true\""))
        }
        val manifest = File(main, "AndroidManifest.xml").readText()
        assertTrue(manifest.contains("android.permission.READ_ASSIST_STRUCTURE_SCREEN_CONTENT"))
    }
}
