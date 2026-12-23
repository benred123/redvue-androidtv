package org.jellyfin.androidtv.ui.home

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.ItemMutationRepository
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.util.PlaybackHelper
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.tvShowsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.jellyfin.sdk.model.api.ItemSortBy
import org.koin.compose.koinInject
import timber.log.Timber
import java.util.Locale
import java.util.UUID

private val CinemaBlack = Color(0xFF090909)
private const val ROTATION_MS = 12_000L

/** The Leanback rows stay mounted throughout carousel changes and deeper browsing. */
@Composable
internal fun RedvueCinemaHome(
    deepBrowsing: Boolean,
    rows: @Composable ColumnScope.() -> Unit,
) {
    val api = koinInject<ApiClient>()
    val users = koinInject<UserRepository>()
    val user by users.currentUser.collectAsState()
    val userId = user?.id
    val repository = remember(api) { CinemaHomeRepository(api) }
    var slides by remember(api, userId) { mutableStateOf<List<BaseItemDto>>(emptyList()) }
    var index by remember(api, userId) { mutableIntStateOf(0) }
    var heroFocused by remember { mutableStateOf(false) }
    var interaction by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }

    LifecycleResumeEffect(Unit) {
        resumed = true
        onPauseOrDispose { resumed = false }
    }

    LaunchedEffect(api, userId) {
        if (userId != null) {
            // An unavailable catalogue must never block ordinary Home browsing.
            slides = repository.load(userId)
            index = 0
        }
    }
    LaunchedEffect(resumed, heroFocused, deepBrowsing, busy, slides.size, interaction, index) {
        if (resumed && !heroFocused && !deepBrowsing && !busy && slides.size > 1) {
            delay(ROTATION_MS)
            index = cinemaNextIndex(index, slides.size, 1)
        }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize().background(CinemaBlack)
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown) interaction++
                false
            },
    ) {
        val media = slides.getOrNull(index)
        // Reserve enough height for the native rail header as well as its cards.
        // A slightly shorter hero still leaves space above the larger title logo.
        val railReserve = if (maxHeight < 500.dp) 180.dp else 216.dp
        val available = maxHeight - 95.dp - railReserve
        val heroHeight = minOf(maxHeight * 0.40f, 310.dp, available)
        val showHero = media != null && heroHeight >= 170.dp && !deepBrowsing
        if (showHero && media != null) {
            val context = LocalContext.current
            val image = cinemaArtwork(media)
            if (image != null) {
                // The app's shared Coil loader caches bounded-size catalogue art.
                val request = remember(api, image, context) {
                    ImageRequest.Builder(context)
                        .data(image.getUrl(api, maxWidth = 1600))
                        .crossfade(550)
                        .build()
                }
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    alignment = Alignment.Center,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(Modifier.matchParentSize().background(Brush.horizontalGradient(
                    0f to Color(0xF0090909),
                    0.28f to Color(0xC0090909),
                    0.53f to Color(0x65090909),
                    0.80f to Color(0x18090909),
                    1f to Color(0x10090909),
                )))
                Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                    0f to Color(0xBA090909),
                    0.22f to Color.Transparent,
                    0.52f to Color.Transparent,
                    0.78f to Color(0x88090909),
                    1f to CinemaBlack,
                )))
            }
        }
        Column(Modifier.fillMaxSize()) {
            MainToolbar(MainToolbarActiveButton.Home)
            // A stable slot above AndroidFragment; do not recreate watch rows when the hero folds away.
            Box(Modifier.fillMaxWidth().height(if (showHero) heroHeight else 0.dp)) {
                if (showHero && media != null && userId != null) {
                    CinemaHero(
                        media = media,
                        api = api,
                        userId = userId,
                        index = index,
                        count = slides.size,
                        compact = heroHeight < 210.dp,
                        busy = busy,
                        onBusy = { busy = it },
                        onFocus = { heroFocused = it },
                        onMove = { delta ->
                            if (!busy) {
                                interaction++
                                index = cinemaNextIndex(index, slides.size, delta)
                            }
                        },
                        onFavourite = { id, value ->
                            slides = slides.map { item ->
                                if (item.id == id) item.copy(userData = value) else item
                            }
                        },
                    )
                }
            }
            rows()
        }
    }
}

