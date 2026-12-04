package mx.ipn.upiicsa.connect.shared.protocol

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pruebas del separador de unidades NAL H.264.
 */
class AnnexBSplitterTest {

    /**
     * Verifica unidades partidas entre lecturas y códigos de inicio de 3 y 4 bytes.
     */
    @Test
    fun separaUnidadesNalEntreLecturas() {
        val splitter = AnnexBSplitter()
        val first = splitter.feed(byteArrayOf(0, 0, 0, 1, 0x67, 1, 2, 0, 0))
        assertTrue(first.isEmpty())
        val second = splitter.feed(byteArrayOf(1, 0x68, 3, 0, 0, 0, 1, 0x65, 9))
        assertEquals(2, second.size)
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x67, 1, 2), second[0])
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x68, 3), second[1])
        val third = splitter.feed(byteArrayOf(0, 0, 0, 1, 0x41))
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x65, 9), third.single())
    }

    /**
     * Regresión P1: códigos partidos en 1 byte por lectura, cuadros múltiples y descarte al superar `maxBufferedBytes`.
     */
    @Test
    fun soportaLecturasByteAByteYReinicioPorLimite() {
        val splitter = AnnexBSplitter(maxBufferedBytes = 10)
        val stream = byteArrayOf(0, 0, 0, 1, 0x67, 5, 6, 0, 0, 1, 0x68, 7, 0, 0, 0, 1)
        val emitted = mutableListOf<ByteArray>()
        for (byte in stream) {
            emitted += splitter.feed(byteArrayOf(byte))
        }
        assertEquals(2, emitted.size)
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x67, 5, 6), emitted[0])
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x68, 7), emitted[1])

        val discarded = splitter.feed(ByteArray(16) { 0x42 })
        assertTrue(discarded.isEmpty())
        val recovered = splitter.feed(byteArrayOf(0, 0, 0, 1, 0x65, 3, 0, 0, 0, 1))
        assertContentEquals(byteArrayOf(0, 0, 0, 1, 0x65, 3), recovered.single())
    }
}
