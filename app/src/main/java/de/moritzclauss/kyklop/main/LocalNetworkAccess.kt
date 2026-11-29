// Access to the local network. Starting with Android 17 (API 37), the runtime permission ACCESS_LOCAL_NETWORK
// is required for discovery and for every connection to the robot. In iOS, the system asks on first access
// (NSLocalNetworkUsageDescription).
// Android only, no iOS counterpart.

package de.moritzclauss.kyklop.main

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat

/** Checks the local network permission where the system requires one. */
object LocalNetworkAccess {
    /** Android 17; a literal until the constant is generally available in Build.VERSION_CODES. */
    private const val FIRST_API_LEVEL = 37

    /** The permission to request; `null` if the system does not require one. */
    val permission: String?
        get() = if (Build.VERSION.SDK_INT >= FIRST_API_LEVEL) "android.permission.ACCESS_LOCAL_NETWORK" else null

    /** Whether the app may access the local network; always `true` before Android 17. */
    fun isGranted(context: Context): Boolean {
        val permission = permission ?: return true
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    }
}
