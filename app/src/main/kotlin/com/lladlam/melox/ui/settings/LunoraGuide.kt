package com.lladlam.melox.ui.settings

private val wordBreak = Regex("\\s+")
private fun String.guideKey() = lowercase().filter { it.isLetterOrDigit() }

/** The first pair names the section. Each remaining pair describes one user action. */
internal data class GuideEntry(val title: String, val description: String)

internal data class GuideSection(
    val title: String,
    val summary: String,
    val entries: List<GuideEntry>,
) {
    fun matching(query: String): GuideSection? {
        if (query.isBlank()) return this
        // Also match common input such as QQ音乐, WiFi and 3D卡片 without separators.
        val terms = query.split(wordBreak).map { it.guideKey() }.filter(String::isNotEmpty)
        if (terms.isEmpty()) return null
        val heading = title.guideKey()
        val hits = entries.filter { entry ->
            val text = (entry.title + entry.description).guideKey()
            terms.all { it in heading || it in text }
        }
        return when {
            hits.isNotEmpty() -> copy(entries = hits)
            terms.all { it in heading || it in summary.guideKey() } -> this
            else -> null
        }
    }

    companion object {
        fun fromLabels(labels: Array<String>) = GuideSection(
            labels[0], labels[1],
            labels.drop(2).chunked(2).map { GuideEntry(it.first(), it.getOrNull(1).orEmpty()) },
        )
    }
}
