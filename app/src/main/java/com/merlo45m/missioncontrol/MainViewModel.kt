package com.merlo45m.missioncontrol

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.merlo45m.missioncontrol.model.AppSettings
import com.merlo45m.missioncontrol.network.CoderClient
import com.merlo45m.missioncontrol.network.GitHubClient
import com.merlo45m.missioncontrol.installer.DirectApkInstaller
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainViewModel : ViewModel() {

    private val _settings = MutableStateFlow(AppSettings())
    val settings = _settings.asStateFlow()

    private var coderClient: CoderClient? = null
    private var githubClient: GitHubClient? = null
    private var apkInstaller: DirectApkInstaller? = null

    fun initialize(settings: AppSettings) {
        _settings.value = settings
        initializeClients(settings)
    }

    fun initializeClients(settings: AppSettings) {
        coderClient = CoderClient(settings)
        githubClient = GitHubClient(settings)
        // apkInstaller will be created when needed with context
    }

    fun updateSettings(newSettings: AppSettings) {
        _settings.value = newSettings
        initializeClients(newSettings)
    }

    fun getCoderClient(): CoderClient? = coderClient
    fun getGitHubClient(): GitHubClient? = githubClient
    fun createApkInstaller(context: android.content.Context): DirectApkInstaller {
        return DirectApkInstaller(context)
    }

    override fun onCleared() {
        super.onCleared()
        coderClient?.close()
        githubClient?.close()
    }
}