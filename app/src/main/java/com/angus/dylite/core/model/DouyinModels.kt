package com.angus.dylite.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

@Serializable
data class FeedResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("status_msg") val statusMsg: String = "",
    @SerialName("aweme_list") val awemeList: List<Aweme>? = null,
    @SerialName("data") val data: List<FeedDataItem>? = null,
    @SerialName("has_more") val hasMoreRaw: JsonElement? = null,
    @SerialName("max_cursor") val maxCursor: Long = 0L,
    @SerialName("cursor") val cursor: Long = 0L,
) {
    val hasMore: Boolean
        get() {
            val p = hasMoreRaw as? JsonPrimitive ?: return false
            p.booleanOrNull?.let { return it }
            p.intOrNull?.let { return it != 0 }
            return p.content == "true" || p.content == "1"
        }

    fun resolvedAwemes(): List<Aweme> {
        val direct = awemeList.orEmpty()
        if (direct.isNotEmpty()) return direct
        return data.orEmpty().mapNotNull { it.aweme }
    }
}

@Serializable
data class FeedDataItem(
    @SerialName("aweme") val aweme: Aweme? = null,
    @SerialName("aweme_info") val awemeInfo: Aweme? = null,
) {
    fun resolve(): Aweme? = aweme ?: awemeInfo
}

@Serializable
data class SearchResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("status_msg") val statusMsg: String = "",
    @SerialName("data") val data: List<SearchItem>? = null,
    @SerialName("has_more") val hasMoreRaw: JsonElement? = null,
    @SerialName("cursor") val cursor: Int = 0,
    @SerialName("log_pb") val logPb: LogPb? = null,
) {
    val hasMore: Boolean
        get() {
            val p = hasMoreRaw as? JsonPrimitive ?: return false
            p.booleanOrNull?.let { return it }
            p.intOrNull?.let { return it != 0 }
            return false
        }

    fun resolvedAwemes(): List<Aweme> = data.orEmpty().mapNotNull { it.awemeInfo }
}

@Serializable
data class SearchItem(
    @SerialName("type") val type: Int = 0,
    @SerialName("aweme_info") val awemeInfo: Aweme? = null,
)

@Serializable
data class LogPb(
    @SerialName("impr_id") val imprId: String = "",
)

@Serializable
data class HotSearchResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("data") val data: HotSearchData? = null,
)

@Serializable
data class HotSearchData(
    @SerialName("word_list") val wordList: List<HotWord> = emptyList(),
)

@Serializable
data class HotWord(
    @SerialName("word") val word: String = "",
    @SerialName("hot_value") val hotValue: Long = 0L,
    @SerialName("position") val position: Int = 0,
    @SerialName("label") val label: Int = 0,
)

@Serializable
data class SuggestWordsContainer(
    @SerialName("suggest_words") val suggestWords: List<SuggestWordGroup>? = null,
)

@Serializable
data class SuggestWordGroup(
    @SerialName("scene") val scene: String = "",
    @SerialName("words") val words: List<SuggestWordItem>? = null,
)

@Serializable
data class SuggestWordItem(
    @SerialName("word") val word: String = "",
    @SerialName("word_id") val wordId: String = "",
)

@Serializable
data class SearchSuggestResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("sug_list") val sugList: List<SearchSuggestItem>? = null,
)

@Serializable
data class SearchSuggestItem(
    @SerialName("content") val content: String = "",
)

@Serializable
data class MixInfo(
    @SerialName("mix_id") val mixId: String = "",
    @SerialName("mix_name") val mixName: String = "",
    @SerialName("cover_url") val coverUrl: UrlContainer = UrlContainer(),
    @SerialName("statis") val statis: MixStatis? = null,
    @SerialName("is_collected") val isCollectedRaw: JsonElement? = null,
) {
    val isCollected: Boolean
        get() {
            val p = isCollectedRaw as? JsonPrimitive ?: return false
            p.booleanOrNull?.let { return it }
            p.intOrNull?.let { return it != 0 }
            return p.content == "true" || p.content == "1"
        }

    val totalEpisodes: Long
        get() = (statis?.updatedToEpisode ?: 0L).coerceAtLeast(statis?.currentEpisode ?: 0L)
}

