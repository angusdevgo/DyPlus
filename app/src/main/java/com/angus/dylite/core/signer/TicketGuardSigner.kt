package com.angus.dylite.core.signer

import android.annotation.SuppressLint
import android.content.Context
import android.util.Log
import android.webkit.CookieManager
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import com.angus.dylite.core.auth.AuthRepository
import com.angus.dylite.core.auth.CookieHelper
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Lightweight, zero-forgery Same-Origin Write Bridge for Douyin Web write endpoints
 * (`/commit/item/digg/`, `/commit/follow/user/`, `/danmaku/digg/`, `/danmaku/create_v2/`).
 *
 * Why this architecture:
 * - Sending hand-crafted `bd-ticket-guard-*` headers (or raw OkHttp POST without them) causes
 *   ByteDance's TicketGuard/Argus gateway to immediately revoke `sessionid` (`status_code=8`).
 * - By executing write POSTs inside an image/media-blocked same-origin WebView where Douyin's own
 *   official `secsdk` / `bdms` interceptor signs `a_bogus`, `x-secsdk-csrf-token`, and
 *   `bd-ticket-guard-*` natively, the session is NEVER revoked.
 * - The request is issued through the page's native XMLHttpRequest main channel (the exact channel
 *   Douyin's web app uses), and only after the security SDK + localStorage risk-control tickets
 *   (`s_sdk_sign_data_key/web_protect` + `s_sdk_crypt_sdk`) are confirmed ready.
 * - Reuses the warm instance across consecutive likes/follows (~150ms latency) and automatically
 *   destroys itself after 30s of inactivity, when the app goes to background, or immediately when
 *   a `status_code=8` (session revoked) response is observed.
 */
