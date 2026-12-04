use crate::transport::ServiceChannel;

/// Longitud máxima en bytes de un texto codificado dentro de un mensaje (prefijo u16).
pub const MAX_TEXT_BYTES: usize = u16::MAX as usize;

/// Longitud máxima de un bloque binario (audio o video) dentro de un mensaje; coincide con el límite de la trama.
pub const MAX_BLOB_BYTES: usize = 4 * 1024 * 1024;

/// Versión del formato de mensajes; viaja en `HandshakeHello` y ambos extremos deben coincidir para continuar.
pub const PROTOCOL_VERSION: u16 = 3;

/// Origen de un contenido sincronizado entre el ordenador y el teléfono.
#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ContentOrigin {
    Desktop = 1,
    Mobile = 2,
}

/// Dirección en la que se inició la solicitud de enlace.
#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum LinkDirection {
    DesktopToMobile = 1,
    MobileToDesktop = 2,
}

/// Flujo de audio al que pertenece un bloque PCM.
#[repr(u8)]
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum AudioStreamKind {
    MusicMode = 1,
    Microphone = 2,
}

/// Mensajes de aplicación tipados que viajan dentro de la carga útil de una `UpiicsaFrame`.
#[derive(Debug, Clone, PartialEq)]
pub enum ChannelMessage {
    NotificationReply {
        notification_id: String,
        reply_text: String,
    },
    NotificationMarkRead {
        notification_id: String,
    },
    NotificationDismiss {
        notification_id: String,
    },
    NotificationPosted {
        notification_id: String,
        app_name: String,
        package_name: String,
        sender_title: String,
        message_body: String,
        supports_inline_reply: bool,
    },
    ClipboardText {
        origin: ContentOrigin,
        text: String,
    },
    CameraMicCommand {
        camera_enabled: bool,
        microphone_enabled: bool,
        use_back_camera: bool,
    },
    MusicModeCommand {
        enabled: bool,
        gain_milli: u16,
    },
    HandshakeHello {
        direction: LinkDirection,
        device_name: String,
        pairing_pin: u32,
        protocol_version: u16,
    },
    Heartbeat {
        timestamp_ms: u64,
    },
    AudioPcmChunk {
        stream: AudioStreamKind,
        sequence: u32,
        sample_rate_hz: u32,
        channels: u8,
        pcm: Vec<u8>,
    },
    VideoFrame {
        sequence: u32,
        width: u16,
        height: u16,
        jpeg: Vec<u8>,
    },
    PairingCommit {
        commitment: Vec<u8>,
    },
    PairingKey {
        public_key: Vec<u8>,
        nonce: Vec<u8>,
    },
    PairingConfirm {
        confirmed: bool,
    },
    CodecSupport {
        h264: bool,
        opus: bool,
    },
    DisplayCommand {
        enabled: bool,
        width: u16,
        height: u16,
        fps: u8,
        touch_return: bool,
    },
    DisplayVideoChunk {
        sequence: u32,
        width: u16,
        height: u16,
        data: Vec<u8>,
    },
    TouchInput {
        action: u8,
        x_ten_thousandths: u16,
        y_ten_thousandths: u16,
    },
    EncodedVideoFrame {
        sequence: u32,
        key_frame: bool,
        rotation_degrees: u16,
        width: u16,
        height: u16,
        data: Vec<u8>,
    },
    EncodedAudioChunk {
        stream: AudioStreamKind,
        sequence: u32,
        sample_rate_hz: u32,
        channels: u8,
        data: Vec<u8>,
    },
    Sealed {
        ciphertext: Vec<u8>,
    },
    IdentityProof {
        device_id: String,
        device_name: String,
        public_key: Vec<u8>,
        signature: Vec<u8>,
    },
}

/// Errores de codificación o decodificación de mensajes de aplicación.
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ProtocolError {
    EmptyPayload,
    UnknownTag,
    Truncated,
    TextTooLong,
    InvalidUtf8,
    InvalidEnumValue,
    TrailingBytes,
}

