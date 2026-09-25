import Foundation
import CoreMedia

/// Builds minimal, real `CMSampleBuffer`s for tests — just enough for
/// `ReplayFrameRetiming`/`ReplayBuffer`/`StreamingViewModel`'s replay code
/// to read a presentation timestamp from and retime, not anything a
/// decoder could actually render. Built from standard, documented
/// CoreMedia APIs (`CMBlockBufferCreateWithMemoryBlock`,
/// `CMVideoFormatDescriptionCreate`, `CMSampleBufferCreateReady`) — the
/// same category of API `ReplayFrameRetiming` itself relies on — but, like
/// everything else in this project, never compiled or run.
enum TestSampleBufferFactory {
    /// `presentationTimeUs` becomes the buffer's presentation timestamp
    /// (microsecond `CMTime` scale, matching `ReplayFrameRetiming`'s own
    /// microsecond convention throughout).
    static func make(presentationTimeUs: Int64) -> CMSampleBuffer? {
        var blockBuffer: CMBlockBuffer?
        let dataSize = 4
        let blockStatus = CMBlockBufferCreateWithMemoryBlock(
            allocator: kCFAllocatorDefault,
            memoryBlock: nil,
            blockLength: dataSize,
            blockAllocator: kCFAllocatorDefault,
            customBlockSource: nil,
            offsetToData: 0,
            dataLength: dataSize,
            flags: 0,
            blockBufferOut: &blockBuffer
        )
        guard blockStatus == kCMBlockBufferNoErr, let blockBuffer else { return nil }

        var formatDescription: CMFormatDescription?
        let formatStatus = CMVideoFormatDescriptionCreate(
            allocator: kCFAllocatorDefault,
            codecType: kCMVideoCodecType_H264,
            width: 16,
            height: 16,
            extensions: nil,
            formatDescriptionOut: &formatDescription
        )
        guard formatStatus == noErr, let formatDescription else { return nil }

        var timingInfo = CMSampleTimingInfo(
            duration: CMTime(value: 1, timescale: 30),
            presentationTimeStamp: CMTime(value: presentationTimeUs, timescale: 1_000_000),
            decodeTimeStamp: .invalid
        )
        var sampleSize = dataSize

        var sampleBuffer: CMSampleBuffer?
        let sampleStatus = CMSampleBufferCreateReady(
            allocator: kCFAllocatorDefault,
            dataBuffer: blockBuffer,
            formatDescription: formatDescription,
            sampleCount: 1,
            sampleTimingEntryCount: 1,
            sampleTimingArray: &timingInfo,
            sampleSizeEntryCount: 1,
            sampleSizeArray: &sampleSize,
            sampleBufferOut: &sampleBuffer
        )
        guard sampleStatus == noErr else { return nil }
        return sampleBuffer
    }
}
