# deNCM

> **NCM 容器解析与音频格式转码学习项目（Android）**
>
> [English](README.md) | [许可证](LICENSE) | [第三方声明](THIRD_PARTY_NOTICES.md)

一个用于学习音频容器格式（NCM / FLAC / WAV / MP3）、元数据标准
（ID3v2 · VorbisComment · RIFF INFO）以及 Android 媒体管线
（MediaCodec · MediaExtractor · SAF · MediaStore）的 Android 应用。作为实践
演示，它可以解析 NCM 容器格式、还原内嵌音频流，并转码为 FLAC / WAV / MP3，
完整保留元数据与封面。

---

## ⚠️ 法律声明 —— 使用前请阅读

**本项目仅用于教育与研究目的**：学习音频容器、编解码器与元数据格式的工作
原理，以及练习 Android 媒体 API。不得用于协助侵犯版权。

- 您只能处理**合法拥有或获得授权**的文件（例如已购买/已获授权的音乐，以及
  对这些文件的个人备份）。用户须自行确保在转换任何文件前拥有相应权利，
  并对此承担全部责任。
- 本仓库**不托管、不分发任何音乐、歌曲资源、解密密钥或受版权保护的内容**，
  仅包含源代码与研究笔记。
- 本项目**与网易、网易云音乐及其任何关联公司无任何关联、背书或隶属关系**。
  所有商标归其各自权利人所有。
- 部分司法辖区可能限制规避技术保护措施的行为（如美国 DMCA §1201）。
  **遵守您所在国家/地区的法律是您自己的责任。**
- 本软件按"现状"提供，不附带任何形式的担保（见 [LICENSE](LICENSE)）。
  作者对软件的任何使用或滥用**不承担任何责任**。
- 若您是权利人并认为本仓库需要调整，请提交 issue 或联系仓库所有者，
  相关内容将及时删除。

---

## 功能

| 能力 | 说明 |
|---|---|
| 容器解析 | 递归扫描文件夹树中的 `.ncm` 文件，读取其头部、密钥块、JSON 元数据与内嵌封面（只读——绝不修改源文件） |
| 转码 | FLAC（默认）/ WAV / MP3，另有"原格式"直通（仅解密 + 注入标签，不重编码——无损且快） |
| 元数据 | 曲名 / 作者 / 专辑 / 封面写入产物：MP3 → ID3v2.3，FLAC → VorbisComment + PICTURE，WAV → RIFF INFO（WAV 不支持封面，属格式局限） |
| 输出 | 三选一：`下载/Music`（默认，零权限）· 源文件夹 · 自定义目录；重名直接覆盖；文件名保持原名 |
| 直接转移 | 独立页签列出非 NCM 音频文件，直拷输出，同样去重 |
| 并发 | 一首歌一个线程，上限为设备物理核心数；单文件与总进度展示 |
| 权限 | 零运行时权限——SAF 读取、MediaStore/SAF 写入（minSdk 36） |

## 环境要求

- Android 16+ 设备（minSdk 36）
- 构建：新版 **Android Studio**（JDK 25，AGP 9.3 要求）+ 首次 Gradle 同步
  需要正常网络

## 构建与运行

原生库（`libdencm.so`、`libmp3lame.so`，arm64-v8a + x86_64）已**预编译并
随仓库提交**在 `app/src/main/jniLibs/`，因此无需 NDK/CMake 工具链：

```bash
# Android Studio：File → Open → 选择本文件夹 → Run ▶
# 或命令行：
./gradlew assembleDebug          # macOS / Linux
gradlew.bat assembleDebug        # Windows
```

如需从源码重新编译原生库（可选，需要带 clang 的 Android NDK）：
`scripts/build-native.ps1`。

## 使用方法

1. 点击 **选择歌曲文件夹** → 授权一个文件夹（系统文档选择器，授权会被记住）。
2. 应用递归列出全部 `.ncm` 文件，显示曲名/作者/专辑/原格式/码率/时长/封面。
3. 选择输出格式（默认 FLAC）与输出位置（下载/Music · 源文件夹 · 自定义目录）。
4. 勾选歌曲 → **开始转换**。目标位置已生成的文件会标红 ✗ 并禁止再次勾选。
5. 非 NCM 音频文件在 **直接转移** 页签中显示。

## 工作原理（学习笔记）

```
SAF 目录树扫描（DocumentsContract）
   → 拷贝 .ncm 到每任务独立缓存（源文件不动）
   → JNI readMeta()：解析 NCM 头部 → 曲名/作者/专辑/封面/原格式
   → JNI decrypt()：还原原始音频流（ncmdump 核心）
   → JNI convert()：格式相同则直通，否则
       FLAC：libFLAC 软件解码 → MediaCodec "audio/flac" 编码器
             + 自拼元数据块（保留 STREAMINFO MD5）
       MP3 ：MediaCodec "audio/mpeg" 直喂解码 → LAME 320kbps + ID3v2.3
       WAV ：解码 → 原始 PCM + RIFF INFO
   → 写入 MediaStore（下载/Music）或 SAF 目录树（覆盖语义）
   → 清理任务缓存目录
```

全部性能相关代码（解密/元数据/解码/编码/标签）均为 C++；Kotlin 只负责 UI 与
平台胶水（SAF / MediaStore / 线程池 / Compose）。

## 工程结构

```
app/src/main/cpp/          C++ 引擎：转码管线、FLAC/ID3/WAV 写入器、
                           LAME 封装、JNI 桥
app/src/main/java/.../     Kotlin：ViewModel、SAF 扫描、输出写入、
                           Compose UI（Material 3、动态取色）
app/src/main/jniLibs/      预编译原生库（arm64-v8a、x86_64）
vendor/ncmdump/            NCM 解析核心（MIT，最小补丁）
vendor/flac-1.5.0/         libFLAC（BSD，静态链接）
vendor/lame-3.100/         LAME（LGPL-2.0+，独立动态 .so）
scripts/build-native.ps1   用 NDK clang 重新编译原生库
```

## 许可证

- 项目代码：**MIT** —— 见 [LICENSE](LICENSE)。
- 第三方组件及其合规说明：见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。
- 应用图标为项目所有者提供的原创素材，不在 MIT 许可范围内。

---

*本 README 另提供 [English](README.md) 版本。*
