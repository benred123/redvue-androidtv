package org.jellyfin.androidtv.ui.home

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImagePainter
import coil3.compose.rememberAsyncImagePainter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import android.widget.Toast
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import org.koin.compose.koinInject

@Composable
internal fun RedvueFeaturedBanner() {
    val api = koinInject<ApiClient>()
    val navigation = koinInject<NavigationRepository>()
    val playback = koinInject<PlaybackHelper>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var launching by remember { mutableStateOf(false) }
    var featured by remember(api) { mutableStateOf<BaseItemDto?>(null) }
    LaunchedEffect(api) {
        try {
            val result = api.itemsApi.getItems(GetItemsRequest(
                includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
                recursive = true,
                sortBy = setOf(ItemSortBy.RANDOM),
                sortOrder = setOf(SortOrder.DESCENDING),
                fields = ItemRepository.browseFields,
                imageTypeLimit = 1,
                limit = 24,
            )).content
            featured = result.items.firstOrNull { !it.name.isNullOrBlank() && it.itemBackdropImages.isNotEmpty() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // The home rows remain usable if discovery is unavailable.
        }
    }
    val media = featured ?: return
    val backdrop = media.itemBackdropImages.firstOrNull() ?: return
    val painter = rememberAsyncImagePainter(backdrop.getUrl(api, maxWidth = 1280))
    val state by painter.state.collectAsState()
    if (state !is AsyncImagePainter.State.Success) return

    BoxWithConstraints(Modifier.fillMaxWidth().height(210.dp).background(Color(0xFF090909))) {
        Image(
            painter = painter,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.75f),
        )
        Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
            0f to Color(0xFF090909),
            0.34f to Color(0xFF090909),
            0.66f to Color(0xAA090909),
            1f to Color.Transparent,
        )))
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent,
            0.75f to Color.Transparent,
            1f to Color(0xFF090909),
        )))
        Column(
            modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(0.55f).padding(horizontal = 32.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Text("FEATURED ON REDVUE", color = Color(0xFFE50914), fontSize = 11.sp, fontWeight = FontWeight.Bold)
            Text(media.name.orEmpty(), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val metadata = listOfNotNull(media.productionYear?.toString(), media.genres?.firstOrNull(), media.officialRating).joinToString(" · ")
            if (metadata.isNotBlank()) Text(metadata, color = Color(0xFFCCCCCC), fontSize = 12.sp, maxLines = 1)
            media.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (!launching) {
                        if (media.type != BaseItemKind.SERIES) {
                            playback.retrieveAndPlay(media.id, false, context)
                        } else {
                            launching = true
                            scope.launch {
                                try {
                                    val next = api.tvShowsApi.getNextUp(
                                        seriesId = media.id,
                                        fields = ItemRepository.itemFields,
                                        limit = 1,
                                    ).content.items.firstOrNull()
                                    val episode = next ?: api.tvShowsApi.getEpisodes(
                                        seriesId = media.id,
                                        isMissing = false,
                                        sortBy = ItemSortBy.SORT_NAME,
                                        limit = 1,
                                        fields = ItemRepository.itemFields,
                                    ).content.items.firstOrNull()
                                    if (episode != null) playback.retrieveAndPlay(episode.id, false, context)
                                    else navigation.navigate(Destinations.itemDetails(media.id))
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    Toast.makeText(context, "Unable to load episode. Try More Info.", Toast.LENGTH_SHORT).show()
                                } finally {
                                    launching = false
                                }
                            }
                        }
                    }
                }) { Text(if (launching) "Loading…" else "Play") }
                Button(onClick = { navigation.navigate(Destinations.itemDetails(media.id)) }) { Text("More Info") }
            }
        }
    }
}
