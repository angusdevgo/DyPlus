package com.angus.dylite.core.model

import java.util.concurrent.ConcurrentHashMap

/**
 * Resolves a video's publish location (IP attribution / region / GB-T 2260 6-digit city code)
 * into a human-readable Chinese location string (e.g. "陕西 西安市", "广东", "美国").
 */
object PublishLocationResolver {

    private const val MAX_AWEME_CACHE = 150
    private const val MAX_AUTHOR_CACHE = 100
    private val awemeLocationCache = ConcurrentHashMap<String, String>()
    private val authorLocationCache = ConcurrentHashMap<String, String>()

    fun getCached(awemeId: String, secUid: String): String? {
        if (awemeId.isNotBlank()) {
            awemeLocationCache[awemeId]?.let { return it }
        }
        if (secUid.isNotBlank()) {
            authorLocationCache[secUid]?.let { if (it.isNotBlank()) return it }
        }
        return null
    }

    fun cacheLocation(awemeId: String, secUid: String, location: String) {
        if (awemeLocationCache.size >= MAX_AWEME_CACHE) awemeLocationCache.clear()
        if (authorLocationCache.size >= MAX_AUTHOR_CACHE) authorLocationCache.clear()
        if (awemeId.isNotBlank()) {
            awemeLocationCache[awemeId] = location
        }
        if (secUid.isNotBlank() && location.isNotBlank()) {
            authorLocationCache[secUid] = location
        }
    }

    fun cacheAuthorIp(secUid: String, rawIp: String) {
        val cleaned = cleanIpText(rawIp)
        if (secUid.isBlank() || cleaned.isBlank()) return
        if (authorLocationCache.size >= MAX_AUTHOR_CACHE) authorLocationCache.clear()
        authorLocationCache[secUid] = cleaned
    }

    fun cleanIpText(raw: String): String {
        return raw.trim()
            .removePrefix("IP属地：")
            .removePrefix("IP属地:")
            .removePrefix("发布地：")
            .removePrefix("发布地:")
            .trim()
    }

    fun resolve(aweme: Aweme): String {
        // 1. Non-CN ISO country/region code (matches Dyyds priority)
        val regionCode = aweme.region.trim().uppercase()
        if (regionCode.isNotBlank() && regionCode != "CN") {
            REGION_MAP[regionCode]?.let { return it }
        }

        // 2. POI address info (province + city)
        val addr = aweme.poiInfo?.addressInfo
        val poiProv = normalizeProvinceName(addr?.province.orEmpty().trim())
        val poiCity = addr?.city.orEmpty().trim()
        if (poiProv.isNotBlank() || poiCity.isNotBlank()) {
            return joinProvinceCity(poiProv, poiCity)
        }

        // 3. Explicit IP attribution / label on Aweme
        val ipAttr = cleanIpText(aweme.ipAttribution.ifBlank { aweme.ipLabel })

        // 4. Aweme.city (6-digit GB/T 2260 adcode or plain city name)
        val rawCity = aweme.city.trim()
        val resolvedCity = if (rawCity.isNotBlank() && rawCity != "0") {
            resolveCityCodeOrText(rawCity)
        } else {
            ""
        }

        if (resolvedCity.isNotBlank()) {
            if (ipAttr.isNotBlank() && !resolvedCity.contains(ipAttr) && !ipAttr.contains(resolvedCity)) {
                return joinProvinceCity(ipAttr, resolvedCity)
            }
            return resolvedCity
        }
        if (ipAttr.isNotBlank()) return ipAttr

        // 5. Fallback to author's IP location / province / city if present
        val authorLoc = resolveAuthor(aweme.author)
        if (authorLoc.isNotBlank()) return authorLoc

        return ""
    }

    fun resolveAuthor(author: Author): String {
        val authorIp = cleanIpText(author.ipLocation)
        if (authorIp.isNotBlank()) return authorIp

        val prov = normalizeProvinceName(resolveCityCodeOrText(author.province))
        val city = resolveCityCodeOrText(author.city)
        if (prov.isNotBlank() || city.isNotBlank()) {
            return joinProvinceCity(prov, city)
        }
        val country = author.country.trim()
        if (country.isNotBlank() && !country.equals("CN", ignoreCase = true) && country != "中国") {
            REGION_MAP[country.uppercase()]?.let { return it }
            return cleanIpText(country)
        }
        return ""
    }