/// Etiquetas binarias de cada tipo de mensaje (primer byte de la carga útil).
mod tag {
    pub const NOTIFICATION_REPLY: u8 = 0x10;
    pub const NOTIFICATION_MARK_READ: u8 = 0x11;
    pub const NOTIFICATION_DISMISS: u8 = 0x12;
    pub const NOTIFICATION_POSTED: u8 = 0x13;
    pub const CLIPBOARD_TEXT: u8 = 0x20;
    pub const CAMERA_MIC_COMMAND: u8 = 0x30;
    pub const VIDEO_FRAME: u8 = 0x31;
    pub const ENCODED_VIDEO_FRAME: u8 = 0x32;
    pub const DISPLAY_VIDEO_CHUNK: u8 = 0x33;
    pub const DISPLAY_COMMAND: u8 = 0x34;
    pub const TOUCH_INPUT: u8 = 0x70;
    pub const MUSIC_MODE_COMMAND: u8 = 0x40;
    pub const AUDIO_PCM_CHUNK: u8 = 0x41;
    pub const ENCODED_AUDIO_CHUNK: u8 = 0x42;
    pub const HANDSHAKE_HELLO: u8 = 0x50;
    pub const PAIRING_COMMIT: u8 = 0x51;
    pub const PAIRING_KEY: u8 = 0x52;
    pub const PAIRING_CONFIRM: u8 = 0x53;
    pub const CODEC_SUPPORT: u8 = 0x54;
    pub const IDENTITY_PROOF: u8 = 0x55;
    pub const SEALED: u8 = 0x7F;
    pub const HEARTBEAT: u8 = 0x60;
}

impl ChannelMessage {
    /// Indica el canal lógico por el que debe viajar el mensaje.
    pub fn channel(&self) -> ServiceChannel {
        match self {
            Self::NotificationReply { .. }
            | Self::NotificationMarkRead { .. }
            | Self::NotificationDismiss { .. }
            | Self::NotificationPosted { .. } => ServiceChannel::NotificationResolution,
            Self::ClipboardText { .. } => ServiceChannel::ClipboardSync,
            Self::CameraMicCommand { .. }
            | Self::VideoFrame { .. }
            | Self::EncodedVideoFrame { .. } => ServiceChannel::WebcamMicStream,
            Self::MusicModeCommand { .. } => ServiceChannel::MusicModeAudio,
            Self::DisplayCommand { .. }
            | Self::DisplayVideoChunk { .. }
            | Self::TouchInput { .. } => ServiceChannel::SecondaryDisplayVideo,
            Self::AudioPcmChunk { stream, .. } | Self::EncodedAudioChunk { stream, .. } => {
                match stream {
                    AudioStreamKind::MusicMode => ServiceChannel::MusicModeAudio,
                    AudioStreamKind::Microphone => ServiceChannel::WebcamMicStream,
                }
            }
            Self::HandshakeHello { .. }
            | Self::Heartbeat { .. }
            | Self::PairingCommit { .. }
            | Self::PairingKey { .. }
            | Self::PairingConfirm { .. }
            | Self::CodecSupport { .. }
            | Self::IdentityProof { .. }
            | Self::Sealed { .. } => ServiceChannel::SessionControl,
        }
    }

