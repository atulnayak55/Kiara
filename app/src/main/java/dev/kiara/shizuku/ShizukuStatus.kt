package dev.kiara.shizuku

import android.content.pm.PackageManager
import rikka.shizuku.Shizuku

object ShizukuStatus {
    private const val REQUEST_CODE = 10_401

    fun summary(): String {
        return runCatching {
            if (!Shizuku.pingBinder()) {
                return "Shizuku: not running"
            }
            val uid = Shizuku.getUid()
            val mode = when (uid) {
                0 -> "root"
                2000 -> "adb shell"
                else -> "uid $uid"
            }
            val permission = if (hasPermission()) "granted" else "not granted"
            "Shizuku: running as $mode, permission $permission"
        }.getOrElse {
            "Shizuku: unavailable (${it.message ?: it::class.java.simpleName})"
        }
    }

    fun requestPermissionIfNeeded(): Boolean {
        if (!Shizuku.pingBinder()) return false
        if (hasPermission()) return true
        if (!Shizuku.shouldShowRequestPermissionRationale()) {
            Shizuku.requestPermission(REQUEST_CODE)
        }
        return false
    }

    private fun hasPermission(): Boolean {
        return Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }
}
