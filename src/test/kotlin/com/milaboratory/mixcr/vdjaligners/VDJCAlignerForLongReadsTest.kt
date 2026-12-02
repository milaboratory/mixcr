package com.milaboratory.mixcr.vdjaligners

import com.milaboratory.core.io.sequence.SingleReadImpl
import com.milaboratory.core.sequence.NSequenceWithQuality
import com.milaboratory.core.sequence.NucleotideSequence
import com.milaboratory.mixcr.basictypes.SequenceHistory
import com.milaboratory.mixcr.basictypes.VDJCAlignments
import com.milaboratory.mixcr.presets.Presets
import io.kotest.assertions.assertSoftly
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.repseq.core.Chains
import io.repseq.core.GeneFeature
import io.repseq.core.GeneVariantName
import io.repseq.core.VDJCLibraryRegistry
import org.junit.Test
import kotlin.random.Random

class VDJCAlignerForLongReadsTest {
    private val library = VDJCLibraryRegistry.getDefaultLibrary("hs")
    private val v = library[GeneVariantName("IGHV3-23*00")]
    private val d = library[GeneVariantName("IGHD3-10*00")]
    private val j = library[GeneVariantName("IGHJ4*00")]
    private val c = library[GeneVariantName("IGHM*00")]

    private val parameters = Presets.MiXCRBundleResolver.resolvePreset("generic-ont").align!!.parameters
        .clone()
        .setSaveOriginalSequence(true)

    private val windowSize = parameters.longReadsParameters.windowSize

    private val n1 = NucleotideSequence("GGGAC")
    private val n2 = NucleotideSequence("CCTA")

    // Germline transcript: V (from the 5' UTR) + N + D + N + J + C exon 1
    private val transcript = concatenate(
        v.getFeature(GeneFeature.VTranscript)!!, n1, d.getFeature(GeneFeature.DRegion)!!, n2,
        j.getFeature(GeneFeature.JRegion)!!, c.getFeature(GeneFeature.CExon1)!!
    )

    private val cdr3 = concatenate(
        v.getFeature(GeneFeature.GermlineVCDR3Part)!!, n1, d.getFeature(GeneFeature.DRegion)!!, n2,
        j.getFeature(GeneFeature.GermlineJCDR3Part)!!
    )

    // Random flanks of unequal length make the read longer than a window, and put the transcript in a
    // window that starts inside the read on the forward strand and ends inside it on the reverse strand
    private val read = Random(42).let { random ->
        concatenate(randomSequence(random, windowSize * 4 / 3), transcript, randomSequence(random, windowSize * 2 / 3))
    }

    @Test
    fun `forward read longer than a window`() {
        check(read, isReverseComplement = false)
    }

    @Test
    fun `reverse complement read longer than a window`() {
        check(read.reverseComplement, isReverseComplement = true)
    }

    private fun check(input: NucleotideSequence, isReverseComplement: Boolean) {
        (input.size() > windowSize) shouldBe true
        val alignments = align(input).shouldNotBeNull()
        val history = alignments.getHistory(0).shouldBeInstanceOf<SequenceHistory.RawSequence>()

        assertSoftly {
            alignments.getTarget(0).sequence shouldBe read
            alignments.getFeature(GeneFeature.CDR3)?.sequence shouldBe cdr3
            alignments.getFeature(GeneFeature.FR1)?.sequence shouldBe v.getFeature(GeneFeature.FR1)
            alignments.getFeature(GeneFeature.FR4)?.sequence shouldBe j.getFeature(GeneFeature.FR4)
            alignments.getFeature(GeneFeature.CExon1)?.sequence shouldBe c.getFeature(GeneFeature.CExon1)

            history.index.isReverseComplement shouldBe isReverseComplement
            history.length shouldBe input.size()
            alignments.getOriginalSequences()?.single()?.get(0)?.sequence shouldBe input
        }
    }

    private fun align(input: NucleotideSequence): VDJCAlignments? {
        val aligner = VDJCAligner.createAligner(parameters, VDJCAligner.ReadsCount.ONE, false)
        aligner.shouldBeInstanceOf<VDJCAlignerForLongReads>()
        for (gene in library.getPrimaryGenes(Chains.IGH))
            if (parameters.containsRequiredFeature(gene))
                aligner.addGene(gene)
        val read = SingleReadImpl(0, NSequenceWithQuality(input), "read")
        return aligner.process(read.toTuple(1.0), read)
    }

    private fun randomSequence(random: Random, length: Int) =
        NucleotideSequence(String(CharArray(length) { "ACGT"[random.nextInt(4)] }))

    private fun concatenate(vararg parts: NucleotideSequence) = parts.reduce { a, b -> a.concatenate(b) }
}
