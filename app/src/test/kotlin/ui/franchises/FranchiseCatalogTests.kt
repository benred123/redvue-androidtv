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
    test("catalogue search is account scoped, movie only and paginated") {
        val userId = UUID.randomUUID()
        val request = franchiseRequest(userId, "Harry Potter", 80)
        request.userId shouldBe userId
        request.includeItemTypes shouldBe setOf(BaseItemKind.MOVIE)
        request.recursive shouldBe true
        request.collapseBoxSetItems shouldBe false
        request.startIndex shouldBe 80
        request.limit shouldBe 80
        request.searchTerm shouldBe "Harry Potter"
    }
})
