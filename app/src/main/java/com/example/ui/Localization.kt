package com.example.ui

import android.content.Context
import android.content.res.Configuration
import android.os.LocaleList
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import com.example.domain.model.AppLanguage
import java.util.Locale

val LocalAppContext = staticCompositionLocalOf<Context> {
    error("LocalAppContext not provided")
}

fun Context.createLocalizedContext(language: AppLanguage): Context {
    val locale = Locale(language.code)
    val config = Configuration(resources.configuration)
    config.setLocales(LocaleList(locale))
    return createConfigurationContext(config)
}

@Composable
@ReadOnlyComposable
fun appString(@StringRes resId: Int, vararg formatArgs: Any): String {
    val context = LocalAppContext.current
    return if (formatArgs.isEmpty()) {
        context.getString(resId)
    } else {
        context.getString(resId, *formatArgs)
    }
}
