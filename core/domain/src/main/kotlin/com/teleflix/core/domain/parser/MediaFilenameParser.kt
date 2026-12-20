package com.teleflix.core.domain.parser

import com.teleflix.core.domain.model.ChannelCategory
import com.teleflix.core.domain.model.MediaType
import com.teleflix.core.domain.model.ParsedMediaInfo
import java.util.Locale

object MediaFilenameParser {

    private val videoExtensions = setOf(
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "ts", "m2ts", "mpg", "mpeg",
    )

    private val documentExtensions = setOf(
        "pdf", "epub", "mobi", "azw", "azw3", "cbz", "cbr", "docx", "doc", "pptx", "ppt", "txt",
    )

    private val courseChannelKeywords = Regex(
        """(?iu)\b(curso|cursos|aula|aulas|m[oó]dulo|m[eé]todo|m[eé]todos|aluno|alunos|treinamento|mentoria|bootcamp|masterclass|forma[cç][aã]o|academia|escola|workshop)\b""",
    )

    private val libraryChannelKeywords = Regex(
        """(?iu)\b(pdf|pdfs|ebook|ebooks|e-book|e-books|livro|livros|book|books|biblioteca|mang[aá]|mang[aá]s|hq|hqs|quadrinho|quadrinhos|apostila|apostilas|leitura|kindle)\b""",
    )

    private val genericNamePatterns = listOf(
        Regex("^(vid|video|mov|img|document|file|filme|episode|episodio|ep)?[_\\-\\s.]*\\d{3,}$", RegexOption.IGNORE_CASE),
        Regex("^(video|filme|movie|document|arquivo|media|clip|sample)$", RegexOption.IGNORE_CASE),
        Regex("^S\\d{1,2}E\\d{1,3}$", RegexOption.IGNORE_CASE),
        Regex("^T\\d{1,2}E\\d{1,3}$", RegexOption.IGNORE_CASE),
        Regex("^(ep|epis[oó]dio)\\s*\\d{1,3}$", RegexOption.IGNORE_CASE),
    )

    private val seasonEpisodePatterns = listOf(
        Regex("""(?i)\bS(\d{1,2})[.\s_\-]*E(\d{1,3})(?:[.\s_\-]*E\d{1,3})?\b"""),
        Regex("""(?i)\bT(\d{1,2})[.\s_\-]*E(\d{1,3})\b"""),
        Regex("""(?i)\b(\d{1,2})x(\d{1,3})\b"""),
        Regex("""(?i)temporada\s*(\d{1,2})\s*[-–:|,]?\s*epis[oó]dio\s*(\d{1,3})"""),
        Regex("""(?i)season\s*(\d{1,2})\s*[-–:|,]?\s*episode\s*(\d{1,3})"""),
        Regex("""(?i)\btemp\.?\s*(\d{1,2})\s*[-–:|,.\s]*ep\.?\s*(\d{1,3})\b"""),
    )

    private val episodeOnlyPatterns = listOf(
        Regex("""(?i)\bepis[oó]dio\s*(\d{1,3})\b"""),
        Regex("""(?i)\bepisode\s*(\d{1,3})\b"""),
        Regex("""(?i)\bep\.?\s*(\d{1,3})\b"""),
        Regex("""(?i)\s-\s(\d{2,3})(?=\s*[\[\(]|\s*$)"""),
    )

    private val seasonOnlyPattern = Regex("""(?i)(?:\btemporada\s*(\d{1,2})\b|\bseason\s*(\d{1,2})\b|\b(\d{1,2})[ªa]\s*temporada\b|\bS(\d{1,2})\b|\bT(\d{1,2})\b)""")

    private val yearBracketPattern = Regex("""[\(\[]\s*((?:19|20)\d{2})\s*[\)\]]""")
    private val yearBoundaryPattern = Regex("""(?:^|[.\s_\-–])((?:19|20)\d{2})(?=$|[.\s_\-–])""")

    private val qualityPattern = Regex(
        """(?i)\b(2160p|4k|uhd|1080p|720p|480p|360p|hdr10\+?|hdr|web-dl|webdl|webrip|bluray|blu-ray|bdrip|brrip|hdtv|camrip|hdcam|cam)\b""",
    )

