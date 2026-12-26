package dev.healthlog.android.models.documents

import dev.healthlog.android.models.AccountAccess
import dev.healthlog.android.models.AccountAccessEntry
import dev.healthlog.android.models.AccountAccessSection
import dev.healthlog.android.models.AccountRecordKind
import dev.healthlog.android.services.HTTPMethod
import dev.healthlog.android.util.decodeJSON
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** From `GuardianDocumentRoutesTests.swift`: what the server would refuse is refused before anything leaves the phone. */
class GuardianDocumentRoutesTests {
    private fun entry(level: String, kind: String, sections: String = "null", canWrite: Boolean = true): AccountAccessEntry =
        decodeJSON("""{"accountId":"acc-1","username":"x","level":"$level","recordKind":"$kind","sections":$sections,"canWrite":$canWrite}""".toByteArray())

    private fun access(entry: AccountAccessEntry, kind: AccountRecordKind) = AccountAccess(accounts = listOf(entry), active = entry, recordKind = kind, canSwitch = true)

    @Test
    fun `the table follows what the server declares`() {
        val inbound = "/api/documents/inbound"
        val read = DocumentRouteAccess.Need.read
        val guardian = DocumentRouteAccess.Need.guardian
        val owner = DocumentRouteAccess.Need.ownerOnly
        val table = listOf(
            Triple(inbound, HTTPMethod.get, read), Triple(inbound, HTTPMethod.post, guardian), Triple("$inbound/doc1", HTTPMethod.get, read),
            Triple("$inbound/doc1", HTTPMethod.patch, guardian), Triple("$inbound/doc1", HTTPMethod.delete, guardian), Triple("$inbound/doc1/original", HTTPMethod.get, read),
            Triple("$inbound/doc1/thumbnail", HTTPMethod.get, read), Triple("$inbound/doc1/summary", HTTPMethod.get, guardian), Triple("$inbound/doc1/chat", HTTPMethod.post, guardian),
            Triple("$inbound/doc1/facts/f1", HTTPMethod.patch, guardian), Triple("$inbound/doc1/confirm", HTTPMethod.post, guardian), Triple("$inbound/doc1/restore", HTTPMethod.post, guardian),
            Triple("$inbound/doc1/purge", HTTPMethod.delete, owner), Triple("$inbound/bulk", HTTPMethod.post, guardian), Triple("$inbound/capability", HTTPMethod.get, guardian),
            Triple("$inbound/deleted", HTTPMethod.get, guardian), Triple("$inbound/reindex", HTTPMethod.post, guardian), Triple("$inbound/usage", HTTPMethod.get, read),
            Triple("$inbound/layout", HTTPMethod.get, read), Triple("$inbound/layout", HTTPMethod.put, owner), Triple("$inbound/source", HTTPMethod.post, owner),
            Triple("/api/documents/sources", HTTPMethod.get, owner), Triple("/api/documents/sources/paperless/import", HTTPMethod.post, owner),
        )
        for ((path, method, need) in table) assertEquals("$method $path", need, DocumentRouteAccess.need(path, method))
        assertNull(DocumentRouteAccess.need("/api/documentsX", HTTPMethod.get))
        assertNull(DocumentRouteAccess.need("/api/labs", HTTPMethod.get))
    }

    @Test
    fun `only the manager of a managed profile is its guardian, and only for the sections granted`() {
        assertTrue(entry("manage", "managed").isGuardianOfManagedProfile)
        assertTrue(entry("manage", "managed").allowsGuardian(AccountAccessSection.documents))
        assertFalse(entry("manage", "shared").isGuardianOfManagedProfile)
        assertFalse(entry("write", "managed").isGuardianOfManagedProfile)
        val scoped = entry("manage", "managed", sections = """["labs"]""")
        assertTrue(scoped.isGuardianOfManagedProfile)
        assertFalse(scoped.allowsGuardian(AccountAccessSection.documents))
    }

    @Test
    fun `the owner and the guardian confirm what a document states, no other share does`() {
        assertTrue(AccountAccess.ownerOnly.reviewsDocumentFacts)
        assertTrue(access(entry("manage", "managed"), AccountRecordKind.managed).reviewsDocumentFacts)
        assertFalse(access(entry("manage", "shared"), AccountRecordKind.shared).reviewsDocumentFacts)
    }
}
