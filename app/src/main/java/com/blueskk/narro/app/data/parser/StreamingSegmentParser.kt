package com.blueskk.narro.app.data.parser

import com.blueskk.narro.app.data.local.db.DocumentSegmentEntity
import com.blueskk.narro.app.domain.text.SentenceBoundaryTracker
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.nio.charset.StandardCharsets

data class ParseResult(
    val segments: List<DocumentSegmentEntity>,
    val totalCharacters: Long,
    val totalSentences: Int,
)

class StreamingSegmentParser {
    fun parse(file: File, documentId: String, checkCancelled: () -> Unit = {}): ParseResult {
        val segments = mutableListOf<DocumentSegmentEntity>()
        var byteOffset = 0L
        var characterOffset = 0L
        var sentenceIndex = 0
        val sentences = SentenceBoundaryTracker()
        var segmentCharacters = 0
        var segmentSentences = 0
        var segmentStartByte = 0L
        var segmentStartCharacter = 0L
        var segmentStartSentence = 0

        fun finishSegment() {
            if (segmentCharacters == 0) return
            segments += DocumentSegmentEntity(
                documentId = documentId,
                segmentIndex = segments.size,
                startByteOffset = segmentStartByte,
                endByteOffset = byteOffset,
                startCharacterOffset = segmentStartCharacter,
                endCharacterOffset = characterOffset,
                startSentenceIndex = segmentStartSentence,
                endSentenceIndex = (sentenceIndex - 1).coerceAtLeast(segmentStartSentence),
            )
            segmentStartByte = byteOffset
            segmentStartCharacter = characterOffset
            segmentStartSentence = sentenceIndex
            segmentCharacters = 0
            segmentSentences = 0
        }

        fun finishSentence() {
            sentenceIndex++
            segmentSentences++
            if ((segmentCharacters >= TARGET_SEGMENT_CHARS || segmentSentences >= TARGET_SENTENCES) &&
                segmentCharacters >= MIN_SEGMENT_CHARS || segmentCharacters >= MAX_SEGMENT_CHARS
            ) {
                finishSegment()
            }
        }

        BufferedReader(InputStreamReader(file.inputStream(), StandardCharsets.UTF_8), BUFFER_SIZE).use { reader ->
            var pending: Int? = null
            while (true) {
                if (characterOffset % BUFFER_SIZE == 0L) checkCancelled()
                val first = pending ?: reader.read()
                pending = null
                if (first == -1) break
                val codePoint = if (Character.isHighSurrogate(first.toChar())) {
                    val second = reader.read()
                    if (second != -1 && Character.isLowSurrogate(second.toChar())) {
                        Character.toCodePoint(first.toChar(), second.toChar())
                    } else {
                        if (second != -1) pending = second
                        first
                    }
                } else {
                    first
                }

                byteOffset += when {
                    codePoint <= 0x7F -> 1
                    codePoint <= 0x7FF -> 2
                    codePoint <= 0xFFFF -> 3
                    else -> 4
                }
                characterOffset++
                segmentCharacters++

                if (sentences.accept(codePoint)) {
                    finishSentence()
                }
            }
        }

        checkCancelled()
        if (sentences.finish()) finishSentence()
        finishSegment()
        return ParseResult(segments, characterOffset, sentenceIndex)
    }

    companion object {
        const val PARSER_VERSION = 1
        const val MIN_SEGMENT_CHARS = 2_048
        const val TARGET_SEGMENT_CHARS = 8_192
        const val MAX_SEGMENT_CHARS = 12_288
        const val TARGET_SENTENCES = 40
        const val MAX_UTTERANCE_CHARS = SentenceBoundaryTracker.MAX_SENTENCE_CHARACTERS
        private const val BUFFER_SIZE = 16 * 1_024
    }
}
