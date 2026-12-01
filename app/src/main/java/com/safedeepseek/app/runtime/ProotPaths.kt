package com.safedeepseek.app.runtime

import android.content.Context
import java.io.File

object ProotPaths {
    const val HARNESS_PORT = 3080
    const val HARNESS_URL = "http://127.0.0.1:$HARNESS_PORT"

    fun baseDir(context: Context): File = File(context.filesDir, "linux")
    fun rootfsDir(context: Context): File = File(baseDir(context), "rootfs")
    fun tmpDir(context: Context): File = File(baseDir(context), "tmp")
    fun workspaceDir(context: Context): File = File(rootfsDir(context), "root/workspace")

    fun prootBinary(context: Context): File? {
        val nativeLib = File(context.applicationInfo.nativeLibraryDir, "libproot.so")
        if (nativeLib.isFile && nativeLib.canExecute()) return nativeLib
        val localBin = File(baseDir(context), "bin/proot")
        if (localBin.isFile && localBin.canExecute()) return localBin
        return null
    }

    fun isRootfsInstalled(context: Context): Boolean {
        val rootfs = rootfsDir(context)
        return File(rootfs, "bin/sh").exists() || File(rootfs, "usr/bin/env").exists()
    }
}