@Composable
private fun CinemaHero(
    media: BaseItemDto,
    api: ApiClient,
    userId: UUID,
    index: Int,
    count: Int,
    compact: Boolean,
    busy: Boolean,
    onBusy: (Boolean) -> Unit,
    onFocus: (Boolean) -> Unit,
    onMove: (Int) -> Unit,
    onFavourite: (UUID, org.jellyfin.sdk.model.api.UserItemDataDto) -> Unit,
) {
    val navigation = koinInject<NavigationRepository>()
    val playback = koinInject<PlaybackHelper>()
    val mutations = koinInject<ItemMutationRepository>()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val favourite = media.userData?.isFavorite == true
    val primaryColors = ButtonDefaults.colors(
        containerColor = Color.White,
        contentColor = CinemaBlack,
        focusedContainerColor = Color(0xFFE50914),
        focusedContentColor = Color.White,
    )
    val secondaryColors = ButtonDefaults.colors(
        containerColor = Color(0xBF303030),
        contentColor = Color.White,
        focusedContainerColor = Color.White,
        focusedContentColor = CinemaBlack,
    )
    // If the hero leaves composition while a request is running, it must not
    // leave the screen permanently busy or focused.
    DisposableEffect(Unit) {
        onDispose {
            onBusy(false)
            onFocus(false)
        }
    }

    Column(
        Modifier.fillMaxSize().padding(start = 48.dp, end = 48.dp, bottom = 7.dp)
            .onFocusChanged { onFocus(it.hasFocus) }.focusGroup(),
        verticalArrangement = Arrangement.Bottom,
    ) {
        Column(
            Modifier.fillMaxWidth(0.56f),
            verticalArrangement = Arrangement.spacedBy(if (compact) 3.dp else 4.dp),
        ) {
            CinemaTitle(media, api, if (compact) 65.dp else 96.dp)
            val metadata = cinemaMetadata(media)
            if (metadata.isNotBlank()) Text(metadata, color = Color(0xFFE0E0E0),
                fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            media.overview?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color(0xFFF2F2F2), fontSize = 13.sp,
                    maxLines = if (compact) 1 else 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.height(7.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                colors = primaryColors,
                onClick = {
                    if (busy) return@Button
                    onBusy(true)
                    scope.launch {
                        try {
                            if (media.type != BaseItemKind.SERIES) {
                                playback.retrieveAndPlay(media.id, false, context)
                            } else {
                                val next = api.tvShowsApi.getNextUp(
                                    userId = userId,
                                    seriesId = media.id,
                                    fields = ItemRepository.itemFields,
                                    limit = 1,
                                ).content.items.firstOrNull()
                                val episode = next ?: api.tvShowsApi.getEpisodes(
                                    userId = userId,
                                    seriesId = media.id,
                                    isMissing = false,
                                    sortBy = ItemSortBy.SORT_NAME,
                                    limit = 1,
                                    fields = ItemRepository.itemFields,
                                ).content.items.firstOrNull()
                                if (episode != null) playback.retrieveAndPlay(episode.id, false, context)
                                else navigation.navigate(Destinations.itemDetails(media.id))
                            }
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Timber.w(error, "REDVUE Cinema play request failed")
                            Toast.makeText(context, "Couldn't start playback. Try More info.", Toast.LENGTH_SHORT).show()
                        } finally {
                            onBusy(false)
                        }
                    }
                },
            ) { Text("▶  Play", fontWeight = FontWeight.Bold) }
            Button(colors = secondaryColors, onClick = { navigation.navigate(Destinations.itemDetails(media.id)) }) {
                Text("More info")
            }
            Button(
                colors = secondaryColors,
                onClick = {
                    onBusy(true)
                    scope.launch {
                        try {
                            val updated = mutations.setFavorite(media.id, !favourite)
                            onFavourite(media.id, updated)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Timber.w(error, "REDVUE Cinema favourite update failed")
                            Toast.makeText(context, "Couldn't update favourite. Try again.", Toast.LENGTH_SHORT).show()
                        } finally {
                            onBusy(false)
                        }
                    }
                },
            ) { Text(if (favourite) "♥  Saved" else "♡  Favourite") }
            if (count > 1) {
                Spacer(Modifier.weight(1f))
                CinemaArrow(previous = true, busy = busy) { onMove(-1) }
                CinemaArrow(previous = false, busy = busy) { onMove(1) }
            }
        }
        if (count > 1) {
            Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically) {
                repeat(count) { i ->
                    Box(Modifier.width(if (i == index) 20.dp else 5.dp).height(5.dp)
                        .background(if (i == index) Color.White else Color(0x88FFFFFF), RoundedCornerShape(3.dp)))
                }
            }
        }
    }
}

@Composable
private fun CinemaArrow(previous: Boolean, busy: Boolean, onClick: () -> Unit) {
    ButtonBase(
        onClick = { if (!busy) onClick() },
        modifier = Modifier.size(40.dp).semantics {
            contentDescription = if (previous) "Previous featured title" else "Next featured title"
        },
        colors = ButtonDefaults.colors(
            containerColor = Color(0x80303030),
            contentColor = Color.White,
            focusedContainerColor = Color.White,
            focusedContentColor = CinemaBlack,
        ),
    ) {
        Text(
            if (previous) "‹" else "›",
            modifier = Modifier.align(Alignment.Center),
            fontSize = 27.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun CinemaTitle(media: BaseItemDto, api: ApiClient, height: Dp) {
    val logo = media.itemImages[ImageType.LOGO]
    var loaded by remember(media.id, logo) { mutableStateOf(false) }
    Box(Modifier.fillMaxWidth().height(height), contentAlignment = Alignment.CenterStart) {
        if (!loaded) Text(
            media.name.orEmpty(), color = Color.White, fontSize = if (height < 75.dp) 27.sp else 38.sp,
            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
        if (logo != null) {
            val context = LocalContext.current
            val request = remember(api, logo, context) {
                ImageRequest.Builder(context).data(logo.getUrl(api, maxWidth = 760)).build()
            }
            key(media.id, logo) {
                AsyncImage(
                    model = request,
                    contentDescription = media.name,
                    alignment = Alignment.CenterStart,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize(),
                    onSuccess = { loaded = true },
                    onError = { loaded = false },
                )
            }
        }
    }
}

private fun cinemaMetadata(media: BaseItemDto): String = listOfNotNull(
    media.productionYear?.toString(),
    media.communityRating?.takeIf { it > 0f }?.let { "★ " + String.format(Locale.UK, "%.1f", it) },
    media.runTimeTicks?.takeIf { it > 0 }?.let { ticks ->
        val minutes = ticks / 600_000_000L
        if (minutes >= 60) "${minutes / 60}h ${minutes % 60}m" else "${minutes}m"
    },
    media.genres?.take(2)?.joinToString(" / ")?.takeIf { it.isNotBlank() },
    media.officialRating?.takeIf { it.isNotBlank() },
).joinToString("  ·  ")
