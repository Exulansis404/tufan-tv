package live.tufan.app

import live.tufan.app.model.Kind
import live.tufan.app.sources.DflixSource
import live.tufan.app.sources.DirIndex
import live.tufan.app.sources.FtpBdSource
import live.tufan.app.sources.LiveListSource
import live.tufan.app.sources.MovieMazicSource
import live.tufan.app.util.Names
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Runs every site parser against pages captured from the real servers. */
class ParserTest {
    private fun fx(name: String): String =
        javaClass.classLoader!!.getResource("fx/$name")!!.readText()

    @Test fun moviemazicCards() {
        val items = MovieMazicSource().cards(fx("mazic_list.html"))
        println("mazic cards: ${items.size} first=${items.firstOrNull()}")
        assertTrue(items.size >= 30)
        assertTrue(items.all { it.title.isNotBlank() && it.poster != null })
        assertEquals("A Bug's Life", items.first().title)
        assertEquals("1998", items.first().year)
    }

    @Test fun moviemazicStreams() {
        val m = MovieMazicSource()
        val vod = m.mountSource(fx("mazic_movie.html"))
        println("mazic vod: $vod")
        assertNotNull(vod); assertTrue(vod!!.first.endsWith("playlist.m3u8")); assertTrue(!vod.second)
        val live = m.mountSource(fx("mazic_live.html"))
        println("mazic live: $live")
        assertNotNull(live); assertTrue(live!!.first.contains("index.m3u8?token=")); assertTrue(live.second)
    }

    @Test fun dflixCards() {
        val d = DflixSource()
        val movies = d.cards(fx("dflix_m.html"))
        println("dflix movies: ${movies.size} first=${movies.firstOrNull()}")
        assertTrue(movies.size >= 20)
        assertTrue(movies.all { it.kind == Kind.MOVIE && it.poster != null && !it.poster!!.contains(" ") })
        val series = d.cards(fx("dflix_scat.html"))
        println("dflix series: ${series.size} first=${series.firstOrNull()}")
        assertTrue(series.isNotEmpty())
        assertTrue(series.all { it.kind == Kind.SERIES })
    }

    @Test fun dflixViewHasVideo() {
        val doc = Jsoup.parse(fx("dflix_view.html"), "https://movies.discoveryftp.net/m/view/36797")
        val vids = doc.select("a[href]").map { it.absUrl("href") }.filter { it.contains("discoveryftp.net") && Names.isVideo(it) }
        println("dflix view videos: $vids")
        assertTrue(vids.isNotEmpty())
    }

    @Test fun ftpbd() {
        val f = FtpBdSource()
        val items = f.cards(fx("ftpbd_movies.html"))
        println("ftpbd cards: ${items.size} sample=${items.take(3)}")
        assertTrue(items.size >= 15)
        val media = f.media(fx("ftpbd_colony.html"))
        println("ftpbd media: $media")
        assertTrue(media.isNotEmpty())
        assertTrue(media.first().contains(".m3u8"))
        val ep = f.media(fx("ftpbd_episode.html"))
        println("ftpbd episode: $ep")
        assertTrue(ep.isNotEmpty())
    }

    @Test fun liveList() {
        val ch = LiveListSource("live1", "Live A", "http://172.19.17.28/").parse(fx("live1.html"))
        println("live channels: ${ch.size}")
        ch.forEach { println("  ${it.group} | ${it.title} | ${it.ref} | ${it.poster}") }
        assertTrue(ch.size >= 20)
        assertTrue(ch.none { it.ref.contains("tensportshd") }) // commented-out channel must be skipped
        assertTrue(ch.any { it.group == "Sports" })
        assertTrue(ch.first().poster!!.startsWith("http://172.19.17.28/images/"))
    }

    @Test fun h5aiListing() {
        val a = DirIndex.parse(fx("h5ai_df7.html"), "http://172.16.50.7/DHAKA-FLIX-7/Kolkata%20Bangla%20Movies/%281999%29%20%26%20Before/")
        println("h5ai df7: ${a.size} ${a.take(3)}")
        assertTrue(a.size >= 10 && a.all { it.isDir })
        val b = DirIndex.parse(fx("h5ai_en.html"), "http://172.16.50.7/DHAKA-FLIX-7/English%20Movies/")
        println("h5ai en: ${b.size} ${b.take(3)}")
        assertTrue(b.size >= 10)
        val c = DirIndex.parse(fx("h5ai_disc.html"), "https://cdn1.discoveryftp.net/Movies/Hindi/")
        println("h5ai disc: ${c.size} ${c.take(3)}")
        assertTrue(c.size >= 10)
    }

    @Test fun relaxVideo() {
        val doc = Jsoup.parse(fx("relax_movie.html"), "http://10.100.100.10/index.php/movie/baywatch/")
        val v = doc.select("video[src]").map { it.absUrl("src") }
        println("relax video: $v")
        assertTrue(v.first().endsWith(".mp4"))
    }

    @Test fun names() {
        val cases = listOf(
            "Avatar (2009) EXTENDED 720p BluRay x264 ESub [Dual Audio][Hindi 5.1+English 5.1] -mkvC.mkv" to "Avatar",
            "Baywatch.2017.720p.BluRay.x264-[YTS.AG].mp4" to "Baywatch",
            "Anusandhan (1981) DVDrip [FT BD.NET].mkv" to "Anusandhan",
            "Calcutta 71 (1971) 1080p" to "Calcutta 71",
        )
        cases.forEach { (raw, want) ->
            val got = Names.cleanTitle(raw)
            println("clean: '$raw' -> '$got' year=${Names.year(raw)} q=${Names.quality(raw)}")
            assertEquals(want, got)
        }
        assertEquals("Jailer 2", Names.tidyTitle("Jailer 2 1080p"))
        assertEquals("The Man with the Bag", Names.tidyTitle("The Man with the Bag (2026) Hindi Dubbed I WEBDL"))
        assertEquals("Hindi Dubbed", Names.dubTag("The Man with the Bag (2026) Hindi Dubbed I WEBDL"))
        assertEquals(5, Names.episodeNumber("Stranger Things (2016) - 1x5.mp4"))
        assertEquals(1, Names.episodeNumber("The.Kings.Avatar.S01E01.1080p.mkv"))
        assertEquals(3, Names.seasonNumber("Season 3 1080p"))
    }
}
