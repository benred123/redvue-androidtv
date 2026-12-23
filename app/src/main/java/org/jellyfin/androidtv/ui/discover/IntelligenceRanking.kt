package org.jellyfin.androidtv.ui.discover

import org.jellyfin.sdk.model.api.BaseItemDto
import java.util.Locale
import java.util.UUID

internal data class TasteFeature(val key: String, val label: String, val weight: Double)
internal data class TasteTitle(
    val id: UUID,
    val name: String,
    val features: List<TasteFeature>,
    val rating: Double = 0.0,
)
internal data class TasteSeed(val title: TasteTitle, val weight: Double)
internal data class TastePick(val id: UUID, val score: Double, val reason: String)

private fun feature(category: String, name: String?, weight: Double): TasteFeature? =
    name?.trim()?.takeIf { it.isNotEmpty() }?.let {
        TasteFeature(category + ":" + it.lowercase(Locale.ROOT), it, weight)
    }

internal fun tasteTitle(item: BaseItemDto): TasteTitle {
    val features = buildList<TasteFeature> {
        item.genres.orEmpty().forEach { feature("genre", it, 3.0)?.let(::add) }
        item.tags.orEmpty().take(20).forEach { feature("theme", it, 2.0)?.let(::add) }
        item.people.orEmpty().filter { it.type.toString().equals("Director", ignoreCase = true) }
            .take(4).forEach { feature("director", it.name, 5.0)?.let(::add) }
        item.people.orEmpty().filter { it.type.toString().equals("Actor", ignoreCase = true) }
            .take(8).forEach { feature("actor", it.name, 2.5)?.let(::add) }
    }.distinctBy { it.key }
    return TasteTitle(item.id, item.name.orEmpty(), features, item.communityRating?.toDouble() ?: 0.0)
}

// Multiple independent matches contribute, but a single prolific cast or tag list cannot dominate.
// A favourite carries more weight than a completed watch; repeated seeds are counted only once.
internal fun rankTaste(seeds: List<TasteSeed>, candidates: List<TasteTitle>, excluded: Set<UUID> = emptySet()): List<TastePick> {
    val uniqueSeeds = seeds.filter { it.weight > 0 }.groupBy { it.title.id }
        .map { (_, values) -> values.maxBy { it.weight } }
    val excludedIds = excluded + uniqueSeeds.map { it.title.id }
    return candidates.distinctBy { it.id }.filterNot { it.id in excludedIds }.mapNotNull { candidate ->
        val features = candidate.features.distinctBy { it.key }.associateBy { it.key }
        val matches = uniqueSeeds.mapNotNull { seed ->
            val shared = seed.title.features.distinctBy { it.key }.mapNotNull { features[it.key] }
            if (shared.isEmpty()) null else {
                val affinity = shared.sumOf { it.weight }.coerceAtMost(12.0) * seed.weight
                Triple(seed, shared, affinity)
            }
        }.sortedByDescending { it.third }
        val best = matches.firstOrNull() ?: return@mapNotNull null
        val strongest = best.second.maxBy { it.weight }
        val reason = when (strongest.key.substringBefore(':')) {
            "director" -> "Directed by " + strongest.label
            "actor" -> "Featuring " + strongest.label
            "theme" -> "Shares a theme with " + best.first.title.name
            else -> "Similar to " + best.first.title.name + " · " + strongest.label
        }
        // Rating is a modest tie-break, never sufficient to manufacture personal affinity.
        TastePick(candidate.id, matches.take(4).sumOf { it.third } + candidate.rating.coerceIn(0.0, 10.0) / 10.0, reason)
    }.sortedWith(compareByDescending<TastePick> { it.score }.thenBy { it.id.toString() })
}
