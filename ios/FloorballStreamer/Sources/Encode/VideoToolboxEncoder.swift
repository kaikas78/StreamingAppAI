// SUPERSEDED for the live publish path as of the AC1.1 decision
// (2026-09-24) — see specs/features/ios-phase1-camera-encoder-rtmp.md.
// HaishinKit's RTMPStream needs to own camera+mic capture and encoding
// itself (attachCamera/attachAudio); an AVCaptureDevice can't be attached
// to two AVCaptureSessions at once, so this file's session can't run
// alongside HaishinKit's. Kept as a reference / fallback in case Option
// (b) (a muxer-only library or hand-rolled RTMP publisher) is needed later.

import VideoToolbox
import CoreMedia
import Foundation

/// `VideoEncoding` implementation using VideoToolbox hardware H.264 encode.
/// Mirrors `MediaCodecAdapter.kt`.
///
/// NOT compiled/build-verified from this session (see AVCaptureAdapter.swift's
/// header comment for why). VTCompressionSession's C-API shape is stable
/// across SDK versions, but exact Swift argument-label spelling can drift —
/// expect small fixes here more than in AVCaptureAdapter.
final class VideoToolboxEncoder: VideoEncoding {
    var onVideoInfo: ((Data, Data) -> Void)?
    var onEncodedPacket: ((EncodedVideoPacket) -> Void)?

    private var session: VTCompressionSession?
    private var didSendVideoInfo = false
    private var forceKeyFrame = false

