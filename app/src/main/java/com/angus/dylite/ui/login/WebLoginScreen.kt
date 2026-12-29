package com.angus.dylite.ui.login

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import android.view.MotionEvent
import android.webkit.CookieManager
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.angus.dylite.core.auth.CookieHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import kotlin.random.Random

/**
 * Native MD3 Phone + SMS Code Login UI backed by a silent background WebView running
 * Douyin's official same-origin H5 login page (`https://www.douyin.com/login_page`).
 *
 * Architecture:
 * - Foreground default: clean native Compose phone/SMS-code input card (zero browser chrome).
 * - Background: full-size `alpha(0.01f)` WebView using genuine device Android Chrome Mobile UA
 *   (stripping `; wv`) so `douyin_login_page` sets `isH5 = true`, renders SMS login directly
 *   with zero background videos, and triggers H5 in-page camera face-verify instead of PC QR scans.
 * - Preserves device-fingerprint cookies (`ttwid`, `s_v_web_id`, etc.) by default via
 *   `clearWebViewLoginSessionOnlyAwait()` so Douyin does not escalate every login as a new device.
 * - Pre-injects `allow="camera *; microphone *; autoplay *; fullscreen *"` on dynamically created
 *   `<iframe>` elements so cross-origin `rmc.bytedance.com` face-verify iframes can open the front
 *   camera directly inside DyPlus when the user taps "开启人脸验证".
 * - Video stream quality is unaffected (DouyinWebApi & TicketGuardSigner still use Desktop UA).
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebLoginScreen(
    onLoginSuccess: (String) -> Unit,
    onBack: () -> Unit,
    showBackButton: Boolean = true,
    verifySession: (suspend (String) -> Boolean)? = null,
    onSelfProfileCaptured: ((String) -> Unit)? = null,
    onTicketGuardCaptured: ((String) -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var phone by remember { mutableStateOf("") }
    var smsCode by remember { mutableStateOf("") }
    var countdown by remember { mutableIntStateOf(0) }
    var webCleared by remember { mutableStateOf(false) }
    var webReady by remember { mutableStateOf(false) }
    var showVerifyOverlay by remember { mutableStateOf(false) }
    var autoRevealedForVerify by remember { mutableStateOf(false) }
    var verifying by remember { mutableStateOf(false) }
    var captured by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf("正在初始化安全登录通道…") }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    var pendingWebPermission by remember { mutableStateOf<PermissionRequest?>(null) }
    var pendingFileCallback by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val req = pendingWebPermission
        pendingWebPermission = null
        if (req != null) {
            val camGranted = grants[Manifest.permission.CAMERA] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
            val micGranted = grants[Manifest.permission.RECORD_AUDIO] == true ||
                ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
            val allowed = req.resources.filter { res ->
                when (res) {
                    PermissionRequest.RESOURCE_VIDEO_CAPTURE -> camGranted
                    PermissionRequest.RESOURCE_AUDIO_CAPTURE -> micGranted
                    else -> true
                }
            }.toTypedArray()
            Log.d("WebLogin", "onPermissionResult granted=${allowed.joinToString()}")
            if (allowed.isNotEmpty()) req.grant(allowed) else req.deny()
        }
    }

    val fileChooserLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val cb = pendingFileCallback
        pendingFileCallback = null
        if (cb != null) {
            val uris = WebChromeClient.FileChooserParams.parseResult(result.resultCode, result.data)
            cb.onReceiveValue(uris)
        }
    }

    // Countdown timer for SMS resend
    LaunchedEffect(countdown) {
        if (countdown > 0) {
            delay(1000L)
            countdown--
        }
    }

    // Expire ONLY old login session cookies; keep device fingerprint cookies & localStorage intact.
    LaunchedEffect(Unit) {
        statusText = "正在清理旧登录态…"
        CookieHelper.clearWebViewLoginSessionOnlyAwait()
        webCleared = true
        statusText = "正在连接抖音安全验证通道…"
    }

    // Background polling: session verification + read-only DOM/challenge state inspection.
    LaunchedEffect(webCleared) {
        if (!webCleared) return@LaunchedEffect
        val cm = CookieManager.getInstance()
        var loggedReadyOnce = false
        while (!captured) {
            delay(850L)
            val c1 = cm.getCookie("https://www.douyin.com").orEmpty()
            val c2 = cm.getCookie("https://douyin.com").orEmpty()
            val c3 = cm.getCookie("https://m.douyin.com").orEmpty()
            val c4 = cm.getCookie("https://sso.douyin.com").orEmpty()
            val merged = CookieHelper.mergeCookies(
                CookieHelper.mergeCookies(CookieHelper.mergeCookies(c4, c3), c2),
                c1,
            )

            if (CookieHelper.hasLoginSession(merged)) {
                verifying = true
                showVerifyOverlay = false
                autoRevealedForVerify = false
                statusText = "已获取登录凭证，正在验证账号状态…"
                delay(1000L)
                cm.flush()

                var verifiedUid = ""
                var selfProfileBody = ""
                val wvNow = webViewRef
                if (wvNow != null && wvNow.url.orEmpty().startsWith("https://www.douyin.com")) {
                    val started = evalJsAwait(wvNow, SAME_ORIGIN_SELF_VERIFY_START_JS)
                    if (started != null) {
                        for (pollIdx in 0 until 12) {
                            delay(220L)
                            val rawState = evalJsAwait(
                                wvNow,
                                "(function(){ return (window.__dySelfVerifyState || '') + '|' + (window.__dySelfVerifyBody || ''); })()"
                            ).orEmpty()
                            val stateStr = decodeJsString(rawState)
                            if (stateStr.startsWith("done|")) {
                                selfProfileBody = stateStr.removePrefix("done|")
                                verifiedUid = runCatching {
                                    JSONObject(selfProfileBody).optJSONObject("user")?.optString("uid", "").orEmpty()
                                }.getOrDefault("")
                                break
                            } else if (stateStr.startsWith("err|")) {
                                break
                            }
                        }
                    }
                }

                cm.flush()
                val finalMerged = CookieHelper.mergeCookies(
                    CookieHelper.mergeCookies(
                        CookieHelper.mergeCookies(
                            cm.getCookie("https://sso.douyin.com").orEmpty(),
                            cm.getCookie("https://m.douyin.com").orEmpty(),
                        ),
                        cm.getCookie("https://douyin.com").orEmpty(),
                    ),
                    cm.getCookie("https://www.douyin.com").orEmpty(),
                )
                val hasVerifiedUid = verifiedUid.isNotBlank() && verifiedUid != "0"
                val fallbackOk = if (!hasVerifiedUid && verifySession != null) {
                    runCatching { verifySession.invoke(finalMerged) }.getOrDefault(false)
                } else {
                    false
                }

                if (hasVerifiedUid || fallbackOk) {
                    if (wvNow != null) {
                        for (attempt in 0 until 12) {
                            val readyRaw = evalJsAwait(wvNow, TICKETS_CHECK_JS).orEmpty()
                            if (readyRaw.contains("true")) break
                            delay(220L)
                        }
                        val extractedTickets = decodeJsString(evalJsAwait(wvNow, EXTRACT_TICKETS_JS).orEmpty())
                        if (extractedTickets.startsWith("{") && extractedTickets.length > 2) {
                            onTicketGuardCaptured?.invoke(extractedTickets)
                        }
                        cm.flush()
                    }
                    if (hasVerifiedUid && selfProfileBody.isNotBlank()) {
                        onSelfProfileCaptured?.invoke(selfProfileBody)
                    }
                    cm.flush()
                    captured = true
                    verifying = false
                    Log.d("WebLogin", "Login verified ok (uidPresent=$hasVerifiedUid, fallback=$fallbackOk)")
                    onLoginSuccess(finalMerged)
                    break
                }
                verifying = false
                statusText = "正在等待登录完成…"
                continue
            }

            val wv = webViewRef ?: continue
            val raw = evalJsAwait(wv, INSPECT_STATE_JS)
            val obj = parseEvalJson(raw) ?: continue
            val hasForm = obj.optBoolean("hasForm", false)
            val hasChallenge = obj.optBoolean("hasChallenge", false)
            val isFaceChallenge = obj.optBoolean("isFaceChallenge", false)
            val toastMsg = obj.optString("toastMsg", "")

            if (hasForm && !loggedReadyOnce) {
                loggedReadyOnce = true
                Log.d("WebLogin", "Background login_page ready: hasForm=true url=${wv.url?.substringBefore('?')}")
            }

            if (hasChallenge) {
                if (!showVerifyOverlay) {
                    Log.d("WebLogin", "Challenge detected (face=$isFaceChallenge), revealing verify overlay")
                    showVerifyOverlay = true
                    autoRevealedForVerify = true
                    statusText = if (isFaceChallenge) {
                        "请点击「开启人脸验证」完成身份核验"
                    } else {
                        "请完成安全验证（滑块 / 人脸验证）"
                    }
                }
                // Ensure any newly inserted verification iframe has camera/mic permissions policy
                evalJsAwait(wv, ENABLE_IFRAME_CAMERA_JS)
            } else if (autoRevealedForVerify && hasForm) {
                Log.d("WebLogin", "Challenge cleared, returning to native form")
                showVerifyOverlay = false
                autoRevealedForVerify = false
                statusText = "安全验证已通过，请输入短信验证码登录"
            }

            if (hasForm && !webReady) {
                webReady = true
                statusText = "安全通道已就绪，请输入手机号"
            }

            if (!hasChallenge && toastMsg.isNotBlank() && toastMsg.length < 48) {
                statusText = toastMsg
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            pendingWebPermission?.deny()
            pendingFileCallback?.onReceiveValue(null)
            webViewRef?.clearCache(true)
            webViewRef?.destroy()
        }
    }

    fun resetAllLoginEnvironment() {
        scope.launch {
            statusText = "正在重置安全登录环境…"
            webReady = false
            webCleared = false
            showVerifyOverlay = false
            autoRevealedForVerify = false
            webViewRef?.destroy()
            webViewRef = null
            CookieHelper.clearWebViewAllSessionDataAwait()
            reloadNonce++
            webCleared = true
            statusText = "已重置环境，正在重新连接…"
            Toast.makeText(context, "已清空登录缓存与设备环境", Toast.LENGTH_SHORT).show()
        }
    }

    fun requestSmsCode() {
        val cleanPhone = phone.filter { it.isDigit() }
        if (cleanPhone.length != 11) {
            statusText = "请输入 11 位中国大陆手机号"
            return
        }
        val wv = webViewRef ?: return
        statusText = "正在请求发送短信验证码…"
        val js = buildFillAndLocateJs(phone = cleanPhone, code = null, action = "send_sms")
        scope.launch {
            val raw = evalJsAwait(wv, js)
            val obj = parseEvalJson(raw)
            val agreeX = obj?.optDouble("agreeX", -1.0) ?: -1.0
            val agreeY = obj?.optDouble("agreeY", -1.0) ?: -1.0
            val btnX = obj?.optDouble("btnX", -1.0) ?: -1.0
            val btnY = obj?.optDouble("btnY", -1.0) ?: -1.0
            val btnDesc = obj?.optString("btnDesc", "") ?: ""
            Log.d("WebLogin", "send_sms locate ok=${btnX > 0 && btnY > 0} desc=$btnDesc agree=${agreeX > 0}")
            if (btnX > 0 && btnY > 0) {
                if (agreeX > 0 && agreeY > 0) {
                    dispatchHumanTap(wv, agreeX.toFloat(), agreeY.toFloat())
                    delay(Random.nextLong(160L, 260L))
                }
                dispatchHumanTap(wv, btnX.toFloat(), btnY.toFloat())
                countdown = 60
                statusText = "已请求验证码，若需要滑块或人脸验证将自动弹出"
            } else {
                statusText = "通道加载中，请稍候重试或点击右上角重置"
            }
        }
    }

    fun submitLogin() {
        val cleanPhone = phone.filter { it.isDigit() }
        val cleanCode = smsCode.filter { it.isDigit() }
        if (cleanPhone.length != 11) {
            statusText = "请输入 11 位手机号"
            return
        }
        if (cleanCode.length < 4) {
            statusText = "请输入收到的短信验证码"
            return
        }
        val wv = webViewRef ?: return
        statusText = "正在提交验证码登录…"
        val js = buildFillAndLocateJs(phone = cleanPhone, code = cleanCode, action = "submit")
        scope.launch {
            val raw = evalJsAwait(wv, js)
            val obj = parseEvalJson(raw)
            val agreeX = obj?.optDouble("agreeX", -1.0) ?: -1.0
            val agreeY = obj?.optDouble("agreeY", -1.0) ?: -1.0
            val btnX = obj?.optDouble("btnX", -1.0) ?: -1.0
            val btnY = obj?.optDouble("btnY", -1.0) ?: -1.0
            val btnDesc = obj?.optString("btnDesc", "") ?: ""
            Log.d("WebLogin", "submit locate ok=${btnX > 0 && btnY > 0} desc=$btnDesc agree=${agreeX > 0}")
            if (btnX > 0 && btnY > 0) {
                if (agreeX > 0 && agreeY > 0) {
                    dispatchHumanTap(wv, agreeX.toFloat(), agreeY.toFloat())
                    delay(Random.nextLong(160L, 260L))
                }
                dispatchHumanTap(wv, btnX.toFloat(), btnY.toFloat())
                statusText = "已提交登录，若需人脸验证将自动切出…"
            } else {
                statusText = "未定位到登录按钮，请稍候重试"
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF121514)),
    ) {
        // Layer 1: Full-size silent background WebView (becomes visible ONLY for slider / H5 face verify)
        if (webCleared) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .alpha(if (showVerifyOverlay) 1f else 0.01f),
            ) {
                if (showVerifyOverlay) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF191D1B))
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = {
                            showVerifyOverlay = false
                            autoRevealedForVerify = false
                        }) {
                            Icon(Icons.Default.Close, contentDescription = "返回登录表单", tint = Color.White)
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "安全验证",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1,
                            )
                            Text(
                                text = "请完成滑块或直接点击「开启人脸验证」",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFF7AD6AE),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        IconButton(onClick = { webViewRef?.reload() }) {
                            Icon(Icons.Default.Refresh, contentDescription = "刷新验证", tint = Color.White)
                        }
                    }
                }

                androidx.compose.runtime.key(reloadNonce) {
                    AndroidView(
                        modifier = Modifier.fillMaxSize(),
                        factory = { ctx ->
                            val cm = CookieManager.getInstance()
                            cm.setAcceptCookie(true)
                            WebView(ctx).apply {
                                webViewRef = this
                                setBackgroundColor(AndroidColor.parseColor("#121514"))
                                cm.setAcceptThirdPartyCookies(this, true)
                                settings.apply {
                                    javaScriptEnabled = true
                                    domStorageEnabled = true
                                    databaseEnabled = true
                                    // False so H5 face-verify <video autoplay playsinline> camera stream plays cleanly
                                    mediaPlaybackRequiresUserGesture = false
                                    mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
                                    setSupportZoom(false)
                                    builtInZoomControls = false
                                    displayZoomControls = false
                                    useWideViewPort = true
                                    loadWithOverviewMode = true
                                }
                                applyGenuineMobileUa(this)
                                webViewClient = object : WebViewClient() {
                                    private var clearedOldTickets = false

                                    override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                                        super.onPageStarted(view, url, favicon)
                                        if (!clearedOldTickets && url.orEmpty().startsWith("https://www.douyin.com")) {
                                            clearedOldTickets = true
                                            view?.evaluateJavascript(CLEAR_STALE_TICKETS_JS, null)
                                        }
                                        view?.evaluateJavascript(ENABLE_IFRAME_CAMERA_JS, null)
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        super.onPageFinished(view, url)
                                        view?.evaluateJavascript(ENABLE_IFRAME_CAMERA_JS, null)
                                        view?.evaluateJavascript(MUTE_BG_VIDEOS_JS, null)
                                    }

                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val uri = request?.url ?: return false
                                        val scheme = uri.scheme?.lowercase().orEmpty()
                                        if (scheme == "http" || scheme == "https") return false
                                        // Block auto app-jump schemes so H5 face-verify stays inside DyPlus
                                        Log.d("WebLogin", "Blocked external scheme redirect: $scheme")
                                        return true
                                    }
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onPermissionRequest(request: PermissionRequest?) {
                                        request ?: return
                                        val needsCamera = request.resources.any {
                                            it == PermissionRequest.RESOURCE_VIDEO_CAPTURE
                                        }
                                        val needsMic = request.resources.any {
                                            it == PermissionRequest.RESOURCE_AUDIO_CAPTURE
                                        }
                                        Log.d("WebLogin", "onPermissionRequest resources=${request.resources.joinToString()} origin=${request.origin}")
                                        if (!needsCamera && !needsMic) {
                                            request.grant(request.resources)
                                            return
                                        }
                                        val hasCam = ContextCompat.checkSelfPermission(
                                            ctx, Manifest.permission.CAMERA
                                        ) == PackageManager.PERMISSION_GRANTED
                                        val hasAudio = ContextCompat.checkSelfPermission(
                                            ctx, Manifest.permission.RECORD_AUDIO
                                        ) == PackageManager.PERMISSION_GRANTED

                                        val missing = mutableListOf<String>()
                                        if (needsCamera && !hasCam) missing.add(Manifest.permission.CAMERA)
                                        if (needsMic && !hasAudio) missing.add(Manifest.permission.RECORD_AUDIO)

                                        if (missing.isEmpty()) {
                                            request.grant(request.resources)
                                        } else {
                                            pendingWebPermission = request
                                            mediaPermissionLauncher.launch(missing.toTypedArray())
                                        }
                                    }

                                    override fun onShowFileChooser(
                                        webView: WebView?,
                                        filePathCallback: ValueCallback<Array<Uri>>?,
                                        fileChooserParams: FileChooserParams?
                                    ): Boolean {
                                        pendingFileCallback?.onReceiveValue(null)
                                        pendingFileCallback = filePathCallback
                                        val intent = runCatching { fileChooserParams?.createIntent() }.getOrNull()
                                            ?: Intent(Intent.ACTION_GET_CONTENT).apply {
                                                addCategory(Intent.CATEGORY_OPENABLE)
                                                type = "*/*"
                                            }
                                        return runCatching {
                                            fileChooserLauncher.launch(intent)
                                            true
                                        }.getOrDefault(false)
                                    }
                                }
                                loadUrl(H5_LOGIN_PAGE_URL)
                            }
                        }
                    )
                }
            }
        }

        // Layer 2: Clean native MD3 Phone + SMS Code UI (always shown unless doing slider / face verify)
        if (!showVerifyOverlay) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0xFF121514))
                    .pointerInput(Unit) {}
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 20.dp),
            ) {
                if (showBackButton) {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(top = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "返回",
                            tint = Color.White,
                        )
                    }
                }

                IconButton(
                    onClick = { resetAllLoginEnvironment() },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = 6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.DeleteSweep,
                        contentDescription = "重置环境",
                        tint = Color(0xFFB5C4BD),
                    )
                }

                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text(
                        text = "手机号登录",
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "安全通道后台运行，支持应用内直接人脸验证",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFB5C4BD),
                        textAlign = TextAlign.Center,
                    )
                    Spacer(Modifier.height(24.dp))

                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = Color(0xFF1C201E),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(22.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp),
                        ) {
                            OutlinedTextField(
                                value = phone,
                                onValueChange = { if (it.length <= 11) phone = it.filter { c -> c.isDigit() } },
                                label = { Text("手机号 (+86)") },
                                placeholder = { Text("请输入 11 位手机号") },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(
                                        Icons.Default.PhoneAndroid,
                                        contentDescription = null,
                                        tint = Color(0xFF7AD6AE),
                                    )
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                                shape = RoundedCornerShape(14.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = Color.White,
                                    unfocusedTextColor = Color.White,
                                    focusedBorderColor = Color(0xFF7AD6AE),
                                    unfocusedBorderColor = Color(0xFF39443F),
                                    focusedLabelColor = Color(0xFF7AD6AE),
                                    unfocusedLabelColor = Color(0xFFB5C4BD),
                                    cursorColor = Color(0xFF7AD6AE),
                                ),
                                modifier = Modifier.fillMaxWidth(),
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                OutlinedTextField(
                                    value = smsCode,
                                    onValueChange = { if (it.length <= 6) smsCode = it.filter { c -> c.isDigit() } },
                                    label = { Text("验证码") },
                                    placeholder = { Text("短信验证码") },
                                    singleLine = true,
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Lock,
                                            contentDescription = null,
                                            tint = Color(0xFF7AD6AE),
                                        )
                                    },
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    shape = RoundedCornerShape(14.dp),
                                    colors = OutlinedTextFieldDefaults.colors(
                                        focusedTextColor = Color.White,
                                        unfocusedTextColor = Color.White,
                                        focusedBorderColor = Color(0xFF7AD6AE),
                                        unfocusedBorderColor = Color(0xFF39443F),
                                        focusedLabelColor = Color(0xFF7AD6AE),
                                        unfocusedLabelColor = Color(0xFFB5C4BD),
                                        cursorColor = Color(0xFF7AD6AE),
                                    ),
                                    modifier = Modifier.weight(1f),
                                )

                                OutlinedButton(
                                    onClick = { requestSmsCode() },
                                    enabled = webReady && countdown == 0 && !verifying,
                                    shape = RoundedCornerShape(14.dp),
                                    colors = ButtonDefaults.outlinedButtonColors(
                                        contentColor = Color(0xFF7AD6AE),
                                        disabledContentColor = Color(0xFF6B7872),
                                    ),
                                    modifier = Modifier.height(54.dp),
                                ) {
                                    Text(
                                        text = if (countdown > 0) "${countdown}s" else "获取验证码",
                                        fontWeight = FontWeight.Medium,
                                    )
                                }
                            }

                            Button(
                                onClick = { submitLogin() },
                                enabled = webReady && phone.length == 11 && smsCode.length >= 4 && !verifying,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = Color(0xFF7AD6AE),
                                    contentColor = Color(0xFF0E1A15),
                                    disabledContainerColor = Color(0xFF26332D),
                                    disabledContentColor = Color(0xFFA4B0AA),
                                ),
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp),
                            ) {
                                Text(
                                    text = "登录",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                if (!webReady || verifying) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        strokeWidth = 2.dp,
                                        color = Color(0xFF7AD6AE),
                                    )
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(
                                    text = statusText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color(0xFFB5C4BD),
                                    textAlign = TextAlign.Center,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Verification overlay while confirming live session & extracting TicketGuard keys
        if (verifying) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color(0x99000000)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF1C201E),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 22.dp, vertical = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.5.dp,
                            color = Color(0xFF7AD6AE),
                        )
                        Text(statusText, color = Color.White, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

private const val H5_LOGIN_PAGE_URL = "https://www.douyin.com/login_page"

private fun applyGenuineMobileUa(webView: WebView) {
    val defaultUa = WebSettings.getDefaultUserAgent(webView.context)
    webView.settings.userAgentString = defaultUa
        .replace("; wv)", ")")
        .replace("Version/4.0 ", "")
}

private fun dispatchHumanTap(webView: WebView, cssX: Float, cssY: Float) {
    val scale = webView.scale.takeIf { it > 0f } ?: webView.resources.displayMetrics.density
    val jitterX = (Random.nextFloat() * 6f - 3f) * scale
    val jitterY = (Random.nextFloat() * 6f - 3f) * scale
    val px = (cssX * scale + jitterX).coerceAtLeast(1f)
    val py = (cssY * scale + jitterY).coerceAtLeast(1f)
    val downTime = SystemClock.uptimeMillis()
    val holdMs = Random.nextLong(55L, 95L)
    val down = MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, px, py, 0)
    val up = MotionEvent.obtain(downTime, downTime + holdMs, MotionEvent.ACTION_UP, px, py, 0)
    webView.dispatchTouchEvent(down)
    webView.dispatchTouchEvent(up)
    down.recycle()
    up.recycle()
}

