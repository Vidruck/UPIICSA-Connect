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
}
