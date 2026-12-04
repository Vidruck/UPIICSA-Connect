package mx.ipn.upiicsa.connect.android.model.media

import java.nio.ByteBuffer

/**
 * Conversión pura (probada en la JVM) de un cuadro YUV_420_888 con pasos de fila y de píxel arbitrarios a NV21.
 */
object YuvConversion {

    /**
     * Plano Y, U o V tal como lo entrega `Image.Plane`.
     */
    class Plane(val buffer: ByteBuffer, val rowStride: Int, val pixelStride: Int)

    /**
     * Tamaño en bytes necesario para representar un cuadro NV21 de `width`×`height`.
     */
    fun nv21Size(width: Int, height: Int): Int =
        width * height + 2 * ((width + 1) / 2) * ((height + 1) / 2)

    /**
     * Copia Y completo y después intercala V y U (orden NV21) submuestreados 2×2 en un arreglo nuevo.
     */
    fun toNv21(width: Int, height: Int, planes: List<Plane>): ByteArray =
        toNv21(width, height, planes, ByteArray(nv21Size(width, height)))

    /**
     * Copia Y completo y después intercala V y U (orden NV21) reutilizando `out` si tiene capacidad suficiente.
     */
    fun toNv21(width: Int, height: Int, planes: List<Plane>, out: ByteArray): ByteArray {
        val needed = nv21Size(width, height)
        val target = if (out.size >= needed) out else ByteArray(needed)
        val y = planes[0]
        var position = 0
        for (row in 0 until height) {
            val rowStart = row * y.rowStride
            for (col in 0 until width) {
                target[position++] = y.buffer.get(rowStart + col * y.pixelStride)
            }
        }
        val u = planes[1]
        val v = planes[2]
        for (row in 0 until (height + 1) / 2) {
            for (col in 0 until (width + 1) / 2) {
                target[position++] = v.buffer.get(row * v.rowStride + col * v.pixelStride)
                target[position++] = u.buffer.get(row * u.rowStride + col * u.pixelStride)
            }
        }
        return target
    }
}