    private val audioPatterns = listOf(
        "Dual Áudio" to Regex("""(?i)\bdual[\s._\-]*[aá]udio\b|\bdual\b"""),
        "Dublado" to Regex("""(?i)\bdublado\b|\bdub\b"""),
        "Legendado" to Regex("""(?i)\blegendado\b|\bleg\b|\bsubbed\b"""),
        "Nacional" to Regex("""(?i)\bnacional\b"""),
        "PT-BR" to Regex("""(?i)\bpt[\s._\-]*br\b"""),
    )

    private val noiseTokensPattern = Regex(
        """(?i)\b(x264|x265|h\.?264|h\.?265|hevc|avc|aac\d*(?:\.\d)?|ac3|eac3|ddp?\.?5\.?1|dts|atmos|10bit|8bit|remux|proper|repack|extended|unrated|directors\.?cut|imax|nf|amzn|dsnp|hmax|atvp|globoplay|fullhd|fhd|hd|sd|mp4|mkv|avi|webm|mov|m4v|sub|subs|multi)\b""",
    )

    private val leadingBracketPattern = Regex("""^\s*\[[^\]]+\]\s*""")
    private val bracketContentPattern = Regex("""\[[^\]]*\]""")
    private val urlOrHandlePattern = Regex("""(?i)(https?://\S+|www\.\S+|t\.me/\S+|@\w+)""")
    private val labelPrefixPattern = Regex("""(?i)^(t[ií]tulo|filme|s[eé]rie|anime|nome|title)\s*[:\-–]\s*""")

    fun isVideoDocument(mimeType: String?, fileName: String?): Boolean {
        if (!mimeType.isNullOrBlank() && mimeType.lowercase(Locale.ROOT).startsWith("video/")) {
            return true
        }
        val ext = extractExtension(fileName)
        return ext != null && ext in videoExtensions
    }

    fun isLibraryDocument(mimeType: String?, fileName: String?): Boolean {
        val lowerMime = mimeType?.lowercase(Locale.ROOT).orEmpty()
        if (
            lowerMime == "application/pdf" ||
            lowerMime == "application/epub+zip" ||
            lowerMime == "application/x-mobipocket-ebook" ||
            lowerMime == "application/vnd.amazon.ebook" ||
            lowerMime == "application/vnd.comicbook+zip" ||
            lowerMime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ||
            lowerMime == "application/vnd.openxmlformats-officedocument.presentationml.presentation" ||
            lowerMime == "application/msword"
        ) {
            return true
        }
        val ext = extractExtension(fileName)
        return ext != null && ext in documentExtensions
    }

    fun extractDocumentFormat(fileName: String?, mimeType: String?): String {
        val ext = extractExtension(fileName)?.uppercase(Locale.ROOT)
        if (!ext.isNullOrBlank() && ext.lowercase(Locale.ROOT) in documentExtensions) {
            return ext
        }
        val lowerMime = mimeType?.lowercase(Locale.ROOT).orEmpty()
        return when {
            lowerMime.contains("pdf") -> "PDF"
            lowerMime.contains("epub") -> "EPUB"
            lowerMime.contains("mobi") -> "MOBI"
            lowerMime.contains("word") -> "DOCX"
            lowerMime.contains("presentation") -> "PPTX"
            else -> "DOC"
        }
    }

    fun guessChannelCategory(channelTitle: String): ChannelCategory {
        val normalized = channelTitle.trim()
        return when {
            libraryChannelKeywords.containsMatchIn(normalized) -> ChannelCategory.LIBRARY
            courseChannelKeywords.containsMatchIn(normalized) -> ChannelCategory.COURSES
            else -> ChannelCategory.MOVIES_SERIES
        }
    }

    fun cleanDocumentTitle(fileName: String?, caption: String = ""): String {
        val rawName = stripExtension(fileName?.trim().orEmpty())
            .replace('_', ' ')
            .replace(urlOrHandlePattern, " ")
            .replace(Regex("""\s+"""), " ")
            .trim(' ', '-', '_', '.', '|')

        val captionLine = caption.lineSequence()
            .map { it.trim() }
            .firstOrNull { line ->
                line.length >= 2 &&
                    !line.startsWith("http", ignoreCase = true) &&
                    !line.startsWith("@") &&
                    !line.startsWith("#")
            }
            ?.replace(urlOrHandlePattern, " ")
            ?.replace(Regex("""\s+"""), " ")
            ?.trim(' ', '-', '_', '.', '|')
            .orEmpty()

        val nameLooksGeneric = rawName.length < 3 || isGenericFilename(rawName)
        return when {
            !nameLooksGeneric -> rawName.take(120)
            captionLine.isNotBlank() -> captionLine.take(120)
            rawName.isNotBlank() -> rawName.take(120)
            else -> "Documento sem título"
        }
    }

