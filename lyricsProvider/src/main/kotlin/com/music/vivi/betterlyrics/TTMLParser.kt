package com.music.vivi.betterlyrics

import org.w3c.dom.Element
import org.w3c.dom.Node
import javax.xml.parsers.DocumentBuilderFactory

object TTMLParser {
    
    data class ParsedLine(
        val text: String,
        val startTime: Double,
        val words: List<ParsedWord>,
        val agent: String? = null,
        val isBackground: Boolean = false,
        val backgroundLines: List<ParsedLine> = emptyList(),
        val endTime: Double? = null,
        val translation: String? = null,
        val romanization: String? = null,
    )
    
    data class ParsedWord(
        val text: String,
        val startTime: Double,
        val endTime: Double
    )
    
    private data class SpanInfo(
        val text: String,
        val startTime: Double,
        val endTime: Double,
        val hasTrailingSpace: Boolean
    )
    
    // Helper function to get attribute by local name (handles namespace prefixes)
    private fun Element.getAttributeByLocalName(localName: String): String {
        // First try namespace-aware lookup
        val nsValue = getAttributeNS("http://www.w3.org/ns/ttml#metadata", localName)
        if (nsValue.isNotEmpty()) return nsValue
        
        // Then try with common prefixes
        val prefixedValue = getAttribute("ttm:$localName")
        if (prefixedValue.isNotEmpty()) return prefixedValue
        
        // Finally, search through all attributes
        val attrs = attributes
        for (i in 0 until attrs.length) {
            val attr = attrs.item(i)
            val attrName = attr.nodeName ?: continue
            if (attrName == localName || attrName.endsWith(":$localName")) {
                return attr.nodeValue ?: ""
            }
        }
        return ""
    }
    
