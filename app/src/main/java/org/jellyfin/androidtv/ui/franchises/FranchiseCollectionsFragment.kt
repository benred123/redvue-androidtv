package org.jellyfin.androidtv.ui.franchises

import android.app.AlertDialog
import android.os.Bundle
import android.widget.Toast
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.compose.foundation.background
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import kotlinx.coroutines.flow.MutableStateFlow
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
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import coil3.compose.AsyncImage
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.library.LibraryPoster
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.playback.PlaybackLauncher
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.koin.android.ext.android.inject
import java.util.UUID
import timber.log.Timber

class FranchiseCollectionsFragment : Fragment() {
    private val api by inject<ApiClient>()
    private val userRepository by inject<UserRepository>()
    private val viewsRepository by inject<UserViewsRepository>()
    private val navigation by inject<NavigationRepository>()
    private val repository by lazy { FranchiseRepository(api) }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val user by userRepository.currentUser.collectAsState()
        val views by viewsRepository.views.collectAsState(initial = emptyList())
        Column(Modifier.fillMaxSize().background(Color(0xFF090909))) {
            MainToolbar(MainToolbarActiveButton.Collections)
            val userId = user?.id
            if (userId == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Sign in to browse collections.", color = Color.White)
                }
            } else key(userId) {
                FranchiseDirectory(userId, repository, api, views.filter { it.collectionType == CollectionType.BOXSETS },
                    onOpen = { navigation.navigate(Destinations.franchise(it.id)) },
                    onServerCollection = { navigation.navigate(Destinations.libraryBrowser(it)) },
                )
            }
        }
    }
}

