package com.her.core

import java.util.Locale

// ponytail: a handful of countries Her is used in; add a row when someone is somewhere else.
private val LINES = mapOf(
    "IR" to "[1480](tel:1480) counselling line (صدای مشاور), [123](tel:123) social emergency (اورژانس اجتماعی), [115](tel:115) ambulance",
    "US" to "[988](tel:988) Suicide & Crisis Lifeline, [911](tel:911) emergency",
    "CA" to "[988](tel:988) Suicide Crisis Helpline, [911](tel:911) emergency",
    "GB" to "[116 123](tel:116123) Samaritans, [999](tel:999) emergency",
    "IE" to "[116 123](tel:116123) Samaritans, [112](tel:112) emergency",
    "AU" to "[13 11 14](tel:131114) Lifeline, [000](tel:000) emergency",
    "DE" to "[0800 111 0 111](tel:08001110111) TelefonSeelsorge, [112](tel:112) emergency",
)

/**
 * Crisis lines where they are, as markdown tel: links that open the dialer when tapped, or null where we don't know them.
 * Iran's time zone settles it, since Persian phones are often set to another region; otherwise the phone's region.
 */
fun crisisLines(zoneId: String?, region: String = Locale.getDefault().country): String? =
    LINES[if (zoneId == "Asia/Tehran") "IR" else region.uppercase()]
