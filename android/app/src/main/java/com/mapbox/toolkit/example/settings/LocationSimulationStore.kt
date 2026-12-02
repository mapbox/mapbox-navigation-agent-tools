package com.mapbox.toolkit.example.settings

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/**
 * Whether the app simulates the user's location, starting at the Ferry Building in San Francisco, as the iOS sample
 * does. On by default, so the assistant can be tried away from the road.
 */
class LocationSimulationStore(context: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val dataStore =
        PreferenceDataStoreFactory.create {
            context.applicationContext.filesDir.resolve(DATASTORE_FILE_NAME)
        }

    /** Null until the stored value is read. */
    val simulate: StateFlow<Boolean?> =
        dataStore.data
            .map { it[SIMULATE] ?: true }
            .stateIn(scope, SharingStarted.Eagerly, null)

    fun setSimulate(simulate: Boolean) {
        scope.launch { dataStore.edit { it[SIMULATE] = simulate } }
    }

    private companion object {
        const val DATASTORE_FILE_NAME = "location_simulation.preferences_pb"
        val SIMULATE = booleanPreferencesKey("simulate")
    }
}
