package io.github.parsainnerd.musicplayer

import org.junit.Assert.assertEquals
import org.junit.Test

class LanguageTest {
    @Test
    fun followsThePhoneUnlessChosen() {
        assertEquals("fa", languageFor(AppLanguage.SYSTEM, "fa"))
        assertEquals("en", languageFor(AppLanguage.SYSTEM, "ar"))
        assertEquals("fa", languageFor(AppLanguage.PERSIAN, "en"))
        assertEquals("en", languageFor(AppLanguage.ENGLISH, "fa"))
    }
}