    func start(width: Int32, height: Int32, bitrate: Int32, keyFrameIntervalSeconds: Int32) throws {
        var newSession: VTCompressionSession?
        let status = VTCompressionSessionCreate(
            allocator: nil,
            width: width,
            height: height,
            codecType: kCMVideoCodecType_H264,
            encoderSpecification: nil,
            imageBufferAttributes: nil,
            compressedDataAllocator: nil,
            outputCallback: videoToolboxEncoderOutputCallback,
            refcon: Unmanaged.passUnretained(self).toOpaque(),
            compressionSessionOut: &newSession
        )
        guard status == noErr, let session = newSession else {
            throw NSError(domain: "VideoToolboxEncoder", code: Int(status),
                           userInfo: [NSLocalizedDescriptionKey: "VTCompressionSessionCreate failed (\(status))"])
        }
        self.session = session

        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_ProfileLevel, value: kVTProfileLevel_H264_Main_AutoLevel)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_RealTime, value: kCFBooleanTrue)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_AllowFrameReordering, value: kCFBooleanFalse)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_AverageBitRate, value: bitrate as CFTypeRef)
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_MaxKeyFrameInterval,
                              value: (keyFrameIntervalSeconds * 30) as CFTypeRef) // assumes ~30fps; revisit if frame rate becomes configurable
        VTSessionSetProperty(session, key: kVTCompressionPropertyKey_MaxKeyFrameIntervalDuration,
                              value: keyFrameIntervalSeconds as CFTypeRef)

        VTCompressionSessionPrepareToEncodeFrames(session)
        didSendVideoInfo = false
    }

    func encode(sampleBuffer: CMSampleBuffer) {
        guard let session = session, let imageBuffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        let pts = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)

        var flags: VTEncodeInfoFlags = []
        var frameProperties: CFDictionary?
        if forceKeyFrame {
            frameProperties = [kVTEncodeFrameOptionKey_ForceKeyFrame as String: true] as CFDictionary
            forceKeyFrame = false
        }

        VTCompressionSessionEncodeFrame(
            session,
            imageBuffer: imageBuffer,
            presentationTimeStamp: pts,
            duration: .invalid,
            frameProperties: frameProperties,
            sourceFrameRefcon: nil,
            infoFlagsOut: &flags
        )
    }

    func requestKeyFrame() {
        forceKeyFrame = true
    }

    func stop() {
        guard let session = session else { return }
        VTCompressionSessionInvalidate(session)
        self.session = nil
    }

    // MARK: - VideoToolbox output callback

    fileprivate func handleEncodedFrame(sampleBuffer: CMSampleBuffer?, status: OSStatus) {
        guard status == noErr, let sampleBuffer = sampleBuffer else { return }

        let attachments = CMSampleBufferGetSampleAttachmentsArray(sampleBuffer, createIfNecessary: false) as? [[CFString: Any]]
        let isKeyFrame = !(attachments?.first?[kCMSampleAttachmentKey_NotSync] as? Bool ?? false)

        if isKeyFrame && !didSendVideoInfo, let formatDescription = CMSampleBufferGetFormatDescription(sampleBuffer) {
            sendVideoInfo(formatDescription: formatDescription)
        }

        guard let blockBuffer = CMSampleBufferGetDataBuffer(sampleBuffer),
              let annexB = Self.avccToAnnexB(blockBuffer: blockBuffer) else { return }

        let pts = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
        onEncodedPacket?(EncodedVideoPacket(data: annexB, presentationTimeStamp: pts, isKeyFrame: isKeyFrame))
    }

    private func sendVideoInfo(formatDescription: CMFormatDescription) {
        var spsPointer: UnsafePointer<UInt8>?
        var spsSize = 0
        var parameterSetCount = 0
        guard CMVideoFormatDescriptionGetH264ParameterSetAtIndex(
            formatDescription, parameterSetIndex: 0, parameterSetPointerOut: &spsPointer, parameterSetSizeOut: &spsSize,
            parameterSetCountOut: &parameterSetCount, nalUnitHeaderLengthOut: nil
        ) == noErr, parameterSetCount >= 2, let sps = spsPointer else { return }

        var ppsPointer: UnsafePointer<UInt8>?
        var ppsSize = 0
        guard CMVideoFormatDescriptionGetH264ParameterSetAtIndex(
            formatDescription, parameterSetIndex: 1, parameterSetPointerOut: &ppsPointer, parameterSetSizeOut: &ppsSize,
            parameterSetCountOut: nil, nalUnitHeaderLengthOut: nil
        ) == noErr, let pps = ppsPointer else { return }

        didSendVideoInfo = true
        onVideoInfo?(Data(bytes: sps, count: spsSize), Data(bytes: pps, count: ppsSize))
    }

    /// VideoToolbox emits AVCC (4-byte big-endian length prefix per NAL
    /// unit). RTMP publishing (see StreamPublishing.swift / the open
    /// HaishinKit question in the spec) more commonly expects Annex-B
    /// (start codes) — convert here so `RTMPPublisher` doesn't have to
    /// know which the encoder produced. If HaishinKit turns out to want
    /// AVCC directly, delete this and pass `blockBuffer`'s raw bytes through.
    private static func avccToAnnexB(blockBuffer: CMBlockBuffer) -> Data? {
        var totalLength = 0
        var dataPointer: UnsafeMutablePointer<Int8>?
        guard CMBlockBufferGetDataPointer(blockBuffer, atOffset: 0, lengthAtOffsetOut: nil,
                                           totalLengthOut: &totalLength, dataPointerOut: &dataPointer) == noErr,
              let dataPointer = dataPointer else { return nil }

        var result = Data()
        let startCode: [UInt8] = [0, 0, 0, 1]
        dataPointer.withMemoryRebound(to: UInt8.self, capacity: totalLength) { bytes in
            var offset = 0
            while offset + 4 <= totalLength {
                let nalLength = Int(bytes[offset]) << 24 | Int(bytes[offset + 1]) << 16 | Int(bytes[offset + 2]) << 8 | Int(bytes[offset + 3])
                offset += 4
                guard nalLength > 0, offset + nalLength <= totalLength else { break }
                result.append(contentsOf: startCode)
                result.append(UnsafeBufferPointer(start: bytes + offset, count: nalLength))
                offset += nalLength
            }
        }
        return result
    }
}

/// Free function, not a closure, because `VTCompressionSessionCreate`'s
/// `outputCallback` is a C function pointer and can't capture context —
/// `refcon` (set to `self`, unretained) carries the encoder instance through.
private func videoToolboxEncoderOutputCallback(
    outputCallbackRefCon: UnsafeMutableRawPointer?,
    sourceFrameRefCon: UnsafeMutableRawPointer?,
    status: OSStatus,
    infoFlags: VTEncodeInfoFlags,
    sampleBuffer: CMSampleBuffer?
) {
    guard let refCon = outputCallbackRefCon else { return }
    Unmanaged<VideoToolboxEncoder>.fromOpaque(refCon).takeUnretainedValue()
        .handleEncodedFrame(sampleBuffer: sampleBuffer, status: status)
}
