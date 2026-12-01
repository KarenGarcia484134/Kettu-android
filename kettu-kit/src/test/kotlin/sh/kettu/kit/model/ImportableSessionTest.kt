package sh.kettu.kit.model

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.core.KettuJson

class ImportableSessionTest {

    @Test
    fun decodesCrossFolderFieldsAndListAllCapability() {
        val rawPage = """
            {
              "sessions": [
                {
                  "acpSessionId": "acp-1",
                  "title": "Fix sync bug",
                  "updatedAt": "2026-11-30T10:00:00Z",
                  "imported": false,
                  "held": true,
                  "cwd": "/Users/dev/other-repo"
                },
                {
                  "acpSessionId": "acp-2",
                  "title": "Already here",
                  "imported": true,
                  "importedProjectPath": "/Users/dev/kettu"
                }
              ],
              "nextCursor": "cursor-2"
            }
        """.trimIndent()
        val page = KettuJson.decodeFromString<ImportableSessions>(rawPage)
        assertEquals(2, page.sessions.size)
        assertEquals("cursor-2", page.nextCursor)
        assertEquals("/Users/dev/other-repo", page.sessions[0].cwd)
        assertEquals(true, page.sessions[0].held)
        assertNull(page.sessions[0].importedProjectPath)
        assertTrue(page.sessions[1].imported)
        assertEquals("/Users/dev/kettu", page.sessions[1].importedProjectPath)

        val rawCaps = """{"listSessions": true, "listAllSessions": true, "forkSession": true}"""
        val caps = KettuJson.decodeFromString<AgentStatus.Capabilities>(rawCaps)
        assertEquals(true, caps.listSessions)
        assertEquals(true, caps.listAllSessions)
        assertEquals(true, caps.forkSession)
    }
}
