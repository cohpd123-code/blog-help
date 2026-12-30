// 사진·영상·릴스 미리보기 뷰. 설계 문서 §7.5·§8, 아이폰안 6-2·8-1.
import SwiftUI
import AVKit
import AVFoundation
import UIKit

// 파일 사진 (AsyncImage 안 씀). 부모가 .frame + .clipped() 로 크기를 정한다
struct FileImage: View {
    let rel: String?
    let maxSide: CGFloat
    @State private var img: UIImage? = nil

    init(rel: String?, maxSide: CGFloat) {
        self.rel = rel
        self.maxSide = maxSide
    }

    var body: some View {
        ZStack {
            if let img = img {
                Image(uiImage: img).resizable().scaledToFill()
            } else {
                Rectangle().fill(Theme.fill).aspectRatio(1, contentMode: .fit)
            }
        }
        .task(id: rel) {
            guard let r = rel, !r.isEmpty else { img = nil; return }
            let cg: CGImage? = await MediaTools.cgImage(rel: r, maxSide: maxSide)
            img = cg.map { UIImage(cgImage: $0) }
        }
    }
}

// 영상 (AVPlayer 는 onAppear 에서 한 번만 만든다 — body 안에서 만들지 않음)
struct VideoBox: View {
    let rel: String
    @State private var player: AVPlayer? = nil

    init(rel: String) { self.rel = rel }

    var body: some View {
        VideoPlayer(player: player)
            .onAppear {
                if player == nil { player = AVPlayer(url: Disk.url(rel)) }
            }
            .onDisappear { player?.pause() }
    }
}

private struct ReelPreviewKey: Equatable {
    let draft: Draft?
    let media: [MediaItem?]
}

// 릴스 미리보기: 정지 = 장면0 t=0. store.playKey 가 바뀌면 처음부터 재생(영상 장면은 그 영상 첫 장면 정지 그림)
@MainActor struct ReelPreview: View {
    let post: Post
    let width: CGFloat
    @EnvironmentObject var store: Store
    @State private var srcs: [CGImage?] = []
    @State private var vids: [Bool] = []
    @State private var tones: [[Double]?] = []   // 장면마다 명암 펴기 값 (Reel.toneSee)
    @State private var fulls: [Double] = []      // 원본이 읽은 그림보다 몇 배 큰지 (Reel.fullOf)
    @State private var aims: [Double?] = []   // 장면마다 주인공 위치 (Reel.aimSee)
    @State private var still: UIImage? = nil
    @State private var start: Date? = nil
    @State private var ended = false

    init(post: Post, width: CGFloat) {
        self.post = post
        self.width = width
    }

    var body: some View {
        screen
            .frame(width: width, height: width * 16 / 9)
            .background(Color(red: 17.0 / 255.0, green: 17.0 / 255.0, blue: 17.0 / 255.0))
            .clipShape(RoundedRectangle(cornerRadius: width * 14 / 180))
            .task(id: ReelPreviewKey(draft: post.draft, media: Reel.sceneSources(post))) { await load() }
            .onChange(of: store.playKey) {
                start = Date()
                ended = false
            }
            .onChange(of: store.stillKey) {
                start = nil
                ended = false
            }
            .task(id: start) { await stopLater() }
    }

    @ViewBuilder private var screen: some View {
        if let s = start {
            TimelineView(.animation(minimumInterval: 1.0 / 30, paused: ended)) { tl in
                Image(uiImage: picture(tl.date.timeIntervalSince(s))).resizable()
            }
        } else if let img = still {
            Image(uiImage: img).resizable()
        } else {
            Color.clear
        }
    }

    private func load() async {
        guard let d = post.draft else { still = nil; return }
        var imgs: [CGImage?] = []
        var kinds: [Bool] = []
        var bigs: [Double] = []
        for (j, m) in Reel.sceneSources(post).enumerated() {
            var cg: CGImage? = nil
            let video = m?.kind == "영상"
            if let m = m {
                if video {   // 시작 지점을 옮긴 장면은 그 초의 그림 (R-03)
                    var st: Double = j < d.blocks.count ? max(0, (d.blocks[j].start ?? 0) - m.clipOff) : 0   // 받은 사본은 vo 초 뒤부터
                    if st > 0, j < d.blocks.count, let dur = try? await AVURLAsset(url: Disk.url(m.file)).load(.duration) {   // 녹화와 같게 끝에서 장면 길이만큼 앞으로 (Reel videoScene)
                        st = max(0, min(st, CMTimeGetSeconds(dur) - Reel.secOf(d.blocks[j])))
                    }
                    cg = await MediaTools.videoFrame(Disk.url(m.file), at: st, maxSide: 480)
                } else {
                    cg = await MediaTools.cgImage(m, maxSide: 480)   // ponytail: 장면마다 긴 변 480 (화면 폭 180pt 미리보기엔 충분)
                }
            }
            imgs.append(cg)
            kinds.append(video)
            bigs.append(await Reel.fullOf(m, cg))
        }
        srcs = imgs
        vids = kinds
        fulls = bigs
        tones = imgs.indices.map { Reel.toneSee(imgs[$0], video: kinds[$0]) }
        aims = imgs.indices.map { Reel.aimSee(imgs[$0], near: $0 < d.blocks.count ? d.blocks[$0].x : nil) }
        let sec0: Double = d.blocks.first.map { Reel.secOf($0) } ?? 2
        let src0: CGImage? = imgs.isEmpty ? nil : imgs[0]
        still = Reel.frameImage(d, scene: 0, src: src0, isVideo: kinds.first ?? false, t: 0, sec: sec0, width: width, cx: aims.first ?? nil, tone: tones.first ?? nil, big: bigs.first ?? 1)
    }

    private func stopLater() async {
        guard start != nil, let d = post.draft else { return }
        var total: Double = d.blocks.reduce(0.0) { (a: Double, b: Block) -> Double in a + Reel.secOf(b) }
        if d.hasCard { total += Rules.cardSec(d) }   // 마지막 '한 장 정리'
        try? await Task.sleep(nanoseconds: UInt64(max(0, total) * 1_000_000_000))
        if !Task.isCancelled { ended = true }
    }

    // 재생 시작 후 e 초의 그림
    private func picture(_ e: Double) -> UIImage {
        guard let d = post.draft, !d.blocks.isEmpty else { return still ?? UIImage() }
        let all: Double = d.blocks.reduce(0.0) { (a: Double, b: Block) -> Double in a + Reel.secOf(b) }
        if d.hasCard && e >= all {   // 마지막 '한 장 정리' (마지막 장면 그림을 흐리게 깔고)
            let last: CGImage? = srcs.last ?? nil, sec: Double = Rules.cardSec(d)
            return Reel.frameImage(d, scene: d.blocks.count, src: last, isVideo: false, t: min(e - all, sec), sec: sec, width: width)
        }
        var left: Double = max(0, e)
        var i = 0
        while i < d.blocks.count - 1 && left >= Reel.secOf(d.blocks[i]) {
            left -= Reel.secOf(d.blocks[i])
            i += 1
        }
        let sec = Reel.secOf(d.blocks[i])
        let src: CGImage? = i < srcs.count ? srcs[i] : nil
        let video: Bool = i < vids.count ? vids[i] : false
        return Reel.frameImage(d, scene: i, src: src, isVideo: video, t: min(left, sec), sec: sec, width: width, cx: i < aims.count ? aims[i] : nil, tone: i < tones.count ? tones[i] : nil, big: i < fulls.count ? fulls[i] : 1)
    }
}
