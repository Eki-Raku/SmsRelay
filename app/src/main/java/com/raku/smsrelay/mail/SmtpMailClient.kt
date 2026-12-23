package com.raku.smsrelay.mail

import android.util.Log
import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.SmtpRuntimeConfig
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.Transport
import jakarta.mail.internet.InternetAddress
import jakarta.mail.internet.MimeMessage
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException
import org.eclipse.angus.mail.smtp.SMTPSendFailedException
import org.eclipse.angus.mail.smtp.SMTPSenderFailedException
import org.eclipse.angus.mail.smtp.SMTPTransport
import java.io.IOException
import java.util.Date
import java.util.Properties
import java.util.UUID

sealed interface MailSendResult {
    data object Success : MailSendResult
    data object Invalidated : MailSendResult
    data class Unknown(val reason: String) : MailSendResult
    data class Retryable(val reason: String) : MailSendResult
    data class PermanentFailure(val reason: String) : MailSendResult
}

class SmtpMailClient internal constructor(
    private val transportFactory: (Session) -> Transport,
) {
    constructor() : this(::SmtpSubmissionTransport)
    fun send(config: SmtpRuntimeConfig, message: ForwardMessageEntity, maySubmit: () -> Boolean): MailSendResult {
        val envelope = MailEnvelopeFactory.from(message)
        val session = Session.getInstance(createProperties())
        var transport: Transport? = null

        var sending = false
        return try {
            val mimeMessage = createMimeMessage(
                session = session,
                senderEmail = config.senderEmail,
                recipientEmail = config.recipientEmail,
                envelope = envelope,
            )
            if (!maySubmit()) return MailSendResult.Invalidated
            transport = transportFactory(session)
            transport.connect(SmtpConfig.HOST, SmtpConfig.PORT, config.senderEmail, config.authorizationCode)
            if (!maySubmit()) return MailSendResult.Invalidated
            sending = true
            transport.sendMessage(mimeMessage, mimeMessage.allRecipients)
            MailSendResult.Success
        } catch (error: Exception) {
            val mayHaveBeenAccepted = (transport as? SmtpSubmissionTransport)?.dataCompletionStarted ?: sending
            // Angus retains the numeric AUTH reply on the transport instead of the exception.
            val connectReplyCode = if (sending) null else (transport as? SMTPTransport)?.lastReturnCode
            classifyFailure(error, mayHaveBeenAccepted, connectReplyCode)
        } finally {
            runCatching { transport?.close() }
        }
    }

    internal fun createProperties(): Properties = Properties().apply {
        setProperty("mail.transport.protocol", "smtp")
        setProperty("mail.smtp.host", SmtpConfig.HOST)
        setProperty("mail.smtp.port", SmtpConfig.PORT.toString())
        setProperty("mail.smtp.auth", "true")
        setProperty("mail.smtp.starttls.enable", "true")
        setProperty("mail.smtp.starttls.required", "true")
        setProperty("mail.smtp.ssl.checkserveridentity", "true")
        setProperty("mail.smtp.connectiontimeout", SmtpConfig.CONNECTION_TIMEOUT_MS.toString())
        setProperty("mail.smtp.timeout", SmtpConfig.READ_TIMEOUT_MS.toString())
        setProperty("mail.smtp.writetimeout", SmtpConfig.WRITE_TIMEOUT_MS.toString())
        setProperty("mail.smtp.chunksize", "0")
        setProperty("mail.debug", "false")
    }

    internal fun createMimeMessage(
        session: Session,
        senderEmail: String,
        recipientEmail: String,
        envelope: MailEnvelope,
    ): MimeMessage = MimeMessage(session).apply {
        setFrom(InternetAddress(senderEmail))
        setRecipient(Message.RecipientType.TO, InternetAddress(recipientEmail))
        setSubject(envelope.subject, Charsets.UTF_8.name())
        sentDate = Date(envelope.receivedAtEpochMs)
        setText(envelope.body, Charsets.UTF_8.name())
        saveChanges()
        setHeader("Message-ID", "<${envelope.messageId}>")
    }

    internal fun classifyFailure(
        error: Throwable,
        mayHaveBeenAccepted: Boolean = false,
        connectReplyCode: Int? = null,
    ): MailSendResult {
        val chain = throwableChain(error)
        val authentication = chain.any { it is AuthenticationFailedException }
        val responseCode = chain.firstNotNullOfOrNull { throwable ->
            when (throwable) {
                is SMTPAddressFailedException -> throwable.returnCode
                is SMTPSenderFailedException -> throwable.returnCode
                is SMTPSendFailedException -> throwable.returnCode
                else -> null
            }?.takeIf { it in 400..599 }
        } ?: connectReplyCode?.takeIf { authentication && it in 400..599 }
        val possiblyAccepted = chain.filterIsInstance<jakarta.mail.SendFailedException>()
            .any { !it.validSentAddresses.isNullOrEmpty() }
        val category = when {
            mayHaveBeenAccepted && (possiblyAccepted || responseCode == null) -> "SMTP_UNKNOWN"
            responseCode in 400..499 -> "SMTP_TEMPORARY"
            authentication -> "SMTP_AUTH"
            responseCode in 500..599 -> "SMTP_REJECTED"
            chain.any { it is IOException } -> "SMTP_NETWORK"
            else -> "SMTP_TEMPORARY"
        }
        val reason = "$category:${responseCode ?: 0}:${UUID.randomUUID()}"
        Log.w(TAG, reason)
        return when (category) {
            "SMTP_UNKNOWN" -> MailSendResult.Unknown(reason)
            "SMTP_AUTH", "SMTP_REJECTED" -> MailSendResult.PermanentFailure(reason)
            else -> MailSendResult.Retryable(reason)
        }
    }

    private fun throwableChain(root: Throwable): List<Throwable> {
        val result = mutableListOf<Throwable>()
        val queue = ArrayDeque<Throwable>()
        val seen = mutableSetOf<Throwable>()
        queue.add(root)
        while (queue.isNotEmpty()) {
            val current = queue.removeFirst()
            if (!seen.add(current)) continue
            result += current
            current.cause?.let(queue::addLast)
            if (current is MessagingException) {
                (current.nextException as? Throwable)?.let(queue::addLast)
            }
        }
        return result
    }

    private companion object {
        const val TAG = "SmtpMailClient"
    }
}

internal open class SmtpSubmissionTransport(session: Session) : SMTPTransport(session, null) {
    var dataCompletionStarted = false
        private set

    override fun finishData() {
        // Only now can the DATA terminator reach the server and leave its final reply uncertain.
        dataCompletionStarted = true
        super.finishData()
    }
}
