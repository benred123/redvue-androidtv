package org.jellyfin.androidtv.ui.discover

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import java.util.UUID

private fun title(name: String, vararg features: TasteFeature, rating: Double = 0.0) =
    TasteTitle(UUID.randomUUID(), name, features.toList(), rating)
private val crime = TasteFeature("genre:crime", "Crime", 3.0)
private val comedy = TasteFeature("genre:comedy", "Comedy", 3.0)
private val actor = TasteFeature("actor:actor", "Actor", 2.5)
private val director = TasteFeature("director:director", "Director", 5.0)

class IntelligenceRankingTests : FunSpec({
    test("multiple genuine matches beat a generic high-rated title") {
        val seed = title("Watched", crime, actor, director)
        val similar = title("Similar", crime, actor, director)
        val generic = title("Generic", crime, rating = 10.0)
        val unrelated = title("Unrelated", comedy, rating = 10.0)
        val picks = rankTaste(listOf(TasteSeed(seed, 2.5)), listOf(generic, unrelated, similar))
        picks.map { it.id } shouldBe listOf(similar.id, generic.id)
        picks.first().reason shouldBe "Directed by Director"
    }
    test("favourites have stronger affinity than comparable watched titles") {
        val seed1 = title("Favourite", crime)
        val seed2 = title("Watched", comedy)
        val match1 = title("Crime", crime)
        val match2 = title("Comedy", comedy)
        rankTaste(listOf(TasteSeed(seed1, 4.0), TasteSeed(seed2, 2.5)),
            listOf(match2, match1)).map { it.id } shouldBe listOf(match1.id, match2.id)
    }
    test("deduplicates candidates and seeds, excludes known titles and handles cold start") {
        val seed = title("Seed", crime)
        val excluded = title("Excluded", crime)
        val candidate = title("Candidate", crime)
        val seeds = listOf(TasteSeed(seed, 3.0))
        val picks = rankTaste(seeds, listOf(seed, excluded, candidate, candidate), setOf(excluded.id))
        picks.map { it.id } shouldBe listOf(candidate.id)
        rankTaste(seeds + seeds, listOf(candidate)) shouldBe picks
        rankTaste(emptyList(), listOf(candidate)) shouldBe emptyList()
    }
})
