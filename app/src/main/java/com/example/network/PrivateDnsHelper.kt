package com.example.network

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.os.Build
import android.provider.Settings
import com.example.model.PrivateDnsInfo
import com.example.model.PrivateDnsState

object PrivateDnsHelper {

    const val ADGUARD_DNS_HOST = "dns.adguard-dns.com"

    fun inspectPrivateDns(context: Context): PrivateDnsInfo {
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java)
                ?: return PrivateDnsInfo(PrivateDnsState.UNKNOWN)
            val activeNetwork = cm.activeNetwork ?: return PrivateDnsInfo(PrivateDnsState.UNKNOWN)
            val linkProps = cm.getLinkProperties(activeNetwork)
                ?: return PrivateDnsInfo(PrivateDnsState.UNKNOWN)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                if (!linkProps.isPrivateDnsActive) {
                    return PrivateDnsInfo(PrivateDnsState.INACTIVE, null)
                }
                val server = linkProps.privateDnsServerName?.trim()?.lowercase()
                val state = when {
                    server.isNullOrBlank() -> PrivateDnsState.ACTIVE_OTHER
                    server == ADGUARD_DNS_HOST || server.endsWith("adguard-dns.com") -> {
                        PrivateDnsState.ACTIVE_ADGUARD
                    }
                    else -> PrivateDnsState.ACTIVE_OTHER
                }
                PrivateDnsInfo(state = state, hostname = server)
            } else {
                PrivateDnsInfo(PrivateDnsState.UNKNOWN, null)
            }
        } catch (_: SecurityException) {
            PrivateDnsInfo(PrivateDnsState.UNKNOWN)
        } catch (_: Exception) {
            PrivateDnsInfo(PrivateDnsState.UNKNOWN)
        }
    }

    fun openPrivateDnsSettings(context: Context) {
        val candidates = listOf(
            Intent("android.settings.PRIVATE_DNS_SETTINGS"),
            Intent(Settings.ACTION_WIRELESS_SETTINGS),
            Intent(Settings.ACTION_SETTINGS),
        )
        for (intent in candidates) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            try {
                context.startActivity(intent)
                return
            } catch (_: Exception) {
                // Fall back to next settings screen
            }
        }
    }
}
