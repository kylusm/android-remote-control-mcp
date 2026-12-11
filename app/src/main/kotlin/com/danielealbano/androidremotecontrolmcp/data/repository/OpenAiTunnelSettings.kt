package com.danielealbano.androidremotecontrolmcp.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import javax.inject.Inject
import javax.inject.Singleton

internal val OPENAI_TUNNEL_ID_KEY = stringPreferencesKey("openai_tunnel_id")

/** The OpenAI tunnel's non-secret settings, kept separate from the main settings repository. */
interface OpenAiTunnelSettings {
    suspend fun updateOpenAiTunnelId(tunnelId: String)
}

/** Persists the OpenAI Tunnel ID without increasing the size of the main settings repository. */
@Singleton
class OpenAiTunnelSettingsImpl
    @Inject
    constructor(
        private val dataStore: DataStore<Preferences>,
        private val settingsChangeLogger: SettingsChangeLogger,
    ) : OpenAiTunnelSettings {
        override suspend fun updateOpenAiTunnelId(tunnelId: String) {
            val normalized = tunnelId.trim()
            dataStore.edit { preferences ->
                val old = preferences[OPENAI_TUNNEL_ID_KEY] ?: ""
                preferences[OPENAI_TUNNEL_ID_KEY] = normalized
                settingsChangeLogger.submit("openai_tunnel_id", old, normalized) { _, _ ->
                    "OpenAI Secure MCP Tunnel ID changed"
                }
            }
        }
    }
