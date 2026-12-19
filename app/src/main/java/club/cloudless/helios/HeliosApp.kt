package club.cloudless.helios

import android.app.Application
import club.cloudless.helios.update.ApkUpdateInstaller
import club.cloudless.helios.update.DataStoreUpdateStore
import club.cloudless.helios.update.GitHubReleases
import club.cloudless.helios.update.GitHubUpdateRepository
import club.cloudless.helios.update.UpdateInstaller
import club.cloudless.helios.update.UpdateRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/**
 * Owns the app's singletons. The updater talks to GitHub only and shares nothing with the Helios
 * API client, so it keeps its own OkHttp client and DataStore.
 */
class HeliosApp : Application() {

    private val updateHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .build()
    }

    val updateInstaller: UpdateInstaller by lazy {
        ApkUpdateInstaller(this, updateHttpClient)
    }

    val updateRepository: UpdateRepository by lazy {
        GitHubUpdateRepository(
            fetchReleases = {
                withContext(Dispatchers.IO) {
                    GitHubReleases.fetch(updateHttpClient, UPDATE_OWNER, UPDATE_REPO)
                }
            },
            store = DataStoreUpdateStore(this),
        )
    }

    private companion object {
        /** The repository the app's releases are published from. */
        const val UPDATE_OWNER = "gnacho"
        const val UPDATE_REPO = "helios-android"
    }
}
