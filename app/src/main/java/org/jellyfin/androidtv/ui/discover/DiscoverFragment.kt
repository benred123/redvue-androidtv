package org.jellyfin.androidtv.ui.discover

import android.os.Bundle
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusRestorer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.fragment.app.Fragment
import androidx.fragment.compose.content
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.ui.base.JellyfinTheme
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.util.Locale
import java.util.UUID

class DiscoverFragment : Fragment() {
    private val api by inject<ApiClient>()
    private val userRepository by inject<UserRepository>()
    private val navigation by inject<NavigationRepository>()
    private val repository by lazy { DiscoverRepository(api) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val user by userRepository.currentUser.collectAsState()
        Column(Modifier.fillMaxSize().background(Color(0xFF090909))) {
            MainToolbar(MainToolbarActiveButton.Discover)
            val userId = user?.id
            if (userId != null) key(userId) {
                DiscoverContent(userId, repository, api,
                    favouritesOnly = arguments?.getBoolean("IntelligenceFavourites") == true,
                    relatedId = arguments?.getString("IntelligenceRelated")?.let(UUID::fromString)) { navigation.navigate(Destinations.itemDetails(it.id)) }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Sign in to discover your catalogue.", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun DiscoverChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Button(
        modifier = modifier,
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = ButtonDefaults.colors(
            containerColor = if (selected) JellyfinTheme.colorScheme.buttonActive else JellyfinTheme.colorScheme.button,
            contentColor = if (selected) JellyfinTheme.colorScheme.onButtonActive else JellyfinTheme.colorScheme.onButton,
            focusedContainerColor = Color(0xFFF4F4F4),
            focusedContentColor = Color(0xFF101010),
        ),
    ) { Text(text) }
}

@Composable
private fun DiscoverContent(
    userId: UUID,
    repository: DiscoverRepository,
    api: ApiClient,
    favouritesOnly: Boolean = false,
    relatedId: UUID? = null,
    onOpen: (BaseItemDto) -> Unit,
) {
    var kindIndex by rememberSaveable { mutableIntStateOf(0) }
    var sectionIndex by rememberSaveable { mutableIntStateOf(0) }
    var moodIndex by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    val kind = DiscoverKind.entries[kindIndex]
    val section = DiscoverSection.entries[sectionIndex]
    val mood = DiscoverMood.entries[moodIndex]
    val tabFocus = remember { FocusRequester() }

    // A switched profile, section, or mood must not show the previous results.
    var result by remember(userId, kind, section, mood) { mutableStateOf<DiscoverResult?>(null) }
    var loading by remember(userId, kind, section, mood) { mutableStateOf(true) }
    var failed by remember(userId, kind, section, mood) { mutableStateOf(false) }
    LaunchedEffect(userId, kind, section, mood, refresh) {
        loading = true
        failed = false
        try {
            result = if (relatedId != null) repository.related(userId, relatedId)
                else repository.load(userId, kind, section, mood, favouritesOnly)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE Discover request failed")
            failed = true
        } finally {
            loading = false
        }
    }
    LaunchedEffect(Unit) { tabFocus.requestFocus() }

    Column(Modifier.fillMaxSize().padding(horizontal = 36.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 10.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(if (relatedId != null || favouritesOnly) "REDVUE Intelligence" else "Discover", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text(when {
                    relatedId != null -> "Recommendations based on this title"
                    favouritesOnly -> "Discover titles based on your favourites"
                    else -> "Find something worth watching"
                }, color = Color(0xFFAEAEAE), fontSize = 13.sp)
            }
            if (relatedId == null) DiscoverKind.entries.forEachIndexed { index, type ->
                DiscoverChip(type.label, index == kindIndex, { kindIndex = index })
            }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).focusRestorer().focusGroup()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (relatedId == null && !favouritesOnly) DiscoverSection.entries.forEachIndexed { index, tab ->
                DiscoverChip(tab.label, sectionIndex == index, { sectionIndex = index },
                    modifier = if (sectionIndex == index) Modifier.focusRequester(tabFocus) else Modifier)
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { if (!loading) refresh += 1 },
                modifier = if (relatedId != null || favouritesOnly) Modifier.focusRequester(tabFocus) else Modifier,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                Text(if (section == DiscoverSection.SHUFFLE) "Shuffle again" else "Refresh")
            }
        }
        if (section == DiscoverSection.MOODS) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp).focusRestorer().focusGroup()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
            ) {
                DiscoverMood.entries.forEachIndexed { index, option ->
                    DiscoverChip(option.label, moodIndex == index, { moodIndex = index })
                }
            }
        }

        val current = result
        if (current == null || current.items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(when {
                    loading -> "Finding titles in your catalogue…"
                    failed -> "Couldn't load Discover. Try Refresh."
                    else -> if (relatedId != null || favouritesOnly) "No matching titles found. Try Refresh." else "No matching unwatched titles. Try another category."
                }, color = Color.White, fontSize = 16.sp)
            }
        } else {
            Row(Modifier.fillMaxWidth().padding(bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(current.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
                    Text(if (loading) "Refreshing…" else if (failed) "Refresh failed · showing previous results" else current.description,
                        color = Color(0xFFB8B8B8), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Text("${current.items.size} picks", color = Color(0xFFB8B8B8), fontSize = 12.sp)
            }
            // Keep the hero and cards in one TV-friendly vertical scroll container.
            key(userId, kind, section, mood, refresh) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(132.dp),
                    modifier = Modifier.fillMaxSize().focusRestorer().focusGroup(),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    val featured = current.items.firstOrNull { it.itemBackdropImages.isNotEmpty() } ?: current.items.first()
                    item(key = "hero", span = { GridItemSpan(maxLineSpan) }) {
                        DiscoverHero(featured, api, current.reasons[featured.id], onOpen = { onOpen(featured) })
                    }
                    items(current.items.filterNot { it.id == featured.id }, key = { it.id.toString() }) { item ->
                        DiscoverPoster(item, api, current.reasons[item.id], onOpen = { onOpen(item) })
                    }
                }
            }
        }
    }
}

