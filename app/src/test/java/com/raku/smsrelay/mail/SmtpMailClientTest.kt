package com.raku.smsrelay.mail

import com.raku.smsrelay.data.ForwardMessageEntity
import com.raku.smsrelay.data.SmtpRuntimeConfig
import jakarta.mail.AuthenticationFailedException
import jakarta.mail.Message
import jakarta.mail.MessagingException
import jakarta.mail.Session
import jakarta.mail.internet.InternetAddress
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.InetAddress
import java.net.Socket
import org.eclipse.angus.mail.smtp.SMTPAddressFailedException
import org.eclipse.angus.mail.smtp.SMTPSendFailedException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SmtpMailClientTest {
    private val client = SmtpMailClient()

    @Test
    fun selfDeliveryAuthenticatesAndSubmitsToOneAndTheSameQqAccount() {
        val mailbox = "new@qq.com"
        val config = SmtpRuntimeConfig(true, mailbox, mailbox, "fake")
        val row = ForwardMessageEntity("id", "key", "sender", "hello", 1, null, null)
        var submissions = 0
        val local = SmtpMailClient { session ->
            object : jakarta.mail.Transport(session, null) {
                override fun protocolConnect(host: String?, port: Int, user: String?, password: String?): Boolean {
                    assertEquals(mailbox, user)
                    return true
                }

                override fun sendMessage(message: Message, addresses: Array<out jakarta.mail.Address>) {
                    assertEquals(mailbox, message.from.single().toString())
                    assertEquals(mailbox, message.getRecipients(Message.RecipientType.TO).single().toString())
                    assertEquals(mailbox, addresses.single().toString())
                    submissions++
                }
            }
        }
        assertEquals(MailSendResult.Success, local.send(config, row) { true })
        assertEquals(MailSendResult.Success, local.send(config, row.copy(isTest = true)) { true })
        assertEquals(2, submissions)
    }

    @Test
    fun requiresAuthenticatedStartTlsWithHostnameVerification() {
        val properties = client.createProperties()

        assertEquals("smtp.qq.com", properties.getProperty("mail.smtp.host"))
        assertEquals("587", properties.getProperty("mail.smtp.port"))
        assertEquals("true", properties.getProperty("mail.smtp.auth"))
        assertEquals("true", properties.getProperty("mail.smtp.starttls.enable"))
        assertEquals("true", properties.getProperty("mail.smtp.starttls.required"))
        assertEquals("true", properties.getProperty("mail.smtp.ssl.checkserveridentity"))
        assertEquals("0", properties.getProperty("mail.smtp.chunksize"))
        assertEquals("false", properties.getProperty("mail.debug"))
    }

    @Test
    fun createsUtf8MessageWithIndependentSenderAndRecipient() {
        val envelope = MailEnvelope(
            subject = "[短信] 星河银行",
            body = "验证码 483921",
            messageId = "message-123@smsrelay.local",
            receivedAtEpochMs = 1_700_000_000_000L,
            isTest = false,
        )
        val message = client.createMimeMessage(
            session = Session.getInstance(client.createProperties()),
            senderEmail = "sender@qq.com",
            recipientEmail = "archive@example.com",
            envelope = envelope,
        )

        assertEquals("[短信] 星河银行", message.subject)
        assertEquals("sender@qq.com", message.from.single().toString())
        assertEquals("archive@example.com", message.getRecipients(Message.RecipientType.TO).single().toString())
        assertEquals("<message-123@smsrelay.local>", message.getHeader("Message-ID").single())
        assertEquals("验证码 483921", message.content.toString())
    }

    @Test
    fun classifiesPermanentAndRetryableFailuresWithoutLeakingDetails() {
        val authentication = client.classifyFailure(AuthenticationFailedException("secret authorization code"))
        val wrappedAuthentication = client.classifyFailure(
            MessagingException("outer", AuthenticationFailedException("another secret")),
        )
        val temporary = client.classifyFailure(MessagingException("451 temporary unavailable"))
        val rejected = client.classifyFailure(SMTPAddressFailedException(
            InternetAddress("private@example.com"), "RCPT TO", 550, "private@example.com marker",
        ))
        val network = client.classifyFailure(MessagingException("wrapped", IOException("socket failed")))

        assertTrue(authentication is MailSendResult.PermanentFailure)
        assertTrue(wrappedAuthentication is MailSendResult.PermanentFailure)
        assertTrue(temporary is MailSendResult.Retryable)
        assertTrue(rejected is MailSendResult.PermanentFailure)
        val redacted = (rejected as MailSendResult.PermanentFailure).reason
        assertTrue(redacted.startsWith("SMTP_REJECTED:550:"))
        assertFalse(redacted.contains("private@example.com"))
        assertFalse(redacted.contains("marker"))
        assertTrue(network is MailSendResult.Retryable)
        assertFalse((authentication as MailSendResult.PermanentFailure).reason.contains("secret"))
    }

    @Test
    fun lostReceiptAfterSubmissionIsUnknownAndConfigurationCanBlockSubmission() {
        val config = com.raku.smsrelay.data.SmtpRuntimeConfig(true, "sender@qq.com", "archive@example.com", "fake")
        val row = com.raku.smsrelay.data.ForwardMessageEntity("id", "dedupe", "sender", "hello", 1, null, null)
        val submittedIds = mutableListOf<String>()
        var allowsSubmit = true
        var changeDuringConnect = false
        val testClient = SmtpMailClient { session ->
            object : jakarta.mail.Transport(session, null) {
                override fun protocolConnect(host: String?, port: Int, user: String?, password: String?): Boolean {
                    if (changeDuringConnect) allowsSubmit = false
                    return true
                }

                override fun sendMessage(message: Message, addresses: Array<out jakarta.mail.Address>) {
                    submittedIds += message.getHeader("Message-ID").single()
                    throw MessagingException("server accepted; marker", IOException("connection lost"))
                }
            }
        }
        assertTrue(testClient.send(config, row) { allowsSubmit } is MailSendResult.Unknown)
        assertEquals(listOf("<id@smsrelay.local>"), submittedIds)

        changeDuringConnect = true
        assertEquals(MailSendResult.Invalidated, testClient.send(config, row) { allowsSubmit })
        assertEquals(1, submittedIds.size)
    }

    @Test
    fun classifiesNativeAngusReturnCodesWithoutDependingOnExceptionText() {
        val recipientRejected = SMTPAddressFailedException(
            InternetAddress("example@qq.com"),
            "RCPT TO",
            550,
            "mailbox unavailable",
        )
        val serviceBusy = SMTPSendFailedException(
            "DATA",
            451,
            "try later",
            null,
            null,
            null,
            null,
        )

        assertTrue(client.classifyFailure(recipientRejected) is MailSendResult.PermanentFailure)
        assertTrue(client.classifyFailure(serviceBusy) is MailSendResult.Retryable)
    }

    @Test
    fun retriesTemporaryAuthFailureAndKeepsRejectedCredentialsPermanent() {
        val (temporary, temporaryCommands) = submitWithReplies("454 4.7.0 temporary auth failure")
        val (rejected, rejectedCommands) = submitWithReplies("535 5.7.8 invalid credentials")

        assertFalse(temporaryCommands.contains("MAIL FROM:"))
        assertFalse(rejectedCommands.contains("MAIL FROM:"))
        assertTrue("454 returned $temporary", temporary is MailSendResult.Retryable)
        assertTrue((temporary as MailSendResult.Retryable).reason.startsWith("SMTP_TEMPORARY:454:"))
        assertTrue("535 returned $rejected", rejected is MailSendResult.PermanentFailure)
        assertTrue((rejected as MailSendResult.PermanentFailure).reason.startsWith("SMTP_AUTH:535:"))
    }

    @Test
    fun retriesDisconnectBeforeDataCompletion() {
        val (result, commands) = submitWithReplies("235 auth ok", "250 sender ok", "250 recipient ok")

        assertTrue(commands.contains("\r\nDATA\r\n"))
        assertFalse(commands.contains("\r\n.\r\n"))
        assertTrue("Disconnect before message data returned $result", result is MailSendResult.Retryable)
    }

    @Test
    fun requiresFinalDataAcceptanceForSuccess() {
        val beforeFinalReply = arrayOf("235 auth ok", "250 sender ok", "250 recipient ok", "354 send data")
        val (missingReply, submittedCommands) = submitWithReplies(*beforeFinalReply)
        val (temporaryRejection, _) = submitWithReplies(*beforeFinalReply, "451 try later", "250 reset ok", "221 bye")
        val (permanentRejection, _) = submitWithReplies(*beforeFinalReply, "554 rejected", "250 reset ok", "221 bye")
        val (accepted, acceptedCommands) = submitWithReplies(*beforeFinalReply, "250 queued")

        assertTrue(submittedCommands.contains("\r\n.\r\n"))
        assertTrue(missingReply is MailSendResult.Unknown)
        assertTrue(temporaryRejection is MailSendResult.Retryable)
        assertTrue(permanentRejection is MailSendResult.PermanentFailure)
        assertEquals(MailSendResult.Success, accepted)
        assertTrue(acceptedCommands.contains("RCPT TO:<recipient@example.com>\r\n"))
    }

    private fun submitWithReplies(vararg replies: String): Pair<MailSendResult, String> {
        val config = SmtpRuntimeConfig(true, "sender@qq.com", "recipient@example.com", "test-placeholder")
        val message = ForwardMessageEntity("test-id", "test-dedupe", "sender", "Meeting at noon.", 1, null, null)
        val responses = listOf("220 fixture", "250-fixture", "250 AUTH PLAIN") + replies
        val input = responses.joinToString("\r\n", postfix = "\r\n").byteInputStream()
        val output = ByteArrayOutputStream()
        val socket = object : Socket() {
            override fun getInetAddress(): InetAddress =
                InetAddress.getByAddress("fixture.invalid", byteArrayOf(127, 0, 0, 1))

            override fun getInputStream() = input
            override fun getOutputStream() = output
        }
        val client = SmtpMailClient { session ->
            object : SmtpSubmissionTransport(session) {
                init {
                    localHost = "relay.invalid"
                    // Exercise Angus against byte streams only. The production TLS settings are tested separately.
                    startTLS = false
                    requireStartTLS = false
                }

                override fun connect(host: String?, port: Int, user: String?, password: String?) {
                    if (host == SmtpConfig.HOST) {
                        connect(socket)
                    } else {
                        super.connect("fixture.invalid", SmtpConfig.PORT, config.senderEmail, config.authorizationCode)
                    }
                }
            }
        }

        return client.send(config, message) { true } to output.toString(Charsets.UTF_8.name())
    }
}
