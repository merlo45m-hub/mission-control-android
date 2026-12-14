package com.merlo45m.missioncontrol

import android.app.Application
import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.core.Serializer
import androidx.datastore.core.okio.OkioSerializer
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import java.io.File

class MissionControlApplication : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val dataStore: DataStore<Preferences> by lazy {
        DataStoreFactory.create(
            serializer = PreferencesSerializer,
            produceFile = { filesDir.resolve("datastore/settings.preferences_pb") },
            scope = scope,
            migrations = emptyList()
        )
    }

    companion object {
        @Suppress("UNUSED_PARAMETER")
        fun getDataStore(context: Context): DataStore<Preferences> {
            return (context.applicationContext as MissionControlApplication).dataStore
        }
    }
}