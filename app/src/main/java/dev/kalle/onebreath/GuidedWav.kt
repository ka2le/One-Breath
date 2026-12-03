package dev.kalle.onebreath

import android.content.Context
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.File
import java.io.RandomAccessFile
import java.security.MessageDigest

/** Runs only on the service's IO dispatcher. Writes intact PCM and actual zero-filled gaps. */
internal object GuidedWav {
    private val assembly = Mutex()
    suspend fun create(context: Context, plan: String): File = assembly.withLock { createLocked(context, plan) }
    private suspend fun createLocked(context: Context, plan: String): File {
        val spans = GuidedMix.spans(plan)
        val directory = File(context.cacheDir, "guided-breath-v3").apply { mkdirs() }
        val hash = MessageDigest.getInstance("SHA-256").digest(plan.toByteArray()).joinToString("") { "%02x".format(it) }
        val output = File(directory, "$hash.wav")
        val expectedBytes = 44L + GuidedMix.FRAMES * 2
        if(output.isFile && output.length() == expectedBytes) return output
        val temporary = File(directory, "$hash.partial")
        try {
            RandomAccessFile(temporary, "rw").use { wav ->
                wav.setLength(0)
                fun number(value: Long, bytes: Int) { repeat(bytes) { wav.write((value shr (it * 8)).toInt() and 255) } }
                wav.writeBytes("RIFF"); number(expectedBytes - 8, 4); wav.writeBytes("WAVEfmt ")
                number(16, 4); number(1, 2); number(1, 2); number(GuidedMix.RATE.toLong(), 4)
                number(GuidedMix.RATE * 2L, 4); number(2, 2); number(16, 2)
                wav.writeBytes("data"); number(GuidedMix.FRAMES * 2, 4)
                val zeros = ByteArray(64 * 1024)
                var remaining = GuidedMix.FRAMES * 2
                while(remaining > 0) {
                    currentCoroutineContext().ensureActive()
                    val count = minOf(remaining, zeros.size.toLong()).toInt(); wav.write(zeros, 0, count); remaining -= count
                }
                for(span in spans) {
                    currentCoroutineContext().ensureActive()
                    context.assets.open("breath/${span.clip}.wav").use { source ->
                        // Sources have ordinary PCM WAV headers; scan chunks rather than assuming a header length.
                        fun readNumber(bytes: Int): Long { var n = 0L; repeat(bytes) { val b = source.read(); require(b >= 0); n = n or (b.toLong() shl (it * 8)) }; return n }
                        fun text(): String = ByteArray(4).also { bytes -> repeat(4) { val b = source.read(); require(b >= 0); bytes[it] = b.toByte() } }.decodeToString()
                        require(text() == "RIFF"); readNumber(4)
                        require(text() == "WAVE")
                        while(true) {
                            val chunk = text(); val size = readNumber(4)
                            if(chunk == "data") {
                                require(size == span.frames * 2)
                                wav.seek(44 + span.start * 2)
                                var count = size
                                val buffer = ByteArray(32 * 1024)
                                while(count > 0) {
                                    currentCoroutineContext().ensureActive()
                                    val n = source.read(buffer, 0, minOf(count, buffer.size.toLong()).toInt()); require(n > 0)
                                    wav.write(buffer, 0, n); count -= n
                                }
                                break
                            }
                            require(size in 0..1_000_000)
                            var skip = size + size % 2
                            while(skip > 0) { val n = source.skip(skip); require(n > 0); skip -= n }
                        }
                    }
                }
                require(wav.length() == expectedBytes)
            }
            currentCoroutineContext().ensureActive()
            check(temporary.renameTo(output))
            directory.listFiles()?.filter { it != output }?.forEach { it.delete() }
            return output
        } finally { temporary.delete() }
    }
}
