package club.cloudless.helios.ui

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import club.cloudless.helios.BuildConfig
import club.cloudless.helios.HeliosApp
import club.cloudless.helios.R
import club.cloudless.helios.config.ConfigStore
import club.cloudless.helios.data.ApiResult
import club.cloudless.helios.data.HeliosApi
import club.cloudless.helios.update.InstallPermissionDialog
import club.cloudless.helios.update.UpdateDialog
import club.cloudless.helios.update.UpdateMessage
import club.cloudless.helios.update.UpdateUiState
import club.cloudless.helios.update.UpdateViewModel
import club.cloudless.helios.widget.WidgetRefreshWorker
import club.cloudless.helios.widget.WidgetText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Server URL and API token. The token is created in Helios Settings (API
 * tokens) and only needs the read scope for the widget.
 *
 * This is the app's only Compose screen, so it also hosts the in-app updater:
 * the check runs when it opens and a "Buscar actualizaciones" row lives below
 * the diagnostics.
 */
class SettingsActivity : ComponentActivity() {

    private val updateViewModel: UpdateViewModel by viewModels {
        val app = application as HeliosApp
        UpdateViewModel.factory(
            app.updateRepository,
            app.updateInstaller,
            BuildConfig.VERSION_NAME,
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val cfg = ConfigStore.create(this)
        // Said once, on the way in: MainActivity sends us back here when there is
        // no address to open, and until now it did so without saying anything.
        intent?.getStringExtra(EXTRA_MESSAGE)?.takeIf { it.isNotBlank() }?.let {
            Toast.makeText(this, it, Toast.LENGTH_LONG).show()
            intent.removeExtra(EXTRA_MESSAGE)
        }
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    val updateState by updateViewModel.state.collectAsStateWithLifecycle()

                    // Announce a newer release on open (at most once a day) and report what an
                    // on-demand check found.
                    LaunchedEffect(Unit) { updateViewModel.checkOnStart() }
                    LaunchedEffect(updateState.message) {
                        val message = updateState.message ?: return@LaunchedEffect
                        val text = when (message) {
                            UpdateMessage.UpToDate -> getString(R.string.update_up_to_date)
                            is UpdateMessage.RateLimited -> getString(R.string.update_rate_limited)
                            UpdateMessage.CheckFailed -> getString(R.string.update_check_failed)
                            UpdateMessage.DownloadFailed -> getString(R.string.update_download_failed)
                        }
                        Toast.makeText(this@SettingsActivity, text, Toast.LENGTH_LONG).show()
                        updateViewModel.messageShown()
                    }

                    SettingsScreen(
                        initialUrl = cfg.baseUrl,
                        initialToken = cfg.token,
                        onSave = { url, token ->
                            cfg.baseUrl = url
                            cfg.token = token
                            WidgetRefreshWorker.schedule(this)
                            WidgetRefreshWorker.refreshNow(this)
                        },
                        onOpenApp = { url ->
                            startActivity(
                                Intent(this, MainActivity::class.java)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                                    .putExtra(MainActivity.EXTRA_BASE_URL, url),
                            )
                            finish()
                        },
                        updateState = updateState,
                        onCheckUpdates = updateViewModel::checkNow,
                        onShowUpdate = updateViewModel::showAnnouncement,
                    )

                    if (updateState.update != null && !updateState.announced) {
                        UpdateDialog(
                            state = updateState,
                            onDownload = updateViewModel::download,
                            onInstall = updateViewModel::install,
                            onOpenRelease = { url ->
                                runCatching {
                                    startActivity(
                                        Intent(Intent.ACTION_VIEW, url.toUri())
                                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                    )
                                }
                            },
                            onLater = updateViewModel::dismissAnnouncement,
                            onSkip = updateViewModel::skip,
                            onCancelDownload = updateViewModel::cancelDownload,
                        )
                    }
                    if (updateState.needsInstallPermission) {
                        InstallPermissionDialog(
                            onAllow = updateViewModel::openInstallSettings,
                            onDismiss = updateViewModel::installPermissionHandled,
                        )
                    }
                }
            }
        }
    }

    companion object {
        /** Why we are back on this screen, shown as a toast. */
        const val EXTRA_MESSAGE = "message"
    }
}

/**
 * Estado real de la app, no una promesa: versión, cuándo se refrescó el widget y
 * el último error tal cual lo dio el cliente HTTP. Es lo que hace falta para
 * distinguir red, token y servidor sin adivinar.
 */