    /// Codifica el mensaje en formato binario etiquetado con textos prefijados por longitud u16 big-endian.
    pub fn encode(&self) -> Result<Vec<u8>, ProtocolError> {
        let mut out = Vec::with_capacity(32);
        match self {
            Self::NotificationReply {
                notification_id,
                reply_text,
            } => {
                out.push(tag::NOTIFICATION_REPLY);
                write_text(&mut out, notification_id)?;
                write_text(&mut out, reply_text)?;
            }
            Self::NotificationMarkRead { notification_id } => {
                out.push(tag::NOTIFICATION_MARK_READ);
                write_text(&mut out, notification_id)?;
            }
            Self::NotificationDismiss { notification_id } => {
                out.push(tag::NOTIFICATION_DISMISS);
                write_text(&mut out, notification_id)?;
            }
            Self::NotificationPosted {
                notification_id,
                app_name,
                package_name,
                sender_title,
                message_body,
                supports_inline_reply,
            } => {
                out.push(tag::NOTIFICATION_POSTED);
                write_text(&mut out, notification_id)?;
                write_text(&mut out, app_name)?;
                write_text(&mut out, package_name)?;
                write_text(&mut out, sender_title)?;
                write_text(&mut out, message_body)?;
                out.push(u8::from(*supports_inline_reply));
            }
            Self::ClipboardText { origin, text } => {
                out.push(tag::CLIPBOARD_TEXT);
                out.push(*origin as u8);
                write_text(&mut out, text)?;
            }
            Self::CameraMicCommand {
                camera_enabled,
                microphone_enabled,
                use_back_camera,
            } => {
                out.push(tag::CAMERA_MIC_COMMAND);
                out.push(u8::from(*camera_enabled));
                out.push(u8::from(*microphone_enabled));
                out.push(u8::from(*use_back_camera));
            }
            Self::MusicModeCommand {
                enabled,
                gain_milli,
            } => {
                out.push(tag::MUSIC_MODE_COMMAND);
                out.push(u8::from(*enabled));
                out.extend_from_slice(&gain_milli.to_be_bytes());
            }
            Self::HandshakeHello {
                direction,
                device_name,
                pairing_pin,
                protocol_version,
            } => {
                out.push(tag::HANDSHAKE_HELLO);
                out.push(*direction as u8);
                write_text(&mut out, device_name)?;
                out.extend_from_slice(&pairing_pin.to_be_bytes());
                out.extend_from_slice(&protocol_version.to_be_bytes());
            }
            Self::Heartbeat { timestamp_ms } => {
                out.push(tag::HEARTBEAT);
                out.extend_from_slice(&timestamp_ms.to_be_bytes());
            }
            Self::AudioPcmChunk {
                stream,
                sequence,
                sample_rate_hz,
                channels,
                pcm,
            } => {
                out.reserve(pcm.len() + 16);
                out.push(tag::AUDIO_PCM_CHUNK);
                out.push(*stream as u8);
                out.extend_from_slice(&sequence.to_be_bytes());
                out.extend_from_slice(&sample_rate_hz.to_be_bytes());
                out.push(*channels);
                write_blob(&mut out, pcm)?;
            }
            Self::VideoFrame {
                sequence,
                width,
                height,
                jpeg,
            } => {
                out.reserve(jpeg.len() + 16);
                out.push(tag::VIDEO_FRAME);
                out.extend_from_slice(&sequence.to_be_bytes());
                out.extend_from_slice(&width.to_be_bytes());
                out.extend_from_slice(&height.to_be_bytes());
                write_blob(&mut out, jpeg)?;
            }
            Self::PairingCommit { commitment } => {
                out.push(tag::PAIRING_COMMIT);
                write_blob(&mut out, commitment)?;
            }
            Self::PairingKey { public_key, nonce } => {
                out.push(tag::PAIRING_KEY);
                write_blob(&mut out, public_key)?;
                write_blob(&mut out, nonce)?;
            }
            Self::PairingConfirm { confirmed } => {
                out.push(tag::PAIRING_CONFIRM);
                out.push(u8::from(*confirmed));
            }
            Self::DisplayCommand {
                enabled,
                width,
                height,
                fps,
                touch_return,
            } => {
                out.push(tag::DISPLAY_COMMAND);
                out.push(u8::from(*enabled));
                out.extend_from_slice(&width.to_be_bytes());
                out.extend_from_slice(&height.to_be_bytes());
                out.push(*fps);
                out.push(u8::from(*touch_return));
            }
            Self::DisplayVideoChunk {
                sequence,
                width,
                height,
                data,
            } => {
                out.reserve(data.len() + 16);
                out.push(tag::DISPLAY_VIDEO_CHUNK);
                out.extend_from_slice(&sequence.to_be_bytes());
                out.extend_from_slice(&width.to_be_bytes());
                out.extend_from_slice(&height.to_be_bytes());
                write_blob(&mut out, data)?;
            }
            Self::TouchInput {
                action,
                x_ten_thousandths,
                y_ten_thousandths,
            } => {
                out.push(tag::TOUCH_INPUT);
                out.push(*action);
                out.extend_from_slice(&x_ten_thousandths.to_be_bytes());
                out.extend_from_slice(&y_ten_thousandths.to_be_bytes());
            }
            Self::CodecSupport { h264, opus } => {
                out.push(tag::CODEC_SUPPORT);
                out.push(u8::from(*h264));
                out.push(u8::from(*opus));
            }
            Self::EncodedVideoFrame {
                sequence,
                key_frame,
                rotation_degrees,
                width,
                height,
                data,
            } => {
                out.reserve(data.len() + 16);
                out.push(tag::ENCODED_VIDEO_FRAME);
                out.extend_from_slice(&sequence.to_be_bytes());
                out.push(u8::from(*key_frame));
                out.extend_from_slice(&rotation_degrees.to_be_bytes());
                out.extend_from_slice(&width.to_be_bytes());
                out.extend_from_slice(&height.to_be_bytes());
                write_blob(&mut out, data)?;
            }
            Self::EncodedAudioChunk {
                stream,
                sequence,
                sample_rate_hz,
                channels,
                data,
            } => {
                out.push(tag::ENCODED_AUDIO_CHUNK);
                out.push(*stream as u8);
                out.extend_from_slice(&sequence.to_be_bytes());
                out.extend_from_slice(&sample_rate_hz.to_be_bytes());
                out.push(*channels);
                write_blob(&mut out, data)?;
            }
            Self::Sealed { ciphertext } => {
                out.push(tag::SEALED);
                out.extend_from_slice(ciphertext);
            }
            Self::IdentityProof {
                device_id,
                device_name,
                public_key,
                signature,
            } => {
                out.push(tag::IDENTITY_PROOF);
                write_text(&mut out, device_id)?;
                write_text(&mut out, device_name)?;
                write_blob(&mut out, public_key)?;
                write_blob(&mut out, signature)?;
            }
        }
        Ok(out)
    }

