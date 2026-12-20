#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""提交前隐私扫描（辅助工具，不能替代人工审查）。

用法:
    python tools/privacy_scan.py            # 扫描仓库根目录
    python tools/privacy_scan.py <path>     # 扫描指定目录

退出码:
    0 = 未发现高风险命中（可能仍有 WARN 提示，请人工复查）
    1 = 发现高风险命中，请处理后再提交/发布

检查范围:
    - GitHub / AWS 令牌、私钥
    - 内网地址、Tailscale 地址、上游作者的第三方后端域名与联系方式
    - 真实 VIN 形态字符串（合成测试 VIN 在允许列表中）
    - 中国大陆手机号形态数字
    - 钥匙材料字段（vckKey/df/eDF/sk/vck 等）后面紧跟的长十六进制字面量
    - 不应进入仓库的文件：local.properties、签名文件、vck_vectors.json、APK 等
    - WARN：孤立的 48 位以上十六进制串（可能是误报，也可能是密钥/哈希）
"""
from __future__ import annotations

import os
import re
import subprocess
import sys

ROOT = os.path.abspath(sys.argv[1] if len(sys.argv) > 1 else os.path.join(os.path.dirname(__file__), ".."))

SKIP_DIRS = {".git", "build", ".gradle", ".kotlin", ".idea", "node_modules", ".cxx", "captures", "out"}
BINARY_EXT = {
    ".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp", ".ico", ".jar", ".apk", ".aab", ".zip", ".gz",
    ".so", ".dex", ".class", ".ttf", ".otf", ".woff", ".woff2", ".pdf", ".exe", ".dll", ".a", ".ar",
    ".mp3", ".mp4", ".wav", ".bin",
}

# 合成测试数据白名单（单元测试用，非真实车辆）
ALLOWED_VIN = {
    "LTESTV0N000000001", "LAAAAAAAAAAAAAAAA",
    "LVTDEMA1234567890", "LVTDEMA1234567891",
    "LVVTEST0000000000", "LVVTEST0000000001", "LVVTEST0000000002", "LVVTEST0000000009",
    "LBBBBBBBBBBBBBBBB", "LZZZZZZZZZZZZZZZZ",
}

# 测试中使用的合成手机号（如 13800000000），非真实号码
ALLOWED_PHONE = {"13800000000"}

SENSITIVE_FILES = [
    ("local.properties", "本机 SDK 路径配置不应提交"),
    ("signing.properties", "签名配置不应提交"),
    ("vck_vectors.json", "真实协议向量/抓包不应提交"),
]
SENSITIVE_SUFFIX = [".jks", ".keystore", ".p12", ".apk", ".aab", ".deploy"]

FAIL_RULES = [
    ("github-token", re.compile(r"\b(?:gh[pousr]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{20,})\b"), "疑似 GitHub 令牌"),
    ("aws-key", re.compile(r"\bAKIA[0-9A-Z]{16}\b"), "疑似 AWS Access Key"),
    ("private-key", re.compile(r"-----BEGIN (?:RSA |EC |OPENSSH |DSA |PGP )?PRIVATE KEY-----"), "私钥内容"),
    ("lan-ip", re.compile(r"(?<![\d.])(?:192\.168\.\d{1,3}\.\d{1,3}|10\.\d{1,3}\.\d{1,3}\.\d{1,3}|172\.(?:1[6-9]|2\d|3[01])\.\d{1,3}\.\d{1,3})(?![\d.])"), "内网 IP 地址"),
    ("tailscale", re.compile(r"\b100\.(?:6[4-9]|[7-9]\d|1[01]\d|12[0-7])\.\d{1,3}\.\d{1,3}\b|\.ts\.net\b"), "Tailscale 地址"),
    ("upstream-service", re.compile("wf" "sever|jaecoo-apps|drive-smart\\.app", re.I), "上游作者的第三方后端域名"),
    ("upstream-personal", re.compile(r"v\.douyin\.com|douyin\.com|\b1083468881\b|晚风"), "上游作者个人信息/联系方式"),
    ("real-vin", re.compile(r"(?<![A-Za-z0-9])[A-HJ-NPR-Z0-9]{17}(?![A-Za-z0-9])"), "疑似 17 位 VIN（如为合成数据请加入 ALLOWED_VIN）"),
    ("cn-mobile", re.compile(r"(?<![0-9])1[3-9]\d{9}(?![0-9])"), "疑似中国大陆手机号"),
    ("material-literal", re.compile(r'"(?:vckKey|df|eDF|sk|vck)"\s*:\s*"[0-9a-fA-F]{48,}"'), "钥匙材料字段后紧跟长十六进制字面量"),
]
WARN_RULES = [
    ("long-hex", re.compile(r"(?<![0-9a-fA-F])[0-9a-fA-F]{48,}(?![0-9a-fA-F])"), "可疑长十六进制串（可能是密钥/哈希/测试数据）"),
]

# 规则例外：文档/脚本中可能出现用于说明的示例
EXEMPT_LINES = {
    # 隐私扫描脚本自身包含规则文本
    "tools/privacy_scan.py",
}


def rel(path: str) -> str:
    return os.path.relpath(path, ROOT).replace(os.sep, "/")


def ignored(rel_path: str) -> bool:
    """仓库已初始化 git 且该文件被 .gitignore 忽略时视为本地文件，不计入命中。"""
    if not os.path.isdir(os.path.join(ROOT, ".git")):
        return False
    try:
        return subprocess.run(
            ["git", "-C", ROOT, "check-ignore", "-q", rel_path],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        ).returncode == 0
    except OSError:
        return False


def should_skip(path: str) -> bool:
    ext = os.path.splitext(path)[1].lower()
    if ext in BINARY_EXT:
        return True
    parts = rel(path).split("/")
    return any(p in SKIP_DIRS for p in parts)


def main() -> int:
    fails, warns = [], []
    for base, dirs, files in os.walk(ROOT):
        dirs[:] = [d for d in dirs if d not in SKIP_DIRS]
        for name in files:
            full = os.path.join(base, name)
            r = rel(full)
            low = name.lower()
            for sensitive, reason in SENSITIVE_FILES:
                if low == sensitive and not ignored(r):
                    fails.append((r, 1, sensitive, reason))
            if any(low.endswith(suf) for suf in SENSITIVE_SUFFIX) and not ignored(r):
                fails.append((r, 1, low, "构建产物/签名材料不应提交"))
            if should_skip(full) or r in EXEMPT_LINES:
                continue
            try:
                if os.path.getsize(full) > 2 * 1024 * 1024:
                    warns.append((r, 1, "(file > 2MB)", "文件过大，跳过内容扫描，请人工确认"))
                    continue
                text = open(full, "r", encoding="utf-8", errors="ignore").read()
            except OSError:
                continue
            for no, line in enumerate(text.splitlines(), 1):
                for rule_id, rx, msg in FAIL_RULES:
                    for m in rx.finditer(line):
                        if rule_id == "real-vin" and m.group(0) in ALLOWED_VIN:
                            continue
                        if rule_id == "cn-mobile" and m.group(0) in ALLOWED_PHONE:
                            continue
                        fails.append((r, no, m.group(0)[:80], f"{msg} [{rule_id}]"))
                for rule_id, rx, msg in WARN_RULES:
                    for m in rx.finditer(line):
                        warns.append((r, no, m.group(0)[:24] + "…", f"{msg} [{rule_id}]"))

    print(f"扫描目录: {ROOT}")
    print(f"高风险命中: {len(fails)}  提示: {len(warns)}")
    if fails:
        print("\n=== FAIL（必须处理，或确认后加入白名单）===")
        for r, no, token, msg in fails[:200]:
            print(f"  {r}:{no}: {msg} -> {token}")
        if len(fails) > 200:
            print(f"  ... 其余 {len(fails) - 200} 条省略")
    if warns:
        print("\n=== WARN（请人工复查）===")
        for r, no, token, msg in warns[:60]:
            print(f"  {r}:{no}: {msg} -> {token}")
        if len(warns) > 60:
            print(f"  ... 其余 {len(warns) - 60} 条省略")
    if not fails and not warns:
        print("干净：未发现可疑模式。")
    return 1 if fails else 0


if __name__ == "__main__":
    sys.exit(main())