private fun discoverMetadata(item: BaseItemDto): String =
    listOfNotNull(
        item.productionYear?.toString(),
        item.genres?.firstOrNull(),
        item.communityRating?.takeIf { it > 0f }?.let { String.format(Locale.UK, "%.1f / 10", it) },
    ).joinToString(" · ")

@Composable
private fun DiscoverHero(item: BaseItemDto, api: ApiClient, reason: String?, onOpen: () -> Unit) {
    val image = item.itemBackdropImages.firstOrNull() ?: item.itemImages[ImageType.PRIMARY]
    val shape = RoundedCornerShape(12.dp)
    ButtonBase(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = shape,
        colors = ButtonDefaults.colors(containerColor = Color(0xFF1C1418))) {
        Box(Modifier.fillMaxWidth().height(166.dp).clip(shape).background(Color(0xFF22171C))) {
            if (image != null) {
                AsyncImage(model = image.getUrl(api, maxWidth = 1200), contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.70f))
            }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                0f to Color(0xFF211419), 0.45f to Color(0xF2211419), 0.73f to Color(0x55211419), 1f to Color.Transparent,
            )))
            Column(
                Modifier.align(Alignment.CenterStart).fillMaxWidth(0.62f).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Text(reason ?: "Featured pick", color = Color(0xFFFF626A), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(item.name.orEmpty(), color = Color.White, fontSize = 25.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = discoverMetadata(item)
                if (meta.isNotBlank()) Text(meta, color = Color(0xFFDDDDDD), fontSize = 12.sp, maxLines = 1)
                item.overview?.takeIf { it.isNotBlank() }?.let {
                    Text(it, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                Text("View details  ›", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun DiscoverPoster(item: BaseItemDto, api: ApiClient, reason: String?, onOpen: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val poster = item.itemImages[ImageType.PRIMARY]
    ButtonBase(onClick = onOpen, modifier = Modifier.fillMaxWidth(), shape = shape,
        colors = ButtonDefaults.colors(containerColor = Color(0xFF181818))) {
        Column(Modifier.fillMaxWidth().padding(3.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(Color(0xFF242424)),
                contentAlignment = Alignment.Center) {
                Text(item.name.orEmpty(), modifier = Modifier.padding(8.dp), color = Color.White,
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (poster != null) {
                    AsyncImage(model = poster.getUrl(api, maxWidth = 400), contentDescription = null,
                        contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                }
                item.communityRating?.takeIf { it > 0f }?.let {
                    Text(String.format(Locale.UK, "%.1f", it),
                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp).clip(RoundedCornerShape(4.dp))
                            .background(Color(0xDD111111)).padding(horizontal = 6.dp, vertical = 3.dp),
                        color = Color(0xFFFFD272), fontSize = 11.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text(item.name.orEmpty(), modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                fontSize = 13.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis)
            item.productionYear?.let { Text(it.toString(), modifier = Modifier.padding(horizontal = 5.dp),
                color = Color(0xFFBBBBBB), fontSize = 11.sp) }
            reason?.let { Text(it, modifier = Modifier.padding(horizontal = 5.dp, vertical = 4.dp),
                color = Color(0xFFFF9298), fontSize = 11.sp, minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis) }
        }
    }
}
