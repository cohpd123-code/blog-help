// 릴스 영상 그리기·만들기. 설계 문서 §7.6-5·§8, 서버명세 8.4, 화면명세 10-1.
// 미리보기와 저장 영상이 같은 draw 를 쓴다. 광고 배지는 모든 프레임 맨 마지막에(법적 표시).
// MainActor 아님. UIKit 그리기 함수만 쓴다(그리기 대상은 UIGraphicsPushContext 로 정함).
import UIKit
import AVFoundation

enum Reel {
    struct ReelFail: Error {}

    static let W: CGFloat = 720, H: CGFloat = 1280, u: CGFloat = 2
    private static let dark = UIColor(red: 17.0 / 255.0, green: 17.0 / 255.0, blue: 17.0 / 255.0, alpha: 1)

    // 장면 길이 (웹 b.sec || 2)
    static func secOf(_ b: Block) -> Double {
        let s = b.sec ?? 0
        return (s == 0 || !s.isFinite) ? 2 : s
    }

    // 장면마다 소스 사진 (웹 p.media.find(x => x.id === d.media[b.media - 1]?.file)). 없으면 nil = 검은 배경
    static func sceneSources(_ p: Post) -> [MediaItem?] {
        guard let d = p.draft else { return [] }
        return d.blocks.map { (b: Block) -> MediaItem? in
            guard let n = b.media, n >= 1, n <= d.media.count else { return nil }
            let f = d.media[n - 1].file
            return p.media.first(where: { $0.id == f })
        }
    }

    // 지금 UIKit 그리기 대상에 720×1280 좌표로 한 프레임
    static func draw(_ d: Draft, scene i: Int, src: CGImage?, isVideo: Bool, t: Double, sec: Double) {
        dark.setFill()
        UIRectFill(CGRect(x: 0, y: 0, width: W, height: H))
        if let src = src, src.width > 0, src.height > 0 {
            let sw = CGFloat(src.width), sh = CGFloat(src.height)
            let zoom: CGFloat = (isVideo || sec <= 0) ? 1 : 1 + 0.08 * CGFloat(t / sec)   // 사진만 1.00→1.08배
            let s: CGFloat = max(W / sw, H / sh) * zoom
            UIImage(cgImage: src).draw(in: CGRect(x: (W - sw * s) / 2, y: (H - sh * s) / 2, width: sw * s, height: sh * s))
        }
        if i == 0 && !d.title.isEmpty {
            box(d.title, y: H * 0.2, size: 26, bg: .white, fg: dark)                       // 커버 문구
        }
        if i >= 0 && i < d.blocks.count && !d.blocks[i].text.isEmpty {
            box(d.blocks[i].text, y: H * 0.74, size: 21, bg: UIColor(white: 0, alpha: 0.72), fg: .white)   // 자막
        }
        if let ad = d.ad, !ad.isEmpty { badge() }                                          // 광고 배지 (맨 위)
    }

    static func frameImage(_ d: Draft, scene i: Int, src: CGImage?, isVideo: Bool, t: Double, sec: Double, width: CGFloat) -> UIImage {
        let k: CGFloat = width / W
        let r = UIGraphicsImageRenderer(size: CGSize(width: width, height: width * H / W))
        return r.image { ctx in
            ctx.cgContext.scaleBy(x: k, y: k)
            Reel.draw(d, scene: i, src: src, isVideo: isVideo, t: t, sec: sec)
        }
    }

    // ---------- 글자 띠 (서버명세 8.4 수치 그대로) ----------
    private static func box(_ text: String, y: CGFloat, size: CGFloat, bg: UIColor, fg: UIColor) {
        let attrs: [NSAttributedString.Key: Any] = [.font: UIFont.systemFont(ofSize: size * u, weight: .heavy), .foregroundColor: fg]
        let lines: [String] = Rules.wrapText(text, max: Double(W - 56 * u)) { (s: String) -> Double in
            Double(NSAttributedString(string: s, attributes: attrs).size().width)
        }
        let lh: CGFloat = size * 1.35 * u
        for (k, line) in lines.enumerated() {
            let a = NSAttributedString(string: line, attributes: attrs)
            let ts = a.size()
            let w: CGFloat = ts.width + 20 * u
            let yy: CGFloat = y + (CGFloat(k) - CGFloat(lines.count - 1) / 2) * lh
            bg.setFill()
            UIBezierPath(roundedRect: CGRect(x: (W - w) / 2, y: yy - lh / 2, width: w, height: lh), cornerRadius: 6 * u).fill()
            a.draw(at: CGPoint(x: (W - ts.width) / 2, y: yy + u - ts.height / 2))
        }
    }

