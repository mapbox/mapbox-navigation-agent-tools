package com.mapbox.toolkit.navigation

import android.annotation.SuppressLint
import com.mapbox.common.location.Location
import com.mapbox.navigation.base.ExperimentalPreviewMapboxNavigationAPI
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.replay.route.ReplayRouteMapper
import com.mapbox.navigation.core.replay.route.ReplayRouteSession
import com.mapbox.navigation.core.replay.route.ReplayRouteSessionOptions
import com.mapbox.navigation.core.trip.session.TripSessionState
import com.mapbox.via.kit.location.SimulatedLocationSource
import com.mapbox.via.kit.models.ViaPoint
import com.mapbox.via.kit.ui.navigation.DefaultTripSessionControl
import com.mapbox.via.kit.ui.navigation.TripSessionControl
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Where the simulated location starts: the Ferry Building in San Francisco, the same start as the iOS sample.
 */
val SIMULATED_ORIGIN = ViaPoint(latitude = 37.7955, longitude = -122.3937)

/**
 * Starts the Navigation SDK trip session with either the device's location or a simulated one. Simulation replays the
 * Navigation SDK's own location: it starts at [SIMULATED_ORIGIN] and drives along the route during guidance, so routes,
 * the puck, and the assistant's idea of "here" all agree.
 */
@OptIn(ExperimentalPreviewMapboxNavigationAPI::class)
internal class SwitchableTripSessionControl(simulate: Boolean) : TripSessionControl {
    private val _simulating = MutableStateFlow(simulate)
    val simulating: StateFlow<Boolean> = _simulating.asStateFlow()

    private var replay: ReplayRouteSession? = null
    private var replayingOn: MapboxNavigation? = null

    /** Takes effect the next time the trip session starts. */
    fun setSimulating(simulate: Boolean) {
        _simulating.value = simulate
    }

    // The service starts the session on every map attach, so starting a running session must not
    // move a simulated driver back to the origin.
    @SuppressLint("MissingPermission")
    @Synchronized
    override fun start(): Result<Unit> = runCatching {
        val navigation = checkNotNull(MapboxNavigationApp.current()) { "MapboxNavigationApp is not set up" }
        if (!_simulating.value) {
            stopReplay()
            return DefaultTripSessionControl.start()
        }
        if (replayingOn === navigation && navigation.getTripSessionState() == TripSessionState.STARTED) return@runCatching
        stopReplay()
        if (navigation.getTripSessionState() == TripSessionState.STARTED) navigation.stopTripSession()
        val session = ReplayRouteSession().setOptions(
            // The default resets to the device's location when a route ends; the simulated driver stays put instead.
            ReplayRouteSessionOptions.Builder().locationResetEnabled(false).build(),
        )
        // Attaching starts a replay trip session.
        session.onAttached(navigation)
        navigation.mapboxReplayer.run {
            pushEvents(listOf(ReplayRouteMapper.mapToUpdateLocation(0.0, SIMULATED_ORIGIN.toLocation())))
            play()
        }
        replay = session
        replayingOn = navigation
    }

    @Synchronized
    override fun stop() {
        stopReplay()
        DefaultTripSessionControl.stop()
    }

    private fun stopReplay() {
        val navigation = replayingOn ?: return
        replay?.onDetached(navigation)
        replay = null
        replayingOn = null
    }
}

/**
 * The service's own simulated location only moves the puck, and routing still starts from the Navigation SDK's
 * position. The sample simulates the Navigation SDK's position instead, so this source stays off.
 */
internal object NoSimulatedLocation : SimulatedLocationSource {
    override val enabled: StateFlow<Boolean> = MutableStateFlow(false)
    override val effectivePoint: StateFlow<ViaPoint> = MutableStateFlow(SIMULATED_ORIGIN)
}

private fun ViaPoint.toLocation(): Location = Location.Builder()
    .latitude(latitude)
    .longitude(longitude)
    .build()
