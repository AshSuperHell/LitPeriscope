#!/usr/bin/env python3
"""将已构建并校验签名的 Release 同步到 CNB Releases（仅依赖 Python 标准库）。

用法：sync_cnb_release.py <tag> <apk_path> <notes_path>

环境变量：
- CNB_TOKEN：CNB 访问令牌（需要 repo-code:rw 与 repo-release:rw）
- CNB_REPO：目标 CNB 仓库 owner/repo（默认 open-lit-org/lit-koi）
- CNB_BRANCH：目标分支（默认 main）
- GITHUB_SHA：可选，创建 Release 时用作 target_commitish 兜底
"""

from __future__ import annotations

import json
import os
import re
import stat
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

API_BASE = "https://api.cnb.cool"
WEB_BASE = "https://cnb.cool"
USER_AGENT = "litkoi-release-sync"
PUSH_BRANCH_TIMEOUT = 120
PUSH_TAG_TIMEOUT = 180
TAG_PUSH_ATTEMPTS = 2
UPLOAD_TIMEOUT = 300


def sanitize(text: str, token: str) -> str:
    return text.replace(token, "***") if token else text


def parse_json(text: str):
    return json.loads(text) if text.strip() else None


def unwrap(data):
    if isinstance(data, dict) and "data" in data and isinstance(data["data"], (dict, list)):
        return data["data"]
    return data


def api_request(
    method: str,
    url_or_path: str,
    token: str,
    payload=None,
    *,
    raw_body: bytes | None = None,
    headers: dict[str, str] | None = None,
    timeout: int = 120,
) -> tuple[int, object]:
    url = url_or_path if url_or_path.startswith("http") else f"{API_BASE}{url_or_path}"
    req_headers = {
        "Accept": "application/vnd.cnb.api+json",
        "Authorization": f"Bearer {token}",
        "User-Agent": USER_AGENT,
    }
    if headers:
        req_headers.update(headers)
    data = raw_body
    if payload is not None:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        req_headers["Content-Type"] = "application/json; charset=utf-8"
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            status = resp.status
            body = resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as err:
        status = err.code
        body = err.read().decode("utf-8", errors="replace")
    parsed = None
    try:
        parsed = parse_json(body)
    except json.JSONDecodeError:
        parsed = body.strip()[:300]
    return status, unwrap(parsed)


def api_json(
    method: str,
    url_or_path: str,
    token: str,
    payload=None,
    *,
    timeout: int = 120,
) -> tuple[int, object]:
    status, data = api_request(method, url_or_path, token, payload, timeout=timeout)
    return status, data


def push_git_refs(repo: str, tag: str, branch: str, token: str) -> None:
    remote_url = f"{WEB_BASE}/{repo}.git"
    with tempfile.NamedTemporaryFile("w", prefix="cnb-askpass-", delete=False) as fp:
        askpass_path = Path(fp.name)
        fp.write(
            "#!/bin/sh\n"
            'case "$1" in\n'
            '  *Username*|*username*) printf "%s\\n" "$CNB_ASKPASS_USER" ;;\n'
            '  *Password*|*password*) printf "%s\\n" "$CNB_ASKPASS_TOKEN" ;;\n'
            "esac\n"
        )
    try:
        askpass_path.chmod(stat.S_IRUSR | stat.S_IWUSR | stat.S_IXUSR)
        env = os.environ.copy()
        env["GIT_ASKPASS"] = str(askpass_path)
        env["GIT_TERMINAL_PROMPT"] = "0"
        env["CNB_ASKPASS_USER"] = "cnb"
        env["CNB_ASKPASS_TOKEN"] = token

        t0 = time.monotonic()
        try:
            branch_res = subprocess.run(
                ["git", "push", remote_url, f"HEAD:refs/heads/{branch}"],
                env=env,
                capture_output=True,
                text=True,
                timeout=PUSH_BRANCH_TIMEOUT,
            )
            if branch_res.returncode != 0:
                msg = sanitize((branch_res.stderr or branch_res.stdout).strip(), token)
                print(
                    f"警告：推送 CNB {branch} 分支失败（{time.monotonic() - t0:.1f}s，继续推送 tag）：{msg}",
                    file=sys.stderr,
                )
            else:
                print(f"已推送 CNB {branch} 分支（{time.monotonic() - t0:.1f}s）")
        except subprocess.TimeoutExpired:
            print(
                f"警告：推送 CNB {branch} 分支超时（>{PUSH_BRANCH_TIMEOUT}s，继续推送 tag）",
                file=sys.stderr,
            )

        last_err = ""
        for attempt in range(1, TAG_PUSH_ATTEMPTS + 1):
            t1 = time.monotonic()
            try:
                tag_res = subprocess.run(
                    ["git", "push", remote_url, f"refs/tags/{tag}:refs/tags/{tag}"],
                    env=env,
                    capture_output=True,
                    text=True,
                    timeout=PUSH_TAG_TIMEOUT,
                )
                if tag_res.returncode == 0:
                    print(f"已推送 CNB tag {tag}（{time.monotonic() - t1:.1f}s，第 {attempt} 次）")
                    return
                last_err = sanitize((tag_res.stderr or tag_res.stdout).strip(), token)
            except subprocess.TimeoutExpired:
                last_err = f"超时（>{PUSH_TAG_TIMEOUT}s）"
            print(
                f"警告：推送 CNB tag {tag} 第 {attempt}/{TAG_PUSH_ATTEMPTS} 次失败（{time.monotonic() - t1:.1f}s）：{last_err}",
                file=sys.stderr,
            )
            if attempt < TAG_PUSH_ATTEMPTS:
                time.sleep(5)
        raise RuntimeError(f"推送 CNB tag {tag} 失败：{last_err}")
    finally:
        askpass_path.unlink(missing_ok=True)


