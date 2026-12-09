package dev.pausepd

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PassThroughTest {

    private fun validState() = PassThrough.State(
        passThrough = 0,
        dcStatus = "NOT_CHARGING",
        status = "Charging",
        currentNow = 3100L,
        capacity = 55,
        online = 38,
        tempTenths = 345,
        voltageUv = 4_250_000L,
        rootDenied = false,
    )

    @Test
    fun parse_validSysfsOutput_populatesAllFields() {
        val raw = """
            pass_through=2
            direct_charging_chg_status=BYPASS_MODE
            status=Charging
            current_now=312
            capacity=64
            online=41
            temp=338
            voltage_now=4185000
        """.trimIndent()

        val st = PassThrough.parse(raw)
        assertEquals(2, st.passThrough)
        assertEquals("BYPASS_MODE", st.dcStatus)
        assertEquals("Charging", st.status)
        assertEquals(312L, st.currentNow)
        assertEquals(64, st.capacity)
        assertEquals(41, st.online)
        assertEquals(338, st.tempTenths)
        assertEquals(4_185_000L, st.voltageUv)
        assertEquals(33.8, st.tempCelsius!!, 0.001)
        assertEquals(4.185, st.voltageVolts!!, 0.0001)
    }

    @Test
    fun parse_nullEmptyAndMalformedValues_returnsNullSafely() {
        val raw = """
            pass_through=
            direct_charging_chg_status=
            status=Discharging
            current_now=not_a_number
            capacity=abc
            online=xyz
            temp=--
            voltage_now=bad
            malformed_line_without_equals
        """.trimIndent()

        val st = PassThrough.parse(raw)
        assertNull(st.passThrough)
        assertNull(st.dcStatus)
        assertEquals("Discharging", st.status)
        assertNull(st.currentNow)
        assertNull(st.capacity)
        assertNull(st.online)
        assertNull(st.tempTenths)
        assertNull(st.voltageUv)
        assertNull(st.tempCelsius)
        assertNull(st.voltageVolts)
        assertTrue(st.nodeMissing)
    }

    @Test
    fun stateProperties_reflectBypassAndBatteryThresholds() {
        val idle = PassThrough.State(
            passThrough = 0,
            dcStatus = null,
            status = "Discharging",
            currentNow = -450L,
            capacity = 20,
            online = 1,
            tempTenths = 290,
            voltageUv = 3_800L, // mV fallback
        )
        assertFalse(idle.engaged)
        assertFalse(idle.requested)
        assertFalse(idle.hasPps)
        assertFalse(idle.chargerPresent)
        assertFalse(idle.charging)
        assertTrue(idle.lowBattery)
        assertFalse(idle.tooFull)
        assertFalse(idle.capacityInRange)
        assertEquals(29.0, idle.tempCelsius!!, 0.001)
        assertEquals(3.8, idle.voltageVolts!!, 0.001)

        val boundaryLow = idle.copy(capacity = 21, online = 38, passThrough = 1)
        assertTrue(boundaryLow.hasPps)
        assertTrue(boundaryLow.chargerPresent)
        assertTrue(boundaryLow.requested)
        assertFalse(boundaryLow.lowBattery)
        assertTrue(boundaryLow.capacityInRange)

        val boundaryHigh = idle.copy(capacity = 90, online = 41, passThrough = 2, dcStatus = "BYPASS_MODE")
        assertTrue(boundaryHigh.engaged)
        assertTrue(boundaryHigh.requested)
        assertTrue(boundaryHigh.hasPps)
        assertFalse(boundaryHigh.tooFull)
        assertTrue(boundaryHigh.capacityInRange)

        val overLimit = boundaryHigh.copy(capacity = 91)
        assertTrue(overLimit.tooFull)
        assertFalse(overLimit.capacityInRange)
    }

    @Test
    fun validateEnable_checksPriorityOrderWithNoChargerBeforeNotCharging() {
        assertNull(PassThrough.validateEnable(validState()))

        // 1. SU_DENIED beats everything
        val rootDenied = validState().copy(
            passThrough = null,
            online = 0,
            status = "Discharging",
            capacity = 10,
            rootDenied = true,
        )
        assertEquals(PassThrough.Err.SU_DENIED, PassThrough.validateEnable(rootDenied))

        // 2. NODE_MISSING beats unplugged/not charging
        val nodeMissing = validState().copy(passThrough = null, online = 0, status = "Discharging")
        assertEquals(PassThrough.Err.NODE_MISSING, PassThrough.validateEnable(nodeMissing))

        // 3. NO_CHARGER beats NOT_CHARGING when unplugged
        val unplugged = validState().copy(online = 0, status = "Discharging")
        assertEquals(PassThrough.Err.NO_CHARGER, PassThrough.validateEnable(unplugged))

        // 4. NOT_CHARGING when charger is attached but status is not Charging
        val attachedNotCharging = validState().copy(online = 38, status = "Not charging")
        assertEquals(PassThrough.Err.NOT_CHARGING, PassThrough.validateEnable(attachedNotCharging))

        // 5. NO_PPS when regular charger is charging
        val regularCharger = validState().copy(online = 4, status = "Charging", capacity = 15)
        assertEquals(PassThrough.Err.NO_PPS, PassThrough.validateEnable(regularCharger))

        // 6. LOW_BATTERY when <= 20%
        val low = validState().copy(capacity = 20)
        assertEquals(PassThrough.Err.LOW_BATTERY, PassThrough.validateEnable(low))

        // 7. TOO_FULL when > 90%
        val full = validState().copy(capacity = 91)
        assertEquals(PassThrough.Err.TOO_FULL, PassThrough.validateEnable(full))
    }

    @Test
    fun mapExit_mapsExitCodesAndErrorsDeterministically() {
        assertNull(PassThrough.mapExit(0, "pass_through=1"))
        assertEquals(PassThrough.Err.NODE_MISSING, PassThrough.mapExit(3, "node-missing"))
        assertEquals(PassThrough.Err.WRITE_FAILED, PassThrough.mapExit(4, "write-failed"))
        assertEquals(PassThrough.Err.TIMEOUT, PassThrough.mapExit(-1, ""))
        assertEquals(PassThrough.Err.SU_DENIED, PassThrough.mapExit(-2, "cannot run su"))
        assertEquals(PassThrough.Err.SU_DENIED, PassThrough.mapExit(1, "Permission denied"))
        assertEquals(PassThrough.Err.SU_DENIED, PassThrough.mapExit(1, "   "))
        assertEquals(PassThrough.Err.UNKNOWN, PassThrough.mapExit(2, "unexpected kernel error"))
    }
}
