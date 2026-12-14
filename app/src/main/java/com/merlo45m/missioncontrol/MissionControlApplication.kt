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
import okio.buffer
import okio.sink
import okio.source
import java.io.File
import java.io.InputStream
import java.io.OutputStream

class MissionControlApplication : Application() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val dataStore: DataStore<Preferences> by lazy {
        val serializer = PreferencesSerializerAdapter(PreferencesSerializer)

        DataStoreFactory.create(
            serializer = serializer,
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

private class PreferencesSerializerAdapter(
    private val delegate: OkioSerializer<Preferences>
) : Serializer<Preferences> {
    override val defaultValue: Preferences = delegate.defaultValue

    override suspend fun readFrom(input: InputStream): Preferences = delegate.readFrom(input.source().buffer())

    override suspend fun writeTo(t: Preferences, output: OutputStream) {
        val buffered = output.sink().buffer()
        delegate.writeTo(t, buffered)
        buffered.flush()
    }
}