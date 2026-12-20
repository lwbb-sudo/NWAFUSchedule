import SwiftUI
import WebKit

/// 内置浏览器：用户自己在教务网页里登录（App 不接触账号密码），
/// 进入课表页面后由 App 读取页面数据完成导入。
/// - 支持 window.open / target=_blank 新窗口（如「我的本研课表」）
/// - 支持 JS alert / confirm / prompt 弹窗
/// - 「画布模式」：按电脑屏幕尺寸排版整页，可双指缩放、拖动查看
final class WebController: NSObject, ObservableObject, WKNavigationDelegate, WKUIDelegate, WKScriptMessageHandler {
    let mainWebView: WKWebView
    /// 网页打开的新窗口（叠在主页面之上）
    @Published private(set) var popups: [WKWebView] = []

    @Published var canGoBack = false
    @Published var canGoForward = false
    @Published var isLoading = false
    @Published var progress: Double = 0
    @Published var currentURL = ""
    @Published var desktopMode = true
    @Published var canvasMode = true
    @Published var virtualWidth: CGFloat = 1280

    private(set) var captured: [CapturedResponse] = []
    private var observations: [NSKeyValueObservation] = []

    var activeWebView: WKWebView { popups.last ?? mainWebView }

    override init() {
        let config = WKWebViewConfiguration()
        config.websiteDataStore = .default() // 保留登录状态
        config.preferences.javaScriptCanOpenWindowsAutomatically = true
        config.ignoresViewportScaleLimits = true // 允许缩放禁止缩放的网页
        let ucc = WKUserContentController()
        ucc.addUserScript(WKUserScript(source: ImportScripts.hook, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        config.userContentController = ucc
        mainWebView = WKWebView(frame: .zero, configuration: config)
        super.init()
        ucc.add(WeakScriptHandler(self), name: "nwafuCapture")
        setup(mainWebView)
        bindObservations()
    }

    private func setup(_ wv: WKWebView) {
        wv.navigationDelegate = self
        wv.uiDelegate = self
        wv.allowsBackForwardNavigationGestures = true
    }

    private func bindObservations() {
        let wv = activeWebView
        observations = [
            wv.observe(\.estimatedProgress, options: [.initial]) { [weak self] w, _ in
                DispatchQueue.main.async { self?.progress = w.estimatedProgress }
            },
            wv.observe(\.isLoading, options: [.initial]) { [weak self] w, _ in
                DispatchQueue.main.async { self?.isLoading = w.isLoading }
            },
            wv.observe(\.canGoBack, options: [.initial]) { [weak self] w, _ in
                DispatchQueue.main.async { self?.refreshBack(w) }
            },
            wv.observe(\.canGoForward, options: [.initial]) { [weak self] w, _ in
                DispatchQueue.main.async { self?.canGoForward = w.canGoForward }
            },
            wv.observe(\.url, options: [.initial]) { [weak self] w, _ in
                DispatchQueue.main.async { self?.currentURL = w.url?.absoluteString ?? "" }
            },
        ]
    }

    private func refreshBack(_ w: WKWebView) {
        // 新窗口里无法后退时，「后退」= 关闭这个窗口
        canGoBack = w.canGoBack || !popups.isEmpty
    }

    // MARK: - 操作

    func load(_ string: String) {
        var s = string.trimmingCharacters(in: .whitespacesAndNewlines)
        if !s.lowercased().hasPrefix("http") { s = "https://" + s }
        guard let url = URL(string: s) else { return }
        closeAllPopups()
        mainWebView.load(URLRequest(url: url))
    }

    func goBack() {
        if activeWebView.canGoBack {
            activeWebView.goBack()
        } else if !popups.isEmpty {
            closeTopPopup()
        }
    }

    func goForward() { activeWebView.goForward() }
    func reload() { activeWebView.reload() }

    func closeTopPopup() {
        guard let top = popups.popLast() else { return }
        top.stopLoading()
        top.removeFromSuperview()
        bindObservations()
    }

    func closeAllPopups() {
        while !popups.isEmpty { closeTopPopup() }
    }

    func toggleDesktopMode() {
        desktopMode.toggle()
        if !desktopMode { canvasMode = false }
        activeWebView.reload()
    }

    func setCanvasMode(_ on: Bool) {
        canvasMode = on
        if on && !desktopMode {
            desktopMode = true
            activeWebView.reload()
        }
    }

    func clearLoginData(completion: @escaping () -> Void) {
        WKWebsiteDataStore.default().removeData(ofTypes: WKWebsiteDataStore.allWebsiteDataTypes(), modifiedSince: .distantPast) {
            completion()
        }
    }

    /// 在当前页面（含新窗口）中执行解析脚本
    @MainActor
    func collectTables() async -> (url: String, cells: [TableCell]) {
        var url = currentURL
        var cells: [TableCell] = []
        // 先当前窗口，再其他窗口
        for wv in ([activeWebView] + ([mainWebView] + popups).filter { $0 !== activeWebView }) {
            let raw: String = await withCheckedContinuation { cont in
                wv.evaluateJavaScript(ImportScripts.collect) { result, _ in
                    cont.resume(returning: (result as? String) ?? "")
                }
            }
            struct Payload: Decodable { var url: String; var cells: [TableCell] }
            if let data = raw.data(using: .utf8), let p = try? JSONDecoder().decode(Payload.self, from: data), !p.cells.isEmpty {
                if cells.isEmpty { url = p.url }
                cells += p.cells
            }
        }
        return (url, cells)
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
        if let scheme = navigationAction.request.url?.scheme?.lowercased(),
           !["http", "https", "about", "blob", "data", "javascript"].contains(scheme) {
            decisionHandler(.cancel, preferences) // 忽略唤起其他 App 的链接
            return
        }
        decisionHandler(.allow, preferences)
    }

    // MARK: - WKUIDelegate：新窗口

    func webView(_ webView: WKWebView, createWebViewWith configuration: WKWebViewConfiguration,
                 for navigationAction: WKNavigationAction, windowFeatures: WKWindowFeatures) -> WKWebView? {
        // 必须使用系统传入的 configuration，才能让 window.open 的返回值与新页面关联
        let popup = WKWebView(frame: .zero, configuration: configuration)
        setup(popup)
        popups.append(popup)
        bindObservations()
        return popup
    }

    func webViewDidClose(_ webView: WKWebView) {
        if let i = popups.firstIndex(where: { $0 === webView }) {
            popups.remove(at: i)
            webView.removeFromSuperview()
            bindObservations()
        }
    }

    // MARK: - WKUIDelegate：JS 弹窗

    func webView(_ webView: WKWebView, runJavaScriptAlertPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping () -> Void) {
        let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "好", style: .default) { _ in completionHandler() })
        present(alert) { completionHandler() }
    }