    fun resolveCityCodeOrText(raw: String): String {
        val code = raw.trim()
        if (code.isBlank() || code == "0") return ""

        // Non-numeric text: return directly (already Chinese or readable name)
        if (!code.all { it.isDigit() }) {
            return cleanIpText(code)
        }

        // Exact match in HK / MO / TW table
        HMT_CODE_MAP[code]?.let { return it }

        if (code.length >= 6) {
            val code6 = code.substring(0, 6)
            HMT_CODE_MAP[code6]?.let { return it }

            val provCode = code6.substring(0, 2)
            val provName = PROVINCE_MAP[provCode].orEmpty()

            // Direct municipalities (北京/天津/上海/重庆): show municipality name directly
            if (provCode == "11" || provCode == "12" || provCode == "31" || provCode == "50") {
                return provName
            }

            // Try exact 6-digit city code first, then collapse district code (XXYYZZ -> XXYY00)
            val cityCode = code6.substring(0, 4) + "00"
            val cityName = CITY_MAP[code6] ?: CITY_MAP[cityCode].orEmpty()
            return when {
                provName.isNotBlank() && cityName.isNotBlank() -> joinProvinceCity(provName, cityName)
                cityName.isNotBlank() -> cityName
                provName.isNotBlank() -> provName
                else -> ""
            }
        }

        if (code.length >= 2) {
            PROVINCE_MAP[code.substring(0, 2)]?.let { return it }
        }
        return ""
    }

    private fun normalizeProvinceName(name: String): String {
        if (name.isBlank()) return ""
        return name
            .removeSuffix("省")
            .removeSuffix("市")
            .removeSuffix("壮族自治区")
            .removeSuffix("回族自治区")
            .removeSuffix("维吾尔自治区")
            .removeSuffix("自治区")
            .removeSuffix("特别行政区")
            .trim()
    }

    private fun joinProvinceCity(prov: String, city: String): String {
        val p = prov.trim()
        val c = city.trim()
        return when {
            p.isNotBlank() && c.isNotBlank() && !p.contains(c) && !c.contains(p) -> "$p $c"
            p.isNotBlank() -> p
            c.isNotBlank() -> c
            else -> ""
        }
    }

    private val REGION_MAP by lazy(LazyThreadSafetyMode.PUBLICATION) { mapOf(
        "HK" to "中国香港",
        "MO" to "中国澳门",
        "TW" to "中国台湾",
        "US" to "美国",
        "JP" to "日本",
        "KR" to "韩国",
        "GB" to "英国",
        "UK" to "英国",
        "DE" to "德国",
        "FR" to "法国",
        "IT" to "意大利",
        "ES" to "西班牙",
        "PT" to "葡萄牙",
        "NL" to "荷兰",
        "BE" to "比利时",
        "CH" to "瑞士",
        "AT" to "奥地利",
        "SE" to "瑞典",
        "NO" to "挪威",
        "DK" to "丹麦",
        "FI" to "芬兰",
        "IE" to "爱尔兰",
        "PL" to "波兰",
        "CZ" to "捷克",
        "GR" to "希腊",
        "RU" to "俄罗斯",
        "UA" to "乌克兰",
        "CA" to "加拿大",
        "AU" to "澳大利亚",
        "NZ" to "新西兰",
        "SG" to "新加坡",
        "MY" to "马来西亚",
        "TH" to "泰国",
        "VN" to "越南",
        "ID" to "印度尼西亚",
        "PH" to "菲律宾",
        "MM" to "缅甸",
        "KH" to "柬埔寨",
        "LA" to "老挝",
        "IN" to "印度",
        "PK" to "巴基斯坦",
        "BD" to "孟加拉国",
        "LK" to "斯里兰卡",
        "NP" to "尼泊尔",
        "AE" to "阿联酋",
        "SA" to "沙特阿拉伯",
        "QA" to "卡塔尔",
        "TR" to "土耳其",
        "IL" to "以色列",
        "EG" to "埃及",
        "ZA" to "南非",
        "NG" to "尼日利亚",
        "KE" to "肯尼亚",
        "BR" to "巴西",
        "MX" to "墨西哥",
        "AR" to "阿根廷",
        "CL" to "智利",
        "CO" to "哥伦比亚",
        "PE" to "秘鲁",
        "KZ" to "哈萨克斯坦",
        "UZ" to "乌兹别克斯坦",
        "MN" to "蒙古",
        "VU" to "瓦努阿图",
        "FJ" to "斐济",
    ) }