    fun parse(
        fileName: String?,
        caption: String = "",
        topicTitle: String? = null,
    ): ParsedMediaInfo {
        val rawName = fileName?.trim().orEmpty()
        val firstCaptionLine = extractTitleCandidateFromCaption(caption)
        val combinedMetaSource = listOf(rawName, caption.take(280), topicTitle.orEmpty()).joinToString(" ")

        // Extract season & episode (prefer filename, fallback to caption, then topic)
        var (season, episode) = extractSeasonEpisode(stripExtension(rawName))
        if (season == null && episode == null) {
            val fromCaption = extractSeasonEpisode(firstCaptionLine)
            season = fromCaption.first
            episode = fromCaption.second
        }
        if (season == null && episode == null && !caption.isBlank()) {
            val fromFullCaption = extractSeasonEpisode(caption.take(400))
            season = fromFullCaption.first
            episode = fromFullCaption.second
        }
        if (season == null && !topicTitle.isNullOrBlank()) {
            season = extractSeasonOnly(topicTitle)
        }
        if (season == null && episode != null) {
            season = extractSeasonOnly(rawName) ?: extractSeasonOnly(caption.take(200)) ?: 1
        }

        val mediaType = if (episode != null) MediaType.SERIES else MediaType.MOVIE

        // Extract quality & audio tags (normalize underscores since '_' is a word char in regex)
        val normalizedRawName = rawName.replace('_', ' ')
        val normalizedMetaSource = combinedMetaSource.replace('_', ' ')
        val quality = extractQuality(normalizedRawName) ?: extractQuality(caption.take(280).replace('_', ' '))
        val audioTags = extractAudioTags(normalizedMetaSource)

        // Extract year
        val year = extractYear(rawName)
            ?: extractYear(firstCaptionLine)
            ?: extractYear(caption.take(300))
            ?: extractYear(topicTitle.orEmpty())

        // Choose best title source
        val nameWithoutExt = stripExtension(rawName)
        val cleanedFileTitle = cleanTitleText(nameWithoutExt, cutAtEpisode = true, cutAtYear = true)
        val fileLooksGeneric = isGenericTitle(cleanedFileTitle) || isGenericFilename(nameWithoutExt)

        val rawTitleCandidate = when {
            !fileLooksGeneric && cleanedFileTitle.length >= 2 -> cleanedFileTitle
            !firstCaptionLine.isBlank() -> {
                val cleanedCaption = cleanTitleText(firstCaptionLine, cutAtEpisode = true, cutAtYear = true)
                if (!isGenericTitle(cleanedCaption) && cleanedCaption.length >= 2) {
                    cleanedCaption
                } else {
                    cleanTitleText(topicTitle.orEmpty(), cutAtEpisode = true, cutAtYear = true)
                }
            }
            !topicTitle.isNullOrBlank() -> cleanTitleText(topicTitle, cutAtEpisode = true, cutAtYear = true)
            else -> cleanedFileTitle
        }

        val finalTitle = rawTitleCandidate
            .ifBlank { cleanTitleText(topicTitle.orEmpty(), cutAtEpisode = true, cutAtYear = true) }
            .ifBlank { topicTitle?.trim().orEmpty() }
            .ifBlank { "Sem título" }

        return ParsedMediaInfo(
            cleanTitle = finalTitle,
            mediaType = mediaType,
            year = year,
            seasonNumber = if (mediaType == MediaType.SERIES) (season ?: 1) else null,
            episodeNumber = episode,
            quality = quality,
            audioTags = audioTags,
            rawFileName = rawName,
        )
    }

