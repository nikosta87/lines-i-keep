package app.linesikeep.android

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.content.res.Resources
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.annotation.PluralsRes
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.app.LocaleManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import androidx.core.os.LocaleListCompat
import java.util.Locale

// Share the activity's localized resources with the editor, model and background operations.
@Volatile
internal lateinit var appResources: Resources

internal fun initWorkerResources(context: Context) {
    if (!::appResources.isInitialized) appResources = context.withAppLanguage().resources
}

internal fun tr(@StringRes id: Int, vararg args: Any?): String =
    if (args.isEmpty()) appResources.getString(id) else appResources.getString(id, *args)

internal fun trQuantity(@PluralsRes id: Int, quantity: Int, vararg args: Any?): String =
    appResources.getQuantityString(id, quantity, *args)

// Keep a regional preference distinct from another variant of the same language.
internal fun selectedLanguageTag(current: Locale?, supported: List<String>): String? {
    if (current == null) return ""
    val selected = current.stripExtensions()
    return supported.firstOrNull { Locale.forLanguageTag(it) == selected }
        ?: supported.firstOrNull { it.equals(selected.language, ignoreCase = true) }
}

internal fun appLocale(): Locale = appResources.configuration.locales[0]

private fun Context.languagePreferences() = getSharedPreferences("app_language", Context.MODE_PRIVATE)

internal fun Context.migrateLegacyLanguage() {
    val preferences = languagePreferences()
    val legacy = preferences.getString("language", null) ?: return
    // Android 13 already used the framework preference, including "system default".
    if (Build.VERSION.SDK_INT < 33 && legacy.isNotEmpty() &&
        LocaleManagerCompat.getApplicationLocales(this).isEmpty
    ) {
        selectLanguage(legacy)
    }
    preferences.edit { remove("language") }
}

internal fun Context.withAppLanguage(): Context {
    // A scheduled reminder may run after an update before the first activity starts.
    if (Build.VERSION.SDK_INT < 33) {
        val legacy = languagePreferences().getString("language", null)
        if (!legacy.isNullOrEmpty() && LocaleManagerCompat.getApplicationLocales(this).isEmpty) {
            val configuration = Configuration(resources.configuration)
            configuration.setLocale(Locale.forLanguageTag(legacy))
            return createConfigurationContext(configuration)
        }
    }
    return ContextCompat.getContextForLanguage(this)
}

internal fun selectLanguage(tag: String) {
    AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
}

internal fun MainActivity.openSystemLanguageSettings(): Boolean {
    if (Build.VERSION.SDK_INT < 33) return false
    val intent = Intent(Settings.ACTION_APP_LOCALE_SETTINGS, Uri.fromParts("package", packageName, null))
    return try {
        startActivity(intent)
        true
    } catch (_: ActivityNotFoundException) {
        false
    }
}
