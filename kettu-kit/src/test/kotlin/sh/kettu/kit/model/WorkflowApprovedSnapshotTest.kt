package sh.kettu.kit.model

import kotlinx.serialization.json.decodeFromJsonElement
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class WorkflowApprovedSnapshotTest {

    @Test
    fun `decodes changed workflow approval snapshot and timestamps cleanly`() {
        val raw = """
            {
              "entry": {
                "id": "release",
                "source": "github",
                "name": "Release",
                "problems": [],
                "approval": "changed",
                "hash": "new-hash",
                "file": "/Users/me/.kettu/workflows/release.yaml",
                "addedAt": 10,
                "approvedAt": 100,
                "changedAt": 250,
                "pins": {}
              },
              "text": "format: 1\nname: Release v2\n",
              "approved": {
                "hash": "old-hash",
                "text": "format: 1\nname: Release\n",
                "workflow": {
                  "format": 1,
                  "name": "Release",
                  "description": "Ship releases",
                  "locales": {},
                  "sendBackLimit": 3,
                  "steps": []
                },
                "approvedAt": 100,
                "changedAt": 250
              }
            }
        """.trimIndent()
        val full = KettuJson.decodeFromJsonElement<WorkflowFile>(KettuJson.parseToJsonElement(raw))
        assertEquals(WorkflowApproval.CHANGED, full.entry.approval)
        assertEquals(100.0, full.entry.approvedAt)
        assertEquals(250.0, full.entry.changedAt)
        assertEquals("format: 1\nname: Release v2\n", full.text)
        assertEquals("old-hash", full.approved?.hash)
        assertEquals("format: 1\nname: Release\n", full.approved?.text)
        assertEquals("Release", full.approved?.workflow?.name)
        assertEquals(100.0, full.approved?.approvedAt)
        assertEquals(250.0, full.approved?.changedAt)

        // Legacy approval record without saved YAML copy or approval timestamp.
        val legacyRaw = """
            {
              "entry": {
                "id": "release",
                "source": "user",
                "name": "Release",
                "approval": "changed",
                "hash": "new-hash"
              },
              "text": "format: 1\n",
              "approved": {
                "hash": "old-hash",
                "text": null,
                "workflow": null,
                "approvedAt": null,
                "changedAt": 250
              }
            }
        """.trimIndent()
        val legacy = KettuJson.decodeFromJsonElement<WorkflowFile>(KettuJson.parseToJsonElement(legacyRaw))
        assertEquals("old-hash", legacy.approved?.hash)
        assertNull(legacy.approved?.text)
        assertNull(legacy.approved?.workflow)
        assertNull(legacy.approved?.approvedAt)
        assertEquals(250.0, legacy.approved?.changedAt)

        // Older host omitting `approved`, `approvedAt`, and `changedAt`.
        val olderRaw = """
            {
              "entry": {
                "id": "release",
                "source": "user",
                "name": "Release",
                "approval": "pending",
                "hash": "h1"
              },
              "text": "format: 1\n"
            }
        """.trimIndent()
        val older = KettuJson.decodeFromJsonElement<WorkflowFile>(KettuJson.parseToJsonElement(olderRaw))
        assertNull(older.entry.approvedAt)
        assertNull(older.entry.changedAt)
        assertNull(older.approved)
    }
}
