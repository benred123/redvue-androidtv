package org.jellyfin.androidtv.ui.discover

import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFields
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.util.Locale
import java.util.UUID

internal const val DISCOVER_LIMIT = 36
internal const val DISCOVER_SEED_LIMIT = 12

internal enum class DiscoverKind(val label: String, val itemKind: BaseItemKind) {
    MOVIES("Movies", BaseItemKind.MOVIE),
    SHOWS("Shows", BaseItemKind.SERIES),
}

internal enum class DiscoverSection(val label: String) {
    FOR_YOU("For you"),
    RECENT("New arrivals"),
    RATED("Top rated"),
    MOODS("Moods"),
    SHUFFLE("Surprise me"),
}

internal enum class DiscoverMood(val label: String, val genre: String) {
    ACTION("Action", "Action"),
    COMEDY("Laugh", "Comedy"),
    THRILLER("Thrilling", "Thriller"),
    SCIENCE_FICTION("Sci-fi", "Science Fiction"),
    FANTASY("Fantasy", "Fantasy"),
    DRAMA("Drama", "Drama"),
    FAMILY("Family", "Family"),
}

internal fun discoverSeedRequest(userId: UUID, kind: DiscoverKind, favourites: Boolean): GetItemsRequest =
    GetItemsRequest(
        userId = userId,
        includeItemTypes = setOf(kind.itemKind),
        recursive = true,
        collapseBoxSetItems = false,
        filters = setOf(if (favourites) ItemFilter.IS_FAVORITE else ItemFilter.IS_PLAYED),
        sortBy = setOf(if (favourites) ItemSortBy.DATE_CREATED else ItemSortBy.DATE_PLAYED),
        sortOrder = setOf(SortOrder.DESCENDING),
        fields = ItemRepository.browseFields,
        enableUserData = true,
        imageTypeLimit = 1,
        limit = DISCOVER_SEED_LIMIT,
        enableTotalRecordCount = false,
    )

internal fun discoverRequest(
    userId: UUID,
    kind: DiscoverKind,
    section: DiscoverSection,
    genre: String? = null,
): GetItemsRequest =
    GetItemsRequest(
        userId = userId,
        includeItemTypes = setOf(kind.itemKind),
        recursive = true,
        collapseBoxSetItems = false,
        filters = setOf(ItemFilter.IS_UNPLAYED),
        genres = genre?.takeIf { it.isNotBlank() }?.let { setOf(it) },
        sortBy = setOf(when (section) {
            DiscoverSection.RECENT -> ItemSortBy.DATE_CREATED
            DiscoverSection.RATED -> ItemSortBy.COMMUNITY_RATING
            DiscoverSection.FOR_YOU, DiscoverSection.MOODS, DiscoverSection.SHUFFLE -> ItemSortBy.RANDOM
        }),
        sortOrder = setOf(SortOrder.DESCENDING),
        fields = ItemRepository.browseFields,
        enableUserData = true,
        imageTypeLimit = 1,
        limit = DISCOVER_LIMIT,
        enableTotalRecordCount = false,
    )

// A transparent, small, deterministic affinity model. No external tracking.
internal data class GenreSignal(val genres: List<String>, val weight: Int)

internal fun rankedGenres(signals: List<GenreSignal>): List<String> {
    val scores = mutableMapOf<String, Pair<String, Int>>()
    for (signal in signals) {
        if (signal.weight <= 0) continue
        val genres = signal.genres.map { it.trim() }.filter { it.isNotEmpty() }
            .distinctBy { it.lowercase(Locale.ROOT) }
        for (genre in genres) {
            val key = genre.lowercase(Locale.ROOT)
            val previous = scores[key]
            scores[key] = (previous?.first ?: genre) to ((previous?.second ?: 0) + signal.weight)
        }
    }
    return scores.entries.sortedWith(compareByDescending<Map.Entry<String, Pair<String, Int>>> { it.value.second }
        .thenBy { it.key }).map { it.value.first }
}

internal val intelligenceFields = ItemRepository.browseFields + setOf(ItemFields.PEOPLE, ItemFields.TAGS)