private suspend fun evalJsAwait(webView: WebView, script: String): String? {
    return withContext(Dispatchers.Main) {
        val deferred = CompletableDeferred<String?>()
        runCatching {
            webView.evaluateJavascript(script) { value ->
                if (!deferred.isCompleted) deferred.complete(value)
            }
        }.onFailure {
            if (!deferred.isCompleted) deferred.complete(null)
        }
        withTimeoutOrNull(2_000L) { deferred.await() }
    }
}

private fun decodeJsString(raw: String): String {
    if (raw.isBlank() || raw == "null") return ""
    return runCatching {
        if (raw.startsWith("\"") && raw.endsWith("\"")) {
            JSONObject("""{"v":$raw}""").optString("v", "")
        } else {
            raw
        }
    }.getOrDefault("")
}

private fun parseEvalJson(raw: String?): JSONObject? {
    if (raw.isNullOrBlank() || raw == "null") return null
    return runCatching {
        val unquoted = if (raw.startsWith("\"") && raw.endsWith("\"")) {
            JSONObject("""{"v":$raw}""").getString("v")
        } else {
            raw
        }
        JSONObject(unquoted)
    }.getOrNull()
}

private fun buildFillAndLocateJs(phone: String, code: String?, action: String): String {
    val phoneJson = JSONObject.quote(phone)
    val codeJson = if (code != null) JSONObject.quote(code) else "null"
    val actionJson = JSONObject.quote(action)
    return """
    (function() {
        function setNativeValue(el, value) {
            if (!el) return;
            el.focus();
            var setter = Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype, 'value').set;
            setter.call(el, value);
            el.dispatchEvent(new Event('input', { bubbles: true }));
            el.dispatchEvent(new Event('change', { bubbles: true }));
            el.dispatchEvent(new Event('blur', { bubbles: true }));
        }
        function centerOf(el) {
            if (!el) return null;
            var r = el.getBoundingClientRect();
            if (r.width <= 0 || r.height <= 0) return null;
            return { x: r.left + r.width / 2, y: r.top + r.height / 2 };
        }
        var phoneVal = $phoneJson;
        var codeVal = $codeJson;
        var act = $actionJson;

        var inputs = Array.from(document.querySelectorAll('input'));
        var phoneInput = inputs.find(function(i) {
            var p = (i.placeholder || '') + ' ' + (i.name || '') + ' ' + (i.getAttribute('aria-label') || '');
            return i.offsetParent !== null && (p.indexOf('手机号') >= 0 || (i.type === 'tel' && p.indexOf('验证码') < 0));
        });
        var codeInput = inputs.find(function(i) {
            var p = (i.placeholder || '') + ' ' + (i.name || '') + ' ' + (i.getAttribute('aria-label') || '');
            return i.offsetParent !== null && p.indexOf('验证码') >= 0;
        });

        if (phoneInput && phoneVal) setNativeValue(phoneInput, phoneVal);
        if (codeInput && codeVal) setNativeValue(codeInput, codeVal);

        var agreeX = -1, agreeY = -1;
        var checkboxes = Array.from(document.querySelectorAll('[role="checkbox"], input[type="checkbox"]'));
        for (var i = 0; i < checkboxes.length; i++) {
            var cb = checkboxes[i];
            if (cb.offsetParent === null) continue;
            var ariaChecked = cb.getAttribute('aria-checked');
            var isChecked = (cb.tagName === 'INPUT') ? !!cb.checked : (ariaChecked === 'true');
            if (!isChecked) {
                var c = centerOf(cb);
                if (c) { agreeX = c.x; agreeY = c.y; break; }
            }
        }

        var btn = null;
        var candidates = Array.from(document.querySelectorAll('button, span, div, a'));
        function pickSmallest(list) {
            var best = null;
            var bestArea = 1e12;
            for (var k = 0; k < list.length; k++) {
                var r = list[k].getBoundingClientRect();
                var area = r.width * r.height;
                if (r.width > 10 && r.height > 10 && area < bestArea) {
                    bestArea = area;
                    best = list[k];
                }
            }
            return best;
        }
        if (act === 'send_sms') {
            var matched = candidates.filter(function(el) {
                var t = (el.innerText || '').trim();
                var r = el.getBoundingClientRect();
                return el.offsetParent !== null &&
                    (t === '获取验证码' || t === '重新获取' || t === '重新发送' || t === '发送验证码') &&
                    r.width > 20 && r.width < 220 && r.height > 12 && r.height < 90;
            });
            btn = pickSmallest(matched);
        } else {
            var matchedLogin = candidates.filter(function(el) {
                var t = (el.innerText || '').trim();
                var r = el.getBoundingClientRect();
                return el.offsetParent !== null &&
                    (t === '登录' || t === '登录/注册' || t === '验证并登录') &&
                    r.width > 80 && r.height > 28 && r.height < 96;
            });
            btn = pickSmallest(matchedLogin);
        }
        var pt = centerOf(btn);
        var btnDesc = btn ? (btn.tagName + '(' + Math.round(btn.getBoundingClientRect().width) + 'x' + Math.round(btn.getBoundingClientRect().height) + ')') : 'none';
        return JSON.stringify({
            ok: !!pt,
            btnDesc: btnDesc,
            phoneFilled: !!(phoneInput && phoneInput.value),
            agreeX: agreeX,
            agreeY: agreeY,
            btnX: pt ? pt.x : -1,
            btnY: pt ? pt.y : -1
        });
    })();
    """.trimIndent()
}

