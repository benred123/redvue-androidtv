package org.jellyfin.androidtv.ui.franchises

import org.jellyfin.androidtv.data.repository.ItemRepository
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.request.GetItemsRequest
import java.text.Normalizer
import java.util.Locale
import java.util.UUID

internal fun normalizeFilmTitle(title: String): String =
    Normalizer.normalize(title.lowercase(Locale.ROOT).replace("&", " and "), Normalizer.Form.NFKD)
        .replace(Regex("[^a-z0-9]"), "")

internal data class Film(val year: Int, val title: String, val aliases: List<String> = emptyList()) {
    private val normalized = (listOf(title) + aliases).map(::normalizeFilmTitle).toSet()
    fun matches(name: String?, productionYear: Int?): Boolean =
        name != null && productionYear == year && normalizeFilmTitle(name) in normalized
}

internal data class Franchise(
    val id: String,
    val name: String,
    val coverTerm: String,
    val searchTerms: List<String>,
    // In release order; same-year dates do not depend on server sort behaviour.
    val films: List<Film>,
    val storyOrder: List<Int> = emptyList(),
) {
    fun select(items: Collection<BaseItemDto>, inStoryOrder: Boolean = false): List<BaseItemDto> =
        (if (inStoryOrder && storyOrder.isNotEmpty()) storyOrder.map { films[it] } else films).mapNotNull { film ->
            items.asSequence().filter { it.type == BaseItemKind.MOVIE && film.matches(it.name, it.productionYear) }
                .minByOrNull { it.id.toString() }
        }.distinctBy { it.id }
}

internal const val FRANCHISE_QUERY_LIMIT = 80

internal fun franchiseRequest(userId: UUID, term: String, startIndex: Int = 0, limit: Int = FRANCHISE_QUERY_LIMIT) =
    GetItemsRequest(
        userId = userId,
        includeItemTypes = setOf(BaseItemKind.MOVIE),
        recursive = true,
        collapseBoxSetItems = false,
        searchTerm = term,
        fields = ItemRepository.browseFields,
        imageTypeLimit = 1,
        startIndex = startIndex,
        limit = limit,
        enableTotalRecordCount = true,
        enableUserData = true,
    )

internal data class CollectionProgress(val watched: Int, val known: Int, val total: Int) {
    val fraction: Float get() = if (total == 0) 0f else watched.toFloat() / total
}
internal fun collectionProgress(played: List<Boolean?>): CollectionProgress =
    CollectionProgress(played.count { it == true }, played.count { it != null }, played.size)

