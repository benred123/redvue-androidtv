package org.jellyfin.androidtv.ui.franchises

import android.os.Bundle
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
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
import org.jellyfin.androidtv.auth.repository.UserRepository
import org.jellyfin.androidtv.data.repository.UserViewsRepository
import org.jellyfin.androidtv.ui.base.Text
import org.jellyfin.androidtv.ui.base.button.Button
import org.jellyfin.androidtv.ui.base.button.ButtonBase
import org.jellyfin.androidtv.ui.base.button.ButtonDefaults
import org.jellyfin.androidtv.ui.library.LibraryPoster
import org.jellyfin.androidtv.ui.navigation.Destinations
import org.jellyfin.androidtv.ui.navigation.NavigationRepository
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbar
import org.jellyfin.androidtv.ui.shared.toolbar.MainToolbarActiveButton
import org.jellyfin.androidtv.util.apiclient.getUrl
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.CollectionType
import org.jellyfin.sdk.model.api.ImageType
import org.koin.android.ext.android.inject
import java.util.UUID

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
                Text("Franchises", color = Color(0xFFBBBBBB), fontSize = 14.sp)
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
                    first.requestFocus()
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

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val user by userRepository.currentUser.collectAsState()
        val franchise = remember { franchises.firstOrNull { it.id == arguments?.getString(EXTRA_FRANCHISE) } }
        Column(Modifier.fillMaxSize().background(Color(0xFF090909))) {
            MainToolbar(MainToolbarActiveButton.None)
            val userId = user?.id
            if (userId != null && franchise != null) {
                key(userId, franchise.id) {
                    FranchiseDetails(userId, franchise, repository, api) { item ->
                        navigation.navigate(Destinations.itemDetails(item.id))
                    }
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
    onOpen: (BaseItemDto) -> Unit,
) {
    var refresh by remember { mutableIntStateOf(0) }
    var result by remember(userId, franchise.id) { mutableStateOf<FranchiseResult?>(null) }
    var loading by remember { mutableStateOf(true) }
    val first = remember { FocusRequester() }

    LaunchedEffect(userId, franchise.id, refresh) {
        loading = true
        try {
            val next = repository.load(userId, franchise)
            // A partial network failure must not replace a previously successful collection.
            result = if (next.incomplete && result != null && result!!.movies.isNotEmpty())
                result!!.copy(incomplete = true)
            else next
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
                    else -> "${result?.movies?.size ?: 0} matched · Release order"
                }
                Text(status, color = Color(0xFFBBBBBB), fontSize = 14.sp)
            }
            Button(onClick = { if (!loading) refresh += 1 }, modifier = Modifier.focusRequester(first)) { Text("Refresh") }
        }
        val movies = result?.movies.orEmpty()
        if (movies.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(when {
                    loading -> "Loading collection…"
                    result?.incomplete == true -> "Couldn't finish searching. Select Refresh to try again."
                    else -> "No matching films found in your Jellyfin movie catalogue."
                }, color = Color.White, fontSize = 16.sp)
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Adaptive(134.dp),
                modifier = Modifier.fillMaxSize().focusRestorer().focusGroup(),
                contentPadding = PaddingValues(bottom = 28.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(movies, key = { it.id.toString() }) { item ->
                    LibraryPoster(item, api, onClick = { onOpen(item) })
                }
            }
        }
    }
}