    fun extractTitleCandidateFromCaption(caption: String): String {
        if (caption.isBlank()) return ""
        val lines = caption.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotBlank() &&
                    !line.startsWith("#") &&
                    !line.startsWith("http", ignoreCase = true) &&
                    !line.startsWith("sinopse", ignoreCase = true) &&
                    !line.startsWith("gênero", ignoreCase = true) &&
                    !line.startsWith("genero", ignoreCase = true) &&
                    !line.startsWith("duração", ignoreCase = true) &&
                    !line.startsWith("duracao", ignoreCase = true) &&
                    !line.startsWith("áudio", ignoreCase = true) &&
                    !line.startsWith("audio", ignoreCase = true) &&
                    !line.startsWith("legenda", ignoreCase = true) &&
                    !line.startsWith("qualidade", ignoreCase = true) &&
                    !line.startsWith("ano", ignoreCase = true) &&
                    !line.startsWith("nota", ignoreCase = true) &&
                    !line.startsWith("@")
            }
        val first = lines.firstOrNull().orEmpty()
        return first
            .replace(Regex("^[\\p{So}\\p{Sk}•▪▸►🎬📺🍿🔥⭐️]+\\s*"), "")
            .replace(labelPrefixPattern, "")
            .trim()
    }

    fun extractSynopsisFromCaption(caption: String): String? {
        if (caption.isBlank()) return null
        val cleanedLines = caption.lines()
            .map { it.trim() }
            .filter { line ->
                line.isNotBlank() &&
                    !urlOrHandlePattern.matches(line) &&
                    !line.startsWith("#")
            }
        if (cleanedLines.isEmpty()) return null

        val synopsisIndex = cleanedLines.indexOfFirst {
            it.contains(Regex("(?i)(sinopse|synopsis|descri[çc][ãa]o|enredo)\\s*[:\\-]"))
        }
        if (synopsisIndex >= 0) {
            val firstLineBody = cleanedLines[synopsisIndex]
                .replace(Regex("(?i)^.*?(sinopse|synopsis|descri[çc][ãa]o|enredo)\\s*[:\\-]\\s*"), "")
                .trim()
            val rest = cleanedLines.drop(synopsisIndex + 1)
                .takeWhile { line ->
                    !line.startsWith("@") &&
                        !line.contains(Regex("(?i)^(gênero|genero|áudio|audio|legenda|qualidade|idioma|tamanho|canal|bot|baixe)\\s*:"))
                }
            val joined = (listOf(firstLineBody) + rest)
                .filter { it.isNotBlank() }
                .joinToString("\n")
                .trim()
            if (joined.length >= 15) return joined
        }

        // Otherwise, if caption has multiple lines or is long enough, use the full cleaned body
        val body = cleanedLines.joinToString("\n")
            .replace(urlOrHandlePattern, "")
            .trim()
        return if (body.length >= 25) body else null
    }

    fun isGenericFilename(nameWithoutExt: String): Boolean {
        val trimmed = nameWithoutExt.trim()
        if (trimmed.isBlank()) return true
        return genericNamePatterns.any { it.matches(trimmed) }
    }

    private fun isGenericTitle(cleaned: String): Boolean {
        val trimmed = cleaned.trim()
        if (trimmed.length < 2) return true
        if (genericNamePatterns.any { it.matches(trimmed) }) return true
        return trimmed.matches(Regex("^\\d+$"))
    }

    private fun extractSeasonEpisode(input: String): Pair<Int?, Int?> {
        if (input.isBlank()) return null to null
        val normalized = input.replace('_', ' ')
        for (pattern in seasonEpisodePatterns) {
            val match = pattern.find(normalized)
            if (match != null) {
                val season = match.groupValues[1].toIntOrNull()
                val episode = match.groupValues[2].toIntOrNull()
                if (season != null && episode != null && season in 0..99 && episode in 0..999) {
                    return season to episode
                }
            }
        }
        for (pattern in episodeOnlyPatterns) {
            val match = pattern.find(normalized)
            if (match != null) {
                val episode = match.groupValues[1].toIntOrNull()
                if (episode != null && episode in 1..999) {
                    val season = extractSeasonOnly(normalized)
                    return season to episode
                }
            }
        }
        return null to null
    }

    private fun extractSeasonOnly(input: String): Int? {
        if (input.isBlank()) return null
        val match = seasonOnlyPattern.find(input) ?: return null
        return match.groupValues.drop(1).firstOrNull { it.isNotBlank() }?.toIntOrNull()
    }

    private fun extractYear(input: String): Int? {
        if (input.isBlank()) return null
        yearBracketPattern.find(input)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let {
            if (it in 1920..2035) return it
        }
        val candidates = yearBoundaryPattern.findAll(input)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1920..2035 }
            .toList()
        return candidates.lastOrNull()
    }

    private fun extractQuality(input: String): String? {
        if (input.isBlank()) return null
        val matches = qualityPattern.findAll(input).map { it.value.uppercase(Locale.ROOT) }.toList()
        val resolution = matches.firstOrNull { it in setOf("2160P", "4K", "UHD", "1080P", "720P", "480P", "360P") }
        val normalizedRes = when (resolution) {
            "2160P", "UHD", "4K" -> "4K"
            else -> resolution
        }
        val source = matches.firstOrNull { it !in setOf("2160P", "4K", "UHD", "1080P", "720P", "480P", "360P") }
        return listOfNotNull(normalizedRes, source).distinct().joinToString(" ").ifBlank { null }
    }

    private fun extractAudioTags(input: String): List<String> {
        if (input.isBlank()) return emptyList()
        val found = mutableListOf<String>()
        for ((label, regex) in audioPatterns) {
            if (regex.containsMatchIn(input)) {
                found.add(label)
            }
        }
        if ("Dual Áudio" in found) {
            found.remove("Dublado")
            found.remove("Legendado")
        }
        return found.distinct()
    }

    private fun cleanTitleText(
        input: String,
        cutAtEpisode: Boolean,
        cutAtYear: Boolean,
    ): String {
        if (input.isBlank()) return ""
        var text = input
            .replace(urlOrHandlePattern, " ")
            .replace(labelPrefixPattern, "")
            .replace(leadingBracketPattern, "")
            .replace(bracketContentPattern, " ")
            .replace('_', ' ')
            .replace('.', ' ')

        if (cutAtEpisode) {
            for (pattern in seasonEpisodePatterns) {
                val match = pattern.find(text)
                if (match != null && match.range.first > 1) {
                    text = text.substring(0, match.range.first)
                }
            }
            for (pattern in episodeOnlyPatterns) {
                val match = pattern.find(text)
                if (match != null && match.range.first > 1) {
                    text = text.substring(0, match.range.first)
                } else if (match != null && match.range.first <= 1) {
                    // Entire filename is just "Ep 01" -> return empty so caption/topic fallback triggers
                    return ""
                }
            }
            val seasonOnlyMatch = seasonOnlyPattern.find(text)
            if (seasonOnlyMatch != null && seasonOnlyMatch.range.first > 1) {
                text = text.substring(0, seasonOnlyMatch.range.first)
            }
        }

        if (cutAtYear) {
            val yearMatch = yearBracketPattern.find(text) ?: yearBoundaryPattern.find(text)
            if (yearMatch != null && yearMatch.range.first > 1) {
                text = text.substring(0, yearMatch.range.first)
            }
        }

        // Cut at first quality or audio token if preceded by a meaningful title;
        // if the entire string starts with quality/audio tags (e.g. "1080p Dublado"), strip them.
        val qualityMatch = qualityPattern.find(text)
        if (qualityMatch != null) {
            text = if (qualityMatch.range.first > 1) {
                text.substring(0, qualityMatch.range.first)
            } else {
                text.replace(qualityPattern, " ")
            }
        }
        for ((_, regex) in audioPatterns) {
            val m = regex.find(text)
            if (m != null) {
                text = if (m.range.first > 1) {
                    text.substring(0, m.range.first)
                } else {
                    text.replace(regex, " ")
                }
            }
        }

        text = text
            .replace(noiseTokensPattern, " ")
            .replace(Regex("""\(\s*\)"""), " ")
            .trim()
            .replace(Regex("""\s*[|\-–:,/]+\s*$"""), "")
            .replace(Regex("""^\s*[|\-–:,/]+\s*"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()

        return text
    }

    private fun extractExtension(fileName: String?): String? {
        if (fileName.isNullOrBlank()) return null
        val dot = fileName.lastIndexOf('.')
        if (dot <= 0 || dot == fileName.lastIndex) return null
        return fileName.substring(dot + 1).lowercase(Locale.ROOT)
    }

    private fun stripExtension(fileName: String): String {
        val ext = extractExtension(fileName) ?: return fileName
        return if (ext in videoExtensions || ext in documentExtensions) {
            fileName.substring(0, fileName.length - ext.length - 1)
        } else {
            fileName
        }
    }
}