private const val CLEAR_STALE_TICKETS_JS = """
(function() {
    try {
        var toRemove = [];
        for (var i = 0; i < localStorage.length; i++) {
            var k = localStorage.key(i) || '';
            if (k.indexOf('s_sdk_sign_data_key/web_protect') >= 0 || k.indexOf('s_sdk_crypt_sdk') >= 0) {
                toRemove.push(k);
            }
        }
        for (var j = 0; j < toRemove.length; j++) {
            localStorage.removeItem(toRemove[j]);
        }
    } catch (e) {}
})();
"""

private const val ENABLE_IFRAME_CAMERA_JS = """
(function() {
    try {
        var policy = 'camera *; microphone *; autoplay *; fullscreen *';
        if (!window.__dyIframeAllowHooked) {
            window.__dyIframeAllowHooked = true;
            var origCreate = Document.prototype.createElement;
            Document.prototype.createElement = function(tagName, options) {
                var el = origCreate.call(this, tagName, options);
                try {
                    if (typeof tagName === 'string' && tagName.toLowerCase() === 'iframe') {
                        el.setAttribute('allow', policy);
                    }
                } catch (e) {}
                return el;
            };
        }
        document.querySelectorAll('iframe').forEach(function(fr) {
            var cur = fr.getAttribute('allow') || '';
            if (cur.indexOf('camera') < 0) {
                fr.setAttribute('allow', cur ? (cur + '; ' + policy) : policy);
            }
        });
    } catch (e) {}
})();
"""

