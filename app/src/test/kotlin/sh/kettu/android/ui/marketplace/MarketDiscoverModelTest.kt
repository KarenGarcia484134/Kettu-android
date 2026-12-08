package sh.kettu.android.ui.marketplace

import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import sh.kettu.kit.model.CatalogSection
import sh.kettu.kit.model.CatalogServer
import sh.kettu.kit.model.CatalogSkill
import sh.kettu.kit.model.CommunityItem
import sh.kettu.kit.model.MarketAccount
import sh.kettu.kit.model.MarketCatalog
import sh.kettu.kit.model.MarketMine
import sh.kettu.kit.model.MarketPublished
import sh.kettu.kit.model.MarketSettings
import sh.kettu.kit.model.MarketSkills
import sh.kettu.kit.model.McpSpec
import sh.kettu.kit.model.MineListing
import sh.kettu.kit.model.MineVersion
import sh.kettu.kit.model.PublishDraft
import sh.kettu.kit.model.PublishManifest
import sh.kettu.kit.model.VersionStatus

class MarketDiscoverModelTest {

    private fun httpSpec(url: String): McpSpec = McpSpec(
        buildJsonObject {
            put("type", "http")
            put("transport", "streamable-http")
            put("url", url)
        },
    )

    @Test
    fun `D2 trust signal shows verified badge or community installs, never both and never registry installs`() {
        val registryServer = CatalogServer(
            id = "com.figma.mcp/mcp",
            title = "Figma",
            publisher = "Figma",
            official = true,
            description = "Design to code",
            spec = httpSpec("https://mcp.figma.com/mcp"),
        ).toDiscoverEntry(locale = "en", settings = MarketSettings())

        assertTrue(registryServer.verified)
        assertNull(registryServer.communityInstalls)

        val officialListing = CommunityItem(
            id = "plglinear1",
            handle = "kettu-labs",
            slug = "linear",
            name = "Linear",
            kind = "agent-plugin",
            official = true,
            installs = 8240,
        ).toDiscoverEntry("en", MarketSettings(), emptyList(), emptyList(), null)

        assertTrue(officialListing.verified)
        assertNull(officialListing.communityInstalls)
        assertEquals("Kettu", officialListing.publisher)

        val communityListing = CommunityItem(
            id = "sklogogen1",
            handle = "lena-k",
            slug = "logo-generator",
            name = "Logo generator",
            kind = "skill",
            official = false,
            installs = 640,
        ).toDiscoverEntry("en", MarketSettings(), emptyList(), emptyList(), null)

        assertEquals(false, communityListing.verified)
        assertEquals(640, communityListing.communityInstalls)
        assertEquals("@lena-k", communityListing.publisher)
    }

    @Test
    fun `home sections omit empty buckets and group real catalog data by use`() {
        val catalog = MarketCatalog(
            sections = listOf(
                CatalogSection(
                    id = "featured",
                    items = listOf(
                        CatalogServer(
                            id = "com.figma.mcp/mcp",
                            title = "Figma",
                            publisher = "Figma",
                            official = true,
                            spec = httpSpec("https://mcp.figma.com/mcp"),
                        ),
                    ),
                ),
                CatalogSection(
                    id = "design",
                    items = listOf(
                        CatalogServer(
                            id = "com.figma.mcp/mcp",
                            title = "Figma",
                            publisher = "Figma",
                            official = true,
                            spec = httpSpec("https://mcp.figma.com/mcp"),
                        ),
                    ),
                ),
            ),
        )
        val skills = MarketSkills(
            catalog = listOf(
                CatalogSkill(
                    id = "anthropics/skills:pdf",
                    name = "PDF",
                    publisher = "Anthropic",
                    official = true,
                    category = "documents",
                ),
            ),
        )
        val community = listOf(
            CommunityItem(
                id = "plgfeishu1",
                handle = "kettu-labs",
                slug = "feishu-bot",
                name = "Feishu Bot",
                kind = "agent-plugin",
                category = "bots",
                official = true,
            ),
            CommunityItem(
                id = "sklogogen1",
                handle = "lena-k",
                slug = "logo-generator",
                name = "Logo generator",
                kind = "skill",
                official = false,
                installs = 640,
            ),
        )

        val sections = buildDiscoverHomeSections(
            locale = "en",
            catalog = catalog,
            skillsCatalog = skills,
            communityItems = community,
            communityInstalled = null,
            settings = MarketSettings(),
            installedPlugins = emptyList(),
            workflows = emptyList(),
        )

        val ids = sections.map { it.id }
        assertTrue(DiscoverSectionId.Featured in ids)
        assertTrue(DiscoverSectionId.Design in ids)
        assertTrue(DiscoverSectionId.DocumentsAndData in ids)
        assertTrue(DiscoverSectionId.BotsAndAlerts in ids)
        assertTrue(DiscoverSectionId.FromTheCommunity in ids)
        // Development had no items in this fixture and must not be invented.
        assertEquals(false, DiscoverSectionId.Development in ids)
    }

    @Test
    fun `search result counts every kind accurately and disables empty kinds`() {
        val catalog = MarketCatalog(
            sections = listOf(
                CatalogSection(
                    id = "featured",
                    items = listOf(
                        CatalogServer(
                            id = "com.figma.mcp/mcp",
                            title = "Figma",
                            publisher = "Figma",
                            official = true,
                            spec = httpSpec("https://mcp.figma.com/mcp"),
                        ),
                    ),
                ),
            ),
        )
        val community = listOf(
            CommunityItem(
                id = "wfuiflow01",
                handle = "kettu-labs",
                slug = "ui-design",
                name = "UI design and build",
                kind = "workflow",
                description = "From a Figma link to code",
                official = true,
            ),
        )

        val result = buildDiscoverSearchResult(
            locale = "en",
            query = "figma",
            activeFilter = DiscoverKindFilter.All,
            catalog = catalog,
            searchResults = null,
            skillsCatalog = null,
            communityItems = community,
            communityInstalled = null,
            settings = MarketSettings(),
            installedPlugins = emptyList(),
            workflows = emptyList(),
        )

        assertEquals(2, result.countsByKind[DiscoverKindFilter.All])
        assertEquals(0, result.countsByKind[DiscoverKindFilter.Plugins])
        assertEquals(0, result.countsByKind[DiscoverKindFilter.Skills])
        assertEquals(1, result.countsByKind[DiscoverKindFilter.Mcp])
        assertEquals(1, result.countsByKind[DiscoverKindFilter.Workflows])
    }

    @Test
    fun `compact install formatter and Your page attention counter work as expected`() {
        assertEquals("640", formatCompactInstalls(640))
        assertEquals("1.2k", formatCompactInstalls(1204))
        assertEquals("2k", formatCompactInstalls(2000))

        val published = MarketPublished(
            account = MarketAccount(name = "Demo", email = "demo@kettu.sh"),
            mine = MarketMine(
                listings = listOf(
                    MineListing(
                        id = "a",
                        handle = "demo",
                        slug = "a",
                        name = "A",
                        kind = "skill",
                        versions = listOf(
                            MineVersion(version = "1.2.0", status = VersionStatus.REFUSED),
                            MineVersion(version = "1.1.0", status = VersionStatus.LIVE),
                        ),
                    ),
                ),
            ),
            drafts = listOf(
                PublishDraft(
                    id = "d1",
                    path = "/tmp/d1",
                    manifest = PublishManifest(slug = "b", name = "B", kind = "workflow"),
                ),
            ),
        )
        assertEquals(2, countYourPageAttention(published))
        assertEquals(0, countYourPageAttention(published.copy(account = null)))
    }
}
