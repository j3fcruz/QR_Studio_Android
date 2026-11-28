package com.patronhubdevs.qrstudio.feature.common

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.Settings
import android.widget.Toast
import com.patronhubdevs.qrstudio.domain.about.SafeLinks
import com.patronhubdevs.qrstudio.domain.payload.PayloadEncoder
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale

/** Builds the system intent for an action. Calls like dial/compose only OPEN the relevant app; they never send or call. */
object IntentFactory {
    /**
     * Opens one of the fixed PatronHubDevs addresses in the device's default browser (no WebView, no chooser).
     * Anything that is not a plain HTTPS address on the publisher's domain is refused (returns null).
     */
    fun viewHttps(url: String): Intent? =
        if (SafeLinks.isSafeHttps(url)) Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE) else null

    fun create(kind: ActionKind, p: QrPayload): Intent? = when {
        kind == ActionKind.OPEN_LINK && p is QrPayload.Url ->
            Intent(Intent.ACTION_VIEW, Uri.parse(PayloadEncoder.normalizeUrl(p.url))).addCategory(Intent.CATEGORY_BROWSABLE)
        kind == ActionKind.DIAL && p is QrPayload.Phone -> Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + Uri.encode(p.number.filter { it.isDigit() || it == '+' })))
        kind == ActionKind.SMS && p is QrPayload.Sms ->
            Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:" + Uri.encode(p.number.filter { it.isDigit() || it == '+' }))).putExtra("sms_body", p.message)
        kind == ActionKind.EMAIL && p is QrPayload.Email ->
            Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).putExtra(Intent.EXTRA_EMAIL, arrayOf(p.to)).putExtra(Intent.EXTRA_SUBJECT, p.subject).putExtra(Intent.EXTRA_TEXT, p.body)
        kind == ActionKind.MAP && p is QrPayload.Geo -> {
            val c = String.format(Locale.ROOT, "%.6f,%.6f", p.latitude, p.longitude)
            Intent(Intent.ACTION_VIEW, Uri.parse(if (p.label.isBlank()) "geo:$c" else "geo:0,0?q=$c(${Uri.encode(p.label)})"))
        }
        kind == ActionKind.ADD_CONTACT && p is QrPayload.Contact -> contactIntent(
            listOf(p.firstName, p.lastName).filter { it.isNotBlank() }.joinToString(" "), p.phone, p.email, p.organization, p.jobTitle, p.address, p.note)
        kind == ActionKind.ADD_CONTACT && p is QrPayload.Business -> contactIntent(p.name, p.phone, p.email, p.name, p.category, p.address, p.hours)
        kind == ActionKind.ADD_EVENT && p is QrPayload.CalendarEvent -> eventIntent(p)
        kind == ActionKind.WIFI_SETTINGS && p is QrPayload.Wifi -> Intent(Settings.ACTION_WIFI_SETTINGS)
        else -> null
    }

    private fun contactIntent(name: String, phone: String, email: String, company: String, job: String, postal: String, notes: String) =
        Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI)
            .putExtra(ContactsContract.Intents.Insert.NAME, name).putExtra(ContactsContract.Intents.Insert.PHONE, phone)
            .putExtra(ContactsContract.Intents.Insert.EMAIL, email).putExtra(ContactsContract.Intents.Insert.COMPANY, company)
            .putExtra(ContactsContract.Intents.Insert.JOB_TITLE, job).putExtra(ContactsContract.Intents.Insert.POSTAL, postal)
            .putExtra(ContactsContract.Intents.Insert.NOTES, notes)

    private fun eventIntent(e: QrPayload.CalendarEvent): Intent {
        val begin: Long
        val end: Long
        if (e.allDay) { // The Calendar provider expects UTC midnight for all-day events, with an exclusive end.
            begin = LocalDate.from(e.start).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            end = LocalDate.from(e.end).plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        } else {
            begin = e.start.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            end = e.end.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        }
        return Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI)
            .putExtra(CalendarContract.Events.TITLE, e.title).putExtra(CalendarContract.Events.EVENT_LOCATION, e.location)
            .putExtra(CalendarContract.Events.DESCRIPTION, e.description).putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, e.allDay)
            .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, begin).putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end)
    }

    fun launch(context: Context, intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: ActivityNotFoundException) {
            Toast.makeText(context, "No app on this device can handle that.", Toast.LENGTH_SHORT).show()
        }
    }
}
