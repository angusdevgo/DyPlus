<div align="center">
  <br/>
  <img width="116" height="116" src="assets/branding/dyplus.png" alt="DyPlus Logo">
  <h1>DyPlus</h1>
  <p><strong>纯净、轻量的抖音第三方 Android 客户端</strong></p>
  <p>基于 Kotlin · Jetpack Compose · Material 3 · AndroidX Media3 原生构建</p>

  <p>
    <a href="https://github.com/angusdevgo/DyPlus/releases/latest">
      <img src="https://img.shields.io/github/v/release/angusdevgo/DyPlus?style=for-the-badge&color=1A4D38&labelColor=0F2B1F&label=Release" alt="Latest Release">
    </a>
    <a href="https://github.com/angusdevgo/DyPlus/releases">
      <img src="https://img.shields.io/github/downloads/angusdevgo/DyPlus/total?style=for-the-badge&color=2E6F56&labelColor=0F2B1F&label=Downloads" alt="Total Downloads">
    </a>
    <a href="LICENSE">
      <img src="https://img.shields.io/badge/License-AGPL--3.0--or--later-3B7A5E?style=for-the-badge&labelColor=0F2B1F" alt="License">
    </a>
  </p>

  <p>
    <img src="https://img.shields.io/badge/Android-8.0%2B-1A4D38?style=flat-square&logo=android&logoColor=white" alt="Android 8.0+">
    <img src="https://img.shields.io/badge/ABI-arm64--v8a-2E6F56?style=flat-square" alt="arm64-v8a">
    <img src="https://img.shields.io/badge/Kotlin-2.0.21-4B836B?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.0.21">
    <img src="https://img.shields.io/badge/Jetpack_Compose-Material_3-5D937B?style=flat-square&logo=jetpackcompose&logoColor=white" alt="Jetpack Compose">
  </p>

  <p>
    <a href="#核心特性">核心特性</a> &nbsp;·&nbsp;
    <a href="#下载与安装">下载与安装</a> &nbsp;·&nbsp;
    <a href="#本地构建">本地构建</a> &nbsp;·&nbsp;
    <a href="#许可与声明">许可与声明</a>
  </p>
  <br/>
</div>

---

## 核心特性

<table width="100%">
  <tr>
    <td width="50%" valign="top">
      <h3>🎬 桌面高清与流畅播放</h3>
      <ul>
        <li><b>桌面 Web 高清链路</b>：直连抖音桌面 Web API，支持 4K / 2K / 1080P 原画与 HEVC / H.264 编码切换</li>
        <li><b>丝滑预加载引擎</b>：共享单例 ExoPlayer 配合分段并发预加载与 CDN 健康调度，滑屏即播</li>
        <li><b>省电与低缓存占用</b>：退后台自动释放硬解与取消预加载，严控磁盘与图片缓存上限</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>🧭 发现与全局手势</h3>
      <ul>
        <li><b>三频段滑动切换</b>：首页「关注 · 同城 · 推荐」全局横滑切换，同城自动定位，推荐左滑直达作者主页</li>
        <li><b>精选卡片频道</b>：2 列高信息密度精选流，覆盖公开课、游戏、二次元、音乐、影视等分类</li>
        <li><b>搜索与热榜筛选</b>：支持全站视频搜索、热榜推荐词及排序/时长/发布时间筛选</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>💬 互动、弹幕与合集</h3>
      <ul>
        <li><b>完整互动闭环</b>：支持点赞、收藏、关注、嵌套评论展开收起以及评论表情包与图片查看</li>
        <li><b>轻量弹幕体验</b>：防重叠多轨道弹幕、点击弹幕点赞、随时发弹幕与自定义开关</li>
        <li><b>透明浮层合集</b>：自动定位正在播放剧集与动态音波动效，保留上方视频视野清晰</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>🎛️ 贴心播控细节</h3>
      <ul>
        <li><b>静音保护与音量联动</b>：冷启动默认静音，按手机音量键即刻自动解除静音</li>
        <li><b>快捷手势操控</b>：长按右屏清屏倍速快进，上下半屏双击分别控制自动连播与评论区</li>
        <li><b>长视频提醒</b>：超过 10 分钟的视频自动给出时长提示，进度条支持相对拖动</li>
      </ul>
    </td>
  </tr>
  <tr>
    <td width="50%" valign="top">
      <h3>👤 主页与无缝登录</h3>
      <ul>
        <li><b>统一主页视觉</b>：个人主页与作者主页均采用居中扇贝头像、折叠吸顶吸滑与 4 栏数据面板</li>
        <li><b>原生化登录流程</b>：支持后台手机号验证码登录与人脸验证，减少外跳与重复验证</li>
        <li><b>凭证备份恢复</b>：支持 Cookie 剪贴板导入导出，以及本地下载目录一键备份与恢复</li>
      </ul>
    </td>
    <td width="50%" valign="top">
      <h3>✨ 质感与应用内更新</h3>
      <ul>
        <li><b>Bloom Grass × Apple Glass</b>：草色低饱和护眼体系搭配磨砂玻璃胶囊与扇贝加载动效</li>
        <li><b>灵活外观定制</b>：支持深浅主题切换、右侧操作栏透明度调节与收藏按钮自定义显示</li>
        <li><b>多节点自动更新</b>：自动检查 GitHub Release，内置多条国内加速节点自动优选与一键安装</li>
      </ul>
    </td>
  </tr>