    /// Decodifica una carga útil binaria validando etiqueta, longitudes, UTF-8 y ausencia de bytes sobrantes.
    pub fn decode(bytes: &[u8]) -> Result<Self, ProtocolError> {
        let (&first, rest) = bytes.split_first().ok_or(ProtocolError::EmptyPayload)?;
        let mut reader = ByteReader::new(rest);
        let message = match first {
            tag::NOTIFICATION_REPLY => Self::NotificationReply {
                notification_id: reader.text()?,
                reply_text: reader.text()?,
            },
            tag::NOTIFICATION_MARK_READ => Self::NotificationMarkRead {
                notification_id: reader.text()?,
            },
            tag::NOTIFICATION_DISMISS => Self::NotificationDismiss {
                notification_id: reader.text()?,
            },
            tag::NOTIFICATION_POSTED => Self::NotificationPosted {
                notification_id: reader.text()?,
                app_name: reader.text()?,
                package_name: reader.text()?,
                sender_title: reader.text()?,
                message_body: reader.text()?,
                supports_inline_reply: reader.flag()?,
            },
            tag::CLIPBOARD_TEXT => {
                let origin = match reader.u8()? {
                    1 => ContentOrigin::Desktop,
                    2 => ContentOrigin::Mobile,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                };
                Self::ClipboardText {
                    origin,
                    text: reader.text()?,
                }
            }
            tag::CAMERA_MIC_COMMAND => Self::CameraMicCommand {
                camera_enabled: reader.flag()?,
                microphone_enabled: reader.flag()?,
                use_back_camera: reader.flag()?,
            },
            tag::MUSIC_MODE_COMMAND => Self::MusicModeCommand {
                enabled: reader.flag()?,
                gain_milli: reader.u16()?,
            },
            tag::HANDSHAKE_HELLO => {
                let direction = match reader.u8()? {
                    1 => LinkDirection::DesktopToMobile,
                    2 => LinkDirection::MobileToDesktop,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                };
                Self::HandshakeHello {
                    direction,
                    device_name: reader.text()?,
                    pairing_pin: reader.u32()?,
                    protocol_version: reader.u16()?,
                }
            }
            tag::HEARTBEAT => Self::Heartbeat {
                timestamp_ms: reader.u64()?,
            },
            tag::AUDIO_PCM_CHUNK => {
                let stream = match reader.u8()? {
                    1 => AudioStreamKind::MusicMode,
                    2 => AudioStreamKind::Microphone,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                };
                let sequence = reader.u32()?;
                let sample_rate_hz = reader.u32()?;
                let channels = match reader.u8()? {
                    count @ (1 | 2) => count,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                };
                Self::AudioPcmChunk {
                    stream,
                    sequence,
                    sample_rate_hz,
                    channels,
                    pcm: reader.blob()?,
                }
            }
            tag::VIDEO_FRAME => Self::VideoFrame {
                sequence: reader.u32()?,
                width: reader.u16()?,
                height: reader.u16()?,
                jpeg: reader.blob()?,
            },
            tag::PAIRING_COMMIT => Self::PairingCommit {
                commitment: reader.blob()?,
            },
            tag::PAIRING_KEY => Self::PairingKey {
                public_key: reader.blob()?,
                nonce: reader.blob()?,
            },
            tag::PAIRING_CONFIRM => Self::PairingConfirm {
                confirmed: reader.flag()?,
            },
            tag::DISPLAY_COMMAND => Self::DisplayCommand {
                enabled: reader.flag()?,
                width: reader.u16()?,
                height: reader.u16()?,
                fps: reader.u8()?,
                touch_return: reader.flag()?,
            },
            tag::DISPLAY_VIDEO_CHUNK => Self::DisplayVideoChunk {
                sequence: reader.u32()?,
                width: reader.u16()?,
                height: reader.u16()?,
                data: reader.blob()?,
            },
            tag::TOUCH_INPUT => {
                let action = match reader.u8()? {
                    value @ 0..=2 => value,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                };
                let x = reader.u16()?;
                let y = reader.u16()?;
                if x > 10_000 || y > 10_000 {
                    return Err(ProtocolError::InvalidEnumValue);
                }
                Self::TouchInput {
                    action,
                    x_ten_thousandths: x,
                    y_ten_thousandths: y,
                }
            }
            tag::CODEC_SUPPORT => Self::CodecSupport {
                h264: reader.flag()?,
                opus: reader.flag()?,
            },
            tag::ENCODED_VIDEO_FRAME => Self::EncodedVideoFrame {
                sequence: reader.u32()?,
                key_frame: reader.flag()?,
                rotation_degrees: match reader.u16()? {
                    degrees @ (0 | 90 | 180 | 270) => degrees,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                },
                width: reader.u16()?,
                height: reader.u16()?,
                data: reader.blob()?,
            },
            tag::ENCODED_AUDIO_CHUNK => {
                let stream = match reader.u8()? {
                    1 => AudioStreamKind::MusicMode,
                    2 => AudioStreamKind::Microphone,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                };
                let sequence = reader.u32()?;
                let sample_rate_hz = reader.u32()?;
                let channels = match reader.u8()? {
                    count @ (1 | 2) => count,
                    _ => return Err(ProtocolError::InvalidEnumValue),
                };
                Self::EncodedAudioChunk {
                    stream,
                    sequence,
                    sample_rate_hz,
                    channels,
                    data: reader.blob()?,
                }
            }
            tag::SEALED => Self::Sealed {
                ciphertext: reader.rest(),
            },
            tag::IDENTITY_PROOF => Self::IdentityProof {
                device_id: reader.text()?,
                device_name: reader.text()?,
                public_key: reader.blob()?,
                signature: reader.blob()?,
            },
            _ => return Err(ProtocolError::UnknownTag),
        };
        reader.finish()?;
        Ok(message)
    }
}

