package com.her.data.remote

import android.util.Xml
import java.io.IOException
import java.io.InputStream
import java.util.zip.ZipInputStream
import okio.buffer
import okio.source
import org.xmlpull.v1.XmlPullParser

const val DOCX_TYPE = "application/vnd.openxmlformats-officedocument.wordprocessingml.document"

// About ten full pages, like a PDF.
const val READ_DOCUMENT_CHARS = 30_000

// What is unpacked from a Word file, so a small zip can't fill the memory.
private const val MAX_DOCX_BYTES = 20_000_000L

/** A text file's words, cut at [READ_DOCUMENT_CHARS]. Never reads further than that. */
fun readTextFile(input: InputStream): String {
    val reader = input.bufferedReader()
    val text = StringBuilder()
    val chunk = CharArray(8_192)
    while (text.length <= READ_DOCUMENT_CHARS) {
        val read = reader.read(chunk)
        if (read < 0) break
        text.appendRange(chunk, 0, read)
    }
    return cut(text.removePrefix("\uFEFF").toString())
}

/** A Word (.docx) file's words, one paragraph per line, cut at [READ_DOCUMENT_CHARS]. */
fun readDocx(input: InputStream): String {
    val zip = ZipInputStream(input)
    while ((zip.nextEntry ?: throw IOException("Not a Word file")).name != "word/document.xml") Unit
    val xml = zip.source().buffer()
    if (xml.request(MAX_DOCX_BYTES)) throw IOException("The Word file is too big")
    val parser = Xml.newPullParser()
    parser.setInput(xml.inputStream(), null)
    val text = StringBuilder()
    var inText = false
    while (text.length <= READ_DOCUMENT_CHARS) {
        when (parser.next()) {
            XmlPullParser.END_DOCUMENT -> break
            XmlPullParser.START_TAG -> when (parser.name) {
                "t" -> inText = true
                "br" -> text.append('\n')
            }
            XmlPullParser.TEXT -> if (inText) text.append(parser.text)
            XmlPullParser.END_TAG -> when (parser.name) {
                "t" -> inText = false
                "tab" -> text.append(' ')
                "p" -> text.append('\n')
            }
        }
    }
    return cut(text.toString())
}

private fun cut(text: String): String =
    if (text.length <= READ_DOCUMENT_CHARS) text.trim()
    else text.take(READ_DOCUMENT_CHARS).trim() + "\n\n(Only the beginning of this file was read.)"