</table>

---

## 下载与安装

1. 前往 [**GitHub Releases**](https://github.com/angusdevgo/DyPlus/releases/latest) 下载最新版安装包：
   - `DyPlus-<版本>-android-arm64-v8a.apk`
2. 在 Android 设备上直接安装即可；后续版本可直接在应用内通过内置加速节点自动检查并一键更新。

> [!NOTE]
> - **设备要求**：Android 8.0（API 26）及以上，仅支持 `arm64-v8a` 架构。
> - **无损覆盖升级**：Release 包与本地构建使用一致的 `applicationId` 与签名策略，可直接覆盖升级并完整保留本地设置与登录态。

---

## 本地构建

<details>
<summary><strong>点击展开开发环境、构建命令与源码结构说明</strong></summary>

<br/>

### 构建环境

| 项目 | 要求 |
| :--- | :--- |
| **JDK** | JDK 17（需配置 `JAVA_HOME`） |
| **Android SDK** | `compileSdk 35` / Build-Tools 35 |
| **Gradle** | Gradle 8.9 / AGP 8.7.x |

### 常用命令

```sh
# 运行单元测试
./gradlew :app:testDebugUnitTest

# 构建 Debug / Release APK
./gradlew :app:assembleDebug
./gradlew :app:assembleRelease
```

产物输出路径：
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release.apk`

### 源码结构

```text
app/src/main/java/com/angus/dylite/
├── DyLiteApp.kt               # 应用入口、全局依赖容器与缓存管控
├── MainActivity.kt            # 根容器、底栏导航、手势与全局更新弹窗
├── core/
│   ├── auth/                  # 账号凭证持久化、设置偏好与本地备份恢复
│   ├── location/              # 同城定位与城市解析
│   ├── model/                 # 抖音接口数据模型与属地解析
│   ├── network/               # DouyinWebApi 桌面端接口封装
│   ├── player/                # 共享 ExoPlayer、并发预加载、CDN 调度与画质解析
│   ├── signer/                # 纯 Kotlin a_bogus 与同源 TicketGuard 签名桥接
│   └── updater/               # GitHub Release 检查、多加速节点下载与调起安装
└── ui/
    ├── comments/              # 评论区、嵌套回复与表情包图片查看
    ├── featured/              # 精选 2 列分类卡片频道
    ├── feed/                  # 首页视频流、播放器、弹幕层与合集选集面板
    ├── login/                 # 原生封装网页登录与局域网 Cookie 同步
    ├── onboarding/            # 首次启动用户协议引导页
    ├── profile/               # 个人主页与全屏作者主页
    ├── search/                # 视频搜索、热榜与多维筛选
    ├── settings/              # 分级设置中心、缓存清理与关于页面
    ├── theme/                 # Bloom Grass × Apple Glass 主题、动效与扇贝加载器
    └── updater/               # 应用内更新弹窗与加速节点选择器
```

</details>

---

## 许可与声明

本项目基于 [AGPL-3.0-or-later](LICENSE) 协议开源。

> [!IMPORTANT]
> **免责声明**：本项目与抖音官方无任何关联，所有内容均直接来源于抖音网页端接口，仅供个人学习与客户端体验研究使用。请使用自有账号并遵守相关平台服务条款。
