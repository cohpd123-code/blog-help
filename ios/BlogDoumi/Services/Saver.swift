// 사진·영상을 사진 앱에 저장. 설계 문서 §5.7(saveName)·§7.5, 화면명세 12-3 savePhotos, 아이폰안 7-4.
// MainActor 아님.
import UIKit
import Photos
import UniformTypeIdentifiers

enum Saver {
    // '사진 추가만' 권한. 처음이면 시스템 창이 뜬다
    static func canSave() async -> Bool {
        let s = await PHPhotoLibrary.requestAuthorization(for: .addOnly)
        return s == .authorized || s == .limited
    }

    // usedMedia 순서 k(1부터). 사진은 4096·0.92 로 다시 인코딩(위치정보 빠짐), 실패하면 kept++ 후 원본.
    // 영상은 원본 그대로. 지워진 사진은 건너뛰되 번호는 소모(exportText 의 [사진 03~05] 번호와 같음).
    static func exportFiles(_ p: Post) async -> (urls: [URL], kept: Int) {
        guard let d = p.draft else { return ([], 0) }
        let fm = FileManager.default
        let dir = fm.temporaryDirectory.appendingPathComponent(UUID().uuidString, isDirectory: true)
        try? fm.createDirectory(at: dir, withIntermediateDirectories: true)
        var urls: [URL] = []
        var kept = 0
        for (i, mm) in Rules.usedMedia(d).enumerated() {
            guard let m = p.media.first(where: { $0.id == mm.file }), !m.file.isEmpty else { continue }   // 기기에 원본이 없는 사진(다른 기기)은 저장 안 함
            let k = i + 1
            let name = m.name.replacingOccurrences(of: "/", with: "_")
            if m.kind == "사진" {
                if let data = try? await MediaTools.jpeg(m, side: 4096, q: 0.92) {
                    let u = dir.appendingPathComponent(Rules.saveName(Rules.titleOf(p), k, name, jpeg: true))
                    if (try? data.write(to: u, options: .atomic)) != nil {
                        urls.append(u)
                        continue
                    }
                }
                kept += 1
            }
            let u = dir.appendingPathComponent(Rules.saveName(Rules.titleOf(p), k, name, jpeg: false))
            if (try? fm.copyItem(at: Disk.url(m.file), to: u)) != nil { urls.append(u) }
        }
        return (urls, kept)
    }

    // 01 → 02 … 순서대로 한 장씩 (한 번에 묶으면 순서가 섞일 수 있음)
    static func toPhotos(_ urls: [URL]) async throws {
        for url in urls {
            let video: Bool = UTType(filenameExtension: url.pathExtension.lowercased())?.conforms(to: .movie) ?? false
            let fileName = url.lastPathComponent
            try await PHPhotoLibrary.shared().performChanges {
                let o = PHAssetResourceCreationOptions()
                o.originalFilename = fileName
                PHAssetCreationRequest.forAsset().addResource(with: video ? .video : .photo, fileURL: url, options: o)
            }
        }
    }
}
