package com.blueskk.narro.app.data.parser

import com.blueskk.narro.app.domain.model.DocumentSegment
import com.blueskk.narro.app.domain.model.ReadingPosition
import com.blueskk.narro.app.feature.displaySentences
import com.blueskk.narro.app.playback.model.speechChunks
import com.blueskk.narro.app.playback.model.isAfter
import java.io.RandomAccessFile
import java.nio.file.Files
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class SentenceConsistencyTest {
    @Test
    fun indexDisplayAndSpeechAgreeAtWhitespaceAndLongSentenceBoundaries() {
        val sources = listOf("A.\n" + "B".repeat(2999) + ".",
            ("가😀 문장.\n\n" + "나".repeat(2999) + "!\r\n").repeat(8),
            "\n".repeat(50) + " ".repeat(3001) + "끝.")
        for (source in sources) {
            val file = Files.createTempFile("narro-boundaries", ".txt").toFile()
            try {
                file.writeText(source)
                val parsed = StreamingSegmentParser().parse(file, "doc")
                var count = 0
                for (row in parsed.segments) {
                    val text = RandomAccessFile(file, "r").use {
                        it.seek(row.startByteOffset)
                        ByteArray((row.endByteOffset - row.startByteOffset).toInt()).also(it::readFully).toString(Charsets.UTF_8)
                    }
                    val segment = DocumentSegment("doc", row.segmentIndex, text, row.startCharacterOffset,
                        row.endCharacterOffset, row.startSentenceIndex, row.endSentenceIndex)
                    val display = displaySentences(segment)
                    val chunks = speechChunks(segment, 3000)
                    assertEquals(display.map { it.sentenceIndex }, chunks.map { it.start.sentenceIndex }.distinct())
                    assertEquals(display.map { it.characterOffset }, chunks.groupBy { it.start.sentenceIndex }.values.map { it.first().start.characterOffset })
                    count += display.size
                }
                assertEquals(parsed.totalSentences, count)
            } finally { file.delete() }
        }
    }

    @Test
    fun engineLimitDoesNotSplitSurrogatePairsOrChangeSentenceIndices() {
        val text = "😀".repeat(3000)
        val chunks = speechChunks(DocumentSegment("doc", 0, text, 10, 3010, 7, 7), 4000)
        assertEquals(2, chunks.size)
        assertTrue(chunks.all { it.text.length <= 4000 && !it.text.last().isHighSurrogate() })
        assertEquals(text, chunks.joinToString("") { it.text })
        assertEquals(ReadingPosition(7, 2010), chunks.first().end)
        assertEquals(ReadingPosition(8, 3010), chunks.last().end)
        assertFalse(chunks.first().isAfter(chunks.first().end))
        assertTrue(chunks.last().isAfter(chunks.first().end))
    }

    @Test
    fun parsingHonorsCancellationDuringLargeFile() {
        val file = Files.createTempFile("narro-cancel", ".txt").toFile()
        try {
            file.writeText("가나다.\n".repeat(10000))
            var checks = 0
            assertThrows(CancellationException::class.java) {
                StreamingSegmentParser().parse(file, "doc") {
                    if (++checks == 2) throw CancellationException()
                }
            }
            assertEquals(2, checks)
        } finally { file.delete() }
    }
}
