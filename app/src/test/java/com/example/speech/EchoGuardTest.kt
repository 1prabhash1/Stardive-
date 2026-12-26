package com.example.speech

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EchoGuardTest {

    @Test
    fun `always sends mic frames when speaker is idle`() {
        assertTrue(EchoGuard.shouldSendMicFrame(micRms = 0.01f, speakerActive = false, speakerRms = 0f, hasHardwareAec = false))
        assertTrue(EchoGuard.shouldSendMicFrame(micRms = 0.01f, speakerActive = false, speakerRms = 0f, hasHardwareAec = true))
    }

    @Test
    fun `with hardware AEC drops quiet residual bleed but lets user barge-in through`() {
        assertFalse(EchoGuard.shouldSendMicFrame(micRms = 0.03f, speakerActive = true, speakerRms = 0.4f, hasHardwareAec = true))
        assertTrue(EchoGuard.shouldSendMicFrame(micRms = 0.12f, speakerActive = true, speakerRms = 0.4f, hasHardwareAec = true))
    }

    @Test
    fun `without hardware AEC blocks loud speaker echo but allows strong barge-in`() {
        assertFalse(EchoGuard.shouldSendMicFrame(micRms = 0.25f, speakerActive = true, speakerRms = 0.5f, hasHardwareAec = false))
        assertFalse(EchoGuard.shouldSendMicFrame(micRms = 0.40f, speakerActive = true, speakerRms = 0.5f, hasHardwareAec = false))
        assertTrue(EchoGuard.shouldSendMicFrame(micRms = 0.60f, speakerActive = true, speakerRms = 0.5f, hasHardwareAec = false))
    }
}