def find_or_create_release(
    repo: str,
    tag: str,
    notes_text: str,
    target_commitish: str,
    prerelease: bool,
    token: str,
) -> str:
    encoded_tag = urllib.parse.quote(tag, safe="")
    status, data = api_json(
        "GET",
        f"/{repo}/-/releases/tags/{encoded_tag}",
        token,
        timeout=60,
    )
    if status == 200 and isinstance(data, dict) and data.get("id"):
        release_id = str(data["id"])
        print(f"复用已有 CNB Release {tag}（id={release_id}）")
        patch_payload = {
            "name": tag,
            "body": notes_text or f"发布 {tag}",
            "prerelease": prerelease,
            "make_latest": "false" if prerelease else "true",
        }
        p_status, _ = api_json(
            "PATCH",
            f"/{repo}/-/releases/{release_id}",
            token,
            patch_payload,
            timeout=60,
        )
        if p_status not in (200, 201, 204):
            print(f"警告：更新 CNB Release 说明失败（HTTP {p_status}），继续上传附件", file=sys.stderr)
        return release_id
    if status not in (200, 404):
        raise RuntimeError(f"查询 CNB Release {tag} 失败：HTTP {status} {sanitize(str(data), token)}")

    payload = {
        "tag_name": tag,
        "name": tag,
        "body": notes_text or f"发布 {tag}",
        "draft": False,
        "prerelease": prerelease,
        "target_commitish": target_commitish or "main",
        "make_latest": "false" if prerelease else "true",
    }
    c_status, c_data = api_json(
        "POST",
        f"/{repo}/-/releases",
        token,
        payload,
        timeout=120,
    )
    if c_status not in (200, 201) or not isinstance(c_data, dict) or not c_data.get("id"):
        raise RuntimeError(
            f"创建 CNB Release {tag} 失败：HTTP {c_status} {sanitize(str(c_data), token)}"
        )
    release_id = str(c_data["id"])
    print(f"已创建 CNB Release {tag}（id={release_id}）")
    return release_id


