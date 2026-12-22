#!/usr/bin/env python3
"""岚漫 Romi 设计系统 v2 守门脚本（零外部依赖，CI 与本地通用）。

规则：
1. 禁止在 theme 包外硬编码 Color(0x...)，颜色必须来自 MaterialTheme.colorScheme 或 RomiTokens。
2. 全 App 只允许 RomiChip.kt 直接调用 Material FilterChip / FilterChipDefaults。
3. 禁止使用 Material ElevatedCard（用 RomiCard）。
4. 禁止在代码里用 FontFamily.Serif（统一 Romi Rounded 品牌圆体）。
5. 禁止 literal tonalElevation/shadowElevation > 0（拖动/阅读器两处存量白名单除外）。
6. 主题对比度：检查默认雾玫瑰亮/暗色板关键前景-背景对 WCAG 对比度 >= 4.5:1。
7. 禁止静态仿玻璃 roseLiquidGlass / RoseGlass* 令牌（Boss 2026-12-15 21:09 否决）：
   玻璃只认真采样（记录层外 Kyant backdrop），内容层内按钮一律实色。
8. 禁止 Modifier.shadow(...) 投影（4.7.71 起：实色表面 + 细描边，不用灰影）。
9. 禁止业务组件直接写 Color.White / Color.Black（玻璃高光/阅读器/主题底层白名单除外），改用主题色或 RomiTokens。
10. 禁止业务组件硬编码 RoundedCornerShape(N.dp)（N>=4），统一走 RomiTokens.Radius.* 形状令牌。
11. 禁止直接使用 M3 圆环/线性进度条、OutlinedTextField、AssistChip、默认下拉指示器：
   统一改用 RomiLoadingIndicator / RomiLinearProgressIndicator / RomiTextField / RomiChip / 花信下拉指示器。
    规则同时扫描 app 与 presentation-core 两个模块。
12. 禁止直接使用 M3 Switch / Checkbox / RadioButton：
    统一改用 RomiSwitch / RomiCheckbox / RomiRadioButton（RomiSelectionControls.kt）。
13. 颜色规则：跟主题变化的状态色走 MaterialTheme.colorScheme；只有品牌标识、
    玻璃高光与物理棱镜允许保留固定的雾玫瑰。业务组件禁止直接写 RomiTokens.Rose* /
    GlassTokens.Rose*（仅 theme 包与 GlassBlur.kt 玻璃层白名单除外）。

用法：python3 scripts/romi_design_check.py
"""
from __future__ import annotations

import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
APP_KT = ROOT / "app" / "src" / "main" / "java"
CORE_KT = ROOT / "presentation-core" / "src" / "main" / "java"
THEME_DIR = APP_KT / "eu" / "kanade" / "presentation" / "theme"
CORE_THEME_DIR = CORE_KT / "tachiyomi" / "presentation" / "core" / "theme"

# 1.2.2：统一控件出口文件，只有这些文件允许直接调用裸 M3 加载/输入/芯片。
RAW_PROGRESS_ALLOWLIST = {"CircularProgressIndicator.kt", "RomiLinearProgressIndicator.kt", "RomiLoadingIndicator.kt"}
RAW_INPUT_ALLOWLIST = {"RomiTextField.kt"}
RAW_SHEET_ALLOWLIST = {"PullRefresh.kt"}
RAW_SELECTION_ALLOWLIST = {"RomiSelectionControls.kt"}
# core 通用 Surface 承载 shadowElevation 形参（默认 0，非零由规则 5 拦截）。
SHADOW_ALLOWLIST = {"Surface.kt"}
# 固定雾玫瑰只允许 theme 层、品牌面与玻璃高光/物理棱镜（GlassBlur）保留。
ROSE_TOKEN_ALLOWLIST = {"GlassBlur.kt"}

# 允许保留非零 tonal/shadow elevation 的存量文件（按文件名匹配）：
# - CategoryHopper：分组跳转条拖拽浮起
# - ReaderActivity：阅读器既有面板层级
ELEVATION_ALLOWLIST = {"CategoryHopper.kt", "ReaderActivity.kt"}

