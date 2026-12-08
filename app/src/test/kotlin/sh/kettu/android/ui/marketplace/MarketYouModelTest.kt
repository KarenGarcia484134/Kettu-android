package sh.kettu.android.ui.marketplace

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.ListingVisibility
import sh.kettu.kit.model.MarketAccount
import sh.kettu.kit.model.MarketMine
import sh.kettu.kit.model.MarketPublished
import sh.kettu.kit.model.MineListing
import sh.kettu.kit.model.MineVersion
import sh.kettu.kit.model.PublishDraft
import sh.kettu.kit.model.PublishManifest
import sh.kettu.kit.model.PublishOrigin
import sh.kettu.kit.model.VersionStatus

class MarketYouModelTest {

    @Test
    fun `stats and Needs you items aggregate real listings, refused versions, and drafts`() {
        val refusedListing = MineListing(
            id = "l1",
            handle = "amigoer",
            slug = "release-skills",
            name = "Release skills",
            kind = "skill",
            visibility = ListingVisibility.EVERYONE,
            current = "1.1.0",
            installs = MineListing.Installs(total = 1204, week = 86, days = listOf(10, 12, 15)),
            versions = listOf(
                MineVersion(
                    version = "1.2.0",
                    status = VersionStatus.REFUSED,
                    refusal = MineVersion.Refusal(reason = "It runs git push without saying so", at = "2026-12-06T00:00:00Z"),
                ),
                MineVersion(version = "1.1.0", status = VersionStatus.LIVE),
            ),
        )
        val liveListing = MineListing(
            id = "l2",
            handle = "amigoer",
            slug = "worktree-cleanup",
            name = "Worktree cleanup",
            kind = "workflow",
            visibility = ListingVisibility.EVERYONE,
            current = "1.0.0",
            installs = MineListing.Installs(total = 86, week = 31),
            versions = listOf(MineVersion(version = "1.0.0", status = VersionStatus.LIVE)),
        )
        val draft = PublishDraft(
            id = "d1",
            path = "/Users/amigoer/.kettu/workflows/worktree-cleanup",
            manifest = PublishManifest(slug = "worktree-cleanup", name = "Worktree cleanup", kind = "workflow", version = "1.1.0"),
            agentId = "claude-code",
            sessionTitle = "Clean up stale worktrees",
        )
        val published = MarketPublished(
            account = MarketAccount(name = "Amigoer", email = "i@amigoer.com"),
            mine = MarketMine(listings = listOf(refusedListing, liveListing)),
            drafts = listOf(draft),
            origins = mapOf("l1" to PublishOrigin(path = "/Users/amigoer/skills/release-skills")),
        )

        val stats = computeYouPageStats(published)
        assertEquals(2, stats.listings)
        assertEquals(1290, stats.totalInstalls)
        assertEquals(117, stats.weekInstalls)

        val needs = buildYouNeedsItems(published)
        assertEquals(2, needs.size)
        val first = needs[0] as YouNeedsItem.RefusedVersion
        assertEquals("1.2.0", first.version.version)
        assertEquals("/Users/amigoer/skills/release-skills", first.originPath)
        assertTrue(needs[1] is YouNeedsItem.DraftReady)

        val prompt = buildFixInSessionPrompt(first.listing, first.version, first.originPath)
        assertTrue(prompt.contains("Release skills 1.2.0"))
        assertTrue(prompt.contains("It runs git push"))
        assertTrue(prompt.contains("/Users/amigoer/skills/release-skills"))
    }

    @Test
    fun `listing redesign pills distinguish Changes requested, In review, Live, and Taken down`() {
        val base = MineListing(
            id = "x",
            handle = "demo",
            slug = "x",
            name = "X",
            kind = "skill",
            current = "1.0.0",
            versions = listOf(MineVersion(version = "1.0.0", status = VersionStatus.LIVE)),
        )
        assertEquals("Live" to "ok", listingRedesignPill(base))
        assertEquals(
            "In review" to "info",
            listingRedesignPill(base.copy(versions = listOf(MineVersion(version = "1.1.0", status = VersionStatus.HELD)))),
        )
        assertEquals(
            "Changes requested" to "warn",
            listingRedesignPill(base.copy(versions = listOf(MineVersion(version = "1.1.0", status = VersionStatus.REFUSED)))),
        )
        assertEquals(
            "Taken down" to "danger",
            listingRedesignPill(base.copy(takenDown = MineListing.TakenDown("Policy", "2026-12-06"))),
        )
    }
}
