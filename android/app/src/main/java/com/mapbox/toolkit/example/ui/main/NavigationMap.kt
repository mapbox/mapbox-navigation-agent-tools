package com.mapbox.toolkit.example.ui.main

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import com.mapbox.bindgen.Value
import com.mapbox.maps.Style
import com.mapbox.maps.extension.compose.MapEffect
import com.mapbox.maps.extension.compose.MapboxMap
import com.mapbox.toolkit.navigation.NavigationActions

/**
 * The map the assistant's navigation actions move and draw on: the Mapbox Standard style, the user's location, the
 * route, and the assistant's pins. The Navigation SDK drives it directly, as on iOS.
 */
@Composable
fun NavigationMap(actions: NavigationActions, modifier: Modifier = Modifier) {
    val lightPreset = if (isSystemInDarkTheme()) "night" else "day"
    MapboxMap(modifier = modifier) {
        with(actions) { MapContent() }
        MapEffect(lightPreset) { mapView ->
            mapView.mapboxMap.loadStyle(Style.STANDARD) { style ->
                style.setStyleImportConfigProperty(BASEMAP_IMPORT_ID, "lightPreset", Value.valueOf(lightPreset))
            }
            actions.attachMap(mapView.mapboxMap)
        }
    }
    DisposableEffect(Unit) {
        onDispose { actions.attachMap(null) }
    }
}

private const val BASEMAP_IMPORT_ID = "basemap"
