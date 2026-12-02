package com.mapbox.toolkit.example

import android.app.Application
import com.mapbox.common.MapboxOptions
import com.mapbox.navigation.base.options.NavigationOptions
import com.mapbox.navigation.core.lifecycle.MapboxNavigationApp
import com.mapbox.toolkit.example.settings.FirstLaunchStore
import com.mapbox.toolkit.example.settings.LocationSimulationStore
import com.mapbox.toolkit.example.settings.MapboxAccessTokenStore
import com.mapbox.toolkit.example.settings.OpenAiApiKeyStore
import com.mapbox.toolkit.example.settings.resolveMapboxAccessToken
import com.mapbox.toolkit.navigation.NavigationActions

class ToolkitApplication : Application() {
  val openAiApiKeyStore by lazy { OpenAiApiKeyStore(this) }

  val mapboxAccessTokenStore by lazy { MapboxAccessTokenStore(this) }

  val firstLaunchStore by lazy { FirstLaunchStore(this) }

  val locationSimulationStore by lazy { LocationSimulationStore(this) }

  private val navigationLock = Any()

  @Volatile
  private var navigationInitialized = false

  /**
   * Navigation SDK actions; only valid after [ensureNavigationInitialized] succeeds and the stored location mode is
   * read, so the first trip session starts in that mode.
   */
  val navigationActions: NavigationActions by lazy {
    check(navigationInitialized) { "Call ensureNavigationInitialized before using navigationActions" }
    val simulate = checkNotNull(locationSimulationStore.simulate.value) { "The location mode isn't read yet" }
    NavigationActions(this, simulateLocation = simulate)
  }

  fun isNavigationInitialized(): Boolean = navigationInitialized

  /** Sets up the Navigation SDK once a non-blank Mapbox access token is available. */
  fun ensureNavigationInitialized(accessToken: String): Boolean {
    if (accessToken.isBlank()) return false
    if (navigationInitialized) return true
    synchronized(navigationLock) {
      if (navigationInitialized) return true
      // The map, the Navigation SDK, and the Search SDK all read the token from here.
      MapboxOptions.accessToken = accessToken
      // The main screen attaches its activity, so navigation runs while the activity is created.
      MapboxNavigationApp.setup(NavigationOptions.Builder(this).build())
      navigationInitialized = true
      return true
    }
  }

  fun peekMapboxAccessToken(): String =
    resolveMapboxAccessToken(mapboxAccessTokenStore.accessToken.value)
}
