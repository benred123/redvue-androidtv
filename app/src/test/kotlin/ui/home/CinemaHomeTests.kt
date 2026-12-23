package org.jellyfin.androidtv.ui.home

import io.kotest.core.spec.style.FunSpec
import io.kotest.matchers.shouldBe
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

private fun title(kind: BaseItemKind, name: String, backdrop: Boolean = true, thumb: Boolean = false) =
    BaseItemDto(
        id = UUID.randomUUID(),
        name = name,
        type = kind,
        backdropImageTags = if (backdrop) listOf("backdrop") else emptyList(),
        imageTags = if (thumb) mapOf(ImageType.THUMB to "thumb") else emptyMap(),
    )

class CinemaHomeTests : FunSpec({
    test("carousel wraps in both directions and handles empty catalogue") {
        cinemaNextIndex(0, 5, -1) shouldBe 4
        cinemaNextIndex(4, 5, 1) shouldBe 0
        cinemaNextIndex(0, 0, 1) shouldBe 0
        cinemaNextIndex(0, 1, -1) shouldBe 0
    }
    test("only named movies and shows with landscape artwork are featured; limit and dedupe") {
        val film = title(BaseItemKind.MOVIE, "Film")
        val show = title(BaseItemKind.SERIES, "Show")
        val thumbnail = title(BaseItemKind.MOVIE, "Thumb", false, true)
        val blank = title(BaseItemKind.MOVIE, "")
        val missing = title(BaseItemKind.MOVIE, "Missing", false)
        val episode = title(BaseItemKind.EPISODE, "Episode")
        cinemaSlides(listOf(film, film, blank, missing, episode, thumbnail), listOf(show))
            .map { it.id } shouldBe listOf(film.id, show.id, thumbnail.id)
        cinemaSlides(List(12) { title(BaseItemKind.MOVIE, "Film $it") }, emptyList()).size shouldBe CINEMA_SLIDE_LIMIT
        cinemaSlides(emptyList(), emptyList()) shouldBe emptyList()
    }
    test("backdrops preferred over thumbnails") {
        val thumb = title(BaseItemKind.MOVIE, "Thumb", false, true)
        val backdrop = title(BaseItemKind.MOVIE, "Backdrop")
        cinemaSlides(listOf(thumb, backdrop), emptyList()).map { it.id } shouldBe listOf(backdrop.id, thumb.id)
    }
})
