#!/usr/bin/env python3
"""将已构建并校验签名的 Release 同步到 Gitee Releases（仅依赖 Python 标准库）。

用法：sync_gitee_release.py <tag> <apk_path> <notes_path>

环境变量：
- GITEE_TOKEN：Gitee 私人令牌（未配置时打印提示并正常退出 0，不影响 GitHub 发版）
- GITEE_REPO：目标 Gitee 仓库，默认 ashsuperhell/lit_-periscope
- GITHUB_SHA：可选，创建 Release 时用作 target_commitish 兜底
"""

from __future__ import annotations

import json
import os
import stat
import subprocess
import sys
import tempfile
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

API_BASE = "https://gitee.com/api/v5"


def build_multipart(
    fields: dict[str, str],
    file_field: str,
    file_path: Path,
    content_type: str = "application/vnd.android.package-archive",
) -> tuple[bytes, str]:
    """构造 multipart/form-data 请求体与对应的 Content-Type 头。"""
    boundary = f"----LuolitBoundary{uuid.uuid4().hex}"
    chunks: list[bytes] = []

    for name, value in fields.items():
        chunks.append(f"--{boundary}\r\n".encode("utf-8"))
        chunks.append(
            f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode("utf-8")
        )
        chunks.append(f"{value}\r\n".encode("utf-8"))

    file_bytes = file_path.read_bytes()
    safe_name = file_path.name.replace('"', "_")
    chunks.append(f"--{boundary}\r\n".encode("utf-8"))
    chunks.append(
        (
            f'Content-Disposition: form-data; name="{file_field}"; '
            f'filename="{safe_name}"\r\n'
            f"Content-Type: {content_type}\r\n\r\n"
        ).encode("utf-8")
    )
    chunks.append(file_bytes)
    chunks.append(f"\r\n--{boundary}--\r\n".encode("utf-8"))

    body = b"".join(chunks)
    header = f"multipart/form-data; boundary={boundary}"
    return body, header


def api_request(
    method: str,
    path: str,
    *,
    data: bytes | None = None,
    headers: dict[str, str] | None = None,
    timeout: int = 120,
) -> tuple[int, str]:
    url = f"{API_BASE}{path}"
    req_headers = {"User-Agent": "luolit-release-sync"}
    if headers:
        req_headers.update(headers)
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, resp.read().decode("utf-8", errors="replace")
    except urllib.error.HTTPError as err:
        return err.code, err.read().decode("utf-8", errors="replace")


def api_json(
    method: str,
    path: str,
    payload: dict | None = None,
    *,
    timeout: int = 60,
) -> tuple[int, object]:
    data = None
    headers = {"Accept": "application/json"}
    if payload is not None:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"
    status, body = api_request(method, path, data=data, headers=headers, timeout=timeout)
    if not body.strip():
        return status, None
    try:
        return status, json.loads(body)
    except json.JSONDecodeError:
        return status, body


def sanitize(text: str, token: str) -> str:
    return text.replace(token, "***") if token else text


def resolve_login(token: str, fallback_owner: str) -> str:
    q = urllib.parse.urlencode({"access_token": token})
    status, data = api_json("GET", f"/user?{q}")
    if status == 200 and isinstance(data, dict):
        login = str(data.get("login") or "").strip()
        if login:
            return login
    return fallback_owner


def push_git_refs(repo: str, tag: str, login: str, token: str) -> None:
    remote_url = f"https://gitee.com/{repo}.git"
    with tempfile.NamedTemporaryFile("w", prefix="gitee-askpass-", delete=False) as fp:
        askpass_path = Path(fp.name)
        fp.write(
            "#!/bin/sh\n"
            'case "$1" in\n'
            '  *Username*|*username*) printf "%s\\n" "$GITEE_ASKPASS_USER" ;;\n'
            '  *Password*|*password*) printf "%s\\n" "$GITEE_ASKPASS_TOKEN" ;;\n'
            "esac\n"
        )
    try:
        askpass_path.chmod(stat.S_IRUSR | stat.S_IWUSR | stat.S_IXUSR)
        env = os.environ.copy()
        env["GIT_ASKPASS"] = str(askpass_path)
        env["GIT_TERMINAL_PROMPT"] = "0"
        env["GITEE_ASKPASS_USER"] = login
        env["GITEE_ASKPASS_TOKEN"] = token

        # 推送 master 分支失败不阻断发版（例如保护分支或历史分叉）
        branch_res = subprocess.run(
            ["git", "push", remote_url, "HEAD:refs/heads/master"],
            env=env,
            capture_output=True,
            text=True,
        )
        if branch_res.returncode != 0:
            msg = sanitize((branch_res.stderr or branch_res.stdout).strip(), token)
            print(f"警告：推送 Gitee master 分支失败（继续推送 tag）：{msg}", file=sys.stderr)

        tag_res = subprocess.run(
            ["git", "push", remote_url, f"refs/tags/{tag}:refs/tags/{tag}"],
            env=env,
            capture_output=True,
            text=True,
        )
        if tag_res.returncode != 0:
            msg = sanitize((tag_res.stderr or tag_res.stdout).strip(), token)
            raise RuntimeError(f"推送 Gitee tag {tag} 失败：{msg}")
    finally:
        askpass_path.unlink(missing_ok=True)