@Serializable
data class MixStatis(
    @SerialName("current_episode") val currentEpisode: Long = 0L,
    @SerialName("updated_to_episode") val updatedToEpisode: Long = 0L,
    @SerialName("play_vv") val playVv: Long = 0L,
    @SerialName("collect_vv") val collectVv: Long = 0L,
)

@Serializable
data class MixAwemeListResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("status_msg") val statusMsg: String = "",
    @SerialName("aweme_list") val awemeList: List<Aweme>? = null,
    @SerialName("cursor") val cursor: Long = 0L,
    @SerialName("has_more") val hasMoreRaw: JsonElement? = null,
) {
    val hasMore: Boolean
        get() {
            val p = hasMoreRaw as? JsonPrimitive ?: return false
            p.booleanOrNull?.let { return it }
            p.intOrNull?.let { return it != 0 }
            return p.content == "true" || p.content == "1"
        }
}

@Serializable
data class Aweme(
    @SerialName("aweme_id") val awemeId: String = "",
    @SerialName("desc") val desc: String = "",
    @SerialName("video") val video: Video = Video(),
    @SerialName("images") val images: List<AwemeImage>? = null,
    @SerialName("music") val music: AwemeMusic? = null,
    @SerialName("author") val author: Author = Author(),
    @SerialName("statistics") val statistics: Statistics = Statistics(),
    @SerialName("create_time") val createTime: Long = 0L,
    @SerialName("ip_attribution") val ipAttribution: String = "",
    @SerialName("ip_label") val ipLabel: String = "",
    @SerialName("region") val region: String = "",
    @SerialName("city") val city: String = "",
    @SerialName("poi_info") val poiInfo: PoiInfo? = null,
    @SerialName("aweme_type") val awemeType: Int = 0,
    @SerialName("user_digged") val userDigged: Int = 0,
    @SerialName("collect_stat") val collectStat: Int = 0,
    @SerialName("mix_info") val mixInfo: MixInfo? = null,
    @SerialName("suggest_words") val suggestWords: SuggestWordsContainer? = null,
) {
    val isCollected: Boolean
        get() = collectStat == 1

    fun extractSuggestKeywords(limit: Int = 8): List<String> {
        val result = LinkedHashSet<String>()
        // 1) Official Douyin contextual search suggestions attached to the video
        suggestWords?.suggestWords.orEmpty().forEach { group ->
            group.words.orEmpty().forEach { item ->
                val w = item.word.trim()
                if (w.length in 2..28) result.add(w)
            }
        }
        // 2) Collection name if video belongs to a mix
        mixInfo?.mixName?.trim()?.takeIf { it.length in 2..24 }?.let { result.add(it) }
        // 3) Hashtags from caption (#topic)
        val hashtagRegex = Regex("#([^#\\s@]{2,20})")
        hashtagRegex.findAll(desc).forEach { m ->
            val tag = m.groupValues[1].trim()
            if (tag.isNotBlank() && tag !in setOf("抖音", "热门", "推荐", "上热门", "douyin")) {
                result.add(tag)
            }
        }
        // 4) Fallback: clean leading phrase from desc if still empty
        if (result.isEmpty() && desc.isNotBlank()) {
            val cleaned = desc
                .replace(Regex("#[^#\\s]+"), " ")
                .replace(Regex("@[^\\s]+"), " ")
                .replace(Regex("[\\p{P}\\p{S}]"), " ")
                .trim()
                .split(Regex("\\s+"))
                .firstOrNull { it.length >= 2 }
                ?.take(18)
            if (!cleaned.isNullOrBlank()) result.add(cleaned)
        }
        return result.take(limit)
    }
    val imageUrls: List<String>
        get() = images.orEmpty().mapNotNull { it.bestUrl }

    val isImagePost: Boolean
        get() = awemeType == 68 || imageUrls.isNotEmpty()

    val bgmAudioUrl: String
        get() = (music?.playUrl?.urlList?.firstOrNull { it.startsWith("http") }
            ?: video.playAddr.urlList.firstOrNull { it.startsWith("http") }
            ?: "")
            .replace("http://", "https://")

    val isPlayableVideo: Boolean
        get() = isImagePost ||
            video.bitRate.any { it.playAddr.urlList.isNotEmpty() } ||
            video.playAddr265.urlList.isNotEmpty() ||
            video.playAddr.urlList.isNotEmpty()

    val coverUrl: String
        get() = video.originCover.urlList.firstOrNull()
            ?: video.cover.urlList.firstOrNull()
            ?: video.dynamicCover.urlList.firstOrNull()
            ?: imageUrls.firstOrNull()
            ?: ""

    fun resolvedPublishLocation(): String = PublishLocationResolver.resolve(this)
}

