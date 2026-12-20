package com.teleflix.core.domain.parser

data class LiveTvChannel(
    val id: String,
    val name: String,
    val streamUrl: String,
    val logoUrl: String? = null,
    val group: String = "Geral",
    val tvgId: String? = null,
    val userAgent: String? = null,
    val referrer: String? = null,
)

object M3uPlaylistParser {

    private val attrPattern = Regex("""([a-zA-Z0-9_-]+)="([^"]*)"""")

    private val groupTranslations = mapOf(
        "general" to "Geral",
        "news" to "Notícias",
        "sports" to "Esportes",
        "entertainment" to "Entretenimento",
        "education" to "Educação",
        "kids" to "Infantil",
        "movies" to "Filmes",
        "series" to "Séries",
        "music" to "Música",
        "religious" to "Religioso",
        "legislative" to "Legislativo",
        "documentary" to "Documentários",
        "culture" to "Cultura",
        "business" to "Negócios",
        "lifestyle" to "Estilo de Vida",
        "science" to "Ciência",
        "travel" to "Viagem",
        "weather" to "Clima",
        "comedy" to "Comédia",
        "family" to "Família",
        "shop" to "Compras",
        "undefined" to "Geral",
    )

    fun parse(content: String): List<LiveTvChannel> {
        if (content.isBlank()) return emptyList()

        val channels = mutableListOf<LiveTvChannel>()
        val seenUrls = mutableSetOf<String>()

        var pendingName: String? = null
        var pendingLogo: String? = null
        var pendingGroup = "Geral"
        var pendingTvgId: String? = null
        var pendingUserAgent: String? = null
        var pendingReferrer: String? = null

        for (rawLine in content.lineSequence()) {
            val line = rawLine.trim()
            if (line.isEmpty()) continue

            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    val attrs = mutableMapOf<String, String>()
                    for (match in attrPattern.findAll(line)) {
                        attrs[match.groupValues[1].lowercase()] = match.groupValues[2].trim()
                    }
                    val commaIdx = line.lastIndexOf(',')
                    pendingName = if (commaIdx >= 0 && commaIdx + 1 < line.length) {
                        line.substring(commaIdx + 1).trim()
                    } else {
                        attrs["tvg-name"].orEmpty()
                    }
                    pendingLogo = attrs["tvg-logo"]?.takeIf { it.startsWith("http", ignoreCase = true) }
                    pendingTvgId = attrs["tvg-id"]?.takeIf { it.isNotBlank() }
                    val rawGroup = attrs["group-title"]
                        ?.substringBefore(';')
                        ?.trim()
                        .orEmpty()
                    pendingGroup = translateGroup(rawGroup)
                    pendingUserAgent = null
                    pendingReferrer = null
                }

                line.startsWith("#EXTVLCOPT:http-user-agent=", ignoreCase = true) -> {
                    pendingUserAgent = line.substringAfter('=').trim().takeIf { it.isNotBlank() }
                }

                line.startsWith("#EXTVLCOPT:http-referrer=", ignoreCase = true) -> {
                    pendingReferrer = line.substringAfter('=').trim().takeIf { it.isNotBlank() }
                }

                line.startsWith("#") -> {
                    // Other comment/directive line
                }

                line.startsWith("http://", ignoreCase = true) || line.startsWith("https://", ignoreCase = true) -> {
                    if (seenUrls.add(line)) {
                        val name = pendingName?.takeIf { it.isNotBlank() } ?: "Canal ${channels.size + 1}"
                        channels.add(
                            LiveTvChannel(
                                id = line.hashCode().toUInt().toString(16),
                                name = name,
                                streamUrl = line,
                                logoUrl = pendingLogo,
                                group = pendingGroup,
                                tvgId = pendingTvgId,
                                userAgent = pendingUserAgent,
                                referrer = pendingReferrer,
                            ),
                        )
                    }
                    pendingName = null
                    pendingLogo = null
                    pendingGroup = "Geral"
                    pendingTvgId = null
                    pendingUserAgent = null
                    pendingReferrer = null
                }
            }
        }

        return channels
    }

    private fun translateGroup(raw: String): String {
        if (raw.isBlank()) return "Geral"
        return groupTranslations[raw.lowercase()] ?: raw
    }
}
