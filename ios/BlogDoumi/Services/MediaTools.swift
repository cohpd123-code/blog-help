// 사진·영상 읽기·줄이기. 설계 문서 §7.5, 화면명세 16장, 아이폰안 6-2.
// MainActor 아님 (async 함수는 메인 밖에서 돈다). 사진 보관함 읽기 권한(PHAsset)은 쓰지 않는다.
import UIKit
import ImageIO
import AVFoundation
import UniformTypeIdentifiers

enum MediaTools {
    struct Fail: Error {}

    // 종류·촬영시각·썸네일. 사진 썸네일 실패 → nil(복사한 파일도 지움), 영상은 썸네일 없어도 넣음
    static func ingest(_ f: PickedFile) async -> MediaItem? {
        let url = Disk.url(f.rel)
        guard let kind = kindOf(f) else {
            try? FileManager.default.removeItem(at: url)
            return nil
        }
        let t = await shotTime(url, video: kind == "영상")
        var m = MediaItem(id: f.id, name: f.name, kind: kind, t: t, file: f.rel, thumb: nil)
        if let data = try? await jpeg(m, side: 360, q: 0.72), let rel = try? Disk.writeThumb(data, id: f.id) {
            m.thumb = rel
        } else if kind == "사진" {
            try? FileManager.default.removeItem(at: url)
            return nil
        }
        return m
    }

    // 사진: 회전 반영·긴 변 side 이하(키우지 않음). 영상: min(2초, 길이/2) 장면. EXIF·위치정보는 따라가지 않는다
    static func jpeg(_ m: MediaItem, side: CGFloat, q: CGFloat) async throws -> Data {
        guard let cg = await cgImage(m, maxSide: side),
              let data = UIImage(cgImage: cg).jpegData(compressionQuality: q) else { throw Fail() }
        return data
    }

    static func cgImage(_ m: MediaItem, maxSide: CGFloat) async -> CGImage? {
        guard !m.file.isEmpty else { return nil }
        let url = Disk.url(m.file)
        if m.kind == "영상" { return await videoFrame(url, at: nil, maxSide: maxSide) }
        return photo(url, maxSide: maxSide)
    }

    // 화면용(FileImage): 상대 경로만 있을 때. 확장자로 영상인지 본다
    static func cgImage(rel: String, maxSide: CGFloat) async -> CGImage? {
        let url = Disk.url(rel)
        if isMovie(url.pathExtension) { return await videoFrame(url, at: nil, maxSide: maxSide) }
        return photo(url, maxSide: maxSide)
    }

    // 릴스용 영상 장면 모음 (웹 sheet, 릴스영상고도화_V01): 4열 × 최대 16칸(16초까지 1초마다, 넘으면 ceil(길이/16)초 간격, 각 t+0.3초),
    // 칸 왼쪽 위 검은 바탕 노란 'N초', JPEG 0.8. 가로 영상 칸 폭 256, 세로 144. lo = 짧은 변 720 미만
    // off = 받은 사본(cp)의 vo: 칸 글자와 길이를 원본 기준으로 적어 AI 가 고른 시작점이 원래 기기와 같게 (웹 sheet off)
    static func sheet(_ url: URL, off: Double = 0) async -> (b64: String, dur: Double, lo: Bool)? {
        let asset = AVURLAsset(url: url)
        guard let dur: Double = (try? await asset.load(.duration)).map({ CMTimeGetSeconds($0) }), dur.isFinite, dur > 0.3,
              let track = try? await asset.loadTracks(withMediaType: .video).first,
              let props = try? await track.load(.naturalSize, .preferredTransform) else { return nil }
        let r = CGRect(origin: .zero, size: props.0).applying(props.1)
        let vw: Double = abs(r.width), vh: Double = abs(r.height)
        guard vw > 0, vh > 0 else { return nil }
        let n: Int = dur > 16 ? 24 : 16   // 웹 sheetN: 16초 넘으면 4×6 칸 (릴스구도점검_V01)
        let step: Double = max(1, ceil(dur / Double(n)))
        var ts: [Double] = []
        var t: Double = 0
        while t < dur - 0.3 && ts.count < n { ts.append(min(t + 0.3, dur - 0.1)); t += step }
        let cw: Double = vw >= vh ? 256 : 144
        let chr: Double = (cw * vh / vw).rounded()
        let ch: Double = chr > 0 ? chr : 144
        let gen = AVAssetImageGenerator(asset: asset)
        gen.appliesPreferredTrackTransform = true
        gen.maximumSize = CGSize(width: cw * 2, height: ch * 2)
        gen.requestedTimeToleranceBefore = CMTime(value: 1, timescale: 10)
        gen.requestedTimeToleranceAfter = CMTime(value: 1, timescale: 10)
        var imgs: [CGImage?] = []
        for await res in gen.images(for: ts.map { CMTime(seconds: $0, preferredTimescale: 600) }) {
            switch res {
            case .success(requestedTime: _, image: let img, actualTime: _): imgs.append(img)
            case .failure: imgs.append(nil)
            }
        }
        let fmt = UIGraphicsImageRendererFormat()
        fmt.scale = 1
        let rows: Int = (ts.count + 3) / 4
        let pic = UIGraphicsImageRenderer(size: CGSize(width: 4 * cw, height: Double(rows) * ch), format: fmt).image { c in
            for (k, s) in ts.enumerated() {
                let x: Double = Double(k % 4) * cw, y: Double = Double(k / 4) * ch
                if k < imgs.count, let img = imgs[k] { UIImage(cgImage: img).draw(in: CGRect(x: x, y: y, width: cw, height: ch)) }
                UIColor.black.setFill()
                c.fill(CGRect(x: x, y: y, width: 46, height: 24))
                NSAttributedString(string: "\(Int(s + off))초", attributes: [.font: UIFont.boldSystemFont(ofSize: 18), .foregroundColor: UIColor.yellow])
                    .draw(at: CGPoint(x: x + 4, y: y + 2))
            }
        }
        guard let data = pic.jpegData(compressionQuality: 0.8) else { return nil }
        return (data.base64EncodedString(), ((dur + off) * 10).rounded() / 10, min(vw, vh) < 720)
    }

