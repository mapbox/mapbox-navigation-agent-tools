package com.mapbox.toolkit.example.ui.main

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.mapbox.toolkit.example.R
import com.mapbox.toolkit.navigation.NavigationActions
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private const val METERS_PER_KILOMETER = 1000.0
private const val SECONDS_PER_MINUTE = 60.0

/**
 * Turn-by-turn guidance over the map: the next instruction at the top, and the time and distance left with an End
 * button at the bottom, as in the iOS sample. Shown only during active guidance.
 */
@Composable
fun GuidanceOverlay(actions: NavigationActions, modifier: Modifier = Modifier) {
    val isNavigating by actions.isNavigating.collectAsStateWithLifecycle()
    if (!isNavigating) return
    val maneuver by actions.maneuver.collectAsStateWithLifecycle()
    val progress by actions.guidanceProgress.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()

    Box(modifier.fillMaxSize().padding(12.dp)) {
        maneuver?.let { next ->
            Card(
                modifier = Modifier.fillMaxWidth().align(Alignment.TopCenter),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                    contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                ),
            ) {
                Column(Modifier.padding(16.dp)) {
                    next.distanceRemaining?.let { meters ->
                        Text(formatDistance(meters), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                    Text(next.text, style = MaterialTheme.typography.titleMedium)
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    progress?.let { remaining ->
                        Text(
                            stringResource(
                                R.string.guidance_minutes_remaining,
                                (remaining.durationRemainingSeconds / SECONDS_PER_MINUTE).roundToInt().coerceAtLeast(1),
                            ),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(formatDistance(remaining.distanceRemainingMeters), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Button(
                    onClick = { scope.launch { actions.stopNavigation() } },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError,
                    ),
                ) {
                    Text(stringResource(R.string.guidance_end))
                }
            }
        }
    }
}

private fun formatDistance(meters: Double): String =
    if (meters >= METERS_PER_KILOMETER) {
        "%.1f km".format(meters / METERS_PER_KILOMETER)
    } else {
        "${meters.roundToInt()} m"
    }
