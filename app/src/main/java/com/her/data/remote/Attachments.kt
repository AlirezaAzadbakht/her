package com.her.data.remote

import java.io.File
import java.util.UUID

/**
 * Photos waiting to go with a message, kept as the JPEG the model gets until she has answered it; after that only
 * their text stays. Messages name them by file name, never by path.
 */
class Attachments(private val dir: File) {
    /** Keeps [jpeg] and returns its name. */
    fun save(jpeg: ByteArray): String {
        dir.mkdirs()
        val name = "${UUID.randomUUID()}.jpg"
        File(dir, name).writeBytes(jpeg)
        return name
    }

    /** The file for [name], or null when the name isn't one of ours or it is gone. */
    fun file(name: String): File? = File(dir, name).takeIf { NAME.matches(name) && it.isFile }

    fun dataUrl(name: String): String? = file(name)?.let { runCatching { jpegDataUrl(it.readBytes()) }.getOrNull() }

    fun delete(names: List<String>) = names.forEach { file(it)?.delete() }

    private companion object {
        val NAME = Regex("[0-9a-f-]{36}\\.jpg")
    }
}
