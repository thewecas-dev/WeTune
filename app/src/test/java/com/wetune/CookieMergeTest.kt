package com.wetune

import com.wetune.youtube.InnerTube
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CookieMergeTest {
    private val base = "SAPISID=a; __Secure-3PSIDTS=old; SIDCC=x"

    @Test fun rotatedValuesReplaceInPlaceAndNewOnesAppend() = assertEquals(
        "SAPISID=a; __Secure-3PSIDTS=new; SIDCC=x; NID=9",
        InnerTube.mergeCookies(base, listOf("__Secure-3PSIDTS=new; Path=/; Secure; HttpOnly", "NID=9; Max-Age=3600")),
    )

    @Test fun nothingChangedIsNull() = assertNull(InnerTube.mergeCookies(base, listOf("SIDCC=x; Path=/")))

    @Test fun deletionsAreIgnored() = assertNull(
        InnerTube.mergeCookies(base, listOf("SIDCC=EXPIRED; Max-Age=0", "SAPISID=; Path=/", "__Secure-3PSIDTS=z; Max-Age=0")),
    )
}
