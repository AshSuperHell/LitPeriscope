#!/usr/bin/env python3
"""将已构建并校验签名的 Release 同步到 Gitee Releases（仅依赖 Python 标准库）。

用法：sync_gitee_release.py <tag> <apk_path> <notes_path>

环境变量：
- GITEE_TOKEN：Gitee 私人令牌（未配置时报错退出）
- GITEE_REPO：目标 Gitee 仓库 owner/repo（默认 open-lit/lit-koi）
- GITEE_BRANCH：目标分支（默认 main）
- GITHUB_SHA：可选，创建 Release 时用作 target_commitish 兜底
"""

from __future__ import annotations

import json
import os
import re
import shutil
import stat
import subprocess
import sys
import tempfile
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from pathlib import Path

API_BASE = "https://gitee.com/api/v5"
USER_AGENT = "litkoi-release-sync"
RETRYABLE_HTTP_STATUSES = {408, 429, 500, 502, 503, 504}
UPLOAD_MAX_ATTEMPTS = 2
UPLOAD_BACKOFF_SECONDS = (5, 15)
UPLOAD_CONNECT_TIMEOUT = 20
UPLOAD_MAX_TIME = 300
UPLOAD_SPEED_LIMIT = 4096
UPLOAD_SPEED_TIME = 90
PUSH_MASTER_TIMEOUT = 120
PUSH_TAG_TIMEOUT = 180
TAG_PUSH_ATTEMPTS = 2


def build_multipart(
    fields: dict[str, str],
    file_field: str,
    file_path: Path,
    content_type: str = "application/vnd.android.package-archive",
) -> tuple[bytes, str]:
    """构造 multipart/form-data 请求体与对应的 Content-Type 头。"""
    boundary = f"----LitkoiBoundary{uuid.uuid4().hex}"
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
    req_headers = {"User-Agent": USER_AGENT}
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
    attempts: int = 1,
) -> tuple[int, object]:
    data = None
    headers = {"Accept": "application/json"}
    if payload is not None:
        data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
        headers["Content-Type"] = "application/json; charset=utf-8"

    last_exc: Exception | None = None
    last_result: tuple[int, object] = (0, None)
    for attempt in range(1, max(1, attempts) + 1):
        try:
            status, body = api_request(method, path, data=data, headers=headers, timeout=timeout)
            parsed: object = None
            if body.strip():
                try:
                    parsed = json.loads(body)
                except json.JSONDecodeError:
                    parsed = body
            last_result = (status, parsed)
            if status not in RETRYABLE_HTTP_STATUSES or attempt >= attempts:
                return last_result
        except Exception as exc:
            last_exc = exc
            if attempt >= attempts:
                raise
        time.sleep(min(2 * attempt, 6))
    if last_exc is not None:
        raise last_exc
    return last_result


def sanitize(text: str, token: str) -> str:
    return text.replace(token, "***") if token else text


def escape_curl_value(value: str) -> str:
    return value.replace("\\", "\\\\").replace('"', '\\"').replace("\r", "").replace("\n", "")


def resolve_login(token: str, fallback_owner: str) -> str:
    q = urllib.parse.urlencode({"access_token": token})
    try:
        status, data = api_json("GET", f"/user?{q}", attempts=2)
    except Exception as exc:
        print(
            f"警告：获取 Gitee 登录名失败（使用仓库属主 {fallback_owner}）：{sanitize(str(exc), token)}",
            file=sys.stderr,
        )
        return fallback_owner
    if status == 200 and isinstance(data, dict):
        login = str(data.get("login") or "").strip()
        if login:
            return login
    return fallback_owner