@Serializable
data class AwemeImage(
    @SerialName("url_list") val urlList: List<String> = emptyList(),
    @SerialName("download_url_list") val downloadUrlList: List<String> = emptyList(),
    @SerialName("width") val width: Int = 0,
    @SerialName("height") val height: Int = 0,
) {
    val bestUrl: String?
        get() {
            val raw = urlList.firstOrNull { it.startsWith("http") }
                ?: downloadUrlList.firstOrNull { it.startsWith("http") }
                ?: return null
            return raw.replace("http://", "https://")
        }
}

@Serializable
data class AwemeMusic(
    @SerialName("title") val title: String = "",
    @SerialName("author") val author: String = "",
    @SerialName("play_url") val playUrl: UrlContainer = UrlContainer(),
)

@Serializable
data class AwemeDetailResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("aweme_detail") val awemeDetail: Aweme? = null,
)

@Serializable
data class PoiInfo(
    @SerialName("poi_name") val poiName: String = "",
    @SerialName("address_info") val addressInfo: PoiAddressInfo? = null,
) {
    /**
     * Returns (primary, secondary) for Douyin-style location pill, e.g. ("土耳其", "istanbul") or ("广州", "珠江新城").
     */
    fun displayParts(): Pair<String, String>? {
        val name = poiName.trim()
        val city = addressInfo?.city?.trim().orEmpty()
        val province = addressInfo?.province?.trim().orEmpty()
        val country = addressInfo?.country?.trim().orEmpty()
        val region = when {
            city.isNotBlank() && !city.equals(name, ignoreCase = true) -> city
            province.isNotBlank() && !province.equals(name, ignoreCase = true) -> province
            country.isNotBlank() && !country.equals(name, ignoreCase = true) -> country
            else -> ""
        }
        return when {
            region.isNotBlank() && name.isNotBlank() -> region to name
            name.isNotBlank() -> name to ""
            region.isNotBlank() -> region to ""
            else -> null
        }
    }
}

@Serializable
data class PoiAddressInfo(
    @SerialName("country") val country: String = "",
    @SerialName("province") val province: String = "",
    @SerialName("city") val city: String = "",
    @SerialName("district") val district: String = "",
)

@Serializable
data class Video(
    @SerialName("bit_rate") val bitRate: List<BitRate> = emptyList(),
    @SerialName("play_addr") val playAddr: PlayAddr = PlayAddr(),
    @SerialName("play_addr_265") val playAddr265: PlayAddr = PlayAddr(),
    @SerialName("cover") val cover: UrlContainer = UrlContainer(),
    @SerialName("dynamic_cover") val dynamicCover: UrlContainer = UrlContainer(),
    @SerialName("origin_cover") val originCover: UrlContainer = UrlContainer(),
    @SerialName("duration") val duration: Int = 0,
    @SerialName("width") val width: Int = 0,
    @SerialName("height") val height: Int = 0,
    @SerialName("ratio") val ratio: String = "",
)

