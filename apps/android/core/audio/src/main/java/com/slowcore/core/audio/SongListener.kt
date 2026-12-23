package com.slowcore.core.audio

import android.content.Context
import android.media.MediaExtractor
import android.net.Uri
import android.util.Log
import java.io.DataInputStream
import java.io.DataOutputStream

/** N7.5: decodifica uma música aos pedaços e a entrega ao [SongEar]. */
object SongListener {
    /** null se foi cancelado, se o arquivo não abre ou se não há música nele. */
    fun listen(context: Context, uri: Uri, isCancelled: () -> Boolean = { false }): SongMap? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, uri, null)
            var ear: SongEar? = null
            var rate = 0
            var channels = 0
            val done = AudioDecoder.decode(extractor, { samples, count, nowChannels, nowRate ->
                if (ear == null || nowChannels != channels || nowRate != rate) {
                    // o formato só muda antes do primeiro pedaço
                    channels = nowChannels
                    rate = nowRate
                    ear = SongEar(rate, channels)
                }
                ear!!.add(samples, count)
            }, isCancelled)
            if (done) ear?.result(isCancelled) else null
        } catch (e: Exception) {
            Log.w("SlowCoreEar", "não deu para ouvir a música: ${e.javaClass.simpleName}")
            null
        } finally {
            extractor.release()
        }
    }
}

/** Guarda e lê um [SongMap]; muda de [VERSION] quando a escuta muda. */
object SongMapFile {
    private const val VERSION = 1

    fun write(map: SongMap, out: DataOutputStream) = with(out) {
        writeInt(VERSION)
        writeDouble(map.seconds)
        writeDouble(map.bpm)
        writeInt(map.beats.size)
        map.beats.forEach(::writeDouble)
        writeInt(map.hits.size)
        for (h in map.hits) {
            writeDouble(h.at)
            writeByte(h.kind)
            writeDouble(h.strength)
        }
        writeInt(map.parts.size)
        for (p in map.parts) for (v in doubleArrayOf(p.from, p.to, p.loud, p.rough, p.density, p.bass)) writeDouble(v)
        writeInt(map.drops.size)
        for (d in map.drops) {
            writeDouble(d.at)
            writeDouble(d.strength)
        }
        for (curve in listOf(map.force, map.low, map.tone)) {
            writeInt(curve.size)
            curve.forEach(::writeByte)
        }
    }

    /** null se foi escrito por outra versão. */
    fun read(from: DataInputStream): SongMap? = with(from) {
        if (readInt() != VERSION) return null
        val seconds = readDouble()
        val bpm = readDouble()
        SongMap(
            seconds, bpm,
            beats = DoubleArray(readInt()) { readDouble() },
            hits = List(readInt()) { SongMap.Hit(readDouble(), readByte().toInt(), readDouble()) },
            parts = List(readInt()) { SongMap.Part(readDouble(), readDouble(), readDouble(), readDouble(), readDouble(), readDouble()) },
            drops = List(readInt()) { SongMap.Drop(readDouble(), readDouble()) },
            force = curve(), low = curve(), tone = curve(),
        )
    }

    private fun DataInputStream.curve() = IntArray(readInt()) { readByte().toInt() }
}