class TicketGuardSigner(
    private val appContext: Context,
    private val authRepository: AuthRepository,
) {
    private val bridgeScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val actionMutex = Mutex()
    private val requestSeq = AtomicInteger(1)
    private val pendingCalls = ConcurrentHashMap<Int, CompletableDeferred<String>>()

    private var activeWebView: WebView? = null
    private var pageReadyDeferred: CompletableDeferred<Boolean>? = null
    private var boundSessionKey: String = ""
    private var boundPageUrl: String = ""
    private var idleDestroyJob: Job? = null

    @Volatile
    private var historyBackoffUntilMs: Long = 0L

    fun invalidateCache() {
        release()
    }

    /**
     * Immediately destroys any warm write WebView so zero WebView memory or timers remain
     * when the app is backgrounded or when switching accounts.
     */
    fun release() {
        idleDestroyJob?.cancel()
        idleDestroyJob = null
        bridgeScope.launch {
            destroyWebViewOnMain()
        }
    }

    /**
     * Quietly pre-warms the lightweight `/user/self` bridge once after login so the first
     * like / unlike responds in ~150ms instead of waiting for cold WebView initialization.
     */
    suspend fun prewarmIfLoggedIn() {
        if (!authRepository.isLoggedIn.value) return
        if (!actionMutex.tryLock()) return
        try {
            idleDestroyJob?.cancel()
            val repoMap = withContext(Dispatchers.IO) { authRepository.getCookieMap() }
            val currentSid = repoMap["sessionid"].orEmpty().ifBlank { repoMap["sessionid_ss"].orEmpty() }
            if (currentSid.isNotBlank()) {
                ensureWarmWebView(repoMap, currentSid, BOOTSTRAP_PAGE_URL)
            }
        } catch (e: Throwable) {
            Log.w(TAG, "prewarmIfLoggedIn skipped: ${e.message}")
        } finally {
            actionMutex.unlock()
            scheduleIdleDestroy()
        }
    }

    /**
     * Executes a form-urlencoded POST via Douyin's official same-origin XHR + secsdk pipeline.
     * Returns the raw response body, or null when the bridge could not be prepared/timed out.
     */
    suspend fun executeSameOriginPost(
        path: String,
        form: Map<String, String>,
        pageUrl: String = BOOTSTRAP_PAGE_URL,
        extraQuery: Map<String, String> = emptyMap(),
    ): String? = actionMutex.withLock {
        idleDestroyJob?.cancel()
        val isHistoryWrite = path.contains("history/write")
        if (isHistoryWrite && System.currentTimeMillis() < historyBackoffUntilMs) {
            Log.d(TAG, "sameOriginWrite $path skipped (history backoff active)")
            return null
        }
        try {
            val repoMap = withContext(Dispatchers.IO) { authRepository.getCookieMap() }
            val currentSid = repoMap["sessionid"].orEmpty().ifBlank { repoMap["sessionid_ss"].orEmpty() }
            val targetPage = BOOTSTRAP_PAGE_URL
            val isAlreadyWarm = withContext(Dispatchers.Main) {
                val existing = activeWebView
                val ready = pageReadyDeferred
                existing != null && ready != null && ready.isCompleted &&
                    boundSessionKey == currentSid && boundPageUrl == targetPage
            }
            val outerTimeoutMs = if (isAlreadyWarm) 10_000L else 18_000L

            withTimeoutOrNull(outerTimeoutMs) {
                val wv = ensureWarmWebView(repoMap, currentSid, targetPage) ?: return@withTimeoutOrNull null
                val callId = requestSeq.getAndIncrement()
                val deferred = CompletableDeferred<String>()
                pendingCalls[callId] = deferred

                val queryMap = LinkedHashMap<String, String>().apply {
                    put("device_platform", "webapp")
                    put("aid", "6383")
                    put("channel", "channel_pc_web")
                    put("pc_client_type", "1")
                    put("version_code", "170400")
                    put("version_name", "17.4.0")
                    put("cookie_enabled", "true")
                    put("platform", "PC")
                    val webid = CookieHelper.extractWebId(repoMap)
                    if (webid.isNotBlank()) put("webid", webid)
                    val msToken = repoMap["msToken"].orEmpty()
                    if (msToken.isNotBlank()) put("msToken", msToken)
                    putAll(extraQuery)
                }
                val queryJson = JSONObject(queryMap as Map<*, *>).toString()
                val formJson = JSONObject(form as Map<*, *>).toString()

                // Observe headers/a_bogus on the local XHR instance ONLY — NEVER mutate
                // global XMLHttpRequest.prototype (which races with secsdk/bdms hooks and hangs 2nd writes).
                withContext(Dispatchers.Main) {
                    val js = """
                        (function() {
                          var qObj = $queryJson;
                          var qParams = new URLSearchParams();
                          Object.keys(qObj).forEach(function(k) { qParams.append(k, String(qObj[k])); });
                          var fObj = $formJson;
                          var fParams = new URLSearchParams();
                          Object.keys(fObj).forEach(function(k) { fParams.append(k, String(fObj[k])); });
                          var url = 'https://www.douyin.com' + ${JSONObject.quote(path)} + '?' + qParams.toString();
                          var headerNames = [];
                          var hasABogus = false;
                          var finished = false;
                          function finish(status, body) {
                            if (finished) return;
                            finished = true;
                            try {
                              window.$BRIDGE_NAME.onFetchDone($callId, JSON.stringify({
                                status: status,
                                body: body || '',
                                headers: headerNames,
                                hasABogus: hasABogus
                              }));
                            } catch (e) {}
                          }
                          try {
                            var xhr = new XMLHttpRequest();
                            var instSetHeader = xhr.setRequestHeader;
                            if (typeof instSetHeader === 'function') {
                              xhr.setRequestHeader = function(n, v) {
                                try {
                                  var hname = String(n).toLowerCase();
                                  if (headerNames.indexOf(hname) < 0) headerNames.push(hname);
                                } catch (e) {}
                                return instSetHeader.call(this, n, v);
                              };
                            }
                            xhr.open('POST', url, true);
                            xhr.withCredentials = true;
                            xhr.timeout = 8000;
                            xhr.setRequestHeader('Accept', 'application/json, text/plain, */*');
                            xhr.setRequestHeader('Content-Type', 'application/x-www-form-urlencoded; charset=UTF-8');
                            xhr.onreadystatechange = function() {
                              if (xhr.readyState === 4) {
                                try {
                                  if (xhr.responseURL && String(xhr.responseURL).indexOf('a_bogus=') >= 0) {
                                    hasABogus = true;
                                  }
                                } catch (e) {}
                                finish(xhr.status, xhr.responseText);
                              }
                            };
                            xhr.onerror = function() { finish(0, ''); };
                            xhr.ontimeout = function() { finish(0, ''); };
                            xhr.onabort = function() { finish(0, ''); };
                            xhr.send(fParams.toString());
                          } catch (e) {
                            finish(0, '');
                          }
                        })();
                    """.trimIndent()
                    wv.evaluateJavascript(js, null)
                }

                val raw = try {
                    withTimeoutOrNull(9_000L) { deferred.await() }.orEmpty()
                } finally {
                    pendingCalls.remove(callId)
                }

                if (raw.isBlank()) {
                    Log.w(TAG, "sameOriginWrite $path timed out awaiting XHR callback — resetting warm bridge WebView")
                    withContext(Dispatchers.Main) { destroyWebViewOnMain() }
                    return@withTimeoutOrNull null
                }

                val parsed = runCatching { JSONObject(raw) }.getOrNull()
                val status = parsed?.optInt("status", 0) ?: 0
                val resp = parsed?.optString("body", "").orEmpty().ifBlank { raw }
                val headerNames = mutableListOf<String>()
                parsed?.optJSONArray("headers")?.let { arr ->
                    for (i in 0 until arr.length()) headerNames.add(arr.optString(i).lowercase())
                }
                val hasTicketGuard = headerNames.any { it.startsWith("bd-ticket-guard") }
                val hasCsrf = headerNames.any { it == "x-secsdk-csrf-token" }
                val hasWebSig = headerNames.any { it == "x-secsdk-web-signature" }
                val hasABogus = parsed?.optBoolean("hasABogus", false) ?: false
                val statusCode = runCatching { JSONObject(resp).optInt("status_code", -1) }.getOrDefault(-1)

                Log.i(
                    TAG,
                    "sameOriginWrite $path xhrStatus=$status bodyLen=${resp.length} " +
                        "bdTicketGuard=$hasTicketGuard csrfToken=$hasCsrf secsdkWebSig=$hasWebSig aBogus=$hasABogus " +
                        "statusCode=$statusCode headers=${headerNames.joinToString(",")}"
                )

                // Self-heal when XHR failed at network/bridge layer (status=0)
                if (status == 0) {
                    Log.w(TAG, "sameOriginWrite $path returned xhrStatus=0 — resetting warm bridge WebView")
                    withContext(Dispatchers.Main) { destroyWebViewOnMain() }
                    return@withTimeoutOrNull null
                }

                // status_code=8 means the session was revoked/not logged in: wipe stale tickets & kill dirty WebView
                if (statusCode == 8 || resp.contains("\"status_code\":8")) {
                    Log.w(TAG, "session revoked (status_code=8) on $path — clearing stale tickets and destroying dirty bridge WebView")
                    if (isHistoryWrite) historyBackoffUntilMs = System.currentTimeMillis() + HISTORY_BACKOFF_MS
                    withContext(Dispatchers.IO) { authRepository.saveTicketGuardJson("") }
                    withContext(Dispatchers.Main) {
                        activeWebView?.evaluateJavascript(CLEAR_STALE_TICKETS_JS, null)
                        destroyWebViewOnMain()
                    }
                }

                // Harvest non-protected refreshed tokens OFF the main thread to avoid UI jank / ANR
                withContext(Dispatchers.IO) {
                    val rawUpdated = runCatching {
                        CookieManager.getInstance().getCookie("https://www.douyin.com").orEmpty()
                    }.getOrDefault("")
                    if (rawUpdated.isNotBlank()) {
                        val safeUpdates = CookieHelper.filterSafeResponseCookies(
                            existing = authRepository.getCookieMap(),
                            incomingUpdates = CookieHelper.parseCookieString(rawUpdated),
                        )
                        if (safeUpdates.isNotEmpty()) {
                            authRepository.mergeCookieMap(safeUpdates, overwrite = true)
                        }
                    }
                }
                resp
            }
        } finally {
            scheduleIdleDestroy()
        }
    }

    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun ensureWarmWebView(
        repoCookies: Map<String, String>,
        currentSid: String,
        targetPage: String,
    ): WebView? {
        val readyNow = withContext(Dispatchers.Main) {
            val existing = activeWebView
            val ready = pageReadyDeferred
            if (existing != null && ready != null && ready.isCompleted &&
                boundSessionKey == currentSid && boundPageUrl == targetPage
            ) {
                existing
            } else {
                null
            }
        }
        if (readyNow != null) return readyNow

        val waitReady = CompletableDeferred<Boolean>()
        // Sync cookies & read saved TicketGuard JSON on IO thread before touching Main thread WebView
        val savedTicketJson = withContext(Dispatchers.IO) {
            runCatching {
                val cm = CookieManager.getInstance()
                cm.setAcceptCookie(true)
                syncCookiesOnlyIfMissing(cm, repoCookies, currentSid)
            }
            authRepository.loadTicketGuardJson().trim()
        }
        val created = withContext(Dispatchers.Main) {
            destroyWebViewOnMain()

            val cm = CookieManager.getInstance()
            val wv = WebView(appContext)
            activeWebView = wv
            boundSessionKey = currentSid
            boundPageUrl = targetPage
            pageReadyDeferred = waitReady

            cm.setAcceptThirdPartyCookies(wv, true)
            wv.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                loadsImagesAutomatically = false
                blockNetworkImage = true
                mediaPlaybackRequiresUserGesture = true
                userAgentString = ABogusSigner.DESKTOP_UA
            }

            wv.addJavascriptInterface(object {
                @JavascriptInterface
                fun onBridgeDiag(info: String) {
                    Log.i(TAG, "bridgeDiag $info")
                }

                @JavascriptInterface
                fun onSecSdkReady() {
                    if (!waitReady.isCompleted) {
                        waitReady.complete(true)
                    }
                }

                @JavascriptInterface
                fun onFetchDone(callId: Int, body: String) {
                    pendingCalls.remove(callId)?.complete(body)
                }
            }, BRIDGE_NAME)

            var probeInjected = false
            var ticketSeedAttempted = false
            wv.webViewClient = object : WebViewClient() {
                override fun shouldInterceptRequest(
                    view: WebView?,
                    request: WebResourceRequest?,
                ): WebResourceResponse? {
                    val url = request?.url?.toString().orEmpty().lowercase()
                    // Explicitly allow security SDK scripts/wasm/json (never starve secsdk init)
                    val path = url.substringBefore('?')
                    if (path.endsWith(".js") || path.endsWith(".wasm") || path.endsWith(".json") ||
                        path.endsWith(".mjs")
                    ) {
                        return super.shouldInterceptRequest(view, request)
                    }
                    // Block heavy media/images/fonts so the headless bridge uses minimal traffic & RAM
                    if (path.endsWith(".png") || path.endsWith(".jpg") || path.endsWith(".jpeg") ||
                        path.endsWith(".webp") || path.endsWith(".gif") || path.endsWith(".svg") ||
                        path.endsWith(".woff") || path.endsWith(".woff2") || path.endsWith(".ttf") ||
                        path.endsWith(".mp4") || path.endsWith(".m4s") || path.endsWith(".mp3") ||
                        path.endsWith(".aac") || path.endsWith(".webm") || path.endsWith(".ts") ||
                        path.endsWith(".flv") || path.endsWith(".m4a") || path.endsWith(".hls") ||
                        path.endsWith(".mpd") || path.endsWith(".m3u8") ||
                        url.contains("douyinvod.com") || url.contains("douyinpic.com") || url.contains("byteimg.com")
                    ) {
                        return WebResourceResponse("text/plain", "utf-8", ByteArrayInputStream(ByteArray(0)))
                    }
                    return super.shouldInterceptRequest(view, request)
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    if (view == null) return
                    // Never let the bridge page actually decode/play feed videos
                    view.evaluateJavascript(PAUSE_VIDEOS_JS, null)
                    if (url.isNullOrBlank() || !url.startsWith("https://www.douyin.com")) return

                    // If localStorage is missing tickets (e.g. after backup restore or LAN push),
                    // seed them once from AuthRepository and reload so securitySDK picks them up.
                    if (!ticketSeedAttempted && savedTicketJson.startsWith("{")) {
                        ticketSeedAttempted = true
                        val seedPayloadLiteral = JSONObject.quote(savedTicketJson)
                        val seedJs = """
                            (function() {
                              try {
                                var hasSec = false, hasCrypt = false;
                                for (var i = 0; i < localStorage.length; i++) {
                                  var k = localStorage.key(i) || '';
                                  if (k.indexOf('s_sdk_sign_data_key/web_protect') >= 0) hasSec = true;
                                  if (k.indexOf('s_sdk_crypt_sdk') >= 0) hasCrypt = true;
                                }
                                if (hasSec && hasCrypt) return 'already';
                                var map = JSON.parse($seedPayloadLiteral);
                                var seeded = 0;
                                Object.keys(map).forEach(function(key) {
                                  var val = map[key];
                                  if (key && typeof val === 'string' && val.length > 0 && !localStorage.getItem(key)) {
                                    localStorage.setItem(key, val);
                                    seeded++;
                                  }
                                });
                                return seeded > 0 ? 'seeded' : 'none';
                              } catch (e) { return 'err'; }
                            })();
                        """.trimIndent()
                        view.evaluateJavascript(seedJs) { res ->
                            if (res != null && res.contains("seeded")) {
                                Log.i(TAG, "seeded saved TicketGuard localStorage keys — reloading bridge page")
                                view.reload()
                            } else if (!probeInjected) {
                                probeInjected = true
                                injectReadyProbe(view)
                            }
                        }
                        return
                    }

                    if (probeInjected) return
                    probeInjected = true
                    injectReadyProbe(view)
                }
            }

            wv.loadUrl(targetPage)
            wv
        }

        val ok = withTimeoutOrNull(18_000L) { waitReady.await() } ?: false
        if (!ok) {
            Log.w(TAG, "TicketGuard bridge not ready (secsdk/tickets missing within timeout) — refusing unsigned write")
            withContext(Dispatchers.Main) { destroyWebViewOnMain() }
            return null
        }
        return created
    }

    private fun injectReadyProbe(view: WebView) {
        val probeJs = """
            (function() {
              function hasTickets() {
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
                return sec && crypt;
              }
              var waited = 0;
              var bdmsSeenAt = -1;
              function diagJson() {
                var xhrSendNative = true;
                try { xhrSendNative = XMLHttpRequest.prototype.send.toString().indexOf('[native code]') >= 0; } catch (e) {}
                return JSON.stringify({
                  path: location.pathname,
                  readyState: document.readyState,
                  waitedMs: waited,
                  hasTickets: hasTickets(),
                  securitySDK: !!window.securitySDK,
                  ucReceipt: !!window.__UC_SECURE_REQUEST_RECEIPT__,
                  bdms: !!window.bdms,
                  xhrSendWrapped: !xhrSendNative
                });
              }
              function checkReady() {
                var secReady = !!(
                  (window.securitySDK && (window.__UC_SECURE_REQUEST_RECEIPT__ || window.__UC_SECURE_REQUEST_TRACE_V2__)) ||
                  window.uc_secure_consumer ||
                  (window.secsdk && window.secsdk.csrf)
                );
                var bdmsReady = !!(window.bdms || window.byted_acrawler || window._byted_acrawler);
                if (bdmsReady && bdmsSeenAt < 0) bdmsSeenAt = waited;
                var ticketsOk = hasTickets();
                var ready = ticketsOk && document.readyState === 'complete' &&
                  ((secReady && waited >= 1500) || (bdmsReady && (waited - bdmsSeenAt) >= 4000));
                if (ready) {
                  setTimeout(function() {
                    try { window.$BRIDGE_NAME.onBridgeDiag(diagJson()); } catch (e) {}
                    window.$BRIDGE_NAME.onSecSdkReady();
                  }, 250);
                  return;
                }
                if (waited >= 15000) {
                  try { window.$BRIDGE_NAME.onBridgeDiag('TIMEOUT ' + diagJson()); } catch (e) {}
                  return;
                }
                waited += 150;
                setTimeout(checkReady, 150);
              }
              checkReady();
            })();
        """.trimIndent()
        view.evaluateJavascript(probeJs, null)
    }

    /**
     * Preserves native Chromium `HttpOnly; Secure; SameSite` cookies whenever WebView already holds
     * the exact same `sessionid` (e.g. right after `WebLoginScreen` login). Only seeds cookies when
     * the WebView jar is missing the current `sessionid` (e.g. restored from backup file or pasted).
     */
    private fun syncCookiesOnlyIfMissing(
        cm: CookieManager,
        repoCookies: Map<String, String>,
        repoSid: String,
    ) {
        if (repoSid.isBlank()) return
        val existingRaw = cm.getCookie("https://www.douyin.com").orEmpty()
        val existingMap = CookieHelper.parseCookieString(existingRaw)
        val webSid = existingMap["sessionid"].orEmpty().ifBlank { existingMap["sessionid_ss"].orEmpty() }
        if (webSid == repoSid) {
            return
        }
        for ((k, v) in repoCookies) {
            if (k.isNotBlank() && v.isNotBlank()) {
                cm.setCookie("https://www.douyin.com", "$k=$v; Domain=.douyin.com; Path=/; Secure")
            }
        }
        cm.flush()
    }

    private fun scheduleIdleDestroy() {
        idleDestroyJob?.cancel()
        idleDestroyJob = bridgeScope.launch {
            delay(IDLE_TTL_MS)
            actionMutex.withLock {
                destroyWebViewOnMain()
            }
        }
    }

    private fun destroyWebViewOnMain() {
        pageReadyDeferred?.cancel()
        pageReadyDeferred = null
        boundSessionKey = ""
        boundPageUrl = ""
        pendingCalls.values.forEach { it.complete("") }
        pendingCalls.clear()
        activeWebView?.let { wv ->
            activeWebView = null
            runCatching {
                wv.stopLoading()
                wv.clearCache(true)
                wv.loadUrl("about:blank")
                wv.clearHistory()
                wv.removeAllViews()
                wv.destroy()
            }
        }
    }

    companion object {
        private const val TAG = "TicketGuardSigner"
        private const val BRIDGE_NAME = "DyWriteBridge"
        private const val BOOTSTRAP_PAGE_URL = "https://www.douyin.com/user/self"
        private const val IDLE_TTL_MS = 30_000L
        private const val HISTORY_BACKOFF_MS = 60_000L
        private const val CLEAR_STALE_TICKETS_JS = """
            (function() {
                try {
                    var rm = [];
                    for (var i = 0; i < localStorage.length; i++) {
                        var k = localStorage.key(i) || '';
                        if (k.indexOf('s_sdk_sign_data_key/web_protect') >= 0 || k.indexOf('s_sdk_crypt_sdk') >= 0) rm.push(k);
                    }
                    rm.forEach(function(k) { localStorage.removeItem(k); });
                } catch (e) {}
            })();
        """
        private const val PAUSE_VIDEOS_JS = """
            (function() {
                try {
                    document.querySelectorAll('video').forEach(function(v) {
                        try { v.pause(); v.muted = true; } catch (e) {}
                    });
                } catch (e) {}
            })();
        """
    }
}
