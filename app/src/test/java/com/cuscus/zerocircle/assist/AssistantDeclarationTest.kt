package com.cuscus.zerocircle.assist

import java.io.File
import org.junit.Assert.assertEquals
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

    @Test
    fun asksForNothingElse() {
        val manifest = File(main, "AndroidManifest.xml").readText()
        val permissions = Regex("<uses-permission\\s+android:name=\"([^\"]+)\"\\s*(tools:node=\"remove\")?")
            .findAll(manifest)
            .associate { it.groupValues[1].substringAfterLast('.') to it.groupValues[2].isNotEmpty() }
        assertEquals(
            mapOf(
                "INTERNET" to true,
                "ACCESS_NETWORK_STATE" to true,
                "READ_ASSIST_STRUCTURE_SCREEN_CONTENT" to false,
                "VIBRATE" to false
            ),
            permissions
        )
    }

    @Test
    fun onlyTheAppChosenByTheUserReceivesAnImage() {
        val manifest = File(main, "AndroidManifest.xml").readText()
        // Those marked for removal are not in the app: they are kept out of it.
        val providers = manifest.split("<provider").drop(1).map { it.substringBefore("/>") }
        val images = providers.single { "tools:node=\"remove\"" !in it }
        assertTrue(images.contains(".data.ClipImages"))
        assertTrue(images.contains("android:exported=\"false\""))
        assertTrue(images.contains("android:grantUriPermissions=\"true\""))
    }

    @Test
    fun noLibraryCanStartItsTelemetry() {
        val manifest = File(main, "AndroidManifest.xml").readText()
        val provider = manifest.substringAfter("ai.onnxruntime.TelemetryInitializer").substringBefore("/>")
        assertTrue(provider.contains("tools:node=\"remove\""))
        val sources = File(main, "java").walk().filter { it.extension == "kt" }.map { it.readText() }
        for (source in sources) {
            assertEquals(
                source.split("OrtEnvironment.getEnvironment()").size,
                source.split("setTelemetry(false)").size
            )
        }
    }
}
