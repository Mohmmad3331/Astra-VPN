package com.astra.vpn.vpn

import android.content.Context

/** Per-app VPN ("split tunneling") settings shared by both engines. */
object SplitTunnel {
    private const val PREFS = "astra_prefs"
    private const val KEY_ENABLED = "split_enabled"
    private const val KEY_APPS = "split_apps"

    fun isEnabled(c: Context) = c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(KEY_ENABLED, false)

    fun setEnabled(c: Context, v: Boolean) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putBoolean(KEY_ENABLED, v).apply()
    }

    fun apps(c: Context): Set<String> =
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getStringSet(KEY_APPS, emptySet())?.toSet().orEmpty()

    fun setApps(c: Context, v: Set<String>) {
        c.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putStringSet(KEY_APPS, v).apply()
    }

    /** Packages that should go through the tunnel, or empty when split tunneling is off/unset. */
    fun activePackages(c: Context): Set<String> =
        if (isEnabled(c)) apps(c) - c.packageName else emptySet()
}
