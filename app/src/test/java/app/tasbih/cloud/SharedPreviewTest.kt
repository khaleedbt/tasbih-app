package app.tasbih.cloud

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedPreviewTest {
    @Test fun codeIsTypedAnyHow() {
        assertEquals("K7MQX4P", SharedPreview.normalize("k7m-qx4p"))
        assertEquals("K7MQX4P", SharedPreview.normalize(" K7M QX4P "))
        // Русская раскладка: К, М, Х, Р — похожие латинские.
        assertEquals("K7MQX4P", SharedPreview.normalize("к7мqх4р"))
        assertTrue(SharedPreview.isComplete("k7m qx4p"))
        assertFalse(SharedPreview.isComplete("k7m qx4"))
        assertEquals("K7M QX4P", SharedPreview.pretty("k7mqx4p"))
    }

    @Test fun parsesSequence() {
        val o = JSONObject("""{"kind":"sequence","title":"Утро","author":"ali","createdAt":1,
            "sequence":{"name":"Утро","items":[
              {"zikr":{"title":"С","text":"سبحان الله","transliteration":"Subhanallah","defaultTarget":33},"target":100},
              {"zikr":{"title":"А","text":"الحمد لله","transliteration":null,"defaultTarget":33},"target":null}]}}""")
        val p = SharedPreview.parse(o)
        assertEquals(SharedKind.SEQUENCE, p.kind)
        assertEquals(listOf(100, 33), p.items.map { it.target })
        assertEquals(null, p.items[1].transliteration)
    }

    @Test fun parsesZikr() {
        val o = JSONObject("""{"kind":"zikr","title":"С","author":"guest-1","createdAt":1,
            "zikr":{"title":"С","text":"سبحان الله","transliteration":"Subhanallah","defaultTarget":33}}""")
        val p = SharedPreview.parse(o)
        assertEquals(SharedKind.ZIKR, p.kind)
        assertEquals(33, p.items.single().target)
    }
}
