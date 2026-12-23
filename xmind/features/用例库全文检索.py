# -*- coding: utf-8 -*-
"""用例库全文检索 — 跨目录极速检索所有 .xmind 文件中的节点标题、备注、标签与外链。"""

from __future__ import annotations

from pathlib import Path
from typing import Any, Dict, List

from core.xmind_io import iter_node_metas, load_xmind_data


def list_xmind_files(root_dir: str | Path, max_files: int = 500) -> List[Dict[str, Any]]:
    root = Path(root_dir)
    if not root.exists() or not root.is_dir():
        return []
    out: List[Dict[str, Any]] = []
    for p in sorted(root.rglob("*.xmind")):
        if not p.is_file() or p.name.startswith(".") or p.name.startswith("~$"):
            continue
        rel = p.relative_to(root).as_posix()
        st = p.stat()
        out.append({
            "path": str(p),
            "name": p.name,
            "relative": rel,
            "folder": str(p.parent.relative_to(root).as_posix()) if p.parent != root else "",
            "size": st.st_size,
            "mtime": int(st.st_mtime * 1000),
        })
        if len(out) >= max_files:
            break
    return out


def search_library(
    root_dir: str | Path,
    query: str,
    max_hits: int = 200,
) -> Dict[str, Any]:
    root = Path(root_dir)
    q = (query or "").strip().lower()
    if not root.is_dir():
        raise FileNotFoundError(f"找不到用例库目录：{root}")
    if not q:
        return {"filesScanned": 0, "totalHits": 0, "hits": []}

    terms = [t for t in q.split() if t]
    hits: List[Dict[str, Any]] = []
    files_scanned = 0
    errors = 0

    for p in sorted(root.rglob("*.xmind")):
        if not p.is_file() or p.name.startswith(".") or p.name.startswith("~$"):
            continue
        files_scanned += 1
        try:
            data, _, _ = load_xmind_data(p)
        except Exception:
            errors += 1
            continue
        rel = p.relative_to(root).as_posix()
        for m in iter_node_metas(data, include_root=True):
            hay = " ".join([m.title, m.note, " ".join(m.labels), m.href]).lower()
            if all(t in hay for t in terms):
                hits.append({
                    "file": str(p),
                    "fileName": p.name,
                    "relative": rel,
                    "path": " > ".join(m.path[1:]) if len(m.path) > 1 else m.title,
                    "title": m.title,
                    "priority": m.priority_text,
                    "note": m.note[:140] if m.note else "",
                    "href": m.href or "",
                    "isLeaf": m.is_leaf,
                })
                if len(hits) >= max_hits:
                    return {
                        "filesScanned": files_scanned,
                        "totalHits": len(hits),
                        "truncated": True,
                        "errors": errors,
                        "hits": hits,
                    }

    return {
        "filesScanned": files_scanned,
        "totalHits": len(hits),
        "truncated": False,
        "errors": errors,
        "hits": hits,
    }