def push_git_refs(repo: str, tag: str, branch: str, login: str, token: str) -> None:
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

        # 推送主分支失败或超时不阻断发版（例如保护分支、历史分叉或跨境链路抖动）
        t0 = time.monotonic()
        try:
            branch_res = subprocess.run(
                ["git", "push", remote_url, f"HEAD:refs/heads/{branch}"],
                env=env,
                capture_output=True,
                text=True,
                timeout=PUSH_MASTER_TIMEOUT,
            )
            if branch_res.returncode != 0:
                msg = sanitize((branch_res.stderr or branch_res.stdout).strip(), token)
                print(
                    f"警告：推送 Gitee {branch} 分支失败（{time.monotonic() - t0:.1f}s，继续推送 tag）：{msg}",
                    file=sys.stderr,
                )
            else:
                print(f"已推送 Gitee {branch} 分支（{time.monotonic() - t0:.1f}s）")
        except subprocess.TimeoutExpired:
            print(
                f"警告：推送 Gitee {branch} 分支超时（>{PUSH_MASTER_TIMEOUT}s，继续推送 tag）",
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
                    print(f"已推送 Gitee tag {tag}（{time.monotonic() - t1:.1f}s，第 {attempt} 次）")
                    return
                last_err = sanitize((tag_res.stderr or tag_res.stdout).strip(), token)
            except subprocess.TimeoutExpired:
                last_err = f"超时（>{PUSH_TAG_TIMEOUT}s）"
            print(
                f"警告：推送 Gitee tag {tag} 第 {attempt}/{TAG_PUSH_ATTEMPTS} 次失败（{time.monotonic() - t1:.1f}s）：{last_err}",
                file=sys.stderr,
            )
            if attempt < TAG_PUSH_ATTEMPTS:
                time.sleep(5)
        raise RuntimeError(f"推送 Gitee tag {tag} 失败：{last_err}")
    finally:
        askpass_path.unlink(missing_ok=True)


def ensure_release(
    owner: str,
    repo_name: str,
    tag: str,
    body_text: str,
    target_commitish: str,
    token: str,
    prerelease: bool = False,
) -> int:
    q = urllib.parse.urlencode({"access_token": token})
    encoded_tag = urllib.parse.quote(tag, safe="")
    status, data = api_json(
        "GET", f"/repos/{owner}/{repo_name}/releases/tags/{encoded_tag}?{q}", attempts=2
    )
    if status == 200 and isinstance(data, dict) and data.get("id"):
        print(f"复用已有 Gitee Release {tag}（id={data['id']}）")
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
        "prerelease": prerelease,
        "target_commitish": target_commitish or "main",
    }
    c_status, c_data = api_json(
        "POST",
        f"/repos/{owner}/{repo_name}/releases",
        create_payload,
        attempts=2,
    )
    if c_status not in (200, 201) or not isinstance(c_data, dict) or not c_data.get("id"):
        raise RuntimeError(
            f"创建 Gitee Release {tag} 失败：HTTP {c_status} {sanitize(str(c_data), token)}"
        )
    print(f"已创建 Gitee Release {tag}（id={c_data['id']}）")
    return int(c_data["id"])


def list_attachments(
    owner: str,
    repo_name: str,
    release_id: int,
    token: str,
) -> list[dict] | None:
    q = urllib.parse.urlencode({"access_token": token})
    try:
        l_status, l_data = api_json(
            "GET",
            f"/repos/{owner}/{repo_name}/releases/{release_id}/attach_files?{q}",
            timeout=60,
            attempts=2,
        )
    except Exception as exc:
        print(f"警告：查询 Gitee 附件列表失败：{sanitize(str(exc), token)}", file=sys.stderr)
        return None
    if l_status == 200 and isinstance(l_data, list):
        return [item for item in l_data if isinstance(item, dict)]
    print(
        f"警告：查询 Gitee 附件列表返回 HTTP {l_status}：{sanitize(str(l_data), token)}",
        file=sys.stderr,
    )
    return None


def attachment_matches(item: dict, file_name: str, expected_size: int) -> bool:
    if item.get("name") != file_name:
        return False
    raw_size = item.get("size")
    if raw_size is None:
        return True
    try:
        reported_size = int(raw_size)
    except (TypeError, ValueError):
        return True
    # 若 Gitee 返回了有效字节数，必须与本地 APK 完全一致才算完整落地
    return reported_size <= 0 or reported_size == expected_size


def find_matching_attachment(
    owner: str,
    repo_name: str,
    release_id: int,
    file_name: str,
    expected_size: int,
    token: str,
) -> tuple[dict | None, list[dict] | None]:
    items = list_attachments(owner, repo_name, release_id, token)
    if items is None:
        return None, None
    for item in items:
        if attachment_matches(item, file_name, expected_size):
            return item, items
    return None, items


