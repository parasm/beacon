package local.beacon.tv.data

import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.StringReader

class XtreamTest {

    private fun reader(json: String) = XtreamParser.reader(StringReader(json))

    // ------------------------------------------------------------- account

    @Test
    fun `account accepts numeric and string fields`() {
        val a = XtreamParser.account(
            reader("""{"user_info":{"auth":1,"status":"Active","exp_date":"1798761600","max_connections":"2","active_cons":0},"server_info":{"url":"x"}}"""),
        )
        assertEquals("Active", a.status)
        assertEquals(1798761600L, a.expiresAtSec)
        assertEquals("2", a.maxConnections)
        assertEquals("0", a.activeConnections)
    }

    @Test
    fun `account with null expiry means no expiry`() {
        val a = XtreamParser.account(reader("""{"user_info":{"auth":1,"status":"Active","exp_date":null}}"""))
        assertNull(a.expiresAtSec)
    }

    @Test
    fun `rejected login raises AuthException`() {
        assertThrows(AuthException::class.java) {
            XtreamParser.account(reader("""{"user_info":{"auth":0}}"""))
        }
    }

    @Test
    fun `non xtream reply is reported clearly`() {
        assertThrows(IOException::class.java) { XtreamParser.account(reader("""[]""")) }
        assertThrows(IOException::class.java) { XtreamParser.account(reader("""{"hello":"world"}""")) }
    }

    // ---------------------------------------------------------- categories

    @Test
    fun `categories from array with mixed id types`() {
        val list = XtreamParser.categories(
            reader("""[{"category_id":"12","category_name":" News ","parent_id":0},{"category_id":7,"category_name":"Sports"},{"category_name":"no id"}]"""),
        )
        assertEquals(listOf(Category("12", "News"), Category("7", "Sports")), list)
    }

    @Test
    fun `categories from index keyed object`() {
        val list = XtreamParser.categories(
            reader("""{"1":{"category_id":"3","category_name":"Kids"},"2":{"category_id":"4","category_name":"Docs"}}"""),
        )
        assertEquals(listOf("3", "4"), list.map { it.id })
    }

    @Test
    fun `error object instead of list gives empty list`() {
        assertTrue(XtreamParser.categories(reader("""{"user_info":{"auth":0}}""")).isEmpty())
        assertTrue(XtreamParser.categories(reader("""false""")).isEmpty())
    }

    // -------------------------------------------------------------- streams

    @Test
    fun `live streams tolerate nulls numbers and unknown nested fields`() {
        val json = """[
            {"num":1,"name":"BBC One","stream_type":"live","stream_id":101,"stream_icon":"http://img/bbc.png","epg_channel_id":null,"category_id":"12","category_ids":[12,13],"tv_archive":0},
            {"num":"2","name":null,"stream_id":"102","stream_icon":"","category_id":7},
            {"num":3,"name":"missing id"}
        ]"""
        val list = XtreamParser.streams(reader(json), Kind.LIVE)
        assertEquals(2, list.size)
        assertEquals(Stream("101", "BBC One", "http://img/bbc.png", "12", null, 1), list[0])
        assertEquals(Stream("102", "Untitled", null, "7", null, 2), list[1])
    }

    @Test
    fun `movies keep their container extension`() {
        val list = XtreamParser.streams(
            reader("""[{"num":1,"name":"Film","stream_id":55,"stream_icon":"https://img/f.jpg","rating":7.5,"container_extension":"mkv","category_id":"9"}]"""),
            Kind.VOD,
        )
        assertEquals("mkv", list.single().ext)
        assertEquals("https://img/f.jpg", list.single().icon)
    }

    @Test
    fun `series use series_id and cover`() {
        val list = XtreamParser.streams(
            reader("""[{"num":1,"name":"Show","series_id":900,"cover":"http://img/s.jpg","backdrop_path":["http://a","http://b"],"category_id":"4"}]"""),
            Kind.SERIES,
        )
        assertEquals(Stream("900", "Show", "http://img/s.jpg", "4", null, 1), list.single())
    }

    // ---------------------------------------------------------- series info

    @Test
    fun `series info with season keyed object`() {
        val json = """{
            "seasons":[{"season_number":1}],
            "info":{"name":"Show","cover":"http://img/s.jpg","plot":"A plot.","backdrop_path":[]},
            "episodes":{
                "2":[{"id":"21","episode_num":1,"title":"S2 Opener","container_extension":"mp4","info":[],"season":2}],
                "1":[
                    {"id":"12","episode_num":"2","title":"Second","container_extension":"mkv","info":{"plot":"Ep plot","duration":"00:42:00"},"season":1},
                    {"id":11,"episode_num":1,"title":"","container_extension":"mkv","info":{"movie_image":"x"}}
                ]
            }
        }"""
        val info = XtreamParser.seriesInfo(reader(json))
        assertEquals("A plot.", info.plot)
        assertEquals("http://img/s.jpg", info.cover)
        assertEquals(listOf(1, 2), info.seasons.map { it.number })
        val first = info.seasons[0].episodes
        assertEquals(listOf("11", "12"), first.map { it.id })
        assertEquals("Episode 1", first[0].title)
        assertEquals(1, first[0].season)
        assertEquals("Ep plot", first[1].plot)
        assertEquals("mp4", info.seasons[1].episodes.single().ext)
    }

