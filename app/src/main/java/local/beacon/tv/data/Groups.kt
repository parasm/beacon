package local.beacon.tv.data

/** A bundle of provider categories that share a prefix, e.g. every "US| ..." category. */
data class Group(val key: String, val label: String, val categories: List<Category>)

/**
 * Big providers ship hundreds of categories named "US| NEWS", "UK| SPORTS" and so on,
 * which is unusable as one flat list on a TV remote. This folds them into a short list
 * of regions, and tidies the names that are shown once you are inside one.
 */
object Groups {
    const val OTHER = "@other"

    private const val MIN_CATEGORIES = 40
    private const val MIN_SHARED_WORD = 3

    // "US| NEWS", "US: NEWS", "|EN| ACTION", "[EN] ACTION", "EN - ACTION"
    private val CATEGORY_PREFIX = Regex("""^\s*[|\[(]?\s*([\p{L}\p{N}/+&]{2,8})\s*(?:[|:\])]|\s-\s)\s*(\S.*)$""")
    private val CHANNEL_PREFIX = Regex("""^\s*[\p{L}\p{N}/+&]{2,8}\s*\|\s*(\S.*)$""")
    private val SEPARATOR = Regex("""^\s*[#=*~_\-•●◆★▬■]{2,}\s*(.*?)\s*[#=*~_\-•●◆★▬■]{2,}\s*$""")

    private val LABELS = mapOf(
        "US" to "United States", "USA" to "United States", "UK" to "United Kingdom", "CA" to "Canada",
        "EN" to "English", "FIN" to "Finland", "SWE" to "Sweden", "NOR" to "Norway", "DEN" to "Denmark",
        "AU" to "Australia", "NZ" to "New Zealand", "IE" to "Ireland", "DE" to "Germany", "FR" to "France",
        "IT" to "Italy", "ES" to "Spain", "PT" to "Portugal", "NL" to "Netherlands", "BE" to "Belgium",
        "AT" to "Austria", "CH" to "Switzerland", "SE" to "Sweden", "NO" to "Norway", "DK" to "Denmark",
        "FI" to "Finland", "IS" to "Iceland", "PL" to "Poland", "CZ" to "Czechia", "SK" to "Slovakia",
        "HU" to "Hungary", "RO" to "Romania", "BG" to "Bulgaria", "GR" to "Greece", "TR" to "Turkey",
        "RU" to "Russia", "UKR" to "Ukraine", "AL" to "Albania", "HR" to "Croatia", "RS" to "Serbia",
        "MK" to "North Macedonia", "BR" to "Brazil", "MX" to "Mexico", "IN" to "India", "IR" to "Iran",
        "AR" to "Arabic", "LAT" to "Latin America", "AFR" to "Africa", "ASIA" to "Asia", "EU" to "Europe",
        "EXYU" to "Ex-Yugoslavia", "CRB" to "Caribbean",
    )

    /** "US| NEWS NETWORK" -> ("US", "NEWS NETWORK"); a name with no prefix -> (null, name). */
    fun splitCategory(name: String): Pair<String?, String> {
        val match = CATEGORY_PREFIX.find(name) ?: return null to name.trim()
        return match.groupValues[1].uppercase() to match.groupValues[2].trim()
    }

    /** "US| ABC NEWS" -> "ABC NEWS". Only a "|" prefix is dropped, so "NBA: Lakers" keeps its meaning. */
    fun channelName(name: String): String =
        CHANNEL_PREFIX.find(name)?.groupValues?.get(1)?.trim() ?: name.trim()

    /**
     * Providers pad channel lists with unplayable divider rows such as "##### NEWS #####".
     * Returns the divider's title, or null when [name] is a normal channel.
     */
    fun separatorTitle(name: String): String? = SEPARATOR.find(name)?.groupValues?.get(1)?.trim()

    /** The regions for [categories] in provider order, or an empty list when a flat list reads better. */
    fun build(categories: List<Category>): List<Group> {
        if (categories.size <= MIN_CATEGORIES) return emptyList()
        val splits = categories.map { splitCategory(it.name) }

        // Names with no prefix ("SWEDEN SPORT", "SWEDEN MAX") group on a shared first word instead.
        val firstWords = HashMap<String, Int>()
        splits.forEach { (prefix, rest) ->
            if (prefix == null) firstWord(rest)?.let { firstWords[it] = (firstWords[it] ?: 0) + 1 }
        }

        val members = LinkedHashMap<String, MutableList<Category>>()
        val labels = HashMap<String, String>()
        categories.forEachIndexed { index, category ->
            val (prefix, rest) = splits[index]
            val word = if (prefix == null) firstWord(rest) else null
            val key: String
            val shown: String
            when {
                prefix != null -> {
                    key = prefix
                    shown = rest
                    labels.getOrPut(key) { LABELS[key] ?: key }
                }

                word != null && (firstWords[word] ?: 0) >= MIN_SHARED_WORD -> {
                    key = word
                    shown = rest.substring(word.length).trim().ifEmpty { rest }
                    labels.getOrPut(key) { LABELS[key] ?: titleCase(word) }
                }

                else -> {
                    key = OTHER
                    shown = rest
                }
            }
            members.getOrPut(key) { ArrayList() } += Category(category.id, shown)
        }

        // Different spellings of one region ("FI| ..." and "FINLAND ...") become a single entry.
        val byLabel = LinkedHashMap<String, Group>()
        members.forEach { (key, list) ->
            if (key == OTHER) return@forEach
            val label = labels[key] ?: key
            val existing = byLabel[label.lowercase()]
            byLabel[label.lowercase()] = existing?.copy(categories = existing.categories + list) ?: Group(key, label, list)
        }
        val groups = byLabel.values + listOfNotNull(members[OTHER]?.let { Group(OTHER, "More", it) })
        if (groups.size < 3 || groups.size > categories.size * 0.6) return emptyList()
        return groups
    }

    private fun firstWord(text: String): String? =
        text.trim().substringBefore(' ').uppercase().takeIf { it.length >= 2 && it != text.trim().uppercase() }

    private fun titleCase(word: String): String =
        if (word.length > 3 && word.all { it.isLetter() }) word.lowercase().replaceFirstChar { it.uppercase() } else word
}
