package mx.ipn.upiicsa.connect.desktop.adapters.transport

import mx.ipn.upiicsa.connect.desktop.adapters.audio.JnaOpusDecoderFactory
import mx.ipn.upiicsa.connect.desktop.adapters.process.SystemProcessRunner
import mx.ipn.upiicsa.connect.desktop.adapters.simulation.DummyPhoneEventStreamAdapter
import mx.ipn.upiicsa.connect.desktop.adapters.transport.lan.LanServiceAdvertiser
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.AdbDeviceBridge
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.SocketPhoneEventStreamAdapter
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.TcpLinkSession
import mx.ipn.upiicsa.connect.desktop.adapters.transport.tcp.TcpLinkTransportAdapter
import mx.ipn.upiicsa.connect.desktop.ports.outbound.DeviceTransportOutboundPort
import mx.ipn.upiicsa.connect.desktop.ports.outbound.PhoneEventStreamOutboundPort
import mx.ipn.upiicsa.connect.shared.link.UpiicsaLinkDefaults
import mx.ipn.upiicsa.connect.shared.protocol.RustCoreBridgeContract

/**
 * Fábrica del par transporte / flujo de eventos del teléfono (simulado o real por USB y Wi-Fi).
 */
object LinkPortsFactory {

    /**
     * Construye el par transporte / flujo de eventos del teléfono según el modo de enlace elegido.
     */
    fun create(
        linkMode: DesktopLinkMode,
        rustCore: RustCoreBridgeContract,
        wifiAllowed: Boolean = false,
        h264Supported: () -> Boolean = { false }
    ): Pair<DeviceTransportOutboundPort, PhoneEventStreamOutboundPort> = when (linkMode) {
        // [DECISIÓN TÉCNICA]: El simulador sigue siendo el modo por omisión hasta validar el enlace real con dispositivos físicos.
        DesktopLinkMode.SIMULATED -> MultiChannelTransportAdapter(rustCore) to DummyPhoneEventStreamAdapter()
        DesktopLinkMode.REAL_TCP -> {
            val session = TcpLinkSession(rustCore, lanPort = UpiicsaLinkDefaults.LAN_TCP_PORT.takeIf { wifiAllowed })
            if (wifiAllowed) {
                session.listenLan()?.let { port -> LanServiceAdvertiser.start(port)?.let { advertiser -> Runtime.getRuntime().addShutdownHook(Thread(advertiser::close)) } }
            }
            TcpLinkTransportAdapter(session, AdbDeviceBridge(SystemProcessRunner())) to SocketPhoneEventStreamAdapter(
                session,
                opusDecoders = JnaOpusDecoderFactory.takeIf { it.isAvailable },
                h264Supported = h264Supported
            )
        }
    }
}
