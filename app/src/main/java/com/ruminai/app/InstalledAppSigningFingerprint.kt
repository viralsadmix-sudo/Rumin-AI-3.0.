package com.ruminai.app

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.security.MessageDigest

/** Reads the certificate that actually signed the installed package, not a hard-coded release value. */
internal object InstalledAppSigningFingerprint {
    fun sha1(context: Context): String = try {
        val manager = context.packageManager
        val packageInfo = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        } else {
            @Suppress("DEPRECATION")
            manager.getPackageInfo(context.packageName, PackageManager.GET_SIGNATURES)
        }
        val signatures = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            packageInfo.signingInfo?.apkContentsSigners
        } else {
            @Suppress("DEPRECATION")
            packageInfo.signatures
        }
        signatures.orEmpty().map { signature -> sha1Certificate(signature.toByteArray()) }
            .distinct().joinToString(", ")
    } catch (_: Exception) {
        ""
    }

    internal fun sha1Certificate(certificate: ByteArray): String =
        MessageDigest.getInstance("SHA-1").digest(certificate).joinToString(":") {
            "%02X".format(it.toInt() and 0xff)
        }
}