def ensure_release(
    owner: str,
    repo_name: str,
    tag: str,
    body_text: str,
    target_commitish: str,
    token: str,
) -> int:
    q = urllib.parse.urlencode({"access_token": token})
    encoded_tag = urllib.parse.quote(tag, safe="")
    status, data = api_json("GET", f"/repos/{owner}/{repo_name}/releases/tags/{encoded_tag}?{q}")
    if status == 200 and isinstance(data, dict) and data.get("id"):
        return int(data["id"])
    # Gitee 对「tag 存在但没有 Release」返回 200 + 字面量 null，而不是 404，
    # 不单独识别就会被当成接口异常，导致首次发版永远建不出 Release。
    if status not in (200, 404):
        raise RuntimeError(f"查询 Gitee Release {tag} 失败：HTTP {status} {sanitize(str(data), token)}")

    create_payload = {
        "access_token": token,
        "tag_name": tag,
        "name": tag,
        "body": body_text or f"发布 {tag}",
        "prerelease": False,
        "target_commitish": target_commitish or "master",
    }
    c_status, c_data = api_json("POST", f"/repos/{owner}/{repo_name}/releases", create_payload)
    if c_status not in (200, 201) or not isinstance(c_data, dict) or not c_data.get("id"):
        raise RuntimeError(
            f"创建 Gitee Release {tag} 失败：HTTP {c_status} {sanitize(str(c_data), token)}"
        )
    return int(c_data["id"])


def replace_attachment(
    owner: str,
    repo_name: str,
    release_id: int,
    apk_path: Path,
    token: str,
) -> None:
    q = urllib.parse.urlencode({"access_token": token})
    l_status, l_data = api_json(
        "GET", f"/repos/{owner}/{repo_name}/releases/{release_id}/attach_files?{q}"
    )
    if l_status == 200 and isinstance(l_data, list):
        for item in l_data:
            if not isinstance(item, dict):
                continue
            if item.get("name") == apk_path.name and item.get("id"):
                file_id = item["id"]
                d_status, d_data = api_json(
                    "DELETE",
                    f"/repos/{owner}/{repo_name}/releases/{release_id}/attach_files/{file_id}?{q}",
                )
                if d_status not in (200, 204):
                    print(
                        f"警告：删除旧附件 {apk_path.name}（id={file_id}）返回 HTTP {d_status}："
                        f"{sanitize(str(d_data), token)}",
                        file=sys.stderr,
                    )

    multipart_body, content_type = build_multipart(
        fields={"access_token": token},
        file_field="file",
        file_path=apk_path,
    )
    u_status, u_body = api_request(
        "POST",
        f"/repos/{owner}/{repo_name}/releases/{release_id}/attach_files",
        data=multipart_body,
        headers={"Content-Type": content_type, "Accept": "application/json"},
        timeout=300,
    )
    if u_status not in (200, 201):
        raise RuntimeError(
            f"上传 Gitee Release 附件失败：HTTP {u_status} {sanitize(u_body, token)}"
        )


def main() -> int:
    if len(sys.argv) != 4:
        print("usage: sync_gitee_release.py <tag> <apk_path> <notes_path>", file=sys.stderr)
        return 2

    tag = sys.argv[1].strip()
    apk_path = Path(sys.argv[2])
    notes_path = Path(sys.argv[3])
    token = os.environ.get("GITEE_TOKEN", "").strip()
    repo = os.environ.get("GITEE_REPO", "ashsuperhell/lit_-periscope").strip().strip("/")
    commitish = os.environ.get("GITHUB_SHA", "").strip() or "master"

    if not token:
        print("未配置 GITEE_TOKEN，跳过同步 Gitee Release")
        return 0

    if "/" not in repo:
        print(f"GITEE_REPO 格式无效：{repo}", file=sys.stderr)
        return 1
    owner, repo_name = repo.split("/", 1)

    if not apk_path.is_file():
        print(f"找不到待上传的 APK：{apk_path}", file=sys.stderr)
        return 1

    notes_text = ""
    if notes_path.is_file():
        notes_text = notes_path.read_text(encoding="utf-8").strip()

    try:
        login = resolve_login(token, owner)
        push_git_refs(repo, tag, login, token)
        release_id = ensure_release(owner, repo_name, tag, notes_text, commitish, token)
        replace_attachment(owner, repo_name, release_id, apk_path, token)
    except Exception as exc:
        print(sanitize(str(exc), token), file=sys.stderr)
        return 1

    download_url = f"https://gitee.com/{owner}/{repo_name}/releases/download/{tag}/{apk_path.name}"
    print(f"已同步 Gitee Release：{download_url}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
