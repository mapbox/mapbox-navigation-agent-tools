package com.mapbox.toolkit.navigation

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mapbox.common.location.Location
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.MapboxMapScope
import com.mapbox.maps.extension.compose.annotation.generated.PointAnnotationGroup
import com.mapbox.maps.extension.compose.annotation.generated.PolylineAnnotation
import com.mapbox.maps.extension.compose.annotation.generated.PolylineAnnotationGroup
import com.mapbox.maps.extension.compose.annotation.generated.PolylineAnnotationGroupState
import com.mapbox.maps.extension.compose.annotation.generated.PolylineAnnotationState
import com.mapbox.maps.extension.style.layers.properties.generated.IconAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.plugin.PuckBearing
import com.mapbox.maps.plugin.animation.MapAnimationOptions
import com.mapbox.maps.plugin.animation.easeTo
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.PolylineAnnotationOptions
import com.mapbox.maps.plugin.locationcomponent.createDefault2DPuck
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.viewport.data.FollowPuckViewportStateBearing
import com.mapbox.maps.plugin.viewport.data.FollowPuckViewportStateOptions
import com.mapbox.maps.plugin.viewport.viewport
import com.mapbox.navigation.core.MapboxNavigation
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.navigation.core.lifecycle.MapboxNavigationObserver
import com.mapbox.navigation.core.trip.session.LocationMatcherResult
import com.mapbox.navigation.core.trip.session.LocationObserver
import com.mapbox.navigation.ui.maps.location.NavigationLocationProvider
import com.mapbox.via.kit.navigation.DestinationMarkerPolicy
import com.mapbox.via.kit.navigation.RouteLineStyle
import com.mapbox.via.kit.ui.navigation.AndroidNavSdkService
import com.mapbox.via.kit.ui.navigation.rememberViaPinDrawer
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first

private const val INITIAL_ZOOM = 14.0
private const val UNPOSITIONED_CAMERA_MAX_ZOOM = 3.0
private const val INITIAL_CAMERA_DURATION_MS = 800L
private const val NAVIGATION_ZOOM = 16.0
private const val NAVIGATION_PITCH = 45.0
private val ROUTE_FILL = Color(0xFF3478F6)
private val ROUTE_CASING = Color(0xFF1C4FA8)

/**
 * What the navigation actions draw on the map, and the camera and puck behavior guidance needs. The service hands its
 * map moves to the map from [AndroidNavSdkService.attachMap].
 */
@Composable
internal fun MapboxMapScope.NavigationMapContent(service: AndroidNavSdkService) {
    RouteLine(service)
    DestinationPin(service)
    service.MarkerAnnotations()
    NavigationLocationPuck()
    CenterOnUserWhenReady(service)
    FollowPuckWhileNavigating(service)
}

@Composable
private fun RouteLine(service: AndroidNavSdkService) {
    val points by service.routeGeometry.collectAsStateWithLifecycle()
    val style by service.routeLineStyle.collectAsStateWithLifecycle()
    if (points.size < 2) return
    when (val lineStyle = style) {
        is RouteLineStyle.Solid -> PolylineAnnotation(
            points = points,
            polylineAnnotationState = remember(lineStyle) {
                PolylineAnnotationState().apply {
                    lineColor = ROUTE_FILL
                    lineBorderColor = ROUTE_CASING
                    lineBorderWidth = lineStyle.casingWidth
                    lineWidth = lineStyle.width
                    lineJoin = LineJoin.ROUND
                    // The Standard style's night preset darkens lines that don't emit their own light.
                    lineEmissiveStrength = 1.0
                }
            },
        )
        // Dashes of zero length with round caps draw as dots.
        is RouteLineStyle.Dotted -> PolylineAnnotationGroup(
            annotations = remember(points, lineStyle) {
                listOf(
                    PolylineAnnotationOptions()
                        .withPoints(points)
                        .withLineColor(ROUTE_FILL.toArgb())
                        .withLineWidth(lineStyle.diameter),
                )
            },
            polylineAnnotationGroupState = remember(lineStyle) {
                PolylineAnnotationGroupState().apply {
                    lineCap = LineCap.ROUND
                    lineDasharray = listOf(0.0, lineStyle.spacing / lineStyle.diameter)
                    lineEmissiveStrength = 1.0
                }
            },
        )
    }
}

