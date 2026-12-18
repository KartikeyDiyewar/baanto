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
}
