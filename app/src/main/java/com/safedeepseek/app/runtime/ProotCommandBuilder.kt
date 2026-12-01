package com.safedeepseek.app.runtime

import java.io.File

/**
 * Builds PRoot argv and isolated guest environment for running Linux userland & DeepSeek Harness.
 * Mirrors dsh-go's PRoot setup while keeping the host's real production credentials isolated.
 */
object ProotCommandBuilder {

    fun build(
        prootPath: String,
        rootfsPath: String,
        tmpDirPath: String,
        command: List<String>,
        cwd: String = "/root/workspace"
    ): ProcessBuilder {
        val rootfs = File(rootfsPath)
        File(rootfs, "var/lib/dsh-app/empty").mkdirs()
        File(rootfs, "var/lib/dsh-app/shm").mkdirs()
        File(rootfs, "root/workspace").mkdirs()
        File(tmpDirPath).mkdirs()

        val argv = mutableListOf(
            prootPath,
            "--kill-on-exit",
            "--link2symlink",
            "--sysvipc",
            "-L",
            "-0",
            "--rootfs=$rootfsPath",
            "--cwd=$cwd",
            "-b", "/dev",
            "-b", "/proc",
            "-b", "/sys",
            "-b", "$rootfsPath/var/lib/dsh-app/empty:/sys/fs/selinux",
            "-b", "$rootfsPath/var/lib/dsh-app/shm:/dev/shm",
            "-b", "/system",
            "-b", "/apex",
            "/usr/bin/env",
            "-i",
            "HOME=/root",
            "TERM=xterm-256color",
            "LANG=C.UTF-8",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
        )
        argv.addAll(command)

        val pb = ProcessBuilder(argv)
        pb.environment().clear()
        pb.environment()["PROOT_TMP_DIR"] = tmpDirPath
        pb.environment()["PROOT_NO_SECCOMP"] = "1"
        val nativeDir = File(prootPath).parentFile
        if (nativeDir != null) {
            pb.environment()["LD_LIBRARY_PATH"] = nativeDir.absolutePath
            val loader = File(nativeDir, "libproot-loader.so")
            if (loader.isFile) {
                pb.environment()["PROOT_LOADER"] = loader.absolutePath
            }
        }
        pb.redirectErrorStream(true)
        return pb
    }
}