/** Marks where the route ends, unless a search pin already marks that place. */
@Composable
private fun DestinationPin(service: AndroidNavSdkService) {
    val preview by service.routePreview.collectAsStateWithLifecycle()
    val searchPins by service.searchPins.collectAsStateWithLifecycle()
    val destination = preview?.destination ?: return
    if (DestinationMarkerPolicy.shouldSuppressDestinationPin(destination, searchPins)) return
    val drawer = rememberViaPinDrawer()
    PointAnnotationGroup(
        annotations = remember(destination, drawer) {
            listOf(
                PointAnnotationOptions()
                    .withPoint(Point.fromLngLat(destination.longitude, destination.latitude))
                    .withIconImage(drawer.pinBitmap(destination.category, selected = true))
                    .withIconAnchor(IconAnchor.CENTER),
            )
        },
    )
}

/** Shows the Navigation SDK's map-matched location, simulated or not, rather than the device's own. */
@Composable
private fun MapboxMapScope.NavigationLocationPuck() {
    val provider = remember { NavigationLocationProvider() }
    DisposableEffect(provider) {
        val locations = object : LocationObserver {
            override fun onNewRawLocation(rawLocation: Location) = Unit

            override fun onNewLocationMatcherResult(locationMatcherResult: LocationMatcherResult) {
                provider.changePosition(
                    locationMatcherResult.enhancedLocation,
                    locationMatcherResult.keyPoints,
                )
            }
        }
        val observer = object : MapboxNavigationObserver {
            override fun onAttached(mapboxNavigation: MapboxNavigation) {
                mapboxNavigation.registerLocationObserver(locations)
            }

            override fun onDetached(mapboxNavigation: MapboxNavigation) {
                mapboxNavigation.unregisterLocationObserver(locations)
            }
        }
        MapboxNavigationApp.registerObserver(observer)
        onDispose { MapboxNavigationApp.unregisterObserver(observer) }
    }
    MapEffect(provider) { mapView ->
        mapView.location.apply {
            setLocationProvider(provider)
            locationPuck = createDefault2DPuck(withBearing = true)
            puckBearing = PuckBearing.COURSE
            puckBearingEnabled = true
            enabled = true
        }
    }
}

/** Centers on the user when the first location arrives, unless something has already moved the camera. */
@Composable
private fun MapboxMapScope.CenterOnUserWhenReady(service: AndroidNavSdkService) {
    MapEffect(Unit) { mapView ->
        val location = service.userLocation.filterNotNull().first()
        if (mapView.mapboxMap.cameraState.zoom > UNPOSITIONED_CAMERA_MAX_ZOOM) return@MapEffect
        mapView.mapboxMap.easeTo(
            CameraOptions.Builder()
                .center(Point.fromLngLat(location.longitude, location.latitude))
                .zoom(INITIAL_ZOOM)
                .build(),
            MapAnimationOptions.Builder().duration(INITIAL_CAMERA_DURATION_MS).build(),
        )
    }
}

/** Follows the puck during guidance, and leaves the camera to the user and the assistant otherwise. */
@Composable
private fun MapboxMapScope.FollowPuckWhileNavigating(service: AndroidNavSdkService) {
    val isNavigating by service.isNavigating.collectAsStateWithLifecycle()
    MapEffect(isNavigating) { mapView ->
        if (isNavigating) {
            val followPuck = mapView.viewport.makeFollowPuckViewportState(
                FollowPuckViewportStateOptions.Builder()
                    .bearing(FollowPuckViewportStateBearing.SyncWithLocationPuck)
                    .pitch(NAVIGATION_PITCH)
                    .zoom(NAVIGATION_ZOOM)
                    .build(),
            )
            mapView.viewport.transitionTo(followPuck)
        } else {
            mapView.viewport.idle()
        }
    }
}