/// Escribe un texto UTF-8 precedido por su longitud en u16 big-endian.
fn write_text(out: &mut Vec<u8>, text: &str) -> Result<(), ProtocolError> {
    let bytes = text.as_bytes();
    if bytes.len() > MAX_TEXT_BYTES {
        return Err(ProtocolError::TextTooLong);
    }
    out.extend_from_slice(&(bytes.len() as u16).to_be_bytes());
    out.extend_from_slice(bytes);
    Ok(())
}

/// Escribe un bloque binario precedido por su longitud en u32 big-endian (acotado por el límite de la trama).
fn write_blob(out: &mut Vec<u8>, bytes: &[u8]) -> Result<(), ProtocolError> {
    if bytes.len() > MAX_BLOB_BYTES {
        return Err(ProtocolError::TextTooLong);
    }
    out.extend_from_slice(&(bytes.len() as u32).to_be_bytes());
    out.extend_from_slice(bytes);
    Ok(())
}

/// Lector secuencial de bytes con verificación de límites para decodificar mensajes.
struct ByteReader<'a> {
    bytes: &'a [u8],
    position: usize,
}

impl<'a> ByteReader<'a> {
    /// Crea un lector posicionado al inicio del arreglo recibido.
    fn new(bytes: &'a [u8]) -> Self {
        Self { bytes, position: 0 }
    }

