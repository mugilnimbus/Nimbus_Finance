package com.venusta.server

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class InferenceAdminTest {
    private fun service(dir: java.nio.file.Path) =
        InferenceAdminService(dir, dir, OpenAiResponsesUpstream("http://127.0.0.1:9"), InferenceSessionRegistry(60_000, 3))

    @Test
    fun theModelUnloadsAfterFiveIdleMinutesByDefault() {
        val dir = Files.createTempDirectory("inference-admin")
        service(dir)
        assertTrue("sleep-idle-seconds = 300" in Files.readString(dir.resolve("models.ini")))
    }

    @Test
    fun settingsSavedBeforeIdleUnloadExistedGetTheDefault() {
        val dir = Files.createTempDirectory("inference-admin")
        service(dir)
        val file = dir.resolve("runtime-settings.json")
        Files.writeString(file, Files.readString(file).replace(Regex(""","?\s*"idleUnloadSeconds"\s*:\s*\d+"""), ""))
        assertEquals(300, service(dir).settings().idleUnloadSeconds)
    }

    @Test
    fun idleUnloadRefusesTooShortTimes() {
        val dir = Files.createTempDirectory("inference-admin")
        val admin = service(dir)
        assertFailsWith<IllegalArgumentException> { admin.update(admin.settings().copy(idleUnloadSeconds = 10)) }
        assertTrue("sleep-idle-seconds = 300" in Files.readString(dir.resolve("models.ini")))
    }
}
