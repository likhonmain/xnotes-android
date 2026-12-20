package com.xnotes.platform

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import com.xnotes.R
import java.util.concurrent.Executors

/** Launcher icons BrokenNote ships, in the order the icon picker presents them. */
enum class AppIcon(val alias: String, @param:DrawableRes val icon: Int, @param:StringRes val label: Int) {
    COBALT_PEN("com.xnotes.MainActivity", R.mipmap.ic_launcher, R.string.icon_cobalt_pen),
    AMBER_NOTEPAD("com.xnotes.IconAmber", R.mipmap.ic_launcher_amber, R.string.icon_amber_notepad),
    PORCELAIN_PEN("com.xnotes.IconPorcelain", R.mipmap.ic_launcher_porcelain, R.string.icon_porcelain_pen),
    MIDNIGHT_STYLUS("com.xnotes.IconMidnight", R.mipmap.ic_launcher_midnight, R.string.icon_midnight_stylus),
    GLASS_COBALT("com.xnotes.IconGlassCobalt", R.mipmap.ic_launcher_glass_cobalt, R.string.icon_glass_cobalt),
    GLASS_DARK("com.xnotes.IconGlassDark", R.mipmap.ic_launcher_glass_dark, R.string.icon_glass_dark),
}

/**
 * Manages which BrokenNote launcher icon alias is enabled.
 * Caches the active icon in memory and preloads off the main thread so opening the sidebar,
 * drawer, or Preferences never stalls on synchronous `PackageManager` Binder IPC.
 */
object AppIcons {
    private val worker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "brokennote-icons").apply { isDaemon = true }
    }

    @Volatile
    private var cached: AppIcon? = null

    /** Warm the in-memory icon cache off the UI thread during app startup. */
    fun preload(context: Context) {
        if (cached != null) return
        val app = context.applicationContext
        worker.execute {
            if (cached == null) {
                cached = resolve(app)
            }
        }
    }

    fun current(context: Context): AppIcon {
        cached?.let { return it }
        // Fast non-blocking fallback while background preload finishes on very first frame.
        preload(context)
        return cached ?: AppIcon.COBALT_PEN
    }

    fun apply(context: Context, icon: AppIcon) {
        cached = icon
        val app = context.applicationContext
        worker.execute {
            set(app, icon.alias, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
            AppIcon.entries.map { it.alias }.filter { it != icon.alias && isOn(app, it) }
                .forEach { set(app, it, PackageManager.COMPONENT_ENABLED_STATE_DISABLED) }
        }
    }

    private fun resolve(context: Context): AppIcon =
        AppIcon.entries.firstOrNull { isOn(context, it.alias) } ?: AppIcon.COBALT_PEN

    private fun isOn(context: Context, alias: String): Boolean =
        when (runCatching { context.packageManager.getComponentEnabledSetting(ComponentName(context, alias)) }.getOrNull()) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> alias == AppIcon.COBALT_PEN.alias
            else -> false
        }

    private fun set(context: Context, alias: String, state: Int) {
        runCatching { context.packageManager.setComponentEnabledSetting(ComponentName(context, alias), state, PackageManager.DONT_KILL_APP) }
    }
}
