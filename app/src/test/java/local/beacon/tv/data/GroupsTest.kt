package local.beacon.tv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.io.StringReader
import java.nio.file.Files

class GroupsTest {

    private fun categories(vararg names: String) = names.mapIndexed { index, name -> Category((index + 1).toString(), name) }

    /** Enough filler to pass the "is this provider big enough to need regions" threshold. */
    private fun bigProvider(): List<Category> {
        val names = ArrayList<String>()
        names += listOf("24/7 MOVIES & SERIES", "24/7 DRAMA VIP", "24/7 KIDS", "4K UHD 3840P")
        names += listOf("US| NEWS NETWORK", "US| ENTERTAINMENT", "US| SPORTS NETWORK", "UK| SKY STORE", "UK| SPORTS")
        names += listOf("SWEDEN HD & HEVC", "SWEDEN SPORT HD", "SWEDEN MAX PPV", "WORLD LIVE SPORTS")
        repeat(15) { names += "DE| KANAL $it" }
        repeat(15) { names += "FR: CHAINE $it" }
        return categories(*names.toTypedArray())
    }

    @Test
    fun `category prefix is split off`() {
        assertEquals("US" to "NEWS NETWORK", Groups.splitCategory("US| NEWS NETWORK"))
        assertEquals("EXYU" to "SPORT", Groups.splitCategory("exyu : SPORT"))
        assertEquals(null to "24/7 MOVIES & SERIES", Groups.splitCategory("24/7 MOVIES & SERIES"))
        assertEquals("GR" to "ΓΕΝΙΚΆ/GENERAL", Groups.splitCategory("GR| ΓΕΝΙΚΆ/GENERAL"))
        assertEquals("EN" to "BROADWAY/MUSICAL", Groups.splitCategory("|EN| BROADWAY/MUSICAL"))
        assertEquals("FR" to "ACTION", Groups.splitCategory("[FR] ACTION"))
        assertEquals("NL" to "FILMS", Groups.splitCategory("NL - FILMS"))
        assertEquals(null to "SCI-FI & FANTASY", Groups.splitCategory("SCI-FI & FANTASY"))
    }

    @Test
    fun `channel names lose only a pipe prefix`() {
        assertEquals("ABC NEWS", Groups.channelName("US| ABC NEWS"))
        assertEquals("NESN HD (bk)", Groups.channelName("US|  NESN HD (bk)"))
        assertEquals("NBA: Lakers vs Celtics", Groups.channelName("NBA: Lakers vs Celtics"))
        assertEquals("TC+ 90:", Groups.channelName("TC+ 90:"))
        assertEquals("BBC One", Groups.channelName(" BBC One "))
    }

    @Test
    fun `divider rows are recognised`() {
        assertEquals("NEWS NETWORK", Groups.separatorTitle("##### NEWS NETWORK #####"))
        assertEquals("SPORTS", Groups.separatorTitle("--- SPORTS ---"))
        assertEquals("", Groups.separatorTitle("##########"))
        assertNull(Groups.separatorTitle("US| ABC NEWS"))
        assertNull(Groups.separatorTitle("E! ENTERTAINMENT"))
        assertNull(Groups.separatorTitle("#1 HITS"))
    }

    @Test
    fun `big provider folds into regions in provider order`() {
        val groups = Groups.build(bigProvider())
        assertEquals(listOf("24/7", "US", "UK", "SWEDEN", "DE", "FR", Groups.OTHER), groups.map { it.key })
        assertEquals(listOf("24/7", "United States", "United Kingdom", "Sweden", "Germany", "France", "More"), groups.map { it.label })
        assertEquals(listOf("NEWS NETWORK", "ENTERTAINMENT", "SPORTS NETWORK"), groups[1].categories.map { it.name })
        assertEquals(listOf("HD & HEVC", "SPORT HD", "MAX PPV"), groups[3].categories.map { it.name })
        // One-off names with no shared prefix collect at the end.
        assertEquals(listOf("4K UHD 3840P", "WORLD LIVE SPORTS"), groups.last().categories.map { it.name })
        // Ids are untouched, so a category can still be fetched from the server.
        assertEquals("5", groups[1].categories.first().id)
        assertEquals(bigProvider().size, groups.sumOf { it.categories.size })
    }

    @Test
    fun `two spellings of one region merge`() {
        val names = ArrayList<String>()
        repeat(20) { names += "FI| KANAVA $it" }
        repeat(20) { names += "DE| KANAL $it" }
        repeat(4) { names += "FINLAND PPV $it" }
        repeat(4) { names += "US| NEWS $it" }
        val groups = Groups.build(categories(*names.toTypedArray()))
        assertEquals(listOf("Finland", "Germany", "United States"), groups.map { it.label })
        assertEquals(24, groups[0].categories.size)
        assertEquals("FI", groups[0].key)
    }

    @Test
    fun `small or unprefixed providers stay flat`() {
        assertTrue(Groups.build(categories("News", "Sports", "Movies", "Kids")).isEmpty())
        assertTrue(Groups.build((1..80).map { Category(it.toString(), "Channel pack $it x") }.map { it.copy(name = "N${it.id} pack") }).isEmpty())
    }

    @Test
    fun `account lists allowed formats`() {
        val account = XtreamParser.account(
            XtreamParser.reader(StringReader("""{"user_info":{"auth":1,"status":"Active","allowed_output_formats":["m3u8","TS","rtmp"]}}""")),
        )
        assertEquals(listOf("m3u8", "ts", "rtmp"), account.formats)
    }

    @Test
    fun `live dividers become headers and empty ones are dropped`() {
        val json = """[
            {"num":1,"name":"##### NEWS NETWORK #####","stream_id":1,"category_id":"5"},
            {"num":2,"name":"US| ABC NEWS","stream_id":2,"category_id":"5"},
            {"num":3,"name":"#########","stream_id":3,"category_id":"5"}
        ]"""
        val live = XtreamParser.streams(XtreamParser.reader(StringReader(json)), Kind.LIVE)
        assertEquals(listOf("NEWS NETWORK" to true, "US| ABC NEWS" to false), live.map { it.name to it.header })
        // Movies are never treated as dividers.
        val movies = XtreamParser.streams(XtreamParser.reader(StringReader(json)), Kind.VOD)
        assertEquals(3, movies.size)
        assertTrue(movies.none { it.header })
    }

    @Test
    fun `disk cache serves fresh copies and falls back to stale ones`() {
        val dir = Files.createTempDirectory("beacon-cache").toFile()
        try {
            var downloads = 0
            fun fetch(cache: DiskCache, body: String?): String = cache.get(
                key = "k",
                download = { file: File ->
                    downloads++
                    file.writeText(body ?: throw IOException("offline"))
                },
                parse = { file: File -> file.readText().also { if (it == "garbage") throw IOException("unreadable") } },
                keep = { it.isNotEmpty() },
            )

            val fresh = DiskCache(dir, maxAgeMs = 60_000)
            assertEquals("one", fetch(fresh, "one"))
            assertEquals("one", fetch(fresh, "two")) // still fresh: no second download
            assertEquals(1, downloads)

            val expired = DiskCache(dir, maxAgeMs = -1)
            assertEquals("one", fetch(expired, null)) // server down: stale copy wins
            assertEquals("one", fetch(expired, "garbage")) // bad reply is not kept
            assertEquals("three", fetch(expired, "three"))
            assertEquals("three", fetch(fresh, null))

            assertEquals("", fetch(expired, "")) // empty result is returned but not kept
            assertEquals("three", fetch(fresh, null))

            fresh.clear()
            assertTrue(runCatching { fetch(fresh, null) }.isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }
}
