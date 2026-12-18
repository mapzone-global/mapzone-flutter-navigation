package vn.vietmap.navigation.core

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenInstructionTest {

    @Test
    fun turnWithStreetAndDistance() {
        assertEquals(
            "300 mét nữa, Rẽ phải vào Nguyễn Thị Minh Khai",
            SpokenInstruction.build("turn", "right", "Nguyễn Thị Minh Khai", null, 300.0),
        )
    }

    @Test
    fun missingStreetDropsTrailingInto() {
        assertEquals("Rẽ trái", SpokenInstruction.build("turn", "left", "", null, null))
    }

    @Test
    fun roundaboutWithExitReadsExitOrdinal() {
        assertEquals(
            "Tại vòng xuyến, đi theo lối ra thứ 2 vào Lê Lợi",
            SpokenInstruction.build("roundabout", "right", "Lê Lợi", 2, null),
        )
        assertEquals(
            "Tại vòng xuyến, đi theo lối ra thứ nhất vào Lê Lợi",
            SpokenInstruction.build("roundabout", "right", "Lê Lợi", 1, null),
        )
    }

    @Test
    fun roundaboutWithoutExitFallsBackToModifier() {
        assertEquals(
            "Tại vòng xuyến rẽ phải vào Lê Lợi",
            SpokenInstruction.build("roundabout", "right", "Lê Lợi", null, null),
        )
    }

    @Test
    fun arriveNeverAppendsStreet() {
        assertEquals("Bạn đã đến nơi", SpokenInstruction.build("arrive", null, "Lê Lợi", null, null))
    }

    @Test
    fun kilometreDistancePrefix() {
        assertEquals(
            "1.5 ki lô mét nữa, Đi thẳng vào Quốc lộ 1",
            SpokenInstruction.build("continue", "straight", "Quốc lộ 1", null, 1500.0),
        )
    }

    @Test
    fun unknownModifierBorrowsBannerDescription() {
        assertEquals("Rẽ vào Lê Lợi", SpokenInstruction.build("turn", null, "Lê Lợi", null, null))
    }

    @Test
    fun unknownManeuverStillReadsStreet() {
        assertEquals("100 mét nữa, Lê Lợi", SpokenInstruction.build(null, null, "Lê Lợi", null, 100.0))
    }

    @Test
    fun nothingToSayReturnsEmpty() {
        assertEquals("", SpokenInstruction.build(null, null, "", null, 100.0))
    }
}