private const val INSPECT_STATE_JS = """
(function() {
    var inputs = Array.from(document.querySelectorAll('input'));
    var phoneInput = inputs.find(function(i) {
        var p = (i.placeholder || '') + ' ' + (i.name || '') + ' ' + (i.getAttribute('aria-label') || '');
        return i.offsetParent !== null && (p.indexOf('手机号') >= 0 || (i.type === 'tel' && p.indexOf('验证码') < 0));
    });
    var hasForm = !!phoneInput;

    var hasChallenge = false;
    var isFaceChallenge = false;
    var challengeSelectors = [
        '#vc_captcha_wrapper',
        'iframe[src*="rmc.bytedance"]',
        'iframe[src*="verify"]',
        'iframe[src*="captcha"]',
        'iframe[src*="secsdk"]',
        'iframe[src*="verifycenter"]',
        '[id*="captcha"]',
        '[class*="captcha_verify"]',
        '[class*="secsdk-captcha"]',
        '[class*="verify-bar"]',
        '[class*="second-verify"]'
    ];
    for (var s = 0; s < challengeSelectors.length; s++) {
        var el = document.querySelector(challengeSelectors[s]);
        if (el && el.offsetParent !== null) {
            var r = el.getBoundingClientRect();
            if (r.width > 80 && r.height > 80) {
                hasChallenge = true;
                break;
            }
        }
    }
    if (!hasChallenge) {
        var vids = document.querySelectorAll('video');
        for (var v = 0; v < vids.length; v++) {
            if (vids[v].srcObject) {
                hasChallenge = true;
                isFaceChallenge = true;
                break;
            }
        }
    }
    var bodyTxt = (document.body && document.body.innerText) ? document.body.innerText : '';
    if (bodyTxt.indexOf('人脸验证') >= 0 || bodyTxt.indexOf('开启人脸') >= 0 || bodyTxt.indexOf('刷脸') >= 0) {
        hasChallenge = true;
        isFaceChallenge = true;
    } else if (!hasChallenge) {
        if (bodyTxt.indexOf('拖动滑块') >= 0 || bodyTxt.indexOf('请完成下列验证') >= 0 ||
            bodyTxt.indexOf('点击图片') >= 0 || bodyTxt.indexOf('身份验证') >= 0 ||
            bodyTxt.indexOf('安全验证') >= 0 || bodyTxt.indexOf('扫码验证') >= 0) {
            hasChallenge = true;
        }
    }

    var toastEl = document.querySelector('[class*="toast"], [class*="error-tip"], [class*="web-login-error"], [role="alert"]');
    var toastMsg = toastEl && toastEl.offsetParent !== null ? (toastEl.innerText || '').trim() : '';

    return JSON.stringify({
        hasForm: hasForm,
        hasChallenge: hasChallenge,
        isFaceChallenge: isFaceChallenge,
        toastMsg: toastMsg
    });
})();
"""

