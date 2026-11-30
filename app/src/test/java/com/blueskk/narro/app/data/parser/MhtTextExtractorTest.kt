package com.blueskk.narro.app.data.parser

import com.blueskk.narro.app.domain.model.ImportFailure
import java.nio.charset.Charset
import java.util.Base64
import java.util.concurrent.CancellationException
import org.junit.Assert.*
import org.junit.Test

class MhtTextExtractorTest {
    private fun extract(mime: String): String = MhtTextExtractor().extract(mime.toByteArray().inputStream(), 20L * 1024 * 1024)
    private fun related(parts: String, parameters: String = "") =
        "MIME-Version: 1.0\r\nContent-Type: multipart/related; boundary=archive$parameters\r\n\r\n$parts\r\n--archive--\r\n"
    private fun part(headers: String, body: String) = "--archive\r\n$headers\r\n\r\n$body\r\n"

    @Test
    fun chromeArchiveDecodesQuotedPrintableAndExtractsReadableParagraphs() {
        val html = "<html><head><title>ignore title</title><style>CSS</style></head><body>" +
            "<nav>메뉴</nav><article><h1>제목</h1><p>=EC=95=88=EB=85=95 &amp; world.</p>" +
            "<p>다음<br>줄입니다.</p><script>alert(1)</script><span hidden>숨김</span></article></body></html>"
        val mime = related(part("Content-Type: text/html; charset=utf-8\r\nContent-Transfer-Encoding: quoted-printable", html) +
            part("Content-Type: image/png\r\nContent-Transfer-Encoding: base64", "aW1hZ2U="))
        assertEquals("제목\n안녕 & world.\n다음\n줄입니다.", extract(mime))
    }

    @Test
    fun honorsFoldedRelatedRootAndDoesNotReadEmbeddedPages() {
        val mime = related(
            part("Content-Type: text/html\r\nContent-ID: <frame>", "<p>iframe</p>") +
                part("Content-Type: text/html; charset=UTF-8\r\nContent-ID: <root>", "<p>실제 본문</p>"),
            ";\r\n start=\"<root>\"",
        )
        assertEquals("실제 본문", extract(mime))
    }

    @Test
    fun base64LegacyKoreanCharsetIsDecoded() {
        val encoded = Base64.getMimeEncoder().encodeToString("<p>한글 본문입니다.</p>".toByteArray(Charset.forName("EUC-KR")))
        assertEquals("한글 본문입니다.", extract(related(part(
            "Content-Type: text/html; charset=euc-kr\r\nContent-Transfer-Encoding: base64", encoded,
        ))))
    }

    @Test
    fun htmlMetaCharsetIsUsedWhenMimeCharsetIsAbsent() {
        val html = "<meta charset=windows-949><p>저장된 한글</p>".toByteArray(Charset.forName("MS949"))
        val mime = related(part("Content-Type: text/html\r\nContent-Transfer-Encoding: base64", Base64.getEncoder().encodeToString(html)))
        assertEquals("저장된 한글", extract(mime))
    }

    @Test
    fun nestedAlternativePrefersHtmlWithoutDuplicatingPlainText() {
        val alternative = "--inner\r\nContent-Type: text/plain; charset=utf-8\r\n\r\nPlain fallback\r\n" +
            "--inner\r\nContent-Type: text/html; charset=utf-8\r\n\r\n<p>HTML 본문</p>\r\n--inner--"
        assertEquals("HTML 본문", extract(related(part("Content-Type: multipart/alternative; boundary=inner", alternative))))
    }

    @Test
    fun ignoresAttachmentsAndSupportsPlainTextFallback() {
        val mime = "Content-Type: multipart/mixed; boundary=archive\r\n\r\n" +
            part("Content-Type: text/html\r\nContent-Disposition: attachment; filename=other.html", "<p>attachment</p>") +
            part("Content-Type: text/plain; charset=utf-8", "읽기 본문") + "--archive--\r\n"
        assertEquals("읽기 본문", extract(mime))
    }

    @Test
    fun rejectsArchiveWithoutTextAndUnknownCharset() {
        assertThrows(ImportFailure.EmptyFile::class.java) { extract(related(part("Content-Type: image/png", "image"))) }
        assertThrows(Exception::class.java) { extract(related(part("Content-Type: text/html; charset=not-a-charset", "<p>text</p>"))) }
        assertThrows(ImportFailure.EmptyFile::class.java) { extract(related(part("Content-Type: text/html", "<script>only script</script>"))) }
    }

    @Test
    fun limitsUnknownSizeSourcesAndSupportsCancellation() {
        val mime = related(part("Content-Type: text/html", "<p>Text</p>"))
        assertThrows(ImportFailure.FileTooLarge::class.java) { MhtTextExtractor().extract(mime.byteInputStream(), 20) }
        var checks = 0
        assertThrows(CancellationException::class.java) {
            MhtTextExtractor().extract(mime.byteInputStream(), 10000) {
                if (++checks > 5) throw CancellationException()
            }
        }
    }

    @Test
    fun rejectsOversizedDecodedTextAndMissingRelatedRoot() {
        assertThrows(ImportFailure.InvalidArchive::class.java) {
            extract(related(part("Content-Type: text/html", "x".repeat(MhtTextExtractor.MAX_TEXT_BYTES + 1))))
        }
        assertThrows(ImportFailure.InvalidArchive::class.java) {
            extract(related(part("Content-Type: text/html", "<p>Not the root</p>"), "; start=\"<missing>\""))
        }
    }

    @Test
    fun detectsArchiveExtensionOrProviderMimeType() {
        assertTrue(MhtTextExtractor.isArchive("문서.MHT", "application/octet-stream"))
        assertTrue(MhtTextExtractor.isArchive("문서.mhtml", null))
        assertTrue(MhtTextExtractor.isArchive("download", "multipart/related; boundary=a"))
        assertFalse(MhtTextExtractor.isArchive("문서.txt", "text/plain"))
    }
}
