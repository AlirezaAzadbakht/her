package com.her.domain

/** How many things one message can carry. */
const val MAX_SHARED = 5

/**
 * Something waiting to go with the next message, already turned into text. [name] is the file's, null for shared text.
 * [images] name the photos themselves (see com.her.data.remote.Attachments), which go with this message only.
 */
data class SharedItem(val name: String?, val text: String, val images: List<String> = emptyList())

/** What the model reads: one item as it is, several each under its own heading. Null when there is nothing. */
fun List<SharedItem>.sharedText(): String? = when (size) {
    0 -> null
    1 -> first().text
    else -> withIndex().joinToString("\n\n") { (i, item) ->
        "Item ${i + 1} of $size${item.name?.let { " ($it)" }.orEmpty()}:\n${item.text}"
    }
}
