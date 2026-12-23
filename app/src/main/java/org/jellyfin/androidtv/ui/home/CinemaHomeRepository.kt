package org.jellyfin.androidtv.ui.home

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.jellyfin.androidtv.ui.discover.DiscoverKind
import org.jellyfin.androidtv.ui.discover.DiscoverMood
import org.jellyfin.androidtv.ui.discover.DiscoverRepository
import org.jellyfin.androidtv.ui.discover.DiscoverSection
import org.jellyfin.androidtv.ui.discover.discoverRequest
import org.jellyfin.androidtv.util.apiclient.itemBackdropImages
import org.jellyfin.androidtv.util.apiclient.itemImages
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import timber.log.Timber
import java.util.UUID

internal const val CINEMA_SLIDE_LIMIT = 5

// Avoid stretching portrait posters across the screen.
internal fun cinemaArtwork(item: BaseItemDto) =
    item.itemBackdropImages.firstOrNull() ?: item.itemImages[ImageType.THUMB]

internal fun cinemaSlides(movies: List<BaseItemDto>, shows: List<BaseItemDto>): List<BaseItemDto> {
    fun eligible(items: List<BaseItemDto>, kind: BaseItemKind) = items.filter {
        it.type == kind && !it.name.isNullOrBlank() && it.userData?.played != true && cinemaArtwork(it) != null
    }.distinctBy { it.id }.sortedByDescending { it.itemBackdropImages.isNotEmpty() }

    val films = eligible(movies, BaseItemKind.MOVIE)
    val series = eligible(shows, BaseItemKind.SERIES)
    return buildList {
        for (i in 0 until maxOf(films.size, series.size)) {
            films.getOrNull(i)?.let { add(it) }
            series.getOrNull(i)?.let { add(it) }
        }
    }.distinctBy { it.id }.take(CINEMA_SLIDE_LIMIT)
}

internal fun cinemaNextIndex(index: Int, count: Int, delta: Int): Int =
    if (count <= 0) 0 else Math.floorMod(index + delta, count)

internal class CinemaHomeRepository(private val api: ApiClient) {
    private val discover = DiscoverRepository(api)

    suspend fun load(userId: UUID): List<BaseItemDto> = coroutineScope {
        val films = async { candidates(userId, DiscoverKind.MOVIES) }
        val shows = async { candidates(userId, DiscoverKind.SHOWS) }
        cinemaSlides(films.await(), shows.await())
    }

    private suspend fun candidates(userId: UUID, kind: DiscoverKind): List<BaseItemDto> {
        // Reuse the existing profile-affinity logic; no new tracking or metadata provider.
        val personal = safely {
            withTimeoutOrNull(12_000L) {
                discover.load(userId, kind, DiscoverSection.FOR_YOU, DiscoverMood.ACTION).items
            }.orEmpty()
        }
        if (personal.count { cinemaArtwork(it) != null } >= 3) return personal

        val backup = safely {
            withTimeoutOrNull(8_000L) {
                withContext(Dispatchers.IO) {
                    api.itemsApi.getItems(discoverRequest(userId, kind, DiscoverSection.RECENT)).content.items
                }
            }.orEmpty()
        }
        return (personal + backup).distinctBy { it.id }
    }

    private suspend fun safely(block: suspend () -> List<BaseItemDto>): List<BaseItemDto> =
        try {
            block()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE Cinema catalogue request failed")
            emptyList()
        }
}