private const val SAME_ORIGIN_SELF_VERIFY_START_JS = """
(function() {
  window.__dySelfVerifyState = 'pending';
  window.__dySelfVerifyBody = '';
  fetch('/aweme/v1/web/user/profile/self/?device_platform=webapp&aid=6383&channel=channel_pc_web&pc_client_type=1&version_code=170400&version_name=17.4.0&cookie_enabled=true&platform=PC', {
    method: 'GET',
    credentials: 'include',
    headers: { 'Accept': 'application/json, text/plain, */*' }
  }).then(function(r) { return r.text(); })
    .then(function(txt) {
      window.__dySelfVerifyBody = txt || '';
      window.__dySelfVerifyState = 'done';
    })
    .catch(function() { window.__dySelfVerifyState = 'err'; });
  return 'started';
})();
"""

private const val MUTE_BG_VIDEOS_JS = """
(function() {
    try {
        document.querySelectorAll('video').forEach(function(v) {
            if (!v.srcObject) { v.pause(); v.muted = true; }
        });
    } catch(e) {}
})();
"""

private const val TICKETS_CHECK_JS = """
(function() {
    var sec = false, crypt = false;
    try {
        for (var i = 0; i < localStorage.length; i++) {
            var k = localStorage.key(i) || '';
            if (k.indexOf('s_sdk_sign_data_key/web_protect') >= 0) {
                try {
                    var v = localStorage.getItem(k);
                    var d = JSON.parse(v);
                    var inner = (d && typeof d.data === 'string') ? JSON.parse(d.data) : (d || {});
                    if (inner.ticket || inner.ts_sign) sec = true;
                } catch (e) {}
            }
            if (k.indexOf('s_sdk_crypt_sdk') >= 0) {
                try {
                    var v2 = localStorage.getItem(k);
                    var d2 = JSON.parse(v2);
                    var inner2 = (d2 && typeof d2.data === 'string') ? JSON.parse(d2.data) : (d2 || {});
                    if (inner2.ec_privateKey) crypt = true;
                } catch (e) {}
            }
        }
    } catch (e) {}
    return (sec && crypt) ? 'true' : 'false';
})();
"""

private const val EXTRACT_TICKETS_JS = """
(function() {
    var out = {};
    try {
        for (var i = 0; i < localStorage.length; i++) {
            var k = localStorage.key(i) || '';
            if (k.indexOf('s_sdk_sign_data_key/web_protect') >= 0 || k.indexOf('s_sdk_crypt_sdk') >= 0) {
                var v = localStorage.getItem(k);
                if (v) out[k] = v;
            }
        }
    } catch (e) {}
    return JSON.stringify(out);
})();
"""
