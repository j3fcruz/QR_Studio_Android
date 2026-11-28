package com.patronhubdevs.qrstudio.domain.shield

import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

/** Writes DBL1 files exactly as docs/domain-blocklist-format.md describes, independently of the Python builder (which has its own cross-check fixture). */
internal object Dbl {
    class Rec(val host: String, val cats: Int, val srcs: Int = 1)

    fun cats(vararg c: ThreatCategory) = c.fold(0) { m, x -> m or (1 shl x.bit) }

    fun build(recs: List<Rec>, sources: List<String> = listOf("HaGeZi", "BlockListProject"), dataset: String = "Test list", version: String = "1", builtAtSec: Long = 1_795_000_000L): ByteArray {
        val sorted = recs.map { DomainHash.of(it.host) to it }.sortedWith { a, b -> java.lang.Long.compareUnsigned(a.first, b.first) }
        return assemble(sorted.map { it.first }, sorted.map { it.second.cats }, sorted.map { it.second.srcs }, sources, dataset, version, builtAtSec)
    }

    fun assemble(
        hashes: List<Long>, cats: List<Int>, srcs: List<Int>, sources: List<String> = listOf("HaGeZi", "BlockListProject"),
        dataset: String = "Test list", version: String = "1", builtAtSec: Long = 1_795_000_000L, formatVersion: Int = 1,
    ): ByteArray {
        val meta = (listOf("dataset=$dataset", "version=$version", "built=test", "builder=test", "format=1") + sources.mapIndexed { i, s -> "source.$i=$s" }).joinToString("\n", postfix = "\n").toByteArray()
        val n = hashes.size
        val hoff = 40 + meta.size; val aoff = hoff + 8 * n; val toff = aoff + 3 * n
        val bb = ByteBuffer.allocate(toff + 32).order(ByteOrder.BIG_ENDIAN)
        bb.put(DblFormat.MAGIC); bb.putShort(formatVersion.toShort()); bb.putShort(0); bb.putInt(n); bb.putInt(meta.size); bb.putLong(builtAtSec)
        bb.putInt(hoff); bb.putInt(aoff); bb.putInt(toff); bb.putInt(0)
        bb.put(meta)
        for (h in hashes) bb.putLong(h)
        for (i in 0 until n) { bb.put((cats[i] shr 8).toByte()); bb.put(cats[i].toByte()); bb.put(srcs[i].toByte()) }
        return refreshTrailer(bb.array())
    }

    /** Recomputes the SHA-256 trailer, so a deliberately inconsistent body is not caught by the checksum alone. */
    fun refreshTrailer(b: ByteArray): ByteArray {
        val body = b.size - 32
        MessageDigest.getInstance("SHA-256").digest(b.copyOf(body)).copyInto(b, body)
        return b
    }

    fun stream(b: ByteArray) = ByteArrayInputStream(b)
}
