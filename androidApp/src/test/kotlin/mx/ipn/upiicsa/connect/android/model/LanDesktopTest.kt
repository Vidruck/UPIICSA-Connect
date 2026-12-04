package mx.ipn.upiicsa.connect.android.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/**
 * Regresión del bug B-06: dirección manual del ordenador para Wi-Fi entre subredes.
 */
class LanDesktopTest {

    /**
     * Verifica IP sola, IP con puerto y entradas inválidas.
     */
    @Test
    fun interpretaDireccionManual() {
        assertEquals(LanDesktop("Ordenador 25.12.11.8", "25.12.11.8", 47801), LanDesktop.parseManual("25.12.11.8", 47801))
        assertEquals(LanDesktop("Ordenador 10.0.0.5", "10.0.0.5", 5000), LanDesktop.parseManual(" 10.0.0.5:5000 ", 47801))
        assertNull(LanDesktop.parseManual("10.0.0.5:99999", 47801))
        assertNull(LanDesktop.parseManual("rm -rf /", 47801))
        assertNull(LanDesktop.parseManual("", 47801))
    }
}
