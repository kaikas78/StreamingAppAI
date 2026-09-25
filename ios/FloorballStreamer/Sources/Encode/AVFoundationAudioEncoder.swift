// SUPERSEDED for the live publish path as of the AC1.1 decision
// (2026-09-24) — see specs/features/ios-phase1-camera-encoder-rtmp.md.
// HaishinKit's RTMPStream needs to own camera+mic capture and encoding
// itself (attachCamera/attachAudio); an AVCaptureDevice can't be attached
// to two AVCaptureSessions at once, so this file's session can't run
// alongside HaishinKit's. Kept as a reference / fallback in case Option
// (b) (a muxer-only library or hand-rolled RTMP publisher) is needed later.

import AVFoundation
import CoreMedia

/// `AudioEncoding` implementation using `AVAudioConverter` (AVFoundation's
/// Swift-native wrapper around AudioToolbox's AAC encoder) rather than the
/// raw `AudioConverterFillComplexBuffer` C API — safer to hand-write
/// correctly without a compiler in the loop. Mirrors `MediaCodecAudioAdapter.kt`.
///
/// NOT compiled/build-verified — and of everything in Phase 1 Track A, this
/// file is the LEAST certain to be right as written: the CMSampleBuffer ->
/// AVAudioPCMBuffer conversion in `pcmBuffer(from:)` assumes a single,
/// interleaved audio buffer (true for the typical mono/stereo interleaved
/// PCM a microphone delivers, but would need rework for a non-interleaved
/// multi-buffer format). Treat this file as the first place to look if
/// audio comes out silent, garbled, or the app crashes on the first
/// microphone sample.
final class AVFoundationAudioEncoder: AudioEncoding {
    var onAudioInfo: ((Int, Bool) -> Void)?
    var onEncodedPacket: ((Data, CMTime) -> Void)?

    private var converter: AVAudioConverter?
    private var outputFormat: AVAudioFormat?
    private var didSendAudioInfo = false

    func start(sampleRate: Double, channels: UInt32) throws {
        guard let inputFormat = AVAudioFormat(standardFormatWithSampleRate: sampleRate, channels: AVAudioChannelCount(channels)) else {
            throw NSError(domain: "AVFoundationAudioEncoder", code: -1, userInfo: [NSLocalizedDescriptionKey: "Could not create input AVAudioFormat"])
        }
        var outputDescription = AudioStreamBasicDescription(
            mSampleRate: sampleRate,
            mFormatID: kAudioFormatMPEG4AAC,
            mFormatFlags: 0,
            mBytesPerPacket: 0,
            mFramesPerPacket: 1024,
            mBytesPerFrame: 0,
            mChannelsPerFrame: channels,
            mBitsPerChannel: 0,
            mReserved: 0
        )
        guard let outputFormat = AVAudioFormat(streamDescription: &outputDescription) else {
            throw NSError(domain: "AVFoundationAudioEncoder", code: -2, userInfo: [NSLocalizedDescriptionKey: "Could not create output AVAudioFormat"])
        }
        guard let converter = AVAudioConverter(from: inputFormat, to: outputFormat) else {
            throw NSError(domain: "AVFoundationAudioEncoder", code: -3, userInfo: [NSLocalizedDescriptionKey: "Could not create AVAudioConverter"])
        }
        self.outputFormat = outputFormat
        self.converter = converter
        didSendAudioInfo = false
    }

    func encode(sampleBuffer: CMSampleBuffer) {
        guard let converter = converter, let outputFormat = outputFormat,
              let pcmBuffer = Self.pcmBuffer(from: sampleBuffer) else { return }

        if !didSendAudioInfo {
            didSendAudioInfo = true
            onAudioInfo?(Int(outputFormat.sampleRate), outputFormat.channelCount >= 2)
        }

        let presentationTimeStamp = CMSampleBufferGetPresentationTimeStamp(sampleBuffer)
        let outputBuffer = AVAudioCompressedBuffer(format: outputFormat, packetCapacity: 1, maximumPacketSize: 4096)

        var conversionError: NSError?
        var providedInput = false
        converter.convert(to: outputBuffer, error: &conversionError) { _, outStatus in
            if providedInput {
                outStatus.pointee = .noDataNow
                return nil
            }
            providedInput = true
            outStatus.pointee = .haveData
            return pcmBuffer
        }

        if let conversionError = conversionError {
            // A dedicated error callback would be cleaner; a print is enough
            // for this Track A spike — see the spec's testing strategy, this
            // path has no unit test yet.
            print("AAC encode error: \(conversionError)")
            return
        }
        guard outputBuffer.byteLength > 0, let data = outputBuffer.data else { return }
        onEncodedPacket?(data, presentationTimeStamp)
    }

    func stop() {
        converter = nil
        outputFormat = nil
    }

    /// See this class's header comment — assumes one interleaved buffer.
    private static func pcmBuffer(from sampleBuffer: CMSampleBuffer) -> AVAudioPCMBuffer? {
        guard let formatDescription = CMSampleBufferGetFormatDescription(sampleBuffer),
              let audioStreamBasicDescription = CMAudioFormatDescriptionGetStreamBasicDescription(formatDescription),
              let avAudioFormat = AVAudioFormat(streamDescription: audioStreamBasicDescription) else { return nil }

        var blockBuffer: CMBlockBuffer?
        var audioBufferList = AudioBufferList()
        let status = CMSampleBufferGetAudioBufferListWithRetainedBlockBuffer(
            sampleBuffer,
            bufferListSizeNeededOut: nil,
            bufferListOut: &audioBufferList,
            bufferListSize: MemoryLayout<AudioBufferList>.size,
            blockBufferAllocator: nil,
            blockBufferMemoryAllocator: nil,
            flags: 0,
            blockBufferOut: &blockBuffer
        )
        guard status == noErr else { return nil }

        let frameCount = AVAudioFrameCount(CMSampleBufferGetNumSamples(sampleBuffer))
        guard let pcmBuffer = AVAudioPCMBuffer(pcmFormat: avAudioFormat, frameCapacity: frameCount) else { return nil }
        pcmBuffer.frameLength = frameCount

        guard let sourceData = audioBufferList.mBuffers.mData,
              let destinationData = pcmBuffer.audioBufferList.pointee.mBuffers.mData else { return nil }
        memcpy(destinationData, sourceData, Int(audioBufferList.mBuffers.mDataByteSize))

        return pcmBuffer
    }
}
