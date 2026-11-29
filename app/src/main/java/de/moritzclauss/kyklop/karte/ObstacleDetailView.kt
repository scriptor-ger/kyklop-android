// Shows an obstacle detected by the robot together with its photo, as a bottom sheet (iOS: sheet with medium
// and large detents).
// iOS counterpart: Karte/ObstacleDetailView.swift.

package de.moritzclauss.kyklop.karte

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import de.moritzclauss.kyklop.R
import de.moritzclauss.kyklop.main.EmptyState
import de.moritzclauss.kyklop.main.RobotConfiguration
import de.moritzclauss.kyklop.main.ValetudoClient
import de.moritzclauss.kyklop.main.runCatchingNonCancellation
import de.moritzclauss.kyklop.reinigung.formatPercent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Loading state of the obstacle photo. */
private sealed interface PhotoPhase {
    data object Loading : PhotoPhase
    data class Loaded(val image: ImageBitmap) : PhotoPhase
    data object Unavailable : PhotoPhase
}

/** Shows the obstacle photo if the robot provides one, otherwise a placeholder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ObstacleDetailView(
    obstacle: MapScene.Obstacle,
    configuration: RobotConfiguration,
    /** Whether the robot can provide obstacle photos. */
    supportsImages: Boolean,
    onDismiss: () -> Unit,
) {
    var phase by remember { mutableStateOf<PhotoPhase>(PhotoPhase.Loading) }
    val title = obstacle.label ?: stringResource(R.string.map_obstacle_title)

    LaunchedEffect(obstacle.imageID) {
        val id = obstacle.imageID
        if (!supportsImages || id == null) {
            phase = PhotoPhase.Unavailable
            return@LaunchedEffect
        }
        phase = PhotoPhase.Loading
        val image = runCatchingNonCancellation {
            val data = ValetudoClient().obstacleImage(id, configuration)
            withContext(Dispatchers.Default) { decodeObstaclePhoto(data)?.asImageBitmap() }
        }
        phase = image?.let { PhotoPhase.Loaded(it) } ?: PhotoPhase.Unavailable
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                IconButton(onClick = onDismiss) {
                    Icon(painterResource(R.drawable.ic_close), contentDescription = stringResource(R.string.common_close))
                }
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 240.dp), contentAlignment = Alignment.Center) {
                when (val current = phase) {
                    PhotoPhase.Loading -> CircularProgressIndicator()
                    is PhotoPhase.Loaded -> Image(
                        bitmap = current.image,
                        contentDescription = stringResource(R.string.map_obstacle_photo),
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)),
                    )
                    PhotoPhase.Unavailable -> EmptyState(
                        title = stringResource(R.string.map_obstacle_noPhoto_title),
                        icon = R.drawable.ic_no_photography,
                        message = stringResource(R.string.map_obstacle_noPhoto_description),
                        modifier = Modifier.heightIn(max = 320.dp),
                    )
                }
            }
            obstacle.confidence?.let {
                Text(
                    stringResource(R.string.map_obstacle_confidence, formatPercent(it)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                )
            }
        }
    }
}

/** Largest edge length of a decoded obstacle photo; Valetudo delivers much smaller images. */
private const val MAX_PHOTO_SIDE = 2048

/**
 * Decodes the photo from the robot at no more than [MAX_PHOTO_SIDE] pixels per edge, so a faulty or
 * manipulated image with huge dimensions cannot crash the app by exhausting memory.
 */
internal fun decodeObstaclePhoto(data: ByteArray): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sampleSize = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sampleSize > MAX_PHOTO_SIDE) sampleSize *= 2
    return BitmapFactory.decodeByteArray(data, 0, data.size, BitmapFactory.Options().apply { inSampleSize = sampleSize })
}
