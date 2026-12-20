package com.nwafu.schedule.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.os.Message
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.JsPromptResult
import android.webkit.JsResult
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import com.nwafu.schedule.importdata.CapturedResponse
import com.nwafu.schedule.importdata.CourseImportParser
import com.nwafu.schedule.importdata.ImportCandidate
import com.nwafu.schedule.importdata.ImportScripts
import com.nwafu.schedule.importdata.TableCell
import com.nwafu.schedule.model.AppSettings
import com.nwafu.schedule.store.ScheduleStore
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.coroutines.resume

private const val DESKTOP_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

private sealed interface JsDialogState {
    data class Alert(val message: String, val result: JsResult) : JsDialogState
    data class Confirm(val message: String, val result: JsResult) : JsDialogState
    data class Prompt(val message: String, val defaultValue: String, val result: JsPromptResult) : JsDialogState
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun JWImportScreen(
    store: ScheduleStore,
    onClose: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snapshot by store.state.collectAsState()
    val homeURL = snapshot.settings.jwHomeURL

    var tipExpanded by remember { mutableStateOf(!snapshot.settings.jwTipSeen) }
    LaunchedEffect(Unit) {
        if (!snapshot.settings.jwTipSeen) {
            store.updateSettings { it.copy(jwTipSeen = true) }
        }
    }

    var desktopMode by remember { mutableStateOf(true) }
    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(false) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var currentURL by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var moreMenuExpanded by remember { mutableStateOf(false) }
    var showURLInput by remember { mutableStateOf(false) }
    var urlInput by remember { mutableStateOf(homeURL) }
    var previewCandidates by remember { mutableStateOf<List<ImportCandidate>?>(null) }
    var failureDump by remember { mutableStateOf<String?>(null) }
    var jsDialog by remember { mutableStateOf<JsDialogState?>(null) }

    val captured = remember { CopyOnWriteArrayList<CapturedResponse>() }
    val bridge = remember {
        object {
            @JavascriptInterface
            fun capture(url: String?, body: String?) {
                if (body.isNullOrEmpty()) return
                captured.add(CapturedResponse(url.orEmpty(), body))
                while (captured.size > 40) {
                    runCatching { captured.removeAt(0) }
                }
            }
        }
    }

    val popups = remember { mutableStateListOf<WebView>() }
    val mainHolder = remember { arrayOfNulls<WebView>(1) }

    fun activeWebView(): WebView = popups.lastOrNull() ?: requireNotNull(mainHolder[0])

    fun refreshNavState() {
        val wv = popups.lastOrNull() ?: mainHolder[0] ?: return
        canGoBack = wv.canGoBack() || popups.isNotEmpty()
        canGoForward = wv.canGoForward()
        currentURL = wv.url.orEmpty()
    }

    fun applyDesktopSetting(wv: WebView, desktop: Boolean) {
        wv.settings.apply {
            userAgentString = if (desktop) DESKTOP_UA else WebSettings.getDefaultUserAgent(context)
            useWideViewPort = desktop
            loadWithOverviewMode = desktop
            setSupportZoom(true)
            builtInZoomControls = true
            displayZoomControls = false
        }
    }

    fun configureWebView(wv: WebView) {
        wv.layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        )
        wv.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            databaseEnabled = true
            javaScriptCanOpenWindowsAutomatically = true
            setSupportMultipleWindows(true)
            mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
        }
        applyDesktopSetting(wv, desktopMode)
        val cm = CookieManager.getInstance()
        cm.setAcceptCookie(true)
        cm.setAcceptThirdPartyCookies(wv, true)

