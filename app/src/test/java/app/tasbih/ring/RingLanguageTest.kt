package app.tasbih.ring

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RingLanguageTest {
    @Test
    fun suggestsAppLanguageWhenDifferent() {
        assertEquals(1, RingLanguage.suggestion("en", ringLanguage = 11, ringAddress = "A", asked = null))
        assertEquals(0, RingLanguage.suggestion("ar", ringLanguage = 11, ringAddress = "A", asked = null))
    }

    @Test
    fun sameLanguageOrUnknown() {
        assertNull(RingLanguage.suggestion("ru", ringLanguage = 11, ringAddress = "A", asked = null))
        assertNull(RingLanguage.suggestion("ja", ringLanguage = 11, ringAddress = "A", asked = null))
        assertNull(RingLanguage.suggestion("en", ringLanguage = null, ringAddress = "A", asked = null))
    }

    @Test
    fun askedOncePerRingAndLanguage() {
        assertNull(RingLanguage.suggestion("en", 11, "A", asked = "A|1"))
        assertEquals(1, RingLanguage.suggestion("en", 11, "B", asked = "A|1"))
        assertEquals(0, RingLanguage.suggestion("ar", 11, "A", asked = "A|1"))
    }
}
