package com.ipdial.data.sms

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SmsTemplateItem(
    val category: String,
    val title: String,
    val text: String
)

/**
 * Pure JVM-testable text formatters for the SMS composer's "+" attachment menu.
 * Every output is plain SMS text so it works reliably on all cellular networks.
 */
object SmsInsertFormatters {

    fun formatMapsCoordsUrl(latitude: Double, longitude: Double): String {
        val latStr = String.format(Locale.US, "%.6f", latitude)
        val lngStr = String.format(Locale.US, "%.6f", longitude)
        return "https://maps.google.com/?q=$latStr,$lngStr"
    }

    fun formatMapsQueryUrl(query: String): String {
        val encoded = URLEncoder.encode(query.trim(), StandardCharsets.UTF_8.name())
        return "https://maps.google.com/?q=$encoded"
    }

    fun formatLocationText(
        latitude: Double,
        longitude: Double,
        addressLabel: String = "",
        accuracyMeters: Float? = null
    ): String {
        val cleanAddr = addressLabel.trim()
        val url = formatMapsCoordsUrl(latitude, longitude)
        return buildList {
            add("My location:")
            if (cleanAddr.isNotEmpty()) add(cleanAddr)
            if (accuracyMeters != null && accuracyMeters > 0f && cleanAddr.isEmpty()) {
                add(String.format(Locale.US, "Coords: %.5f, %.5f (±%.0fm)", latitude, longitude, accuracyMeters))
            }
            add(url)
        }.joinToString("\n")
    }

    fun formatPlaceLinkText(placeQuery: String): String {
        val clean = placeQuery.trim()
        if (clean.isEmpty()) return ""
        return "Location: $clean\n${formatMapsQueryUrl(clean)}"
    }

    fun formatDateTime(timestampMs: Long, includeDate: Boolean = true, includeTime: Boolean = true): String {
        val date = Date(timestampMs)
        return when {
            includeDate && includeTime -> SimpleDateFormat("EEE, d MMM yyyy 'at' h:mm a", Locale.getDefault()).format(date)
            includeDate -> SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(date)
            includeTime -> SimpleDateFormat("h:mm a", Locale.getDefault()).format(date)
            else -> ""
        }
    }

    fun formatMeetingText(
        title: String,
        whenText: String,
        placeOrLink: String = "",
        notes: String = ""
    ): String {
        val cleanTitle = title.trim()
        val cleanWhen = whenText.trim()
        val cleanPlace = placeOrLink.trim()
        val cleanNotes = notes.trim()
        return buildList {
            add(if (cleanTitle.isNotEmpty()) "Meeting: $cleanTitle" else "Meeting Invite")
            if (cleanWhen.isNotEmpty()) add("When: $cleanWhen")
            if (cleanPlace.isNotEmpty()) add("Where: $cleanPlace")
            if (cleanNotes.isNotEmpty()) add("Note: $cleanNotes")
        }.joinToString("\n")
    }

    fun formatMyNumberText(phoneNumber: String, simLabel: String = ""): String {
        val cleanNumber = phoneNumber.trim()
        if (cleanNumber.isEmpty()) return ""
        val cleanLabel = simLabel.trim()
        return if (cleanLabel.isNotEmpty()) {
            "My number ($cleanLabel): $cleanNumber"
        } else {
            "My number: $cleanNumber"
        }
    }

    fun extractPhoneNumberCandidate(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val match = Regex("""\+?\d[\d\s\-()]{5,18}\d""").find(trimmed) ?: return null
        val digits = match.value.filter { it.isDigit() }
        return if (digits.length in 7..15) match.value.trim() else null
    }

    val defaultTemplates: List<SmsTemplateItem> = listOf(
        SmsTemplateItem("On the way", "Leaving now", "I'm leaving now and will reach soon."),
        SmsTemplateItem("On the way", "10 mins away", "I'm about 10 minutes away."),
        SmsTemplateItem("On the way", "Running late", "Running about 15 minutes late. Sorry for the wait!"),
        SmsTemplateItem("On the way", "Reached", "I've arrived. Let me know when you're ready."),
        SmsTemplateItem("Availability", "In a meeting", "I'm in a meeting right now. I'll call you back shortly."),
        SmsTemplateItem("Availability", "Call when free", "Please call me back whenever you're free."),
        SmsTemplateItem("Availability", "Share location", "Could you please share your location on Maps?"),
        SmsTemplateItem("Everyday", "Send number", "Please send me the phone number as text."),
        SmsTemplateItem("Everyday", "Received, thanks", "Received, thank you!"),
        SmsTemplateItem("Everyday", "Confirm time", "Just confirming our meeting. Does the time still work?")
    )
}
