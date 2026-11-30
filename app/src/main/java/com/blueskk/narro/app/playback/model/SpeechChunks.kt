package com.blueskk.narro.app.playback.model

import com.blueskk.narro.app.domain.model.DocumentSegment
import com.blueskk.narro.app.domain.model.ReadingPosition
import com.blueskk.narro.app.domain.text.indexedSentences

data class SpeechChunk(val text: String, val start: ReadingPosition, val end: ReadingPosition)

/** Engine input limits use UTF-16 units; persisted character offsets use code points. */
fun speechChunks(segment: DocumentSegment, maxInputLength: Int): List<SpeechChunk> {
    require(maxInputLength >= 2)
    return indexedSentences(segment).flatMap { sentence ->
        val chunks = mutableListOf<SpeechChunk>()
        var start = 0
        var contentEnd = sentence.text.length
        while (start < contentEnd && Character.isWhitespace(sentence.text.codePointAt(start))) {
            start += Character.charCount(sentence.text.codePointAt(start))
        }
        while (contentEnd > start && Character.isWhitespace(sentence.text.codePointBefore(contentEnd))) {
            contentEnd -= Character.charCount(sentence.text.codePointBefore(contentEnd))
        }
        var offset = sentence.startCharacterOffset + sentence.text.codePointCount(0, start)
        while (start < contentEnd) {
            var end = (start + maxInputLength).coerceAtMost(contentEnd)
            if (end < contentEnd && Character.isHighSurrogate(sentence.text[end - 1])) end--
            val text = sentence.text.substring(start, end)
            val nextOffset = offset + text.codePointCount(0, text.length)
            val last = end == contentEnd
            chunks += SpeechChunk(text,
                ReadingPosition(sentence.index, if (chunks.isEmpty()) sentence.startCharacterOffset else offset),
                ReadingPosition(if (last) sentence.index + 1 else sentence.index,
                    if (last) sentence.endCharacterOffset else nextOffset))
            offset = nextOffset
            start = end
        }
        chunks
    }
}

fun SpeechChunk.isAfter(position: ReadingPosition): Boolean =
    start.sentenceIndex > position.sentenceIndex ||
        (start.sentenceIndex == position.sentenceIndex && end.characterOffset > position.characterOffset)
