package com.her.agent.tools

import com.her.core.ToolValidationException
import com.her.core.jsonObjectOf
import com.her.core.optStringOrNull
import com.her.core.requiredString
import com.her.data.contacts.PhoneContact
import org.json.JSONArray
import org.json.JSONObject

internal const val CONTACTS_TOOL = "search_contacts"
internal const val COMPOSE_TOOL = "compose_message"
internal const val SHARE_TOOL = "share_text"
internal const val CALL_TOOL = "call_contact"
internal const val EMAIL_TOOL = "compose_email"
internal const val SAVE_CONTACT_TOOL = "save_contact"

/** A way to reach someone: what it's called, its key in a contact, and how to tell one written out from a name. */
private enum class Reach(val noun: String, val key: String, val literal: Regex, val of: (PhoneContact) -> List<String>) {
    PHONE("number", "phones", Regex("""^\+?[\d\s().-]{3,}$"""), { it.phones }),
    EMAIL("email address", "emails", Regex("""^[^@\s]+@[^@\s]+\.[^@\s]+$"""), { it.emails }),
}

internal fun ToolRegistry.registerContactTools() {
    register(
        CONTACTS_TOOL,
        "Look up a phone number, email address or birthday in the phone's contacts by name. Read-only. To keep a birthday, call update_person with it.",
        objSchema("name" to str("Name or part of it"), required = listOf("name")),
    ) { a ->
        if (!settings.read().contactsEnabled) throw ToolValidationException("Contacts access is off. They can turn it on in Settings → What she can use → Contacts access.")
        val found = contacts.search(a.requiredString("name").trim())
            ?: throw ToolValidationException("The contacts permission is not granted. They can allow it in Settings → What she can use → Contacts access.")
        jsonObjectOf(
            "ok" to true,
            "contacts" to JSONArray(found.map { jsonObjectOf("name" to it.name, "phones" to JSONArray(it.phones), "emails" to JSONArray(it.emails), "birthday" to it.birthday) }),
        )
    }
    register(
        COMPOSE_TOOL,
        "Open a text to someone in the phone's messaging app, filled in for them to send themselves. Her never sends it. " +
            "Only when they ask to send or open it; to write or draft a text, just give it in your reply. " +
            "to is a phone number, or a name looked up in contacts. If several contacts or numbers match, it returns them: ask which one.",
        objSchema("to" to str("Phone number or contact name"), "text" to str("The message, in their words"), required = listOf("to", "text")),
    ) { a ->
        val text = a.requiredString("text").trim()
        reachOne(a.requiredString("to").trim(), Reach.PHONE) { phone ->
            composer.compose(phone, text).getOrElse { throw ToolValidationException(it.message ?: "Could not open the messaging app") }
            jsonObjectOf("ok" to true, "opened" to "messaging app", "to" to phone, "sent" to false)
        }
    }
    register(
        CALL_TOOL,
        "Open the dialer with someone's number, for them to press call. Her never calls. " +
            "Only when they ask to call. to is a number or a contact name; if several match, it returns them: ask which one.",
        objSchema("to" to str("Number or contact name"), required = listOf("to")),
    ) { a ->
        reachOne(a.requiredString("to").trim(), Reach.PHONE) { phone ->
            composer.dial(phone).getOrElse { throw ToolValidationException(it.message ?: "Could not open the dialer") }
            jsonObjectOf("ok" to true, "opened" to "dialer", "to" to phone, "called" to false)
        }
    }
    register(
        EMAIL_TOOL,
        "Open an email in their email app, filled in for them to send. Her never sends it. " +
            "Only when they ask to send or open one; to draft an email, just write it in your reply. " +
            "to is an address or a contact name; if several match, it returns them: ask which one.",
        objSchema(
            "to" to str("Address or contact name"),
            "subject" to str(),
            "text" to str("The email, in their words"),
            required = listOf("to", "text"),
        ),
    ) { a ->
        val subject = a.optStringOrNull("subject")?.trim()?.ifEmpty { null }
        val text = a.requiredString("text").trim()
        reachOne(a.requiredString("to").trim(), Reach.EMAIL) { address ->
            composer.email(address, subject, text).getOrElse { throw ToolValidationException(it.message ?: "Could not open the email app") }
            jsonObjectOf("ok" to true, "opened" to "email app", "to" to address, "sent" to false)
        }
    }
    register(
        SAVE_CONTACT_TOOL,
        "Open the new-contact screen filled in, for them to check and save. Her never saves it. " +
            "Only when they ask to save someone, such as from a business card they shared. Fill in only what they gave.",
        objSchema(
            "name" to str(),
            "phone" to str(),
            "email" to str(),
            "company" to str(),
            "title" to str("Job title"),
            required = listOf("name"),
        ),
    ) { a ->
        fun given(key: String) = a.optStringOrNull(key)?.trim()?.ifEmpty { null }
        val name = a.requiredString("name").trim()
        composer.addContact(name, given("phone"), given("email"), given("company"), given("title"))
            .getOrElse { throw ToolValidationException(it.message ?: "Could not open the contacts app") }
        jsonObjectOf("ok" to true, "opened" to "new contact screen", "name" to name, "saved" to false)
    }
    register(
        SHARE_TOOL,
        "Open the phone's share sheet with a text, for them to pick the app (WhatsApp, Telegram, email…) and the person, and send it themselves. Her never sends it. " +
            "For a plain SMS to a known person use $COMPOSE_TOOL, and for an email to a known person or address use $EMAIL_TOOL. " +
            "Say the share sheet is open only when this returns ok, never that it was sent.",
        objSchema("text" to str("The message, in their words"), "subject" to str("Email subject, only when it is an email"), required = listOf("text")),
    ) { a ->
        val subject = a.optStringOrNull("subject")?.trim()
        composer.share(a.requiredString("text").trim(), subject).getOrElse { throw ToolValidationException(it.message ?: "Could not open the share sheet") }
        jsonObjectOf("ok" to true, "opened" to "share sheet", "sent" to false)
    }
}

/**
 * Runs [use] with the one number or address [to] stands for: [to] itself when it is written out, else the only one the
 * contact it names has. When several fit, returns them as candidates to ask about instead.
 */
private fun ToolRegistry.reachOne(to: String, how: Reach, use: (String) -> JSONObject): JSONObject {
    if (how.literal.matches(to)) return use(to)
    if (!settings.read().contactsEnabled) throw ToolValidationException("Contacts access is off, so ask for the ${how.noun}, or they can turn it on in Settings → What she can use → Contacts access.")
    val found = contacts.search(to)
        ?: throw ToolValidationException("The contacts permission is not granted. Ask for the ${how.noun}, or they can allow it in Settings → What she can use → Contacts access.")
    val exact = found.filter { it.name.equals(to, ignoreCase = true) }
    val match = exact.ifEmpty { found }.singleOrNull()
    return when {
        found.isEmpty() -> throw ToolValidationException("No contact matches \"$to\". Ask for the ${how.noun}.")
        match != null && how.of(match).isEmpty() -> throw ToolValidationException("${match.name} has no ${how.noun} in contacts. Ask for the ${how.noun}.")
        match == null || how.of(match).size != 1 -> jsonObjectOf(
            "ok" to false,
            "error" to "More than one ${how.noun} fits. Ask which one, then call again with that ${how.noun}.",
            "candidates" to JSONArray(found.filter { how.of(it).isNotEmpty() }.map { jsonObjectOf("name" to it.name, how.key to JSONArray(how.of(it))) }),
        )
        else -> use(how.of(match).single())
    }
}
