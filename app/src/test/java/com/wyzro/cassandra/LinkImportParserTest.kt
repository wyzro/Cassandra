package com.wyzro.cassandra

import com.wyzro.cassandra.core.util.LinkImportError
import com.wyzro.cassandra.core.util.LinkImportOutcome
import com.wyzro.cassandra.core.util.LinkImportParser
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LinkImportParserTest {
    private fun success(text: String) =
        (LinkImportParser.parseText(text) as LinkImportOutcome.Success).result

    private fun failure(bytes: ByteArray) =
        (LinkImportParser.parse(bytes) as LinkImportOutcome.Failure).error

    @Test
    fun parsesLinesMarkdownAndProse() {
        val result = success(
            """
            https://www.youtube.com/watch?v=one
            [A video](https://youtu.be/two)
            Watch this (https://example.com/a_(b)) later.
            Bare www.example.org/page, and <https://example.net/x>.
            """.trimIndent(),
        )
        assertEquals(
            listOf(
                "https://www.youtube.com/watch?v=one",
                "https://youtu.be/two",
                "https://example.com/a_(b)",
                "https://www.example.org/page",
                "https://example.net/x",
            ),
            result.links,
        )
        assertEquals(5, result.candidateCount)
        assertFalse(result.truncated)
    }

    @Test
    fun dedupesAndCountsRejectedAndCredentialLinks() {
        val result = success(
            """
            https://example.com/a
            https://EXAMPLE.com/a
            www.example.com/a
            https://user:secret@example.com/private
            https://example.com/${"x".repeat(3_000)}
            """.trimIndent(),
        )
        // www.example.com/a normalizes to a different host and is kept;
        // the case-variant duplicate is dropped.
        assertEquals(
            listOf("https://example.com/a", "https://www.example.com/a"),
            result.links,
        )
        assertEquals(1, result.duplicateCount)
        assertEquals(1, result.credentialCount)
        assertEquals(1, result.rejectedCount)
        assertEquals(
            listOf("example.com" to 2),
            result.hostCounts,
        )
    }

    @Test
    fun capsAcceptedLinksAndFlagsTruncation() {
        val text = (1..1_500).joinToString("\n") { "https://example.com/$it" }
        val result = success(text)
        assertEquals(LinkImportParser.MAX_LINKS, result.links.size)
        assertTrue(result.truncated)
        assertEquals(1_500, result.candidateCount)
    }

    @Test
    fun distinctErrorsForEmptyNoLinksEncodingAndSize() {
        assertEquals(LinkImportError.EMPTY_FILE, failure(ByteArray(0)))
        assertEquals(
            LinkImportError.EMPTY_FILE,
            failure("  \n ".toByteArray(StandardCharsets.UTF_8)),
        )
        assertEquals(
            LinkImportError.NO_LINKS,
            failure("no links here".toByteArray(StandardCharsets.UTF_8)),
        )
        assertEquals(
            LinkImportError.INVALID_ENCODING,
            failure(byteArrayOf(0xC3.toByte(), 0x28)),
        )
        assertEquals(
            LinkImportError.TOO_LARGE,
            failure(ByteArray(LinkImportParser.MAX_BYTES + 1) { 'a'.code.toByte() }),
        )
    }

    @Test
    fun decodesUtf8AndUtf16WithAndWithoutBom() {
        val text = "https://example.com/a\nhttps://example.com/b"
        val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) +
            text.toByteArray(StandardCharsets.UTF_8)
        val utf16LeBom = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) +
            text.toByteArray(StandardCharsets.UTF_16LE)
        val utf16BeBom = byteArrayOf(0xFE.toByte(), 0xFF.toByte()) +
            text.toByteArray(StandardCharsets.UTF_16BE)
        val utf16LeBare = text.toByteArray(StandardCharsets.UTF_16LE)
        listOf(utf8Bom, utf16LeBom, utf16BeBom, utf16LeBare).forEach { bytes ->
            val outcome = LinkImportParser.parse(bytes)
            assertTrue(outcome is LinkImportOutcome.Success)
            assertEquals(
                2,
                (outcome as LinkImportOutcome.Success).result.links.size,
            )
        }
    }

    @Test
    fun streamingReadAbortsOverTheCap() {
        val small = ByteArrayInputStream("https://example.com".toByteArray())
        assertEquals(19, LinkImportParser.readCapped(small)?.size)
        val big = ByteArrayInputStream(
            ByteArray(LinkImportParser.MAX_BYTES + 1) { 'a'.code.toByte() },
        )
        assertNull(LinkImportParser.readCapped(big))
        val exact = ByteArrayInputStream(
            ByteArray(LinkImportParser.MAX_BYTES) { 'a'.code.toByte() },
        )
        assertEquals(
            LinkImportParser.MAX_BYTES,
            LinkImportParser.readCapped(exact)?.size,
        )
    }
}
