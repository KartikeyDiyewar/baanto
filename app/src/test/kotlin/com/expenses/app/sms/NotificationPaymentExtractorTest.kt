package com.expenses.app.sms

import com.expenses.parser.Direction
import com.expenses.parser.ParseResult
import com.expenses.parser.SmsMessage
import com.expenses.parser.SmsParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationPaymentExtractorTest {
    private val parser = SmsParser()

    @Test fun dltSmsNotificationParsesAsDebit() {
        val extracted = NotificationPaymentExtractor.extract(
            packageName = "com.google.android.apps.messaging",
            title = "JD-HDFCBK-S",
            text = "Sent Rs.450.00 From HDFC Bank A/C *1234 To SWIGGY on 18/12/26 Ref 123456789012",
        )!!
        val parsed = parser.parse(SmsMessage(extracted.first, extracted.second, 1_700_000_000_000L))
        assertTrue("expected Payment, got $parsed", parsed is ParseResult.Payment)
        val payment = (parsed as ParseResult.Payment).payment
        assertEquals(Direction.DEBIT, payment.direction)
        assertEquals(45_000L, payment.amountMinor)
    }

    @Test fun gpayNotificationExtractsCleanHeaderAndBody() {
        val extracted = NotificationPaymentExtractor.extract(
            packageName = "com.google.android.apps.nbu.paisa.user",
            title = "Paid ₹250 to Zomato",
            text = "Paid using HDFC Bank ••1234",
        )!!
        assertEquals("GPAY", extracted.first)
        val parsed = parser.parse(SmsMessage(extracted.first, extracted.second, 1_700_000_000_000L))
        assertTrue("expected Payment, got $parsed", parsed is ParseResult.Payment)
        assertEquals(25_000L, (parsed as ParseResult.Payment).payment.amountMinor)
    }

    @Test fun personalPhoneNumberSmsIsIgnored() {
        val extracted = NotificationPaymentExtractor.extract(
            packageName = "com.google.android.apps.messaging",
            title = "+91 98765 43210",
            text = "Sent Rs.500 to HDFC Bank",
        )
        assertNull(extracted)
    }

    @Test fun unrelatedAppNotificationIsIgnored() {
        val extracted = NotificationPaymentExtractor.extract(
            packageName = "com.whatsapp",
            title = "Rahul",
            text = "Paid Rs 500 to Zomato",
        )
        assertNull(extracted)
    }

    @Test fun stableIdIsNonNegativeAndDeterministic() {
        val a = NotificationPaymentExtractor.stableId("com.phonepe.app", 1000L, "PHONEPE", "Paid Rs 100")
        val b = NotificationPaymentExtractor.stableId("com.phonepe.app", 1000L, "PHONEPE", "Paid Rs 100")
        val c = NotificationPaymentExtractor.stableId("com.phonepe.app", 1001L, "PHONEPE", "Paid Rs 100")
        assertTrue(a >= 0)
        assertEquals(a, b)
        assertNotEquals(a, c)
    }
}
