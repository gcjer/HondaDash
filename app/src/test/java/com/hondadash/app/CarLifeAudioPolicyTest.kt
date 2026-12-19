package com.hondadash.app

import android.media.AudioDeviceInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CarLifeAudioPolicyTest {
    @Test fun carWithUsesNavigationUsageAndBlocksCaptureWithoutPinningDevice() {
        val policy = CarLifeAudioPolicy.forSender(CarWithSender)
        assertTrue(policy.excludeFromCapture)
        assertTrue(policy.navigationUsageForMedia)
        assertFalse(policy.preferPhysicalOutput)
    }

    @Test fun oppoAndVivoBlockCaptureAndPreferPhysicalOutput() {
        for (sender in listOf(CarPlusSender, VivoSender)) {
            val policy = CarLifeAudioPolicy.forSender(sender)
            assertTrue(sender.id, policy.excludeFromCapture)
            assertFalse(sender.id, policy.navigationUsageForMedia)
            assertTrue(sender.id, policy.preferPhysicalOutput)
        }
    }

    @Test fun otherHostsKeepDefaultSystemRoute() {
        for (sender in listOf(HonorSender, CarLifeSender, null)) {
            val policy = CarLifeAudioPolicy.forSender(sender)
            assertFalse(policy.excludeFromCapture)
            assertFalse(policy.navigationUsageForMedia)
            assertFalse(policy.preferPhysicalOutput)
        }
    }

    @Test fun physicalOutputPrefersSingleExternalThenSpeaker() {
        assertEquals(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, pickPhysicalAudioOutputType(listOf(
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
        )))
        assertEquals(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
            pickPhysicalAudioOutputType(listOf(AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)))
        assertEquals(AudioDeviceInfo.TYPE_USB_HEADSET, pickPhysicalAudioOutputType(listOf(
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
        )))
    }

    @Test fun multipleExternalDevicesOrNoSpeakerFallBackToSystemRoute() {
        assertNull(pickPhysicalAudioOutputType(listOf(
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_USB_HEADSET,
        )))
        assertNull(pickPhysicalAudioOutputType(listOf(AudioDeviceInfo.TYPE_REMOTE_SUBMIX)))
        assertNull(pickPhysicalAudioOutputType(emptyList()))
    }
}
