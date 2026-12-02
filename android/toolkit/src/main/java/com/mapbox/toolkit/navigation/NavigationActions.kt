package com.mapbox.toolkit.navigation

import android.content.Context
import androidx.compose.runtime.Composable
import com.mapbox.maps.MapboxMap
import com.mapbox.navigation.base.trip.model.RouteLegProgress
import com.mapbox.navigation.base.trip.model.RouteProgress
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.arrival.ArrivalObserver
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.maps.extension.compose.MapboxMapScope
import com.mapbox.toolkit.live.LiveDirector
import com.mapbox.via.kit.actions.GetHomeAddressAction
import com.mapbox.via.kit.actions.GetWorkAddressAction
import com.mapbox.via.kit.actions.PlaceDetailsBatchAction
import com.mapbox.via.kit.actions.SetHomeAddressAction
import com.mapbox.via.kit.actions.SetWorkAddressAction
import com.mapbox.via.kit.actions.ViaAction
import com.mapbox.via.kit.actions.ViaActionRegistry
import com.mapbox.via.kit.context.ViaContextHolder
import com.mapbox.via.kit.context.ViaManeuver
import com.mapbox.via.kit.conversation.ConversationContinuityWriter
import com.mapbox.via.kit.geomemories.GeoMemoryRecorder
import com.mapbox.via.kit.geomemories.SearchMemoryRecorder
import com.mapbox.via.kit.location.AndroidLocationProvider
import com.mapbox.via.kit.location.LocationContextSync
import com.mapbox.via.kit.location.ViaLocationProvider
import com.mapbox.via.kit.mapsession.MapContentController
import com.mapbox.via.kit.mapsession.MapMarkerEventSource
import com.mapbox.via.kit.mapsession.MapSessionStore
import com.mapbox.via.kit.mapsession.RoutePreviewStore
import com.mapbox.via.kit.mapsession.TripContinuitySync
import com.mapbox.via.kit.models.ViaPoint
import com.mapbox.via.kit.navigation.GuidanceProgress
import com.mapbox.via.kit.navigation.NavigationContextSync
import com.mapbox.via.kit.navigation.actions.AddMapMarkersAction
import com.mapbox.via.kit.navigation.actions.AddWaypointAction
import com.mapbox.via.kit.navigation.actions.ClearMapMarkersAction
import com.mapbox.via.kit.navigation.actions.DestinationCommitter
import com.mapbox.via.kit.navigation.actions.DismissPreviewAction
import com.mapbox.via.kit.navigation.actions.FocusSearchResultAction
import com.mapbox.via.kit.navigation.actions.GetNextManeuverAction
import com.mapbox.via.kit.navigation.actions.GetRouteSummaryAction
import com.mapbox.via.kit.navigation.actions.GetSearchResultsAction
import com.mapbox.via.kit.navigation.actions.GetTrafficAheadAction
import com.mapbox.via.kit.navigation.actions.GetUserLocationAction
import com.mapbox.via.kit.navigation.actions.NavigateToAction
import com.mapbox.via.kit.navigation.actions.RecenterCameraAction
import com.mapbox.via.kit.navigation.actions.RemoveWaypointAction
import com.mapbox.via.kit.navigation.actions.RouteOverviewCameraAction
import com.mapbox.via.kit.navigation.actions.SearchAlongRouteAction
import com.mapbox.via.kit.navigation.actions.SearchCategoryAction
import com.mapbox.via.kit.navigation.actions.SearchPlacesAction
import com.mapbox.via.kit.navigation.actions.SetDestinationAction
import com.mapbox.via.kit.navigation.actions.ShowDestinationAction
import com.mapbox.via.kit.navigation.actions.ShowRouteAlternativesAction
import com.mapbox.via.kit.navigation.actions.StartNavigationAction
import com.mapbox.via.kit.navigation.actions.StopNavigationAction
import com.mapbox.via.kit.navigation.actions.TripMemoryRecorder
import com.mapbox.via.kit.navigation.actions.ZoomInAction
import com.mapbox.via.kit.navigation.actions.ZoomOutAction
import com.mapbox.via.kit.place.NavSdkPlaceResolver
import com.mapbox.via.kit.place.PlaceDetailsStore
import com.mapbox.via.kit.search.DistantMatchCorroborator
import com.mapbox.via.kit.ui.navigation.AndroidNavSdkService
import com.mapbox.via.kit.ui.navigation.RoutePreview
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.launch

