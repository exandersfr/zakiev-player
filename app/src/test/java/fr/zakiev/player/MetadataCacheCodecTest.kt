package fr.zakiev.player

import fr.zakiev.player.data.MetadataCacheCodec
import fr.zakiev.player.model.MediaMetadata
import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataCacheCodecTest {

    @Test
    fun roundTripsFrenchMetadataCleanly() {
        val item = MediaMetadata(
            mediaKey = "/storage/emulated/0/Movies/HP6.mkv",
            tmdbId = 767,
            isEpisode = false,
            title = "Harry Potter et le Prince de sang-mêlé",
            originalTitle = "Harry Potter and the Half-Blood Prince",
            year = "2009",
            rating = 7.7,
            runtimeMinutes = 153,
            genres = listOf("Aventure", "Fantastique"),
            overview = "L'étau démoniaque de Voldemort se resserre...\nLigne 2\tavec tabulation.",
            director = "David Yates",
            cast = listOf("Daniel Radcliffe", "Emma Watson", "Rupert Grint"),
            posterUrl = "https://image.tmdb.org/t/p/w500/poster.jpg",
            backdropUrl = "https://image.tmdb.org/t/p/w780/backdrop.jpg",
            fetchedAt = 1_700_000_000L,
        )

        val encoded = MetadataCacheCodec.encode(listOf(item))
        val decoded = MetadataCacheCodec.decode(encoded)
        assertEquals(1, decoded.size)
        assertEquals(item, decoded[item.mediaKey])
    }
}
