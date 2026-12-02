package mx.ipn.upiicsa.connect.android.viewmodel

import mx.ipn.upiicsa.connect.android.model.LanDesktop
import mx.ipn.upiicsa.connect.shared.model.TransportType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pruebas JVM de la regla de confirmación del PIN por Wi-Fi y del descriptor de ordenadores encontrados en la red.
 */
class WifiPairingStateTest {

    /**
     * Verifica que por Wi-Fi los datos del usuario esperen la confirmación de ambos equipos y que por USB no.
     */
    @Test
    fun wifiExigeConfirmacionDeAmbosEquipos() {
        assertTrue(AndroidConnectionUiState(requiresPinConfirmation = false).userDataAllowed)
        assertFalse(AndroidConnectionUiState(requiresPinConfirmation = true, pairingConfirmedHere = true).userDataAllowed)
        assertTrue(
            AndroidConnectionUiState(requiresPinConfirmation = true, pairingConfirmedHere = true, pairingConfirmedByDesktop = true).userDataAllowed
        )
    }

    /**
     * Verifica el descriptor de un ordenador anunciado por DNS-SD.
     */
    @Test
    fun descriptorDeOrdenadorEnLaRed() {
        val descriptor = LanDesktop("UPIICSA-Connect (pc-lab)", "192.168.1.20", 47801).toDescriptor()
        assertEquals("lan:192.168.1.20:47801", descriptor.deviceId)
        assertEquals(listOf(TransportType.WIFI_LAN), descriptor.availableTransports)
    }
}
