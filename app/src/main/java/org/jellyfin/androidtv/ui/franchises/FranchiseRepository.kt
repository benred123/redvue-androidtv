package org.jellyfin.androidtv.ui.franchises

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jellyfin.sdk.api.client.ApiClient
import org.jellyfin.sdk.api.client.extensions.itemsApi
import org.jellyfin.sdk.model.api.BaseItemDto
import timber.log.Timber
import java.util.UUID

internal data class FranchiseResult(val movies: List<BaseItemDto>, val incomplete: Boolean)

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