    func webView(_ webView: WKWebView, runJavaScriptConfirmPanelWithMessage message: String,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (Bool) -> Void) {
        let alert = UIAlertController(title: nil, message: message, preferredStyle: .alert)
        alert.addAction(UIAlertAction(title: "取消", style: .cancel) { _ in completionHandler(false) })
        alert.addAction(UIAlertAction(title: "确定", style: .default) { _ in completionHandler(true) })
        present(alert) { completionHandler(false) }
    }

    func webView(_ webView: WKWebView, runJavaScriptTextInputPanelWithPrompt prompt: String, defaultText: String?,
                 initiatedByFrame frame: WKFrameInfo, completionHandler: @escaping (String?) -> Void) {
        let alert = UIAlertController(title: nil, message: prompt, preferredStyle: .alert)
        alert.addTextField { $0.text = defaultText }
        alert.addAction(UIAlertAction(title: "取消", style: .cancel) { _ in completionHandler(nil) })
        alert.addAction(UIAlertAction(title: "确定", style: .default) { [weak alert] _ in
            completionHandler(alert?.textFields?.first?.text)
        })
        present(alert) { completionHandler(nil) }
    }

    /// 在最上层控制器弹出；找不到可用控制器时执行 fallback，避免网页卡死
    private func present(_ vc: UIViewController, fallback: @escaping () -> Void) {
        let scene = UIApplication.shared.connectedScenes.compactMap { $0 as? UIWindowScene }.first
        var top = scene?.windows.first(where: { $0.isKeyWindow })?.rootViewController
        while let p = top?.presentedViewController { top = p }
        if let top { top.present(vc, animated: true) } else { fallback() }
    }
}

