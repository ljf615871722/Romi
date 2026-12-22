<div align="center">

<a href="https://github.com/ljf615871722/Romi/releases">
    <img src="./.github/assets/logo.png" alt="岚漫 Romi logo" title="岚漫 Romi logo" width="80"/>
</a>

# 岚漫 Romi

### 雾里有玫瑰，漫里有心动。

雾玫瑰色的日漫小屋：基于 Mihon v0.21.3 的个人漫画阅读器 fork，界面与功能按自己的使用习惯持续改。

[![License: GPL-3.0](https://img.shields.io/badge/License-GPL--3.0-0877d2)](./LICENSE)
[![Release](https://img.shields.io/github/v/release/ljf615871722/romi?label=Release)](https://github.com/ljf615871722/Romi/releases)

</div>

> **版权与修改声明**：Copyright © 2026 岚漫 Romi fork contributors。本项目是修改自 [Mihon v0.21.3](https://github.com/mihonapp/mihon/tree/v0.21.3) 的衍生作品（modified from Mihon v0.21.3），按 GPL-3.0-or-later 分发；上游版权与 Apache-2.0 署名见 [NOTICE](./NOTICE) 与 [LICENSES/Apache-2.0.txt](./LICENSES/Apache-2.0.txt)。

## 品牌语言

岚漫 / Romi 的整套品牌语言（名称释义、品牌主张、语气语调、文案示例、视觉语言、模块命名、应用商店文案）见 [docs/brand/index.html](./docs/brand/index.html)，最终版 LOGO 见 [docs/brand/assets/anime-app-logo-final.jpg](./docs/brand/assets/anime-app-logo-final.jpg)。

- **名称**：岚漫 / Romi（Rose + Manga）。岚是山岚雾气，漫是漫画，Romi 像一个可以悄悄分享秘密的朋友。
- **主张**：雾里有玫瑰，漫里有心动。
- **定位**：雾玫瑰色的日漫小屋；温柔 · 微醺 · 私语 · 不打扰。
- **主色**：雾玫瑰 `#EFA9AB`、奶白 `#FDF0DD`、深梅紫 `#884862`、墨梅紫 `#4A2538`、雾面浅粉 `#F7DEDC`。
- **模块语言**：书架 → 花房、追更 → 等花开、阅读历史 → 走过的雾、分类发现 → 漫游。

## 这是什么

岚漫 Romi 是 Mihon 的个人 fork。Mihon 原有的本地阅读、条漫、多种阅读模式与方向、分类书架、定时更新、亮色 / 暗色主题、本地备份、追踪器（MangaBaka、MyAnimeList、AniList、Kitsu、MangaUpdates、Shikimori、Bangumi、Hikka）等功能都保留，在此之上针对两件事做了大量改动：**管好一个 2000+ 本的书库**，和**把日漫直接翻译在图上看**。

## 特点

### 花房：按作者找书，不用打字

- 书架按作者分组：分组可设**中文备注名**、罗马音副标题，封面认人、从书跳作者、置顶 / 最近。
- 作者页、全局搜索、组内筛选、A–Z 索引；中文别名查库、标题本地翻译（ML Kit 离线）。
- 书架显示模式：紧凑网格 / 舒适网格 / 仅封面 / 列表。
- 全局搜索跨源合并去重，带搜索历史、源状态角标，筛选即时生效。
- 详情页相关推荐、封面取色主题、订阅 Feed、更新列表按来源分组。
- 界面标签全部使用中文；追更列表叫「等花开」，历史叫「走过的雾」，逛分类叫「漫游」。

### 日漫翻译：译文直接嵌进图里

- 阅读时点「译」，整页识别气泡、翻译、排版回图上，翻页自动续翻；长按画面可预览原图，松手恢复；点「！」查看本次翻译详情（引擎、耗时、失败原因）。
- **默认本地翻译**：Sakura 模型在设置里下载（约 1.26GB，不打包进 APK），整页翻译，失败自动退 ML Kit 兜底。
- **可选联网翻译**：内置 B 站 Index-Translate（免 Key），也可填自己的 OpenAI 兼容接口（如智谱 GLM）。联网只发送识别出的文字，不发送图片；失败自动回退本地。
- 两种气泡样式可选：**白框盖字**（默认）/ **去字修复**（擦掉原文再排译文）。
- 译图按本缓存，下次打开直接是译好的；设置里可看缓存占用、按本或全部清除。自己汉化过的书带「译」角标，一眼认出。
- 翻译进度与操作日志可查，出问题能定位到具体环节。

### 阅读体验

- **智能背景**：背景色跟着当前页走，白页白底、黑页黑底，上下空档与页面同色，不再是刺眼的大黑边；也可手动选黑 / 灰 / 白 / 自动。
- 高清阅读器（可开关）、章节缓存 TTL、WebView 修复。
- 液态玻璃顶栏真模糊，卡片、弹窗、底栏磨砂；雾玫瑰主色，奶油实色内容层。
- 「我的二维码」：更多页可查看作者的收款二维码，喜欢的话请杯咖啡。

## 下载安装

- 去 [Releases](https://github.com/ljf615871722/Romi/releases) 下载最新版 APK（arm64-v8a），需要 Android 13 或更高。
- App 内可检查更新。
- **4.6.36 起换了签名证书**：从 4.6.35 或更早版本升级，须先在 App 里备份，再卸载重装；4.6.36 及之后版本之间可直接覆盖安装。

## 扩展源

岚漫 Romi 没有内置扩展商店，扩展仓库地址需手动添加一次：

```
https://github.com/keiyoushi/extensions/raw/repo/index.pb
```

添加方法：漫游 → 插件 → 添加仓库，粘贴上面的地址，然后搜索安装需要的扩展。扩展由用户自行选择安装。

## 说明

- 本应用不托管任何内容，与内容提供方无任何关联。
- 翻译为机器翻译，效果因页面而异；本地模型与联网接口均由用户自行下载 / 配置，联网翻译的可用性取决于对应服务。

## 致谢

感谢 Mihon 开源项目及所有贡献者，本 fork 基于 Mihon v0.21.3 开发。日漫翻译用到了 PP-OCRv6_manga、Sakura、ML Kit 等开源 / 免费组件，感谢其作者。

## License

This fork (the "Romi" fork, branded 岚漫 Romi) is distributed under the **GNU General Public License v3.0**.
See [LICENSE](./LICENSE) and [NOTICE](./NOTICE) for the full terms and attribution.

<pre>
Copyright © 2015 Javier Tomás
Copyright © 2024 Mihon Open Source Project
Copyright © 2026 Romi fork contributors

This program is free software: you can redistribute it and/or modify
it under the terms of the GNU General Public License as published by
the Free Software Foundation, either version 3 of the License, or
(at your option) any later version.

This program is distributed in the hope that it will be useful,
but WITHOUT ANY WARRANTY; without even the implied warranty of
MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
GNU General Public License for more details.

You should have received a copy of the GNU General Public License
along with this program.  If not, see &lt;https://www.gnu.org/licenses/&gt;.
</pre>

Portions of this project are derived from Mihon, which is licensed under the
Apache License, Version 2.0. Those portions remain under their original
Apache-2.0 terms; see [NOTICE](./NOTICE) and [LICENSES/Apache-2.0.txt](./LICENSES/Apache-2.0.txt)
for the full terms and attribution.
