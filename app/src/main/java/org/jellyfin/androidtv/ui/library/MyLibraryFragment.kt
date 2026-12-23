package org.jellyfin.androidtv.ui.library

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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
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
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import org.koin.android.ext.android.inject
import timber.log.Timber
import java.util.UUID

class MyLibraryFragment : Fragment() {
    private val api by inject<ApiClient>()
    private val userRepository by inject<UserRepository>()
    private val navigation by inject<NavigationRepository>()
    private val resumeEpoch = MutableStateFlow(0)

    override fun onResume() {
        super.onResume()
        resumeEpoch.value += 1
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?) = content {
        val user by userRepository.currentUser.collectAsState()
        val epoch by resumeEpoch.collectAsState()

        Column(Modifier.fillMaxSize().background(Color(0xFF090909))) {
            MainToolbar(MainToolbarActiveButton.MyLibrary)
            val userId = user?.id
            if (userId != null) {
                key(userId) {
                    MyLibraryContent(userId, epoch, api, onRecommendations = {
                        navigation.navigate(Destinations.favouriteRecommendations)
                    }) { item ->
                        if (item.type == BaseItemKind.BOX_SET)
                            navigation.navigate(Destinations.collectionBrowser(item))
                        else navigation.navigate(Destinations.itemDetails(item.id))
                    }
                }
            } else {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("Sign in to view My Library.", color = Color.White)
                }
            }
        }
    }
}

@Composable
private fun MyLibraryContent(
    userId: UUID,
    epoch: Int,
    api: ApiClient,
    onRecommendations: () -> Unit,
    onOpen: (BaseItemDto) -> Unit,
) {
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    var refresh by remember { mutableIntStateOf(0) }
    val section = MyLibrarySection.entries[selectedTab]
    val tabFocus = remember { FocusRequester() }

    // Never retain another section's or user's items, including after a failed request.
    var results by remember(userId, section, page) { mutableStateOf<List<BaseItemDto>>(emptyList()) }
    var total by remember(userId, section, page) { mutableIntStateOf(0) }
    var loading by remember(userId, section, page) { mutableStateOf(true) }
    var failed by remember(userId, section, page) { mutableStateOf(false) }

    LaunchedEffect(userId, section, page, refresh, epoch) {
        if (epoch == 0) return@LaunchedEffect
        loading = true
        failed = false
        try {
            val response = withContext(Dispatchers.IO) {
                api.itemsApi.getItems(myLibraryRequest(userId, section, page)).content
            }
            results = response.items.distinctBy { it.id }
            total = response.totalRecordCount
            // A deletion or favourite removal may have made the current page disappear.
            if (results.isEmpty() && page > 0) {
                page -= 1
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE My Library request failed")
            failed = true
        } finally {
            loading = false
        }
    }

    LaunchedEffect(Unit) { tabFocus.requestFocus() }

    Column(Modifier.fillMaxSize().padding(horizontal = 36.dp)) {
        Text("My Library", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 12.dp).focusRestorer().focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            MyLibrarySection.entries.forEachIndexed { index, tab ->
                Button(
                    onClick = {
                        if (index != selectedTab) {
                            selectedTab = index
                            page = 0
                        }
                    },
                    modifier = if (index == selectedTab) Modifier.focusRequester(tabFocus) else Modifier,
                    colors = if (index == selectedTab) ButtonDefaults.colors(
                        containerColor = JellyfinTheme.colorScheme.buttonActive,
                        contentColor = JellyfinTheme.colorScheme.onButtonActive,
                    ) else ButtonDefaults.colors(),
                ) { Text(tab.title) }
            }
            Spacer(Modifier.weight(1f))
            Button(onClick = { refresh += 1 }) { Text("Refresh") }
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val status = when {
                loading -> "${section.description} · Loading…"
                failed -> "${section.description} · Couldn't refresh. Try Refresh."
                else -> "${section.description} · $total"
            }
            Text(status, color = Color(0xFFBBBBBB), fontSize = 14.sp, modifier = Modifier.weight(1f))
            Button(onClick = onRecommendations, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)) {
                Text("Inspired by favourites")
            }
            if (page > 0 || total > LIBRARY_PAGE_SIZE) {
                Button(
                    onClick = { if (page > 0) page -= 1 },
                    enabled = page > 0 && !loading,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text("Previous") }
                Text("Page ${page + 1}", color = Color.White, fontSize = 12.sp)
                Button(
                    onClick = { page += 1 },
                    enabled = !loading && !failed && (page + 1) * LIBRARY_PAGE_SIZE < total,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                ) { Text("Next") }
            }
        }
        if (results.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    when {
                        loading -> "Loading your library…"
                        failed -> "Unable to load My Library. Select Refresh to try again."
                        else -> section.emptyMessage
                    },
                    color = Color.White,
                    fontSize = 16.sp,
                )
            }
        } else {
            key(section, page) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 134.dp),
                    modifier = Modifier.fillMaxSize().focusRestorer().focusGroup(),
                    contentPadding = PaddingValues(bottom = 28.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    items(results, key = { it.id.toString() }) { item ->
                        LibraryPoster(item, api, onClick = { onOpen(item) })
                    }
                }
            }
        }
    }
}

@Composable
internal fun LibraryPoster(item: BaseItemDto, api: ApiClient, showWatched: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    val poster = item.itemImages[ImageType.PRIMARY]
    val title = item.name?.takeIf { it.isNotBlank() } ?: "Untitled"
    ButtonBase(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = shape,
        colors = ButtonDefaults.colors(containerColor = Color(0xFF181818)),
    ) {
        Column(Modifier.fillMaxWidth().padding(3.dp)) {
            Box(
                Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).background(Color(0xFF252525)),
                contentAlignment = Alignment.Center,
            ) {
                Text(title, Modifier.padding(8.dp), color = Color.White, maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (poster != null) {
                    AsyncImage(
                        model = poster.getUrl(api, maxWidth = 400),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                }
                if (showWatched && item.userData?.played == true) {
                    Text("WATCHED", modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                        .clip(RoundedCornerShape(4.dp)).background(Color(0xFFB40810)).padding(horizontal = 6.dp, vertical = 4.dp),
                        color = Color.White, fontSize = 10.sp)
                }
            }
            Text(
                if (showWatched && item.productionYear != null) "$title (${item.productionYear})" else title,
                modifier = Modifier.padding(horizontal = 5.dp, vertical = 6.dp),
                fontSize = 13.sp,
                minLines = 2,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}
