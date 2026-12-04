package mx.ipn.upiicsa.connect.android.model.media

import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Regresión del bug B-14 (monitor con solo una franja dibujada): agrupación de rebanadas en cuadros completos.
 */
class AccessUnitAssemblerTest {

    private fun nal(vararg bytes: Int) = byteArrayOf(0, 0, 0, 1) + bytes.map { it.toByte() }.toByteArray()

    /**
     * SPS+PPS forman la configuración; las rebanadas de un cuadro se entregan juntas al empezar el siguiente.
     */
    @Test
    fun agrupaRebanadasPorCuadro() {
        val assembler = AccessUnitAssembler()
        assertNull(assembler.add(nal(0x67, 1)))
        assertNull(assembler.add(nal(0x68, 2)))
        val config = assembler.add(nal(0x65, 0x80, 3))
        assertEquals(true, config?.second)
        assertContentEquals(nal(0x67, 1) + nal(0x68, 2), config?.first)
        assertNull(assembler.add(nal(0x65, 0x40, 4)), "Segunda rebanada del mismo cuadro")
        val frame = assembler.add(nal(0x41, 0x80, 5))
        assertEquals(false, frame?.second)
        assertContentEquals(nal(0x65, 0x80, 3) + nal(0x65, 0x40, 4), frame?.first)
    }

    /**
     * Regresión P0: `reset()` y el límite `maxBufferedBytes` descartan fragmentos parciales para evitar fugas de memoria.
     */
    @Test
    fun resetYLimiteDeBuferDescartanFragmentos() {
        val assembler = AccessUnitAssembler(maxBufferedBytes = 12)
        assertNull(assembler.add(nal(0x65, 0x80, 1, 2)))
        assembler.reset()
        assertNull(assembler.add(nal(0x67, 9)))
        val config = assembler.add(nal(0x65, 0x80, 3))
        assertEquals(true, config?.second)
        assertContentEquals(nal(0x67, 9), config?.first)

        assertNull(assembler.add(nal(0x65, 0x40, 1, 2, 3, 4, 5, 6, 7, 8, 9)))
        assertNull(assembler.add(nal(0x41, 0x80, 7)))
    }
}
