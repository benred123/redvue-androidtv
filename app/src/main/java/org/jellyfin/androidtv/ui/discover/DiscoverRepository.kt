package org.jellyfin.androidtv.ui.discover

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID

internal data class DiscoverResult(
    val title: String,
    val description: String,
    val items: List<BaseItemDto>,
)

internal class DiscoverRepository(private val api: ApiClient) {
    private suspend fun query(request: GetItemsRequest): List<BaseItemDto> =
        withContext(Dispatchers.IO) { api.itemsApi.getItems(request).content.items }

    // Query only the signed-in user's catalogue, and only a bounded page per rail.
    private suspend fun candidates(
        userId: UUID,
        kind: DiscoverKind,
        section: DiscoverSection,
        genre: String? = null,
    ): List<BaseItemDto> = query(discoverRequest(userId, kind, section, genre))
        .filter { it.type == kind.itemKind && !it.name.isNullOrBlank() && it.userData?.played != true }
        .distinctBy { it.id }

    private suspend fun seeds(userId: UUID, kind: DiscoverKind, favourites: Boolean): List<BaseItemDto> =
        try {
            query(discoverSeedRequest(userId, kind, favourites)).filter { it.type == kind.itemKind }.distinctBy { it.id }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE Discover profile seed unavailable")
            emptyList()
        }

    suspend fun load(userId: UUID, kind: DiscoverKind, section: DiscoverSection, mood: DiscoverMood): DiscoverResult =
        when (section) {
            DiscoverSection.FOR_YOU -> personalised(userId, kind)
            DiscoverSection.RECENT -> DiscoverResult(
                "New arrivals", "Unwatched titles recently added to your catalogue",
                candidates(userId, kind, section),
            )
            DiscoverSection.RATED -> DiscoverResult(
                "Top rated", "Highest community ratings among unwatched titles in your catalogue",
                candidates(userId, kind, section).filter { (it.communityRating ?: 0f) > 0f },
            )
            DiscoverSection.MOODS -> DiscoverResult(
                mood.label, "Explore unwatched ${mood.genre.lowercase()} titles",
                candidates(userId, kind, section, mood.genre),
            )
            DiscoverSection.SHUFFLE -> DiscoverResult(
                "Surprise me", "A fresh selection of unwatched titles. Shuffle again whenever you like.",
                candidates(userId, kind, section),
            )
        }

    private suspend fun personalised(userId: UUID, kind: DiscoverKind): DiscoverResult = coroutineScope {
        val recentRequest = async { seeds(userId, kind, false) }
        val favouriteRequest = async { seeds(userId, kind, true) }
        val recent = recentRequest.await()
        val favourites = favouriteRequest.await()
        val ranked = rankedGenres(
            recent.map { GenreSignal(it.genres.orEmpty().toList(), 2) } +
                favourites.map { GenreSignal(it.genres.orEmpty().toList(), 3) }
        )
        // Prefer the user's strongest genre, try the runner-up if no titles match.
        // Do not claim similarity or personalisation in the cold-start fallback.
        val alreadyWatched = recent.map { it.id }.toSet()
        for (genre in ranked.take(2)) {
            val matches = candidates(userId, kind, DiscoverSection.FOR_YOU, genre).filterNot { it.id in alreadyWatched }
            if (matches.isNotEmpty()) return@coroutineScope DiscoverResult(
                "Because you enjoy $genre",
                "Inspired by your recent viewing and favourites",
                matches,
            )
        }
        DiscoverResult(
            "Explore something new",
            "Watch or favourite titles to build your personal recommendations",
            candidates(userId, kind, DiscoverSection.FOR_YOU).filterNot { it.id in alreadyWatched },
        )
    }
}
