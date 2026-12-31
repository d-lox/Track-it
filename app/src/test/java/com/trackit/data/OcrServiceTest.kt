package com.trackit.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OcrServiceTest {

    @Test
    fun `parses 12-row UPI history with mixed debit credit and failed row skipped`() {
        val lines = listOf(
            L("Today", 20, 20, 120, 60),
            L("Paid to Rahul Sharma", 20, 90, 260, 130),
            L("₹250.00", 520, 90, 640, 130),
            L("3:15 PM • UPI", 20, 135, 180, 165),

            L("Received from Ankit", 20, 190, 260, 230),
            L("+ Rs 1,200.00", 500, 190, 660, 230),
            L("2:40 PM", 20, 235, 120, 265),

            L("Sent to Swiggy", 20, 290, 220, 330),
            L("INR 389.50 debited", 500, 290, 700, 330),
            L("1:10 PM", 20, 335, 120, 365),

            L("Payment to Metro", 20, 390, 230, 430),
            L("₹60", 560, 390, 630, 430),
            L("12:05 PM", 20, 435, 130, 465),

            L("Paid to Amazon Pay", 20, 490, 260, 530),
            L("Rs. 2,499.00", 500, 490, 660, 530),
            L("11:01 AM", 20, 535, 130, 565),

            L("Failed", 20, 590, 100, 630),
            L("Paid to Uber", 20, 635, 200, 675),
            L("₹180.00", 560, 635, 650, 675),
            L("10:22 AM", 20, 680, 130, 710),

            L("Received from Employer", 20, 730, 300, 770),
            L("₹12,500.00 credited", 470, 730, 700, 770),
            L("Yesterday, 9:00 AM", 20, 775, 240, 805),

            L("Paid to Zomato", 20, 830, 220, 870),
            L("₹540.00", 560, 830, 660, 870),
            L("Yesterday 8:10 PM", 20, 875, 220, 905),

            L("Refund from IRCTC", 20, 930, 260, 970),
            L("INR 755.00 CR", 520, 930, 700, 970),
            L("Yesterday 7:00 PM", 20, 975, 220, 1005),

            L("Paid to Milk Shop", 20, 1030, 260, 1070),
            L("₹66.00", 560, 1030, 640, 1070),
            L("12 Dec, 7:30 AM", 20, 1075, 200, 1105),

            L("Sent to Ramesh", 20, 1130, 220, 1170),
            L("-₹1,000.00", 540, 1130, 660, 1170),
            L("12 Dec 6:00 PM", 20, 1175, 210, 1205),

            L("Received from Mom", 20, 1230, 250, 1270),
            L("₹2,000", 560, 1230, 650, 1270),
            L("11/12/2025 8:45 AM", 20, 1275, 240, 1305)
        )

        val result = OcrService.parseLines(lines)

        assertEquals(12, result.rows.size)
        assertTrue(result.skippedFailed >= 1)

        assertEquals(250.00, result.rows[0].amount, 0.001)
        assertEquals(Direction.DEBIT, result.rows[0].direction)

        assertEquals(1200.00, result.rows[1].amount, 0.001)
        assertEquals(Direction.CREDIT, result.rows[1].direction)

        assertEquals(389.50, result.rows[2].amount, 0.001)
        assertEquals(Direction.DEBIT, result.rows[2].direction)

        assertEquals(12500.00, result.rows[6].amount, 0.001)
        assertEquals(Direction.CREDIT, result.rows[6].direction)

        assertEquals(755.00, result.rows[8].amount, 0.001)
        assertEquals(Direction.CREDIT, result.rows[8].direction)

        assertEquals(1000.00, result.rows[10].amount, 0.001)
        assertEquals(Direction.DEBIT, result.rows[10].direction)

        assertTrue(result.rows.none { it.amount == 180.00 }) // failed row
        assertTrue(result.rows.any { it.merchant.contains("Rahul", true) })
        assertTrue(result.rows.any { it.merchant.contains("Milk", true) || it.merchant.contains("Shop", true) })
    }

    @Test
    fun `parses single receipt style screenshot`() {
        val lines = listOf(
            L("Paid to Cafe Coffee Day", 30, 100, 360, 150),
            L("INR 245.00", 420, 100, 560, 150),
            L("12 Dec 2025, 4:20 PM", 30, 160, 280, 200),
            L("UPI transaction successful", 30, 210, 300, 250)
        )
        val result = OcrService.parseLines(lines)
        assertEquals(1, result.rows.size)
        assertEquals(245.00, result.rows.single().amount, 0.001)
        assertEquals(Direction.DEBIT, result.rows.single().direction)
        assertTrue(result.rows.single().merchant.contains("Cafe", true))
    }

    @Test
    fun `returns no rows but keeps debug info when text has no transaction match`() {
        val lines = listOf(
            L("Google Pay", 20, 20, 160, 60),
            L("Check your balance", 20, 80, 260, 120),
            L("Invite friends and earn rewards", 20, 140, 360, 180)
        )
        val result = OcrService.parseLines(lines)
        assertTrue(result.rows.isEmpty())
        assertEquals(3, result.totalLines)
        assertTrue(result.sampleLines.isNotEmpty())
        assertTrue(result.rawText.contains("Google Pay"))
    }

    @Test
    fun `dedupes overlapping screenshot rows by deterministic fingerprint`() {
        val rowA = OcrRow(merchant = "Rahul Sharma", amount = 250.0, direction = Direction.DEBIT, occurredAt = 1_735_689_300_000L) // fixed
        val rowB = OcrRow(merchant = "Rahul  Sharma ", amount = 250.00, direction = Direction.DEBIT, occurredAt = 1_735_689_330_000L) // same minute bucket
        val fpA = Fingerprint.computeOcr(rowA.amount, rowA.direction, rowA.occurredAt, rowA.merchant)
        val fpB = Fingerprint.computeOcr(rowB.amount, rowB.direction, rowB.occurredAt, rowB.merchant)
        assertEquals(fpA, fpB)

        val different = Fingerprint.computeOcr(251.0, rowA.direction, rowA.occurredAt, rowA.merchant)
        assertTrue(fpA != different)
    }

    private fun L(text: String, l: Int, t: Int, r: Int, b: Int) = OcrLineInput(text, l, t, r, b)
}
