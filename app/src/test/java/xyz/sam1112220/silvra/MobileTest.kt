package xyz.sam1112220.silvra

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import xyz.sam1112220.silvra.core.library.FolderScan
import xyz.sam1112220.silvra.data.EpisodeParsing
import xyz.sam1112220.silvra.data.FileNames

class MobileTest {
    @Test fun sanitisesFileNames() {
        assertEquals("a b c-poster.jpg", FileNames.sanitize("a:b?c-poster.jpg"))
        assertEquals("_CON.jpg", FileNames.sanitize("CON.jpg"))
        assertEquals("name", FileNames.sanitize("name. . "))
        assertEquals("untitled", FileNames.sanitize("///"))
        assertTrue(FileNames.sanitize("长".repeat(200) + ".jpg").toByteArray().size <= 200)
    }

    private fun folder(kind: String, season: Int = -1) = FolderScan("Shows/X", "smb://n/s/Shows/X/", kind, "某剧", 0, null, emptyList(), season, false, emptyMap(), emptyList())

    @Test fun localRulesPerFolder() {
        val ep = EpisodeParsing.local(folder("series"), "某剧.S01E02.mkv")
        assertTrue(ep.recognized); assertEquals(1, ep.season); assertEquals(2, ep.episode); assertEquals("某剧", ep.displayTitle)
        val raw = EpisodeParsing.local(folder("series"), "random_upload.mkv")
        assertFalse(raw.recognized); assertEquals("random_upload.mkv", raw.displayTitle)
        val seasonDir = EpisodeParsing.local(folder("series", 3), "05.mkv")
        assertEquals(3, seasonDir.season); assertEquals(5, seasonDir.episode)
        val movie = EpisodeParsing.local(folder("collection"), "Inception.2010.1080p.mkv")
        assertTrue(movie.recognized); assertEquals("Inception", movie.displayTitle); assertEquals(2010, movie.year)
        assertTrue(EpisodeParsing.SYSTEM_PROMPT.contains("ONE JSON object"))
    }
}