    /// Toma `count` bytes avanzando la posición o reporta truncamiento.
    fn take(&mut self, count: usize) -> Result<&'a [u8], ProtocolError> {
        let end = self
            .position
            .checked_add(count)
            .ok_or(ProtocolError::Truncated)?;
        let slice = self
            .bytes
            .get(self.position..end)
            .ok_or(ProtocolError::Truncated)?;
        self.position = end;
        Ok(slice)
    }

    /// Lee un byte sin signo.
    fn u8(&mut self) -> Result<u8, ProtocolError> {
        Ok(self.take(1)?[0])
    }

    /// Lee un booleano codificado como 0 o 1.
    fn flag(&mut self) -> Result<bool, ProtocolError> {
        match self.u8()? {
            0 => Ok(false),
            1 => Ok(true),
            _ => Err(ProtocolError::InvalidEnumValue),
        }
    }

    /// Lee un entero u16 big-endian.
    fn u16(&mut self) -> Result<u16, ProtocolError> {
        let b = self.take(2)?;
        Ok(u16::from_be_bytes([b[0], b[1]]))
    }

    /// Lee un entero u32 big-endian.
    fn u32(&mut self) -> Result<u32, ProtocolError> {
        let b = self.take(4)?;
        Ok(u32::from_be_bytes([b[0], b[1], b[2], b[3]]))
    }

    /// Lee un entero u64 big-endian.
    fn u64(&mut self) -> Result<u64, ProtocolError> {
        let b = self.take(8)?;
        let mut raw = [0_u8; 8];
        raw.copy_from_slice(b);
        Ok(u64::from_be_bytes(raw))
    }

    /// Lee un texto UTF-8 prefijado por longitud u16.
    fn text(&mut self) -> Result<String, ProtocolError> {
        let len = self.u16()? as usize;
        let raw = self.take(len)?;
        String::from_utf8(raw.to_vec()).map_err(|_| ProtocolError::InvalidUtf8)
    }

    /// Consume todos los bytes restantes (carga cifrada de `Sealed`, que ocupa el resto del mensaje).
    fn rest(&mut self) -> Vec<u8> {
        let remaining = self.bytes[self.position..].to_vec();
        self.position = self.bytes.len();
        remaining
    }

    /// Lee un bloque binario prefijado por longitud u32 sin exceder [`MAX_BLOB_BYTES`].
    fn blob(&mut self) -> Result<Vec<u8>, ProtocolError> {
        let len = self.u32()? as usize;
        if len > MAX_BLOB_BYTES {
            return Err(ProtocolError::TextTooLong);
        }
        Ok(self.take(len)?.to_vec())
    }

    /// Verifica que no queden bytes sin consumir al terminar la decodificación.
    fn finish(&self) -> Result<(), ProtocolError> {
        if self.position == self.bytes.len() {
            Ok(())
        } else {
            Err(ProtocolError::TrailingBytes)
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// Verifica la ida y vuelta de todos los tipos de mensaje del protocolo.
    #[test]
    fn prueba_ida_y_vuelta_de_todos_los_mensajes() {
        let mensajes = vec![
            ChannelMessage::NotificationReply {
                notification_id: "notif-1".into(),
                reply_text: "Voy en camino | llego 14:30".into(),
            },
            ChannelMessage::NotificationMarkRead {
                notification_id: "notif-2".into(),
            },
            ChannelMessage::NotificationDismiss {
                notification_id: "notif-3".into(),
            },
            ChannelMessage::NotificationPosted {
                notification_id: "notif-4".into(),
                app_name: "WhatsApp".into(),
                package_name: "com.whatsapp".into(),
                sender_title: "Equipo UPIICSA".into(),
                message_body: "¿Llegas a la reunión?".into(),
                supports_inline_reply: true,
            },
            ChannelMessage::ClipboardText {
                origin: ContentOrigin::Mobile,
                text: "Código: ñandú ✓".into(),
            },
            ChannelMessage::CameraMicCommand {
                camera_enabled: true,
                microphone_enabled: false,
                use_back_camera: true,
            },
            ChannelMessage::MusicModeCommand {
                enabled: true,
                gain_milli: 1150,
            },
            ChannelMessage::HandshakeHello {
                direction: LinkDirection::MobileToDesktop,
                device_name: "Pixel 8 Pro".into(),
                pairing_pin: 482_913,
                protocol_version: PROTOCOL_VERSION,
            },
            ChannelMessage::Heartbeat {
                timestamp_ms: 1_700_000_000_123,
            },
            ChannelMessage::AudioPcmChunk {
                stream: AudioStreamKind::MusicMode,
                sequence: 9,
                sample_rate_hz: 48_000,
                channels: 2,
                pcm: vec![0, 1, 2, 3, 4, 5, 6, 7],
            },
            ChannelMessage::VideoFrame {
                sequence: 3,
                width: 1280,
                height: 720,
                jpeg: vec![0xFF, 0xD8, 0xFF, 0xD9],
            },
            ChannelMessage::PairingCommit {
                commitment: vec![7; 32],
            },
            ChannelMessage::PairingKey {
                public_key: vec![0x30, 0x59, 1, 2],
                nonce: vec![9; 16],
            },
            ChannelMessage::PairingConfirm { confirmed: true },
            ChannelMessage::CodecSupport {
                h264: true,
                opus: false,
            },
            ChannelMessage::DisplayCommand {
                enabled: true,
                width: 1920,
                height: 1080,
                fps: 60,
                touch_return: true,
            },
            ChannelMessage::DisplayVideoChunk {
                sequence: 8,
                width: 1920,
                height: 1080,
                data: vec![0, 0, 0, 1, 0x65],
            },
            ChannelMessage::TouchInput {
                action: 1,
                x_ten_thousandths: 5_000,
                y_ten_thousandths: 10_000,
            },
            ChannelMessage::EncodedVideoFrame {
                sequence: 4,
                key_frame: true,
                rotation_degrees: 270,
                width: 1280,
                height: 720,
                data: vec![0, 0, 0, 1, 0x67],
            },
            ChannelMessage::EncodedAudioChunk {
                stream: AudioStreamKind::Microphone,
                sequence: 2,
                sample_rate_hz: 48_000,
                channels: 1,
                data: vec![0xFC, 0xFF, 0xFE],
            },
            ChannelMessage::Sealed {
                ciphertext: vec![1, 2, 3, 4, 5],
            },
            ChannelMessage::IdentityProof {
                device_id: "android-abc123".into(),
                device_name: "Pixel 8 Pro".into(),
                public_key: vec![0x30, 0x59, 0x01, 0x02],
                signature: vec![0x30, 0x45, 0x03, 0x04],
            },
        ];
        for mensaje in mensajes {
            let bytes = mensaje.encode().expect("Debe codificar");
            assert_eq!(ChannelMessage::decode(&bytes), Ok(mensaje));
        }
    }

    /// Fija el vector binario de referencia compartido con las pruebas Kotlin de ChannelMessageCodec.
    #[test]
    fn prueba_vector_binario_compartido_con_kotlin() {
        let bytes = ChannelMessage::NotificationReply {
            notification_id: "n1".into(),
            reply_text: "Ok".into(),
        }
        .encode()
        .unwrap();
        assert_eq!(bytes, vec![0x10, 0, 2, b'n', b'1', 0, 2, b'O', b'k']);
        let musica = ChannelMessage::MusicModeCommand {
            enabled: true,
            gain_milli: 1150,
        }
        .encode()
        .unwrap();
        assert_eq!(musica, vec![0x40, 1, 0x04, 0x7E]);
        let saludo = ChannelMessage::HandshakeHello {
            direction: LinkDirection::MobileToDesktop,
            device_name: "Px".into(),
            pairing_pin: 482_913,
            protocol_version: 1,
        }
        .encode()
        .unwrap();
        assert_eq!(
            saludo,
            vec![0x50, 2, 0, 2, b'P', b'x', 0, 0x07, 0x5E, 0x61, 0, 1]
        );
        let aviso = ChannelMessage::NotificationPosted {
            notification_id: "n1".into(),
            app_name: "Wa".into(),
            package_name: "w".into(),
            sender_title: "Al".into(),
            message_body: "Hi".into(),
            supports_inline_reply: true,
        }
        .encode()
        .unwrap();
        assert_eq!(
            aviso,
            vec![
                0x13, 0, 2, b'n', b'1', 0, 2, b'W', b'a', 0, 1, b'w', 0, 2, b'A', b'l', 0, 2, b'H',
                b'i', 1
            ]
        );
    }

    /// Fija los vectores binarios de los mensajes multimedia compartidos con las pruebas Kotlin (protocolo v2).
    #[test]
    fn prueba_vectores_multimedia_compartidos_con_kotlin() {
        let audio = ChannelMessage::AudioPcmChunk {
            stream: AudioStreamKind::Microphone,
            sequence: 7,
            sample_rate_hz: 48_000,
            channels: 1,
            pcm: vec![1, 2, 3, 4],
        };
        assert_eq!(
            audio.encode().unwrap(),
            vec![0x41, 2, 0, 0, 0, 7, 0, 0, 0xBB, 0x80, 1, 0, 0, 0, 4, 1, 2, 3, 4]
        );
        assert_eq!(audio.channel(), ServiceChannel::WebcamMicStream);
        let cuadro = ChannelMessage::VideoFrame {
            sequence: 1,
            width: 640,
            height: 480,
            jpeg: vec![0xFF, 0xD8],
        };
        assert_eq!(
            cuadro.encode().unwrap(),
            vec![0x31, 0, 0, 0, 1, 0x02, 0x80, 0x01, 0xE0, 0, 0, 0, 2, 0xFF, 0xD8]
        );
        let llave = ChannelMessage::PairingKey {
            public_key: vec![0xAA],
            nonce: vec![0xBB, 0xCC],
        };
        assert_eq!(
            llave.encode().unwrap(),
            vec![0x52, 0, 0, 0, 1, 0xAA, 0, 0, 0, 2, 0xBB, 0xCC]
        );
        assert_eq!(llave.channel(), ServiceChannel::SessionControl);
        assert_eq!(
            ChannelMessage::EncodedVideoFrame {
                sequence: 1,
                key_frame: true,
                rotation_degrees: 90,
                width: 2,
                height: 3,
                data: vec![7]
            }
            .encode()
            .unwrap(),
            vec![0x32, 0, 0, 0, 1, 1, 0, 90, 0, 2, 0, 3, 0, 0, 0, 1, 7]
        );
        assert_eq!(
            ChannelMessage::EncodedAudioChunk {
                stream: AudioStreamKind::MusicMode,
                sequence: 1,
                sample_rate_hz: 48_000,
                channels: 2,
                data: vec![9]
            }
            .encode()
            .unwrap(),
            vec![0x42, 1, 0, 0, 0, 1, 0, 0, 0xBB, 0x80, 2, 0, 0, 0, 1, 9]
        );
        assert_eq!(
            ChannelMessage::TouchInput {
                action: 2,
                x_ten_thousandths: 1,
                y_ten_thousandths: 2
            }
            .encode()
            .unwrap(),
            vec![0x70, 2, 0, 1, 0, 2]
        );
        assert_eq!(
            ChannelMessage::DisplayCommand {
                enabled: true,
                width: 2,
                height: 3,
                fps: 60,
                touch_return: false
            }
            .encode()
            .unwrap(),
            vec![0x34, 1, 0, 2, 0, 3, 60, 0]
        );
        assert_eq!(
            ChannelMessage::decode(&[0x70, 0, 0x27, 0x11, 0, 0]),
            Err(ProtocolError::InvalidEnumValue)
        );
        assert_eq!(
            ChannelMessage::CodecSupport {
                h264: true,
                opus: true
            }
            .encode()
            .unwrap(),
            vec![0x54, 1, 1]
        );
        assert_eq!(
            ChannelMessage::decode(&[0x32, 0, 0, 0, 1, 1, 0, 45, 0, 2, 0, 3, 0, 0, 0, 0]),
            Err(ProtocolError::InvalidEnumValue)
        );
        assert_eq!(
            ChannelMessage::PairingConfirm { confirmed: true }
                .encode()
                .unwrap(),
            vec![0x53, 1]
        );
        assert_eq!(
            ChannelMessage::Sealed {
                ciphertext: vec![0xAB, 0xCD]
            }
            .encode()
            .unwrap(),
            vec![0x7F, 0xAB, 0xCD]
        );
        assert_eq!(
            ChannelMessage::PairingCommit {
                commitment: vec![1, 2]
            }
            .encode()
            .unwrap(),
            vec![0x51, 0, 0, 0, 2, 1, 2]
        );
        assert_eq!(
            ChannelMessage::decode(&[0x41, 1, 0, 0, 0, 0, 0, 0, 0xBB, 0x80, 3, 0, 0, 0, 0]),
            Err(ProtocolError::InvalidEnumValue)
        );
        assert_eq!(
            ChannelMessage::decode(&[0x31, 0, 0, 0, 1, 0, 1, 0, 1, 0xFF, 0xFF, 0xFF, 0xFF]),
            Err(ProtocolError::TextTooLong)
        );
        assert_eq!(
            ChannelMessage::IdentityProof {
                device_id: "id1".into(),
                device_name: "Px".into(),
                public_key: vec![0x01, 0x02],
                signature: vec![0x03],
            }
            .encode()
            .unwrap(),
            vec![
                0x55, 0, 3, b'i', b'd', b'1', 0, 2, b'P', b'x', 0, 0, 0, 2, 0x01, 0x02, 0, 0, 0, 1,
                0x03
            ]
        );
    }

    /// Verifica el rechazo de cargas útiles malformadas.
    #[test]
    fn prueba_rechazo_de_mensajes_malformados() {
        assert_eq!(
            ChannelMessage::decode(&[]),
            Err(ProtocolError::EmptyPayload)
        );
        assert_eq!(
            ChannelMessage::decode(&[0x99]),
            Err(ProtocolError::UnknownTag)
        );
        assert_eq!(
            ChannelMessage::decode(&[0x11, 0, 5, b'a']),
            Err(ProtocolError::Truncated)
        );
        assert_eq!(
            ChannelMessage::decode(&[0x11, 0, 2, 0xFF, 0xFE]),
            Err(ProtocolError::InvalidUtf8)
        );
        assert_eq!(
            ChannelMessage::decode(&[0x30, 1, 2, 0]),
            Err(ProtocolError::InvalidEnumValue)
        );
        assert_eq!(
            ChannelMessage::decode(&[0x11, 0, 1, b'a', 0]),
            Err(ProtocolError::TrailingBytes)
        );
    }

    /// Verifica que cada mensaje se asigne a su canal lógico correcto.
    #[test]
    fn prueba_asignacion_de_canales() {
        assert_eq!(
            ChannelMessage::Heartbeat { timestamp_ms: 1 }.channel(),
            ServiceChannel::SessionControl
        );
        assert_eq!(
            ChannelMessage::ClipboardText {
                origin: ContentOrigin::Desktop,
                text: String::new()
            }
            .channel(),
            ServiceChannel::ClipboardSync
        );
    }
}