def delete_attachments_by_name(
    owner: str,
    repo_name: str,
    release_id: int,
    file_name: str,
    token: str,
    items: list[dict] | None = None,
) -> None:
    if items is None:
        items = list_attachments(owner, repo_name, release_id, token)
    if not items:
        return
    q = urllib.parse.urlencode({"access_token": token})
    for item in items:
        if item.get("name") == file_name and item.get("id"):
            file_id = item["id"]
            try:
                d_status, d_data = api_json(
                    "DELETE",
                    f"/repos/{owner}/{repo_name}/releases/{release_id}/attach_files/{file_id}?{q}",
                    attempts=2,
                )
            except Exception as exc:
                print(
                    f"警告：删除旧附件 {file_name}（id={file_id}）异常：{sanitize(str(exc), token)}",
                    file=sys.stderr,
                )
                continue
            if d_status not in (200, 204):
                print(
                    f"警告：删除旧附件 {file_name}（id={file_id}）返回 HTTP {d_status}："
                    f"{sanitize(str(d_data), token)}",
                    file=sys.stderr,
                )


def upload_via_curl(
    url: str,
    token: str,
    apk_path: Path,
    content_type: str = "application/vnd.android.package-archive",
) -> tuple[int, str]:
    with tempfile.NamedTemporaryFile("w", prefix="gitee-curl-", delete=False, encoding="utf-8") as cfg:
        cfg_path = Path(cfg.name)
        cfg.write(f'form = "access_token={escape_curl_value(token)}"\n')
    with tempfile.NamedTemporaryFile("w", prefix="gitee-resp-", delete=False, encoding="utf-8") as resp:
        resp_path = Path(resp.name)
    try:
        cfg_path.chmod(stat.S_IRUSR | stat.S_IWUSR)
        cmd = [
            "curl",
            "-sS",
            "--http1.1",
            "--connect-timeout",
            str(UPLOAD_CONNECT_TIMEOUT),
            "--max-time",
            str(UPLOAD_MAX_TIME),
            "--speed-limit",
            str(UPLOAD_SPEED_LIMIT),
            "--speed-time",
            str(UPLOAD_SPEED_TIME),
            "-o",
            str(resp_path),
            "-w",
            "%{http_code}",
            "-H",
            "Accept: application/json",
            "-H",
            f"User-Agent: {USER_AGENT}",
            # 部分反代（含 Gitee 网关）对大体积 multipart 的 Expect: 100-continue 容易挂起
            "-H",
            "Expect:",
            "-K",
            str(cfg_path),
            "-F",
            f"file=@{apk_path};type={content_type}",
            url,
        ]
        res = subprocess.run(
            cmd,
            capture_output=True,
            text=True,
            timeout=UPLOAD_MAX_TIME + 30,
        )
        body = resp_path.read_text(encoding="utf-8", errors="replace") if resp_path.is_file() else ""
        code_text = (res.stdout or "").strip()
        status = int(code_text) if code_text.isdigit() else 0
        if res.returncode != 0:
            err_msg = sanitize((res.stderr or "").strip(), token)
            detail = sanitize(body.strip()[:300], token)
            raise RuntimeError(
                f"curl 退出码 {res.returncode}（HTTP {status}）：{err_msg or detail or '连接异常'}"
            )
        return status, body
    finally:
        cfg_path.unlink(missing_ok=True)
        resp_path.unlink(missing_ok=True)


