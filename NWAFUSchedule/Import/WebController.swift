import SwiftUI
import WebKit

/// 内置浏览器：用户自己在教务网页里登录（App 不接触账号密码），
/// 进入课表页面后由 App 读取页面数据完成导入。
final class WebController: NSObject, ObservableObject, WKNavigationDelegate, WKScriptMessageHandler {
    let webView: WKWebView
    @Published var canGoBack = false
    @Published var canGoForward = false
    @Published var isLoading = false
    @Published var progress: Double = 0
    @Published var currentURL = ""
    @Published var desktopMode = true

    private(set) var captured: [CapturedResponse] = []
    private var observations: [NSKeyValueObservation] = []

    override init() {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default() // 保留登录状态
        let ucc = WKUserContentController()
        ucc.addUserScript(WKUserScript(source: ImportScripts.hook, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        config.userContentController = ucc
        webView = WKWebView(frame: .zero, configuration: config)
        super.init()
        ucc.add(WeakScriptHandler(self), name: "nwafuCapture")
        webView.navigationDelegate = self
        webView.allowsBackForwardNavigationGestures = true

        observations = [
            webView.observe(\.estimatedProgress) { [weak self] wv, _ in
                DispatchQueue.main.async { self?.progress = wv.estimatedProgress }
            },
            webView.observe(\.isLoading) { [weak self] wv, _ in
                DispatchQueue.main.async { self?.isLoading = wv.isLoading }
            },
            webView.observe(\.canGoBack) { [weak self] wv, _ in
                DispatchQueue.main.async { self?.canGoBack = wv.canGoBack }
            },
            webView.observe(\.canGoForward) { [weak self] wv, _ in
                DispatchQueue.main.async { self?.canGoForward = wv.canGoForward }
            },
            webView.observe(\.url) { [weak self] wv, _ in
                DispatchQueue.main.async { self?.currentURL = wv.url?.absoluteString ?? "" }
            },
        ]
    }

    func load(_ string: String) {
        var s = string.trimmingCharacters(in: .whitespacesAndNewlines)
        if !s.lowercased().hasPrefix("http") { s = "https://" + s }
        guard let url = URL(string: s) else { return }
        webView.load(URLRequest(url: url))
    }

    func toggleDesktopMode() {
        desktopMode.toggle()
        webView.reload()
    }

    func clearLoginData(completion: @escaping () -> Void) {
        let store = WKWebsiteDataStore.default()
        store.removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince: .distantPast) {
            completion()
        }
    }

    /// 在页面中执行解析脚本，返回当前网址与表格格子
    @MainActor
    func collectTables() async -> (url: String, cells: [TableCell]) {
        let raw: String = await withCheckedContinuation { cont in
            webView.evaluateJavaScript(ImportScripts.collect) { result, _ in
                cont.resume(returning: (result as? String) ?? "")
            }
        }
        struct Payload: Decodable { var url: String; var cells: [TableCell] }
        guard let data = raw.data(using: .utf8),
              let p = try? JSONDecoder().decode(Payload.self, from: data) else {
            return (currentURL, [])
        }
        return (p.url, p.cells)
    }

    // MARK: - WKScriptMessageHandler

    func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
        guard let dict = message.body as? [String: Any], let body = dict["body"] as? String else { return }
        captured.append(CapturedResponse(url: dict["url"] as? String ?? "", body: body))
        if captured.count > 40 { captured.removeFirst(captured.count - 40) }
    }

    // MARK: - WKNavigationDelegate

    func webView(_ webView: WKWebView, decidePolicyFor navigationAction: WKNavigationAction,
                 preferences: WKWebpagePreferences,
                 decisionHandler: @escaping (WKNavigationActionPolicy, WKWebpagePreferences) -> Void) {
        preferences.preferredContentMode = desktopMode ? .desktop : .mobile
        // 处理 target=_blank 的链接：在当前页面打开
        if navigationAction.targetFrame == nil {
            webView.load(navigationAction.request)
            decisionHandler(.cancel, preferences)
            return
        }
        decisionHandler(.allow, preferences)
    }
}

private final class WeakScriptHandler: NSObject, WKScriptMessageHandler {
    weak var target: WKScriptMessageHandler?
    init(_ target: WKScriptMessageHandler) { self.target = target }
    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(c, didReceive: message)
    }
}

struct WebViewContainer: UIViewRepresentable {
    let webView: WKWebView
    func makeUIView(context: Context) -> WKWebView { webView }
    func updateUIView(_ uiView: WKWebView, context: Context) {}
}
