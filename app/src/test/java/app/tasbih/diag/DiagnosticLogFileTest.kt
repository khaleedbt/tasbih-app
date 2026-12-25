package app.tasbih.diag

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.text.SimpleDateFormat
import java.util.Locale

class DiagnosticLogFileTest {
    @get:Rule val tmp = TemporaryFolder()

    private val fmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    private fun ms(s: String) = fmt.parse(s)!!.time

    private fun log(old: String?, current: String): DiagnosticLog {
        val dir = tmp.newFolder()
        old?.let { java.io.File(dir, "diag.1.log").writeText(it) }
        java.io.File(dir, "diag.log").writeText(current)
        return DiagnosticLog().apply { persistTo(dir) }
    }

    @Test
    fun takesLinesAfterTimeFromBothFilesAndHidesCoordinates() {
        val l = log(
            "2026-12-22 10:00:00.000  APP INFO старое\n2026-12-23 06:00:00.000  APP INFO из diag.1\n",
            "2026-12-23 06:14:04.892  BLE TX P01,20261223061404890,0,1,3.0,36.22000,-36.51000\n" +
                "2026-12-23 06:14:05.000  APP INFO Счёт +1 (кольцо): пункт 1/11 «Х» 0 из 100 → пункт 1/11 «Х» 1 из 100\n",
        )
        val c = l.fileLinesSince(ms("2026-12-23 00:00:00.000"))!!
        assertEquals(3, c.lines)
        assertFalse(c.text.contains("старое"))
        assertTrue(c.text.startsWith("2026-12-23 06:00:00.000  APP INFO из diag.1\n"))
        assertTrue(c.text.contains("P01,20261223061404890,0,1,3.0,•,•\n"))
        assertFalse(c.text.contains("36.22"))
        assertEquals(ms("2026-12-23 06:00:00.000"), c.fromMs)
        assertEquals(ms("2026-12-23 06:14:05.000"), c.toMs)
    }

    @Test
    fun nothingNew() {
        val l = log(null, "2026-12-23 06:00:00.000  APP INFO x\n")
        assertNull(l.fileLinesSince(ms("2026-12-23 06:00:00.000")))
    }

    @Test
    fun keepsTheNewestWhenTooLong() {
        val text = (0 until 100).joinToString("") { "2026-12-23 06:00:%02d.000  APP INFO строка $it\n".format(it % 60).replace("06:00:", if (it < 60) "06:00:" else "06:01:") }
        val c = log(null, text).fileLinesSince(0, maxChars = 500)!!
        assertTrue(c.text.length <= 500)
        assertTrue(c.text.endsWith("строка 99\n"))
    }

    @Test
    fun rotationMovesFileAndCallsBack() {
        val dir = tmp.newFolder()
        val l = DiagnosticLog(rotateBytes = 200).apply { persistTo(dir) }
        val rotated = java.util.concurrent.CountDownLatch(1)
        var moved = false
        // Проверка в момент вызова (поток записи): позже тест мог бы застать следующую смену файла.
        l.onRotate = { moved = java.io.File(dir, "diag.1.log").exists(); rotated.countDown() }
        repeat(10) { l.info(LogSource.APP, "строка $it — достаточно длинная, чтобы файл быстро вырос") }
        assertTrue(rotated.await(5, java.util.concurrent.TimeUnit.SECONDS))
        assertTrue(moved)
    }
}
