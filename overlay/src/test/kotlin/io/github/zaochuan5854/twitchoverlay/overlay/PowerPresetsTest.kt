package io.github.zaochuan5854.twitchoverlay.overlay

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PowerPresetsTest {
    private fun resolve(preset: PowerPreset, hz: Float): EffectiveOverlaySettings =
        OverlaySettingsResolver.resolve(OverlaySettings(preset = preset), hz)

    @Test
    fun presetResolutionTable() {
        data class Row(
            val hz: Float,
            val performanceFps: Float,
            val performanceDivisor: Int,
            val balanceFps: Float,
            val balanceDivisor: Int,
            val batteryFps: Float,
            val batteryDivisor: Int,
        )

        val rows = listOf(
            Row(60f, 60f, 1, 60f, 1, 30f, 2),
            Row(90f, 90f, 1, 45f, 2, 30f, 3),
            Row(120f, 120f, 1, 60f, 2, 30f, 4),
            Row(144f, 144f, 1, 72f, 2, 36f, 4),
        )
        for (row in rows) {
            val performance = resolve(PowerPreset.PERFORMANCE, row.hz)
            assertEquals(row.performanceFps, performance.fps, 0f)
            assertEquals(row.performanceDivisor, performance.frameRateDivisor)
            assertEquals(100, performance.maxComments)
            assertTrue(performance.showEmotes)
            assertTrue(performance.adpfEnabled)
            assertFalse(performance.preferPowerEfficiency)
            assertFalse(performance.lowResolution)

            val balance = resolve(PowerPreset.BALANCE, row.hz)
            assertEquals(row.balanceFps, balance.fps, 0f)
            assertEquals(row.balanceDivisor, balance.frameRateDivisor)
            assertEquals(50, balance.maxComments)
            assertTrue(balance.showEmotes)
            assertTrue(balance.adpfEnabled)
            assertTrue(balance.preferPowerEfficiency)
            assertFalse(balance.lowResolution)

            val battery = resolve(PowerPreset.BATTERY, row.hz)
            assertEquals(row.batteryFps, battery.fps, 0f)
            assertEquals(row.batteryDivisor, battery.frameRateDivisor)
            assertEquals(30, battery.maxComments)
            assertTrue(battery.showEmotes)
            assertTrue(battery.adpfEnabled)
            assertTrue(battery.preferPowerEfficiency)
            assertFalse(battery.lowResolution)
        }
    }

    @Test
    fun batteryFallsBackToSmallestOptionWhenNoneAtMostThirtySix() {
        val battery = resolve(PowerPreset.BATTERY, 165f)
        assertEquals(41.25f, battery.fps, 0f)
        assertEquals(4, battery.frameRateDivisor)
    }

    @Test
    fun customDivisorValidOnCurrentDisplayIsUsedAsIs() {
        val settings = OverlaySettings(
            preset = PowerPreset.CUSTOM,
            custom = CustomPowerSettings(frameRateDivisor = 2, maxComments = 77),
        )
        val effective = OverlaySettingsResolver.resolve(settings, 120f)
        assertEquals(2, effective.frameRateDivisor)
        assertEquals(60f, effective.fps, 0f)
        assertEquals(77, effective.maxComments)
    }

    @Test
    fun customDivisorInvalidOnCurrentDisplayFallsBackToNearestFps() {
        // 120Hz で d=3 は無効。120/3=40fps に一番近い選択肢は 30fps (d=4)。
        val on120 = OverlaySettings(
            preset = PowerPreset.CUSTOM,
            custom = CustomPowerSettings(frameRateDivisor = 3),
        )
        val resolved120 = OverlaySettingsResolver.resolve(on120, 120f)
        assertEquals(4, resolved120.frameRateDivisor)
        assertEquals(30f, resolved120.fps, 0f)

        // 144Hz で d=3 は無効。144/3=48fps に一番近い選択肢は 36fps (d=4)。
        val resolved144 = OverlaySettingsResolver.resolve(on120, 144f)
        assertEquals(4, resolved144.frameRateDivisor)
        assertEquals(36f, resolved144.fps, 0f)

        // 90Hz で d=4 は無効。90/4=22.5fps に一番近い選択肢は 30fps (d=3)。
        val on90 = OverlaySettings(
            preset = PowerPreset.CUSTOM,
            custom = CustomPowerSettings(frameRateDivisor = 4),
        )
        val resolved90 = OverlaySettingsResolver.resolve(on90, 90f)
        assertEquals(3, resolved90.frameRateDivisor)
        assertEquals(30f, resolved90.fps, 0f)
    }

    @Test
    fun customResolvesAdpfLowResAndPreferEfficiency() {
        val settings = OverlaySettings(
            preset = PowerPreset.CUSTOM,
            custom = CustomPowerSettings(
                frameRateDivisor = 2,
                maxComments = 120,
                showEmotes = false,
                adpfEnabled = false,
                lowResolution = true,
            ),
        )
        val effective = OverlaySettingsResolver.resolve(settings, 120f)
        assertEquals(2, effective.frameRateDivisor)
        assertEquals(60f, effective.fps, 0f)
        assertEquals(120, effective.maxComments)
        assertFalse(effective.showEmotes)
        assertFalse(effective.adpfEnabled)
        assertTrue(effective.preferPowerEfficiency)
        assertTrue(effective.lowResolution)
    }

    @Test
    fun editingPresetControlledItemSwitchesToCustomFromResolvedValues() {
        val balanceAt120 = OverlaySettings(preset = PowerPreset.BALANCE)
        val edited = PowerPresetTransitions.editPower(balanceAt120, 120f) {
            it.copy(maxComments = 80)
        }
        assertEquals(PowerPreset.CUSTOM, edited.preset)
        assertEquals(
            CustomPowerSettings(
                frameRateDivisor = 2,
                maxComments = 80,
                showEmotes = true,
                adpfEnabled = true,
                lowResolution = false,
            ),
            edited.custom,
        )

        // パフォーマンスの d=1 と最大同時表示数 100 を起点にする。
        val performanceAt120 = OverlaySettings(preset = PowerPreset.PERFORMANCE)
        val editedEmotes = PowerPresetTransitions.editPower(performanceAt120, 120f) {
            it.copy(showEmotes = false)
        }
        assertEquals(PowerPreset.CUSTOM, editedEmotes.preset)
        assertEquals(1, editedEmotes.custom.frameRateDivisor)
        assertEquals(100, editedEmotes.custom.maxComments)
        assertFalse(editedEmotes.custom.showEmotes)

        // バッテリーの d=4 と 30 件を起点にする。
        val batteryAt120 = OverlaySettings(preset = PowerPreset.BATTERY)
        val editedLowRes = PowerPresetTransitions.editPower(batteryAt120, 120f) {
            it.copy(lowResolution = true)
        }
        assertEquals(PowerPreset.CUSTOM, editedLowRes.preset)
        assertEquals(4, editedLowRes.custom.frameRateDivisor)
        assertEquals(30, editedLowRes.custom.maxComments)
        assertTrue(editedLowRes.custom.lowResolution)
    }

    @Test
    fun selectingPresetRestoresPresetAndKeepsLastCustomValues() {
        var settings = OverlaySettings(preset = PowerPreset.BALANCE)
        settings = PowerPresetTransitions.editPower(settings, 120f) {
            it.copy(
                frameRateDivisor = 4,
                maxComments = 77,
                showEmotes = false,
                adpfEnabled = false,
                lowResolution = true,
            )
        }
        val savedCustom = settings.custom

        settings = PowerPresetTransitions.selectPreset(settings, PowerPreset.BATTERY)
        assertEquals(PowerPreset.BATTERY, settings.preset)
        assertEquals(30, OverlaySettingsResolver.resolve(settings, 120f).maxComments)
        assertEquals(30f, OverlaySettingsResolver.resolve(settings, 120f).fps, 0f)
        assertEquals(4, OverlaySettingsResolver.resolve(settings, 120f).frameRateDivisor)

        settings = PowerPresetTransitions.selectPreset(settings, PowerPreset.BALANCE)
        val balance = OverlaySettingsResolver.resolve(settings, 120f)
        assertEquals(50, balance.maxComments)
        assertEquals(60f, balance.fps, 0f)
        assertFalse(balance.lowResolution)
        assertEquals(savedCustom, settings.custom)

        settings = PowerPresetTransitions.selectPreset(settings, PowerPreset.CUSTOM)
        val custom = OverlaySettingsResolver.resolve(settings, 120f)
        assertEquals(30f, custom.fps, 0f)
        assertEquals(77, custom.maxComments)
        assertFalse(custom.showEmotes)
        assertFalse(custom.adpfEnabled)
        assertTrue(custom.lowResolution)
    }

    @Test
    fun appearanceSettingsAreNotChangedByPresetSelection() {
        val appearance = OverlaySettings(
            durationSec = 7f,
            textSizeSp = 40f,
            displayAreaPercent = 60,
            textColor = 0x112233,
            outlineColor = 0x445566,
            opacityPercent = 55,
            preset = PowerPreset.PERFORMANCE,
        )
        val after = PowerPresetTransitions.selectPreset(appearance, PowerPreset.BATTERY)
        assertEquals(7f, after.durationSec, 0f)
        assertEquals(40f, after.textSizeSp, 0f)
        assertEquals(60, after.displayAreaPercent)
        assertEquals(0x112233, after.textColor)
        assertEquals(0x445566, after.outlineColor)
        assertEquals(55, after.opacityPercent)
    }
}
