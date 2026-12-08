package com.merlo45m.missioncontrol

import android.app.Application
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.PreferencesSerializer
import androidx.datastore.preferences.core.preferencesKey
import androidx.datastore.rxjava3.RxDataStore
import androidx.datastore.rxjava3.RxDataStoreBuilder
import com.google.crypto.tink.Aead
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.integration.datastore.android.EncryptedPreferences
import io.reactivex.rxjava3.core.Single

class MissionControlApplication : Application() {

    private val masterKeyAlias = "mission_control_master_key"

    val dataStore: RxDataStore<Preferences> by lazy {
        val masterKey = AndroidKeysetManager.Builder()
            .withKeyTemplate(Aead.AES256_GCM)
            .withSharedPref(this, "mission_control_keyset", masterKeyAlias)
            .build()

        RxDataStoreBuilder(this, "settings")
            .withSerializer(EncryptedPreferences(serializer = PreferencesSerializer(), masterKey = masterKey))
            .build()
    }
}