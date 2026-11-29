package app.cleanswap

object Matcher {
    private val junk = Regex("[^\\p{L}\\p{N}]+")

    /** Регистр, «ё», знаки препинания и лишние пробелы не важны. */
    fun normalize(s: String): String =
        s.lowercase().replace('ё', 'е').replace(junk, " ").trim()

    /**
     * Название должно совпасть полностью. Исполнитель в правиле может быть
     * одним из нескольких в треке; пустой исполнитель подходит любому.
     */
    fun find(rules: List<Rule>, artist: String, title: String): Rule? {
        val t = normalize(title)
        val a = " ${normalize(artist)} "
        return rules.firstOrNull {
            val ruleArtist = normalize(it.artist)
            normalize(it.title) == t && (ruleArtist.isEmpty() || a.contains(" $ruleArtist "))
        }
    }
}