    private val HMT_CODE_MAP by lazy(LazyThreadSafetyMode.PUBLICATION) { mapOf(
        "710000" to "台湾省",
        "710100" to "台湾省-台北市",
        "710200" to "台湾省-高雄市",
        "710300" to "台湾省-台南市",
        "710400" to "台湾省-台中市",
        "710500" to "台湾省-金门县",
        "710600" to "台湾省-南投县",
        "710700" to "台湾省-基隆市",
        "710800" to "台湾省-新竹市",
        "710900" to "台湾省-嘉义市",
        "711100" to "台湾省-新北市",
        "711200" to "台湾省-宜兰县",
        "711300" to "台湾省-新竹县",
        "711400" to "台湾省-桃园县",
        "711500" to "台湾省-苗栗县",
        "711700" to "台湾省-彰化县",
        "711900" to "台湾省-嘉义县",
        "712100" to "台湾省-云林县",
        "712400" to "台湾省-屏东县",
        "712500" to "台湾省-台东县",
        "712600" to "台湾省-花莲县",
        "712700" to "台湾省-澎湖县",
        "810000" to "香港特别行政区",
        "810100" to "香港岛",
        "810200" to "香港九龙",
        "810300" to "香港新界",
        "820000" to "澳门特别行政区",
        "820100" to "澳门半岛",
        "820200" to "澳门离岛",
    ) }

    private val PROVINCE_MAP by lazy(LazyThreadSafetyMode.PUBLICATION) { mapOf(
        "11" to "北京",
        "12" to "天津",
        "13" to "河北",
        "14" to "山西",
        "15" to "内蒙古",
        "21" to "辽宁",
        "22" to "吉林",
        "23" to "黑龙江",
        "31" to "上海",
        "32" to "江苏",
        "33" to "浙江",
        "34" to "安徽",
        "35" to "福建",
        "36" to "江西",
        "37" to "山东",
        "41" to "河南",
        "42" to "湖北",
        "43" to "湖南",
        "44" to "广东",
        "45" to "广西",
        "46" to "海南",
        "50" to "重庆",
        "51" to "四川",
        "52" to "贵州",
        "53" to "云南",
        "54" to "西藏",
        "61" to "陕西",
        "62" to "甘肃",
        "63" to "青海",
        "64" to "宁夏",
        "65" to "新疆",
        "71" to "台湾",
        "81" to "香港",
        "82" to "澳门",
    ) }

