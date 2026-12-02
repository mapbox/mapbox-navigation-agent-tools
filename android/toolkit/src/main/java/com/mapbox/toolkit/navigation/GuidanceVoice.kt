package com.mapbox.toolkit.navigation

import android.content.Context
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.navigation.core.trip.session.VoiceInstructionsObserver
import com.mapbox.navigation.voice.api.MapboxSpeechApi
import com.mapbox.navigation.voice.api.MapboxVoiceInstructionsPlayer
import java.util.Locale

/**
 * Speaks the Navigation SDK's turn instructions during guidance, with Mapbox voice and the device's text to speech as
 * the fallback. The player asks for transient audio focus for each instruction.
 */
internal class GuidanceVoice(context: Context) {
    private val language = Locale.getDefault().toLanguageTag()
    private val speechApi = MapboxSpeechApi(context, language)
    private val player = MapboxVoiceInstructionsPlayer(context, language)

    private val instructions = VoiceInstructionsObserver { voiceInstructions ->
        speechApi.generate(voiceInstructions) { expected ->
            expected.fold(
                { error -> player.play(error.fallback) { speechApi.clean(it) } },
                { value -> player.play(value.announcement) { speechApi.clean(it) } },
            )
        }
    }

    private val observer = object : MapboxNavigationObserver {
        override fun onAttached(mapboxNavigation: MapboxNavigation) {
            mapboxNavigation.registerVoiceInstructionsObserver(instructions)
        }

        override fun onDetached(mapboxNavigation: MapboxNavigation) {
            mapboxNavigation.unregisterVoiceInstructionsObserver(instructions)
            speechApi.cancel()
            player.clear()
        }
    }

    private var started = false

    /** Starts speaking instructions. Calling it again does nothing. */
    fun start() {
        if (started) return
        started = true
        MapboxNavigationApp.registerObserver(observer)
    }
}
