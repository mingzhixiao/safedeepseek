package com.safedeepseek.app.runtime

import android.content.Context
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Extracts the pre-built ARM64 Alpine Linux + Node.js + @deepseek-ai/dsh rootfs
 * bundled inside `assets/linux-rootfs.tar.gz` at APK build time.
 */
object LinuxBootstrap {

    private const val BUNDLED_ASSET = "linux-rootfs.tar.gz"

    fun installRootfs(context: Context, onLog: (String) -> Unit): Boolean {
        val rootfs = ProotPaths.rootfsDir(context)
        val tmpDir = ProotPaths.tmpDir(context)
        rootfs.mkdirs()
        tmpDir.mkdirs()

        onLog("Extracting built-in Linux + DeepSeek Harness from APK assets...")
        context.assets.open(BUNDLED_ASSET).use { assetStream ->
            extractTarGzStream(assetStream, rootfs)
        }
        File(rootfs, "root/workspace").mkdirs()
        File(rootfs, "var/lib/dsh-app/empty").mkdirs()
        File(rootfs, "var/lib/dsh-app/shm").mkdirs()
        onLog("Built-in Linux & DeepSeek Harness extracted and ready.")
        return true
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

    private fun extractTarGzStream(rawStream: InputStream, destDir: File) {
        val destCanonical = destDir.canonicalPath
        val deferredHardLinks = mutableListOf<Pair<File, File>>()

        TarArchiveInputStream(
            GzipCompressorInputStream(BufferedInputStream(rawStream, 65536))
        ).use { tar ->
            var entry: TarArchiveEntry? = tar.nextEntry
            while (entry != null) {
                val cleanName = entry.name.removePrefix("./")
                if (cleanName.isEmpty() || cleanName == ".") {
                    entry = tar.nextEntry
                    continue
                }
                val outFile = File(destDir, cleanName)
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
                    entry.isLink -> {
                        val targetName = entry.linkName.removePrefix("./")
                        val targetFile = File(destDir, targetName)
                        deferredHardLinks.add(outFile to targetFile)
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

        // Resolve hardlinks (copy fallback if link fails on Android FUSE)
        for ((linkFile, targetFile) in deferredHardLinks) {
            if (!targetFile.exists()) continue
            linkFile.parentFile?.mkdirs()
            runCatching {
                Files.deleteIfExists(linkFile.toPath())
                Files.createLink(linkFile.toPath(), targetFile.toPath())
            }.onFailure {
                targetFile.copyTo(linkFile, overwrite = true)
                if (targetFile.canExecute()) {
                    linkFile.setExecutable(true, false)
                }
            }
        }
    }
}