@Serializable
data class BitRate(
    @SerialName("gear_name") val gearName: String = "",
    @SerialName("quality_type") val qualityType: Int = 0,
    @SerialName("bit_rate") val bitRate: Int = 0,
    @SerialName("is_h265") val isH265: Int = 0,
    @SerialName("play_addr") val playAddr: PlayAddr = PlayAddr(),
    @SerialName("FPS") val fps: Int = 0,
)

@Serializable
data class PlayAddr(
    @SerialName("url_list") val urlList: List<String> = emptyList(),
    @SerialName("uri") val uri: String = "",
    @SerialName("width") val width: Int = 0,
    @SerialName("height") val height: Int = 0,
    @SerialName("data_size") val dataSize: Long = 0L,
)

@Serializable
data class UrlContainer(
    @SerialName("url_list") val urlList: List<String> = emptyList(),
)

@Serializable
data class Author(
    @SerialName("uid") val uid: String = "",
    @SerialName("sec_uid") val secUid: String = "",
    @SerialName("nickname") val nickname: String = "",
    @SerialName("signature") val signature: String = "",
    @SerialName("unique_id") val uniqueId: String = "",
    @SerialName("short_id") val shortId: String = "",
    @SerialName("avatar_thumb") val avatarThumb: UrlContainer = UrlContainer(),
    @SerialName("avatar_medium") val avatarMedium: UrlContainer = UrlContainer(),
    @SerialName("avatar_larger") val avatarLarger: UrlContainer = UrlContainer(),
    @SerialName("follower_count") val followerCount: Long = 0L,
    @SerialName("following_count") val followingCount: Long = 0L,
    @SerialName("total_favorited") val totalFavoritedRaw: JsonElement? = null,
    @SerialName("aweme_count") val awemeCount: Long = 0L,
    @SerialName("ip_location") val ipLocation: String = "",
    @SerialName("province") val province: String = "",
    @SerialName("city") val city: String = "",
    @SerialName("country") val country: String = "",
    @SerialName("follow_status") val followStatus: Int = 0,
) {
    val isFollowed: Boolean
        get() = followStatus > 0
    val avatarUrl: String
        get() = avatarMedium.urlList.firstOrNull()
            ?: avatarThumb.urlList.firstOrNull()
            ?: avatarLarger.urlList.firstOrNull()
            ?: ""

    val avatarLargeUrl: String
        get() = avatarLarger.urlList.firstOrNull()
            ?: avatarMedium.urlList.firstOrNull()
            ?: avatarThumb.urlList.firstOrNull()
            ?: ""

    val displayId: String
        get() = uniqueId.ifBlank { shortId }

    val totalFavorited: Long
        get() = (totalFavoritedRaw as? JsonPrimitive)?.longOrNull ?: 0L
}

@Serializable
data class Statistics(
    @SerialName("digg_count") val diggCount: Long = 0L,
    @SerialName("comment_count") val commentCount: Long = 0L,
    @SerialName("collect_count") val collectCount: Long = 0L,
    @SerialName("share_count") val shareCount: Long = 0L,
    @SerialName("play_count") val playCount: Long = 0L,
)

@Serializable
data class DiggResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("status_msg") val statusMsg: String = "",
    @SerialName("is_digg") val isDigg: Int = 0,
)

@Serializable
data class CommentListResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("comments") val comments: List<Comment>? = null,
    @SerialName("cursor") val cursor: Int = 0,
    @SerialName("has_more") val hasMoreRaw: JsonElement? = null,
    @SerialName("total") val total: Int = 0,
) {
    val hasMore: Boolean
        get() {
            val p = hasMoreRaw as? JsonPrimitive ?: return false
            p.booleanOrNull?.let { return it }
            p.intOrNull?.let { return it != 0 }
            return false
        }
}

