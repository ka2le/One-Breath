package dev.kalle.onebreath

import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MeditationAudioTest {
    private val first = ChimeEvent.entries.associateWith { 0 }
    private fun sample(sound: ChimeSound) =
        if(sound == ChimeSound.OFF) byteArrayOf() else byteArrayOf(sound.ordinal.toByte(), 0)

    @Test fun rotatedTimerIncludesSilenceAndOnlyEndAtCompletion() = runBlocking {
        val configuration = MeditationConfiguration(1,10,mapOf(
            ChimeEvent.START to ChimeCue(ChimeSound.CHIME),
            ChimeEvent.INTERVAL to ChimeCue(listOf(ChimeStep(ChimeSound.GONG),
                ChimeStep(vibration = ChimeVibration.SINGLE), ChimeStep(ChimeSound.WOOD))),
            ChimeEvent.END to ChimeCue(ChimeSound.DOUBLE))).normalized()
        val out = ByteArrayOutputStream()
        MeditationAudio(configuration, null, first + (ChimeEvent.INTERVAL to 2))
            .render(out, ::sample) { _,_ -> error("Unexpected narration") }
        val wav = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(BELL_RATE, wav.getInt(24))
        assertEquals(60 * BELL_RATE * 2 + 2, wav.getInt(40))
        assertEquals(wav.capacity() - 8, wav.getInt(4))
        val expected = listOf(ChimeSound.CHIME,ChimeSound.WOOD,ChimeSound.GONG,ChimeSound.OFF,
            ChimeSound.WOOD,ChimeSound.GONG,ChimeSound.DOUBLE)
        expected.forEachIndexed { index, sound ->
            assertEquals(sound.ordinal, wav.getShort(44 + index * 10 * BELL_RATE * 2).toInt())
        }
        assertEquals(0, wav.getShort(46).toInt())
    }

    @Test fun longCuesStopAtNextEventAndSilentEndingAddsNoTail() = runBlocking {
        val config = MeditationConfiguration(1,5,ChimeEvent.entries.associateWith {
            ChimeCue(if(it == ChimeEvent.START) ChimeSound.GONG else ChimeSound.OFF)
        }).normalized()
        val out = ByteArrayOutputStream()
        MeditationAudio(config,null,first).render(out, { if(it == ChimeSound.GONG)
            ByteArray(BELL_RATE * 64) { 1 } else byteArrayOf() }) { _,_ -> error("Unexpected narration") }
        val wav = out.toByteArray()
        assertEquals(44 + BELL_RATE * 120,wav.size)
        assertEquals(1,wav[43 + BELL_RATE * 10].toInt())
        assertEquals(0,wav[44 + BELL_RATE * 10].toInt())
    }

    @Test fun guidedBoundariesSurroundTheEntireChosenPractice() = runBlocking {
        val config = guidedConfiguration(GuidedMeditations.together).copy(guidedPauseSeconds = 12).normalized()
        val plan = GuidedPlan.choose(config)!!
        val out = ByteArrayOutputStream()
        MeditationAudio(config,plan,first).render(out, ::sample) { timeline,wav ->
            assertEquals(GuidedPlan.resolve(plan),timeline)
            assertEquals(48, out.size())
            wav.silence(timeline.frames)
        }
        val wav = ByteBuffer.wrap(out.toByteArray()).order(ByteOrder.LITTLE_ENDIAN)
        assertEquals(GuidedMix.RATE, wav.getInt(24))
        assertEquals(8 + GuidedPlan.resolve(plan).frames * 2, wav.getInt(40).toLong())
        assertEquals(wav.capacity() - 44, wav.getInt(40))
        assertEquals(ChimeSound.DOUBLE.ordinal, wav.getShort(44).toInt())
        assertEquals(wav.getShort(44), wav.getShort(wav.capacity() - 2))
    }

    @Test fun recordedEndingsMeetTheDoubleBellAtTheLastFrame() = runBlocking {
        val main = listOf(File("src/main"), File("app/src/main")).first { it.isDirectory }
        val bell = main.resolve("res/raw/completion.wav").readBytes().let { it.copyOfRange(44, it.size) }
        val recordings = with(GuidedMeditations) { listOf(first, bodyScan, glenBreath, glenBodyScan) + additions }
        for (recording in recordings) {
            val full = Guidance.full(recording.id)
            for (count in listOf(full - 1, full)) {
                val config = guidedConfiguration(recording).copy(guidanceSections = count, guidedPauseSeconds = 0)
                val plan = GuidedPreview(42).plan(config)!!
                val timeline = GuidedPlan.resolve(plan)
                val output = ByteArrayOutputStream(44 + timeline.frames.toInt() * 2 + bell.size * 4)
                MeditationAudio(config, plan, first).render(output, { bell }) { audio, stream ->
                    GuidedWav.writePcm(audio, stream) { main.resolve("assets/$it").inputStream() }
                }
                val wav = output.toByteArray()
                val last = timeline.spans.last()
                val end = 44 + bell.size * 2 + (last.start + last.frames).toInt() * 2
                assertEquals(end + bell.size * 2, wav.size)
                assertArrayEquals(wav.copyOfRange(44, 44 + bell.size * 2), wav.copyOfRange(end, wav.size))
                assertEquals(wav.size - 44, ByteBuffer.wrap(wav).order(ByteOrder.LITTLE_ENDIAN).getInt(40))
            }
        }
    }
}
