# -*- coding: utf-8 -*-
"""提取全部内嵌图片 — 将 .xmind 中所有截图按节点标题有序导出到目录，方便归档或贴入缺陷单。"""

from __future__ import annotations

import re
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from core.xmind_io import get_attached, load_xmind_data

_SAFE_RE = re.compile(r'[\\/:*?"<>|\r\n\t]+')


def _safe_name(text: str, max_len: int = 48) -> str:
    cleaned = _SAFE_RE.sub("_", (text or "").strip()).strip(" ._")
    return (cleaned[:max_len] or "node")


def run(
    src_path: str | Path,
    output_dir: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    src = Path(src_path)
    data, extras, _ = load_xmind_data(src)
    dst_dir = Path(output_dir) if output_dir else (src.parent / f"{src.stem}_内嵌图片")
    dst_dir.mkdir(parents=True, exist_ok=True)

    exported: List[Path] = []
    seen_keys = set()

    def _walk(node: Dict[str, Any], trail: List[str]) -> None:
        title = str(node.get("title", "")).strip()
        cur = trail + ([title] if title else [])
        img = node.get("image")
        if isinstance(img, dict) and img.get("src"):
            src_ref = str(img["src"]).strip()
            res_key = src_ref[4:] if src_ref.startswith("xap:") else src_ref
            raw = (
                extras.get(res_key)
                or extras.get(res_key.lstrip("/"))
                or extras.get("attachments/" + res_key.lstrip("/"))
                or extras.get("resources/" + res_key.lstrip("/"))
            )
            if raw:
                seen_keys.add(res_key.lstrip("/"))
                ext = Path(res_key).suffix.lower() or ".png"
                idx = len(exported) + 1
                label = _safe_name("_".join(cur[-2:]) if len(cur) >= 2 else (title or "image"))
                out_file = dst_dir / f"{idx:03d}_{label}{ext}"
                out_file.write_bytes(raw)
                exported.append(out_file)
        for c in get_attached(node):
            if isinstance(c, dict):
                _walk(c, cur)

    for sheet in data:
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            _walk(root, [])

    # Also capture any unreferenced images in resources/ or attachments/
    for k, raw in extras.items():
        lk = k.lower()
        if (lk.startswith("resources/") or lk.startswith("attachments/")) and Path(lk).suffix in (
            ".png", ".jpg", ".jpeg", ".webp", ".gif", ".bmp"
        ):
            if k.lstrip("/") not in seen_keys and raw:
                idx = len(exported) + 1
                out_file = dst_dir / f"{idx:03d}_{Path(k).name}"
                out_file.write_bytes(raw)
                exported.append(out_file)

    if not exported:
        return dst_dir, f"该文件未包含内嵌图片：{src.name}"
    return dst_dir, f"已提取 {len(exported)} 张内嵌图片到：{dst_dir.name}"