# 允许写 Color.White / Color.Black 的底层白名单：
# - 玻璃高光/边缘光/菜单气泡物理效果（GlassBlur / LiquidBottomTabs / AppBar / InteractiveHighlight）
# - 雾面弹窗玻璃 rim 与封面角标压暗（RomiDialog / AdaptiveSheet / CommonMangaItem / TranslatedPageOverlay）
COLOR_LITERAL_ALLOWLIST = {
    "GlassBlur.kt",
    "LiquidBottomTabs.kt",
    "AppBar.kt",
    "InteractiveHighlight.kt",
    "RomiDialog.kt",
    "AdaptiveSheet.kt",
    "CommonMangaItem.kt",
    "TranslatedPageOverlay.kt",
}

violations: list[str] = []


def iter_kt():
    return sorted(APP_KT.rglob("*.kt")) + sorted(CORE_KT.rglob("*.kt"))


def in_theme_dir(path: pathlib.Path) -> bool:
    return THEME_DIR in path.parents or CORE_THEME_DIR in path.parents


def strip_line_comments(text: str) -> list[str]:
    """返回去掉整行注释与块注释行后的代码行。"""
    out = []
    in_block = False
    for raw in text.splitlines():
        line = raw.strip()
        if in_block:
            if "*/" in line:
                in_block = False
            continue
        if line.startswith("/*"):
            if "*/" not in line:
                in_block = True
            continue
        if line.startswith("//") or line.startswith("*"):
            continue
        out.append(re.sub(r"//.*$", "", raw))
    return out


