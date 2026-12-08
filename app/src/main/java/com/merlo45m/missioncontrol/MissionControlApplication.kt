package com.merlo45m.missioncontrol

import android.app.Application
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.preferencesKey
import androidx.datastore.preferences.EncryptedPreferences
import androidx.datastore.core.DataStore
import androidx.datastore.core.DataStoreFactory
import androidx.datastore.preferences.PreferencesDataStore
import com.google.crypto.tink.Aead
import com.google.crypto.tink.AeadConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class MissionControlApplication : Application() {

    private val masterKeyAlias = "mission_control_master_key"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val dataStore: PreferencesDataStore by lazy {
        AeadConfig.register()

        val masterKey = AndroidKeysetManager.Builder()
            .withKeyTemplate(Aead.AES256_GCM)
            .withSharedPref(this, "mission_control_keyset", masterKeyAlias)
            .build()

        val serializer = EncryptedPreferences(serializer = PreferencesSerializer(), masterKey = masterKey)

        DataStoreFactory.create(
            serializer = serializer,
            produceFile = { this.filesDir.resolve("datastore/settings.preferences_pb") },
            scope = scope.coroutineContext,
            migrations = emptyList()
        )
    }
}