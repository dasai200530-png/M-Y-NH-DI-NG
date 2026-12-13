package com.tetherlut.app.drive

import android.content.Context
import android.content.pm.PackageManager
import java.security.MessageDigest

/** Dấu vân tay SHA-1 của chứng chỉ ký app, để đăng ký OAuth client Android trong Google Cloud. */
object SigningInfo {
    /** `AA:BB:…` (in hoa) của SHA-1 trên [certBytes]. */
    fun sha1Hex(certBytes: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(certBytes).joinToString(":") { "%02X".format(it) }

    /** SHA-1 chứng chỉ ký hiện tại của app; null nếu không đọc được. */
    fun currentSha1(context: Context): String? = try {
        val info = context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        val signing = info.signingInfo
        val sig = (if (signing?.hasMultipleSigners() == true) signing.apkContentsSigners else signing?.signingCertificateHistory)
            ?.firstOrNull()
        sig?.let { sha1Hex(it.toByteArray()) }
    } catch (e: Exception) {
        null
    }
}
