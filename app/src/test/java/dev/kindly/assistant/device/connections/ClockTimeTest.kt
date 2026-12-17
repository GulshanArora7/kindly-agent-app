package dev.kindly.assistant.device.connections

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalTime

/** However the model writes a time, the alarm should land on the right minute. */
class ClockTimeTest {
    @Test
    fun `times are read in the forms a model is likely to write`() {
        assertEquals(LocalTime.of(7, 30), ClockConnection.clockTime("07:30"))
        assertEquals(LocalTime.of(7, 30), ClockConnection.clockTime("7:30"))
        assertEquals(LocalTime.of(7, 30), ClockConnection.clockTime("0730"))
        assertEquals(LocalTime.of(7, 30), ClockConnection.clockTime("7:30 am"))
        assertEquals(LocalTime.of(19, 30), ClockConnection.clockTime("7:30 PM"))
        assertEquals(LocalTime.of(19, 0), ClockConnection.clockTime("7 pm"))
        assertEquals(LocalTime.of(0, 15), ClockConnection.clockTime("12:15 am"))
        assertEquals(LocalTime.of(12, 0), ClockConnection.clockTime("12 pm"))
        assertEquals(LocalTime.of(15, 0), ClockConnection.clockTime("15:00:00"))
    }

    @Test
    fun `nonsense is refused, not guessed at`() {
        assertEquals(null, ClockConnection.clockTime("tomorrow"))
        assertEquals(null, ClockConnection.clockTime("25:00"))
        assertEquals(null, ClockConnection.clockTime("7:75"))
        assertEquals(null, ClockConnection.clockTime(""))
    }
}
