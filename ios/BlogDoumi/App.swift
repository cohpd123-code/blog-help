// 블로그도우미 아이폰 앱: 블로그도우미 웹 주소를 앱 화면 안에서 연다.
// 화면·기능은 전부 웹에 있어서, 웹을 고치면 앱은 다시 만들 필요 없이 바로 바뀐다.
import SwiftUI
import WebKit

// ▼ Render 에 배포한 내 주소. 바뀌면 이 한 줄만 고치고 GitHub 에 다시 올린다.
let siteURL = URL(string: "https://blog-doumi.onrender.com")!

@main struct BlogDoumiApp: App {
    var body: some Scene { WindowGroup { Web().ignoresSafeArea() } }
}

struct Web: UIViewRepresentable {
    func makeCoordinator() -> Coordinator { Coordinator() }

    func makeUIView(context: Context) -> WKWebView {
        let w = WKWebView(frame: .zero, configuration: WKWebViewConfiguration())
        w.uiDelegate = context.coordinator
        w.navigationDelegate = context.coordinator
        w.allowsBackForwardNavigationGestures = true
        w.load(URLRequest(url: siteURL))
        return w
    }

    func updateUIView(_ w: WKWebView, context: Context) {}

    final class Coordinator: NSObject, WKUIDelegate, WKNavigationDelegate, WKDownloadDelegate {
        var paths: [ObjectIdentifier: URL] = [:]
        var done: [URL] = []

        // 새 창 링크(네이버 글쓰기 열기 등)는 사파리·네이버 앱으로 넘긴다
        func webView(_ w: WKWebView, createWebViewWith c: WKWebViewConfiguration, for a: WKNavigationAction, windowFeatures f: WKWindowFeatures) -> WKWebView? {
            if let u = a.request.url { UIApplication.shared.open(u) }
            return nil
        }

        func webView(_ w: WKWebView, decidePolicyFor a: WKNavigationAction, decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            if a.shouldPerformDownload { return decisionHandler(.download) }  // 백업·사진 저장 (<a download>)
            if a.navigationType == .linkActivated, let u = a.request.url, u.host != nil, u.host != siteURL.host {
                UIApplication.shared.open(u)  // 다른 사이트 링크도 밖에서 연다
                return decisionHandler(.cancel)
            }
            decisionHandler(.allow)
        }

        func webView(_ w: WKWebView, navigationAction: WKNavigationAction, didBecome d: WKDownload) { d.delegate = self }
        func webView(_ w: WKWebView, navigationResponse: WKNavigationResponse, didBecome d: WKDownload) { d.delegate = self }

        func download(_ d: WKDownload, decideDestinationUsing r: URLResponse, suggestedFilename name: String, completionHandler: @escaping (URL?) -> Void) {
            let u = FileManager.default.temporaryDirectory.appendingPathComponent(name)
            try? FileManager.default.removeItem(at: u)
            paths[ObjectIdentifier(d)] = u
            completionHandler(u)
        }

        // 받은 파일은 공유 창으로 띄워 '파일에 저장'·'이미지 저장'을 고르게 한다.
        // ponytail: 여러 장을 한꺼번에 받으면 0.7초 안에 끝난 것만 한 창에 묶는다. 늦게 끝난 건 창이 한 번 더 뜬다.
        func downloadDidFinish(_ d: WKDownload) {
            guard let u = paths.removeValue(forKey: ObjectIdentifier(d)) else { return }
            done.append(u)
            guard done.count == 1 else { return }
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.7) { [self] in
                let sheet = UIActivityViewController(activityItems: done, applicationActivities: nil)
                done = []
                top()?.present(sheet, animated: true)
            }
        }

        // 웹의 alert()·confirm() 은 앱이 직접 띄워 줘야 보인다 (글 지우기 확인 등)
        func webView(_ w: WKWebView, runJavaScriptAlertPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping () -> Void) {
            let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
            a.addAction(UIAlertAction(title: "확인", style: .default) { _ in completionHandler() })
            if let t = top() { t.present(a, animated: true) } else { completionHandler() }
        }

        func webView(_ w: WKWebView, runJavaScriptConfirmPanelWithMessage m: String, initiatedByFrame f: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
            let a = UIAlertController(title: nil, message: m, preferredStyle: .alert)
            a.addAction(UIAlertAction(title: "취소", style: .cancel) { _ in completionHandler(false) })
            a.addAction(UIAlertAction(title: "확인", style: .default) { _ in completionHandler(true) })
            if let t = top() { t.present(a, animated: true) } else { completionHandler(false) }
        }

        func top() -> UIViewController? {
            var v = UIApplication.shared.connectedScenes.compactMap { ($0 as? UIWindowScene)?.keyWindow }.first?.rootViewController
            while let p = v?.presentedViewController { v = p }
            return v
        }
    }
}
