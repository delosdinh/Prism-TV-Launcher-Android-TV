package com.prismtv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesTest {
    private val parent = ProfileSpec("main", "Sam", "preset:0", passcode = Profiles.hash("1234"))
    private val kid = ProfileSpec(
        "p-kid", "Mia", "preset:2", passcode = Profiles.hash("1111"),
        kids = true, allowed = setOf("tv.kids/.Main", "tv.cartoons/.Main"),
    )

    @Test
    fun kidsHomeSurvivesSaving() {
        val back = Profiles.decode(Profiles.encode(listOf(parent, kid)))
        assertEquals(listOf(parent, kid), back)
        assertTrue(back[1].kids)
        assertEquals(setOf("tv.kids/.Main", "tv.cartoons/.Main"), back[1].allowed)
    }

    @Test
    fun profilesSavedBeforeKidsHomeStillRead() {
        // Seven fields, as saved by 0.2.407 and older.
        val old = "p1\tAlex\tpreset:1\t\tapp.a/.A,app.b/.B\t60\t21:00-07:00"
        val p = Profiles.decode(old).single()
        assertFalse(p.kids)
        assertEquals(emptySet<String>(), p.allowed)
        assertEquals(setOf("app.a/.A", "app.b/.B"), p.blocked)
        assertEquals(60, p.limitMinutes)
    }

    @Test
    fun kidsHomeShowsOnlyWhatsAllowed() {
        assertFalse(kid.hides("tv.kids/.Main"))
        // Installed later, never allowed: stays out.
        assertTrue(kid.hides("app.new/.Main"))
        assertTrue(kid.canOpen("tv.cartoons"))
        assertFalse(kid.canOpen("com.android.vending"))
        assertTrue(kid.restricted)
        // Everyone else: Restrictions block, the rest is seen.
        val alex = ProfileSpec("p1", "Alex", "preset:1", blocked = setOf("app.a/.A"))
        assertTrue(alex.hides("app.a/.A"))
        assertFalse(alex.canOpen("app.a"))
        assertTrue(alex.canOpen("app.b"))
    }

    @Test
    fun onlyAGrownUpsPasscodeLetsYouOut() {
        val list = listOf(parent, kid)
        assertEquals(listOf(parent), Profiles.grownUps(list))
        assertTrue(Profiles.matchesGrownUp(list, "1234"))
        // The child's own passcode doesn't count.
        assertFalse(Profiles.matchesGrownUp(list, "1111"))
        assertFalse(Profiles.matchesGrownUp(list, "0000"))
    }
}
