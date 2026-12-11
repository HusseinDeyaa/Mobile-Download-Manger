package com.example.data

object M3uParser {

    private val attrRegex = Regex("""([a-zA-Z0-9_-]+)\s*=\s*"([^"]*)"""")

    fun parse(content: String): List<TvChannel> {
        val cleanContent = content.removePrefix("\uFEFF")
        val lines = cleanContent.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toList()

        val channels = mutableListOf<TvChannel>()
        var pendingName: String? = null
        var pendingGroup: String = "عامة"
        var pendingLogo: String? = null
        var hasPendingExtInf = false

        for (line in lines) {
            when {
                line.startsWith("#EXTM3U", ignoreCase = true) -> continue
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    hasPendingExtInf = true
                    val attrs = parseAttributes(line)
                    pendingGroup = attrs["group-title"]?.takeIf { it.isNotBlank() } ?: "عامة"
                    pendingLogo = attrs["tvg-logo"]?.takeIf { it.isNotBlank() }

                    val commaIndex = line.lastIndexOf(',')
                    val titleAfterComma = if (commaIndex in 0 until line.lastIndex) {
                        line.substring(commaIndex + 1).trim()
                    } else {
                        ""
                    }
                    pendingName = titleAfterComma.ifBlank {
                        attrs["tvg-name"]?.takeIf { it.isNotBlank() }
                    }
                }
                line.startsWith("#") -> {
                    // Skip directives such as #EXTVLCOPT, #KODIPROP, #EXTGRP
                    if (line.startsWith("#EXTGRP:", ignoreCase = true)) {
                        val grp = line.substringAfter(':').trim()
                        if (grp.isNotEmpty()) pendingGroup = grp
                    }
                }
                isStreamLine(line) -> {
                    val number = channels.size + 1
                    val resolvedName = pendingName?.takeIf { it.isNotBlank() }
                        ?: deriveNameFromUrl(line, number)
                    channels.add(
                        TvChannel(
                            id = "${number}_${line.hashCode()}",
                            number = number,
                            name = resolvedName,
                            streamUrl = line,
                            groupTitle = pendingGroup,
                            logoUrl = pendingLogo
                        )
                    )
                    pendingName = null
                    pendingGroup = "عامة"
                    pendingLogo = null
                    hasPendingExtInf = false
                }
                hasPendingExtInf -> {
                    // Non-standard relative or local stream URI
                    val number = channels.size + 1
                    channels.add(
                        TvChannel(
                            id = "${number}_${line.hashCode()}",
                            number = number,
                            name = pendingName ?: "Channel $number",
                            streamUrl = line,
                            groupTitle = pendingGroup,
                            logoUrl = pendingLogo
                        )
                    )
                    pendingName = null
                    pendingGroup = "عامة"
                    pendingLogo = null
                    hasPendingExtInf = false
                }
            }
        }
        return channels
    }

    private fun parseAttributes(extInfLine: String): Map<String, String> {
        val headerPart = extInfLine.substringBeforeLast(',', extInfLine)
        val map = mutableMapOf<String, String>()
        for (match in attrRegex.findAll(headerPart)) {
            val key = match.groupValues[1].lowercase()
            val value = match.groupValues[2].trim()
            map[key] = value
        }
        return map
    }

    private fun isStreamLine(line: String): Boolean {
        val lower = line.lowercase()
        return lower.startsWith("http://") ||
            lower.startsWith("https://") ||
            lower.startsWith("rtsp://") ||
            lower.startsWith("rtmp://") ||
            lower.startsWith("udp://") ||
            lower.startsWith("rtp://") ||
            lower.startsWith("mms://")
    }

    private fun deriveNameFromUrl(url: String, number: Int): String {
        val segment = url.substringAfterLast('/', "")
            .substringBefore('?')
            .substringBefore('.')
            .trim()
        return if (segment.length in 2..36) segment else "Channel ${number.toString().padStart(2, '0')}"
    }
}