        wv.addJavascriptInterface(bridge, "NwafuBridge")
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            runCatching {
                WebViewCompat.addDocumentStartJavaScript(wv, ImportScripts.hook, setOf("*"))
            }
        }

        wv.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val scheme = request?.url?.scheme?.lowercase() ?: return false
                // 忽略唤起其他 App 的自定义 scheme
                return scheme !in setOf("http", "https", "about", "blob", "data", "javascript")
            }

            override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                if (view === activeWebView()) {
                    isLoading = true
                    currentURL = url.orEmpty()
                }
                view?.evaluateJavascript(ImportScripts.hook, null)
                refreshNavState()
            }

            override fun onPageFinished(view: WebView?, url: String?) {
                if (view === activeWebView()) {
                    isLoading = false
                    currentURL = url.orEmpty()
                }
                view?.evaluateJavascript(ImportScripts.hook, null)
                CookieManager.getInstance().flush()
                refreshNavState()
            }
        }

        wv.webChromeClient = object : WebChromeClient() {
            override fun onProgressChanged(view: WebView?, newProgress: Int) {
                if (view === activeWebView()) {
                    progress = newProgress
                    isLoading = newProgress in 1..99
                }
            }

            override fun onCreateWindow(
                view: WebView?,
                isDialog: Boolean,
                isUserGesture: Boolean,
                resultMsg: Message?
            ): Boolean {
                val transport = resultMsg?.obj as? WebView.WebViewTransport ?: return false
                val popup = WebView(context)
                configureWebView(popup)
                popups.add(popup)
                transport.webView = popup
                resultMsg.sendToTarget()
                refreshNavState()
                return true
            }

            override fun onCloseWindow(window: WebView?) {
                if (window != null && popups.remove(window)) {
                    window.stopLoading()
                    window.destroy()
                    refreshNavState()
                }
            }

            override fun onJsAlert(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                if (result == null) return false
                jsDialog = JsDialogState.Alert(message.orEmpty(), result)
                return true
            }

            override fun onJsConfirm(view: WebView?, url: String?, message: String?, result: JsResult?): Boolean {
                if (result == null) return false
                jsDialog = JsDialogState.Confirm(message.orEmpty(), result)
                return true
            }

            override fun onJsPrompt(
                view: WebView?,
                url: String?,
                message: String?,
                defaultValue: String?,
                result: JsPromptResult?
            ): Boolean {
                if (result == null) return false
                jsDialog = JsDialogState.Prompt(message.orEmpty(), defaultValue.orEmpty(), result)
                return true
            }
        }
    }

    val mainWebView = remember {
        WebView(context).also { wv ->
            mainHolder[0] = wv
            configureWebView(wv)
            val target = homeURL.trim().let { if (it.startsWith("http", ignoreCase = true)) it else "https://$it" }
            wv.loadUrl(target)
        }
    }

    fun closeTopPopup() {
        val top = popups.removeLastOrNull() ?: return
        top.stopLoading()
        top.destroy()
        refreshNavState()
    }

    fun loadUrlInMain(raw: String) {
        var s = raw.trim()
        if (!s.startsWith("http", ignoreCase = true)) s = "https://$s"
        while (popups.isNotEmpty()) closeTopPopup()
        mainWebView.loadUrl(s)
    }

    DisposableEffect(Unit) {
        onDispose {
            popups.forEach { runCatching { it.destroy() } }
            popups.clear()
            runCatching { mainWebView.destroy() }
        }
    }

    BackHandler(enabled = previewCandidates == null) {
        val wv = activeWebView()
        when {
            wv.canGoBack() -> wv.goBack()
            popups.isNotEmpty() -> closeTopPopup()
            else -> onClose()
        }
    }

    previewCandidates?.let { cands ->
        ImportPreviewScreen(
            store = store,
            candidates = cands,
            onCancel = { previewCandidates = null },
            onFinish = {
                previewCandidates = null
                onClose()
            }
        )
        return
    }

    suspend fun evalCollect(wv: WebView): Pair<String, List<TableCell>> =
        suspendCancellableCoroutine { cont ->
            wv.evaluateJavascript(ImportScripts.collect) { res ->
                val payload = CourseImportParser.decodeCollectResult(res)
                if (cont.isActive) cont.resume(payload.url to payload.cells)
            }
        }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("从教务导入") },
                navigationIcon = {
                    TextButton(onClick = onClose) { Text("关闭") }
                },
                actions = {
                    TextButton(
                        enabled = !working,
                        onClick = {
                            scope.launch {
                                working = true
                                try {
                                    val allViews = buildList {
                                        val active = activeWebView()
                                        add(active)
                                        if (mainWebView !== active) add(mainWebView)
                                        popups.filter { it !== active }.forEach { add(it) }
                                    }
                                    var pageUrl = currentURL
                                    val cells = mutableListOf<TableCell>()
                                    for (wv in allViews) {
                                        val (u, c) = evalCollect(wv)
                                        if (c.isNotEmpty()) {
                                            if (cells.isEmpty() && u.isNotBlank()) pageUrl = u
                                            cells += c
                                        }
                                    }
                                    val capSnap = captured.toList()
                                    val list = CourseImportParser.candidates(capSnap, cells)
                                    if (list.isEmpty()) {
                                        failureDump = CourseImportParser.makeDebugDump(pageUrl, capSnap, cells)
                                    } else {
                                        previewCandidates = list
                                    }
                                } finally {
                                    working = false
                                }
                            }
                        }
                    ) {
                        if (working) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Text("导入", fontWeight = FontWeight.Bold)
                        }
                    }
                }
            )
        },
        bottomBar = {
            Surface(tonalElevation = 3.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(enabled = canGoBack, onClick = {
                        val wv = activeWebView()
                        if (wv.canGoBack()) wv.goBack() else closeTopPopup()
                    }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "后退") }

                    IconButton(enabled = canGoForward, onClick = { activeWebView().goForward() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = "前进")
                    }
                    IconButton(onClick = { activeWebView().reload() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "刷新")
                    }
                    IconButton(onClick = { loadUrlInMain(homeURL) }) {
                        Icon(Icons.Default.Home, contentDescription = "主页")
                    }
                    Box {
                        IconButton(onClick = { moreMenuExpanded = true }) {
                            Icon(Icons.Default.MoreHoriz, contentDescription = "更多")
                        }
                        DropdownMenu(expanded = moreMenuExpanded, onDismissRequest = { moreMenuExpanded = false }) {
                            DropdownMenuItem(
                                text = { Text(if (desktopMode) "切换为手机版网页" else "切换为电脑版网页") },
                                onClick = {
                                    moreMenuExpanded = false
                                    desktopMode = !desktopMode
                                    applyDesktopSetting(mainWebView, desktopMode)
                                    popups.forEach { applyDesktopSetting(it, desktopMode) }
                                    activeWebView().reload()
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("打开其他网址…") },
                                onClick = {
                                    moreMenuExpanded = false
                                    urlInput = currentURL.ifBlank { homeURL }
                                    showURLInput = true
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("恢复默认入口") },
                                onClick = {
                                    moreMenuExpanded = false
                                    store.updateSettings { it.copy(jwHomeURL = AppSettings.DEFAULT_JW_URL) }
                                    loadUrlInMain(AppSettings.DEFAULT_JW_URL)
                                }
                            )
                            DropdownMenuItem(
                                text = { Text("清除登录状态", color = Color(0xFFFF3B30)) },
                                onClick = {
                                    moreMenuExpanded = false
                                    val cm = CookieManager.getInstance()
                                    cm.removeAllCookies {
                                        cm.flush()
                                        captured.clear()
                                        loadUrlInMain(homeURL)
                                    }
                                }
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            // 可折叠提示栏
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(AccentBlue.copy(alpha = 0.08f))
                    .clickable { tipExpanded = !tipExpanded }
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Info, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("导入步骤", fontWeight = FontWeight.Bold, color = AccentBlue, fontSize = 14.sp, modifier = Modifier.weight(1f))
                    Icon(
                        if (tipExpanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                        contentDescription = null,
                        tint = AccentBlue
                    )
                }
                if (tipExpanded) {
                    Text(
                        "① 用学号和统一身份认证密码登录\n" +
                            "② 进入「我的本研课表」（或学生课表查询），选好学期\n" +
                            "③ 课程显示出来后，点右上角「导入」\n" +
                            "页面支持双指缩放、单指拖动。\n" +
                            "密码只在学校网页中输入，App 不会读取或保存。",
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = AccentBlue
                    )
                }
            }

            if (isLoading) {
                LinearProgressIndicator(
                    progress = { (progress / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                val active = activeWebView()
                key(active) {
                    AndroidView(
                        factory = {
                            (active.parent as? ViewGroup)?.removeView(active)
                            active
                        },
                        modifier = Modifier.fillMaxSize()
                    )
                }

                if (popups.isNotEmpty()) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                        tonalElevation = 4.dp,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(8.dp)
                            .clickable { closeTopPopup() }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Default.Cancel, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                            Text("关闭此窗口", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
                        }
                    }
                }
            }
        }
    }

    // 识别失败提示框
    failureDump?.let { dump ->
        AlertDialog(
            onDismissRequest = { failureDump = null },
            title = { Text("没有识别到课表") },
            text = {
                Text("请确认已进入「我的本研课表」页面、选好学期并且课程已经显示出来，再点一次导入。\n若仍失败，可复制调试数据（不含密码）发给开发者适配。")
            },
            confirmButton = {
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("nwafu-debug", dump))
                    failureDump = null
                }) { Text("复制调试数据") }
            },
            dismissButton = {
                TextButton(onClick = { failureDump = null }) { Text("好") }
            }
        )
    }

    // 自定义网址输入框
    if (showURLInput) {
        AlertDialog(
            onDismissRequest = { showURLInput = false },
            title = { Text("打开网址") },
            text = {
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    placeholder = { Text("https://") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val target = urlInput.trim()
                    showURLInput = false
                    if (target.isNotEmpty()) {
                        store.updateSettings { it.copy(jwHomeURL = target) }
                        loadUrlInMain(target)
                    }
                }) { Text("打开") }
            },
            dismissButton = {
                TextButton(onClick = { showURLInput = false }) { Text("取消") }
            }
        )
    }

    // 网页 JS alert / confirm / prompt
    jsDialog?.let { dlg ->
        when (dlg) {
            is JsDialogState.Alert -> AlertDialog(
                onDismissRequest = { dlg.result.confirm(); jsDialog = null },
                text = { Text(dlg.message) },
                confirmButton = { TextButton(onClick = { dlg.result.confirm(); jsDialog = null }) { Text("好") } }
            )
            is JsDialogState.Confirm -> AlertDialog(
                onDismissRequest = { dlg.result.cancel(); jsDialog = null },
                text = { Text(dlg.message) },
                confirmButton = { TextButton(onClick = { dlg.result.confirm(); jsDialog = null }) { Text("确定") } },
                dismissButton = { TextButton(onClick = { dlg.result.cancel(); jsDialog = null }) { Text("取消") } }
            )
            is JsDialogState.Prompt -> {
                var input by remember(dlg) { mutableStateOf(dlg.defaultValue) }
                AlertDialog(
                    onDismissRequest = { dlg.result.cancel(); jsDialog = null },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(dlg.message)
                            OutlinedTextField(value = input, onValueChange = { input = it }, singleLine = true)
                        }
                    },
                    confirmButton = { TextButton(onClick = { dlg.result.confirm(input); jsDialog = null }) { Text("确定") } },
                    dismissButton = { TextButton(onClick = { dlg.result.cancel(); jsDialog = null }) { Text("取消") } }
                )
            }
        }
    }
}
