package org.jellyfin.androidtv.ui.franchises

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemKind
import java.util.UUID

class FranchiseCatalogTests : FunSpec({
    test("franchise IDs are unique and groups are in release-year order") {
        franchises.map { it.id }.distinct().size shouldBe franchises.size
        franchises.forEach { group ->
            group.films.map { it.year } shouldBe group.films.map { it.year }.sorted()
        }
    }
    test("all requested franchises are in the supplied order and existing extras survive") {
        franchises.map { it.id } shouldBe listOf(
            "mcu", "spider", "starwars", "wizarding-world", "avengers", "bond", "wizarding",
            "xmen", "fast", "dceu", "batman", "jurassic", "avatar", "minions", "middleearth",
            "transformers", "mission", "pirates", "toystory", "shrek", "hunger", "twilight",
            "iceage", "lotr", "hobbit", "deadpool", "beasts", "johnwick", "rocky",
        )
        franchises.first { it.id == "bond" }.films.size shouldBe 27
        franchises.first { it.id == "wizarding-world" }.films.size shouldBe 11
        franchises.first { it.id == "deadpool" }.films.size shouldBe 3
    }
    test("alternate story orders include every film exactly once") {
        franchises.filter { it.storyOrder.isNotEmpty() }.forEach { group ->
            group.storyOrder.sorted() shouldBe group.films.indices.toList()
        }
        val wars = franchises.first { it.id == "starwars" }
        wars.films[wars.storyOrder.first()].year shouldBe 1999
        val wizarding = franchises.first { it.id == "wizarding-world" }
        wizarding.films[wizarding.storyOrder.first()].year shouldBe 2016
    }
    test("collection progress counts available titles and does not treat unknown as watched") {
        val progress = collectionProgress(listOf(true, false, null, true))
        progress.watched shouldBe 2
        progress.known shouldBe 3
        progress.total shouldBe 4
        progress.fraction shouldBe 0.5f
        collectionProgress(emptyList()).fraction shouldBe 0f
    }
    test("regional Harry Potter title variants match without matching fan edits") {
        val first = franchises.first { it.id == "wizarding" }.films.first()
        first.matches("Harry Potter and the Sorcerer’s Stone", 2001) shouldBe true
        first.matches("Harry Potter and the Philosopher's Stone", 2001) shouldBe true
        first.matches("Harry Potter and the Philosopher's Stone - Fan Edit", 2001) shouldBe false
        first.matches(first.title, 2026) shouldBe false
    }
    test("MCU excludes non-MCU Spider-Man films, but Spider-Man collection includes them") {
        val mcu = franchises.first { it.id == "mcu" }
        val spider = franchises.first { it.id == "spider" }
        mcu.films.any { it.matches("Spider-Man 2", 2004) } shouldBe false
        spider.films.any { it.matches("Spider-Man 2", 2004) } shouldBe true
        mcu.films.any { it.matches("Spider-Man: No Way Home", 2021) } shouldBe true
        spider.films.any { it.matches("Spider-Man: No Way Home", 2021) } shouldBe true
    }
    test("title punctuation does not defeat exact year-matched titles") {
        Film(2024, "Deadpool & Wolverine").matches("Deadpool and Wolverine", 2024) shouldBe true
        Film(2012, "The Avengers").matches("The Avengers", 1998) shouldBe false
        Film(2012, "The Avengers").matches("The Avengers", null) shouldBe false
    }
    test("movie details link to matching universes, never to same-name remakes or shows") {
        matchingFranchises(BaseItemKind.MOVIE, "Spider-Man: No Way Home", 2021).map { it.id } shouldBe listOf("mcu", "spider")
        matchingFranchises(BaseItemKind.MOVIE, "Spider-Man 2", 2004).map { it.id } shouldBe listOf("spider")
        matchingFranchises(BaseItemKind.SERIES, "Spider-Man 2", 2004) shouldBe emptyList()
        matchingFranchises(BaseItemKind.MOVIE, "Spider-Man 2", null) shouldBe emptyList()
    }
    test("marathon keeps chosen film order, removes duplicates and excludes unknown progress from unwatched mode") {
        val a = MarathonCandidate(UUID.randomUUID(), BaseItemKind.MOVIE, true)
        val b = MarathonCandidate(UUID.randomUUID(), BaseItemKind.MOVIE, false)
        val c = MarathonCandidate(UUID.randomUUID(), BaseItemKind.MOVIE, null)
        val show = MarathonCandidate(UUID.randomUUID(), BaseItemKind.SERIES, null)
        marathonIds(listOf(c, a, b, show, b), false) shouldBe listOf(c.id, a.id, b.id)
        marathonIds(listOf(c, a, b, show, b), true) shouldBe listOf(b.id)
    }
    test("catalogue search is account scoped, movie only and paginated") {
        val userId = UUID.randomUUID()
        val request = franchiseRequest(userId, "Harry Potter", 80)
        request.userId shouldBe userId
        request.includeItemTypes shouldBe setOf(BaseItemKind.MOVIE)
        request.recursive shouldBe true
        request.enableUserData shouldBe true
        request.collapseBoxSetItems shouldBe false
        request.startIndex shouldBe 80
        request.limit shouldBe 80
        request.searchTerm shouldBe "Harry Potter"
    }
})
