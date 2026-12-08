package app.quickscan

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration

/**
 * Remembers which look the person chose and keeps the launcher icon in step with it.
 * Kept in its own preferences file so "Reset camera settings" never touches it.
 */
object LookStore {
    private fun prefs(c: Context) = c.getSharedPreferences("look", Context.MODE_PRIVATE)

    /** The launcher entry (an activity) that carries each look's icon. MainActivity keeps the original icon. */
    private val launchers = mapOf(
        Look.CLASSIC_LIGHT to "app.quickscan.MainActivity",
        Look.NIGHT to "app.quickscan.NightLauncher",
        Look.CLASSIC_DARK to "app.quickscan.ClassicDarkLauncher",
    )

    private fun existingInstall(c: Context): Boolean = runCatching {
        val pi = c.packageManager.getPackageInfo(c.packageName, 0)
        pi.lastUpdateTime - pi.firstInstallTime > 60_000L
    }.getOrDefault(false)

    private fun systemDark(c: Context): Boolean =
        (c.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /**
     * The saved look. On the first run after this feature arrives, people who already had the app keep Classic
     * (light or dark as their phone was set) and new installs get Night. Either way the picker is shown once.
     */
    fun load(c: Context): Look {
        val p = prefs(c)
        Look.fromId(p.getString("look", null))?.let { return it }
        val look = if (existingInstall(c)) (if (systemDark(c)) Look.CLASSIC_DARK else Look.CLASSIC_LIGHT) else Look.NIGHT
        p.edit().putString("look", look.id).apply()
        return look
    }

    fun chosen(c: Context): Boolean = prefs(c).getBoolean("chosen", false)

    fun save(c: Context, look: Look) {
        prefs(c).edit().putString("look", look.id).putBoolean("chosen", true).apply()
    }

    /**
     * Makes the launcher icon match the saved look. Android has no direct way to change an app icon, so each icon
     * is its own launcher entry and exactly one is enabled. Called when the app goes to the background, because
     * changing the entry in front of the person can close the app on some phones. The home screen may take a few
     * seconds to notice, and a shortcut pinned to the old icon may need pinning again.
     */
    fun syncIcon(c: Context) {
        runCatching {
            val p = prefs(c)
            val want = Look.fromId(p.getString("look", null)) ?: return
            val applied = Look.fromId(p.getString("icon", null)) ?: Look.CLASSIC_LIGHT   // what the manifest starts with
            if (want == applied) return
            val pm = c.packageManager
            fun set(look: Look, on: Boolean) = pm.setComponentEnabledSetting(
                ComponentName(c.packageName, launchers.getValue(look)),
                if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                PackageManager.DONT_KILL_APP,
            )
            set(want, true)                                   // enable the new entry before removing the old one
            Look.entries.filter { it != want }.forEach { set(it, false) }
            p.edit().putString("icon", want.id).apply()
        }
    }
}
