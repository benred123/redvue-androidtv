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
    var featured by remember(api) { mutableStateOf<BaseItemDto?>(null) }
    LaunchedEffect(api) {
        try {
            val result = api.itemsApi.getItems(GetItemsRequest(
                includeItemTypes = setOf(BaseItemKind.MOVIE),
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
    val movie = featured ?: return
    val backdrop = movie.itemBackdropImages.firstOrNull() ?: return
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
            Text(movie.name.orEmpty(), color = Color.White, fontSize = 27.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val metadata = listOfNotNull(movie.productionYear?.toString(), movie.genres?.firstOrNull(), movie.officialRating).joinToString(" · ")
            if (metadata.isNotBlank()) Text(metadata, color = Color(0xFFCCCCCC), fontSize = 12.sp, maxLines = 1)
            movie.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { playback.retrieveAndPlay(movie.id, false, context) }) { Text("Play") }
                Button(onClick = { navigation.navigate(Destinations.itemDetails(movie.id)) }) { Text("More Info") }
            }
        }
    }
}
