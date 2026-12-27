package live.tufan.app.data

import androidx.compose.ui.graphics.Color

/**
 * Genres for "Browse by genre". TMDB numbers its genres separately for films and shows; [lang] narrows to a
 * language (Bangla drama). Colours are the tile's gradient.
 */
data class GenreDef(val name: String, val movie: Int?, val tv: Int?, val lang: String? = null, val from: Color, val to: Color)

object Genres {
    val all = listOf(
        GenreDef("Action", 28, 10759, null, Color(0xFF7A1F1F), Color(0xFFD9452B)),
        GenreDef("Comedy", 35, 35, null, Color(0xFF6B5A12), Color(0xFFE0B83A)),
        GenreDef("Thriller", 53, 9648, null, Color(0xFF1F2A44), Color(0xFF4F6FB8)),
        GenreDef("Romance", 10749, 18, null, Color(0xFF5A1F3A), Color(0xFFD9568F)),
        GenreDef("Horror", 27, 9648, null, Color(0xFF1A1A1A), Color(0xFF6B6B78)),
        GenreDef("Sci-Fi", 878, 10765, null, Color(0xFF123A44), Color(0xFF2FB3C9)),
        GenreDef("Crime", 80, 80, null, Color(0xFF3A2A1A), Color(0xFFB8803F)),
        GenreDef("Bangla drama", 18, 18, "bn", Color(0xFF1F4A2C), Color(0xFF4FBF74)),
        GenreDef("Kids & family", 10751, 10762, null, Color(0xFF4A2A6B), Color(0xFFA36BE0)),
        GenreDef("Animation", 16, 16, null, Color(0xFF14405A), Color(0xFF3FA7E0)),
    )

    fun byName(name: String) = all.firstOrNull { it.name == name }

    /** The quick filters on a genre page: how to sort, and an optional language. */
    val filters = listOf("Popular", "Newest", "Top rated", "Bangla", "Hindi", "English")
}
