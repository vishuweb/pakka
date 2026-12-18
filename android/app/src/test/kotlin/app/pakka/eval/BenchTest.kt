package app.pakka.eval

import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A18 Step 2: TV reach by the room's sound, false beeps in a quiet room, and the session's beep and placement counts. */
class BenchTest {
    @Test
    fun theTvRespondedWhenTheRoomsSoundChangedBy6Db() = runTest {
        var tvOn = false
        var sends = 0
        val levels = mutableListOf<Long>()
        val reach = TvReach(
            send = { sends++; if (sends != 3) tvOn = !tvOn; sends != 5 },   // the 3rd send doesn't reach the TV; the 5th fails to go out
            level = { ms -> levels += ms; if (tvOn) -30.0 else -55.0 },
        )
        val tries = reach.run(n = 6)
        assertEquals(6, tries.size)
        assertEquals(listOf(true, true, false, true, false, true), tries.map { it.responded })
        assertEquals(false, tries[4].sent)
        assertEquals(12, levels.size, "one level before and one after each send")
        val s = TvReach.summary(tries, "1 m")
        assertTrue("1 m: 4/6 responded" in s, s)
    }

    @Test
    fun falseBeepsArePerMinuteOfQuietRoom() = runTest {
        val counts = ArrayDeque(listOf(0, 1, 0, 2, 0, 0))
        val r = QuietRoom(listen = { _ -> counts.removeFirst() }, windowMs = 20_000).run(minutes = 2)
        assertEquals(6, r.windows)
        assertEquals(3, r.beeps)
        assertEquals(1.5, r.perMinute, 1e-9)
    }

    @Test
    fun theSessionsTracesGiveBeepsFoundAndPlacementChecks() {
        val lines = listOf(
            """{"tap_ts":1,"path":"grammar","verify":"VERIFIED","tx_start_ms":[10],"beep_delay_ms":[300],"retries":0,"simulated":false}""",
            """{"tap_ts":2,"path":"model","verify":"VERIFIED","tx_start_ms":[10],"beep_delay_ms":[],"retries":0,"simulated":false}""",
            """{"tap_ts":3,"path":"grammar","verify":"ACKNOWLEDGED","tx_start_ms":[10,20],"beep_delay_ms":[400],"retries":1,"simulated":false}""",
            """{"tap_ts":4,"path":"grammar","verify":"VERIFIED","tx_start_ms":[10],"beep_delay_ms":[300],"retries":0,"simulated":true}""",
            """{"tap_ts":5,"path":"placement","pairing":"placement 4/5 copies=1","simulated":false}""",
            """{"tap_ts":6,"path":"none","simulated":false}""",
            "not json",
        )
        val s = SessionCounts.of(lines)
        assertEquals(4, s.windows, "1 + 1 + 2 verify windows, the simulated line left out")
        assertEquals(2, s.beepsFound)
        assertEquals(2, s.displayVerified)
        assertEquals(1, s.verifiedWithoutBeep, "the display saw the change but no beep was heard")
        assertEquals(listOf("placement 4/5 copies=1"), s.placements)
        assertTrue("beeps found 2 in 4 verify windows" in s.summary(), s.summary())
    }
}
