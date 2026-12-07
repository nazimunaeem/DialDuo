package com.ipdial.data

import android.provider.CallLog
import com.ipdial.data.local.CallLogEntity
import com.ipdial.data.model.CallDirection
import com.ipdial.data.model.CallLogEntry
import com.ipdial.data.model.CallTransport
import com.ipdial.data.model.CodecInfo
import com.ipdial.data.model.CodecProfile
import com.ipdial.data.model.CodecQuality
import com.ipdial.data.model.DEFAULT_ENABLED_CODECS
import com.ipdial.data.model.PreferredCodec
import com.ipdial.data.model.SipAccount
import com.ipdial.data.model.withSanitizedCodecs
import com.ipdial.data.repository.SystemCallLogRepository
import com.ipdial.ui.mergeCallLogEntries
import com.ipdial.ui.resolveDeleteNumberTargetEntries
import com.ipdial.ui.resolveDeleteTargets
import com.ipdial.ui.screens.checklistCodecs
import com.ipdial.ui.screens.hasUniversalFallback
import com.ipdial.ui.screens.matchCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLogHdAndCodecChecklistTest {

    @Test
    fun callLogEntity_roundTripPreservesHdAudioFlag() {
        val hdEntry = CallLogEntry(
            id = "hd-1",
            accountId = "acc-1",
            remoteUri = "+8801712345678",
            remoteDisplayName = "Alice",
            direction = CallDirection.OUTGOING,
            missed = false,
            timestampMs = 1_700_000_000_000L,
            durationSeconds = 42L,
            transport = CallTransport.SIM,
            lineLabel = "SIM 1",
            isHdAudio = true
        )
        val nonHdEntry = hdEntry.copy(id = "std-2", isHdAudio = false)

        val roundTripHd = CallLogEntity.fromCallLogEntry(hdEntry).toCallLogEntry()
        val roundTripNonHd = CallLogEntity.fromCallLogEntry(nonHdEntry).toCallLogEntry()

        assertTrue(roundTripHd.isHdAudio)
        assertFalse(roundTripNonHd.isHdAudio)
    }

    @Test
    fun systemCallLog_hasHdFeature_detectsHdBitmask() {
        assertTrue(SystemCallLogRepository.hasHdFeature(CallLog.Calls.FEATURES_HD_CALL))
        assertTrue(
            SystemCallLogRepository.hasHdFeature(
                CallLog.Calls.FEATURES_HD_CALL or CallLog.Calls.FEATURES_WIFI
            )
        )
        assertFalse(SystemCallLogRepository.hasHdFeature(0))
        assertFalse(SystemCallLogRepository.hasHdFeature(CallLog.Calls.FEATURES_WIFI))
    }

    @Test
    fun mergeCallLogEntries_propagatesHdFromSystemLogOntoMatchingAppEntry() {
        val t0 = 1_700_000_100_000L
        val appEntries = listOf(
            CallLogEntry(
                id = "app-sim-1",
                remoteUri = "01712345678",
                direction = CallDirection.OUTGOING,
                timestampMs = t0,
                durationSeconds = 30L,
                transport = CallTransport.SIM,
                isHdAudio = false
            )
        )
        val deviceEntries = listOf(
            CallLogEntry(
                id = "sys_99",
                remoteUri = "+8801712345678",
                direction = CallDirection.OUTGOING,
                timestampMs = t0 + 2_000L,
                durationSeconds = 30L,
                transport = CallTransport.SIM,
                isHdAudio = true
            ),
            CallLogEntry(
                id = "sys_100",
                remoteUri = "+8801911111111",
                direction = CallDirection.INCOMING,
                timestampMs = t0 - 60_000L,
                durationSeconds = 12L,
                transport = CallTransport.SIM,
                isHdAudio = true
            )
        )

        val merged = mergeCallLogEntries(appEntries, deviceEntries)

        assertEquals(2, merged.size)
        assertEquals("app-sim-1", merged[0].id)
        assertTrue(merged[0].isHdAudio)
        assertEquals("sys_100", merged[1].id)
        assertTrue(merged[1].isHdAudio)
    }

    @Test
    fun resolveDeleteTargets_deletesPairedSystemAndRoomCopiesAndGroupedEntries() {
        val t0 = 1_700_000_100_000L
        val appSim1 = CallLogEntry(
            id = "app-sim-1",
            remoteUri = "01712345678",
            direction = CallDirection.OUTGOING,
            timestampMs = t0,
            transport = CallTransport.SIM
        )
        val appSim2 = CallLogEntry(
            id = "app-sim-2",
            remoteUri = "01712345678",
            direction = CallDirection.INCOMING,
            timestampMs = t0 + 120_000L,
            transport = CallTransport.SIM
        )
        val unrelatedApp = CallLogEntry(
            id = "app-other",
            remoteUri = "01911111111",
            direction = CallDirection.OUTGOING,
            timestampMs = t0,
            transport = CallTransport.SIP
        )

        val sysSim1 = CallLogEntry(
            id = "sys_99",
            remoteUri = "+8801712345678",
            direction = CallDirection.OUTGOING,
            timestampMs = t0 + 2_000L,
            transport = CallTransport.SIM
        )
        val sysStandalone = CallLogEntry(
            id = "sys_100",
            remoteUri = "+8801800000000",
            direction = CallDirection.INCOMING,
            timestampMs = t0 + 500_000L,
            transport = CallTransport.SIM
        )

        val appEntries = listOf(appSim1, appSim2, unrelatedApp)
        val deviceEntries = listOf(sysSim1, sysStandalone)

        // Deleting the merged Room entry (app-sim-1) must also mark paired sys_99 for deletion
        val planForMerged = resolveDeleteTargets(listOf(appSim1), appEntries, deviceEntries)
        assertEquals(setOf("app-sim-1"), planForMerged.roomIds)
        assertEquals(setOf("sys_99"), planForMerged.sysIds)

        // Deleting a sys_ entry must also remove any matching Room copy
        val planForSys = resolveDeleteTargets(listOf(sysSim1), appEntries, deviceEntries)
        assertEquals(setOf("app-sim-1"), planForSys.roomIds)
        assertEquals(setOf("sys_99"), planForSys.sysIds)

        // Deleting a grouped row (appSim1 + appSim2 + sysStandalone) clears all copies without touching unrelatedApp
        val planForGroup = resolveDeleteTargets(
            targets = listOf(appSim1, appSim2, sysStandalone),
            appEntries = appEntries,
            deviceEntries = deviceEntries
        )
        assertEquals(setOf("app-sim-1", "app-sim-2"), planForGroup.roomIds)
        assertEquals(setOf("sys_99", "sys_100"), planForGroup.sysIds)
    }

    @Test
    fun resolveDeleteNumberTargetEntries_selectsAllEntriesForNumberAndSipUri() {
        val t0 = 1_700_000_100_000L
        val appNum1 = CallLogEntry(id = "r1", remoteUri = "01712345678", timestampMs = t0)
        val appNum2 = CallLogEntry(id = "r2", remoteUri = "+8801712345678", timestampMs = t0 + 10_000L)
        val appSip1 = CallLogEntry(id = "r3", remoteUri = "sip:alice@pbx.example", timestampMs = t0 + 20_000L)
        val appOther = CallLogEntry(id = "r4", remoteUri = "01999999999", timestampMs = t0 + 30_000L)
        val sysNum1 = CallLogEntry(id = "sys_1", remoteUri = "+8801712345678", timestampMs = t0 + 1_500L)

        val numberTargets = resolveDeleteNumberTargetEntries(
            remoteUri = "01712345678",
            contact = null,
            appEntries = listOf(appNum1, appNum2, appSip1, appOther),
            deviceEntries = listOf(sysNum1)
        )
        assertEquals(setOf("r1", "r2", "sys_1"), numberTargets.map { it.id }.toSet())

        val sipTargets = resolveDeleteNumberTargetEntries(
            remoteUri = "sip:alice@pbx.example",
            contact = null,
            appEntries = listOf(appNum1, appSip1, appOther),
            deviceEntries = emptyList()
        )
        assertEquals(setOf("r3"), sipTargets.map { it.id }.toSet())
    }

    @Test
    fun checklistCodecs_includesAllReadyCodecsIncludingGsmAndAnyReadyExtraCodec() {
        val engineCodecs = listOf(
            codecInfo("G722/16000/1", ready = true),
            codecInfo("PCMA/8000/1", ready = true),
            codecInfo("PCMU/8000/1", ready = true),
            codecInfo("G729/8000/1", ready = true),
            codecInfo("GSM/8000/1", ready = true),
            codecInfo("speex/16000/1", ready = true),
            codecInfo("iLBC/8000/1", ready = false)
        )

        val shown = checklistCodecs(engineCodecs, DEFAULT_ENABLED_CODECS)

        assertTrue(shown.contains(PreferredCodec.G711U))
        assertTrue(shown.contains(PreferredCodec.G711A))
        assertTrue(shown.contains(PreferredCodec.G722))
        assertTrue(shown.contains(PreferredCodec.G729))
        assertTrue(shown.contains(PreferredCodec.GSM))
        assertTrue(shown.contains(PreferredCodec.Speex))
        assertFalse(shown.contains(PreferredCodec.ILBC))
    }

    @Test
    fun checklistCodecs_keepsUncheckedDefaultCodecVisibleSoUserCanReEnable() {
        val engineCodecs = listOf(
            codecInfo("G722/16000/1", ready = true),
            codecInfo("PCMA/8000/1", ready = true),
            codecInfo("PCMU/8000/1", ready = true),
            codecInfo("G729/8000/1", ready = false),
            codecInfo("GSM/8000/1", ready = false)
        )

        val shown = checklistCodecs(engineCodecs, setOf(PreferredCodec.G711A, PreferredCodec.G711U, PreferredCodec.G722))

        assertTrue(shown.contains(PreferredCodec.G729))
        assertTrue(shown.contains(PreferredCodec.GSM))
        assertFalse(matchCodec(PreferredCodec.G722, "G7221/16000/1"))
    }

    @Test
    fun allCodecProfiles_includeUniversalFallbackForReliableCalling() {
        CodecProfile.entries.forEach { profile ->
            assertTrue(
                "Profile ${profile.name} must include a universal fallback codec",
                hasUniversalFallback(profile.enabled)
            )
            profile.preferred?.let { pref ->
                assertTrue(
                    "Profile ${profile.name} preferred codec must be in enabled set",
                    pref in profile.enabled
                )
            }
        }
    }

    @Test
    fun sanitizeCodecs_recoversFromEmptyOrRemovedLegacyEntries() {
        @Suppress("UNCHECKED_CAST")
        val legacySetWithNull = setOf<PreferredCodec?>(null) as Set<PreferredCodec>
        val migrated = SipAccount(codec = null, enabledCodecs = legacySetWithNull).withSanitizedCodecs()

        assertEquals(DEFAULT_ENABLED_CODECS, migrated.enabledCodecs)
        assertEquals(null, migrated.codec)
        assertTrue(hasUniversalFallback(migrated.enabledCodecs))
    }

    private fun codecInfo(id: String, ready: Boolean) = CodecInfo(
        id = id,
        name = id,
        priority = if (ready) 140 else 0,
        isAvailable = ready,
        quality = CodecQuality.Fair,
        clockRate = 8000,
        channelCount = 1,
        frameLength = 20
    )
}
