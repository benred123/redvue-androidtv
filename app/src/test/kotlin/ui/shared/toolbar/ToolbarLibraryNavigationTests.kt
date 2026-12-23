package org.jellyfin.androidtv.ui.shared.toolbar

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.CollectionType

class ToolbarLibraryNavigationTests : FunSpec({
    test("movie and show navigation precedes the television guide") {
        listOf(CollectionType.LIVETV, CollectionType.TVSHOWS, CollectionType.MOVIES)
            .sortedBy(::toolbarLibraryOrder) shouldBe listOf(CollectionType.MOVIES, CollectionType.TVSHOWS, CollectionType.LIVETV)
    }
    test("standard libraries have compact labels without losing multiple library identities") {
        toolbarLibraryLabel(CollectionType.MOVIES, "REDVUE Movies", false) shouldBe "Movies"
        toolbarLibraryLabel(CollectionType.TVSHOWS, "REDVUE Shows", false) shouldBe "Shows"
        toolbarLibraryLabel(CollectionType.LIVETV, "REDVUE Channels", false) shouldBe "Channels"
        toolbarLibraryLabel(CollectionType.MOVIES, "Family Movies", true) shouldBe "Family Movies"
        isToolbarLibrary(CollectionType.BOXSETS) shouldBe false
    }
})
