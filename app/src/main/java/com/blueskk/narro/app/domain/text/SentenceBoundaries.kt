package com.blueskk.narro.app.domain.text

import com.blueskk.narro.app.domain.model.DocumentSegment

/** Version 1 boundaries are shared by the stored index, reader and speech queue. */
class SentenceBoundaryTracker {
    private var characters = 0
    private var hasContent = false

    fun accept(codePoint: Int): Boolean {
        characters++
        if (!Character.isWhitespace(codePoint)) hasContent = true
        val boundary = when (codePoint) {
            '.'.code, '!'.code, '?'.code, '\n'.code, 0x3002, 0xFF01, 0xFF1F -> true
            else -> characters >= MAX_SENTENCE_CHARACTERS
        }
        return if (boundary) finish() else false
    }

    fun finish(): Boolean {
        val completed = hasContent
        characters = 0
        hasContent = false
        return completed
    }

    companion object {
        const val MAX_SENTENCE_CHARACTERS = 3_000
    }
}

data class IndexedSentence(
    val index: Int,
    val startCharacterOffset: Long,
    val endCharacterOffset: Long,
    val text: String,
)

fun indexedSentences(segment: DocumentSegment): List<IndexedSentence> {
    val result = mutableListOf<IndexedSentence>()
    val tracker = SentenceBoundaryTracker()
    var start = 0
    var offset = segment.startCharacterOffset
    var startOffset = offset
    var index = 0
    fun emit(end: Int) {
        result += IndexedSentence(segment.startSentenceIndex + result.size, startOffset, offset,
            segment.text.substring(start, end))
        start = end
        startOffset = offset
    }
    while (index < segment.text.length) {
        val cp = segment.text.codePointAt(index)
        index += Character.charCount(cp)
        offset++
        if (tracker.accept(cp)) emit(index)
    }
    if (tracker.finish()) emit(index)
    return result
}
