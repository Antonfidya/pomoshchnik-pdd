package ru.p10.pdd.core

import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class LegalPackageTest {
    @Test
    fun packageRoundTripAndValidation() {
        val snapshot = LegalCatalog.snapshot
        val restored = Json.decodeFromString<LegalPackage>(Json.encodeToString(snapshot))
        restored.validate()
        assertEquals(snapshot, restored)
        val provision = snapshot.provisions.first()
        for (invalid in listOf(
            provision.copy(title = " "),
            provision.copy(edition = ""),
            provision.copy(url = "https://www.mos.ru/"),
            provision.copy(url = "https://www.mos.ru.attacker.example/source"),
            provision.copy(effectiveFrom = "2026-02-29"),
            provision.copy(effectiveThrough = "2027-01-01"),
            provision.copy(effectiveThrough = "2025-08-31"),
        )) {
            assertThrows(IllegalArgumentException::class.java) {
                snapshot.copy(provisions = listOf(invalid)).validate()
            }
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(provisions = listOf(provision, provision)).validate()
        }
        assertThrows(IllegalArgumentException::class.java) {
            snapshot.copy(schemaVersion = 2).validate()
        }
    }

    @Test
    fun distinguishesEmptyResultsFromUnavailableEdition() {
        assertEquals(LegalDateStatus.UNKNOWN_DATE, LegalCatalog.lookup("ДТП", null).dateStatus)
        assertEquals(LegalDateStatus.INVALID_DATE, LegalCatalog.lookup("ДТП", "16.12.2026").dateStatus)
        assertEquals(LegalDateStatus.UNVERIFIED_EDITION, LegalCatalog.lookup("ДТП", "2026-12-30").dateStatus)
        assertEquals(LegalLookup(LegalDateStatus.COVERED), LegalCatalog.lookup("другое", "2025-09-01"))
    }
}