def upload_asset(repo: str, release_id: str, apk_path: Path, token: str) -> None:
    size = apk_path.stat().st_size
    status, data = api_json(
        "POST",
        f"/{repo}/-/releases/{release_id}/asset-upload-url",
        token,
        {
            "asset_name": apk_path.name,
            "size": size,
            "overwrite": True,
            "ttl": 0,
        },
        timeout=60,
    )
    if status not in (200, 201) or not isinstance(data, dict):
        raise RuntimeError(
            f"获取 CNB 附件上传地址失败：HTTP {status} {sanitize(str(data), token)}"
        )
    upload_url = str(data.get("upload_url") or "")
    verify_url = str(data.get("verify_url") or "")
    if not upload_url or not verify_url:
        raise RuntimeError("CNB 上传地址响应缺少 upload_url / verify_url")

    try:
        file_bytes = apk_path.read_bytes()
        req = urllib.request.Request(
            upload_url,
            data=file_bytes,
            method="PUT",
            headers={
                "Content-Type": "application/octet-stream",
                "Content-Length": str(size),
                "User-Agent": USER_AGENT,
            },
        )
        with urllib.request.urlopen(req, timeout=UPLOAD_TIMEOUT) as resp:
            if resp.status not in (200, 201, 204):
                raise RuntimeError(f"上传 CNB 附件失败：HTTP {resp.status}")
            resp.read()
        print(f"已上传 {apk_path.name}（{size} 字节）")

        confirm_url = verify_url
        if not confirm_url.startswith("http"):
            confirm_url = f"{API_BASE}{confirm_url}" if confirm_url.startswith("/") else f"{API_BASE}/{confirm_url}"
        c_status, c_data = api_request("POST", confirm_url, token, None, timeout=120)
        if c_status not in (200, 201, 204):
            raise RuntimeError(
                f"确认 CNB 附件上传失败：HTTP {c_status} {sanitize(str(c_data), token)}"
            )
        print("已确认 CNB 附件上传")
    except Exception as exc:
        if isinstance(exc, urllib.error.HTTPError):
            raise RuntimeError(f"上传 CNB 附件失败：HTTP {exc.code}") from None
        raise


def verify_asset(repo: str, release_id: str, apk_path: Path, token: str) -> None:
    status, data = api_json("GET", f"/{repo}/-/releases/{release_id}", token, timeout=60)
    if status != 200 or not isinstance(data, dict):
        print(f"警告：校验 CNB 附件时读取 Release 失败（HTTP {status}）", file=sys.stderr)
        return
    assets = data.get("assets") or []
    expected = apk_path.stat().st_size
    for asset in assets:
        if not isinstance(asset, dict):
            continue
        if asset.get("name") != apk_path.name:
            continue
        raw_size = asset.get("size")
        if raw_size is None or int(raw_size) == expected:
            print(f"已校验 CNB 附件：{apk_path.name}")
            return
        raise RuntimeError(f"CNB 附件大小不一致：{raw_size} != {expected}")
    raise RuntimeError(f"CNB Release 附件列表中未找到 {apk_path.name}")


def main() -> int:
    if len(sys.argv) != 4:
        print("usage: sync_cnb_release.py <tag> <apk_path> <notes_path>", file=sys.stderr)
        return 2

    tag = sys.argv[1].strip()
    apk_path = Path(sys.argv[2])
    notes_path = Path(sys.argv[3])
    token = os.environ.get("CNB_TOKEN", "").strip()
    repo = os.environ.get("CNB_REPO", "").strip().strip("/") or "open-lit-org/lit-koi"
    branch = os.environ.get("CNB_BRANCH", "").strip() or "main"
    commitish = os.environ.get("GITHUB_SHA", "").strip() or branch

    if not token:
        print("未配置 CNB_TOKEN，无法同步 CNB Release", file=sys.stderr)
        return 1
    if "/" not in repo:
        print(f"CNB_REPO 格式无效：{repo}", file=sys.stderr)
        return 1
    if not apk_path.is_file():
        print(f"找不到待上传的 APK：{apk_path}", file=sys.stderr)
        return 1

    notes_text = ""
    if notes_path.is_file():
        notes_text = notes_path.read_text(encoding="utf-8").strip()

    prerelease = bool(re.search(r"-(?:beta|rc)\.[0-9]+$", tag))
    try:
        push_git_refs(repo, tag, branch, token)
        release_id = find_or_create_release(
            repo, tag, notes_text, commitish, prerelease, token
        )
        upload_asset(repo, release_id, apk_path, token)
        verify_asset(repo, release_id, apk_path, token)
    except Exception as exc:
        print(sanitize(str(exc), token), file=sys.stderr)
        return 1

    download_url = f"{WEB_BASE}/{repo}/-/releases/download/{urllib.parse.quote(tag, safe='')}/{apk_path.name}"
    print(f"已同步 CNB Release：{download_url}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
