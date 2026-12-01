package com.safedeepseek.app.runtime

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class ProotCommandBuilderTest {

    @Test
    fun `builds isolated proot command without leaking host env`() {
        val rootfs = Files.createTempDirectory("safedeepseek_rootfs").toFile()
        val tmp = Files.createTempDirectory("safedeepseek_tmp").toFile()
        try {
            val pb = ProotCommandBuilder.build(
                prootPath = "/data/app/lib/arm64/libproot.so",
                rootfsPath = rootfs.absolutePath,
                tmpDirPath = tmp.absolutePath,
                command = listOf("/bin/sh", "-lc", "echo ok")
            )
            val cmd = pb.command()
            assertEquals("/data/app/lib/arm64/libproot.so", cmd.first())
            assertTrue(cmd.contains("--kill-on-exit"))
            assertTrue(cmd.contains("--rootfs=${rootfs.absolutePath}"))
            assertTrue(cmd.contains("/usr/bin/env"))
            assertTrue(cmd.contains("-i"))
            assertEquals(
                setOf("PROOT_TMP_DIR", "PROOT_NO_SECCOMP", "LD_LIBRARY_PATH"),
                pb.environment().keys
            )
            assertEquals("/data/app/lib/arm64", pb.environment()["LD_LIBRARY_PATH"])
        } finally {
            rootfs.deleteRecursively()
            tmp.deleteRecursively()
        }
    }
}
