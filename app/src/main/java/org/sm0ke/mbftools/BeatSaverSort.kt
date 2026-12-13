package org.sm0ke.mbftools

import java.net.URLEncoder

internal enum class BeatSaverOrder(val label: String, val mapOnly: Boolean = false) {
    Latest("Latest"),
    Relevance("Relevance"),
    Rating("Rating", mapOnly = true),
    Curated("Curated"),
    Duration("Duration", mapOnly = true),
    Random("Random"),
    Name("Name (this page)");

    companion object {
        fun forLibrary(kind: Library) = when (kind) {
            Library.Maps -> entries.toList()
            // BeatSaver silently falls back to Latest for playlist Rating and Duration.
            Library.Playlists -> entries.filterNot { it.mapOnly }
            else -> emptyList()
        }
    }
}

internal data class BeatSaverSort(
    val order: BeatSaverOrder = BeatSaverOrder.Latest,
    val ascending: Boolean = order == BeatSaverOrder.Name
) {
    fun url(kind: Library, term: String, page: Int): String {
        require(page >= 0 && order in BeatSaverOrder.forLibrary(kind))
        val path = if (kind == Library.Maps) "search/text" else "playlists/search"
        val query = URLEncoder.encode(term.take(90), "UTF-8")
        val base = "https://api.beatsaver.com/$path/$page?q=$query"
        return when (order) {
            BeatSaverOrder.Name -> "$base&order=Latest"
            BeatSaverOrder.Random -> "$base&order=Random"
            else -> "$base&order=${order.name}&ascending=$ascending"
        }
    }

    fun arrange(items: List<CatalogItem>): List<CatalogItem> = when {
        order != BeatSaverOrder.Name -> items
        ascending -> items.sortedBy { it.name.lowercase() }
        else -> items.sortedByDescending { it.name.lowercase() }
    }
}

internal data class CatalogPage(val items: List<CatalogItem>, val hasNext: Boolean)