def check_rules() -> None:
    for path in iter_kt():
        rel = path.relative_to(ROOT)
        text = path.read_text(encoding="utf-8")
        code_lines = strip_line_comments(text)

        # 1. hardcoded colors outside theme package
        if not in_theme_dir(path):
            for lineno, line in enumerate(text.splitlines(), 1):
                if re.search(r"Color\(0x[0-9A-Fa-f]+\)", line):
                    if line.strip().startswith("//") or line.strip().startswith("*"):
                        continue
                    violations.append(f"{rel}:{lineno}: 禁止硬编码颜色，改用 MaterialTheme.colorScheme / RomiTokens")

        # 2. FilterChip only inside RomiChip.kt
        if path.name != "RomiChip.kt":
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\bFilterChip\(", line) or "FilterChipDefaults" in line:
                    violations.append(f"{rel}:{lineno}: 禁止直接使用 Material FilterChip，改用 RomiChip")

        # 3. ElevatedCard banned
        for lineno, line in enumerate(code_lines, 1):
            if re.search(r"\bElevatedCard\s*\(", line) or "import androidx.compose.material3.ElevatedCard" in line:
                violations.append(f"{rel}:{lineno}: 禁止使用 ElevatedCard，改用 RomiCard")

        # 4. Serif banned
        for lineno, line in enumerate(code_lines, 1):
            if "FontFamily.Serif" in line:
                violations.append(f"{rel}:{lineno}: 禁止使用 FontFamily.Serif，统一系统无衬线")

        # 5. nonzero literal elevation outside allowlist
        if path.name not in ELEVATION_ALLOWLIST:
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\b(?:tonalElevation|shadowElevation)\s*=\s*[1-9]", line):
                    violations.append(f"{rel}:{lineno}: 禁止非零 tonal/shadow elevation，改用实色表面与细描边")

        # 7. static fake glass banned
        for lineno, line in enumerate(code_lines, 1):
            if "roseLiquidGlass" in line or "RoseGlass" in line:
                violations.append(f"{rel}:{lineno}: 禁止静态仿玻璃 roseLiquidGlass/RoseGlass，玻璃只认真采样")

        # 8. drop shadows banned（4.7.71）
        for lineno, line in enumerate(code_lines, 1):
            if path.name not in SHADOW_ALLOWLIST and re.search(r"\.shadow\s*\(", line):
                violations.append(f"{rel}:{lineno}: 禁止 Modifier.shadow 投影，改用实色表面 + 细描边")

        # 9. Color.White / Color.Black 白名单（4.7.72）
        if (
            not in_theme_dir(path)
            and "reader" not in path.parts
            and path.name not in COLOR_LITERAL_ALLOWLIST
        ):
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\bColor\.(?:White|Black)\b", line):
                    violations.append(
                        f"{rel}:{lineno}: 禁止直接写 Color.White/Black，改用 MaterialTheme.colorScheme 或 RomiTokens"
                    )

        # 10. RoundedCornerShape literal 圆角 >=4dp（4.7.72）
        for lineno, line in enumerate(code_lines, 1):
            if re.search(r"RoundedCornerShape\(\s*(?:[4-9]|[1-9]\d+)(?:\.\d+)?\.dp\s*\)", line):
                violations.append(
                    f"{rel}:{lineno}: 禁止硬编码 RoundedCornerShape(N.dp)，改用 RomiTokens.Radius.* 形状令牌"
                )

        # 11. 裸 M3 加载 / 进度 / 输入 / 芯片控件统一收口（1.2.2）
        if path.name not in RAW_PROGRESS_ALLOWLIST:
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\b(?:CircularProgressIndicator|LinearProgressIndicator)\s*\(", line) or re.search(
                    r"import\s+androidx\.compose\.material3\.(?:CircularProgressIndicator|LinearProgressIndicator)\b",
                    line,
                ):
                    violations.append(
                        f"{rel}:{lineno}: 禁止直接使用 M3 圆环/线性进度条，改用 RomiLoadingIndicator / RomiLinearProgressIndicator"
                    )
        if path.name not in RAW_INPUT_ALLOWLIST:
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\bOutlinedTextField\s*\(", line) or re.search(
                    r"import\s+androidx\.compose\.material3\.OutlinedTextField\b",
                    line,
                ):
                    violations.append(f"{rel}:{lineno}: 禁止直接使用 M3 OutlinedTextField，改用 RomiTextField")
        if path.name not in RAW_PROGRESS_ALLOWLIST:
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\bAssistChip\s*\(", line) or "import androidx.compose.material3.AssistChip" in line:
                    violations.append(f"{rel}:{lineno}: 禁止使用 AssistChip，改用 RomiChip")
        if path.name not in RAW_SHEET_ALLOWLIST:
            for lineno, line in enumerate(code_lines, 1):
                if "PullToRefreshDefaults.Indicator" in line:
                    violations.append(f"{rel}:{lineno}: 禁止使用 M3 默认下拉指示器，改用花信 RomiLoadingIndicator")
        # 12. 裸 M3 选择控件统一收口
        if path.name not in RAW_SELECTION_ALLOWLIST:
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\b(?:Switch|Checkbox|RadioButton)\s*\(", line) or re.search(
                    r"import\s+androidx\.compose\.material3\.(?:Switch|Checkbox|RadioButton)\b",
                    line,
                ):
                    violations.append(
                        f"{rel}:{lineno}: 禁止直接使用 M3 Switch / Checkbox / RadioButton，"
                        f"改用 RomiSwitch / RomiCheckbox / RomiRadioButton"
                    )
        # 13. 状态色走 MaterialTheme.colorScheme，固定雾玫瑰只留品牌/玻璃/棱镜
        if not in_theme_dir(path) and path.name not in ROSE_TOKEN_ALLOWLIST:
            for lineno, line in enumerate(code_lines, 1):
                if re.search(r"\b(?:RomiTokens|GlassTokens)\.Rose[A-Za-z0-9_]*", line):
                    violations.append(
                        f"{rel}:{lineno}: 禁止业务组件直接使用固定雾玫瑰 token，"
                        f"状态色改用 MaterialTheme.colorScheme"
                    )


def rel_luminance(hex6: str) -> float:
    r, g, b = (int(hex6[i:i + 2], 16) / 255.0 for i in (0, 2, 4))

    def ch(c: float) -> float:
        return c / 12.92 if c <= 0.03928 else ((c + 0.055) / 1.055) ** 2.4

    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)


def contrast(a: str, b: str) -> float:
    la, lb = rel_luminance(a), rel_luminance(b)
    hi, lo = max(la, lb), min(la, lb)
    return (hi + 0.05) / (lo + 0.05)


def parse_scheme(path: pathlib.Path, scheme_name: str) -> dict[str, str]:
    text = path.read_text(encoding="utf-8")
    m = re.search(
        rf"override val {scheme_name} = (?:light|dark)ColorScheme\((.*?)\n    \)",
        text,
        re.S,
    )
    if not m:
        return {}
    body = re.sub(r"//.*", "", m.group(1))
    colors = {}
    for name, hex6 in re.findall(r"(\w+)\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)", body):
        colors[name] = hex6.upper()
    return colors


def parse_tokens(path: pathlib.Path) -> dict[str, str]:
    text = path.read_text(encoding="utf-8")
    return {
        name: hex6.upper()
        for name, hex6 in re.findall(r"val (\w+)\s*=\s*Color\(0xFF([0-9A-Fa-f]{6})\)", text)
    }


def check_contrast() -> None:
    pairs = [
        ("primary", "onPrimary"),
        ("primaryContainer", "onPrimaryContainer"),
        ("secondary", "onSecondary"),
        ("secondaryContainer", "onSecondaryContainer"),
        ("tertiary", "onTertiary"),
        ("tertiaryContainer", "onTertiaryContainer"),
        ("background", "onBackground"),
        ("surface", "onSurface"),
        ("surfaceContainerLow", "onSurface"),
        ("surfaceVariant", "onSurfaceVariant"),
        ("error", "onError"),
        ("errorContainer", "onErrorContainer"),
        ("surface", "primary"),
    ]
    scheme_file = THEME_DIR / "colorscheme" / "TachiyomiColorScheme.kt"
    for scheme_name in ("lightScheme", "darkScheme"):
        colors = parse_scheme(scheme_file, scheme_name)
        if not colors:
            violations.append(f"{scheme_file}: 无法解析 {scheme_name} 以检查对比度")
            continue
        for fg_key, bg_key in pairs:
            if fg_key not in colors or bg_key not in colors:
                continue
            ratio = contrast(colors[fg_key], colors[bg_key])
            if ratio < 4.5:
                violations.append(
                    f"主题 {scheme_name}: {fg_key}({colors[fg_key]}) / {bg_key}({colors[bg_key]}) "
                    f"对比度 {ratio:.2f} < 4.5"
                )

    token_file = THEME_DIR / "RomiTokens.kt"
    tokens = parse_tokens(token_file)
    rose_pairs = [
        ("RosePrimary", "RoseOnPrimary"),
        ("RosePrimaryDark", "RoseOnPrimaryDark"),
        ("RoseContainer", "RoseOnContainer"),
        ("RoseContainerDark", "RoseOnContainerDark"),
    ]
    for fg_key, bg_key in rose_pairs:
        if fg_key not in tokens or bg_key not in tokens:
            violations.append(f"{token_file}: 缺少雾玫瑰 token {fg_key}/{bg_key}")
            continue
        ratio = contrast(tokens[fg_key], tokens[bg_key])
        if ratio < 4.5:
            violations.append(
                f"雾玫瑰 token {fg_key}({tokens[fg_key]}) / {bg_key}({tokens[bg_key]}) "
                f"对比度 {ratio:.2f} < 4.5"
            )


def main() -> int:
    check_rules()
    check_contrast()
    if violations:
        print(f"✗ 岚漫 Romi 设计守门失败：{len(violations)} 处")
        for v in violations:
            print("  - " + v)
        return 1
    print(
        "岚漫 Romi 设计守门通过：13 条规则全部达标"
        "（颜色语义 / 卡片 / 字体 / 层级 / 对比度 / 玻璃 / 圆角 / 进度条 / 输入框 / 芯片 / 下拉刷新 / 选择控件 / 固定玫瑰约束）"
    )
    return 0


if __name__ == "__main__":
    sys.exit(main())