// Smart, read-only groups. Existing Jellyfin boxsets remain separate and untouched.
internal val franchises = listOf(
    Franchise("mcu", "Marvel Cinematic Universe", "Iron Man", listOf("Iron Man", "Incredible Hulk", "Thor", "Captain America", "Avengers", "Guardians of the Galaxy", "Ant-Man", "Doctor Strange", "Spider-Man", "Black Panther", "Captain Marvel", "Black Widow", "Shang-Chi", "Eternals", "The Marvels", "Deadpool", "Thunderbolts", "Fantastic Four"), listOf(
        Film(2008, "Iron Man"),
        Film(2008, "The Incredible Hulk"),
        Film(2010, "Iron Man 2"),
        Film(2011, "Thor"),
        Film(2011, "Captain America: The First Avenger"),
        Film(2012, "The Avengers", listOf("Marvel's The Avengers", "Avengers Assemble", "Marvel Avengers Assemble")),
        Film(2013, "Iron Man 3"),
        Film(2013, "Thor: The Dark World"),
        Film(2014, "Captain America: The Winter Soldier"),
        Film(2014, "Guardians of the Galaxy"),
        Film(2015, "Avengers: Age of Ultron"),
        Film(2015, "Ant-Man"),
        Film(2016, "Captain America: Civil War"),
        Film(2016, "Doctor Strange"),
        Film(2017, "Guardians of the Galaxy Vol. 2"),
        Film(2017, "Spider-Man: Homecoming"),
        Film(2017, "Thor: Ragnarok"),
        Film(2018, "Black Panther"),
        Film(2018, "Avengers: Infinity War"),
        Film(2018, "Ant-Man and the Wasp"),
        Film(2019, "Captain Marvel"),
        Film(2019, "Avengers: Endgame"),
        Film(2019, "Spider-Man: Far From Home"),
        Film(2021, "Black Widow"),
        Film(2021, "Shang-Chi and the Legend of the Ten Rings"),
        Film(2021, "Eternals"),
        Film(2021, "Spider-Man: No Way Home"),
        Film(2022, "Doctor Strange in the Multiverse of Madness"),
        Film(2022, "Thor: Love and Thunder"),
        Film(2022, "Black Panther: Wakanda Forever"),
        Film(2023, "Ant-Man and the Wasp: Quantumania"),
        Film(2023, "Guardians of the Galaxy Vol. 3"),
        Film(2023, "The Marvels"),
        Film(2024, "Deadpool & Wolverine"),
        Film(2025, "Captain America: Brave New World"),
        Film(2025, "Thunderbolts*", listOf("The New Avengers")),
        Film(2025, "The Fantastic Four: First Steps", listOf("Fantastic Four: First Steps")),
        Film(2026, "Spider-Man: Brand New Day"),
        Film(2026, "Avengers: Doomsday"),
    )),
    Franchise("spider", "Spider-Man", "Spider-Man", listOf("Spider-Man", "Spider Man", "Spiderman", "Venom", "Morbius", "Madame Web", "Kraven the Hunter"), listOf(
        Film(2002, "Spider-Man"),
        Film(2004, "Spider-Man 2"),
        Film(2007, "Spider-Man 3"),
        Film(2012, "The Amazing Spider-Man"),
        Film(2014, "The Amazing Spider-Man 2"),
        Film(2017, "Spider-Man: Homecoming"),
        Film(2018, "Venom"),
        Film(2018, "Spider-Man: Into the Spider-Verse"),
        Film(2019, "Spider-Man: Far From Home"),
        Film(2021, "Venom: Let There Be Carnage"),
        Film(2021, "Spider-Man: No Way Home"),
        Film(2022, "Morbius"),
        Film(2023, "Spider-Man: Across the Spider-Verse"),
        Film(2024, "Madame Web"),
        Film(2024, "Venom: The Last Dance"),
        Film(2024, "Kraven the Hunter"),
        Film(2026, "Spider-Man: Brand New Day"),
    )),
    Franchise("starwars", "Star Wars", "Star Wars", listOf("Star Wars", "Rogue One", "Solo: A Star Wars Story", "A New Hope", "The Empire Strikes Back", "Return of the Jedi", "The Mandalorian and Grogu"), listOf(
        Film(1977, "Star Wars", listOf("Star Wars: Episode IV - A New Hope", "Star Wars: A New Hope", "A New Hope")),
        Film(1980, "The Empire Strikes Back", listOf("Star Wars: Episode V - The Empire Strikes Back", "Star Wars: The Empire Strikes Back")),
        Film(1983, "Return of the Jedi", listOf("Star Wars: Episode VI - Return of the Jedi", "Star Wars: Return of the Jedi")),
        Film(1999, "Star Wars: Episode I - The Phantom Menace", listOf("Star Wars: The Phantom Menace")),
        Film(2002, "Star Wars: Episode II - Attack of the Clones", listOf("Star Wars: Attack of the Clones")),
        Film(2005, "Star Wars: Episode III - Revenge of the Sith", listOf("Star Wars: Revenge of the Sith")),
        Film(2008, "Star Wars: The Clone Wars"),
        Film(2015, "Star Wars: The Force Awakens", listOf("Star Wars: Episode VII - The Force Awakens")),
        Film(2016, "Rogue One: A Star Wars Story"),
        Film(2017, "Star Wars: The Last Jedi", listOf("Star Wars: Episode VIII - The Last Jedi")),
        Film(2018, "Solo: A Star Wars Story"),
        Film(2019, "Star Wars: The Rise of Skywalker", listOf("Star Wars: Episode IX - The Rise of Skywalker")),
        Film(2026, "Star Wars: The Mandalorian and Grogu", listOf("The Mandalorian and Grogu")),
    ), storyOrder = listOf(3, 4, 6, 5, 10, 8, 0, 1, 2, 12, 7, 9, 11)),
    Franchise("wizarding-world", "Wizarding World", "Harry Potter", listOf("Harry Potter", "Fantastic Beasts"), listOf(
        Film(2001, "Harry Potter and the Philosopher's Stone", listOf("Harry Potter and the Sorcerer's Stone")),
        Film(2002, "Harry Potter and the Chamber of Secrets"),
        Film(2004, "Harry Potter and the Prisoner of Azkaban"),
        Film(2005, "Harry Potter and the Goblet of Fire"),
        Film(2007, "Harry Potter and the Order of the Phoenix"),
        Film(2009, "Harry Potter and the Half-Blood Prince"),
        Film(2010, "Harry Potter and the Deathly Hallows: Part 1"),
        Film(2011, "Harry Potter and the Deathly Hallows: Part 2"),
        Film(2016, "Fantastic Beasts and Where to Find Them"),
        Film(2018, "Fantastic Beasts: The Crimes of Grindelwald"),
        Film(2022, "Fantastic Beasts: The Secrets of Dumbledore"),
    ), storyOrder = listOf(8, 9, 10, 0, 1, 2, 3, 4, 5, 6, 7)),
    Franchise("avengers", "Avengers", "The Avengers", listOf("Avengers"), listOf(
        Film(2012, "The Avengers", listOf("Marvel's The Avengers", "Avengers Assemble", "Marvel Avengers Assemble")),
        Film(2015, "Avengers: Age of Ultron"),
        Film(2018, "Avengers: Infinity War"),
        Film(2019, "Avengers: Endgame"),
        Film(2026, "Avengers: Doomsday"),
    )),
    Franchise("bond", "James Bond", "Skyfall", listOf("Dr. No", "From Russia with Love", "Goldfinger", "Thunderball", "Casino Royale", "You Only Live Twice", "On Her Majesty's Secret Service", "Diamonds Are Forever", "Live and Let Die", "The Man with the Golden Gun", "The Spy Who Loved Me", "Moonraker", "For Your Eyes Only", "Octopussy", "Never Say Never Again", "A View to a Kill", "The Living Daylights", "Licence to Kill", "License to Kill", "GoldenEye", "Tomorrow Never Dies", "The World Is Not Enough", "Die Another Day", "Casino Royale", "Quantum of Solace", "Skyfall", "Spectre", "No Time to Die"), listOf(
        Film(1962, "Dr. No"),
        Film(1963, "From Russia with Love"),
        Film(1964, "Goldfinger"),
        Film(1965, "Thunderball"),
        Film(1967, "Casino Royale"),
        Film(1967, "You Only Live Twice"),
        Film(1969, "On Her Majesty's Secret Service"),
        Film(1971, "Diamonds Are Forever"),
        Film(1973, "Live and Let Die"),
        Film(1974, "The Man with the Golden Gun"),
        Film(1977, "The Spy Who Loved Me"),
        Film(1979, "Moonraker"),
        Film(1981, "For Your Eyes Only"),
        Film(1983, "Octopussy"),
        Film(1983, "Never Say Never Again"),
        Film(1985, "A View to a Kill"),
        Film(1987, "The Living Daylights"),
        Film(1989, "Licence to Kill", listOf("License to Kill")),
        Film(1995, "GoldenEye"),
        Film(1997, "Tomorrow Never Dies"),
        Film(1999, "The World Is Not Enough"),
        Film(2002, "Die Another Day"),
        Film(2006, "Casino Royale"),
        Film(2008, "Quantum of Solace"),
        Film(2012, "Skyfall"),
        Film(2015, "Spectre"),
        Film(2021, "No Time to Die"),
    )),
    Franchise("wizarding", "Harry Potter", "Harry Potter", listOf("Harry Potter"), listOf(
        Film(2001, "Harry Potter and the Philosopher's Stone", listOf("Harry Potter and the Sorcerer's Stone")),
        Film(2002, "Harry Potter and the Chamber of Secrets"),
        Film(2004, "Harry Potter and the Prisoner of Azkaban"),
        Film(2005, "Harry Potter and the Goblet of Fire"),
        Film(2007, "Harry Potter and the Order of the Phoenix"),
        Film(2009, "Harry Potter and the Half-Blood Prince"),
        Film(2010, "Harry Potter and the Deathly Hallows: Part 1"),
        Film(2011, "Harry Potter and the Deathly Hallows: Part 2"),
    )),
    Franchise("xmen", "X-Men", "X-Men", listOf("X-Men", "X2", "Wolverine", "Deadpool", "Logan", "Dark Phoenix", "New Mutants"), listOf(
        Film(2000, "X-Men"),
        Film(2003, "X2", listOf("X2: X-Men United", "X-Men 2")),
        Film(2006, "X-Men: The Last Stand"),
        Film(2009, "X-Men Origins: Wolverine"),
        Film(2011, "X-Men: First Class"),
        Film(2013, "The Wolverine"),
        Film(2014, "X-Men: Days of Future Past"),
        Film(2016, "Deadpool"),
        Film(2016, "X-Men: Apocalypse"),
        Film(2017, "Logan"),
        Film(2018, "Deadpool 2"),
        Film(2019, "Dark Phoenix", listOf("X-Men: Dark Phoenix")),
        Film(2020, "The New Mutants"),
        Film(2024, "Deadpool & Wolverine"),
    )),
    Franchise("fast", "Fast & Furious", "The Fast and the Furious", listOf("Fast and the Furious", "Fast & Furious", "2 Fast 2 Furious", "Fast Five", "Furious 7", "Fate of the Furious", "Hobbs & Shaw", "F9", "Fast X"), listOf(
        Film(2001, "The Fast and the Furious"),
        Film(2003, "2 Fast 2 Furious"),
        Film(2006, "The Fast and the Furious: Tokyo Drift"),
        Film(2009, "Fast & Furious"),
        Film(2011, "Fast Five", listOf("Fast & Furious 5")),
        Film(2013, "Fast & Furious 6", listOf("Furious 6")),
        Film(2015, "Furious 7", listOf("Fast & Furious 7")),
        Film(2017, "The Fate of the Furious", listOf("Fast & Furious 8")),
        Film(2019, "Fast & Furious Presents: Hobbs & Shaw", listOf("Hobbs & Shaw")),
        Film(2021, "F9", listOf("F9: The Fast Saga", "Fast & Furious 9")),
        Film(2023, "Fast X", listOf("Fast & Furious 10")),
    ), storyOrder = listOf(0, 1, 3, 4, 5, 2, 6, 7, 8, 9, 10)),
    Franchise("dceu", "DC Extended Universe", "Man of Steel", listOf("Man of Steel", "Batman v Superman: Dawn of Justice", "Suicide Squad", "Wonder Woman", "Justice League", "Aquaman", "Shazam!", "Birds of Prey", "Wonder Woman 1984", "The Suicide Squad", "Black Adam", "Shazam! Fury of the Gods", "The Flash", "Blue Beetle", "Aquaman and the Lost Kingdom"), listOf(
        Film(2013, "Man of Steel"),
        Film(2016, "Batman v Superman: Dawn of Justice"),
        Film(2016, "Suicide Squad"),
        Film(2017, "Wonder Woman"),
        Film(2017, "Justice League"),
        Film(2018, "Aquaman"),
        Film(2019, "Shazam!"),
        Film(2020, "Birds of Prey", listOf("Birds of Prey (and the Fantabulous Emancipation of One Harley Quinn)")),
        Film(2020, "Wonder Woman 1984"),
        Film(2021, "The Suicide Squad"),
        Film(2022, "Black Adam"),
        Film(2023, "Shazam! Fury of the Gods"),
        Film(2023, "The Flash"),
        Film(2023, "Blue Beetle"),
        Film(2023, "Aquaman and the Lost Kingdom"),
    )),
    Franchise("batman", "Batman", "Batman", listOf("Batman", "The Dark Knight", "The Batman"), listOf(
        Film(1966, "Batman", listOf("Batman: The Movie")),
        Film(1989, "Batman"),
        Film(1992, "Batman Returns"),
        Film(1993, "Batman: Mask of the Phantasm"),
        Film(1995, "Batman Forever"),
        Film(1997, "Batman & Robin"),
        Film(1998, "Batman & Mr. Freeze: SubZero"),
        Film(2000, "Batman Beyond: Return of the Joker"),
        Film(2003, "Batman: Mystery of the Batwoman"),
        Film(2005, "Batman Begins"),
        Film(2008, "The Dark Knight"),
        Film(2010, "Batman: Under the Red Hood"),
        Film(2011, "Batman: Year One"),
        Film(2012, "The Dark Knight Rises"),
        Film(2012, "Batman: The Dark Knight Returns, Part 1"),
        Film(2013, "Batman: The Dark Knight Returns, Part 2"),
        Film(2016, "Batman v Superman: Dawn of Justice"),
        Film(2016, "Batman: The Killing Joke"),
        Film(2017, "The Lego Batman Movie"),
        Film(2022, "The Batman"),
    )),
    Franchise("jurassic", "Jurassic Park & World", "Jurassic Park", listOf("Jurassic Park", "Jurassic World"), listOf(
        Film(1993, "Jurassic Park"),
        Film(1997, "The Lost World: Jurassic Park"),
        Film(2001, "Jurassic Park III", listOf("Jurassic Park 3")),
        Film(2015, "Jurassic World"),
        Film(2018, "Jurassic World: Fallen Kingdom"),
        Film(2022, "Jurassic World Dominion", listOf("Jurassic World: Dominion")),
        Film(2025, "Jurassic World Rebirth", listOf("Jurassic World: Rebirth")),
    )),
    Franchise("avatar", "Avatar", "Avatar", listOf("Avatar"), listOf(
        Film(2009, "Avatar"),
        Film(2022, "Avatar: The Way of Water"),
        Film(2025, "Avatar: Fire and Ash"),
    )),
    Franchise("minions", "Despicable Me & Minions", "Despicable Me", listOf("Despicable Me", "Minions"), listOf(
        Film(2010, "Despicable Me"),
        Film(2013, "Despicable Me 2"),
        Film(2015, "Minions"),
        Film(2017, "Despicable Me 3"),
        Film(2022, "Minions: The Rise of Gru"),
        Film(2024, "Despicable Me 4"),
        Film(2026, "Minions & Monsters"),
    )),
    Franchise("middleearth", "Middle-earth", "The Lord of the Rings", listOf("Lord of the Rings", "The Hobbit"), listOf(
        Film(2001, "The Lord of the Rings: The Fellowship of the Ring"),
        Film(2002, "The Lord of the Rings: The Two Towers"),
        Film(2003, "The Lord of the Rings: The Return of the King"),
        Film(2012, "The Hobbit: An Unexpected Journey"),
        Film(2013, "The Hobbit: The Desolation of Smaug"),
        Film(2014, "The Hobbit: The Battle of the Five Armies"),
        Film(2024, "The Lord of the Rings: The War of the Rohirrim"),
    ), storyOrder = listOf(6, 3, 4, 5, 0, 1, 2)),
    Franchise("transformers", "Transformers", "Transformers", listOf("Transformers", "Bumblebee"), listOf(
        Film(1986, "The Transformers: The Movie", listOf("Transformers: The Movie")),
        Film(2007, "Transformers"),
        Film(2009, "Transformers: Revenge of the Fallen"),
        Film(2011, "Transformers: Dark of the Moon"),
        Film(2014, "Transformers: Age of Extinction"),
        Film(2017, "Transformers: The Last Knight"),
        Film(2018, "Bumblebee"),
        Film(2023, "Transformers: Rise of the Beasts"),
        Film(2024, "Transformers One"),
    )),
    Franchise("mission", "Mission: Impossible", "Mission: Impossible", listOf("Mission Impossible", "Mission: Impossible"), listOf(
        Film(1996, "Mission: Impossible"),
        Film(2000, "Mission: Impossible II", listOf("Mission: Impossible 2")),
        Film(2006, "Mission: Impossible III", listOf("Mission: Impossible 3")),
        Film(2011, "Mission: Impossible - Ghost Protocol"),
        Film(2015, "Mission: Impossible - Rogue Nation"),
        Film(2018, "Mission: Impossible - Fallout"),
        Film(2023, "Mission: Impossible - Dead Reckoning Part One", listOf("Mission: Impossible - Dead Reckoning")),
        Film(2025, "Mission: Impossible - The Final Reckoning"),
    )),
    Franchise("pirates", "Pirates of the Caribbean", "Pirates of the Caribbean", listOf("Pirates of the Caribbean"), listOf(
        Film(2003, "Pirates of the Caribbean: The Curse of the Black Pearl"),
        Film(2006, "Pirates of the Caribbean: Dead Man's Chest"),
        Film(2007, "Pirates of the Caribbean: At World's End"),
        Film(2011, "Pirates of the Caribbean: On Stranger Tides"),
        Film(2017, "Pirates of the Caribbean: Dead Men Tell No Tales", listOf("Pirates of the Caribbean: Salazar's Revenge")),
    )),
    Franchise("toystory", "Toy Story", "Toy Story", listOf("Toy Story", "Lightyear"), listOf(
        Film(1995, "Toy Story"),
        Film(1999, "Toy Story 2"),
        Film(2010, "Toy Story 3"),
        Film(2019, "Toy Story 4"),
        Film(2022, "Lightyear"),
        Film(2026, "Toy Story 5"),
    )),
    Franchise("shrek", "Shrek", "Shrek", listOf("Shrek", "Puss in Boots"), listOf(
        Film(2001, "Shrek"),
        Film(2004, "Shrek 2"),
        Film(2007, "Shrek the Third", listOf("Shrek 3")),
        Film(2010, "Shrek Forever After", listOf("Shrek 4")),
        Film(2011, "Puss in Boots"),
        Film(2022, "Puss in Boots: The Last Wish"),
    )),
    Franchise("hunger", "The Hunger Games", "Hunger Games", listOf("Hunger Games"), listOf(
        Film(2012, "The Hunger Games"),
        Film(2013, "The Hunger Games: Catching Fire"),
        Film(2014, "The Hunger Games: Mockingjay - Part 1"),
        Film(2015, "The Hunger Games: Mockingjay - Part 2"),
        Film(2023, "The Hunger Games: The Ballad of Songbirds & Snakes"),
        Film(2026, "The Hunger Games: Sunrise on the Reaping"),
    ), storyOrder = listOf(4, 5, 0, 1, 2, 3)),
    Franchise("twilight", "The Twilight Saga", "Twilight", listOf("Twilight", "New Moon", "Eclipse", "Breaking Dawn"), listOf(
        Film(2008, "Twilight"),
        Film(2009, "The Twilight Saga: New Moon", listOf("New Moon")),
        Film(2010, "The Twilight Saga: Eclipse", listOf("Eclipse")),
        Film(2011, "The Twilight Saga: Breaking Dawn - Part 1", listOf("Breaking Dawn - Part 1")),
        Film(2012, "The Twilight Saga: Breaking Dawn - Part 2", listOf("Breaking Dawn - Part 2")),
    )),
    Franchise("iceage", "Ice Age", "Ice Age", listOf("Ice Age"), listOf(
        Film(2002, "Ice Age"),
        Film(2006, "Ice Age: The Meltdown"),
        Film(2009, "Ice Age: Dawn of the Dinosaurs"),
        Film(2012, "Ice Age: Continental Drift"),
        Film(2016, "Ice Age: Collision Course"),
    )),
    Franchise("lotr", "The Lord of the Rings", "The Lord of the Rings", listOf("Lord of the Rings"), listOf(
        Film(2001, "The Lord of the Rings: The Fellowship of the Ring"),
        Film(2002, "The Lord of the Rings: The Two Towers"),
        Film(2003, "The Lord of the Rings: The Return of the King"),
    )),
    Franchise("hobbit", "The Hobbit", "The Hobbit", listOf("The Hobbit"), listOf(
        Film(2012, "The Hobbit: An Unexpected Journey"),
        Film(2013, "The Hobbit: The Desolation of Smaug"),
        Film(2014, "The Hobbit: The Battle of the Five Armies"),
    )),
    Franchise("deadpool", "Deadpool", "Deadpool", listOf("Deadpool"), listOf(
        Film(2016, "Deadpool"),
        Film(2018, "Deadpool 2"),
        Film(2024, "Deadpool & Wolverine"),
    )),
    Franchise("beasts", "Fantastic Beasts", "Fantastic Beasts", listOf("Fantastic Beasts"), listOf(
        Film(2016, "Fantastic Beasts and Where to Find Them"),
        Film(2018, "Fantastic Beasts: The Crimes of Grindelwald"),
        Film(2022, "Fantastic Beasts: The Secrets of Dumbledore"),
    )),
    Franchise("johnwick", "John Wick", "John Wick", listOf("John Wick", "Ballerina"), listOf(
        Film(2014, "John Wick"),
        Film(2017, "John Wick: Chapter 2"),
        Film(2019, "John Wick: Chapter 3 - Parabellum"),
        Film(2023, "John Wick: Chapter 4"),
        Film(2025, "From the World of John Wick: Ballerina", listOf("Ballerina")),
    )),
    Franchise("rocky", "Rocky & Creed", "Rocky", listOf("Rocky", "Creed"), listOf(
        Film(1976, "Rocky"),
        Film(1979, "Rocky II"),
        Film(1982, "Rocky III"),
        Film(1985, "Rocky IV"),
        Film(1990, "Rocky V"),
        Film(2006, "Rocky Balboa"),
        Film(2015, "Creed"),
        Film(2018, "Creed II"),
        Film(2023, "Creed III"),
    )),
)


// Exact title/year matching gives movies a route into every relevant universe.
internal fun matchingFranchises(type: BaseItemKind?, title: String?, year: Int?): List<Franchise> =
    if (type != BaseItemKind.MOVIE) emptyList()
    else franchises.filter { franchise -> franchise.films.any { it.matches(title, year) } }

// The input is already in the viewer's chosen franchise order. Unknown watch
// state is not assumed to be unwatched; a full marathon includes all matches.
internal data class MarathonCandidate(val id: UUID, val type: BaseItemKind?, val played: Boolean?)
internal fun marathonIds(ordered: List<MarathonCandidate>, unwatchedOnly: Boolean): List<UUID> =
    ordered.filter { it.type == BaseItemKind.MOVIE && (!unwatchedOnly || it.played == false) }
        .map { it.id }.distinct()

internal fun marathonQueue(ordered: List<BaseItemDto>, unwatchedOnly: Boolean): List<BaseItemDto> {
    val ids = marathonIds(ordered.map { MarathonCandidate(it.id, it.type, it.userData?.played) }, unwatchedOnly)
    val byId = ordered.associateBy { it.id }
    return ids.mapNotNull(byId::get)
}
