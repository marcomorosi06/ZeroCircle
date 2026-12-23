package com.cuscus.zerocircle

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class LicenseTest {
    @Test
    fun appShowsTheSameLicenseAsTheRepository() {
        val root = listOf(File("."), File("..")).first { File(it, "LICENSE").isFile }
        val shown = File(root, "app/src/main/assets/zerocircle_license.txt").readText()
        assertTrue(shown.contains(File(root, "LICENSE").readText().trim()))
    }
}