    // 영상 한 장면. at 이 nil 이면 min(2초, 길이/2)
    static func videoFrame(_ url: URL, at sec: Double?, maxSide: CGFloat) async -> CGImage? {
        let asset = AVURLAsset(url: url)
        let gen = AVAssetImageGenerator(asset: asset)
        gen.appliesPreferredTrackTransform = true
        gen.maximumSize = CGSize(width: maxSide, height: maxSide)
        if let s = sec, s > 0 {   // 시작 지점을 고른 장면: 근처 키프레임 말고 그 초의 그림 (녹화 videoScene 과 같게, 릴스구도점검_V01)
            gen.requestedTimeToleranceBefore = CMTime(value: 1, timescale: 60)
            gen.requestedTimeToleranceAfter = CMTime(value: 1, timescale: 60)
        }
        var at: Double = sec ?? 0
        if sec == nil {
            let dur: Double = (try? await asset.load(.duration)).map { CMTimeGetSeconds($0) } ?? 0
            at = dur.isFinite && dur > 0 ? min(2, dur / 2) : 0
        }
        return try? await gen.image(at: CMTime(seconds: at, preferredTimescale: 600)).image
    }

    // ---------- 안쪽 도우미 ----------
    private static func photo(_ url: URL, maxSide: CGFloat) -> CGImage? {
        guard let src = CGImageSourceCreateWithURL(url as CFURL, nil) else { return nil }
        let props = CGImageSourceCopyPropertiesAtIndex(src, 0, nil) as? [String: Any]
        let w: Double = (props?[kCGImagePropertyPixelWidth as String] as? NSNumber)?.doubleValue ?? 0
        let h: Double = (props?[kCGImagePropertyPixelHeight as String] as? NSNumber)?.doubleValue ?? 0
        let long: Double = max(w, h)
        let side: Double = long > 0 ? min(Double(maxSide), long) : Double(maxSide)
        let opts: [CFString: Any] = [
            kCGImageSourceCreateThumbnailFromImageAlways: true,
            kCGImageSourceCreateThumbnailWithTransform: true,
            kCGImageSourceThumbnailMaxPixelSize: Int(side.rounded())]
        return CGImageSourceCreateThumbnailAtIndex(src, 0, opts as CFDictionary)
    }

    private static func isMovie(_ ext: String) -> Bool {
        guard !ext.isEmpty, let ut = UTType(filenameExtension: ext.lowercased()) else { return false }
        return ut.conforms(to: .movie)
    }

    private static func kindOf(_ f: PickedFile) -> String? {
        for ext in [(f.rel as NSString).pathExtension, (f.name as NSString).pathExtension] where !ext.isEmpty {
            guard let ut = UTType(filenameExtension: ext.lowercased()) else { continue }
            if ut.conforms(to: .movie) { return "영상" }
            if ut.conforms(to: .image) { return "사진" }
        }
        return nil
    }

    // 'YYYY:MM:DD HH:MM:SS' (사전순 = 시간순). EXIF 원본 시각 → TIFF 시각 / 영상 만든 날 → 파일 수정 시각 → 지금
    private static func shotTime(_ url: URL, video: Bool) async -> String {
        if video {
            let asset = AVURLAsset(url: url)
            if let item = try? await asset.load(.creationDate), let d = try? await item.load(.dateValue) {
                return stamp(d)
            }
        } else if let src = CGImageSourceCreateWithURL(url as CFURL, nil),
                  let props = CGImageSourceCopyPropertiesAtIndex(src, 0, nil) as? [String: Any] {
            let exif = props[kCGImagePropertyExifDictionary as String] as? [String: Any]
            let tiff = props[kCGImagePropertyTIFFDictionary as String] as? [String: Any]
            let found: [Any?] = [exif?[kCGImagePropertyExifDateTimeOriginal as String], tiff?[kCGImagePropertyTIFFDateTime as String]]
            for v in found {
                if let s = v as? String, s.range(of: "^[0-9]{4}:[0-9]{2}:[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}", options: .regularExpression) != nil {
                    return String(s.prefix(19))
                }
            }
        }
        let attrs = try? FileManager.default.attributesOfItem(atPath: url.path)
        return stamp((attrs?[.modificationDate] as? Date) ?? Date())
    }

    private static func stamp(_ d: Date) -> String {
        let f = DateFormatter()
        f.calendar = Calendar(identifier: .gregorian)
        f.locale = Locale(identifier: "en_US_POSIX")
        f.timeZone = TimeZone.current
        f.dateFormat = "yyyy:MM:dd HH:mm:ss"
        return f.string(from: d)
    }
}
