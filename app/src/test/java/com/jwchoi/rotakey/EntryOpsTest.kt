package com.jwchoi.rotakey

import com.jwchoi.rotakey.model.Entry
import com.jwchoi.rotakey.model.EntryOps
import com.jwchoi.rotakey.model.LinkGroup
import com.jwchoi.rotakey.model.SecurityAudit
import com.jwchoi.rotakey.model.VaultData
import com.jwchoi.rotakey.model.VaultOps
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** PC에서 바꾸기/이미 바꿨어요(D10), 이전 기록, pending 유지 */
class EntryOpsTest {
    private fun entry(id: String = "1", pw: String = "Old#Pass11!") =
        Entry(id = id, title = "t$id", password = pw, createdAt = 0, updatedAt = 0, passwordChangedAt = 0)

    @Test fun pending_keepsCurrent_untilComplete() {
        val e = EntryOps.startPending(entry(), "New#PassWD22?", 100)
        assertEquals("Old#Pass11!", e.password)
        assertEquals("New#PassWD22?", e.pendingPassword)
        val done = EntryOps.completePending(e, 200)
        assertEquals("New#PassWD22?", done.password)
        assertNull(done.pendingPassword)
        assertEquals("Old#Pass11!", done.history.first().password)
        assertEquals(200, done.passwordChangedAt)
    }

    @Test fun cancel_keepsCurrent() {
        val e = EntryOps.cancelPending(EntryOps.startPending(entry(), "X", 1), 2)
        assertEquals("Old#Pass11!", e.password); assertNull(e.pendingPassword); assertTrue(e.history.isEmpty())
    }

    @Test fun history_max5_oldestDropped() {
        var e = entry(pw = "p0")
        for (i in 1..7) e = EntryOps.commitPassword(e, "p$i", i.toLong())
        assertEquals("p7", e.password)
        assertEquals(listOf("p6", "p5", "p4", "p3", "p2"), e.history.map { it.password })
    }

    @Test fun pending_survivesSerialization_restart() {
        val json = Json { encodeDefaults = true; ignoreUnknownKeys = true }
        val d = VaultData(entries = listOf(EntryOps.startPending(entry(), "New#PassWD22?", 5)))
        val restored = json.decodeFromString(VaultData.serializer(), json.encodeToString(VaultData.serializer(), d))
        assertEquals("Old#Pass11!", restored.entries[0].password)
        assertEquals("New#PassWD22?", restored.entries[0].pendingPassword)
    }

    @Test fun group_commit_updatesAllMembers() {
        val a = entry("a").copy(groupId = "g"); val b = entry("b").copy(groupId = "g"); val c = entry("c")
        val d = VaultData(entries = listOf(a, b, c), groups = listOf(LinkGroup("g", "회사", listOf("a", "b"))))
        val r = VaultOps.commitWithGroup(d, "a", "Shared#New33!", 10)
        assertEquals("Shared#New33!", r.entries[0].password)
        assertEquals("Shared#New33!", r.entries[1].password)
        assertEquals("Old#Pass11!", r.entries[2].password)
    }

    @Test fun reuse_detected() {
        val e = EntryOps.commitPassword(entry(), "Newer#Pw12!", 1)
        assertTrue(EntryOps.isReused(e, "Old#Pass11!"))
    }

    @Test fun categoryDefaultInterval() {
        val d = VaultData()
        assertEquals(90, VaultOps.defaultIntervalFor(d, "회사"))
        assertEquals(180, VaultOps.defaultIntervalFor(d, "금융"))
        assertNull(VaultOps.defaultIntervalFor(d, "개인"))
    }

    @Test fun audit_counts() {
        val day = 24L * 60 * 60 * 1000
        val list = listOf(
            entry("1", "short"),
            entry("2", "Same#Pass123!"), entry("3", "Same#Pass123!"),
            entry("4", "Good#Pass456!").copy(changeIntervalDays = 30, passwordChangedAt = 0),
            entry("5", "Good#Pass789!").copy(pendingPassword = "x", pendingCreatedAt = 0),
        )
        val s = SecurityAudit.summarize(list, 40 * day)
        assertEquals(1, s.weak); assertEquals(2, s.reused); assertEquals(1, s.overdue); assertEquals(1, s.stalePending)
    }
}
