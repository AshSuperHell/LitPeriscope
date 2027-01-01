#!/usr/bin/env python3
"""优先使用手写更新日志，缺少时根据 git 历史生成 Release 说明。

用法：release_notes.py <tag> [previous_tag]
- 不传 previous_tag 时，用 git describe 找当前 tag 之前最近的 tag。
- 输出到 stdout，由 GitHub Actions 重定向到 release-notes.md。
"""

from __future__ import annotations

import os
import re
import subprocess
import sys
from pathlib import Path

SECTION_BY_TYPE = {
    "feat": "新功能",
    "fix": "修复",
    "perf": "性能优化",
    "refactor": "重构整理",
    "docs": "文档",
    "test": "测试",
    "build": "构建",
    "style": "样式",
    "revert": "回滚",
    "chore": "其他",
}

SECTION_ORDER = ["新功能", "修复", "性能优化", "重构整理", "文档", "测试", "构建", "样式", "回滚", "其他"]

SUBJECT_RE = re.compile(r"^(?P<type>[A-Za-z]+)(?:\((?P<scope>[^)]*)\))?\s*[:：]\s*(?P<desc>.+)$")


def run(*args: str) -> str:
    return subprocess.check_output(args, text=True, encoding="utf-8", stderr=subprocess.DEVNULL).strip()


def previous_tag(tag: str) -> str | None:
    try:
        return run("git", "describe", "--tags", "--abbrev=0", f"{tag}^")
    except subprocess.CalledProcessError:
        return None


def commits(prev: str | None, tag: str) -> list[tuple[str, str]]:
    rev = f"{prev}..{tag}" if prev else tag
    output = run("git", "log", "--no-merges", "--pretty=format:%h%x09%s", rev)
    if not output:
        return []
    result = []
    for line in output.splitlines():
        if "\t" not in line:
            continue
        short, subject = line.split("\t", 1)
        result.append((short.strip(), subject.strip()))
    return result


def main() -> int:
    if len(sys.argv) < 2:
        print("usage: release_notes.py <tag> [previous_tag]", file=sys.stderr)
        return 2

    tag = sys.argv[1]
    prev = sys.argv[2] if len(sys.argv) > 2 else previous_tag(tag)
    repo = os.environ.get("GITHUB_REPOSITORY", "open-lit/lit-koi")
    if re.fullmatch(r"v[0-9]+\.[0-9]+\.[0-9]+(?:-(?:beta|rc)\.[0-9]+)?", tag):
        notes = Path(__file__).resolve().parents[1] / "release-notes" / f"{tag}.md"
        if notes.is_file():
            print(notes.read_text(encoding="utf-8").rstrip())
            if prev:
                print(f"\n[完整提交对比](https://github.com/{repo}/compare/{prev}...{tag})")
            return 0

    sections: dict[str, list[str]] = {name: [] for name in SECTION_ORDER}
    for short, subject in commits(prev, tag):
        match = SUBJECT_RE.match(subject)
        if not match:
            sections["其他"].append(f"- {subject}（`{short}`）")
            continue

        kind = match.group("type").lower()
        scope = (match.group("scope") or "").strip()
        desc = match.group("desc").strip()
        section = SECTION_BY_TYPE.get(kind, "其他")

        # 版本号提交本身不是给用户看的功能说明
        if kind == "chore" and scope.lower() == "release":
            continue

        prefix = f"**[{scope}]** " if scope else ""
        sections[section].append(f"- {prefix}{desc}（`{short}`）")

    lines = ["## 更新内容", ""]
    wrote = False
    for name in SECTION_ORDER:
        items = sections[name]
        if not items:
            continue
        wrote = True
        lines.append(f"### {name}")
        lines.extend(items)
        lines.append("")

    if not wrote:
        lines.append("本次发版没有新的提交。")
        lines.append("")

    if prev:
        lines.append(f"**完整对比**：https://github.com/{repo}/compare/{prev}...{tag}")
    else:
        lines.append(f"**发布页**：https://github.com/{repo}/releases/tag/{tag}")

    print("\n".join(lines))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
