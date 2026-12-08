package com.prismtv.launcher.data.media

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import androidx.test.core.app.ApplicationProvider
import com.prismtv.launcher.data.AuthArt
import com.prismtv.launcher.data.NoArt
import com.prismtv.launcher.data.UriArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** Plex, Jellyfin and Emby rows: reading the servers' answers, keeping sign-ins sealed, opening cards. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MediaServersTest {
    private val ctx: Context = ApplicationProvider.getApplicationContext()

    @Test
    fun jellyfinContinueWatchingReadsEpisodesAndMovies() {
        val cards = MediaBrowserApi.parseItems(MediaFixtures.JellyfinResume, "http://nas:8096", "srv")
        assertEquals(2, cards.size)
        val ep = cards[0]
        assertEquals("Prism Test Show", ep.title)
        assertEquals("S1, E2 · Prism Test Show S01E02", ep.subtitle)
        assertEquals(60_000L, ep.positionMs)
        assertEquals(0.25f, ep.progress, 0.01f)
        assertEquals("episode", ep.type)
        // The episode's own still, at a size for cards, with no token in it.
        assertTrue(ep.art!!.startsWith("http://nas:8096/Items/0d97aecee56b8bab41c413dbf94ac0fb/Images/Primary?maxWidth=1280"))
        val movie = cards[1]
        assertEquals("Big Test Movie (2024)", movie.title)
        assertEquals("2024", movie.subtitle)
        assertEquals(0.4f, movie.progress, 0.01f)
    }

    @Test
    fun embyCardsWithoutPicturesHaveNoArt() {
        val cards = MediaBrowserApi.parseItems(MediaFixtures.EmbyResume, "http://nas:8096", "srv")
        assertEquals(listOf("Prism Test Show", "Big Test Movie"), cards.map { it.title })
        assertTrue(cards.all { it.art == null })
        assertEquals("0ced2ee156f04926a9d119199ba001ba", cards[0].serverId)
    }

    @Test
    fun typedAddressesGetSchemeAndPort() {
        assertEquals(listOf("http://192.168.1.20:8096", "http://192.168.1.20:8096/emby"), MediaBrowserApi.candidates("192.168.1.20"))
        assertEquals(listOf("http://nas.local:8920", "http://nas.local:8920/emby"), MediaBrowserApi.candidates(" nas.local:8920/ "))
        assertEquals(listOf("https://media.example.com/jellyfin", "https://media.example.com/jellyfin/emby"), MediaBrowserApi.candidates("https://media.example.com/jellyfin"))
        assertEquals(listOf("http://10.0.0.2:8096/emby"), MediaBrowserApi.candidates("10.0.0.2:8096/emby"))
    }

    @Test
    fun jellyfinAuthorisationHeaderCarriesTheToken() {
        val h = MediaBrowserApi(MediaKind.Jellyfin, "SHIELD, \"Pro\"", "id-1", "0.2.500").headers("tok")
        assertEquals("MediaBrowser Client=\"Prism TV\", Device=\"SHIELD Pro\", DeviceId=\"id-1\", Version=\"0.2.500\", Token=\"tok\"", h["Authorization"])
        val e = MediaBrowserApi(MediaKind.Emby, "SHIELD", "id-1", "0.2.500").headers("tok")
        assertEquals("tok", e["X-Emby-Token"])
        assertTrue(e["X-Emby-Authorization"]!!.startsWith("Emby Client=\"Prism TV\""))
    }

    @Test
    fun discoveryAnswersAreRead() {
        val f = MediaDiscovery.parse(MediaKind.Jellyfin, """{"Address":"http://192.168.1.20:8096/","Id":"abc","Name":"Living Room","EndpointAddress":null}""")
        assertEquals(MediaDiscovery.Found(MediaKind.Jellyfin, "Living Room", "http://192.168.1.20:8096", "abc"), f)
        assertNull(MediaDiscovery.parse(MediaKind.Emby, "not json"))
        assertEquals("who is EmbyServer?", MediaDiscovery.question(MediaKind.Emby))
    }

    @Test
    fun plexServersAreListedLocalFirstWithPlainHttpOnTheNetwork() {
        val servers = PlexApi.parseServers(MediaFixtures.PlexResources)
        assertEquals(1, servers.size) // the player isn't a server
        val s = servers[0]
        assertEquals("Phoenix", s.name)
        assertEquals("server-token", s.token)
        assertEquals(
            listOf(
                "https://192-168-1-50.abc.plex.direct:32400",
                "http://192.168.1.50:32400",
                "https://203-0-113-7.abc.plex.direct:32400",
                "https://138-68-0-1.abc.plex.direct:8443",
            ),
            s.uris,
        )
    }

    @Test
    fun plexContinueWatchingKeepsTheTokenOutOfPictureAddresses() {
        val s = PlexApi.parseServers(MediaFixtures.PlexResources)[0]
        val cards = PlexApi.parseItems(MediaFixtures.PlexContinue, "http://192.168.1.50:32400", s)
        assertEquals(2, cards.size)
        val ep = cards[0]
        assertEquals("Prism Test Show", ep.title)
        assertEquals("S2, E3 · The Long Night", ep.subtitle)
        assertEquals(0.5f, ep.progress, 0.001f)
        assertEquals(1_764_000_000_000L, ep.lastPlayed)
        assertEquals(s.machineId, ep.serverId)
        assertFalse(ep.art!!.contains("server-token"))
        assertTrue(ep.art!!.contains("url=%2Flibrary%2Fmetadata%2F5173%2Fthumb"))
        assertEquals(mapOf("X-Plex-Token" to "server-token"), ep.artHeaders)
        // Not started: no progress bar.
        assertEquals(-1f, cards[1].progress)
        assertEquals("2024", cards[1].subtitle)
    }

    @Test
    fun plexWatchlistHasSlugsAndPlainPictures() {
        val w = PlexApi.parseWatchlist(MediaFixtures.PlexWatchlist).single()
        assertEquals("Arrival", w.title)
        assertEquals("arrival", w.slug)
        assertEquals("https://metadata-static.plex.tv/art.jpg", w.art)
        assertTrue(w.artHeaders.isEmpty())
    }

    /** Stands in for the Keystore (Robolectric has none): flips every byte, so the saved text is unreadable. */
    private object FlipSealer : Sealer {
        override fun seal(plain: ByteArray) = ByteArray(plain.size) { (plain[it].toInt() xor 0x5A).toByte() }
        override fun open(sealed: ByteArray) = seal(sealed)
    }

    private object BrokenSealer : Sealer {
        override fun seal(plain: ByteArray): ByteArray? = null
        override fun open(sealed: ByteArray): ByteArray? = null
    }

    private val jellyfin = MediaAccount(
        MediaAccount.safeId("jellyfin", "srv", "user"), MediaKind.Jellyfin, "Living Room", "dana", "secret-token-123",
        url = "http://nas:8096", userId = "user", serverId = "srv",
    )

    @Test
    fun signInsAreSavedSealedAndReadBack() {
        val store = MediaAccounts(ctx, FlipSealer)
        assertTrue(store.save(listOf(jellyfin)))
        val raw = ctx.getSharedPreferences(MediaAccounts.File, Context.MODE_PRIVATE).all.values.joinToString()
        assertFalse(raw.contains("secret-token-123"))
        assertFalse(raw.contains("dana"))
        assertEquals(listOf(jellyfin), MediaAccounts(ctx, FlipSealer).load())
        // The client id stays the same from one run to the next.
        assertEquals(store.clientId, MediaAccounts(ctx, FlipSealer).clientId)
    }

    @Test
    fun withoutTheKeystoreNothingIsWrittenInTheClear() {
        val store = MediaAccounts(ctx, BrokenSealer)
        assertFalse(store.save(listOf(jellyfin)))
        assertFalse(store.savedSecurely)
        assertNull(ctx.getSharedPreferences(MediaAccounts.File, Context.MODE_PRIVATE).getString("accounts", null))
    }

    @Test
    fun accountIdsAreSafeInWidgetKeys() {
        assertEquals("jellyfin-abc-def", MediaAccount.safeId("jellyfin", "a\tb:c", "d\ne/f"))
        val key = MediaRows.key(jellyfin, MediaServers.Continue)
        assertEquals("ms:jellyfin-srv-user:continue", key)
        assertFalse(key.contains('\t') || key.contains('\n'))
    }

    @Test
    fun cardsWithoutTheAppStillShowAndSayWhichServerTheyAreFrom() {
        val cards = MediaBrowserApi.parseItems(MediaFixtures.JellyfinResume, "http://nas:8096", "srv")
        val rows = MediaRows.build(ctx, listOf(jellyfin), mapOf(jellyfin.id to mapOf(MediaServers.Continue to cards, MediaServers.NextUp to emptyList())))
        assertEquals(listOf("ms:${jellyfin.id}:continue", "ms:${jellyfin.id}:nextup"), rows.map { it.key })
        val row = rows[0]
        assertEquals("Continue Watching", row.title)
        assertEquals("Jellyfin", row.appLabel)
        assertEquals(MediaRows.placeholder(MediaKind.Jellyfin), row.pkg)
        val item = row.items[0]
        assertNull(item.intentUri)
        assertEquals(MediaKind.Jellyfin, MediaRows.kindOf(item))
        assertTrue(item.art is UriArt)
        assertEquals(0.25f, item.progress, 0.01f)
    }

    @Test
    fun plexPicturesCarryTheTokenAsAHeader() {
        val s = PlexApi.parseServers(MediaFixtures.PlexResources)[0]
        val plex = MediaAccount("plex-u", MediaKind.Plex, "Plex", "dana", "acct-token", servers = listOf(s))
        val card = PlexApi.parseItems(MediaFixtures.PlexContinue, "http://192.168.1.50:32400", s)[0]
        val item = MediaRows.card(ctx, plex, card, MediaServers.Continue, null)
        val art = item.art as AuthArt
        assertFalse(art.key.contains("server-token"))
        assertEquals("server-token", art.headers["X-Plex-Token"])
        val noPicture = MediaRows.card(ctx, plex, card.copy(art = null), MediaServers.Continue, null)
        assertEquals(NoArt, noPicture.art)
    }

    @Test
    fun jellyfinCardsOpenTheirPageInJellyfinsTvApp() {
        val pkg = "org.jellyfin.androidtv"
        val spm = shadowOf(ctx.packageManager)
        spm.installPackage(PackageInfo().apply { packageName = pkg })
        spm.addActivityIfNotPresent(ComponentName(pkg, "org.jellyfin.androidtv.ui.startup.StartupActivity"))
        assertEquals(pkg, MediaRows.clientPackage(ctx, MediaKind.Jellyfin))
        val card = MediaBrowserApi.parseItems(MediaFixtures.JellyfinResume, "http://nas:8096", "srv")[0]
        val item = MediaRows.card(ctx, jellyfin, card, MediaServers.Continue, pkg)
        val back = Intent.parseUri(assertNotNullUri(item.intentUri), Intent.URI_INTENT_SCHEME)
        assertEquals(ComponentName(pkg, "org.jellyfin.androidtv.ui.startup.StartupActivity"), back.component)
        assertEquals("0d97aecee56b8bab41c413dbf94ac0fb", back.getStringExtra("ItemId"))
    }

    @Test
    fun plexLinksResumeWhereYouStopped() {
        val s = PlexApi.parseServers(MediaFixtures.PlexResources)[0]
        val plex = MediaAccount("plex-u", MediaKind.Plex, "Plex", "dana", "acct-token", servers = listOf(s))
        val card = PlexApi.parseItems(MediaFixtures.PlexContinue, "http://192.168.1.50:32400", s)[0]
        val pkg = "com.plexapp.android"
        val spm = shadowOf(ctx.packageManager)
        spm.installPackage(PackageInfo().apply { packageName = pkg })
        val main = ComponentName(pkg, "tv.plex.app.MainActivity")
        spm.addActivityIfNotPresent(main)
        spm.addIntentFilterForActivity(main, android.content.IntentFilter(Intent.ACTION_VIEW).apply {
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("plex")
        })
        val i = MediaRows.open(ctx, plex, card, pkg)!!
        assertEquals(Intent.ACTION_VIEW, i.action)
        assertEquals(pkg, i.`package`)
        assertEquals("plex://server://${s.machineId}/com.plexapp.plugins.library/library/metadata/5173?viewOffset=1500000&autoPlay=1", i.dataString)
        // Through the card's link and back again, as Home opens it.
        val back = Intent.parseUri(i.toUri(Intent.URI_INTENT_SCHEME), Intent.URI_INTENT_SCHEME)
        assertEquals(i.dataString, back.dataString)
        assertEquals(pkg, back.`package`)
    }

    private fun assertNotNullUri(s: String?): String {
        assertNotNull(s)
        return s!!
    }
}
