package com.her.data.contacts

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.ContactsContract.CommonDataKinds.Email
import android.provider.ContactsContract.CommonDataKinds.Event
import android.provider.ContactsContract.CommonDataKinds.Phone
import androidx.core.content.ContextCompat
import com.her.reminders.herOnScreen

data class PhoneContact(val name: String, val phones: List<String>, val birthday: String?, val emails: List<String> = emptyList())

/** Read-only view of the phone's contacts. Null means there is no permission to look. */
fun interface ContactsSource {
    fun search(name: String): List<PhoneContact>?

    companion object {
        val NONE = ContactsSource { null }
    }
}

class AndroidContacts(private val context: Context) : ContactsSource {
    override fun search(name: String): List<PhoneContact>? {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) return null
        val found = linkedMapOf<Long, PhoneContact>()
        // One pass over the phone, email and birthday rows of contacts whose name matches.
        context.contentResolver.query(
            ContactsContract.Data.CONTENT_URI,
            arrayOf(ContactsContract.Data.CONTACT_ID, ContactsContract.Data.DISPLAY_NAME, ContactsContract.Data.MIMETYPE, ContactsContract.Data.DATA1, ContactsContract.Data.DATA2),
            "${ContactsContract.Data.DISPLAY_NAME} LIKE ? AND ${ContactsContract.Data.MIMETYPE} IN (?, ?, ?)",
            arrayOf("%$name%", Phone.CONTENT_ITEM_TYPE, Email.CONTENT_ITEM_TYPE, Event.CONTENT_ITEM_TYPE),
            "${ContactsContract.Data.DISPLAY_NAME} ASC",
        )?.use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val current = found.getOrPut(id) { PhoneContact(c.getString(1).orEmpty(), emptyList(), null) }
                val value = c.getString(3) ?: continue
                found[id] = when (c.getString(2)) {
                    Phone.CONTENT_ITEM_TYPE -> if (value in current.phones) current else current.copy(phones = current.phones + value)
                    Email.CONTENT_ITEM_TYPE -> if (value in current.emails) current else current.copy(emails = current.emails + value)
                    else -> if (c.getInt(4) == Event.TYPE_BIRTHDAY) current.copy(birthday = value) else current
                }
            }
        }
        return found.values.take(MAX_RESULTS)
    }

    private companion object {
        const val MAX_RESULTS = 8
    }
}

/**
 * Opens the phone's own apps filled in: a text, an email, the dialer, a new contact. They press send, call or save
 * themselves. Her never does.
 */
fun interface MessageComposer {
    /** Opens a text in the messaging app. */
    fun compose(phone: String, text: String): Result<Unit>

    /** Opens the share sheet with the text, for any app they pick: WhatsApp, Telegram, email. */
    fun share(text: String, subject: String?): Result<Unit> = notHere("Sharing")

    /** Opens the dialer with the number in. */
    fun dial(phone: String): Result<Unit> = notHere("Calling")

    /** Opens an email to [to] in the email app. */
    fun email(to: String, subject: String?, text: String): Result<Unit> = notHere("Email")

    /** Opens the new-contact screen with what is known. */
    fun addContact(name: String, phone: String?, email: String?, company: String?, title: String?): Result<Unit> = notHere("Adding a contact")

    companion object {
        val NONE = MessageComposer { _, _ -> notHere("Opening a text") }
    }
}

private fun notHere(what: String) = Result.failure<Unit>(IllegalStateException("$what is not available here"))

class AndroidMessageComposer(private val context: Context) : MessageComposer {
    override fun compose(phone: String, text: String) = open(
        Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", phone, null)).putExtra("sms_body", text),
        "No messaging app on this phone takes texts",
        "The messaging app",
    )

    override fun share(text: String, subject: String?): Result<Unit> = runCatching {
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        subject?.let { send.putExtra(Intent.EXTRA_SUBJECT, it) }
        if (!herOnScreen()) error("The share sheet can only be opened while Her is on screen.")
        context.startActivity(Intent.createChooser(send, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    override fun dial(phone: String) = open(
        Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone, null)),
        "No phone app on this phone can call",
        "The dialer",
    )

    override fun email(to: String, subject: String?, text: String) = open(
        Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
            .putExtra(Intent.EXTRA_EMAIL, arrayOf(to))
            .putExtra(Intent.EXTRA_TEXT, text)
            .apply { subject?.let { putExtra(Intent.EXTRA_SUBJECT, it) } },
        "No email app on this phone",
        "The email app",
    )

    override fun addContact(name: String, phone: String?, email: String?, company: String?, title: String?) = open(
        Intent(ContactsContract.Intents.Insert.ACTION).setType(ContactsContract.RawContacts.CONTENT_TYPE)
            .putExtra(ContactsContract.Intents.Insert.NAME, name)
            .apply {
                phone?.let { putExtra(ContactsContract.Intents.Insert.PHONE, it) }
                email?.let { putExtra(ContactsContract.Intents.Insert.EMAIL, it) }
                company?.let { putExtra(ContactsContract.Intents.Insert.COMPANY, it) }
                title?.let { putExtra(ContactsContract.Intents.Insert.JOB_TITLE, it) }
            },
        "No contacts app on this phone",
        "The contacts app",
    )

    /** Starts [intent] when an app takes it and Her is on screen: Android drops activity starts from the background. */
    private fun open(intent: Intent, noApp: String, app: String): Result<Unit> = runCatching {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (intent.resolveActivity(context.packageManager) == null) error(noApp)
        if (!herOnScreen()) error("$app can only be opened while Her is on screen.")
        context.startActivity(intent)
    }
}
