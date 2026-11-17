package com.patronhubdevs.qrstudio.feature.common

import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.security.RiskLevel
import com.patronhubdevs.qrstudio.domain.security.UrlInspection

enum class ActionKind { OPEN_LINK, DIAL, SMS, EMAIL, MAP, ADD_CONTACT, ADD_EVENT, WIFI_SETTINGS }

data class PayloadAction(val kind: ActionKind, val label: String)

/** Decides which single "do something with this" button a payload gets. Pure logic; nothing here launches anything. */
object PayloadActions {
    fun primaryFor(payload: QrPayload, inspection: UrlInspection?): PayloadAction? = when (payload) {
        // Links are offered only when the inspector says they are ordinary web URLs; dangerous schemes get no button at all.
        is QrPayload.Url -> if (inspection?.canOpenInBrowser == true) PayloadAction(ActionKind.OPEN_LINK, "Open link…") else null
        is QrPayload.Phone -> PayloadAction(ActionKind.DIAL, "Open dialer")
        is QrPayload.Sms -> PayloadAction(ActionKind.SMS, "Compose SMS")
        is QrPayload.Email -> PayloadAction(ActionKind.EMAIL, "Compose email")
        is QrPayload.Geo -> PayloadAction(ActionKind.MAP, "Show on map")
        is QrPayload.Contact, is QrPayload.Business -> PayloadAction(ActionKind.ADD_CONTACT, "Add contact")
        is QrPayload.CalendarEvent -> PayloadAction(ActionKind.ADD_EVENT, "Add to calendar")
        is QrPayload.Wifi -> PayloadAction(ActionKind.WIFI_SETTINGS, "Wi-Fi settings")
        else -> null
    }

    /** Anything the heuristics flagged needs an explicit extra confirmation before a link is opened. */
    fun needsConfirmation(inspection: UrlInspection?): Boolean = inspection != null && inspection.risk != RiskLevel.NO_HEURISTIC_FLAGS
}
