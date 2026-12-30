package app.ninerocli

import org.junit.Assert.assertEquals
import org.junit.Test

class ExitDescriptionTest {
    @Test
    fun sigsysNamed() {
        assertEquals(
            "berhenti karena sinyal SIGSYS (31), kode keluar 159",
            describeExitCode(159)
        )
    }

    @Test
    fun normalExitUnchanged() {
        assertEquals("selesai, kode keluar 0", describeExitCode(0))
        assertEquals("selesai, kode keluar 127", describeExitCode(127))
    }
}
