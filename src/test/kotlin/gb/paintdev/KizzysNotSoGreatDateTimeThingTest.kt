package gb.paintdev

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals

class KizzysNotSoGreatDateTimeThingTest {
    @Test
    fun `formats time and date with on separator and ordinal suffix`() {
        val dateTime = LocalDateTime.of(2026, 11, 4, 13, 18, 59)

        assertEquals(
            "13:18:59 on November 4th, 2026",
            KizzysNotSoGreatDateTimeThing.format(dateTime, on = true)
        )
    }

    @Test
    fun `formats comma separator and teen ordinal suffixes`() {
        val dateTime = LocalDateTime.of(2026, 3, 12, 9, 5, 2)

        assertEquals(
            "09:05:02, March 12th, 2026",
            KizzysNotSoGreatDateTimeThing.format(dateTime, on = false)
        )
    }

    @Test
    fun `formats other ordinal suffixes`() {
        val cases = mapOf(
            1 to "1st",
            2 to "2nd",
            3 to "3rd",
            11 to "11th",
            21 to "21st",
            22 to "22nd",
            23 to "23rd",
            31 to "31st"
        )

        cases.forEach { (day, expectedSuffix) ->
            val dateTime = LocalDateTime.of(2026, 1, day, 0, 0)
            assertEquals(
                "00:00:00 on January $expectedSuffix, 2026",
                KizzysNotSoGreatDateTimeThing.format(dateTime, on = true)
            )
        }
    }
}