@Serializable
data class Comment(
    @SerialName("cid") val cid: String = "",
    @SerialName("text") val text: String = "",
    @SerialName("create_time") val createTime: Long = 0L,
    @SerialName("digg_count") val diggCount: Int = 0,
    @SerialName("reply_comment_total") val replyCount: Int = 0,
    @SerialName("ip_label") val ipLabel: String = "",
    @SerialName("user") val user: Author = Author(),
    @SerialName("reply_to_username") val replyToUsername: String = "",
    @SerialName("image_list") val imageList: List<CommentImage>? = null,
    @SerialName("sticker") val sticker: CommentSticker? = null,
)

@Serializable
data class CommentPublishResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("status_msg") val statusMsg: String = "",
    @SerialName("comment") val comment: Comment? = null,
)

@Serializable
data class CommentImage(
    @SerialName("origin_url") val originUrl: UrlContainer = UrlContainer(),
    @SerialName("medium_url") val mediumUrl: UrlContainer = UrlContainer(),
    @SerialName("thumb_url") val thumbUrl: UrlContainer = UrlContainer(),
) {
    private fun String.ensureHttps(): String =
        if (startsWith("http://")) "https://" + removePrefix("http://") else this

    val bestUrl: String
        get() = (mediumUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: thumbUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: originUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: "").ensureHttps()

    val fullUrl: String
        get() = (originUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: mediumUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: thumbUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: "").ensureHttps()
}

@Serializable
data class CommentSticker(
    @SerialName("static_url") val staticUrl: UrlContainer = UrlContainer(),
    @SerialName("animate_url") val animateUrl: UrlContainer = UrlContainer(),
) {
    private fun String.ensureHttps(): String =
        if (startsWith("http://")) "https://" + removePrefix("http://") else this

    val bestUrl: String
        get() = (staticUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: animateUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: "").ensureHttps()

    val fullUrl: String
        get() = (animateUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: staticUrl.urlList.firstOrNull { it.isNotBlank() }
            ?: "").ensureHttps()
}

@Serializable
data class DanmakuResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("danmaku_list") val danmakuList: List<DanmakuItem>? = null,
)

@Serializable
data class DanmakuItem(
    @SerialName("danmaku_id") val danmakuId: String = "",
    @SerialName("item_id") val itemId: String = "",
    @SerialName("offset_time") val offsetTime: Long = 0L,
    @SerialName("text") val text: String = "",
    @SerialName("digg_count") val diggCount: Int = 0,
    val isLocal: Boolean = false,
)

@Serializable
data class DanmakuSendResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("status_msg") val statusMsg: String = "",
    @SerialName("danmaku_id") val danmakuId: String = "",
)

@Serializable
data class UserProfileResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("user") val user: Author? = null,
)

@Serializable
data class UserWorksResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("aweme_list") val awemeList: List<Aweme>? = null,
    @SerialName("has_more") val hasMoreRaw: JsonElement? = null,
    @SerialName("max_cursor") val maxCursor: Long = 0L,
    @SerialName("cursor") val cursor: Long = 0L,
) {
    val hasMore: Boolean
        get() {
            val p = hasMoreRaw as? JsonPrimitive ?: return false
            p.booleanOrNull?.let { return it }
            p.intOrNull?.let { return it != 0 }
            return false
        }
}

@Serializable
data class UserListResponse(
    @SerialName("status_code") val statusCode: Int = 0,
    @SerialName("followings") val followings: List<Author>? = null,
    @SerialName("followers") val followers: List<Author>? = null,
    @SerialName("has_more") val hasMoreRaw: JsonElement? = null,
    @SerialName("total") val total: Long = 0L,
    @SerialName("min_time") val minTime: Long = 0L,
    @SerialName("max_time") val maxTime: Long = 0L,
    @SerialName("offset") val offset: Int = 0,
) {
    val hasMore: Boolean
        get() {
            val p = hasMoreRaw as? JsonPrimitive ?: return false
            p.booleanOrNull?.let { return it }
            p.intOrNull?.let { return it != 0 }
            return false
        }
}
