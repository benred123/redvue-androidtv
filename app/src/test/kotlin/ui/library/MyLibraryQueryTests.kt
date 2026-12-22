package org.jellyfin.androidtv.ui.library

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ItemFilter
import java.util.UUID

class MyLibraryQueryTests : FunSpec({
    val user = UUID.randomUUID()

    test("each section is account-scoped and requests favourites, without collapsing movies into collections") {
        MyLibrarySection.entries.forEach { section ->
            val request = myLibraryRequest(user, section, 0)
            request.userId shouldBe user
            request.recursive shouldBe true
            request.collapseBoxSetItems shouldBe false
            request.filters!!.contains(ItemFilter.IS_FAVORITE) shouldBe true
            request.startIndex shouldBe 0
            request.limit shouldBe LIBRARY_PAGE_SIZE
        }
    }
    test("movie, show and saved collection kinds remain separate") {
        myLibraryRequest(user, MyLibrarySection.MOVIES, 0).includeItemTypes shouldBe setOf(BaseItemKind.MOVIE)
        myLibraryRequest(user, MyLibrarySection.SHOWS, 0).includeItemTypes shouldBe setOf(BaseItemKind.SERIES)
        myLibraryRequest(user, MyLibrarySection.COLLECTIONS, 0).includeItemTypes shouldBe setOf(BaseItemKind.BOX_SET)
    }
    test("smart watchlist is limited to unwatched favourites") {
        val request = myLibraryRequest(user, MyLibrarySection.WATCHLIST, 0)
        request.filters shouldBe setOf(ItemFilter.IS_FAVORITE, ItemFilter.IS_UNPLAYED)
        request.includeItemTypes shouldBe setOf(BaseItemKind.MOVIE, BaseItemKind.SERIES)
    }
    test("pagination addresses the correct next page and does not change user") {
        val otherUser = UUID.randomUUID()
        val request = myLibraryRequest(otherUser, MyLibrarySection.MOVIES, 2)
        request.startIndex shouldBe 2 * LIBRARY_PAGE_SIZE
        request.userId shouldBe otherUser
    }
})
