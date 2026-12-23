// 영상 720p 사본 만들기 (영상공유설계안_V01, 웹은 서버 /api/media/shrink 가 같은 규격으로).
// 긴 변 1280 이하(늘리지 않음)·똑바로 세움·30fps·H.264 약 2.5Mbps·AAC 96k(소리 있으면)·from 초부터 최대 60초·메타데이터(위치 등) 없음.
// AVAssetExportSession 프리셋은 비트레이트가 커서 쓰지 않는다. MainActor 아님.
import AVFoundation
import CoreGraphics

enum Shrink {
    struct Fail: Error { let message: String }
    static let maxBytes = 25 * 1024 * 1024   // 보관함 파일 하나 한도 (supabase_setup_v6.sql, server.py SHRINK_MAX)

    static func duration(_ url: URL) async -> Double {
        guard let d = try? await AVURLAsset(url: url).load(.duration) else { return 0 }
        let s = CMTimeGetSeconds(d)
        return s.isFinite ? s : 0
    }

    /// 줄인 mp4 바이트. 못 줄이거나 25MB 넘으면 Fail
    static func run(_ src: URL, from: Double) async throws -> Data {
        let bad = Fail(message: "이 영상은 줄이지 못했어요. 영상은 이 기기에서만 쓸 수 있어요.")
        let asset = AVURLAsset(url: src)
        guard let vt = try? await asset.loadTracks(withMediaType: .video).first,
              let props = try? await vt.load(.naturalSize, .preferredTransform),
              let total = try? await asset.load(.duration) else { throw bad }
        let size = props.0, tf = props.1
        let at = try? await asset.loadTracks(withMediaType: .audio).first
        let dur = CMTimeGetSeconds(total)
        guard dur.isFinite, dur > 0 else { throw bad }
        let st = max(0, min(from.isFinite ? from : 0, max(0, dur - 1)))
        let range = CMTimeRange(start: CMTime(seconds: st, preferredTimescale: 600),
                                duration: CMTime(seconds: min(Rules.VID_MAX, dur - st), preferredTimescale: 600))

        // 똑바로 세운 크기 → 긴 변 1280 이하, 짝수
        let r = CGRect(origin: .zero, size: size).applying(tf)
        let ow = abs(r.width), oh = abs(r.height)
        guard ow > 0, oh > 0 else { throw bad }
        let k = min(1, 1280 / max(ow, oh))
        let w = max(2, Int((ow * k / 2).rounded()) * 2), h = max(2, Int((oh * k / 2).rounded()) * 2)

        let comp = AVMutableVideoComposition()
        comp.renderSize = CGSize(width: w, height: h)
        comp.frameDuration = CMTime(value: 1, timescale: 30)   // 30fps 로 고르게
        comp.colorPrimaries = AVVideoColorPrimaries_ITU_R_709_2   // HDR(HLG) 촬영본도 보통 화면 색으로
        comp.colorTransferFunction = AVVideoTransferFunction_ITU_R_709_2
        comp.colorYCbCrMatrix = AVVideoYCbCrMatrix_ITU_R_709_2
        let ins = AVMutableVideoCompositionInstruction()
        ins.timeRange = CMTimeRange(start: .zero, duration: total)
        let layer = AVMutableVideoCompositionLayerInstruction(assetTrack: vt)
        layer.setTransform(tf.concatenating(CGAffineTransform(translationX: -r.minX, y: -r.minY))
                             .concatenating(CGAffineTransform(scaleX: CGFloat(w) / ow, y: CGFloat(h) / oh)), at: .zero)
        ins.layerInstructions = [layer]
        comp.instructions = [ins]

        let out = Disk.tempURL("shrink.mp4")
        defer { try? FileManager.default.removeItem(at: out.deletingLastPathComponent()) }
        guard let reader = try? AVAssetReader(asset: asset), let writer = try? AVAssetWriter(outputURL: out, fileType: .mp4) else { throw bad }
        reader.timeRange = range
        writer.shouldOptimizeForNetworkUse = true   // moov 를 앞에 (웹에서 바로 재생)
        writer.metadata = []                         // 위치 등 메타데이터 없음

        let vOut = AVAssetReaderVideoCompositionOutput(videoTracks: [vt], videoSettings: [
            kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_420YpCbCr8BiPlanarVideoRange])
        vOut.videoComposition = comp
        let vIn = AVAssetWriterInput(mediaType: .video, outputSettings: [
            AVVideoCodecKey: AVVideoCodecType.h264,
            AVVideoWidthKey: w,
            AVVideoHeightKey: h,
            AVVideoColorPropertiesKey: [
                AVVideoColorPrimariesKey: AVVideoColorPrimaries_ITU_R_709_2,
                AVVideoTransferFunctionKey: AVVideoTransferFunction_ITU_R_709_2,
                AVVideoYCbCrMatrixKey: AVVideoYCbCrMatrix_ITU_R_709_2],
            AVVideoCompressionPropertiesKey: [
                AVVideoAverageBitRateKey: 2_500_000,
                AVVideoExpectedSourceFrameRateKey: 30,
                AVVideoMaxKeyFrameIntervalKey: 60,
                AVVideoProfileLevelKey: AVVideoProfileLevelH264HighAutoLevel]])
        vIn.expectsMediaDataInRealTime = false
        guard reader.canAdd(vOut), writer.canAdd(vIn) else { throw bad }
        reader.add(vOut)
        writer.add(vIn)

        var aPair: (AVAssetReaderTrackOutput, AVAssetWriterInput)? = nil
        if let at = at {   // 현장음: 못 넣으면 소리 없이
            let aOut = AVAssetReaderTrackOutput(track: at, outputSettings: [
                AVFormatIDKey: kAudioFormatLinearPCM, AVSampleRateKey: 44_100, AVNumberOfChannelsKey: 2])
            let aIn = AVAssetWriterInput(mediaType: .audio, outputSettings: [
                AVFormatIDKey: kAudioFormatMPEG4AAC, AVSampleRateKey: 44_100, AVNumberOfChannelsKey: 2, AVEncoderBitRateKey: 96_000])
            aIn.expectsMediaDataInRealTime = false
            if reader.canAdd(aOut), writer.canAdd(aIn) {
                reader.add(aOut)
                writer.add(aIn)
                aPair = (aOut, aIn)
            }
        }

        guard reader.startReading(), writer.startWriting() else { throw bad }
        writer.startSession(atSourceTime: range.start)   // 잘라 낸 앞부분만큼 당겨 0초부터
        async let v: Void = pump(vOut, vIn, writer)   // 영상·소리를 함께 (한쪽만 먼저 끝까지 읽으면 쓰기가 멈춤)
        if let p = aPair { await pump(p.0, p.1, writer) }
        await v
        guard reader.status == .completed, writer.status == .writing else {
            reader.cancelReading()
            if writer.status == .writing { writer.cancelWriting() }
            throw bad
        }
        await writer.finishWriting()
        guard writer.status == .completed, let data = try? Data(contentsOf: out) else { throw bad }
        if data.count > maxBytes { throw Fail(message: "줄여도 영상이 너무 커서 계정에 올리지 못했어요. 영상은 이 기기에서만 쓸 수 있어요.") }
        return data
    }

    /// 읽은 샘플을 쓰기 쪽이 받을 수 있을 때마다 넘긴다. 다 넘기거나 실패하면 끝.
    /// 쓰기가 실패하면 requestMediaDataWhenReady 는 다시 불리지 않아 영영 기다렸고(뒤의 릴스 만들기까지 막힘), 상태를 함께 보고 30초까지만 기다린다 (평가 V04)
    private static func pump(_ out: AVAssetReaderOutput, _ input: AVAssetWriterInput, _ writer: AVAssetWriter) async {
        var waited = 0
        while writer.status == .writing, waited < 6000 {
            guard input.isReadyForMoreMediaData else {
                waited += 1
                try? await Task.sleep(nanoseconds: 5_000_000)
                continue
            }
            waited = 0
            guard let b = out.copyNextSampleBuffer(), input.append(b) else { break }
        }
        if writer.status == .writing { input.markAsFinished() }   // 실패한 뒤 부르면 앱이 꺼진다
    }
}
