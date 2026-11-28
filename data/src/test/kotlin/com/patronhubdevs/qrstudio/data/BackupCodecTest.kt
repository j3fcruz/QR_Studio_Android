package com.patronhubdevs.qrstudio.data

import com.patronhubdevs.qrstudio.data.backup.BackupCodec
import com.patronhubdevs.qrstudio.data.backup.BackupDecodeResult
import com.patronhubdevs.qrstudio.data.repo.RoomLibraryRepository
import com.patronhubdevs.qrstudio.domain.library.BackupSnapshot
import com.patronhubdevs.qrstudio.domain.library.Folder
import com.patronhubdevs.qrstudio.domain.library.ItemKind
import com.patronhubdevs.qrstudio.domain.library.LibraryItem
import com.patronhubdevs.qrstudio.domain.payload.PayloadType
import com.patronhubdevs.qrstudio.domain.scan.BarcodeFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCodecTest {
    private fun item(id: String, folder: String? = null, content: String = "hello") = LibraryItem(
        id, ItemKind.GENERATED, content, BarcodeFormat.QR_CODE, PayloadType.URL, "Title $id", 1L, 2L, true, folder, "fg=FF000000;bg=FFFFFFFF",
    )

    private fun ok(text: String) = (BackupCodec.decode(text) as BackupDecodeResult.Ok).snapshot
    private fun rejected(text: String) = (BackupCodec.decode(text) as BackupDecodeResult.Rejected).reason

    @Test fun roundTrip_preservesEverything_includingUnicodeAndNewlines() {
        val snap = BackupSnapshot(
            listOf(Folder("f1", "Work ✓", 5L)),
            listOf(item("a", "f1", "line1\nline2 \"quoted\" \\ é 😀"), item("b").copy(kind = ItemKind.SCANNED, favorite = false, styleSpec = null)),
        )
        assertEquals(snap, ok(BackupCodec.encode(snap, 123L)))
    }

    @Test fun emptySnapshotRoundTrips() = assertEquals(BackupSnapshot(emptyList(), emptyList()), ok(BackupCodec.encode(BackupSnapshot(emptyList(), emptyList()), 1L)))

    @Test fun garbageAndWrongShapes_areRejectedWithoutThrowing() {
        for (bad in listOf("", "not json", "{", "[]", "null", "{\"format\":1}", "{\"items\":\"x\"}", "\u0000\u0001")) assertTrue("'$bad'", BackupCodec.decode(bad) is BackupDecodeResult.Rejected)
    }

    @Test fun otherFormatAndNewerVersionAreRejected() {
        assertTrue(rejected("""{"format":"something-else","version":1,"exportedAt":1}""").contains("not a QR Studio backup"))
        assertTrue(rejected("""{"format":"patronhubdevs-qrstudio-backup","version":2,"exportedAt":1}""").contains("newer version"))
        assertTrue(rejected("""{"format":"patronhubdevs-qrstudio-backup","version":0,"exportedAt":1}""").contains("Unsupported"))
    }

    @Test fun unknownKeysAreIgnored() {
        val s = ok("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"future":true,"items":[{"id":"x","kind":"SCANNED","content":"c","createdAt":1,"updatedAt":1,"extra":5}]}""")
        assertEquals(1, s.items.size); assertEquals(BarcodeFormat.UNKNOWN, s.items[0].format); assertEquals(PayloadType.TEXT, s.items[0].payloadType)
    }

    @Test fun unknownEnumValuesDegradeSafely_butUnknownKindIsRejected() {
        val s = ok("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"items":[{"id":"x","kind":"GENERATED","content":"c","format":"HOLOGRAM","payloadType":"TELEPATHY","createdAt":1,"updatedAt":1}]}""")
        assertEquals(BarcodeFormat.UNKNOWN, s.items[0].format); assertEquals(PayloadType.TEXT, s.items[0].payloadType)
        assertTrue(rejected("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"items":[{"id":"x","kind":"EVIL","content":"c","createdAt":1,"updatedAt":1}]}""").contains("unknown type"))
    }

    @Test fun duplicateIdsKeepFirst_andDanglingFolderReferencesAreCleared() {
        val s = ok("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"folders":[{"id":"f","name":"F","createdAt":1}],
            "items":[{"id":"a","kind":"SCANNED","content":"first","createdAt":1,"updatedAt":1,"folderId":"f"},
                     {"id":"a","kind":"SCANNED","content":"second","createdAt":1,"updatedAt":1},
                     {"id":"b","kind":"SCANNED","content":"c","createdAt":1,"updatedAt":1,"folderId":"missing"}]}""")
        assertEquals(listOf("a", "b"), s.items.map { it.id }); assertEquals("first", s.items[0].content); assertEquals("f", s.items[0].folderId); assertNull(s.items[1].folderId)
    }

    @Test fun invalidIdsAndOversizedEntriesAreRejected() {
        assertTrue(BackupCodec.decode("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"items":[{"id":"","kind":"SCANNED","content":"c","createdAt":1,"updatedAt":1}]}""") is BackupDecodeResult.Rejected)
        val big = "x".repeat(BackupCodec.MAX_CONTENT_CHARS + 1)
        assertTrue(BackupCodec.decode("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"items":[{"id":"a","kind":"SCANNED","content":"$big","createdAt":1,"updatedAt":1}]}""") is BackupDecodeResult.Rejected)
        assertTrue(BackupCodec.decode(" ".repeat(BackupCodec.MAX_BYTES + 1)) is BackupDecodeResult.Rejected)
    }

    @Test fun likePatternEscapesWildcards() {
        assertNull(RoomLibraryRepository.likePattern("   "))
        assertEquals("%50\\%%", RoomLibraryRepository.likePattern("50%"))
        assertEquals("%a\\_b%", RoomLibraryRepository.likePattern(" a_b "))
        assertEquals("%a\\\\b%", RoomLibraryRepository.likePattern("a\\b"))
    }

    @Test fun sensitiveFlag_roundTrips_andOldBackupsWithoutItDefaultToFalseForOrdinaryContent() {
        val snap = BackupSnapshot(emptyList(), listOf(item("a", content = "otpauth://totp/x?secret=ABC").copy(sensitive = true), item("b")))
        val back = ok(BackupCodec.encode(snap, 1L))
        assertTrue(back.items.first { it.id == "a" }.sensitive); assertTrue(!back.items.first { it.id == "b" }.sensitive)
        val old = ok("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"items":[{"id":"x","kind":"SCANNED","content":"https://example.com","createdAt":1,"updatedAt":1}]}""")
        assertTrue(!old.items.single().sensitive)
    }

    @Test fun aFileThatClaimsNotSensitive_isReclassifiedFromItsContent() {
        val s = ok("""{"format":"patronhubdevs-qrstudio-backup","version":1,"exportedAt":1,"items":[
            {"id":"a","kind":"SCANNED","content":"otpauth://totp/x?secret=ABC","createdAt":1,"updatedAt":1,"sensitive":false},
            {"id":"b","kind":"SCANNED","content":"WIFI:T:WPA;S:N;P:12345678;;","createdAt":1,"updatedAt":1},
            {"id":"c","kind":"SCANNED","content":"https://example.com","createdAt":1,"updatedAt":1}]}""")
        assertEquals(listOf(true, true, false), s.items.map { it.sensitive })
    }
}
