// 사진 고르기 창(PhotosPicker)에서 받은 파일. 설계 문서 §7.5, 아이폰안 6-1.
// 받은 임시 파일은 클로저가 끝나면 지워지므로 그 안에서 바로 앱 폴더 media/ 로 복사한다.
// MainActor 아님.
import SwiftUI
import CoreTransferable
import UniformTypeIdentifiers

struct PickedFile: Transferable {
    let id: String      // 사진 id (Disk.adopt 가 만든 것)
    let rel: String     // "media/<id>.<확장자>"
    let name: String    // 원래 파일 이름 (예 IMG_1234.HEIC)

    static var transferRepresentation: some TransferRepresentation {
        FileRepresentation(importedContentType: .movie) { r in try PickedFile.adopt(r.file, video: true) }
        FileRepresentation(importedContentType: .image) { r in try PickedFile.adopt(r.file, video: false) }
    }

    private static func adopt(_ tmp: URL, video: Bool) throws -> PickedFile {
        let a = try Disk.adopt(tmp)
        let base = tmp.lastPathComponent
        let ext = tmp.pathExtension.lowercased()
        let normal = !base.isEmpty && !ext.isEmpty && !base.hasPrefix(".") && base.count <= 120
        let made = video ? "VID_\(a.id).\(ext.isEmpty ? "mp4" : ext)" : "IMG_\(a.id).\(ext.isEmpty ? "jpg" : ext)"
        return PickedFile(id: a.id, rel: a.rel, name: normal ? base : made)
    }
}
