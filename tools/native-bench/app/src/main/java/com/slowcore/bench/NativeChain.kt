package com.slowcore.bench

import java.nio.ByteBuffer

/** Ponte JNI da bancada (bench_jni.cpp). */
object NativeChain {
    init { System.loadLibrary("slowcore_bench") }

    @JvmStatic external fun benchBlocks(
        src: FloatArray, sampleRate: Float, rate: Float, irSeconds: Float, partition: Int,
        naiveFft: Boolean, reverb: Boolean, textures: Boolean, ftz: Boolean, block: Int, totalBlocks: Int,
    ): DoubleArray

    @JvmStatic external fun createStream(sampleRate: Float, rate: Float, irSeconds: Float, partition: Int, reverb: Boolean, textures: Boolean): Long
    @JvmStatic external fun releaseStream(handle: Long)
    @JvmStatic external fun setStreamRate(handle: Long, rate: Float)
    @JvmStatic external fun resetStream(handle: Long)
    @JvmStatic external fun processStream(handle: Long, input: ByteBuffer, inPos: Int, inBytes: Int, output: ByteBuffer, outCapacity: Int, ftz: Boolean): Int
}
