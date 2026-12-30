package com.angus.dylite.core.network

import android.util.Log
import com.angus.dylite.core.auth.AuthRepository
import com.angus.dylite.core.auth.CookieHelper
import com.angus.dylite.core.location.ChinaCityCatalog
import com.angus.dylite.core.model.Author
import com.angus.dylite.core.model.Aweme
import com.angus.dylite.core.model.AwemeDetailResponse
import com.angus.dylite.core.model.CommentListResponse
import com.angus.dylite.core.model.CommentPublishResponse
import com.angus.dylite.core.model.DanmakuResponse
import com.angus.dylite.core.model.DanmakuSendResponse
import com.angus.dylite.core.model.DiggResponse
import com.angus.dylite.core.model.FeedResponse
import com.angus.dylite.core.model.HotSearchResponse
import com.angus.dylite.core.model.MixAwemeListResponse
import com.angus.dylite.core.model.PublishLocationResolver
import com.angus.dylite.core.model.SearchResponse
import com.angus.dylite.core.model.SearchSuggestResponse
import com.angus.dylite.core.model.UserListResponse
import com.angus.dylite.core.model.UserProfileResponse
import com.angus.dylite.core.model.UserWorksResponse
import com.angus.dylite.core.player.Ipv4FirstDns
import com.angus.dylite.core.signer.ABogusSigner
import com.angus.dylite.core.signer.TicketGuardSigner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlin.random.Random