private final class WeakScriptHandler: NSObject, WKScriptMessageHandler {
    weak var target: WKScriptMessageHandler?
    init(_ target: WKScriptMessageHandler) { self.target = target }
    func userContentController(_ c: WKUserContentController, didReceive message: WKScriptMessage) {
        target?.userContentController(c, didReceive: message)
    }
}

// MARK: - 可缩放、可拖动的画布

/// 让网页按「虚拟电脑屏幕」（如 1280 宽）排版，整页缩小到手机宽度显示，
/// 用户可以双指放大、单指拖动查看任意位置并正常点击。
final class ZoomCanvasView: UIScrollView, UIScrollViewDelegate {
    let content: UIView
    var virtualWidth: CGFloat {
        didSet { if oldValue != virtualWidth { lastSize = .zero; setNeedsLayout() } }
    }
    private var lastSize: CGSize = .zero

    init(content: UIView, virtualWidth: CGFloat) {
        self.content = content
        self.virtualWidth = virtualWidth
        super.init(frame: .zero)
        delegate = self
        bouncesZoom = true
        alwaysBounceVertical = false
        delaysContentTouches = false
        contentInsetAdjustmentBehavior = .never
        backgroundColor = .systemBackground
        content.autoresizingMask = []
        addSubview(content)

        let doubleTap = UITapGestureRecognizer(target: self, action: #selector(handleDoubleTap(_:)))
        doubleTap.numberOfTapsRequired = 2
        doubleTap.numberOfTouchesRequired = 2 // 双指双击：在全览和放大之间切换，不影响网页里的点击
        addGestureRecognizer(doubleTap)
    }

    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }

    override func layoutSubviews() {
        super.layoutSubviews()
        guard bounds.width > 0, bounds.height > 0, bounds.size != lastSize else { return }
        lastSize = bounds.size
        let vw = max(virtualWidth, bounds.width)
        let vh = vw * bounds.height / bounds.width // 与屏幕同比例，最小缩放时正好铺满
        zoomScale = 1
        content.transform = .identity
        content.frame = CGRect(x: 0, y: 0, width: vw, height: vh)
        contentSize = content.frame.size
        let minScale = bounds.width / vw
        minimumZoomScale = minScale
        maximumZoomScale = max(3, minScale * 8)
        zoomScale = minScale
        contentOffset = .zero
    }

    func viewForZooming(in scrollView: UIScrollView) -> UIView? { content }

    @objc private func handleDoubleTap(_ g: UITapGestureRecognizer) {
        if zoomScale > minimumZoomScale * 1.05 {
            setZoomScale(minimumZoomScale, animated: true)
        } else {
            let p = g.location(in: content)
            let scale = min(maximumZoomScale, minimumZoomScale * 2.5)
            let size = CGSize(width: bounds.width / scale, height: bounds.height / scale)
            zoom(to: CGRect(x: p.x - size.width / 2, y: p.y - size.height / 2, width: size.width, height: size.height), animated: true)
        }
    }
}

struct WebViewContainer: UIViewRepresentable {
    let webView: WKWebView
    let canvasMode: Bool
    let virtualWidth: CGFloat

    func makeUIView(context: Context) -> UIView {
        webView.removeFromSuperview()
        webView.transform = .identity
        if canvasMode {
            // 画布模式下缩放交给外层画布，避免两层缩放冲突
            webView.scrollView.pinchGestureRecognizer?.isEnabled = false
            return ZoomCanvasView(content: webView, virtualWidth: virtualWidth)
        } else {
            webView.scrollView.pinchGestureRecognizer?.isEnabled = true
            let host = UIView()
            webView.frame = host.bounds
            webView.autoresizingMask = [.flexibleWidth, .flexibleHeight]
            host.addSubview(webView)
            return host
        }
    }

    func updateUIView(_ uiView: UIView, context: Context) {
        if let canvas = uiView as? ZoomCanvasView { canvas.virtualWidth = virtualWidth }
    }
}
