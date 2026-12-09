package com.prismtv.launcher.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Prism TV's cards bring their own title logos; other apps' logo_uri is their brand, never used as a title logo. */
class TitleLogosTest {
    @Test
    fun onlyPrismTvsOwnLogosAreTaken() {
        val logo = "https://image.tmdb.org/t/p/w500/logo.png"
        assertEquals(UriArt(logo), TitleLogos.own("com.prismtv.tv", logo))
        assertEquals(UriArt(logo), TitleLogos.own("com.prismtv.tv.play", logo))
        assertNull(TitleLogos.own("com.prismtv.tvx", logo))
        assertNull(TitleLogos.own("com.example.streaming", logo))
        assertNull(TitleLogos.own("com.prismtv.tv", ""))
        assertNull(TitleLogos.own(null, logo))
    }
}
