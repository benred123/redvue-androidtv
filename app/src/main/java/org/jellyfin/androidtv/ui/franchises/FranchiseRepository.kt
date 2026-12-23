package org.jellyfin.androidtv.ui.franchises

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import timber.log.Timber
import java.util.UUID

internal data class FranchiseResult(val movies: List<BaseItemDto>, val incomplete: Boolean, val progressStale: Boolean = false)

internal class FranchiseRepository(private val api: ApiClient) {
    private val requests = Semaphore(3)

    suspend fun cover(userId: UUID, franchise: Franchise): BaseItemDto? = requests.withPermit {
        try {
            val items = withContext(Dispatchers.IO) {
                api.itemsApi.getItems(franchiseRequest(userId, franchise.coverTerm, limit = 40)).content.items
            }
            franchise.select(items).firstOrNull()
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE franchise cover unavailable")
            null
        }
    }

    suspend fun load(userId: UUID, franchise: Franchise): FranchiseResult = coroutineScope {
        // Search only the selected franchise. Do not enumerate the entire Gelato catalogue.
        val results = franchise.searchTerms.distinct().map { term ->
            async { search(userId, term) }
        }.awaitAll()
        FranchiseResult(
            movies = franchise.select(results.flatMap { it.movies }.distinctBy { it.id }),
            incomplete = results.any { it.incomplete },
        )
    }

    // Refresh only the already matched titles when the user returns from a film.
    // Keep the last known progress if the server is temporarily unavailable.
    suspend fun refreshProgress(userId: UUID, previous: FranchiseResult): FranchiseResult {
        if (previous.movies.isEmpty()) return previous
        return try {
            val items = withContext(Dispatchers.IO) {
                api.itemsApi.getItems(GetItemsRequest(
                    userId = userId,
                    ids = previous.movies.map { it.id }.toSet(),
                    enableUserData = true,
                    limit = previous.movies.size,
                )).content.items.associateBy { it.id }
            }
            previous.copy(
                movies = previous.movies.map { movie ->
                    val updated = items[movie.id]?.userData
                    if (updated != null) movie.copy(userData = updated) else movie
                },
                progressStale = previous.movies.any { items[it.id]?.userData?.played == null },
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE collection progress refresh failed")
            previous.copy(progressStale = true)
        }
    }

    // Jellyfin is free to return IDs in a different order. Rebuild the queue
    // from the requested sequence, and never launch a partial queue silently.
    suspend fun marathonItems(userId: UUID, ids: List<UUID>): List<BaseItemDto> {
        if (ids.isEmpty()) return emptyList()
        val byId = withContext(Dispatchers.IO) {
            api.itemsApi.getItems(GetItemsRequest(
                userId = userId, ids = ids.toSet(), fields = ItemRepository.itemFields,
                enableUserData = true, limit = ids.size,
            )).content.items.filter { it.type == BaseItemKind.MOVIE }.associateBy { it.id }
        }
        return ids.mapNotNull(byId::get)
    }

    private suspend fun search(userId: UUID, term: String): FranchiseResult = requests.withPermit {
        val items = mutableListOf<BaseItemDto>()
        var offset = 0
        try {
            // Bound each individual query so a broad title search cannot consume
            // the entire server catalogue. Surface incomplete results explicitly.
            repeat(4) {
                val result = withContext(Dispatchers.IO) {
                    api.itemsApi.getItems(franchiseRequest(userId, term, startIndex = offset)).content
                }
                items.addAll(result.items)
                offset += result.items.size
                if (result.items.isEmpty() || offset >= result.totalRecordCount || result.items.size < FRANCHISE_QUERY_LIMIT) {
                    return@withPermit FranchiseResult(items, false)
                }
            }
            FranchiseResult(items, true)
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            Timber.w(error, "REDVUE franchise search failed")
            FranchiseResult(items, true)
        }
    }
}