/**
 * The Navigation SDK actions the assistant can take on the app's map. Create one per app, after
 * `MapboxNavigationApp.setup`, then show the map with [attachMap] and [MapContent], and call [startTripSession] once
 * the app has location permission.
 *
 * Search and place details use the Mapbox Search SDK, drive times use the Mapbox Matrix API, and saved places are kept
 * in memory. Trip history isn't connected yet, so actions that need it report that the information isn't available.
 */
class NavigationActions(context: Context, simulateLocation: Boolean = true) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val contextHolder = ViaContextHolder()
    private val geoMemories = GeoMemoryRecorder(InMemoryGeoMemoryRepository(), scope)
    private val tripMemories = TripMemoryRecorder(geoMemories, contextHolder)

    // Records navigation starting and stopping, whether the assistant or the user started it.
    private val mapSessionStore = MapSessionStore(onGuidanceChanged = tripMemories::guidanceChanged)
    private val routePreviewStore = RoutePreviewStore()
    private val searchBoxRepository = SearchSdkSearchBoxRepository()
    private val placesRepository = SearchSdkPlacesRepository()

    // Caches place details, and gives the search actions the opening hours that "open now" searches need.
    private val placeDetailsStore = PlaceDetailsStore(placesRepository)

    private val tripSessionControl = SwitchableTripSessionControl(simulateLocation)

    internal val service = AndroidNavSdkService(
        mapContentController = MapContentController(),
        mapSessionStore = mapSessionStore,
        routePreviewStore = routePreviewStore,
        simulatedLocation = NoSimulatedLocation,
        searchBoxRepository = searchBoxRepository,
        tripSessionControl = tripSessionControl,
    )

    private val deviceLocation = AndroidLocationProvider(context.applicationContext)

    init {
        // Keep the state the actions read in step with the map session and the user's location. The Navigation SDK's
        // location comes first, so a simulated location replaces the device's.
        NavigationContextSync(mapSessionStore, contextHolder, scope = scope)
        LocationContextSync(
            provider = object : ViaLocationProvider {
                override fun observeLocation(): Flow<ViaPoint> =
                    if (tripSessionControl.simulating.value) emptyFlow() else deviceLocation.observeLocation()
            },
            holder = contextHolder,
            navSdk = service,
            scope = scope,
        )
    }

    private val guidanceVoice = GuidanceVoice(context.applicationContext)

    // Ends guidance on arrival, as the iOS sample does, so the map returns to free drive.
    private val arrival = object : ArrivalObserver {
        override fun onFinalDestinationArrival(routeProgress: RouteProgress) {
            scope.launch { service.stopNavigation() }
        }

        override fun onNextRouteLegStart(routeLegProgress: RouteLegProgress) = Unit

        override fun onWaypointArrival(routeProgress: RouteProgress) = Unit
    }

    init {
        MapboxNavigationApp.registerObserver(
            object : MapboxNavigationObserver {
                override fun onAttached(mapboxNavigation: MapboxNavigation) =
                    mapboxNavigation.registerArrivalObserver(arrival)

                override fun onDetached(mapboxNavigation: MapboxNavigation) =
                    mapboxNavigation.unregisterArrivalObserver(arrival)
            },
        )
    }

    private val destinationCommitter = DestinationCommitter(
        mapSessionStore = mapSessionStore,
        placeDetailsStore = placeDetailsStore,
        searchBoxRepository = searchBoxRepository,
        backgroundScope = scope,
        continuity = TripContinuitySync(ConversationContinuityWriter.NoOp, scope),
    )

    private val searchMemories = SearchMemoryRecorder.NoOp
    private val homeWorkPlaces = InMemoryHomeWorkPlacesRepository()
    private val placeResolver = NavSdkPlaceResolver(service)
    private val mapMarkerEventSource = MapMarkerEventSource.Empty
    private val matrixRepository = MapboxJavaMatrixRepository()

    // Keeps a single far-off match when nothing closer was found. Checking that it plausibly answers the query takes a
    // language model, which the sample SDK doesn't provide.
    private val distantMatchCorroborator = DistantMatchCorroborator { _, _ -> true }
    private val continuity = ConversationContinuityWriter.NoOp

    /**
     * Every Navigation SDK action except switching routes, which the Android navigation service doesn't support yet,
     * plus the home and work address and place details actions. Pass the ones the assistant can take to
     * [liveDirector].
     */
    val actions: List<ViaAction<*>> = listOf(
        AddMapMarkersAction(service, mapSessionStore, contextHolder),
        AddWaypointAction(service, contextHolder, mapSessionStore, tripMemories),
        ClearMapMarkersAction(service, mapSessionStore),
        FocusSearchResultAction(contextHolder, mapSessionStore, mapMarkerEventSource),
        GetHomeAddressAction(homeWorkPlaces, contextHolder),
        GetNextManeuverAction(service),
        GetRouteSummaryAction(service),
        GetSearchResultsAction(contextHolder, mapSessionStore),
        GetTrafficAheadAction(service),
        GetUserLocationAction(service),
        GetWorkAddressAction(homeWorkPlaces, contextHolder),
        RecenterCameraAction(service, mapSessionStore),
        RemoveWaypointAction(service, mapSessionStore),
        RouteOverviewCameraAction(service),
        SearchAlongRouteAction(
            service,
            contextHolder,
            mapSessionStore,
            mapMarkerEventSource,
            searchMemories,
            continuity,
            placeDetailsStore,
        ),
        SearchCategoryAction(
            service,
            contextHolder,
            mapSessionStore,
            mapMarkerEventSource,
            matrixRepository,
            searchMemories,
            continuity,
            placeDetailsStore,
        ),
        SearchPlacesAction(
            service,
            contextHolder,
            mapSessionStore,
            mapMarkerEventSource,
            matrixRepository,
            searchMemories,
            continuity,
            searchBoxRepository = searchBoxRepository,
            distantMatchCorroborator = distantMatchCorroborator,
            openingHours = placeDetailsStore,
        ),
        PlaceDetailsBatchAction(placesRepository, contextHolder),
        SetDestinationAction(
            service,
            contextHolder,
            mapSessionStore,
            routePreviewStore,
            destinationCommitter,
            tripMemories,
            homeWorkPlaces,
        ),
        NavigateToAction(service, contextHolder, mapSessionStore, destinationCommitter, tripMemories, homeWorkPlaces),
        SetHomeAddressAction(homeWorkPlaces, geoMemories, placeResolver, contextHolder),
        SetWorkAddressAction(homeWorkPlaces, geoMemories, placeResolver, contextHolder),
        ShowDestinationAction(service),
        ShowRouteAlternativesAction(service),
        DismissPreviewAction(service, mapSessionStore),
        StartNavigationAction(service, mapSessionStore, routePreviewStore),
        StopNavigationAction(service, mapSessionStore),
        ZoomInAction(service),
        ZoomOutAction(service),
    )

    /** A [LiveDirector] that lets the assistant call exactly [actions], such as some of [NavigationActions.actions]. */
    fun liveDirector(actions: List<ViaAction<*>>): LiveDirector = LiveDirector(ViaActionRegistry(actions), contextHolder)

    /** The next turn while guidance is active. */
    val maneuver: StateFlow<ViaManeuver?> get() = service.maneuver

    /** Remaining time and distance while guidance is active. */
    val guidanceProgress: StateFlow<GuidanceProgress?> get() = service.guidanceProgress

    /** The destination and estimates of the previewed or active route. */
    val routePreview: StateFlow<RoutePreview?> get() = service.routePreview

    /** True while the Navigation SDK is in active guidance. */
    val isNavigating: StateFlow<Boolean> get() = service.isNavigating

    /** The user's location, simulated or not. */
    val userLocation: Flow<ViaPoint?> get() = service.userLocation

    /** Messages for the user when an action can't run, such as when there's no location yet. */
    val userMessages: Flow<String> get() = service.userMessages

    /** Whether the location is simulated, starting at [SIMULATED_ORIGIN]. */
    val simulatingLocation: StateFlow<Boolean> get() = tripSessionControl.simulating

    /** Starts the Navigation SDK trip session, and so the location updates. Call it once location permission is granted. */
    fun startTripSession() {
        tripSessionRequested = true
        service.ensureTripSessionStarted()
        guidanceVoice.start()
    }

    @Volatile
    private var tripSessionRequested = false

    /** Switches between the simulated and the device location, restarting the trip session if it's running. */
    fun setLocationSimulation(simulate: Boolean) {
        if (simulate == tripSessionControl.simulating.value) return
        if (!tripSessionRequested) {
            tripSessionControl.setSimulating(simulate)
            return
        }
        service.stopTripSession()
        tripSessionControl.setSimulating(simulate)
        service.ensureTripSessionStarted()
    }

    /** Ends active guidance, as the user's end button does. */
    suspend fun stopNavigation(): Result<Unit> = service.stopNavigation()

    /** Gives the actions the map to move and draw on; pass null when the map goes away. */
    fun attachMap(map: MapboxMap?) {
        service.attachMap(map)
    }

    /** Draws the route, the destination, the agent's markers, and search pins. Call it inside the map's content. */
    @Composable
    fun MapboxMapScope.MapContent() {
        NavigationMapContent(service)
    }
}