@Composable
private fun Diagnostics() {
    val context = LocalContext.current
    val cfg = remember { ConfigStore.create(context) }
    val snapshot = remember { cfg.snapshot() }
    val error = remember { cfg.error() }
    val version = BuildConfig.VERSION_NAME

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Diagnóstico", style = MaterialTheme.typography.labelLarge)
        Text("Versión $version", style = MaterialTheme.typography.bodySmall)
        Text(
            "Servidor: " + cfg.baseUrl.ifEmpty { "sin configurar" },
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Token: " + if (cfg.token.isEmpty()) "sin configurar" else cfg.token.take(6) + "… (" + cfg.token.length + " caracteres)",
            style = MaterialTheme.typography.bodySmall,
        )
        Text(
            "Último dato: " + if (snapshot == null) "ninguno" else WidgetText.freshness(snapshot.fetchedAtMillis, System.currentTimeMillis()),
            style = MaterialTheme.typography.bodySmall,
        )
        if (error.isNotEmpty()) {
            Text(
                "Último error: $error",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}

private sealed interface Probe {
    data object Idle : Probe
    data object Running : Probe
    data class Ok(val detail: String) : Probe
    data class Fail(val message: String) : Probe
}

@Composable
private fun SettingsScreen(
    initialUrl: String,
    initialToken: String,
    onSave: (String, String) -> Unit,
    onOpenApp: (String) -> Unit,
    updateState: UpdateUiState,
    onCheckUpdates: () -> Unit,
    onShowUpdate: () -> Unit,
) {
    var url by remember { mutableStateOf(initialUrl.ifEmpty { "https://panelsolar.duckdns.org" }) }
    var token by remember { mutableStateOf(initialToken) }
    var probe by remember { mutableStateOf<Probe>(Probe.Idle) }
    val scope = rememberCoroutineScope()

    fun normalized(): String = HeliosApi.normalizeBaseUrl(url)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Helios", style = MaterialTheme.typography.headlineSmall)
        Text(
            "Dirección del servidor y token de API. El token se crea en Helios, en Ajustes, sección Tokens de API, " +
                "y le basta el permiso de solo lectura.",
            style = MaterialTheme.typography.bodyMedium,
        )

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Servidor") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Next,
            ),
        )

        OutlinedTextField(
            value = token,
            onValueChange = { token = it },
            label = { Text("Token") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                capitalization = KeyboardCapitalization.None,
                autoCorrectEnabled = false,
                imeAction = ImeAction.Done,
            ),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = {
                    probe = Probe.Running
                    scope.launch {
                        val api = HeliosApi(normalized(), token.trim())
                        val result = withContext(Dispatchers.IO) { api.live() }
                        probe = when (result) {
                            is ApiResult.Ok -> Probe.Ok("Conectado. Batería al %.0f %%".format(result.value.soc))
                            is ApiResult.Error -> Probe.Fail(result.message)
                        }
                    }
                },
                enabled = probe != Probe.Running && url.isNotBlank() && token.isNotBlank(),
            ) { Text("Probar") }

            Button(
                onClick = {
                    onSave(normalized(), token.trim())
                    onOpenApp(normalized())
                },
                enabled = url.isNotBlank() && token.isNotBlank(),
            ) { Text("Guardar y abrir") }
        }

        if (probe is Probe.Running) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator()
                Text("Probando…")
            }
        }

        when (val p = probe) {
            is Probe.Ok -> Text(p.detail, style = MaterialTheme.typography.bodyMedium)
            is Probe.Fail -> Text(p.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            else -> {}
        }

        Spacer(Modifier.height(8.dp))
        // The typed address travels with the intent, which is what makes this
        // "without saving" rather than "not at all": no token is involved in
        // opening the site. Disabled without an address, because there would be
        // nothing to open.
        TextButton(
            onClick = { onOpenApp(normalized()) },
            enabled = ConfigStore.canOpen(normalized()),
        ) { Text("Abrir Helios sin guardar") }
        Spacer(Modifier.height(16.dp))
        Diagnostics()

        Spacer(Modifier.height(16.dp))
        UpdateRow(
            state = updateState,
            onCheck = onCheckUpdates,
            onShowUpdate = onShowUpdate,
        )
    }
}

/**
 * "Buscar actualizaciones": pregunta a GitHub cuando no se sabe nada y reabre el
 * anuncio cuando ya se encontró una versión más reciente.
 */
@Composable
private fun UpdateRow(state: UpdateUiState, onCheck: () -> Unit, onShowUpdate: () -> Unit) {
    val release = state.update?.latest
    val subtitle = when {
        state.checking -> stringResource(R.string.update_checking)
        state.ready != null -> stringResource(R.string.update_ready, state.ready)
        release != null -> stringResource(R.string.update_available_row, release.version)
        else -> null
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !state.checking) {
                if (release != null) onShowUpdate() else onCheck()
            }
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(stringResource(R.string.update_check), style = MaterialTheme.typography.bodyLarge)
        if (subtitle != null) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
