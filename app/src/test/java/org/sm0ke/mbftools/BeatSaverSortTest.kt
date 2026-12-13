package org.sm0ke.mbftools

import org.json.JSONArray
import org.json.JSONObject
import kotlin.test.*

class BeatSaverSortTest {
    @Test fun onlyOfferWorkingOrdersForEachLibrary() {
        assertEquals(listOf("Latest", "Relevance", "Rating", "Curated", "Duration", "Random", "Name"),
            BeatSaverOrder.forLibrary(Library.Maps).map { it.name })
        assertEquals(listOf("Latest", "Relevance", "Curated", "Random", "Name"),
            BeatSaverOrder.forLibrary(Library.Playlists).map { it.name })
        assertTrue(BeatSaverOrder.forLibrary(Library.Models).isEmpty())
        assertFailsWith<IllegalArgumentException> { BeatSaverSort(BeatSaverOrder.Rating).url(Library.Playlists,"",0) }
    }

    @Test fun orderDirectionQueryAndPageAreSentToBeatSaver() {
        for (kind in listOf(Library.Maps,Library.Playlists)) {
            val path = if (kind == Library.Maps) "search/text" else "playlists/search"
            for (order in BeatSaverOrder.forLibrary(kind)) {
                for (asc in listOf(false,true)) {
                    val query = when (order) {
                        BeatSaverOrder.Name -> "order=Latest"
                        BeatSaverOrder.Random -> "order=Random"
                        else -> "order=${order.name}&ascending=$asc"
                    }
                    assertEquals("https://api.beatsaver.com/$path/3?q=rock+%26+roll&$query",
                        BeatSaverSort(order,asc).url(kind,"rock & roll",3))
                }
            }
        }
    }

    @Test fun pageSortIsExplicitAndServerOrderIsPreserved() {
        val docs = JSONArray()
        listOf("Zulu", "alpha", "Beta").forEachIndexed { index, title ->
            docs.put(JSONObject().put("name",title).put("playlistId",index))
        }
        val data = JSONObject().put("docs",docs).put("info",JSONObject().put("pages",2))
        fun results(order: BeatSaverOrder, ascending: Boolean, page: Int) =
            QuestCatalog.searchResults(data,Library.Playlists,page,BeatSaverSort(order,ascending))
        val first = results(BeatSaverOrder.Curated,true,0)
        assertEquals(listOf("Zulu","alpha","Beta"),first.items.map { it.name })
        assertTrue(first.hasNext)
        assertFalse(results(BeatSaverOrder.Latest,false,1).hasNext)
        assertEquals(listOf("alpha","Beta","Zulu"),results(BeatSaverOrder.Name,true,0).items.map { it.name })
        assertEquals(listOf("Zulu","Beta","alpha"),results(BeatSaverOrder.Name,false,0).items.map { it.name })
    }
}
