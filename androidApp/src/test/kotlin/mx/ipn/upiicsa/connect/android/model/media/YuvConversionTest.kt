package mx.ipn.upiicsa.connect.android.model.media

import java.nio.ByteBuffer
import kotlin.test.Test
import kotlin.test.assertContentEquals

/**
 * Pruebas JVM de la conversión YUV_420_888 -> NV21 usada antes de comprimir los cuadros de la cámara.
 */
class YuvConversionTest {

    /**
     * Verifica planos con relleno de fila (rowStride > ancho) y crominancia intercalada (pixelStride = 2).
     */
    @Test
    fun convierteConPasosDeFilaYPixel() {
        val y = ByteBuffer.wrap(byteArrayOf(1, 2, 3, 4, 0, 0, 5, 6, 7, 8, 0, 0))
        val u = ByteBuffer.wrap(byteArrayOf(10, 99, 11))
        val v = ByteBuffer.wrap(byteArrayOf(20, 99, 21))
        val nv21 = YuvConversion.toNv21(
            width = 4,
            height = 2,
            planes = listOf(
                YuvConversion.Plane(y, rowStride = 6, pixelStride = 1),
                YuvConversion.Plane(u, rowStride = 4, pixelStride = 2),
                YuvConversion.Plane(v, rowStride = 4, pixelStride = 2)
            )
        )
        assertContentEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 20, 10, 21, 11), nv21)
    }
}
