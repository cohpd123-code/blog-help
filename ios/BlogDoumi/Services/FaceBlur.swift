// 사진 속 얼굴만 모자이크 (아이 얼굴 가리기). 기기 안에서만 처리하고 서버로 보내지 않는다. MainActor 아님.
import UIKit
import Vision
import CoreImage
import CoreImage.CIFilterBuiltins

enum FaceBlur {
    /// 얼굴 부분만 모자이크한 JPEG. 얼굴을 못 찾거나 읽지 못하면 nil
    static func jpeg(_ url: URL) -> Data? {
        guard let img = CIImage(contentsOf: url, options: [.applyOrientationProperty: true]) else { return nil }
        let ext = img.extent
        guard ext.width > 0, ext.height > 0, ext.width.isFinite, ext.height.isFinite else { return nil }
        let req = VNDetectFaceRectanglesRequest()
        do { try VNImageRequestHandler(ciImage: img, options: [:]).perform([req]) } catch { return nil }
        let faces: [CGRect] = (req.results ?? []).map { $0.boundingBox }
        guard !faces.isEmpty else { return nil }

        // 모자이크 판: 사진 긴 변의 1/40 크기 칸 (작은 얼굴은 통째로 한두 칸이 됨)
        let pix = CIFilter.pixellate()
        pix.inputImage = img.clampedToExtent()
        pix.scale = Float(max(8, max(ext.width, ext.height) / 40))
        pix.center = CGPoint(x: ext.midX, y: ext.midY)
        guard let mosaic = pix.outputImage?.cropped(to: ext) else { return nil }

        // 가릴 자리: 얼굴 상자를 사방 25% 넓혀 흰색 (머리카락·턱까지)
        var mask = CIImage(color: CIColor(red: 0, green: 0, blue: 0)).cropped(to: ext)
        for b in faces {
            let r = VNImageRectForNormalizedRect(b, Int(ext.width), Int(ext.height))
            let wide = r.insetBy(dx: -r.width * 0.25, dy: -r.height * 0.25).offsetBy(dx: ext.minX, dy: ext.minY)
            mask = CIImage(color: CIColor(red: 1, green: 1, blue: 1)).cropped(to: wide).composited(over: mask)
        }
        let blend = CIFilter.blendWithMask()
        blend.inputImage = mosaic
        blend.backgroundImage = img
        blend.maskImage = mask
        guard let out = blend.outputImage?.cropped(to: ext),
              let cg = CIContext().createCGImage(out, from: ext) else { return nil }
        return UIImage(cgImage: cg).jpegData(compressionQuality: 0.92)
    }
}
