package org.jellyfin.androidtv.ui.discover

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID

internal data class DiscoverResult(
    val title: String,
    val description: String,
    val items: List<BaseItemDto>,
    val reasons: Map<UUID, String> = emptyMap(),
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
            query(discoverSeedRequest(userId, kind, favourites).copy(fields = intelligenceFields)).filter { it.type == kind.itemKind }.distinctBy { it.id }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE Discover profile seed unavailable")
            emptyList()
        }

    suspend fun load(userId: UUID, kind: DiscoverKind, section: DiscoverSection, mood: DiscoverMood, favouritesOnly: Boolean = false): DiscoverResult =
        when (section) {
            DiscoverSection.FOR_YOU -> personalised(userId, kind, favouritesOnly)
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

    private suspend fun optional(request: GetItemsRequest): List<BaseItemDto> =
        try {
            query(request)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE Intelligence optional catalogue query unavailable")
            emptyList()
        }

    // Recent completed episodes teach the model about ongoing series, not only fully watched shows.
    private suspend fun recentlyWatchedSeries(userId: UUID): List<BaseItemDto> {
        val ids = optional(GetItemsRequest(
            userId = userId, recursive = true, includeItemTypes = setOf(BaseItemKind.EPISODE),
            filters = setOf(ItemFilter.IS_PLAYED), sortBy = setOf(ItemSortBy.DATE_PLAYED),
            sortOrder = setOf(SortOrder.DESCENDING), enableUserData = true,
            limit = 48, enableTotalRecordCount = false,
        )).mapNotNull { it.seriesId }.distinct().take(DISCOVER_SEED_LIMIT)
        if (ids.isEmpty()) return emptyList()
        val series = optional(GetItemsRequest(
            userId = userId, ids = ids.toSet(), recursive = true,
            includeItemTypes = setOf(BaseItemKind.SERIES), fields = intelligenceFields,
            enableUserData = true, limit = DISCOVER_SEED_LIMIT, enableTotalRecordCount = false,
        )).associateBy { it.id }
        return ids.mapNotNull { series[it] }
    }

    private suspend fun personalised(userId: UUID, kind: DiscoverKind, favouritesOnly: Boolean): DiscoverResult = coroutineScope {
        val recentRequest = async { if (favouritesOnly) emptyList() else seeds(userId, kind, false) }
        val favouriteRequest = async { seeds(userId, kind, true) }
        val episodeRequest = async {
            if (!favouritesOnly && kind == DiscoverKind.SHOWS) recentlyWatchedSeries(userId) else emptyList()
        }
        val recent = (episodeRequest.await() + recentRequest.await()).distinctBy { it.id }
        val favourites = favouriteRequest.await()
        val weighted = favourites.mapIndexed { i, item -> TasteSeed(tasteTitle(item), 4.0 - i.coerceAtMost(12) * 0.08) } +
            recent.mapIndexed { i, item -> TasteSeed(tasteTitle(item), 2.5 - i.coerceAtMost(12) * 0.08) }
        val genres = rankedGenres(
            recent.map { GenreSignal(it.genres.orEmpty().toList(), 2) } +
                favourites.map { GenreSignal(it.genres.orEmpty().toList(), 4) }
        )
        recommendations(userId, kind, weighted, genres, if (favouritesOnly) "Inspired by your favourites" else "Picked for you")
    }

    suspend fun related(userId: UUID, id: UUID): DiscoverResult {
        val seed = query(GetItemsRequest(
            userId = userId, ids = setOf(id), recursive = true,
            includeItemTypes = setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES),
            fields = intelligenceFields, enableUserData = true, limit = 1,
        )).firstOrNull { it.id == id }
            ?: return DiscoverResult("More like this", "This title is not available in your catalogue.", emptyList())
        val kind = if (seed.type == BaseItemKind.SERIES) DiscoverKind.SHOWS else DiscoverKind.MOVIES
        return recommendations(userId, kind, listOf(TasteSeed(tasteTitle(seed), 1.0)),
            seed.genres.orEmpty().toList(), "More like " + seed.name.orEmpty(), fallback = false)
    }

    private suspend fun recommendations(
        userId: UUID, kind: DiscoverKind, seeds: List<TasteSeed>, genres: List<String>, title: String,
        fallback: Boolean = true,
    ): DiscoverResult = coroutineScope {
        // Bounded broad sample plus the top two genres, fetched concurrently. Never scan the whole catalogue.
        val broad = async {
            query(discoverRequest(userId, kind, DiscoverSection.FOR_YOU).copy(fields = intelligenceFields, limit = 80))
        }
        val targeted = genres.take(2).map { genre ->
            async {
                optional(discoverRequest(userId, kind, DiscoverSection.FOR_YOU, genre)
                    .copy(fields = intelligenceFields, limit = 60))
            }
        }
        val excluded = seeds.map { it.title.id }.toSet()
        val candidates = (broad.await() + targeted.flatMap { it.await() })
            .filter {
                it.type == kind.itemKind && !it.name.isNullOrBlank() && it.id !in excluded &&
                    it.userData?.played != true && it.userData?.isFavorite != true &&
                    (it.userData?.playbackPositionTicks ?: 0L) <= 0L
            }.distinctBy { it.id }
        val byId = candidates.associateBy { it.id }
        val ranked = rankTaste(seeds, candidates.map(::tasteTitle)).take(DISCOVER_LIMIT)
        if (ranked.isNotEmpty()) {
            DiscoverResult(title, "REDVUE Intelligence · Matches from your catalogue",
                ranked.mapNotNull { byId[it.id] }, ranked.associate { it.id to it.reason })
        } else if (fallback) {
            DiscoverResult("Explore something new", "Not enough matching history yet · Browse your catalogue",
                candidates.take(DISCOVER_LIMIT))
        } else {
            DiscoverResult(title, "No unwatched titles with shared metadata found.", emptyList())
        }
    }
}
