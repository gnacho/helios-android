package club.cloudless.helios.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.browser.customtabs.CustomTabsClient
import androidx.browser.customtabs.CustomTabsServiceConnection
import androidx.browser.trusted.TrustedWebActivityIntentBuilder
import club.cloudless.helios.config.ConfigStore
import club.cloudless.helios.widget.WidgetRefreshWorker

/**
 * Entry point. It opens the site in a Trusted Web Activity, which needs the
 * domain to publish `/.well-known/assetlinks.json` with this app's signing
 * certificate. Without that file Chrome shows the address bar instead of the
 * full screen app.
 *
 * There is no Kotlin UI here on purpose: the web app is the UI. Settings live in
 * their own activity, reachable from the launcher shortcut and from the widget.
 */
class MainActivity : Activity() {

    private var connection: CustomTabsServiceConnection? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cfg = ConfigStore.create(this)
        // Settings can hand over a URL that was typed but not saved, which is
        // what "open without saving" means. Anything stored wins only when no
        // URL came with the intent.
        val typed = intent?.getStringExtra(EXTRA_BASE_URL)?.trim().orEmpty()
        val url = if (ConfigStore.canOpen(typed)) typed else cfg.baseUrl
        if (!ConfigStore.canOpen(url)) {
            // Returning in silence is what made this look broken: the activity
            // bounced back and the screen only flickered.
            startActivity(
                Intent(this, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_MESSAGE, "Escribe la dirección del servidor para poder abrirlo"),
            )
            finish()
            return
        }
        // Only the widget needs the token, so scheduling it is conditional while
        // opening the site is not.
        if (cfg.isConfigured()) {
            WidgetRefreshWorker.schedule(this)
        }
        open(url)
    }

    private fun open(url: String) {
        val uri = Uri.parse(url)
        // A Trusted Web Activity is Chrome-only in practice: the browser must
        // implement the TWA protocol on top of Custom Tabs, and a browser that
        // only speaks Custom Tabs shows a toolbar with the URL and a close
        // button (Fennec does exactly that). Asking for "the default browser"
        // therefore picks the wrong one, so this asks for a known TWA-capable
        // package first and only then falls back.
        val provider = CustomTabsClient.getPackageName(this, TWA_BROWSERS)
        if (provider == null) {
            fallback(uri)
            return
        }
        val conn = object : CustomTabsServiceConnection() {
            override fun onCustomTabsServiceConnected(name: ComponentName, client: CustomTabsClient) {
                client.warmup(0)
                val session = runCatching { client.newSession(null) }.getOrNull()
                if (session == null) {
                    fallback(uri)
                    return
                }
                runOnUiThread {
                    try {
                        TrustedWebActivityIntentBuilder(uri).build(session).launchTrustedWebActivity(this@MainActivity)
                        finish()
                    } catch (e: ActivityNotFoundException) {
                        fallback(uri)
                    }
                }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                fallback(uri)
            }
        }
        connection = conn
        if (!CustomTabsClient.bindCustomTabsService(this, provider, conn)) {
            fallback(uri)
        }
    }

    private fun fallback(uri: Uri) {
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri)) }
        finish()
    }

    companion object {
        /** A URL typed in Settings and not saved, so the site can be opened as is. */
        const val EXTRA_BASE_URL = "base_url"

        /** Browsers that implement Trusted Web Activity, Chrome first. */
        private val TWA_BROWSERS = listOf(
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.dev",
            "com.brave.browser",
            "com.microsoft.emmx",
            "com.sec.android.app.sbrowser",
            "com.vivaldi.browser",
        )
    }

    override fun onDestroy() {
        connection?.let { runCatching { unbindService(it) } }
        connection = null
        super.onDestroy()
    }
}
