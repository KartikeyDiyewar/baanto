package com.expenses.app.sms

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.expenses.app.data.settings.TrackingMode
import com.expenses.app.ingest.InboxSms
import com.expenses.app.ingest.runNewPaymentsHooks
import com.expenses.parser.Banks
import com.expenses.parser.SmsMessage
import java.nio.ByteBuffer
import java.security.MessageDigest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Extracts payment-candidate (sender, body) pairs from Android notifications without requiring READ_SMS.
 *
 * Accepts:
 * - Any notification whose title is a DLT business header (e.g. JD-HDFCBK-S, VM-SBIINB).
 * - Known Indian UPI / payment apps (GPay, PhonePe, Paytm, BHIM, CRED, Amazon Pay).
 * - Known SMS apps when the notification names a bank or wallet (personal chats and phone numbers are skipped).
 */
internal object NotificationPaymentExtractor {
    private val DLT_SENDER = Regex("^(?:[A-Za-z]{2}-)?(?=[A-Za-z0-9]*[A-Za-z])[A-Za-z0-9]{3,9}(?:-[STPGstpg])?$")
    private val DLT_PREFIXED_SENDER = Regex("^[A-Za-z]{2}-(?=[A-Za-z0-9]*[A-Za-z])[A-Za-z0-9]{3,9}(?:-[STPGstpg])?$")
    private val PHONE_NUMBER = Regex("^\\+?\\d[\\d\\s-]{4,}$")

    private val PAYMENT_APP_HEADERS: Map<String, String> = mapOf(
        "com.google.android.apps.nbu.paisa.user" to "GPAY",
        "com.phonepe.app" to "PHONEPE",
        "net.one97.paytm" to "PAYTM",
        "in.org.npci.upiapp" to "BHIM",
        "com.dreamplug.androidapp" to "CREDIN",
        "in.amazon.mShop.android.shopping" to "AMZPAY",
    )

    private val SMS_APP_PACKAGES: Set<String> = setOf(
        "com.google.android.apps.messaging",
        "com.android.mms",
        "com.miui.mms",
        "com.samsung.android.messaging",
        "com.oneplus.mms",
        "com.coloros.mms",
        "com.truecaller",
        "com.microsoft.android.smsorganizer",
    )

    private val BANK_TO_HEADER: Map<String, String> = mapOf(
        Banks.HDFC to "HDFCBK",
        Banks.ICICI to "ICICIB",
        Banks.SBI to "SBIINB",
        Banks.SBI_CARD to "SBICRD",
        Banks.AXIS to "AXISBK",
        Banks.KOTAK to "KOTAKB",
        Banks.PNB to "PNBSMS",
        Banks.BOB to "BOBSMS",
        Banks.CANARA to "CANBNK",
        Banks.UNION to "UNIONB",
        Banks.IDFC to "IDFCBK",
        Banks.YES to "YESBNK",
        Banks.INDUSIND to "INDUSB",
        Banks.FEDERAL to "FEDBNK",
        Banks.INDIAN to "INDBNK",
        Banks.BOI to "BOISMS",
        Banks.CENTRAL to "CENTBK",
        Banks.IOB to "IOBBNK",
        Banks.UCO to "UCOBNK",
        Banks.IDBI to "IDBIBK",
        Banks.RBL to "RBLBNK",
        Banks.AU to "AUBANK",
        Banks.BANDHAN to "BDNSMS",
        Banks.SIB to "SIBSMS",
        Banks.KARNATAKA to "KTKBNK",
        Banks.SC to "SCBANK",
        Banks.HSBC to "HSBCBK",
        Banks.CITI to "CITIBK",
        Banks.AMEX to "AMEXIN",
        Banks.PAYTM_BANK to "PAYTMB",
        Banks.AIRTEL_BANK to "AIRBNK",
        Banks.IPPB to "IPBMSG",
        Banks.JUPITER to "JUPITR",
        Banks.FI to "FIMONY",
        Banks.SLICE to "SLICEIT",
        Banks.ONECARD to "ONECRD",
        Banks.AMAZON_PAY to "AMZPAY",
        Banks.PAYTM to "PAYTM",
        Banks.PHONEPE to "PHONPE",
        Banks.CRED to "CREDIN",
    )

    fun extract(packageName: String, title: String, text: String): Pair<String, String>? {
        val cleanTitle = title.trim()
        val cleanText = text.trim()
        if (cleanTitle.isEmpty() && cleanText.isEmpty()) return null

        if (cleanText.isNotEmpty() && (DLT_PREFIXED_SENDER.matches(cleanTitle) || (packageName in SMS_APP_PACKAGES && DLT_SENDER.matches(cleanTitle)))) {
            return cleanTitle to cleanText
        }

        PAYMENT_APP_HEADERS[packageName]?.let { header ->
            val combined = listOf(cleanTitle, cleanText).filter { it.isNotEmpty() }.distinct().joinToString("\n")
            return if (combined.isNotEmpty()) header to combined else null
        }

        if (packageName in SMS_APP_PACKAGES && !PHONE_NUMBER.matches(cleanTitle) && cleanText.isNotEmpty()) {
            val bank = Banks.fromText(cleanTitle) ?: Banks.fromText(cleanText)
            if (bank != null) {
                val header = BANK_TO_HEADER[bank] ?: "BANKMSG"
                return header to cleanText
            }
        }

        return null
    }

    fun stableId(packageName: String, postTime: Long, sender: String, body: String): Long {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$packageName|$postTime|$sender|$body".toByteArray(Charsets.UTF_8))
        return ByteBuffer.wrap(digest, 0, 8).long and Long.MAX_VALUE
    }
}

/**
 * Listens for posted bank SMS and UPI app notifications when Notification access is granted, runs them through
 * [com.expenses.app.ingest.IngestPipeline], and posts "Payment detected" notifications for new debits.
 */
class PaymentNotificationListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        if (sbn.packageName == packageName) return
        val flags = sbn.notification.flags
        if ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) return
        if ((flags and Notification.FLAG_ONGOING_EVENT) != 0) return

        val extras = sbn.notification.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
        val shortText = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
        val bodyText = bigText?.takeIf { it.isNotBlank() } ?: shortText.orEmpty()

        val candidate = NotificationPaymentExtractor.extract(sbn.packageName, title, bodyText) ?: return
        val (sender, body) = candidate
        val postTime = sbn.postTime
        val providerId = NotificationPaymentExtractor.stableId(sbn.packageName, postTime, sender, body)

        serviceScope.launch {
            val app = applicationContext.appContainer
            val settings = app.settings.settings.first()
            if (!settings.onboardingDone || settings.trackingMode != TrackingMode.SMS) return@launch

            val result = app.ingestPipeline.ingest(
                listOf(InboxSms(providerId = providerId, message = SmsMessage(sender, body, postTime))),
            )
            if (result.firstRead.isEmpty()) return@launch

            val handled = runNewPaymentsHooks(app.newPaymentsHooks, result)
            if (result.cardBills.isNotEmpty() || result.credits.isNotEmpty()) {
                app.cardBillReminders.syncQuietly()
            }
            for (expense in result.detected) {
                if (expense.id in handled) continue
                val account = expense.accountId?.let { app.accounts.get(it) }
                PaymentNotifications.show(applicationContext, expense, account)
            }
        }
    }

    override fun onDestroy() {
        serviceScope.cancel()
        super.onDestroy()
    }
}
