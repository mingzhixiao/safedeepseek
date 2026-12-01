package com.safedeepseek.app.runtime

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Bootstraps a minimal ARM64 Alpine Linux rootfs + Node.js + DeepSeek Harness inside app filesDir.
 */
object LinuxBootstrap {

    private const val ALPINE_ROOTFS_URL =
        "https://dl-cdn.alpinelinux.org/alpine/v3.20/releases/aarch64/alpine-minirootfs-3.20.3-aarch64.tar.gz"

    fun installRootfs(context: Context, onLog: (String) -> Unit): Boolean {
        val rootfs = ProotPaths.rootfsDir(context)
        val tmpDir = ProotPaths.tmpDir(context)
        rootfs.mkdirs()
        tmpDir.mkdirs()

        val archive = File(tmpDir, "alpine-minirootfs.tar.gz")
        onLog("Downloading Alpine Linux ARM64 rootfs...")
        downloadFile(ALPINE_ROOTFS_URL, archive)

        onLog("Extracting rootfs to ${rootfs.absolutePath}...")
        extractTarGz(archive, rootfs)
        archive.delete()

        configureGuest(rootfs)
        onLog("Rootfs installed. Ready to bootstrap DeepSeek Harness.")
        return true
    }

    private fun configureGuest(rootfs: File) {
        val etc = File(rootfs, "etc")
        etc.mkdirs()
        File(etc, "resolv.conf").writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n")

        val workspace = File(rootfs, "root/workspace")
        workspace.mkdirs()

        // Helper script to install Node.js, CLI tools (ssh/mysql/redis), and DeepSeek Harness
        val setupScript = File(rootfs, "root/setup-dsh.sh")
        setupScript.writeText(
            """
            #!/bin/sh
            set -e
            apk update
            apk add --no-cache nodejs npm git openssh-client mysql-client redis bash curl
            npm install -g @deepseek-ai/harness || true
            echo "DeepSeek Harness setup complete."
            """.trimIndent() + "\n"
        )
        setupScript.setExecutable(true)
    }

    fun runInProot(
        context: Context,
        shellCommand: String,
        onLine: (String) -> Unit
    ): Int {
        val proot = ProotPaths.prootBinary(context)
            ?: throw IllegalStateException("libproot.so not found in nativeLibraryDir")
        val rootfs = ProotPaths.rootfsDir(context)
        val tmp = ProotPaths.tmpDir(context)

        val pb = ProotCommandBuilder.build(
            prootPath = proot.absolutePath,
            rootfsPath = rootfs.absolutePath,
            tmpDirPath = tmp.absolutePath,
            command = listOf("/bin/sh", "-lc", shellCommand)
        )
        val process = pb.start()
        process.inputStream.bufferedReader().useLines { lines ->
            lines.forEach { onLine(it) }
        }
        return process.waitFor()
    }

    private fun downloadFile(urlStr: String, dest: File) {
        val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15000
            readTimeout = 30000
            instanceFollowRedirects = true
        }
        conn.inputStream.use { input ->
            FileOutputStream(dest).use { output ->
                input.copyTo(output)
            }
        }
        conn.disconnect()
    }

    private fun extractTarGz(tarGz: File, destDir: File) {
        val destCanonical = destDir.canonicalPath
        TarArchiveInputStream(
            GzipCompressorInputStream(BufferedInputStream(tarGz.inputStream()))
        ).use { tar ->
            var entry: TarArchiveEntry? = tar.nextEntry
            while (entry != null) {
                val outFile = File(destDir, entry.name)
                if (!outFile.canonicalPath.startsWith(destCanonical)) {
                    throw SecurityException("Blocked zip-slip entry: ${entry.name}")
                }
                when {
                    entry.isDirectory -> outFile.mkdirs()
                    entry.isSymbolicLink -> {
                        outFile.parentFile?.mkdirs()
                        runCatching {
                            Files.deleteIfExists(outFile.toPath())
                            Files.createSymbolicLink(outFile.toPath(), Paths.get(entry.linkName))
                        }
                    }
                    else -> {
                        outFile.parentFile?.mkdirs()
                        FileOutputStream(outFile).use { tar.copyTo(it) }
                        if ((entry.mode and 0b001_000_000) != 0) {
                            outFile.setExecutable(true, false)
                        }
                    }
                }
                entry = tar.nextEntry
            }
        }
    }
}
