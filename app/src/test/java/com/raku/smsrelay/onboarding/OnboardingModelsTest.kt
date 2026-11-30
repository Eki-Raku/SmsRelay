package com.raku.smsrelay.onboarding

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingModelsTest {
    @Test
    fun inboxSeparatesRoleFromReadPermissionForEveryPermissionCombination() {
        for (mask in 0 until (1 shl 7)) {
            fun granted(bit: Int) = mask and (1 shl bit) != 0
            val roleHeld = granted(0)
            val canReadSms = granted(1)
            val permissions = MessagingPermissionState(
                canReadSms = canReadSms,
                canReceiveSms = granted(2),
                canSendSms = granted(3),
                canReceiveMms = granted(4),
                canReceiveWapPush = granted(5),
                canPostNotifications = granted(6),
            )
            val expected = when (roleHeld to canReadSms) {
                true to true -> null
                true to false -> SmsInboxBlockReason.READ_PERMISSION
                else -> SmsInboxBlockReason.DEFAULT_ROLE
            }
            assertEquals("permissions=$mask", expected, smsInboxBlockReason(roleHeld, permissions))
        }
    }

    @Test
    fun tourUsesFiveOrderedSteps() {
        assertEquals(
            listOf(
                OnboardingStep.WELCOME,
                OnboardingStep.DEFAULT_SMS,
                OnboardingStep.SMS_PERMISSIONS,
                OnboardingStep.NOTIFICATIONS,
                OnboardingStep.SETTINGS,
            ),
            OnboardingStep.entries,
        )
    }

    @Test
    fun sessionSupportsNextPreviousFinishSkipAndRestart() {
        val initial = OnboardingUiState.initial(completed = false)

        assertTrue(initial.visible)
        assertEquals(OnboardingStep.WELCOME, initial.step)
        assertEquals(OnboardingStep.DEFAULT_SMS, initial.next().step)
        assertEquals(OnboardingStep.WELCOME, initial.next().previous().step)
        assertFalse(initial.dismiss().visible)
        assertEquals(OnboardingStep.WELCOME, initial.dismiss().restart().step)
        assertFalse(
            OnboardingUiState(visible = true, step = OnboardingStep.SETTINGS)
                .next()
                .visible,
        )
        assertFalse(OnboardingUiState.initial(completed = true).visible)
    }

    @Test
    fun smsAccessRequiresReadReceiveAndSendSeparately() {
        val state = MessagingPermissionState(
            canReceiveSms = true,
            canReadSms = false,
            canSendSms = true,
            canReceiveMms = true,
            canReceiveWapPush = true,
            canPostNotifications = true,
        )

        assertFalse(state.hasCoreSmsPermissions)
        assertFalse(state.hasAllMessagingPermissions)
        assertEquals(listOf("读取短信"), state.missingCorePermissionLabels)
        assertEquals(SmsInboxBlockReason.READ_PERMISSION, smsInboxBlockReason(roleHeld = true, state))
        assertEquals(SmsInboxBlockReason.DEFAULT_ROLE, smsInboxBlockReason(roleHeld = false, state))
    }

    @Test
    fun inboxIsAvailableWhenRoleAndReadPermissionArePresent() {
        val state = MessagingPermissionState.allGranted()

        assertTrue(state.hasCoreSmsPermissions)
        assertTrue(state.hasAllMessagingPermissions)
        assertNull(smsInboxBlockReason(roleHeld = true, state))
    }

    @Test
    fun readFailureMessageDoesNotBlameDefaultRoleForEveryException() {
        assertEquals(
            "无法读取系统短信：请在系统权限管理中允许读取短信",
            smsReadFailureMessage(SecurityException("denied")),
        )
        assertEquals(
            "系统短信暂时无法读取，请稍后重试",
            smsReadFailureMessage(IllegalArgumentException("unknown column")),
        )
    }

    @Test
    fun permissionStepsOnlyCompleteAfterTheSystemCapabilityIsActuallyGranted() {
        val denied = MessagingPermissionState.allGranted().copy(
            canReadSms = false,
            canPostNotifications = false,
        )

        assertFalse(OnboardingStep.DEFAULT_SMS.isSatisfiedBy(roleHeld = false, denied))
        assertFalse(OnboardingStep.SMS_PERMISSIONS.isSatisfiedBy(roleHeld = true, denied))
        assertFalse(OnboardingStep.NOTIFICATIONS.isSatisfiedBy(roleHeld = true, denied))
        assertTrue(OnboardingStep.DEFAULT_SMS.isSatisfiedBy(roleHeld = true, MessagingPermissionState.allGranted()))
        assertTrue(OnboardingStep.SMS_PERMISSIONS.isSatisfiedBy(roleHeld = true, MessagingPermissionState.allGranted()))
        assertTrue(OnboardingStep.NOTIFICATIONS.isSatisfiedBy(roleHeld = true, MessagingPermissionState.allGranted()))
    }
}