    fun parseTTML(ttml: String): List<ParsedLine> {
        val lines = mutableListOf<ParsedLine>()
        
        try {
            val factory = DocumentBuilderFactory.newInstance()
            factory.isNamespaceAware = true
            val builder = factory.newDocumentBuilder()
            val normalizedXml = bindMissingPrefixes(ttml)
            val doc = builder.parse(normalizedXml.byteInputStream())

            val headTranslations = mutableMapOf<String, String>()
            val headTransliterations = mutableMapOf<String, String>()
            val translationTags = doc.getElementsByTagNameNS("*", "translation")
            for (i in 0 until translationTags.length) {
                val transEl = translationTags.item(i) as? Element ?: continue
                val parentFor = transEl.getAttribute("for")
                val childNodes = transEl.childNodes
                for (j in 0 until childNodes.length) {
                    val item = childNodes.item(j) as? Element ?: continue
                    val key = item.getAttribute("for").ifEmpty { parentFor }
                    val txt = item.textContent?.trim() ?: ""
                    if (key.isNotEmpty() && txt.isNotEmpty() && key !in headTranslations) {
                        headTranslations[key] = txt
                    }
                }
            }
            val transliterationTags = doc.getElementsByTagNameNS("*", "transliteration")
            for (i in 0 until transliterationTags.length) {
                val romanEl = transliterationTags.item(i) as? Element ?: continue
                val childNodes = romanEl.childNodes
                for (j in 0 until childNodes.length) {
                    val item = childNodes.item(j) as? Element ?: continue
                    val key = item.getAttribute("for")
                    val txt = item.textContent?.trim() ?: ""
                    if (key.isNotEmpty() && txt.isNotEmpty() && key !in headTransliterations) {
                        headTransliterations[key] = txt
                    }
                }
            }
            
            val pElements = doc.getElementsByTagNameNS("*", "p")
            
            for (i in 0 until pElements.length) {
                val pElement = pElements.item(i) as? Element ?: continue
                
                val begin = pElement.getAttribute("begin")
                if (begin.isNullOrEmpty()) continue
                
                val startTime = parseTime(begin)
                val endAttr = pElement.getAttribute("end")
                val endTime = if (endAttr.isNotEmpty()) parseTime(endAttr).takeIf { it > startTime } else null
                val spanInfos = mutableListOf<SpanInfo>()
                val backgroundLines = mutableListOf<ParsedLine>()
                val inlineTranslations = mutableListOf<String>()
                val inlineRomanizations = mutableListOf<String>()
                
                // Get agent/vocalist info (ttm:agent attribute)
                val agent = pElement.getAttributeByLocalName("agent").ifEmpty { null }
                val itunesKey = pElement.getAttributeByLocalName("key").ifEmpty { null }
                
                // Parse child nodes to preserve whitespace between spans
                val childNodes = pElement.childNodes
                for (j in 0 until childNodes.length) {
                    val node = childNodes.item(j)
                    
                    when (node.nodeType) {
                        Node.ELEMENT_NODE -> {
                            val span = node as? Element
                            if (span?.localName?.lowercase() == "span") {
                                // Check for background vocal role (ttm:role="x-bg")
                                val role = span.getAttributeByLocalName("role")
                                
                                when (role) {
                                    "x-bg" -> {
                                        // Parse background vocal line
                                        val bgLine = parseBackgroundSpan(span, startTime)
                                        if (bgLine != null) {
                                            backgroundLines.add(bgLine)
                                        }
                                    }
                                    "x-translation" -> {
                                        val t = span.textContent?.trim()
                                        if (!t.isNullOrEmpty()) inlineTranslations.add(t)
                                    }
                                    "x-roman" -> {
                                        val r = span.textContent?.trim()
                                        if (!r.isNullOrEmpty()) inlineRomanizations.add(r)
                                    }
                                    else -> {
                                        // Regular word span
                                        val wordBegin = span.getAttribute("begin")
                                        val wordEnd = span.getAttribute("end")
                                        val wordText = span.textContent?.trim() ?: ""
                                        
                                        if (wordText.isNotEmpty() && wordBegin.isNotEmpty() && wordEnd.isNotEmpty()) {
                                            val nextSibling = node.nextSibling
                                            val hasTrailingSpace = nextSibling?.nodeType == Node.TEXT_NODE && 
                                                nextSibling.textContent?.contains(Regex("\\s")) == true
                                            
                                            spanInfos.add(
                                                SpanInfo(
                                                    text = wordText,
                                                    startTime = parseTime(wordBegin),
                                                    endTime = parseTime(wordEnd),
                                                    hasTrailingSpace = hasTrailingSpace
                                                )
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                
                // Merge consecutive spans without whitespace between them into single words
                val words = mergeSpansIntoWords(spanInfos)
                val lineText = words.joinToString(" ") { it.text }
                
                // If no spans found, use text content directly (excluding background text)
                val finalText = if (lineText.isEmpty()) {
                    getDirectTextContent(pElement).trim()
                } else {
                    lineText
                }
                
                if (finalText.isNotEmpty()) {
                    val translation = inlineTranslations.joinToString(" ").ifEmpty {
                        itunesKey?.let { headTranslations[it] }
                    }?.takeIf { it.isNotBlank() }
                    val romanization = inlineRomanizations.joinToString(" ").ifEmpty {
                        itunesKey?.let { headTransliterations[it] }
                    }?.takeIf { it.isNotBlank() }
                    lines.add(
                        ParsedLine(
                            text = finalText,
                            startTime = startTime,
                            words = words,
                            agent = agent,
                            isBackground = false,
                            backgroundLines = backgroundLines,
                            endTime = endTime,
                            translation = translation,
                            romanization = romanization,
                        )
                    )
                }
            }
        } catch (e: Exception) {
            return emptyList()
        }
        
        return lines
    }

    private fun bindMissingPrefixes(raw: String): String {
        val cleaned = raw.replace("\\\"", "\"")
        val ttStart = cleaned.indexOf("<tt")
        if (ttStart < 0) return cleaned
        val ttEnd = cleaned.indexOf('>', ttStart)
        if (ttEnd < 0) return cleaned
        val openTag = cleaned.substring(ttStart, ttEnd + 1)
        val declared = mutableSetOf("xml", "xmlns")
        Regex("""xmlns:([A-Za-z_][A-Za-z0-9_.\-]*)""").findAll(openTag).forEach {
            declared.add(it.groupValues[1])
        }
        val used = mutableSetOf<String>()
        Regex("""(?:</?|\s)([A-Za-z][A-Za-z0-9_.\-]*):""").findAll(cleaned).forEach {
            val prefix = it.groupValues[1]
            if (prefix !in declared) used.add(prefix)
        }
        if (used.isEmpty()) return cleaned
        val extra = used.joinToString("") { " xmlns:$it=\"urn:ttml:unbound:$it\"" }
        val patchedTag = openTag.dropLast(1) + extra + ">"
        return cleaned.replaceFirst(openTag, patchedTag)
    }
    
    private fun parseBackgroundSpan(span: Element, parentStartTime: Double): ParsedLine? {
        val bgBegin = span.getAttribute("begin")
        val bgEnd = span.getAttribute("end")
        val bgStartTime = if (bgBegin.isNotEmpty()) parseTime(bgBegin) else parentStartTime
        val bgEndTime = if (bgEnd.isNotEmpty()) parseTime(bgEnd).takeIf { it > bgStartTime } else null
        
        val spanInfos = mutableListOf<SpanInfo>()
        val inlineTranslations = mutableListOf<String>()
        val inlineRomanizations = mutableListOf<String>()
        val childNodes = span.childNodes
        
        for (j in 0 until childNodes.length) {
            val node = childNodes.item(j)
            if (node.nodeType == Node.ELEMENT_NODE) {
                val innerSpan = node as? Element
                if (innerSpan?.localName?.lowercase() == "span") {
                    val role = innerSpan.getAttributeByLocalName("role")
                    
                    if (role == "x-translation") {
                        innerSpan.textContent?.trim()?.takeIf { it.isNotEmpty() }?.let { inlineTranslations.add(it) }
                        continue
                    }
                    if (role == "x-roman") {
                        innerSpan.textContent?.trim()?.takeIf { it.isNotEmpty() }?.let { inlineRomanizations.add(it) }
                        continue
                    }
                    
                    val wordBegin = innerSpan.getAttribute("begin")
                    val wordEnd = innerSpan.getAttribute("end")
                    val wordText = innerSpan.textContent?.trim() ?: ""
                    
                    if (wordText.isNotEmpty() && wordBegin.isNotEmpty() && wordEnd.isNotEmpty()) {
                        val nextSibling = node.nextSibling
                        val hasTrailingSpace = nextSibling?.nodeType == Node.TEXT_NODE && 
                            nextSibling.textContent?.contains(Regex("\\s")) == true
                        
                        spanInfos.add(
                            SpanInfo(
                                text = wordText,
                                startTime = parseTime(wordBegin),
                                endTime = parseTime(wordEnd),
                                hasTrailingSpace = hasTrailingSpace
                            )
                        )
                    }
                }
            }
        }
        
        val words = mergeSpansIntoWords(spanInfos)
        val lineText = words.joinToString(" ") { it.text }
        
        val finalText = if (lineText.isEmpty()) {
            getDirectTextContent(span).trim()
        } else {
            lineText
        }
        
        return if (finalText.isNotEmpty()) {
            ParsedLine(
                text = finalText,
                startTime = bgStartTime,
                words = words,
                agent = null,
                isBackground = true,
                backgroundLines = emptyList(),
                endTime = bgEndTime,
                translation = inlineTranslations.joinToString(" ").ifEmpty { null },
                romanization = inlineRomanizations.joinToString(" ").ifEmpty { null },
            )
        } else null
    }
    
    private fun getDirectTextContent(element: Element): String {
        val sb = StringBuilder()
        val childNodes = element.childNodes
        for (i in 0 until childNodes.length) {
            val node = childNodes.item(i)
            if (node.nodeType == Node.TEXT_NODE) {
                sb.append(node.textContent)
            } else if (node.nodeType == Node.ELEMENT_NODE) {
                val el = node as? Element
                val role = el?.getAttributeByLocalName("role") ?: ""
                // Skip background, translation, and romanization spans
                if (role != "x-bg" && role != "x-translation" && role != "x-roman") {
                    if (el?.localName?.lowercase() == "span") {
                        sb.append(el.textContent ?: "")
                    }
                }
            }
        }
        return sb.toString()
    }
    
    private fun mergeSpansIntoWords(spanInfos: List<SpanInfo>): List<ParsedWord> {
        if (spanInfos.isEmpty()) return emptyList()
        
        val words = mutableListOf<ParsedWord>()
        var currentText = StringBuilder()
        var currentStartTime = spanInfos[0].startTime
        var currentEndTime = spanInfos[0].endTime
        
        for ((index, span) in spanInfos.withIndex()) {
            if (index == 0) {
                currentText.append(span.text)
                currentStartTime = span.startTime
                currentEndTime = span.endTime
            } else {
                // Check if previous span had trailing space (word boundary)
                val prevSpan = spanInfos[index - 1]
                if (prevSpan.hasTrailingSpace) {
                    // Save current word and start new one
                    if (currentText.isNotEmpty()) {
                        words.add(
                            ParsedWord(
                                text = currentText.toString().trim(),
                                startTime = currentStartTime,
                                endTime = currentEndTime
                            )
                        )
                    }
                    currentText = StringBuilder(span.text)
                    currentStartTime = span.startTime
                    currentEndTime = span.endTime
                } else {
                    // No space between spans - merge into same word (syllables)
                    currentText.append(span.text)
                    currentEndTime = span.endTime
                }
            }
        }
        
        // Add the last word
        if (currentText.isNotEmpty()) {
            words.add(
                ParsedWord(
                    text = currentText.toString().trim(),
                    startTime = currentStartTime,
                    endTime = currentEndTime
                )
            )
        }
        
        return words
    }
    
    fun toLRC(lines: List<ParsedLine>): String {
        return buildString {
            lines.forEach { line ->
                val timeMs = (line.startTime * 1000).toLong()
                val minutes = timeMs / 60000
                val seconds = (timeMs % 60000) / 1000
                val centiseconds = (timeMs % 1000) / 10
                
                // Add agent info if present
                val agentPrefix = if (!line.agent.isNullOrEmpty()) "{agent:${line.agent}}" else ""
                
                appendLine(String.format("[%02d:%02d.%02d]%s%s", minutes, seconds, centiseconds, agentPrefix, line.text))
                
                if (line.words.isNotEmpty()) {
                    val wordsData = line.words.joinToString("|") { word ->
                        "${word.text}:${word.startTime}:${word.endTime}"
                    }
                    appendLine("<$wordsData>")
                }
                if (line.endTime != null && line.endTime > line.startTime) {
                    appendLine("<end:${(line.endTime * 1000).toLong()}>")
                }
                if (!line.translation.isNullOrBlank()) {
                    val cleaned = line.translation.replace(Regex("\\s+"), " ").trim()
                    appendLine("<tr:$cleaned>")
                }
                if (!line.romanization.isNullOrBlank()) {
                    val cleaned = line.romanization.replace(Regex("\\s+"), " ").trim()
                    appendLine("<rm:$cleaned>")
                }
                
                // Add background vocals as separate lines
                line.backgroundLines.forEach { bgLine ->
                    val bgTimeMs = (bgLine.startTime * 1000).toLong()
                    val bgMinutes = bgTimeMs / 60000
                    val bgSeconds = (bgTimeMs % 60000) / 1000
                    val bgCentiseconds = (bgTimeMs % 1000) / 10
                    
                    appendLine(String.format("[%02d:%02d.%02d]{bg}%s", bgMinutes, bgSeconds, bgCentiseconds, bgLine.text))
                    
                    if (bgLine.words.isNotEmpty()) {
                        val bgWordsData = bgLine.words.joinToString("|") { word ->
                            "${word.text}:${word.startTime}:${word.endTime}"
                        }
                        appendLine("<$bgWordsData>")
                    }
                    if (bgLine.endTime != null && bgLine.endTime > bgLine.startTime) {
                        appendLine("<end:${(bgLine.endTime * 1000).toLong()}>")
                    }
                    if (!bgLine.translation.isNullOrBlank()) {
                        val cleaned = bgLine.translation.replace(Regex("\\s+"), " ").trim()
                        appendLine("<tr:$cleaned>")
                    }
                    if (!bgLine.romanization.isNullOrBlank()) {
                        val cleaned = bgLine.romanization.replace(Regex("\\s+"), " ").trim()
                        appendLine("<rm:$cleaned>")
                    }
                }
            }
        }
    }
    
    private fun parseTime(timeStr: String): Double {
        val t = timeStr.trim()
        if (t.isEmpty()) return 0.0
        return try {
            when {
                t.endsWith("ms") -> (t.removeSuffix("ms").toDoubleOrNull() ?: 0.0) / 1000.0
                t.endsWith("s") -> t.removeSuffix("s").toDoubleOrNull() ?: 0.0
                t.endsWith("m") -> (t.removeSuffix("m").toDoubleOrNull() ?: 0.0) * 60.0
                t.endsWith("h") -> (t.removeSuffix("h").toDoubleOrNull() ?: 0.0) * 3600.0
                t.contains(":") -> {
                    val parts = t.split(":")
                    when (parts.size) {
                        2 -> {
                            val minutes = parts[0].toDouble()
                            val seconds = parts[1].toDouble()
                            minutes * 60 + seconds
                        }
                        3 -> {
                            val hours = parts[0].toDouble()
                            val minutes = parts[1].toDouble()
                            val seconds = parts[2].toDouble()
                            hours * 3600 + minutes * 60 + seconds
                        }
                        else -> t.toDoubleOrNull() ?: 0.0
                    }
                }
                else -> t.toDoubleOrNull() ?: 0.0
            }
        } catch (e: Exception) {
            0.0
        }
    }
}