    private static func badge() {   // 흰 둥근 사각형 (14u, 18u, 44u×24u, 모서리 5u) + '광고' 13u, 중심 (36u, 30.5u)
        UIColor.white.setFill()
        UIBezierPath(roundedRect: CGRect(x: 14 * u, y: 18 * u, width: 44 * u, height: 24 * u), cornerRadius: 5 * u).fill()
        let a = NSAttributedString(string: "광고", attributes: [.font: UIFont.systemFont(ofSize: 13 * u, weight: .heavy), .foregroundColor: dark])
        let ts = a.size()
        a.draw(at: CGPoint(x: 36 * u - ts.width / 2, y: 30.5 * u - ts.height / 2))
    }

    // ---------- MP4 (H.264, 720×1280, 30fps, 6Mbps, 소리 없음) ----------
    // sources 는 d.media 순서(초안 사진 번호 b.media 가 1부터 가리킴, Store.reelSave 와 같음). 못 찾은 사진은 nil.
    // progress 는 배경에서 불림(퍼센트가 바뀔 때만).
    static func makeMP4(_ d: Draft, sources: [MediaItem?], name: String, progress: @escaping @Sendable (Double) -> Void) async throws -> URL {
        guard !d.blocks.isEmpty else { throw ReelFail() }
        let url = Disk.tempURL(name)
        let writer = try AVAssetWriter(outputURL: url, fileType: .mp4)
        let settings: [String: Any] = [
            AVVideoCodecKey: AVVideoCodecType.h264, AVVideoWidthKey: 720, AVVideoHeightKey: 1280,
            AVVideoCompressionPropertiesKey: [AVVideoAverageBitRateKey: 6_000_000, AVVideoExpectedSourceFrameRateKey: 30,
                                              AVVideoMaxKeyFrameIntervalKey: 30] as [String: Any]]
        let input = AVAssetWriterInput(mediaType: .video, outputSettings: settings)
        input.expectsMediaDataInRealTime = false
        let attrs: [String: Any] = [
            kCVPixelBufferPixelFormatTypeKey as String: Int(kCVPixelFormatType_32BGRA),
            kCVPixelBufferWidthKey as String: 720, kCVPixelBufferHeightKey as String: 1280,
            kCVPixelBufferCGImageCompatibilityKey as String: true,
            kCVPixelBufferCGBitmapContextCompatibilityKey as String: true]
        let adaptor = AVAssetWriterInputPixelBufferAdaptor(assetWriterInput: input, sourcePixelBufferAttributes: attrs)
        writer.add(input)
        guard writer.startWriting() else { throw ReelFail() }
        writer.startSession(atSourceTime: .zero)
        guard let pool = adaptor.pixelBufferPool else { writer.cancelWriting(); throw ReelFail() }   // startWriting 뒤에만 생김

        let counts: [Int] = d.blocks.map { (b: Block) -> Int in max(0, Int((secOf(b) * 30).rounded())) }
        let total: Int = max(1, counts.reduce(0, +))
        var frame = 0
        var lastPct = -1

        func put(_ i: Int, _ src: CGImage?, _ isVideo: Bool, _ t: Double, _ sec: Double) async throws {
            var pb: CVPixelBuffer? = nil
            guard CVPixelBufferPoolCreatePixelBuffer(kCFAllocatorDefault, pool, &pb) == kCVReturnSuccess, let buf = pb else { throw ReelFail() }
            CVPixelBufferLockBaseAddress(buf, [])
            guard let ctx = CGContext(data: CVPixelBufferGetBaseAddress(buf), width: 720, height: 1280, bitsPerComponent: 8,
                                      bytesPerRow: CVPixelBufferGetBytesPerRow(buf), space: CGColorSpaceCreateDeviceRGB(),
                                      bitmapInfo: CGImageAlphaInfo.premultipliedFirst.rawValue | CGBitmapInfo.byteOrder32Little.rawValue)
            else { CVPixelBufferUnlockBaseAddress(buf, []); throw ReelFail() }
            ctx.translateBy(x: 0, y: 1280); ctx.scaleBy(x: 1, y: -1)              // UIKit 좌표로
            autoreleasepool {
                UIGraphicsPushContext(ctx); Reel.draw(d, scene: i, src: src, isVideo: isVideo, t: t, sec: sec); UIGraphicsPopContext()
            }
            CVPixelBufferUnlockBaseAddress(buf, [])
            while !input.isReadyForMoreMediaData { try await Task.sleep(nanoseconds: 5_000_000) }
            _ = adaptor.append(buf, withPresentationTime: CMTime(value: CMTimeValue(frame), timescale: 30))
            if writer.status == .failed { throw ReelFail() }
            frame += 1
            let pct = frame * 100 / total
            if pct != lastPct { lastPct = pct; progress(Double(frame) / Double(total)) }
        }

        do {
            for (i, b) in d.blocks.enumerated() {
                let sec = secOf(b), n = counts[i]
                var m: MediaItem? = nil
                if let no = b.media, no >= 1, no <= sources.count { m = sources[no - 1] }
                if let m = m, m.kind == "영상" {
                    try await videoScene(m, scene: i, frames: n, sec: sec, put: put)
                } else {
                    var src: CGImage? = nil
                    if let m = m { src = await MediaTools.cgImage(m, maxSide: 1920) }   // 사진은 한 번만 읽음
                    for k in 0..<n { try await put(i, src, false, Double(k) / 30, sec) }
                }
            }
        } catch {
            if writer.status == .writing { writer.cancelWriting() }
            throw error
        }
        input.markAsFinished()
        await withCheckedContinuation { (c: CheckedContinuation<Void, Never>) in writer.finishWriting { c.resume() } }
        guard writer.status == .completed else { throw ReelFail() }
        return url
    }