@Composable
private fun FranchiseDirectory(
    userId: UUID,
    repository: FranchiseRepository,
    api: ApiClient,
    serverCollections: List<BaseItemDto>,
    onOpen: (Franchise) -> Unit,
    onServerCollection: (BaseItemDto) -> Unit,
) {
    val first = remember { FocusRequester() }
    var initialFocusRequested by remember { mutableStateOf(false) }
    // Cache cover lookups, including missing results, for the active view/user.
    val covers = remember(userId) { mutableStateMapOf<String, BaseItemDto?>() }
    Column(Modifier.fillMaxSize().padding(horizontal = 36.dp)) {
        Row(
            Modifier.fillMaxWidth().padding(bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(Modifier.weight(1f)) {
                Text("Collections", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("${franchises.size} franchises", color = Color(0xFFBBBBBB), fontSize = 14.sp)
            }
            serverCollections.forEach { view ->
                Button(onClick = { onServerCollection(view) }) {
                    Text(if (serverCollections.size == 1) "Jellyfin collections" else view.name.orEmpty().ifBlank { "Jellyfin collections" })
                }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Adaptive(195.dp),
            modifier = Modifier.fillMaxSize().focusRestorer().focusGroup(),
            contentPadding = PaddingValues(bottom = 24.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            items(franchises, key = { it.id }) { franchise ->
                LaunchedEffect(userId, franchise.id) {
                    if (!covers.containsKey(franchise.id)) covers[franchise.id] = repository.cover(userId, franchise)
                }
                FranchiseCard(
                    franchise, covers[franchise.id], api,
                    modifier = if (franchise == franchises.first()) Modifier.focusRequester(first) else Modifier,
                    onClick = { onOpen(franchise) },
                )
                if (franchise == franchises.first()) LaunchedEffect(Unit) {
                    // A lazy grid item now exists and can receive focus.
                    if (!initialFocusRequested) {
                        first.requestFocus()
                        initialFocusRequested = true
                    }
                }
            }
        }
    }
}

@Composable
private fun FranchiseCard(
    franchise: Franchise,
    cover: BaseItemDto?,
    api: ApiClient,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    val poster = cover?.itemImages?.get(ImageType.PRIMARY)
    ButtonBase(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        colors = ButtonDefaults.colors(containerColor = Color(0xFF221C1F)),
    ) {
        Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).padding(3.dp).clip(shape).background(Color(0xFF251B20))) {
            if (poster != null) {
                AsyncImage(
                    model = poster.getUrl(api, maxWidth = 400),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.54f),
                )
            }
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                0f to Color(0xFF30171D), 0.45f to Color(0xED181219), 1f to Color(0x20181219),
            )))
            Text(
                franchise.name,
                modifier = Modifier.align(Alignment.CenterStart).fillMaxWidth(0.78f).padding(12.dp),
                color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                maxLines = 3, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

class FranchiseDetailFragment : Fragment() {
    companion object {
        const val EXTRA_FRANCHISE = "redvue_franchise_id"
    }
    private val api by inject<ApiClient>()
    private val userRepository by inject<UserRepository>()
    private val navigation by inject<NavigationRepository>()
    private val repository by lazy { FranchiseRepository(api) }
    private val resumeEpoch = MutableStateFlow(0)
    private val playbackLauncher by inject<PlaybackLauncher>()
    private var marathonJob: Job? = null

    private fun launchMarathon(userId: UUID, ordered: List<BaseItemDto>, storyOrder: Boolean, progressFresh: Boolean) {
        if (marathonJob?.isActive == true || ordered.isEmpty()) return
        val all = marathonQueue(ordered, false)
        val unwatched = if (progressFresh) marathonQueue(ordered, true) else emptyList()
        val unknown = all.count { it.userData?.played == null }
        val order = if (storyOrder) "story order" else "release order"
        val choices = buildList {
            add("Play all ${all.size} films from the beginning" +
                if (unknown > 0) " ($unknown unknown)" else "")
            if (unwatched.isNotEmpty()) add("Play ${unwatched.size} confirmed unwatched films")
        }.toTypedArray()
        AlertDialog.Builder(requireContext())
            .setTitle("Marathon · $order")
            .setItems(choices) { _, index ->
                if (marathonJob?.isActive != true && view != null && isAdded) {
                    val queue = if (index == 0) all else unwatched
                    Toast.makeText(requireContext(), "Preparing ${queue.size} films…", Toast.LENGTH_SHORT).show()
                    marathonJob = viewLifecycleOwner.lifecycleScope.launch {
                        try {
                            val movies = repository.marathonItems(userId, queue.map { it.id })
                            if (userRepository.currentUser.value?.id != userId) return@launch
                            if (movies.size != queue.size || movies.isEmpty() ||
                                (index != 0 && movies.any { it.userData?.played != false })) {
                                Toast.makeText(requireContext(), "Catalogue or watch status changed. Refresh the collection.", Toast.LENGTH_LONG).show()
                                return@launch
                            }
                            val startMs = if (index == 0) 0 else
                                ((movies.first().userData?.playbackPositionTicks ?: 0L) / 10_000L)
                                    .coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
                            playbackLauncher.launch(requireContext(), movies, position = startMs)
                        } catch (error: CancellationException) {
                            throw error
                        } catch (error: Exception) {
                            Timber.w(error, "REDVUE marathon unavailable")
                            Toast.makeText(requireContext(), "Couldn't prepare the marathon. Try Refresh.", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        resumeEpoch.value += 1
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val user by userRepository.currentUser.collectAsState()
        val epoch by resumeEpoch.collectAsState()
        val franchise = remember { franchises.firstOrNull { it.id == arguments?.getString(EXTRA_FRANCHISE) } }
        Column(Modifier.fillMaxSize().background(Color(0xFF090909))) {
            MainToolbar(MainToolbarActiveButton.None)
            val userId = user?.id
            if (userId != null && franchise != null) {
                key(userId, franchise.id) {
                    FranchiseDetails(userId, franchise, repository, api, epoch,
                        onMarathon = { movies, story, fresh -> launchMarathon(userId, movies, story, fresh) },
                        onOpen = { item -> navigation.navigate(Destinations.itemDetails(item.id)) },
                    )
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Collection unavailable. Return to Collections.", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun FranchiseDetails(
    userId: UUID,
    franchise: Franchise,
    repository: FranchiseRepository,
    api: ApiClient,
    resumeEpoch: Int,
    onMarathon: (List<BaseItemDto>, Boolean, Boolean) -> Unit,
    onOpen: (BaseItemDto) -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    var lastLoadedRefresh by remember { mutableIntStateOf(-1) }
    var storyOrder by rememberSaveable { mutableStateOf(false) }
    var unwatchedOnly by rememberSaveable { mutableStateOf(false) }
    var result by remember(userId, franchise.id) { mutableStateOf<FranchiseResult?>(null) }
    var loading by remember { mutableStateOf(true) }
    val first = remember { FocusRequester() }

    LaunchedEffect(userId, franchise.id, refresh, resumeEpoch) {
        loading = true
        try {
            val previous = result
            if (previous != null && lastLoadedRefresh == refresh && !previous.incomplete && previous.movies.isNotEmpty()) {
                result = repository.refreshProgress(userId, previous)
            } else {
                val next = repository.load(userId, franchise)
                // A partial network failure must not replace a previously successful collection.
                result = if (next.incomplete && previous != null && previous.movies.isNotEmpty())
                    previous.copy(incomplete = true, progressStale = true)
                else next
                lastLoadedRefresh = refresh
            }
        } finally {
            loading = false
        }
    }
    LaunchedEffect(Unit) { first.requestFocus() }
    Column(Modifier.fillMaxSize().padding(horizontal = 36.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(franchise.name, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                val status = when {
                    loading -> "Checking your Jellyfin catalogue…"
                    result?.incomplete == true -> "${result?.movies?.size ?: 0} matched · Some searches incomplete. Try Refresh."
                    result?.progressStale == true -> "Watch progress not refreshed. Try Refresh."
                    else -> "${result?.movies?.size ?: 0} movies in your catalogue"
                }
                Text(status, color = Color(0xFFBBBBBB), fontSize = 14.sp)
            }
            Button(onClick = { if (!loading) refresh += 1 }, modifier = Modifier.focusRequester(first)) { Text("Refresh") }
        }
        val movies = result?.movies.orEmpty()
        val ordered = remember(movies, storyOrder, franchise) { franchise.select(movies, storyOrder) }
        val progress = collectionProgress(movies.map { it.userData?.played })
        val nextUnwatched = ordered.firstOrNull { it.userData?.played == false }
        val visible = if (unwatchedOnly) ordered.filter { it.userData?.played == false } else ordered
        if (movies.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        val progressLabel = if (progress.known == 0) "Watch progress unavailable"
                            else "${progress.watched}/${progress.total} watched · ${(progress.fraction * 100).toInt()}%" +
                                (if (progress.known < progress.total) " · ${progress.total - progress.known} unknown" else "")
                        Text(progressLabel, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                        Box(Modifier.fillMaxWidth().padding(top = 6.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF343434))) {
                            Box(Modifier.fillMaxWidth(progress.fraction).fillMaxHeight().background(Color(0xFFE50914)))
                        }
                    }
                    if (franchise.storyOrder.isNotEmpty()) {
                        Button(onClick = { storyOrder = !storyOrder }) {
                            Text(if (storyOrder) "Story order" else "Release order")
                        }
                    }
                    Button(onClick = { unwatchedOnly = !unwatchedOnly }) {
                        Text(if (unwatchedOnly) "Unwatched only" else "All movies")
                    }
                    if (nextUnwatched != null) {
                        Button(onClick = { onOpen(nextUnwatched) }) { Text("Next unwatched") }
                    }
                }
            }
        }
        if (movies.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(when {
                    loading -> "Loading collection…"
                    result?.incomplete == true -> "Couldn't finish searching. Select Refresh to try again."
                    else -> "No matching films found in your Jellyfin movie catalogue."
                }, color = Color.White, fontSize = 16.sp)
            }
        } else if (visible.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (progress.known == progress.total) "All movies watched!" else "No confirmed unwatched movies.", color = Color.White)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(134.dp),
                modifier = Modifier.fillMaxSize().focusRestorer().focusGroup(),
                contentPadding = PaddingValues(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "universe-hero", span = { GridItemSpan(maxLineSpan) }) {
                    UniverseHero(franchise, ordered, nextUnwatched, api,
                        canMarathon = !loading && result?.incomplete != true,
                        onMarathon = { onMarathon(ordered, storyOrder, result?.progressStale != true) },
                        onOpen = onOpen,
                    )
                }
                items(visible, key = { it.id.toString() }) { item ->
                    LibraryPoster(item, api, showWatched = true, onClick = { onOpen(item) })
                }
            }
        }
    }
}


@Composable
private fun UniverseHero(
    franchise: Franchise,
    ordered: List<BaseItemDto>,
    next: BaseItemDto?,
    api: ApiClient,
    canMarathon: Boolean,
    onMarathon: () -> Unit,
    onOpen: (BaseItemDto) -> Unit,
) {
    val feature = next ?: ordered.firstOrNull() ?: return
    val image = feature.itemBackdropImages.firstOrNull() ?: feature.itemImages[ImageType.PRIMARY]
    val shape = RoundedCornerShape(12.dp)
    val runtimeMinutes = ordered.sumOf { (it.runTimeTicks ?: 0L) / 600_000_000L }
    val knownRuntime = ordered.count { (it.runTimeTicks ?: 0L) > 0L }
    Box(Modifier.fillMaxWidth().height(146.dp).clip(shape).background(Color(0xFF24171C))) {
        if (image != null) {
            AsyncImage(model = image.getUrl(api, maxWidth = 1200), contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().fillMaxWidth(0.65f))
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to Color(0xFF24171C), 0.46f to Color(0xF224171C),
            0.75f to Color(0x5524171C), 1f to Color.Transparent,
        )))
        Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(0.72f).padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(if (next != null) "NEXT IN YOUR MARATHON" else franchise.name,
                color = Color(0xFFFF747B), fontSize = 11.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(feature.name.orEmpty(), color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            val duration = if (knownRuntime == ordered.size && runtimeMinutes > 0)
                " · ${runtimeMinutes / 60}h ${runtimeMinutes % 60}m total" else ""
            Text("${ordered.size} films$duration", color = Color(0xFFDDDDDD), fontSize = 12.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onOpen(feature) }) { Text(if (next != null) "Next film" else "View film") }
                if (canMarathon) ButtonBase(onClick = onMarathon,
                    colors = ButtonDefaults.colors(containerColor = Color(0xFFE50914))) {
                    Text("Start marathon", modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp))
                }
            }
        }
    }
}