    // Standard GB/T 2260 prefecture-level cities across China
    private val CITY_MAP by lazy(LazyThreadSafetyMode.PUBLICATION) { mapOf(
        // 河北
        "130100" to "石家庄市", "130200" to "唐山市", "130300" to "秦皇岛市", "130400" to "邯郸市",
        "130500" to "邢台市", "130600" to "保定市", "130700" to "张家口市", "130800" to "承德市",
        "130900" to "沧州市", "131000" to "廊坊市", "131100" to "衡水市",
        // 山西
        "140100" to "太原市", "140200" to "大同市", "140300" to "阳泉市", "140400" to "长治市",
        "140500" to "晋城市", "140600" to "朔州市", "140700" to "晋中市", "140800" to "运城市",
        "140900" to "忻州市", "141000" to "临汾市", "141100" to "吕梁市",
        // 内蒙古
        "150100" to "呼和浩特市", "150200" to "包头市", "150300" to "乌海市", "150400" to "赤峰市",
        "150500" to "通辽市", "150600" to "鄂尔多斯市", "150700" to "呼伦贝尔市", "150800" to "巴彦淖尔市",
        "150900" to "乌兰察布市", "152200" to "兴安盟", "152500" to "锡林郭勒盟", "152900" to "阿拉善盟",
        // 辽宁
        "210100" to "沈阳市", "210200" to "大连市", "210300" to "鞍山市", "210400" to "抚顺市",
        "210500" to "本溪市", "210600" to "丹东市", "210700" to "锦州市", "210800" to "营口市",
        "210900" to "阜新市", "211000" to "辽阳市", "211100" to "盘锦市", "211200" to "铁岭市",
        "211300" to "朝阳市", "211400" to "葫芦岛市",
        // 吉林
        "220100" to "长春市", "220200" to "吉林市", "220300" to "四平市", "220400" to "辽源市",
        "220500" to "通化市", "220600" to "白山市", "220700" to "松原市", "220800" to "白城市",
        "222400" to "延边州",
        // 黑龙江
        "230100" to "哈尔滨市", "230200" to "齐齐哈尔市", "230300" to "鸡西市", "230400" to "鹤岗市",
        "230500" to "双鸭山市", "230600" to "大庆市", "230700" to "伊春市", "230800" to "佳木斯市",
        "230900" to "七台河市", "231000" to "牡丹江市", "231100" to "黑河市", "231200" to "绥化市",
        "232700" to "大兴安岭地区",
        // 江苏
        "320100" to "南京市", "320200" to "无锡市", "320300" to "徐州市", "320400" to "常州市",
        "320500" to "苏州市", "320600" to "南通市", "320700" to "连云港市", "320800" to "淮安市",
        "320900" to "盐城市", "321000" to "扬州市", "321100" to "镇江市", "321200" to "泰州市",
        "321300" to "宿迁市",
        // 浙江
        "330100" to "杭州市", "330200" to "宁波市", "330300" to "温州市", "330400" to "嘉兴市",
        "330500" to "湖州市", "330600" to "绍兴市", "330700" to "金华市", "330800" to "衢州市",
        "330900" to "舟山市", "331000" to "台州市", "331100" to "丽水市",
        // 安徽
        "340100" to "合肥市", "340200" to "芜湖市", "340300" to "蚌埠市", "340400" to "淮南市",
        "340500" to "马鞍山市", "340600" to "淮北市", "340700" to "铜陵市", "340800" to "安庆市",
        "341000" to "黄山市", "341100" to "滁州市", "341200" to "阜阳市", "341300" to "宿州市",
        "341500" to "六安市", "341600" to "亳州市", "341700" to "池州市", "341800" to "宣城市",
        // 福建
        "350100" to "福州市", "350200" to "厦门市", "350300" to "莆田市", "350400" to "三明市",
        "350500" to "泉州市", "350600" to "漳州市", "350700" to "南平市", "350800" to "龙岩市",
        "350900" to "宁德市",
        // 江西
        "360100" to "南昌市", "360200" to "景德镇市", "360300" to "萍乡市", "360400" to "九江市",
        "360500" to "新余市", "360600" to "鹰潭市", "360700" to "赣州市", "360800" to "吉安市",
        "360900" to "宜春市", "361000" to "抚州市", "361100" to "上饶市",
        // 山东
        "370100" to "济南市", "370200" to "青岛市", "370300" to "淄博市", "370400" to "枣庄市",
        "370500" to "东营市", "370600" to "烟台市", "370700" to "潍坊市", "370800" to "济宁市",
        "370900" to "泰安市", "371000" to "威海市", "371100" to "日照市", "371300" to "临沂市",
        "371400" to "德州市", "371500" to "聊城市", "371600" to "滨州市", "371700" to "菏泽市",
        // 河南
        "410100" to "郑州市", "410200" to "开封市", "410300" to "洛阳市", "410400" to "平顶山市",
        "410500" to "安阳市", "410600" to "鹤壁市", "410700" to "新乡市", "410800" to "焦作市",
        "410900" to "濮阳市", "411000" to "许昌市", "411100" to "漯河市", "411200" to "三门峡市",
        "411300" to "南阳市", "411400" to "商丘市", "411500" to "信阳市", "411600" to "周口市",
        "411700" to "驻马店市", "419001" to "济源市",
        // 湖北
        "420100" to "武汉市", "420200" to "黄石市", "420300" to "十堰市", "420500" to "宜昌市",
        "420600" to "襄阳市", "420700" to "鄂州市", "420800" to "荆门市", "420900" to "孝感市",
        "421000" to "荆州市", "421100" to "黄冈市", "421200" to "咸宁市", "421300" to "随州市",
        "422800" to "恩施州", "429004" to "仙桃市", "429005" to "潜江市", "429006" to "天门市",
        // 湖南
        "430100" to "长沙市", "430200" to "株洲市", "430300" to "湘潭市", "430400" to "衡阳市",
        "430500" to "邵阳市", "430600" to "岳阳市", "430700" to "常德市", "430800" to "张家界市",
        "430900" to "益阳市", "431000" to "郴州市", "431100" to "永州市", "431200" to "怀化市",
        "431300" to "娄底市", "433100" to "湘西州",
        // 广东
        "440100" to "广州市", "440200" to "韶关市", "440300" to "深圳市", "440400" to "珠海市",
        "440500" to "汕头市", "440600" to "佛山市", "440700" to "江门市", "440800" to "湛江市",
        "440900" to "茂名市", "441200" to "肇庆市", "441300" to "惠州市", "441400" to "梅州市",
        "441500" to "汕尾市", "441600" to "河源市", "441700" to "阳江市", "441800" to "清远市",
        "441900" to "东莞市", "442000" to "中山市", "445100" to "潮州市", "445200" to "揭阳市",
        "445300" to "云浮市",
        // 广西
        "450100" to "南宁市", "450200" to "柳州市", "450300" to "桂林市", "450400" to "梧州市",
        "450500" to "北海市", "450600" to "防城港市", "450700" to "钦州市", "450800" to "贵港市",
        "450900" to "玉林市", "451000" to "百色市", "451100" to "贺州市", "451200" to "河池市",
        "451300" to "来宾市", "451400" to "崇左市",
        // 海南
        "460100" to "海口市", "460200" to "三亚市", "460300" to "三沙市", "460400" to "儋州市",
        // 四川
        "510100" to "成都市", "510300" to "自贡市", "510400" to "攀枝花市", "510500" to "泸州市",
        "510600" to "德阳市", "510700" to "绵阳市", "510800" to "广元市", "510900" to "遂宁市",
        "511000" to "内江市", "511100" to "乐山市", "511300" to "南充市", "511400" to "眉山市",
        "511500" to "宜宾市", "511600" to "广安市", "511700" to "达州市", "511800" to "雅安市",
        "511900" to "巴中市", "512000" to "资阳市", "513200" to "阿坝州", "513300" to "甘孜州",
        "513400" to "凉山州",
        // 贵州
        "520100" to "贵阳市", "520200" to "六盘水市", "520300" to "遵义市", "520400" to "安顺市",
        "520500" to "毕节市", "520600" to "铜仁市", "522300" to "黔西南州", "522600" to "黔东南州",
        "522700" to "黔南州",
        // 云南
        "530100" to "昆明市", "530300" to "曲靖市", "530400" to "玉溪市", "530500" to "保山市",
        "530600" to "昭通市", "530700" to "丽江市", "530800" to "普洱市", "530900" to "临沧市",
        "532300" to "楚雄州", "532500" to "红河州", "532600" to "文山州", "532800" to "西双版纳州",
        "532900" to "大理州", "533100" to "德宏州", "533300" to "怒江州", "533400" to "迪庆州",
        // 西藏
        "540100" to "拉萨市", "540200" to "日喀则市", "540300" to "昌都市", "540400" to "林芝市",
        "540500" to "山南市", "540600" to "那曲市", "542500" to "阿里地区",
        // 陕西
        "610100" to "西安市", "610200" to "铜川市", "610300" to "宝鸡市", "610400" to "咸阳市",
        "610500" to "渭南市", "610600" to "延安市", "610700" to "汉中市", "610800" to "榆林市",
        "610900" to "安康市", "611000" to "商洛市",
        // 甘肃
        "620100" to "兰州市", "620200" to "嘉峪关市", "620300" to "金昌市", "620400" to "白银市",
        "620500" to "天水市", "620600" to "武威市", "620700" to "张掖市", "620800" to "平凉市",
        "620900" to "酒泉市", "621000" to "庆阳市", "621100" to "定西市", "621200" to "陇南市",
        "622900" to "临夏州", "623000" to "甘南州",
        // 青海
        "630100" to "西宁市", "630200" to "海东市", "632200" to "海北州", "632300" to "黄南州",
        "632500" to "海南州", "632600" to "果洛州", "632700" to "玉树州", "632800" to "海西州",
        // 宁夏
        "640100" to "银川市", "640200" to "石嘴山市", "640300" to "吴忠市", "640400" to "固原市",
        "640500" to "中卫市",
        // 新疆
        "650100" to "乌鲁木齐市", "650200" to "克拉玛依市", "650400" to "吐鲁番市", "650500" to "哈密市",
        "652300" to "昌吉州", "652700" to "博尔塔拉州", "652800" to "巴音郭楞州", "652900" to "阿克苏地区",
        "653000" to "克孜勒苏州", "653100" to "喀什地区", "653200" to "和田地区", "654000" to "伊犁州",
        "654200" to "塔城地区", "654300" to "阿勒泰地区", "659001" to "石河子市",
    ) }
}
