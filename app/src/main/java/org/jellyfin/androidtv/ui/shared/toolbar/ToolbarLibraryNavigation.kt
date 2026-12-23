package org.jellyfin.androidtv.ui.shared.toolbar

import org.jellyfin.sdk.model.api.CollectionType

internal fun isToolbarLibrary(type: CollectionType?): Boolean =
    type in setOf(CollectionType.MOVIES, CollectionType.TVSHOWS, CollectionType.LIVETV)

internal fun toolbarLibraryOrder(type: CollectionType?): Int = when (type) {
    CollectionType.MOVIES -> 0
    CollectionType.TVSHOWS -> 1
    CollectionType.LIVETV -> 2
    else -> 3
}

internal fun toolbarLibraryLabel(type: CollectionType?, name: String?, multiple: Boolean): String {
    // Preserve identifiable destinations where a server exposes multiple libraries.
    if (multiple && type != CollectionType.LIVETV && !name.isNullOrBlank()) return name
    return when (type) {
        CollectionType.MOVIES -> "Movies"
        CollectionType.TVSHOWS -> "Shows"
        CollectionType.LIVETV -> "Channels"
        else -> name.orEmpty()
    }
}
