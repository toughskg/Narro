package com.blueskk.narro.app.data.parser

import com.blueskk.narro.app.domain.model.ImportFailure
import java.io.ByteArrayOutputStream
import java.io.FilterInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.nio.ByteBuffer
import java.util.ArrayDeque
import org.apache.james.mime4j.stream.EntityState
import org.apache.james.mime4j.stream.MimeConfig
import org.apache.james.mime4j.stream.MimeTokenStream
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.select.NodeTraversor
import org.jsoup.select.NodeVisitor

/** Reads local MIME archives only. External URLs, images and scripts are never loaded. */
class MhtTextExtractor {
    fun extract(input: InputStream, maxSourceBytes: Long, checkActive: () -> Unit = {}): String {
        val stream = MimeTokenStream(
            MimeConfig.custom()
                .setMaxContentLen(maxSourceBytes)
                .setMaxHeaderLen(64 * 1024)
                .setMaxHeaderCount(256)
                .setMaxLineLen(-1)
                .setMaxPartCount(512)
                .setMaxNestingDepth(24)
                .build(),
        )
        val bounded = object : FilterInputStream(input) {
            private var bytes = 0L
            private fun counted(count: Int): Int {
                checkActive()
                if (count > 0) bytes += count
                if (bytes > maxSourceBytes) throw ImportFailure.FileTooLarge
                return count
            }
            override fun read(): Int = super.read().also { counted(if (it < 0) 0 else 1) }
            override fun read(b: ByteArray, off: Int, len: Int): Int = counted(`in`.read(b, off, len))
            override fun skip(n: Long): Long {
                val buffer = ByteArray(8192)
                var skipped = 0L
                while (skipped < n) {
                    val count = read(buffer, 0, minOf(buffer.size.toLong(), n - skipped).toInt())
                    if (count < 0) break
                    skipped += count
                }
                return skipped
            }
        }
        val stack = ArrayDeque<Part>()
        var root: Part? = null
        var retainedBytes = 0
        stream.parse(bounded)
        while (stream.state != EntityState.T_END_OF_STREAM) {
            checkActive()
            when (stream.state) {
                EntityState.T_START_MESSAGE, EntityState.T_START_BODYPART -> {
                    val part = Part()
                    if (root == null) root = part else stack.peekLast()?.children?.add(part)
                    stack.addLast(part)
                }
                EntityState.T_FIELD -> {
                    val field = stream.field
                    val part = stack.peekLast() ?: throw ImportFailure.InvalidArchive
                    when (field.name.lowercase()) {
                        "content-type" -> {
                            part.type = field.body.substringBefore(';').trim().lowercase()
                            part.charset = parameter(field.body, "charset")
                            part.start = parameter(field.body, "start")?.trim('<', '>')
                        }
                        "content-id" -> part.id = field.body.trim().trim('<', '>')
                        "content-disposition" -> part.attachment =
                            field.body.substringBefore(';').trim().equals("attachment", true)
                    }
                }
                EntityState.T_BODY -> {
                    val part = stack.peekLast() ?: throw ImportFailure.InvalidArchive
                    if (part.type in setOf("text/html", "text/plain") && stack.none { it.attachment }) {
                        val output = ByteArrayOutputStream()
                        val buffer = ByteArray(8192)
                        val decoded = stream.decodedInputStream
                        while (true) {
                            checkActive()
                            val count = decoded.read(buffer)
                            if (count < 0) break
                            retainedBytes += count
                            // Bound the DOM's input separately from binary archive resources.
                            if (retainedBytes > MAX_TEXT_BYTES) throw ImportFailure.InvalidArchive
                            output.write(buffer, 0, count)
                        }
                        part.bytes = output.toByteArray()
                    }
                }
                EntityState.T_END_MESSAGE, EntityState.T_END_BODYPART -> stack.removeLast()
                else -> Unit
            }
            stream.next()
        }
        // Some providers omit SIZE; account for epilogues/trailing data as well.
        val discard = ByteArray(8192)
        while (bounded.read(discard) >= 0) checkActive()
        val selected = root?.select() ?: throw ImportFailure.EmptyFile
        checkActive()
        val bytes = selected.bytes ?: throw ImportFailure.EmptyFile
        val text = if (selected.type == "text/html") {
            htmlText(bytes, selected.charset, checkActive)
        } else {
            val encoding = selected.charset?.let { DetectedEncoding(Charset.forName(it), 0, "") }
                ?: TextEncodingDetector.detect(bytes)
            encoding.charset.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes, encoding.bomBytes, bytes.size - encoding.bomBytes)).toString()
        }
        checkActive()
        return text.trim().ifBlank { throw ImportFailure.EmptyFile }
    }

    private fun htmlText(bytes: ByteArray, charset: String?, checkActive: () -> Unit): String {
        val document = Jsoup.parse(bytes.inputStream(), charset, "")
        checkActive()
        document.select("script,style,noscript,template,svg,canvas,iframe,object,embed,[hidden],[aria-hidden=true]").remove()
        val body = document.selectFirst("article") ?: document.selectFirst("main") ?: document.body()
        body.select("nav,footer,aside,form").remove()
        val result = StringBuilder()
        NodeTraversor.traverse(object : NodeVisitor {
            override fun head(node: Node, depth: Int) {
                checkActive()
                if (node is Element && (node.isBlock || node.normalName() == "br")) result.append('\n')
                if (node is TextNode) result.append(node.wholeText)
            }
            override fun tail(node: Node, depth: Int) {
                if (node is Element && node.isBlock) result.append('\n')
            }
        }, body)
        return result.toString().replace('\u00a0', ' ')
            .lineSequence().map { checkActive(); it.replace(INLINE_WHITESPACE, " ").trim() }
            .filter { it.isNotEmpty() }.joinToString("\n")
    }

    private data class Part(
        var type: String = "",
        var charset: String? = null,
        var id: String? = null,
        var start: String? = null,
        var attachment: Boolean = false,
        var bytes: ByteArray? = null,
        val children: MutableList<Part> = mutableListOf(),
    ) {
        fun select(): Part? {
            if (attachment) return null
            if (type == "multipart/related") {
                val root = if (start != null) children.find { it.id == start }
                    ?: throw ImportFailure.InvalidArchive else children.firstOrNull()
                return root?.select()
            }
            if (type == "multipart/alternative") {
                val candidates = children.mapNotNull { it.select() }
                return candidates.lastOrNull { it.type == "text/html" } ?: candidates.firstOrNull()
            }
            if (bytes != null) return this
            return children.firstNotNullOfOrNull { it.select() }
        }
    }

    private fun parameter(header: String, name: String): String? {
        // MIME headers have already been unfolded by the parser. Respect quoted semicolons.
        val parameters = Regex(";\\s*([\\w-]+)\\s*=\\s*(?:\"((?:\\\\.|[^\"\\\\])*)\"|([^;\\s]+))")
        return parameters.findAll(header).firstOrNull { it.groupValues[1].equals(name, true) }?.let {
            (it.groups[2]?.value ?: it.groupValues[3]).replace(Regex("\\\\(.)"), "$1")
        }
    }

    companion object {
        const val MAX_TEXT_BYTES = 4 * 1024 * 1024
        private val INLINE_WHITESPACE = Regex("[\\t\\x0B\\f\\p{Zs}]+")
        fun isArchive(name: String, mimeType: String?): Boolean =
            name.substringAfterLast('.', "").lowercase() in setOf("mht", "mhtml") ||
                mimeType?.substringBefore(';')?.trim()?.lowercase() in
                setOf("multipart/related", "message/rfc822", "application/x-mimearchive", "application/x-mht")
    }
}