    // 영상 장면: 15fps 로 뽑아 두 번씩 쓴다. 영상이 장면보다 짧으면 마지막 프레임 유지 (설계 §8)
    private static func videoScene(_ m: MediaItem, scene i: Int, frames n: Int, sec: Double,
                                   put: (Int, CGImage?, Bool, Double, Double) async throws -> Void) async throws {
        let asset = AVURLAsset(url: Disk.url(m.file))
        let gen = AVAssetImageGenerator(asset: asset)
        gen.appliesPreferredTrackTransform = true
        gen.maximumSize = CGSize(width: 1280, height: 1280)
        gen.requestedTimeToleranceBefore = CMTime(value: 1, timescale: 30)
        gen.requestedTimeToleranceAfter = CMTime(value: 1, timescale: 30)
        let dur: Double = (try? await asset.load(.duration)).map { CMTimeGetSeconds($0) } ?? 0
        let pairs = (n + 1) / 2
        var times: [CMTime] = []
        for j in 0..<pairs {
            let t = Double(j) * 2 / 30
            if dur.isFinite && t < dur { times.append(CMTime(value: CMTimeValue(j * 2), timescale: 30)) }
        }
        var last: CGImage? = nil
        var k = 0
        if !times.isEmpty {
            for await r in gen.images(for: times) {   // 순서대로 하나씩 받는다 (전부 모으지 않음)
                switch r {
                case .success(requestedTime: _, image: let img, actualTime: _): last = img
                case .failure: break
                }
                for _ in 0..<2 where k < n {
                    try await put(i, last, true, Double(k) / 30, sec)
                    k += 1
                }
            }
        }
        while k < n {
            try await put(i, last, true, Double(k) / 30, sec)
            k += 1
        }
    }
}
