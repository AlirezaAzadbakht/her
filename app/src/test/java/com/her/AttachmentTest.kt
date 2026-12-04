package com.her

import android.app.Application
import com.her.data.remote.READ_DOCUMENT_CHARS
import com.her.data.remote.readDocx
import com.her.data.remote.readTextFile
import com.her.domain.SharedItem
import com.her.domain.sharedText
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29], application = Application::class)
class AttachmentTest {
    private fun zip(vararg entries: Pair<String, String>) = ByteArrayOutputStream().also { out ->
        ZipOutputStream(out).use { zip ->
            entries.forEach { (name, text) -> zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry() }
        }
    }.toByteArray().inputStream()

    @Test
    fun aWordFileIsReadParagraphByParagraph() {
        val xml = """<w:document xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main"><w:body>
            <w:p><w:r><w:t>قرارداد </w:t></w:r><w:r><w:t>اجاره</w:t></w:r></w:p>
            <w:p><w:r><w:t>Rent &amp; deposit</w:t></w:r></w:p></w:body></w:document>"""
        assertEquals("قرارداد اجاره\nRent & deposit", readDocx(zip("[Content_Types].xml" to "<x/>", "word/document.xml" to xml)))
    }

    @Test
    fun aZipThatIsNotAWordFileIsRefused() {
        assertThrows(IOException::class.java) { readDocx(zip("a.txt" to "hi")) }
    }

    @Test
    fun aLongTextFileIsCutAndSaysSo() {
        assertEquals("سلام", readTextFile("﻿سلام\n".byteInputStream()))
        val long = readTextFile("a".repeat(READ_DOCUMENT_CHARS * 3).byteInputStream())
        assertTrue(long.startsWith("a".repeat(READ_DOCUMENT_CHARS) + "\n\n(Only the beginning"))
    }

    @Test
    fun severalItemsEachGetAHeadingAndOneStaysAsItIs() {
        assertNull(emptyList<SharedItem>().sharedText())
        assertEquals("Gate B4", listOf(SharedItem("pass.jpg", "Gate B4")).sharedText())
        assertEquals(
            "Item 1 of 2 (pass.jpg):\nGate B4\n\nItem 2 of 2:\nhttps://a.b",
            listOf(SharedItem("pass.jpg", "Gate B4"), SharedItem(null, "https://a.b")).sharedText(),
        )
    }
}
