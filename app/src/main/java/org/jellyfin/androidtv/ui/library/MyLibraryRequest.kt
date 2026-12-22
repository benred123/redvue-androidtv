package org.jellyfin.androidtv.ui.library

import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import org.jellyfin.sdk.model.api.SortOrder
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.util.UUID

internal const val LIBRARY_PAGE_SIZE = 48

internal enum class MyLibrarySection(
    val title: String,
    val itemTypes: Set<BaseItemKind>,
    val emptyMessage: String,
    val description: String,
) {
    MOVIES("Movies", setOf(BaseItemKind.MOVIE), "Mark a movie as a favourite to see it here.", "Favourite movies"),
    SHOWS("Shows", setOf(BaseItemKind.SERIES), "Mark a show as a favourite to see it here.", "Favourite shows"),
    WATCHLIST("Watchlist", setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES), "Favourite something you haven't finished watching to add it here.", "Unwatched favourites"),
    COLLECTIONS("Saved collections", setOf(BaseItemKind.BOX_SET), "Favourite a collection in Jellyfin to see it here.", "Favourite collections"),
}

internal fun myLibraryRequest(userId: UUID, section: MyLibrarySection, page: Int): GetItemsRequest {
    require(page >= 0)
    val filters = if (section == MyLibrarySection.WATCHLIST)
        setOf(ItemFilter.IS_FAVORITE, ItemFilter.IS_UNPLAYED)
    else setOf(ItemFilter.IS_FAVORITE)

    return GetItemsRequest(
        userId = userId,
        includeItemTypes = section.itemTypes,
        filters = filters,
        recursive = true,
        collapseBoxSetItems = false,
        sortBy = setOf(ItemSortBy.SORT_NAME),
        sortOrder = setOf(SortOrder.ASCENDING),
        fields = ItemRepository.browseFields,
        imageTypeLimit = 1,
        enableTotalRecordCount = true,
        startIndex = page * LIBRARY_PAGE_SIZE,
        limit = LIBRARY_PAGE_SIZE,
    )
}