class DouyinWebApi(
    private val authRepository: AuthRepository,
    private val signer: ABogusSigner,
    private val ticketGuardSigner: TicketGuardSigner? = null,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    val okHttpClient: OkHttpClient = OkHttpClient.Builder()
        .dns(Ipv4FirstDns)
        .connectionPool(ConnectionPool(16, 5, TimeUnit.MINUTES))
        .dispatcher(Dispatcher().apply {
            maxRequests = 64
            maxRequestsPerHost = 16
        })
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(12, TimeUnit.SECONDS)
        .writeTimeout(12, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private val noRedirectClient: OkHttpClient = okHttpClient.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private val bootstrapMutex = Mutex()
    @Volatile
    private var bootstrapped = false

    // Strict rate-limiter for optional video location enrichment (max 1 in-flight, >=250ms interval)
    private val locationFetchMutex = Mutex()
    @Volatile
    private var lastLocationFetchAtMs = 0L

    @Volatile
    private var cachedSelfAuthor: Author? = null
    @Volatile
    private var selfAuthorLoadedFromPrefs = false

    // Persisted recommendation feedback & cross-session dedup ring buffers (~6 KB total in prefs)
    private val feedbackLock = Any()
    private val recentSeenGids = LinkedHashSet<String>().apply {
        addAll(authRepository.loadRecommendIdRing("seen"))
    }
    private val finishedGids = LinkedHashSet<String>().apply {
        addAll(authRepository.loadRecommendIdRing("finished"))
    }
    private val likedGids = LinkedHashSet<String>().apply {
        addAll(authRepository.loadRecommendIdRing("liked"))
    }
    private val halfMinGids = LinkedHashSet<String>().apply {
        addAll(authRepository.loadRecommendIdRing("half_min"))
    }
    private val fullMinGids = LinkedHashSet<String>().apply {
        addAll(authRepository.loadRecommendIdRing("full_min"))
    }

    fun isRecommendSeen(awemeId: String): Boolean {
        if (awemeId.isBlank()) return false
        return synchronized(feedbackLock) { awemeId in recentSeenGids }
    }

    fun recordRecommendSeen(ids: Collection<String>) {
        if (ids.isEmpty()) return
        val snapshot = synchronized(feedbackLock) {
            for (id in ids) {
                if (id.isNotBlank()) addBounded(recentSeenGids, id, 300)
            }
            recentSeenGids.toList()
        }
        authRepository.saveRecommendIdRing("seen", snapshot)
    }

    fun recordRecommendFinished(awemeId: String) {
        if (awemeId.isBlank()) return
        val snapshot = synchronized(feedbackLock) {
            addBounded(finishedGids, awemeId, 20)
            finishedGids.toList()
        }
        authRepository.saveRecommendIdRing("finished", snapshot)
    }

    fun recordRecommendLiked(awemeId: String) {
        if (awemeId.isBlank()) return
        val snapshot = synchronized(feedbackLock) {
            addBounded(likedGids, awemeId, 20)
            likedGids.toList()
        }
        authRepository.saveRecommendIdRing("liked", snapshot)
    }

    fun recordRecommendWatchDuration(awemeId: String, watchedMs: Long) {
        if (awemeId.isBlank() || watchedMs < 30_000L) return
        val (halfSnap, fullSnap) = synchronized(feedbackLock) {
            addBounded(halfMinGids, awemeId, 20)
            val full = if (watchedMs >= 60_000L) {
                addBounded(fullMinGids, awemeId, 20)
                fullMinGids.toList()
            } else null
            halfMinGids.toList() to full
        }
        authRepository.saveRecommendIdRing("half_min", halfSnap)
        if (fullSnap != null) authRepository.saveRecommendIdRing("full_min", fullSnap)
    }

    private fun addBounded(set: LinkedHashSet<String>, value: String, maxSize: Int) {
        set.remove(value)
        set.add(value)
        while (set.size > maxSize) {
            val first = set.firstOrNull() ?: break
            set.remove(first)
        }
    }

    private fun buildMergedFilterGids(extra: String): String {
        val merged = LinkedHashSet<String>()
        if (extra.isNotBlank()) {
            extra.split(',').asReversed().forEach { s ->
                val t = s.trim()
                if (t.isNotBlank() && merged.size < 48) merged.add(t)
            }
        }
        synchronized(feedbackLock) {
            // Send the MOST RECENTLY seen IDs first so Douyin never re-serves videos we just watched
            val seenList = recentSeenGids.toList()
            for (i in seenList.lastIndex downTo 0) {
                if (merged.size >= 48) break
                merged.add(seenList[i])
            }
        }
        return merged.joinToString(",")
    }

    private fun buildVideoPreferJson(): String {
        fun encodeIds(ids: Collection<String>): String =
            ids.joinToString(prefix = "[", postfix = "]") { "\"$it\"" }
        return synchronized(feedbackLock) {
            """{"fsn":${encodeIds(finishedGids)},"like":${encodeIds(likedGids)},"halfMin":${encodeIds(halfMinGids)},"min":${encodeIds(fullMinGids)}}"""
        }
    }

    suspend fun ensureBootstrapped() {
        val currentMap = authRepository.getCookieMap()
        // Repair mobile-webview low screen dimensions in Cookie so Douyin serves 1080P/2K/4K bitrates
        val sw = currentMap["dy_swidth"]?.toIntOrNull() ?: 0
        val sh = currentMap["dy_sheight"]?.toIntOrNull() ?: 0
        if (sw < 1920 || sh < 1080) {
            authRepository.mergeCookieMap(
                mapOf(
                    "dy_swidth" to "2560",
                    "dy_sheight" to "1440",
                    "device_web_cpu_core" to "24",
                    "device_web_memory_size" to "8",
                ),
                overwrite = true,
            )
        }
        if (!currentMap["ttwid"].isNullOrBlank() && !currentMap["s_v_web_id"].isNullOrBlank()) {
            bootstrapped = true
            return
        }
        bootstrapMutex.withLock {
            val map = authRepository.getCookieMap()
            if (!map["ttwid"].isNullOrBlank() && !map["s_v_web_id"].isNullOrBlank()) {
                bootstrapped = true
                return@withLock
            }
            withContext(Dispatchers.IO) {
                val initCookies = LinkedHashMap<String, String>()
                if (map["s_v_web_id"].isNullOrBlank()) {
                    initCookies["s_v_web_id"] =
                        "verify_${randomHex(8)}_${randomHex(4)}_${randomHex(4)}_${randomHex(4)}_${randomHex(12)}"
                }
                initCookies["dy_swidth"] = "2560"
                initCookies["dy_sheight"] = "1440"
                initCookies["device_web_cpu_core"] = "24"
                initCookies["device_web_memory_size"] = "8"

                if (map["ttwid"].isNullOrBlank()) {
                    fetchTtwid()?.let { initCookies["ttwid"] = it }
                }

                // Fetch __ac_nonce from Douyin desktop homepage
                fetchHomepageNonce(initCookies)

                val nonce = initCookies["__ac_nonce"] ?: map["__ac_nonce"]
                if (!nonce.isNullOrBlank() && map["__ac_signature"].isNullOrBlank()) {
                    val sig = signer.generateAcSignature(nonce)
                    if (sig.isNotBlank()) {
                        initCookies["__ac_signature"] = sig
                        Log.d(TAG, "Generated __ac_signature from __ac_nonce")
                    }
                }

                if (map["msToken"].isNullOrBlank()) {
                    initCookies["msToken"] = randomMsToken()
                }

                authRepository.mergeCookieMap(initCookies, overwrite = false)
                bootstrapped = true
                Log.i(TAG, "Bootstrap complete: keys=${authRepository.getCookieMap().keys}")
            }
        }
    }

    suspend fun getRecommendFeed(
        refreshIndex: Int = 1,
        count: Int = 12,
        filterGids: String = "",
        viewCount: Int = 0,
        forcePullMore: Boolean = false,
    ): Result<FeedResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        val mergedFilterGids = buildMergedFilterGids(filterGids)
        val usePullMore = forcePullMore || refreshIndex > 1 || mergedFilterGids.isNotBlank()
        val videoPreferJson = buildVideoPreferJson()
        val rawData = if (!usePullMore) {
            """{"videoPrefer":$videoPreferJson,"is_client":false,"ff_danmaku_status":1,"danmaku_switch_status":0,"is_dash_user":1,"related_recommend":1,"is_xigua_user":0}"""
        } else {
            """{"videoPrefer":$videoPreferJson,"seo_info":"","is_client":false,"ff_danmaku_status":1,"danmaku_switch_status":1,"is_dash_user":1,"is_auto_play":0,"is_full_screen":0,"is_full_webscreen":0,"is_mute":0,"is_speed":1,"is_visible":1,"related_recommend":1,"is_xigua_user":0}"""
        }
        params["filterGids"] = mergedFilterGids
        params["tag_id"] = ""
        params["share_aweme_id"] = ""
        params["live_insert_type"] = ""
        params["count"] = count.toString()
        params["refresh_index"] = refreshIndex.toString()
        params["video_type_select"] = "1"
        params["aweme_pc_rec_raw_data"] = rawData
        params["pull_type"] = if (usePullMore) "2" else "0"
        params["min_window"] = "0"
        params["free_right"] = "0"
        params["view_count"] = viewCount.toString()
        params["plug_block"] = "0"
        params["ug_source"] = ""
        params["creative_id"] = ""
        params["webcast_sdk_version"] = "170400"
        params["webcast_version_code"] = "170400"
        appendAuthParams(params, includeUifid = true)
        val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/tab/feed/")

        val body = executeGet(
            path = "/aweme/v1/web/tab/feed/",
            params = params,
            referer = "https://www.douyin.com/?recommend=1",
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        json.decodeFromString<FeedResponse>(body)
    }

    suspend fun getFeaturedFeed(
        refreshIndex: Int = 1,
        count: Int = 12,
        filterGids: String = "",
        presentedIds: String = "",
    ): Result<FeedResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["module_id"] = "3003101"
        params["count"] = count.toString()
        params["filterGids"] = filterGids
        params["presented_ids"] = presentedIds
        params["refresh_index"] = refreshIndex.toString()
        params["refer_id"] = ""
        params["refer_type"] = "10"
        params["pull_type"] = "2"
        params["awemePcRecRawData"] = """{"is_xigua_user":0,"danmaku_switch_status":0,"is_client":false}"""
        params["Seo-Flag"] = "0"
        params["install_time"] = ((System.currentTimeMillis() / 1000) - 86400).toString()
        params["tag_id"] = ""
        params["use_lite_type"] = "0"
        params["pre_log_id"] = ""
        params["pre_item_ids"] = presentedIds
        params["pre_room_ids"] = ""
        params["xigua_user"] = "0"
        params["active_id"] = ""
        params["is_active_tab"] = "false"
        appendAuthParams(params)

        val body = executePost("/aweme/v2/web/module/feed/", params, emptyMap(), "https://www.douyin.com/channel/300203")
        json.decodeFromString<FeedResponse>(body)
    }

    suspend fun getChannelFeed(
        tagId: String,
        fallbackKeyword: String,
        refreshIndex: Int = 1,
        count: Int = 16,
        filterGids: String = "",
        presentedIds: String = "",
    ): Result<FeedResponse> = runCatching {
        if (tagId.isBlank()) {
            return getFeaturedFeed(
                refreshIndex = refreshIndex,
                count = count,
                filterGids = filterGids,
                presentedIds = presentedIds,
            )
        }
        ensureBootstrapped()
        val channelResp = runCatching {
            val params = baseParams()
            params["tag_id"] = tagId
            params["count"] = count.toString()
            params["refresh_index"] = refreshIndex.toString()
            params["filterGids"] = filterGids
            params["pull_type"] = if (refreshIndex > 1) "2" else "0"
            params["video_type_select"] = "1"
            params["aweme_pc_rec_raw_data"] =
                """{"is_client":false,"ff_danmaku_status":1,"danmaku_switch_status":0,"is_dash_user":1,"is_xigua_user":0}"""
            appendAuthParams(params, includeUifid = true)
            val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/channel/feed/")
            val body = executeGet(
                path = "/aweme/v1/web/channel/feed/",
                params = params,
                referer = "https://www.douyin.com/channel/$tagId",
                alreadySigned = true,
                extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
            )
            json.decodeFromString<FeedResponse>(body)
        }.getOrNull()

        if (channelResp != null && channelResp.resolvedAwemes().any { it.isPlayableVideo }) {
            return@runCatching channelResp
        }

        val kw = fallbackKeyword.ifBlank { "精选" }
        val offset = ((refreshIndex - 1).coerceAtLeast(0)) * count
        val searchResp = searchVideos(
            keyword = kw,
            offset = offset,
            count = count,
            sortType = "0",
        ).getOrThrow()
        FeedResponse(
            statusCode = searchResp.statusCode,
            statusMsg = searchResp.statusMsg,
            awemeList = searchResp.resolvedAwemes(),
        )
    }

    suspend fun getNearbyFeed(
        cityName: String,
        cityCode: String = "",
        refreshIndex: Int = 1,
        count: Int = 12,
        filterGids: String = "",
    ): Result<FeedResponse> = runCatching {
        ensureBootstrapped()
        val nearbyResp = runCatching {
            val params = baseParams()
            params["count"] = count.toString()
            params["refresh_index"] = refreshIndex.toString()
            params["filterGids"] = filterGids
            params["pull_type"] = if (refreshIndex > 1) "2" else "0"
            val effectiveCityCode = cityCode.ifBlank {
                ChinaCityCatalog.findByName(cityName)?.code.orEmpty()
            }
            if (effectiveCityCode.isNotBlank()) {
                params["city"] = effectiveCityCode
            }
            if (cityName.isNotBlank()) {
                params["city_name"] = cityName
            }
            appendAuthParams(params, includeUifid = true)
            val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/nearby/feed/")
            val body = executeGet(
                path = "/aweme/v1/web/nearby/feed/",
                params = params,
                referer = "https://www.douyin.com/",
                alreadySigned = true,
                extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
            )
            json.decodeFromString<FeedResponse>(body)
        }.getOrNull()

        if (nearbyResp != null && nearbyResp.resolvedAwemes().any { it.isPlayableVideo }) {
            return@runCatching nearbyResp
        }

        // Seamless city-targeted fallback when nearby/feed requires extra risk checks
        val query = if (cityName.isNotBlank()) "$cityName 同城" else "同城热门"
        val offset = ((refreshIndex - 1).coerceAtLeast(0)) * count
        val searchResp = searchVideos(
            keyword = query,
            offset = offset,
            count = count,
            publishTime = "7",
        ).getOrThrow()
        FeedResponse(
            statusCode = searchResp.statusCode,
            statusMsg = searchResp.statusMsg,
            awemeList = searchResp.resolvedAwemes(),
        )
    }

    suspend fun getFollowFeed(
        cursor: Long = 0L,
        level: Int = 1,
        count: Int = 12,
    ): Result<FeedResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params.remove("update_version_code")
        params["cursor"] = cursor.toString()
        params["level"] = level.toString()
        params["count"] = count.toString()
        params["pull_type"] = "0"
        params["aweme_ids"] = ""
        params["room_ids"] = ""
        params["pc_client_type"] = "3"
        params["support_h265"] = "1"
        params["support_dash"] = "1"
        params["webcast_sdk_version"] = "170400"
        params["webcast_version_code"] = "170400"
        appendAuthParams(params)
        params.remove("uifid")

        val body = executeGet("/aweme/v1/web/follow/feed/", params, "https://www.douyin.com/follow")
        val resp = json.decodeFromString<FeedResponse>(body)
        if (resp.statusCode == 8) {
            throw IllegalStateException("请先登录后查看关注内容")
        }
        resp
    }

    suspend fun getHotSearch(): Result<HotSearchResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        appendAuthParams(params)
        val body = executeGet("/aweme/v1/web/hot/search/list/", params, "https://www.douyin.com/search/")
        json.decodeFromString<HotSearchResponse>(body)
    }

    suspend fun getSearchSuggestions(keyword: String): Result<List<String>> = runCatching {
        val kw = keyword.trim()
        if (kw.isBlank()) return@runCatching emptyList()
        ensureBootstrapped()
        val params = baseParams()
        params["keyword"] = kw
        params["source"] = "normal_search"
        params["from_group_id"] = ""
        appendAuthParams(params)
        val encoded = URLEncoder.encode(kw, "UTF-8")
        val body = executeGet(
            path = "/aweme/v1/web/search/sug/",
            params = params,
            referer = "https://www.douyin.com/search/$encoded",
        )
        val resp = json.decodeFromString<SearchSuggestResponse>(body)
        resp.sugList.orEmpty()
            .map { it.content.trim() }
            .filter { it.isNotBlank() }
            .distinct()
    }

    suspend fun getMixAwemeList(
        mixId: String,
        cursor: Long = 0L,
        count: Int = 20,
        refererAwemeId: String = "",
    ): Result<MixAwemeListResponse> = runCatching {
        if (mixId.isBlank()) throw IllegalArgumentException("合集 ID 为空")
        ensureBootstrapped()
        val params = baseParams()
        params["mix_id"] = mixId
        params["cursor"] = cursor.toString()
        params["count"] = count.toString()
        appendAuthParams(params, includeUifid = true)
        val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/mix/aweme/")
        val referer = if (refererAwemeId.isNotBlank()) {
            "https://www.douyin.com/video/$refererAwemeId"
        } else {
            "https://www.douyin.com/collection/$mixId"
        }
        val body = executeGet(
            path = "/aweme/v1/web/mix/aweme/",
            params = params,
            referer = referer,
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        json.decodeFromString<MixAwemeListResponse>(body)
    }

    suspend fun searchVideos(
        keyword: String,
        offset: Int = 0,
        count: Int = 15,
        searchId: String = "",
        sortType: String = "0",
        publishTime: String = "0",
        filterDuration: String = "",
    ): Result<SearchResponse> = runCatching {
        ensureBootstrapped()
        val hasFilter = sortType != "0" || publishTime != "0" || filterDuration.isNotBlank()
        val params = baseParams()
        params["search_channel"] = "aweme_video_web"
        params["enable_history"] = "1"
        params["keyword"] = keyword
        params["search_source"] = if (hasFilter) "tab_search" else "normal_search"
        params["query_correct_type"] = "1"
        params["is_filter_search"] = if (hasFilter) "1" else "0"
        if (hasFilter) {
            params["sort_type"] = sortType
            params["publish_time"] = publishTime
            if (filterDuration.isNotBlank()) {
                params["filter_duration"] = filterDuration
            }
            val filterJson = buildString {
                append("""{"sort_type":"$sortType","publish_time":"$publishTime"""")
                if (filterDuration.isNotBlank()) {
                    append(""","filter_duration":"$filterDuration"""")
                }
                append("}")
            }
            params["filter_selected"] = filterJson
        }
        params["from_group_id"] = ""
        params["disable_rs"] = "0"
        params["offset"] = offset.toString()
        params["count"] = count.toString()
        params["need_filter_settings"] = if (offset == 0) "1" else "0"
        if (searchId.isNotBlank()) params["search_id"] = searchId
        params["list_type"] = "single"
        params["pc_search_top_1_params"] = """{"enable_ai_search_top_1":1}"""
        appendAuthParams(params)

        val encoded = URLEncoder.encode(keyword, "UTF-8")
        val referer = "https://www.douyin.com/search/$encoded?type=video"
        val body = executeGet("/aweme/v1/web/general/search/single/", params, referer)
        json.decodeFromString<SearchResponse>(body)
    }

    suspend fun getComments(
        awemeId: String,
        cursor: Int = 0,
        count: Int = 20,
    ): Result<CommentListResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["aweme_id"] = awemeId
        params["cursor"] = cursor.toString()
        params["count"] = count.toString()
        appendAuthParams(params)

        val body = executeGet("/aweme/v1/web/comment/list/", params, "https://www.douyin.com/video/$awemeId")
        json.decodeFromString<CommentListResponse>(body)
    }

    suspend fun getCommentReplies(
        awemeId: String,
        commentId: String,
        cursor: Int = 0,
        count: Int = 10,
    ): Result<CommentListResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["item_id"] = awemeId
        params["comment_id"] = commentId
        params["cursor"] = cursor.toString()
        params["count"] = count.toString()
        params["item_type"] = "0"
        appendAuthParams(params)
        val body = executeGet(
            path = "/aweme/v1/web/comment/list/reply/",
            params = params,
            referer = "https://www.douyin.com/video/$awemeId",
        )
        json.decodeFromString<CommentListResponse>(body)
    }

    suspend fun publishComment(
        awemeId: String,
        text: String,
        replyId: String = "",
        replyToReplyId: String = "",
    ): Result<CommentPublishResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录账号后再评论")
        }
        val cleanText = text.trim()
        if (cleanText.isBlank()) throw IllegalStateException("评论内容不能为空")
        val form = LinkedHashMap<String, String>().apply {
            put("aweme_id", awemeId)
            put("text", cleanText)
            put("text_extra", "[]")
            put("one_level_comment_rank", "-1")
            if (replyId.isNotBlank()) put("reply_id", replyId)
            if (replyToReplyId.isNotBlank()) put("reply_to_reply_id", replyToReplyId)
        }
        val body = executeSameOriginWriteBody(
            path = "/aweme/v1/web/comment/publish",
            form = form,
            referer = "https://www.douyin.com/video/$awemeId",
            actionName = "发表评论",
        )
        val resp = json.decodeFromString<CommentPublishResponse>(body)
        if (resp.statusCode != 0) {
            throw IllegalStateException(resp.statusMsg.ifBlank { "评论失败（code=${resp.statusCode}）" })
        }
        resp
    }

    suspend fun diggComment(
        awemeId: String,
        cid: String,
        like: Boolean,
    ): Result<DiggResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录账号后再点赞")
        }
        val form = linkedMapOf(
            "aweme_id" to awemeId,
            "cid" to cid,
            "digg_type" to if (like) "1" else "2",
            "channel_id" to "0",
        )
        val body = executeSameOriginWriteBody(
            path = "/aweme/v1/web/comment/digg",
            form = form,
            referer = "https://www.douyin.com/video/$awemeId",
            actionName = "评论点赞",
        )
        val resp = json.decodeFromString<DiggResponse>(body)
        if (resp.statusCode != 0) {
            throw IllegalStateException(resp.statusMsg.ifBlank { "点赞失败（code=${resp.statusCode}）" })
        }
        resp
    }

    suspend fun getDanmaku(
        awemeId: String,
        startTimeMs: Long = 0L,
        endTimeMs: Long = 60_000L,
        durationMs: Long = 60_000L,
    ): Result<DanmakuResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["app_name"] = "aweme"
        params["format"] = "json"
        params["group_id"] = awemeId
        params["item_id"] = awemeId
        params["start_time"] = startTimeMs.coerceAtLeast(0L).toString()
        params["end_time"] = endTimeMs.coerceAtLeast(startTimeMs + 1000L).toString()
        params["duration"] = durationMs.coerceAtLeast(1000L).toString()
        params["authentication_token"] = ""
        params["pc_libra_divert"] = "Windows"
        params["support_h265"] = "0"
        params["support_dash"] = "1"
        appendAuthParams(params)
        val body = executeGet(
            path = "/aweme/v1/web/danmaku/get_v2/",
            params = params,
            referer = "https://www.douyin.com/video/$awemeId",
        )
        json.decodeFromString<DanmakuResponse>(body)
    }

    private suspend fun executeSameOriginWriteBody(
        path: String,
        form: Map<String, String>,
        referer: String,
        extraQuery: Map<String, String> = emptyMap(),
        actionName: String,
    ): String {
        val bridge = ticketGuardSigner
            ?: throw IllegalStateException("${actionName}通道未初始化")
        val body = bridge.executeSameOriginPost(
            path = path,
            form = form,
            pageUrl = referer,
            extraQuery = extraQuery,
        ).orEmpty()
        if (body.isBlank()) {
            throw IllegalStateException("${actionName}网络响应超时，请稍后重试")
        }
        if (body.trim().equals("blocked", ignoreCase = true)) {
            throw IllegalStateException("${actionName}触发风控限制，请在设置中刷新登录")
        }
        return body
    }

    private suspend fun executeSameOriginDigg(
        path: String,
        form: Map<String, String>,
        referer: String,
        extraQuery: Map<String, String> = emptyMap(),
        actionName: String,
    ): DiggResponse {
        val body = executeSameOriginWriteBody(
            path = path,
            form = form,
            referer = referer,
            extraQuery = extraQuery,
            actionName = actionName,
        )
        val resp = json.decodeFromString<DiggResponse>(body)
        if (resp.statusCode != 0) {
            Log.w(TAG, "$actionName returned code=${resp.statusCode} msg=${resp.statusMsg}")
            val errMsg = if (resp.statusCode == 8 || resp.statusMsg.contains("未登录")) {
                "当前登录已失效，请在设置中重新登录"
            } else {
                resp.statusMsg.ifBlank { "${actionName}失败（code=${resp.statusCode}）" }
            }
            throw IllegalStateException(errMsg)
        }
        return resp
    }

    suspend fun diggItem(
        awemeId: String,
        like: Boolean,
    ): Result<DiggResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录后再点赞")
        }
        ensureBootstrapped()
        val form = linkedMapOf(
            "aweme_id" to awemeId,
            "item_type" to "0",
            "type" to if (like) "1" else "0",
        )
        executeSameOriginDigg(
            path = "/aweme/v1/web/commit/item/digg/",
            form = form,
            referer = "https://www.douyin.com/video/$awemeId",
            actionName = "点赞",
        )
    }

    suspend fun collectItem(
        awemeId: String,
        collect: Boolean,
    ): Result<DiggResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录后再收藏")
        }
        ensureBootstrapped()
        val form = linkedMapOf(
            "aweme_id" to awemeId,
            "action" to if (collect) "1" else "0",
            "aweme_type" to "0",
        )
        executeSameOriginDigg(
            path = "/aweme/v1/web/aweme/collect/",
            form = form,
            referer = "https://www.douyin.com/video/$awemeId",
            actionName = if (collect) "收藏" else "取消收藏",
        )
    }

    suspend fun collectMix(
        mixId: String,
        collect: Boolean,
    ): Result<DiggResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录后再收藏合集")
        }
        if (mixId.isBlank()) throw IllegalArgumentException("合集 ID 为空")
        ensureBootstrapped()
        val form = linkedMapOf(
            "mix_id" to mixId,
            "action" to if (collect) "1" else "2",
        )
        executeSameOriginDigg(
            path = "/aweme/v1/web/mix/collect/",
            form = form,
            referer = "https://www.douyin.com/collection/$mixId",
            actionName = if (collect) "收藏合集" else "取消收藏合集",
        )
    }

    suspend fun followUser(
        uid: String,
        secUid: String,
        follow: Boolean,
    ): Result<DiggResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录后再关注")
        }
        if (uid.isBlank() && secUid.isBlank()) {
            throw IllegalArgumentException("作者信息不完整")
        }
        ensureBootstrapped()
        val referer = if (secUid.isNotBlank()) "https://www.douyin.com/user/$secUid" else "https://www.douyin.com/?recommend=1"
        val form = linkedMapOf(
            "type" to if (follow) "1" else "0",
            "from" to "19",
            "from_pre" to "13",
            "channel_id" to "3",
            "from_action" to "19",
        )
        if (uid.isNotBlank()) form["user_id"] = uid
        if (secUid.isNotBlank()) form["sec_user_id"] = secUid

        executeSameOriginDigg(
            path = "/aweme/v1/web/commit/follow/user/",
            form = form,
            referer = referer,
            actionName = "关注",
        )
    }

    suspend fun diggDanmaku(
        awemeId: String,
        danmakuId: String,
        like: Boolean = true,
    ): Result<DiggResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录后再点赞弹幕")
        }
        if (awemeId.isBlank() || danmakuId.isBlank()) {
            throw IllegalArgumentException("弹幕标识不完整")
        }
        ensureBootstrapped()
        val form = linkedMapOf(
            "item_id" to awemeId,
            "danmaku_id" to danmakuId,
            "digg_type" to if (like) "1" else "0",
        )
        executeSameOriginDigg(
            path = "/aweme/v1/web/danmaku/digg/",
            form = form,
            referer = "https://www.douyin.com/video/$awemeId",
            extraQuery = mapOf("app_name" to "aweme", "format" to "json"),
            actionName = "弹幕点赞",
        )
    }

    suspend fun sendDanmaku(
        awemeId: String,
        text: String,
        offsetTimeMs: Long,
    ): Result<DanmakuSendResponse> = runCatching {
        if (!authRepository.isLoggedIn.value) {
            throw IllegalStateException("请先登录后再发送弹幕")
        }
        val clean = text.trim()
        if (clean.isBlank()) {
            throw IllegalArgumentException("弹幕内容不能为空")
        }
        ensureBootstrapped()
        val form = linkedMapOf(
            "item_id" to awemeId,
            "offset_time" to offsetTimeMs.coerceAtLeast(0L).toString(),
            "text" to clean,
            "danmaku_type" to "0",
            "danmaku_scene" to "0",
            "status" to "1",
        )
        val body = executeSameOriginWriteBody(
            path = "/aweme/v1/web/danmaku/create_v2/",
            form = form,
            referer = "https://www.douyin.com/video/$awemeId",
            extraQuery = mapOf("app_name" to "aweme", "format" to "json"),
            actionName = "发送弹幕",
        )
        val resp = json.decodeFromString<DanmakuSendResponse>(body)
        if (resp.statusCode != 0) {
            val errMsg = if (resp.statusCode == 8 || resp.statusMsg.contains("未登录")) {
                "当前登录已失效，请在设置中重新登录"
            } else {
                resp.statusMsg.ifBlank { "发送失败（code=${resp.statusCode}）" }
            }
            throw IllegalStateException(errMsg)
        }
        resp
    }

    fun invalidateSelfProfileCache(freshProfileJson: String = "") {
        cachedSelfAuthor = null
        selfAuthorLoadedFromPrefs = false
        authRepository.saveSelfProfileJson(freshProfileJson)
        if (freshProfileJson.isNotBlank()) {
            val parsed = runCatching { json.decodeFromString<UserProfileResponse>(freshProfileJson).user }.getOrNull()
            if (parsed != null && parsed.uid.isNotBlank() && parsed.uid != "0") {
                cachedSelfAuthor = parsed
                selfAuthorLoadedFromPrefs = true
            }
        }
    }

    fun getCachedSelfProfile(): Author? {
        if (!authRepository.isLoggedIn.value) {
            cachedSelfAuthor = null
            return null
        }
        cachedSelfAuthor?.let { return it }
        if (!selfAuthorLoadedFromPrefs) {
            selfAuthorLoadedFromPrefs = true
            val raw = authRepository.loadSelfProfileJson()
            if (raw.isNotBlank()) {
                cachedSelfAuthor = runCatching { json.decodeFromString<UserProfileResponse>(raw).user }.getOrNull()
            }
        }
        return cachedSelfAuthor
    }

    /**
     * Verifies a candidate cookie string against Douyin's server (`/user/profile/self/`)
     * to guarantee the session is genuinely logged in (non-blank uid) before accepting login.
     */
    suspend fun verifySessionWithCookie(candidateCookie: String): Boolean = withContext(Dispatchers.IO) {
        if (!CookieHelper.hasLoginSession(candidateCookie)) return@withContext false
        runCatching {
            val params = baseParams()
            val mergedCookies = CookieHelper.mergeCookies(authRepository.cookie.value, candidateCookie, overwrite = true)
            val map = CookieHelper.parseCookieString(mergedCookies)
            val wid = CookieHelper.extractWebId(map)
            if (wid.isNotBlank()) params["webid"] = wid
            params["msToken"] = map["msToken"]?.takeIf { it.isNotBlank() } ?: randomMsToken()
            val aBogus = signABogus(encodeQueryForSign(params), "", "/aweme/v1/web/user/profile/self/")
            if (aBogus.isNotBlank()) params["a_bogus"] = aBogus
            val url = "https://www.douyin.com/aweme/v1/web/user/profile/self/?${encodeQuery(params)}"
            val req = Request.Builder().url(url).get()
            applyDesktopHeaders(req, "https://www.douyin.com/user/self", mergedCookies)
            okHttpClient.newCall(req.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use false
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use false
                val parsed = json.decodeFromString<UserProfileResponse>(body)
                val uid = parsed.user?.uid.orEmpty()
                uid.isNotBlank() && uid != "0"
            }
        }.getOrDefault(false)
    }

    suspend fun getSelfProfile(): Result<UserProfileResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        appendAuthParams(params)
        val body = try {
            executeGet("/aweme/v1/web/user/profile/self/", params, "https://www.douyin.com/user/self")
        } catch (e: IllegalStateException) {
            if (e.message.orEmpty().contains("空响应")) {
                throw IllegalStateException("当前登录态已失效或触发风控，请重新登录")
            }
            throw e
        }
        val resp = json.decodeFromString<UserProfileResponse>(body)
        val u = resp.user
        if (resp.statusCode == 8 || u == null || u.uid.isBlank() || u.uid == "0") {
            throw IllegalStateException("当前登录已失效，请在设置中重新登录")
        }
        cachedSelfAuthor = u
        authRepository.saveSelfProfileJson(body)
        if (u.secUid.isNotBlank() && u.ipLocation.isNotBlank()) {
            PublishLocationResolver.cacheAuthorIp(u.secUid, u.ipLocation)
        }
        resp
    }

    suspend fun getOtherUserProfile(secUid: String): Result<UserProfileResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["publish_video_strategy_type"] = "2"
        params["source"] = "channel_pc_web"
        params["sec_user_id"] = secUid
        params["personal_center_strategy"] = "1"
        params["profile_other_record_enable"] = "1"
        params["land_to"] = "1"
        appendAuthParams(params, includeUifid = true)
        val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/user/profile/other/")
        val body = executeGet(
            path = "/aweme/v1/web/user/profile/other/",
            params = params,
            referer = "https://www.douyin.com/user/$secUid",
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        val resp = json.decodeFromString<UserProfileResponse>(body)
        resp.user?.let { u ->
            val loc = PublishLocationResolver.resolveAuthor(u)
            if (loc.isNotBlank()) PublishLocationResolver.cacheAuthorIp(secUid, loc)
        }
        resp
    }

    suspend fun getAwemeDetail(awemeId: String): Result<AwemeDetailResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["aweme_id"] = awemeId
        appendAuthParams(params, includeUifid = true)
        val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/aweme/detail/")
        val body = executeGet(
            path = "/aweme/v1/web/aweme/detail/",
            params = params,
            referer = "https://www.douyin.com/video/$awemeId",
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        json.decodeFromString<AwemeDetailResponse>(body)
    }

    /**
     * Resolves a video's publish location with zero-network Dyyds-style region/city-code mapping first.
     * When the Web feed omits location fields, issues at most ONE rate-limited author profile request
     * (cached per author secUid so the same creator is fetched only once, serialized with >=1.0s cooldown).
     */
    suspend fun resolveVideoLocation(aweme: Aweme): String {
        val local = aweme.resolvedPublishLocation()
        if (local.isNotBlank()) {
            PublishLocationResolver.cacheLocation(aweme.awemeId, aweme.author.secUid, local)
            Log.i("DyPlusIP", "local hit aweme=${aweme.awemeId} -> $local")
            return local
        }
        val cached = PublishLocationResolver.getCached(aweme.awemeId, aweme.author.secUid)
        if (cached != null) {
            Log.i("DyPlusIP", "cache hit aweme=${aweme.awemeId} -> $cached")
            return cached
        }
        if (aweme.author.secUid.isBlank()) {
            Log.w("DyPlusIP", "missing secUid for aweme=${aweme.awemeId}")
            return ""
        }

        return locationFetchMutex.withLock {
            // Re-check cache after acquiring lock
            PublishLocationResolver.getCached(aweme.awemeId, aweme.author.secUid)?.let { return@withLock it }

            // Enforce light 250ms spacing between optional metadata requests
            val now = System.currentTimeMillis()
            val gap = now - lastLocationFetchAtMs
            if (gap in 0 until 250L) {
                kotlinx.coroutines.delay(250L - gap)
            }
            lastLocationFetchAtMs = System.currentTimeMillis()

            // Single request directly to author profile (proven 100% reliable for user.ip_location on Web API)
            val profileRes = getOtherUserProfile(aweme.author.secUid)
            val resolved = profileRes.getOrNull()?.user?.let { PublishLocationResolver.resolveAuthor(it) }.orEmpty()
            if (resolved.isNotBlank()) {
                PublishLocationResolver.cacheLocation(aweme.awemeId, aweme.author.secUid, resolved)
                Log.i("DyPlusIP", "profile hit aweme=${aweme.awemeId} author=${aweme.author.nickname} -> $resolved")
            } else if (profileRes.isSuccess) {
                PublishLocationResolver.cacheLocation(aweme.awemeId, aweme.author.secUid, "")
                Log.i("DyPlusIP", "profile empty ip for author=${aweme.author.nickname}")
            } else {
                Log.e("DyPlusIP", "profile error for author=${aweme.author.nickname}: ${profileRes.exceptionOrNull()?.message}")
            }
            resolved
        }
    }

    suspend fun getFollowingList(
        uid: String,
        secUid: String,
        maxTime: Long = 0L,
        count: Int = 20,
    ): Result<UserListResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["user_id"] = uid
        params["sec_user_id"] = secUid
        params["count"] = count.toString()
        params["offset"] = "0"
        params["min_time"] = "0"
        params["max_time"] = maxTime.toString()
        params["source_type"] = if (maxTime == 0L) "2" else "1"
        params["gps_access"] = "0"
        params["address_book_access"] = "0"
        params["is_top"] = "1"
        appendAuthParams(params)
        val body = executeGet(
            path = "/aweme/v1/web/user/following/list/",
            params = params,
            referer = "https://www.douyin.com/user/$secUid",
        )
        json.decodeFromString<UserListResponse>(body)
    }

    suspend fun getFollowerList(
        uid: String,
        secUid: String,
        maxTime: Long = 0L,
        count: Int = 20,
    ): Result<UserListResponse> = runCatching {
        ensureBootstrapped()
        val effectiveMaxTime = if (maxTime > 0L) maxTime else (System.currentTimeMillis() / 1000L)
        val params = baseParams()
        params["user_id"] = uid
        params["sec_user_id"] = secUid
        params["count"] = count.toString()
        params["offset"] = "0"
        params["min_time"] = "0"
        params["max_time"] = effectiveMaxTime.toString()
        params["source_type"] = if (effectiveMaxTime == 0L) "2" else "1"
        params["gps_access"] = "0"
        params["address_book_access"] = "0"
        params["is_top"] = "1"
        appendAuthParams(params, includeUifid = true)
        val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/user/follower/list/")
        val body = executeGet(
            path = "/aweme/v1/web/user/follower/list/",
            params = params,
            referer = "https://www.douyin.com/user/$secUid",
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        if (body.trim().equals("blocked", ignoreCase = true)) {
            throw IllegalStateException("粉丝列表触发风控限制，请刷新登录")
        }
        json.decodeFromString<UserListResponse>(body)
    }

    suspend fun getFavoriteList(
        secUid: String,
        maxCursor: Long = 0L,
        count: Int = 18,
    ): Result<UserWorksResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["sec_user_id"] = secUid
        params["count"] = count.toString()
        params["max_cursor"] = maxCursor.toString()
        params["min_cursor"] = "0"
        params["whale_cut_token"] = ""
        params["cut_version"] = "1"
        params["publish_video_strategy_type"] = "2"
        appendAuthParams(params, includeUifid = true)
        val referer = "https://www.douyin.com/user/$secUid?showTab=like"
        val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/aweme/favorite/")
        val body = executeGet(
            path = "/aweme/v1/web/aweme/favorite/",
            params = params,
            referer = referer,
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        if (body.trim().equals("blocked", ignoreCase = true)) {
            throw IllegalStateException("喜欢列表触发风控限制，请重新通过网页登录刷新 Cookie")
        }
        json.decodeFromString<UserWorksResponse>(body)
    }

    suspend fun getCollectList(
        cursor: Long = 0L,
        count: Int = 18,
    ): Result<UserWorksResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["publish_video_strategy_type"] = "2"
        appendAuthParams(params, includeUifid = true)
        val form = mapOf("count" to count.toString(), "cursor" to cursor.toString())
        val uifid = withUserCenterSignChain(params, encodeQuery(form), "/aweme/v1/web/aweme/listcollection/")
        val body = executePost(
            path = "/aweme/v1/web/aweme/listcollection/",
            params = params,
            form = form,
            referer = "https://www.douyin.com/user/self?showTab=favorite_collection",
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        if (body.trim().equals("blocked", ignoreCase = true)) {
            throw IllegalStateException("收藏列表触发风控限制，请重新通过网页登录刷新 Cookie")
        }
        json.decodeFromString<UserWorksResponse>(body)
    }

    suspend fun getHistoryList(
        maxCursor: Long = 0L,
        count: Int = 18,
    ): Result<UserWorksResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["count"] = count.toString()
        params["max_cursor"] = maxCursor.toString()
        params["directory"] = "0"
        params["category"] = "0"
        params["status"] = "0"
        appendAuthParams(params)
        val body = executeGet("/aweme/v1/web/history/read/", params, "https://www.douyin.com/user/self?showTab=record")
        json.decodeFromString<UserWorksResponse>(body)
    }

    suspend fun getUserPosts(
        secUid: String,
        maxCursor: Long = 0L,
        count: Int = 18,
    ): Result<UserWorksResponse> = runCatching {
        ensureBootstrapped()
        val params = baseParams()
        params["sec_user_id"] = secUid
        params["count"] = count.toString()
        params["max_cursor"] = maxCursor.toString()
        params["locate_query"] = "false"
        params["show_live_replay_strategy"] = "1"
        params["need_time_list"] = if (maxCursor == 0L) "1" else "0"
        params["time_list_query"] = "0"
        params["whale_cut_token"] = ""
        params["cut_version"] = "1"
        params["publish_video_strategy_type"] = "2"
        params["from_user_page"] = "0"
        params["version_code"] = "290100"
        params["version_name"] = "29.1.0"
        appendAuthParams(params, includeUifid = true)
        val uifid = withUserCenterSignChain(params, "", "/aweme/v1/web/aweme/post/")
        val body = executeGet(
            path = "/aweme/v1/web/aweme/post/",
            params = params,
            referer = "https://www.douyin.com/user/$secUid",
            alreadySigned = true,
            extraHeaders = if (uifid.isNotBlank()) mapOf("uifid" to uifid) else emptyMap(),
        )
        json.decodeFromString<UserWorksResponse>(body)
    }

    private suspend fun signABogus(query: String, body: String, path: String): String {
        val pure = runCatching {
            com.angus.dylite.core.signer.PureABogusSigner.sign(query, body, ABogusSigner.DESKTOP_UA, path)
        }.onFailure {
            Log.w(TAG, "PureABogusSigner failed for $path, falling back to QuickJS: ${it.message}")
        }.getOrDefault("")
        if (pure.isNotBlank()) return pure
        return signer.generateABogus(query, body, ABogusSigner.DESKTOP_UA)
    }

    private suspend fun withUserCenterSignChain(
        params: LinkedHashMap<String, String>,
        bodyStr: String,
        path: String,
    ): String {
        val cookies = authRepository.getCookieMap()
        val uifid = params["uifid"]?.takeIf { it.isNotBlank() }
            ?: cookies["UIFID"]?.takeIf { it.isNotBlank() }
            ?: cookies["UIFID_TEMP"]?.takeIf { it.isNotBlank() }
            ?: ""
        if (uifid.isNotBlank()) {
            params["uifid"] = uifid
        }
        params.remove("a_bogus")
        val aBogus = signABogus(encodeQueryForSign(params), bodyStr, path)
        if (aBogus.isNotBlank()) {
            params["a_bogus"] = aBogus
        }
        val ts = (System.currentTimeMillis() / 1000).toString()
        if (uifid.isNotBlank()) {
            params["uifid"] = uifid
            params["timestamp"] = ts
            params["x-secsdk-web-signature"] = computeSecSdkSignature(params, uifid, ts)
        } else {
            params["timestamp"] = ts
        }
        return uifid
    }

    private suspend fun executeGet(
        path: String,
        params: LinkedHashMap<String, String>,
        referer: String,
        alreadySigned: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String = withContext(Dispatchers.IO) {
        val signedParams = LinkedHashMap(params)
        if (!alreadySigned) {
            signedParams.remove("a_bogus")
            val aBogus = signABogus(encodeQueryForSign(signedParams), "", path)
            if (aBogus.isNotBlank()) {
                signedParams["a_bogus"] = aBogus
            }
        }

        val url = "https://www.douyin.com$path?${encodeQuery(signedParams)}"
        val reqBuilder = Request.Builder().url(url).get()
        applyDesktopHeaders(reqBuilder, referer, authRepository.cookie.value)
        for ((k, v) in extraHeaders) {
            reqBuilder.header(k, v)
        }

        okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
            persistResponseCookies(resp)
            val body = resp.body?.string().orEmpty()
            val errCode = resp.header("bd-tt-error-code").orEmpty()
            if (!resp.isSuccessful) {
                Log.e(TAG, "HTTP ${resp.code} on $path (err=$errCode): ${body.take(200)}")
                throw IllegalStateException("HTTP ${resp.code}: ${body.take(200)}")
            }
            if (body.isBlank()) {
                Log.w(
                    TAG,
                    "Blank response for $path (HTTP ${resp.code}, bd-tt-error-code=$errCode, logid=${resp.header("x-tt-logid")}, webid=${signedParams["webid"]}, uifidLen=${signedParams["uifid"]?.length ?: 0})"
                )
                throw IllegalStateException("接口返回空响应（HTTP ${resp.code}），可能触发临时风控")
            }
            body
        }
    }

    private fun isWriteEndpoint(path: String): Boolean {
        val p = path.lowercase()
        val writeSegments = listOf(
            "commit/", "history/write", "/danmaku/create", "/danmaku/digg",
            "/aweme/favorite/", "/publish", "/delete", "report/", "/upload",
        )
        return writeSegments.any { p.contains(it) }
    }

    private suspend fun executePost(
        path: String,
        params: LinkedHashMap<String, String>,
        form: Map<String, String>,
        referer: String,
        alreadySigned: Boolean = false,
        extraHeaders: Map<String, String> = emptyMap(),
    ): String {
        // Hard guard: authenticated write endpoints must NEVER be sent raw via OkHttp
        // (missing bd-ticket-guard-* signatures causes Douyin to revoke sessionid with status_code=8)
        if (isWriteEndpoint(path)) {
            throw IllegalStateException("写接口 $path 必须通过同源 TicketGuard 桥接发送，已拒绝 OkHttp 裸发")
        }
        for (attempt in 0..1) {
            val signedParams = LinkedHashMap(params)
            if (attempt == 1 && !alreadySigned) {
                // On fallback attempt after empty HTTP 200 / 403, mirror form fields in query as well
                for ((k, v) in form) {
                    if (!signedParams.containsKey(k)) signedParams[k] = v
                }
            }
            val formBodyStr = encodeQuery(form)
            if (!alreadySigned) {
                signedParams.remove("a_bogus")
                val aBogus = signABogus(encodeQueryForSign(signedParams), formBodyStr, path)
                if (aBogus.isNotBlank()) {
                    signedParams["a_bogus"] = aBogus
                }
            }
            val url = "https://www.douyin.com$path?${encodeQuery(signedParams)}"

            val (code, ok, body) = withContext(Dispatchers.IO) {
                val requestBody = formBodyStr.toRequestBody(
                    "application/x-www-form-urlencoded; charset=UTF-8".toMediaType()
                )
                val reqBuilder = Request.Builder()
                    .url(url)
                    .post(requestBody)
                    .header("Origin", "https://www.douyin.com")
                applyDesktopHeaders(reqBuilder, referer, authRepository.cookie.value)
                for ((k, v) in extraHeaders) {
                    reqBuilder.header(k, v)
                }

                okHttpClient.newCall(reqBuilder.build()).execute().use { resp ->
                    persistResponseCookies(resp)
                    val respBody = resp.body?.string().orEmpty()
                    Triple(resp.code, resp.isSuccessful, respBody)
                }
            }
            if (ok && body.isNotBlank()) {
                return body
            }
            if (attempt == 0 && (code == 403 || (ok && body.isBlank()))) {
                continue
            }
            if (ok && body.isBlank()) {
                Log.w(TAG, "Blank POST response for $path (HTTP $code)")
                throw IllegalStateException("接口返回空响应（HTTP $code）")
            }
            Log.e(TAG, "HTTP $code on $path: ${body.take(200)}")
            throw IllegalStateException("HTTP $code: ${body.take(200)}")
        }
        throw IllegalStateException("请求失败，请稍后重试")
    }

    private fun fetchTtwid(): String? {
        return runCatching {
            val payload =
                """{"region":"cn","aid":1768,"needFid":false,"service":"www.ixigua.com","migrate_info":{"ticket":"","source":"node"},"cbUrlProtocol":"https","union":true}"""
            val req = Request.Builder()
                .url("https://ttwid.bytedance.com/ttwid/union/register/")
                .header("User-Agent", ABogusSigner.DESKTOP_UA)
                .header("Accept", "application/json, text/plain, */*")
                .header("Origin", "https://www.douyin.com")
                .header("Referer", "https://www.douyin.com/")
                .post(payload.toRequestBody("application/json; charset=utf-8".toMediaType()))
                .build()
            okHttpClient.newCall(req).execute().use { resp ->
                for (sc in resp.headers("Set-Cookie")) {
                    val pair = CookieHelper.extractSetCookiePair(sc)
                    if (pair != null && pair.first == "ttwid" && pair.second.isNotBlank()) {
                        return@use pair.second
                    }
                }
                val body = resp.body?.string().orEmpty()
                Regex(""""ttwid"\s*:\s*"([^"]+)"""").find(body)?.groupValues?.getOrNull(1)
            }
        }.onFailure {
            Log.w(TAG, "fetchTtwid failed: ${it.message}")
        }.getOrNull()
    }

    private fun fetchHomepageNonce(cookieBag: LinkedHashMap<String, String>) {
        runCatching {
            var req = Request.Builder()
                .url("https://www.douyin.com/?recommend=1")
                .header("User-Agent", ABogusSigner.DESKTOP_UA)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
                .header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
                .header("sec-ch-ua", SEC_CH_UA)
                .header("sec-ch-ua-mobile", "?0")
                .header("sec-ch-ua-platform", "\"Windows\"")
                .header("Cookie", CookieHelper.formatCookieMap(cookieBag))
                .get()
                .build()
            var hops = 0
            while (hops < 4) {
                noRedirectClient.newCall(req).execute().use { resp ->
                    for (sc in resp.headers("Set-Cookie")) {
                        val pair = CookieHelper.extractSetCookiePair(sc)
                        if (pair != null && pair.second.isNotBlank()) {
                            cookieBag[pair.first] = pair.second
                        }
                    }
                    if (resp.code in 300..399) {
                        val loc = resp.header("Location") ?: return
                        val nextUrl = if (loc.startsWith("http")) loc else "https://www.douyin.com$loc"
                        req = req.newBuilder()
                            .url(nextUrl)
                            .header("Cookie", CookieHelper.formatCookieMap(cookieBag))
                            .build()
                        hops++
                    } else {
                        return
                    }
                }
            }
        }.onFailure {
            Log.w(TAG, "fetchHomepageNonce warning: ${it.message}")
        }
    }

    private fun persistResponseCookies(resp: Response) {
        val updates = LinkedHashMap<String, String>()
        resp.header("x-ms-token")?.takeIf { it.isNotBlank() }?.let {
            updates["msToken"] = it
        }
        for (sc in resp.headers("Set-Cookie")) {
            val pair = CookieHelper.extractSetCookiePair(sc)
            if (pair != null && pair.second.isNotBlank()) {
                updates[pair.first] = pair.second
            }
        }
        if (updates.isNotEmpty()) {
            val safeUpdates = CookieHelper.filterSafeResponseCookies(
                existing = authRepository.getCookieMap(),
                incomingUpdates = updates,
            )
            if (safeUpdates.isNotEmpty()) {
                authRepository.mergeCookieMap(safeUpdates, overwrite = true)
            }
        }
    }

    private fun applyDesktopHeaders(builder: Request.Builder, referer: String, cookie: String) {
        builder.header("User-Agent", ABogusSigner.DESKTOP_UA)
        builder.header("Accept", "application/json, text/plain, */*")
        builder.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8")
        builder.header("Cache-Control", "no-cache")
        builder.header("Pragma", "no-cache")
        builder.header("Priority", "u=1, i")
        builder.header("sec-ch-ua", SEC_CH_UA)
        builder.header("sec-ch-ua-mobile", "?0")
        builder.header("sec-ch-ua-platform", "\"Windows\"")
        builder.header("sec-fetch-dest", "empty")
        builder.header("sec-fetch-mode", "cors")
        builder.header("sec-fetch-site", "same-origin")
        builder.header("Referer", referer)
        if (cookie.isNotBlank()) {
            builder.header("Cookie", cookie)
        }
    }

    private fun baseParams(): LinkedHashMap<String, String> = linkedMapOf(
        "device_platform" to "webapp",
        "aid" to "6383",
        "channel" to "channel_pc_web",
        "update_version_code" to "170400",
        "pc_client_type" to "1",
        "pc_libra_divert" to "Windows",
        "support_h265" to "1",
        "support_dash" to "1",
        "version_code" to "170400",
        "version_name" to "17.4.0",
        "cookie_enabled" to "true",
        "screen_width" to "2560",
        "screen_height" to "1440",
        "browser_language" to "zh-CN",
        "browser_platform" to "Win32",
        "browser_name" to "Chrome",
        "browser_version" to "155.0.0.0",
        "browser_online" to "true",
        "engine_name" to "Blink",
        "engine_version" to "155.0.0.0",
        "os_name" to "Windows",
        "os_version" to "10",
        "platform" to "PC",
        "downlink" to "10",
        "effective_type" to "4g",
        "round_trip_time" to "50",
    )

    private fun appendAuthParams(params: LinkedHashMap<String, String>, includeUifid: Boolean = false) {
        val cookies = authRepository.getCookieMap()
        // Always ensure desktop high-res dimensions (>= 1920x1080) so Douyin serves 1080P/2K/4K streams
        val cookieW = cookies["dy_swidth"]?.toIntOrNull() ?: 0
        val cookieH = cookies["dy_sheight"]?.toIntOrNull() ?: 0
        val cookieCpu = cookies["device_web_cpu_core"]?.toIntOrNull() ?: 0
        val cookieMem = cookies["device_web_memory_size"]?.toIntOrNull() ?: 0
        params["screen_width"] = if (cookieW >= 1920) cookieW.toString() else "2560"
        params["screen_height"] = if (cookieH >= 1080) cookieH.toString() else "1440"
        params["cpu_core_num"] = if (cookieCpu >= 8) cookieCpu.toString() else "24"
        params["device_memory"] = if (cookieMem >= 8) cookieMem.toString() else "8"
        val wid = authRepository.resolveWebId()
        if (wid.isNotBlank() && wid.all { it.isDigit() }) {
            params["webid"] = wid
        }
        if (includeUifid) {
            val uifid = cookies["UIFID"]?.takeIf { it.isNotBlank() }
                ?: cookies["UIFID_TEMP"]?.takeIf { it.isNotBlank() }
            if (!uifid.isNullOrBlank()) {
                params["uifid"] = uifid
            }
        }
        val svWebId = cookies["s_v_web_id"]
        if (!svWebId.isNullOrBlank()) {
            params["verifyFp"] = svWebId
            params["fp"] = svWebId
        }
        params["msToken"] = cookies["msToken"]?.takeIf { it.isNotBlank() } ?: randomMsToken()
    }

    private fun encodeQueryForSign(params: Map<String, String>): String {
        return params.entries.joinToString("&") { (k, v) ->
            "$k=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    private fun encodeQuery(params: Map<String, String>): String {
        return params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
    }

    private fun computeSecSdkSignature(params: Map<String, String>, uifid: String, timestamp: String): String {
        val merged = LinkedHashMap(params)
        merged["uifid"] = uifid
        merged["timestamp"] = timestamp
        val query = merged.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val raw = "${uifid}_${timestamp}_A96D855A08C0A9707F8BEF0D9A527E4E_$query"
        val digest = MessageDigest.getInstance("MD5").digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    private fun randomHex(len: Int): String {
        val chars = "0123456789abcdef"
        return buildString(len) { repeat(len) { append(chars[Random.nextInt(chars.length)]) } }
    }

    private fun randomMsToken(): String {
        val chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789"
        return buildString(128) {
            repeat(126) { append(chars[Random.nextInt(chars.length)]) }
            append("==")
        }
    }

    companion object {
        private const val TAG = "DouyinWebApi"
        private const val SEC_CH_UA = """"Not/A)Brand";v="8", "Chromium";v="155", "Google Chrome";v="155""""
    }
}
