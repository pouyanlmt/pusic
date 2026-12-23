package com.music.bitchord.ai

import android.content.Context
import android.content.Intent
import com.google.firebase.FirebaseApp
import com.google.firebase.appcheck.FirebaseAppCheck
import com.google.firebase.appcheck.debug.DebugAppCheckProviderFactory
import com.google.firebase.appcheck.recaptcha.RecaptchaAppCheckProviderFactory
import com.music.bitchord.BuildConfig

private const val DEBUG_SECRET_PREFS_PREFIX = "com.google.firebase.appcheck.debug.store."
private const val DEBUG_SECRET_KEY = "com.google.firebase.appcheck.debug.DEBUG_SECRET"

/**
 * Configures Firebase App Check before any UI or Firebase call runs.
 * Called as the first statement in MainActivity.onCreate() after super.onCreate().
 */
fun configureAppCheck(context: Context, intent: Intent?) {
    val app = FirebaseApp.initializeApp(context) ?: FirebaseApp.getInstance()
    val appCheck = FirebaseAppCheck.getInstance(app)
    if (BuildConfig.DEBUG) {
        val debugToken = intent?.getStringExtra("FIREBASE_APPCHECK_DEBUG_TOKEN")
        if (!debugToken.isNullOrBlank()) {
            val prefsName = DEBUG_SECRET_PREFS_PREFIX + app.persistenceKey
            // commit() is mandatory so DebugAppCheckProviderFactory reads the secret immediately.
            context.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
                .edit()
                .putString(DEBUG_SECRET_KEY, debugToken)
                .commit()
        }
        appCheck.installAppCheckProviderFactory(DebugAppCheckProviderFactory.getInstance())
    } else {
        val siteKeyId = context.resources.getIdentifier("recaptcha_site_key", "string", context.packageName)
        if (siteKeyId != 0) {
            val siteKey = context.getString(siteKeyId)
            if (siteKey.isNotBlank()) {
                appCheck.installAppCheckProviderFactory(
                    RecaptchaAppCheckProviderFactory.getInstance(siteKey),
                )
            }
        }
    }
}