    @Test
    fun `series info with episodes as array of arrays`() {
        val json = """{"info":[],"episodes":[[{"id":"1","episode_num":1,"title":"A"}],[{"id":"2","episode_num":1,"title":"B"}]]}"""
        val info = XtreamParser.seriesInfo(reader(json))
        assertEquals(listOf(1, 2), info.seasons.map { it.number })
        assertEquals("B", info.seasons[1].episodes.single().title)
    }

    @Test
    fun `series info with no episodes`() {
        assertTrue(XtreamParser.seriesInfo(reader("""{"info":{"name":"x"},"episodes":[]}""")).seasons.isEmpty())
        assertTrue(XtreamParser.seriesInfo(reader("""[]""")).seasons.isEmpty())
    }

    // ------------------------------------------------------------------ epg

    @Test
    fun `short epg decodes base64 and sorts by start`() {
        // "TmV3cyBhdCBUZW4=" = "News at Ten", "V2VhdGhlcg==" = "Weather", "TGF0ZSBuZXdz" = "Late news"
        val json = """{"epg_listings":[
            {"id":"2","title":"V2VhdGhlcg==","description":"","start_timestamp":"1700003600","stop_timestamp":"1700005400"},
            {"id":"1","title":"TmV3cyBhdCBUZW4=","description":"TGF0ZSBuZXdz","start_timestamp":1700000000,"stop_timestamp":1700003600},
            {"id":"3","title":"","start_timestamp":"1700005400","stop_timestamp":"1700009000"}
        ]}"""
        val list = XtreamParser.shortEpg(reader(json))
        assertEquals(listOf("News at Ten", "Weather"), list.map { it.title })
        assertEquals("Late news", list[0].description)
        assertEquals(1_700_000_000_000L, list[0].startMs)
        assertEquals(1_700_003_600_000L, list[0].endMs)
    }

    @Test
    fun `epg text that is not base64 is kept as is`() {
        assertEquals("Match of the Day!", XtreamParser.decodeText("Match of the Day!"))
        assertEquals("", XtreamParser.decodeText(null))
    }

    @Test
    fun `empty epg`() {
        assertTrue(XtreamParser.shortEpg(reader("""{"epg_listings":[]}""")).isEmpty())
        assertTrue(XtreamParser.shortEpg(reader("""[]""")).isEmpty())
    }

    // ----------------------------------------------------------------- urls

    @Test
    fun `server address is normalized`() {
        assertEquals("http://example.com:8080", XtreamUrls.normalizeServer(" example.com:8080/ "))
        assertEquals("http://example.com", XtreamUrls.normalizeServer("http://example.com:80/"))
        assertEquals("https://example.com", XtreamUrls.normalizeServer("https://example.com/player_api.php?username=a&password=b"))
        assertEquals("http://example.com:2052/panel", XtreamUrls.normalizeServer("http://example.com:2052/panel/get.php?username=a"))
    }

    @Test
    fun `login is extracted from a pasted m3u link`() {
        val c = XtreamUrls.credentialsFromLink("http://example.com:8080/get.php?username=alice&password=s3cret&type=m3u_plus&output=ts")
        assertEquals(Credentials("http://example.com:8080", "alice", "s3cret"), c)
        assertNull(XtreamUrls.credentialsFromLink("http://example.com:8080"))
        assertNull(XtreamUrls.credentialsFromLink(""))
    }

    @Test
    fun `stream urls follow the xtream layout`() {
        val api = XtreamApi(Credentials("example.com:8080", "alice", "p w/d"), OkHttpClient(), "test")
        assertEquals("http://example.com:8080/live/alice/p%20w%2Fd/101.ts", api.liveUrl("101", "ts"))
        assertEquals("http://example.com:8080/live/alice/p%20w%2Fd/101.m3u8", api.liveUrl("101", "m3u8"))
        assertEquals("http://example.com:8080/movie/alice/p%20w%2Fd/55.mkv", api.movieUrl("55", "mkv"))
        assertEquals("http://example.com:8080/series/alice/p%20w%2Fd/21.mp4", api.episodeUrl("21", null))
    }

    @Test
    fun `invalid server address is rejected`() {
        assertThrows(IOException::class.java) {
            XtreamApi(Credentials("http://exa mple", "a", "b"), OkHttpClient(), "test")
        }
    }
}
