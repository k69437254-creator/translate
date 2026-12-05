package com.aram.pslink

internal fun splitForTranslation(text: String, maxChars: Int = 700): List<String> {
    require(maxChars > 0) { "maxChars must be positive" }
    val normalized = text.trim()
    if (normalized.isEmpty()) return emptyList()
    val paragraphs = normalized.split(Regex("\\n\\s*\\n+")).filter { it.isNotBlank() }
    val chunks = mutableListOf<String>()
    var current = StringBuilder()
    fun push() { if (current.isNotEmpty()) { chunks += current.toString().trim(); current = StringBuilder() } }
    fun addPiece(piece: String) {
        val clean = piece.trim()
        if (clean.isEmpty()) return
        if (current.isNotEmpty() && current.length + clean.length + 1 > maxChars) push()
        if (clean.length <= maxChars) {
            if (current.isNotEmpty()) current.append(' ')
            current.append(clean)
        } else {
            var remaining = clean
            while (remaining.length > maxChars) {
                val protectedPattern = Regex("""\$\{[^}]*}|\{[^}]*}|\[[^]]*]|<[^>]*>|%[A-Za-z0-9_]+""")
                val protectedRanges = protectedPattern.findAll(remaining).map { it.range }.toList()
                var cut = remaining.lastIndexOf(' ', maxChars)
                while (cut >= maxChars / 2 && protectedRanges.any { cut in it }) {
                    cut = remaining.lastIndexOf(' ', cut - 1)
                }
                if (cut < maxChars / 2) {
                    cut = maxChars
                    val protected = protectedRanges.firstOrNull { it.first < cut && it.last >= cut }
                    if (protected != null) cut = protected.range.last + 1
                }
                val part = remaining.substring(0, cut).trim()
                if (part.isNotEmpty()) chunks += part
                remaining = remaining.substring(cut).trimStart()
            }
            if (remaining.isNotEmpty()) { if (current.isNotEmpty()) push(); current.append(remaining) }
        }
    }
    paragraphs.forEach { paragraph ->
        val sentences = paragraph.split(Regex("(?<=[.!?])\\s+"))
        sentences.forEach(::addPiece)
        push()
    }
    push()
    return chunks
}
