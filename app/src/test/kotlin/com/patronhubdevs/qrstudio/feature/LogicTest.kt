package com.patronhubdevs.qrstudio.feature

import com.patronhubdevs.qrstudio.domain.payload.PayloadParser
import com.patronhubdevs.qrstudio.domain.payload.QrPayload
import com.patronhubdevs.qrstudio.domain.security.UrlInspector
import com.patronhubdevs.qrstudio.feature.common.ActionKind
import com.patronhubdevs.qrstudio.feature.common.PayloadActions
import com.patronhubdevs.qrstudio.feature.scan.CameraPermissionState
import com.patronhubdevs.qrstudio.feature.scan.resolveCameraPermission
import com.patronhubdevs.qrstudio.ui.nav.NavRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraPermissionLogicTest {
    @Test fun granted_winsOverEverything() {
        for (asked in listOf(true, false)) for (rationale in listOf(true, false))
            assertEquals(CameraPermissionState.GRANTED, resolveCameraPermission(true, asked, rationale))
    }
    @Test fun neverAsked_needsARequest_evenThoughRationaleIsFalse() = assertEquals(CameraPermissionState.NEEDS_REQUEST, resolveCameraPermission(false, false, false))
    @Test fun deniedOnce_canAskAgain() = assertEquals(CameraPermissionState.DENIED_CAN_ASK_AGAIN, resolveCameraPermission(false, true, true))
    @Test fun deniedWithDontAskAgain_isPermanent_andNeedsSettings() = assertEquals(CameraPermissionState.DENIED_PERMANENTLY, resolveCameraPermission(false, true, false))
}

class PayloadActionsTest {
    private fun action(raw: String): ActionKind? {
        val p = PayloadParser.parse(raw)
        return PayloadActions.primaryFor(p, (p as? QrPayload.Url)?.let { UrlInspector.inspect(it.url) })?.kind
    }

    @Test fun ordinaryLinks_getAnOpenAction_butDangerousSchemesNeverDo() {
        assertEquals(ActionKind.OPEN_LINK, action("https://example.com"))
        assertEquals(ActionKind.OPEN_LINK, action("http://example.com"))
        for (bad in listOf("javascript:alert(1)", "data:text/html,x", "file:///etc/passwd", "intent://x#Intent;end", "market://details?id=x", "https://")) assertNull(bad, action(bad))
    }

    @Test fun otherTypesGetTheirNaturalAction() {
        assertEquals(ActionKind.DIAL, action("tel:+15551234"))
        assertEquals(ActionKind.SMS, action("smsto:+15551234:hi"))
        assertEquals(ActionKind.EMAIL, action("mailto:a@b.com"))
        assertEquals(ActionKind.MAP, action("geo:1.5,2.5"))
        assertEquals(ActionKind.ADD_CONTACT, action("BEGIN:VCARD\nN:L;F;;;\nEND:VCARD"))
        assertEquals(ActionKind.ADD_EVENT, action("BEGIN:VEVENT\nSUMMARY:x\nDTSTART:20250101T100000\nEND:VEVENT"))
        assertEquals(ActionKind.WIFI_SETTINGS, action("WIFI:T:WPA;S:N;P:12345678;;"))
    }

    @Test fun plainTextAndMalformedContent_getNoAction() {
        assertNull(action("just some text")); assertNull(action("WIFI:T:WPA;P:x;;")); assertNull(action("PRODUCT\nName: Mug"))
    }

    @Test fun confirmationIsRequiredForAnyFlaggedLink_andNotForCleanOnes() {
        assertFalse(PayloadActions.needsConfirmation(UrlInspector.inspect("https://example.com")))
        assertTrue(PayloadActions.needsConfirmation(UrlInspector.inspect("http://example.com")))
        assertTrue(PayloadActions.needsConfirmation(UrlInspector.inspect("https://bit.ly/x")))
        assertTrue(PayloadActions.needsConfirmation(UrlInspector.inspect("https://paypal.com@evil.example/")))
        assertFalse(PayloadActions.needsConfirmation(null))
    }
}

class NavRoutesTest {
    @Test fun mapsRoutesWithAndWithoutArguments() {
        assertEquals("scan", NavRoutes.topLevelRoute("scan")); assertEquals("create", NavRoutes.topLevelRoute("create?itemId={itemId}"))
        assertEquals("create", NavRoutes.topLevelRoute("create?itemId=abc")); assertEquals("settings", NavRoutes.topLevelRoute("settings"))
        assertNull(NavRoutes.topLevelRoute(null)); assertNull(NavRoutes.topLevelRoute("unknown")); assertNull(NavRoutes.topLevelRoute("scanner"))
    }

    @Test fun editRouteEncodesIds() {
        assertEquals("create?itemId=a%2Fb%26c", NavRoutes.editRoute("a/b&c")); assertEquals("create?itemId=abc-123", NavRoutes.editRoute("abc-123"))
    }
}
