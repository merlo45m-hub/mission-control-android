package com.merlo45m.missioncontrol.model

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

data class AppSettings(
    val coderUrl: String = "",
    val coderSessionToken: String = "",
    val githubOwner: String = "",
    val githubRepo: String = "",
    val githubPat: String = "",
    val githubBranch: String = "main",
    val localCacheCapMb: Int = 50,
    val workspaceDiskCapMb: Int = 4096,
    val destroyInsteadOfStop: Boolean = true,
    val miniXcodeUrl: String = "",
) {
    companion object {
        const val DEFAULT_LOCAL_CACHE_CAP_MB = 50
        const val DEFAULT_WORKSPACE_DISK_CAP_MB = 4096
        const val MIN_LOCAL_CACHE_CAP_MB = 10
        const val MAX_LOCAL_CACHE_CAP_MB = 250
        const val MIN_WORKSPACE_DISK_CAP_MB = 1024
        const val MAX_WORKSPACE_DISK_CAP_MB = 20480
    }
}

private val CODER_URL_KEY = stringPreferencesKey("coder_url")
private val CODER_TOKEN_KEY = stringPreferencesKey("coder_session_token")
private val GITHUB_OWNER_KEY = stringPreferencesKey("github_owner")
private val GITHUB_REPO_KEY = stringPreferencesKey("github_repo")
private val GITHUB_PAT_KEY = stringPreferencesKey("github_pat")
private val GITHUB_BRANCH_KEY = stringPreferencesKey("github_branch")
private val LOCAL_CACHE_CAP_KEY = stringPreferencesKey("local_cache_cap_mb")
private val WORKSPACE_DISK_CAP_KEY = stringPreferencesKey("workspace_disk_cap_mb")
private val DESTROY_INSTEAD_OF_STOP_KEY = stringPreferencesKey("destroy_instead_of_stop")
private val MINIXCODE_URL_KEY = stringPreferencesKey("minixcode_url")

class SettingsStore(private val dataStore: DataStore<Preferences>) {

    suspend fun getSettings(): AppSettings = dataStore.data
        .map { prefs ->
            AppSettings(
                coderUrl = prefs[CODER_URL_KEY] ?: "",
                coderSessionToken = prefs[CODER_TOKEN_KEY] ?: "",
                githubOwner = prefs[GITHUB_OWNER_KEY] ?: "",
                githubRepo = prefs[GITHUB_REPO_KEY] ?: "",
                githubPat = prefs[GITHUB_PAT_KEY] ?: "",
                githubBranch = prefs[GITHUB_BRANCH_KEY] ?: "main",
                localCacheCapMb = prefs[LOCAL_CACHE_CAP_KEY]?.toIntOrNull() ?: AppSettings.DEFAULT_LOCAL_CACHE_CAP_MB,
                workspaceDiskCapMb = prefs[WORKSPACE_DISK_CAP_KEY]?.toIntOrNull() ?: AppSettings.DEFAULT_WORKSPACE_DISK_CAP_MB,
                destroyInsteadOfStop = prefs[DESTROY_INSTEAD_OF_STOP_KEY]?.toBoolean() ?: true,
                miniXcodeUrl = prefs[MINIXCODE_URL_KEY] ?: "",
            )
        }
        .first()

    suspend fun saveSettings(settings: AppSettings) {
        dataStore.edit { prefs ->
            prefs[CODER_URL_KEY] = settings.coderUrl
            prefs[CODER_TOKEN_KEY] = settings.coderSessionToken
            prefs[GITHUB_OWNER_KEY] = settings.githubOwner
            prefs[GITHUB_REPO_KEY] = settings.githubRepo
            prefs[GITHUB_PAT_KEY] = settings.githubPat
            prefs[GITHUB_BRANCH_KEY] = settings.githubBranch
            prefs[LOCAL_CACHE_CAP_KEY] = settings.localCacheCapMb.toString()
            prefs[WORKSPACE_DISK_CAP_KEY] = settings.workspaceDiskCapMb.toString()
            prefs[DESTROY_INSTEAD_OF_STOP_KEY] = settings.destroyInsteadOfStop.toString()
            prefs[MINIXCODE_URL_KEY] = settings.miniXcodeUrl
        }
    }

    suspend fun clearSecrets() {
        dataStore.edit { prefs ->
            prefs.remove(CODER_TOKEN_KEY)
            prefs.remove(GITHUB_PAT_KEY)
        }
    }
}