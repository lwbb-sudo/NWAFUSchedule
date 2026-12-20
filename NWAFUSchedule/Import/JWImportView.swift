import SwiftUI

enum JWEntry {
    /// 西北农林科技大学 信息综合服务平台（教务「我的课表」入口在其中）
    static let defaultURL = "https://newehall.nwafu.edu.cn"
}

struct JWImportView: View {
    @EnvironmentObject private var store: ScheduleStore
    @Environment(\.dismiss) private var dismiss
    @StateObject private var web = WebController()
    @AppStorage("jwHomeURL") private var homeURL = JWEntry.defaultURL

    @State private var candidates: [ImportCandidate] = []
    @State private var showPreview = false
    @State private var showFailure = false
    @State private var debugDump = ""
    @State private var showURLInput = false
    @State private var urlInput = ""
    @State private var working = false
    @AppStorage("jwTipSeen") private var tipSeen = false
    @State private var tipExpanded = true

    var body: some View {
        NavigationStack {
            VStack(spacing: 0) {
                tip
                if web.isLoading {
                    ProgressView(value: web.progress).progressViewStyle(.linear)
                }
                WebViewContainer(webView: web.activeWebView, canvasMode: web.canvasMode, virtualWidth: web.virtualWidth)
                    .id("\(web.popups.count)-\(web.canvasMode)")
                    .overlay(alignment: .topTrailing) {
                        if !web.popups.isEmpty {
                            Button {
                                web.closeTopPopup()
                            } label: {
                                Label("关闭此窗口", systemImage: "xmark.circle.fill")
                                    .font(.footnote.weight(.semibold))
                                    .padding(.horizontal, 10)
                                    .padding(.vertical, 6)
                                    .background(.ultraThinMaterial, in: Capsule())
                            }
                            .padding(8)
                        }
                    }
                Divider()
                bottomBar
            }
            .navigationTitle("从教务导入")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .cancellationAction) {
                    Button("关闭") { dismiss() }
                }
                ToolbarItem(placement: .confirmationAction) {
                    Button {
                        Task { await runImport() }
                    } label: {
                        if working { ProgressView() } else { Text("导入").bold() }
                    }
                    .disabled(working)
                }
            }
            .onAppear {
                if tipSeen { tipExpanded = false }
                tipSeen = true
                if web.currentURL.isEmpty { web.load(homeURL) }
            }
            .sheet(isPresented: $showPreview) {
                ImportPreviewView(candidates: candidates,
                                  initialStart: store.settings.semesterStart,
                                  initialWeeks: store.settings.totalWeeks) { dismiss() }
            }
            .alert("没有识别到课表", isPresented: $showFailure) {
                Button("复制调试数据") { UIPasteboard.general.string = debugDump }
                Button("好", role: .cancel) {}
            } message: {
                Text("请确认已进入「我的课表」页面、选好学期并且课程已经显示出来，再点一次导入。\n若仍失败，可复制调试数据（不含密码）发给开发者适配。")
            }
            .alert("打开网址", isPresented: $showURLInput) {
                TextField("https://", text: $urlInput)
                    .textInputAutocapitalization(.never)
                    .autocorrectionDisabled()
                Button("打开") {
                    homeURL = urlInput
                    web.load(urlInput)
                }
                Button("取消", role: .cancel) {}
            }
        }
    }

    private var tip: some View {
        VStack(alignment: .leading, spacing: 4) {
            Button {
                withAnimation { tipExpanded.toggle() }
            } label: {
                HStack {
                    Image(systemName: "info.circle.fill")
                    Text("导入步骤").bold()
                    Spacer()
                    Image(systemName: tipExpanded ? "chevron.up" : "chevron.down")
                }
            }
            if tipExpanded {
                Text("① 用学号和统一身份认证密码登录\n② 进入「我的本研课表」（或学生课表查询），选好学期\n③ 课程显示出来后，点右上角「导入」\n页面可双指缩放、单指拖动；双指双击可在全览/放大之间切换。\n密码只在学校网页中输入，App 不会读取或保存。")
                    .font(.caption)
                    .fixedSize(horizontal: false, vertical: true)
            }
        }
        .font(.subheadline)
        .foregroundStyle(.blue)
        .padding(10)
        .background(Color.blue.opacity(0.08))
    }

    private var bottomBar: some View {
        HStack(spacing: 28) {
            Button { web.goBack() } label: { Image(systemName: "chevron.backward") }
                .disabled(!web.canGoBack)
            Button { web.goForward() } label: { Image(systemName: "chevron.forward") }
                .disabled(!web.canGoForward)
            Button { web.reload() } label: { Image(systemName: "arrow.clockwise") }
            Button { web.load(homeURL) } label: { Image(systemName: "house") }
            Menu {
                Toggle(isOn: Binding(get: { web.canvasMode }, set: { web.setCanvasMode($0) })) {
                    Label("缩放画布（可拖动、双指缩放）", systemImage: "arrow.up.left.and.arrow.down.right")
                }
                if web.canvasMode {
                    Picker("页面宽度", selection: $web.virtualWidth) {
                        Text("1024（字更大）").tag(CGFloat(1024))
                        Text("1280").tag(CGFloat(1280))
                        Text("1440（推荐）").tag(CGFloat(1440))
                        Text("1680（显示更多）").tag(CGFloat(1680))
                    }
                }
                Button(web.desktopMode ? "切换为手机版网页" : "切换为电脑版网页") { web.toggleDesktopMode() }
                Button("打开其他网址…") {
                    urlInput = web.currentURL.isEmpty ? homeURL : web.currentURL
                    showURLInput = true
                }
                Button("恢复默认入口") {
                    homeURL = JWEntry.defaultURL
                    web.load(homeURL)
                }
                Button("清除登录状态", role: .destructive) {
                    web.clearLoginData { web.load(homeURL) }
                }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
        }
        .font(.title3)
        .padding(.vertical, 10)
        .frame(maxWidth: .infinity)
        .background(.bar)
    }

    @MainActor
    private func runImport() async {
        working = true
        defer { working = false }
        let page = await web.collectTables()
        let list = CourseImportParser.candidates(captured: web.captured, cells: page.cells)
        if list.isEmpty {
            debugDump = DebugDump.make(url: page.url, captured: web.captured, cells: page.cells)
            showFailure = true
        } else {
            candidates = list
            showPreview = true
        }
    }
}

enum DebugDump {
    static func make(url: String, captured: [CapturedResponse], cells: [TableCell]) -> String {
        struct Dump: Encodable {
            var url: String
            var captured: [CapturedResponse]
            var cells: [TableCell]
        }
        let trimmed = captured.suffix(8).map { CapturedResponse(url: $0.url, body: String($0.body.prefix(30000))) }
        let enc = JSONEncoder()
        enc.outputFormatting = [.prettyPrinted]
        guard let data = try? enc.encode(Dump(url: url, captured: trimmed, cells: Array(cells.prefix(200)))) else { return url }
        return String(data: data, encoding: .utf8) ?? url
    }
}
