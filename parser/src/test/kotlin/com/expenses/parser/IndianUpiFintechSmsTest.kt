package com.expenses.parser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Modern Indian UPI, RuPay Credit Card, and fintech DLT SMS formats. */
class IndianUpiFintechSmsTest {
    private val parser = SmsParser()

    @Test fun superMoneyUpiDebitParsesBankAndMerchant() {
        val sms = SmsMessage(
            sender = "JK-SUPRMY-S",
            body = "Paid Rs. 240.00 to Zomato via UPI (Ref 412398765432).",
            receivedAtMillis = 1_765_000_000_000L,
        )
        val result = parser.parse(sms)
        check(result is ParseResult.Payment) { "Expected payment, got $result" }
        assertEquals(Banks.SUPER_MONEY, result.payment.bank)
        assertEquals(24_000L, result.payment.amountMinor)
        assertEquals(Channel.UPI, result.payment.channel)
    }

    @Test fun rupayCreditCardOnUpiParsesCleanly() {
        val sms = SmsMessage(
            sender = "JD-HDFCRU-S",
            body = "Spent Rs 680.00 on HDFC Bank RuPay Credit Card xx4419 at Blinkit on 18-12-26 via UPI Ref 511223344556.",
            receivedAtMillis = 1_765_000_100_000L,
        )
        val result = parser.parse(sms)
        check(result is ParseResult.Payment) { "Expected payment, got $result" }
        assertEquals(Banks.HDFC, result.payment.bank)
        assertEquals("4419", result.payment.instrumentLast4)
        assertEquals(68_000L, result.payment.amountMinor)
    }

    @Test fun mandateSetupIsSkippedNotCountedAsExpense() {
        val sms = SmsMessage(
            sender = "VM-HDFCBK-S",
            body = "UPI Autopay Mandate created for Spotify India for Rs 119.00. UMN abc123@hdfcbank.",
            receivedAtMillis = 1_765_000_200_000L,
        )
        val result = parser.parse(sms)
        assertTrue(result is ParseResult.Skipped)
    }

    @Test fun bobCardThankYouForUsingParsesCleanly() {
        val sms = SmsMessage(
            sender = "JM-BOBCARD-S",
            body = "Thank you for using your BOBCARD ending 4321 for INR 300.00 at SWIGGY on 19-12-2026. Avl Lmt INR 49,700.00.",
            receivedAtMillis = 1_766_100_000_000L,
        )
        val result = parser.parse(sms)
        check(result is ParseResult.Payment) { "Expected payment, got $result" }
        assertEquals(Banks.BOB, result.payment.bank)
        assertEquals(30_000L, result.payment.amountMinor)
        assertEquals("4321", result.payment.instrumentLast4)
        assertEquals(InstrumentType.CREDIT_CARD, result.payment.instrumentType)
    }

    @Test fun bobCardTrxnOfInrParsesCleanly() {
        val sms = SmsMessage(
            sender = "VM-BOBFIN-S",
            body = "Trxn of INR 300.00 done on your BOB Card XX9876 at ZOMATO on 19/12/26. Avl Lmt: INR 24,500.",
            receivedAtMillis = 1_766_100_100_000L,
        )
        val result = parser.parse(sms)
        check(result is ParseResult.Payment) { "Expected payment, got $result" }
        assertEquals(Banks.BOB, result.payment.bank)
        assertEquals(30_000L, result.payment.amountMinor)
        assertEquals("9876", result.payment.instrumentLast4)
        assertEquals(InstrumentType.CREDIT_CARD, result.payment.instrumentType)
    }
}