def replace_attachment(
    owner: str,
    repo_name: str,
    release_id: int,
    apk_path: Path,
    token: str,
) -> None:
    expected_size = apk_path.stat().st_size
    size_mb = expected_size / (1024 * 1024)
    upload_path = f"/repos/{owner}/{repo_name}/releases/{release_id}/attach_files"
    upload_url = f"{API_BASE}{upload_path}"
    use_curl = shutil.which("curl") is not None
    mode = "curl 流式直传" if use_curl else "urllib 兜底"
    print(f"准备上传附件 {apk_path.name}（{size_mb:.2f} MiB，{mode}，最多 {UPLOAD_MAX_ATTEMPTS} 次）")

    delete_attachments_by_name(owner, repo_name, release_id, apk_path.name, token)

    last_error = ""
    for attempt in range(1, UPLOAD_MAX_ATTEMPTS + 1):
        t0 = time.monotonic()
        try:
            if use_curl:
                u_status, u_body = upload_via_curl(upload_url, token, apk_path)
            else:
                multipart_body, content_type = build_multipart(
                    fields={"access_token": token},
                    file_field="file",
                    file_path=apk_path,
                )
                u_status, u_body = api_request(
                    "POST",
                    upload_path,
                    data=multipart_body,
                    headers={"Content-Type": content_type, "Accept": "application/json"},
                    timeout=UPLOAD_MAX_TIME,
                )
            elapsed = time.monotonic() - t0
            print(f"第 {attempt}/{UPLOAD_MAX_ATTEMPTS} 次上传返回 HTTP {u_status}（耗时 {elapsed:.1f}s）")
            if u_status in (200, 201):
                matched = None
                for _ in range(2):
                    matched, _ = find_matching_attachment(
                        owner, repo_name, release_id, apk_path.name, expected_size, token
                    )
                    if matched is not None:
                        break
                    time.sleep(2)
                if matched is None:
                    # 不能只看 HTTP 200/201：Gitee 可能回包成功但附件并未真正落地，
                    # 静默返回会让 Release 页永远缺 APK。
                    raise RuntimeError(f"上传返回 HTTP {u_status}，但 Gitee 附件列表中未找到完整附件")
                print(f"已校验 Gitee 附件落地：{apk_path.name}（id={matched.get('id')}）")
                return
            last_error = f"HTTP {u_status} {sanitize(u_body.strip()[:300], token)}"
        except Exception as exc:
            elapsed = time.monotonic() - t0
            last_error = sanitize(str(exc), token)
            print(
                f"警告：第 {attempt}/{UPLOAD_MAX_ATTEMPTS} 次上传异常（耗时 {elapsed:.1f}s）：{last_error}",
                file=sys.stderr,
            )

        # 跨境上传可能出现「Gitee 已收到文件但回包超时/断连」，失败后先反查再决定是否重传
        matched, items = find_matching_attachment(
            owner, repo_name, release_id, apk_path.name, expected_size, token
        )
        if matched is not None:
            print(f"上传请求虽异常，但已在 Gitee 上确认收到附件：{apk_path.name}（id={matched.get('id')}）")
            return

        if attempt < UPLOAD_MAX_ATTEMPTS:
            # 清理可能残留的同名不完整附件，避免重复上传后出现同名旧包
            delete_attachments_by_name(owner, repo_name, release_id, apk_path.name, token, items=items)
            wait_sec = UPLOAD_BACKOFF_SECONDS[min(attempt - 1, len(UPLOAD_BACKOFF_SECONDS) - 1)]
            print(f"{wait_sec}s 后重试上传…")
            time.sleep(wait_sec)

    raise RuntimeError(f"上传 Gitee Release 附件失败（已重试 {UPLOAD_MAX_ATTEMPTS} 次）：{last_error}")


def main() -> int:
    if len(sys.argv) != 4:
        print("usage: sync_gitee_release.py <tag> <apk_path> <notes_path>", file=sys.stderr)
        return 2

    tag = sys.argv[1].strip()
    apk_path = Path(sys.argv[2])
    notes_path = Path(sys.argv[3])
    token = os.environ.get("GITEE_TOKEN", "").strip()
    repo = os.environ.get("GITEE_REPO", "").strip().strip("/") or "open-lit/lit-koi"
    branch = os.environ.get("GITEE_BRANCH", "").strip() or "main"
    commitish = os.environ.get("GITHUB_SHA", "").strip() or branch

    if not token:
        print("未配置 GITEE_TOKEN，无法同步 Gitee Release", file=sys.stderr)
        return 1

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
        push_git_refs(repo, tag, branch, login, token)
        prerelease = bool(re.search(r"-(?:beta|rc)\.[0-9]+$", tag))
        release_id = ensure_release(owner, repo_name, tag, notes_text, commitish, token, prerelease)
        replace_attachment(owner, repo_name, release_id, apk_path, token)
    except Exception as exc:
        print(sanitize(str(exc), token), file=sys.stderr)
        return 1

    download_url = f"https://gitee.com/{owner}/{repo_name}/releases/download/{tag}/{apk_path.name}"
    print(f"已同步 Gitee Release：{download_url}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
