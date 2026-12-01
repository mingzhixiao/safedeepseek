package com.safedeepseek.app.gateway

import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.nio.file.Files

class EnvHarnessManagerTest {

    @Test
    fun `writes env harness, protects gitignore, and wipes cleanly`() {
        val dir = Files.createTempDirectory("safedeepseek_env_test").toFile()
        try {
            val envFile = EnvHarnessManager.writeEnvHarness(dir, "482910")
            assertTrue(envFile.exists())
            val text = envFile.readText()
            assertTrue(text.contains("HARNESS_LOCAL_GATEWAY=127.0.0.1"))
            assertTrue(text.contains("HARNESS_SSH_PORT=2222"))
            assertTrue(text.contains("HARNESS_DB_PORT=33060"))
            assertTrue(text.contains("HARNESS_REDIS_PORT=63790"))
            assertTrue(text.contains("DYNAMIC_2FA_TOKEN=482910"))

            val gitignore = File(dir, ".gitignore")
            assertTrue(gitignore.exists())
            assertEquals(1, gitignore.readLines().count { it.trim() == ".env.harness" })

            // Writing again should not duplicate .gitignore entry
            EnvHarnessManager.writeEnvHarness(dir, "999111")
            assertEquals(1, gitignore.readLines().count { it.trim() == ".env.harness" })

            // Wipe should delete .env.harness
            EnvHarnessManager.wipeEnvHarness(dir)
            assertFalse(envFile.exists())
        } finally {
            dir.deleteRecursively()
        }
    }
}
