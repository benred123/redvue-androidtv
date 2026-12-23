package org.jellyfin.androidtv.ui.discover

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import org.jellyfin.sdk.model.api.ItemSortBy
import java.util.UUID

class DiscoverQueryTests : FunSpec({
    test("affinity combines profile history and favourites without repeated genres within a title") {
        rankedGenres(listOf(
            GenreSignal(listOf("Thriller", "thriller", "Crime"), 2),
            GenreSignal(listOf("Crime", "Drama"), 3),
            GenreSignal(listOf("Thriller", "Drama"), 2),
        )) shouldBe listOf("Crime", "Drama", "Thriller")
    }
    test("empty affinity has no fabricated preferences") {
        rankedGenres(emptyList()) shouldBe emptyList()
        rankedGenres(listOf(GenreSignal(listOf(" ", ""), 2))) shouldBe emptyList()
    }
    test("discovery is account-scoped and restricted to unplayed items of the selected type") {
        val userId = UUID.randomUUID()
        val request = discoverRequest(userId, DiscoverKind.SHOWS, DiscoverSection.MOODS, "Comedy")
        request.userId shouldBe userId
        request.includeItemTypes shouldBe setOf(BaseItemKind.SERIES)
        request.filters shouldBe setOf(ItemFilter.IS_UNPLAYED)
        request.genres shouldBe setOf("Comedy")
        request.limit shouldBe DISCOVER_LIMIT
        request.enableUserData shouldBe true
        request.recursive shouldBe true
        request.collapseBoxSetItems shouldBe false
    }
    test("new arrivals, ratings and shuffle use the intended server sort") {
        val userId = UUID.randomUUID()
        discoverRequest(userId, DiscoverKind.MOVIES, DiscoverSection.RECENT).sortBy shouldBe setOf(ItemSortBy.DATE_CREATED)
        discoverRequest(userId, DiscoverKind.MOVIES, DiscoverSection.RATED).sortBy shouldBe setOf(ItemSortBy.COMMUNITY_RATING)
        discoverRequest(userId, DiscoverKind.MOVIES, DiscoverSection.SHUFFLE).sortBy shouldBe setOf(ItemSortBy.RANDOM)
    }
    test("profile seed requests use played or favourite filters and small limits") {
        val userId = UUID.randomUUID()
        discoverSeedRequest(userId, DiscoverKind.MOVIES, false).filters shouldBe setOf(ItemFilter.IS_PLAYED)
        discoverSeedRequest(userId, DiscoverKind.MOVIES, true).filters shouldBe setOf(ItemFilter.IS_FAVORITE)
        discoverSeedRequest(userId, DiscoverKind.MOVIES, false).sortBy shouldBe setOf(ItemSortBy.DATE_PLAYED)
        discoverSeedRequest(userId, DiscoverKind.MOVIES, true).limit shouldBe DISCOVER_SEED_LIMIT
    }
})
