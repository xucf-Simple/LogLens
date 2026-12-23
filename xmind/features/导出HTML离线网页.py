# -*- coding: utf-8 -*-
"""导出 HTML 离线交互式网页（Xmind 原版级 4 视图增强版）

特点：
- 单文件离线可用，零外部依赖
- 4 种专业视图一键切换：
  1. 向右逻辑图（默认）：1:1 Xmind 无框下划线 + 平滑圆角 SVG 彩色曲线 + 彩虹分支 + 无限画布拖拽缩放
  2. 左右思维导图：中心居中、左右均衡放射，适合全局俯瞰与评审
  3. 树状目录图：纵向紧凑缩进树，适合窄屏对照日志逐条过用例
  4. 大纲视图：带左侧 TOC 目录、实时搜索高亮与动态筛选的文档大纲
- 完整保留内嵌图片（Base64 + 灯箱放大）、Xmind 概要大括号、全量标记（P1–P9/⚠重点/?疑问/通过/未通过/旗帜/星标）
- 超长钉钉/蓝湖/飞书链接自动美化为可点击芯片；JSON 节点支持一键弹窗美化与复制/送入 LogLens JSON 编辑器
- 自动同步 LogLens 14 套亮/暗主题，支持嵌入精简模式（embed=True）与独立离线分享
"""

from __future__ import annotations

import base64
import json
import mimetypes
from pathlib import Path
from typing import Any, Dict, List, Optional, Tuple

from core.xmind_io import (
    default_output_path,
    ensure_parent_dir,
    get_attached,
    get_href,
    get_labels,
    get_note,
    get_priorities,
    get_task_status,
    load_xmind_data,
)

MARKER_META = {
    "symbol-exclam": ("!", "重点", "exclam"),
    "symbol-attention": ("!", "注意", "exclam"),
    "symbol-question": ("?", "疑问", "question"),
    "symbol-info": ("i", "提示", "info"),
    "symbol-right": ("✓", "通过", "ok"),
    "symbol-wrong": ("✕", "未通过", "warn"),
    "flag-red": ("⚑", "红旗", "exclam"),
    "flag-orange": ("⚑", "橙旗", "p2"),
    "flag-yellow": ("⚑", "黄旗", "p3"),
    "flag-green": ("⚑", "绿旗", "ok"),
    "flag-blue": ("⚑", "蓝旗", "info"),
    "flag-dark-blue": ("⚑", "深蓝旗", "info"),
    "flag-purple": ("⚑", "紫旗", "other"),
    "flag-gray": ("⚑", "灰旗", "other"),
    "star-red": ("★", "红星", "exclam"),
    "star-orange": ("★", "橙星", "p2"),
    "star-yellow": ("★", "黄星", "p3"),
    "star-green": ("★", "绿星", "ok"),
    "star-blue": ("★", "蓝星", "info"),
    "star-purple": ("★", "紫星", "other"),
    "tag-red": ("●", "红标", "exclam"),
    "tag-orange": ("●", "橙标", "p2"),
    "tag-yellow": ("●", "黄标", "p3"),
    "tag-green": ("●", "绿标", "ok"),
    "tag-blue": ("●", "蓝标", "info"),
    "tag-purple": ("●", "紫标", "other"),
    "task-start": ("◔", "待测", "info"),
    "task-quarter": ("◔", "1/4", "info"),
    "task-half": ("◑", "1/2", "info"),
    "task-3oct": ("◑", "3/8", "info"),
    "task-5oct": ("◕", "5/8", "info"),
    "task-3quar": ("◕", "3/4", "info"),
    "task-7oct": ("◕", "7/8", "info"),
    "task-done": ("✓", "已通过", "ok"),
    "task-pause": ("⏸", "阻塞", "p2"),
}


def _guess_mime(filename: str) -> str:
    ext = Path(filename).suffix.lower()
    mapping = {
        ".png": "image/png",
        ".jpg": "image/jpeg",
        ".jpeg": "image/jpeg",
        ".gif": "image/gif",
        ".webp": "image/webp",
        ".svg": "image/svg+xml",
        ".bmp": "image/bmp",
    }
    return mapping.get(ext) or mimetypes.guess_type(filename)[0] or "image/png"


def _resolve_image_data_uri(node: Dict[str, Any], extras: Dict[str, bytes]) -> str:
    img = node.get("image")
    if not isinstance(img, dict):
        return ""
    src = str(img.get("src", "")).strip()
    if not src:
        return ""
    if src.startswith("data:") or src.startswith("http://") or src.startswith("https://"):
        return src
    res_key = src[4:] if src.startswith("xap:") else src
    raw = extras.get(res_key) or extras.get(res_key.lstrip("/"))
    if not raw and not res_key.startswith("attachments/"):
        raw = extras.get("attachments/" + res_key.lstrip("/"))
    if not raw and not res_key.startswith("resources/"):
        raw = extras.get("resources/" + res_key.lstrip("/"))
    if not raw:
        return ""
    mime = _guess_mime(res_key)
    b64 = base64.b64encode(raw).decode("ascii")
    return f"data:{mime};base64,{b64}"


def _extract_markers(node: Dict[str, Any]) -> Tuple[List[str], List[Dict[str, str]]]:
    priorities: List[str] = []
    other_markers: List[Dict[str, str]] = []
    for m in node.get("markers", []) or []:
        if not isinstance(m, dict):
            continue
        mid = str(m.get("markerId", "")).strip()
        if not mid:
            continue
        if mid.startswith("priority-"):
            priorities.append(f"P{mid[9:]}")
        elif mid in MARKER_META:
            icon, text, cls = MARKER_META[mid]
            other_markers.append({"id": mid, "icon": icon, "text": text, "cls": cls})
        else:
            other_markers.append({"id": mid, "icon": "•", "text": mid, "cls": "other"})
    return priorities, other_markers


def _extract_summaries(node: Dict[str, Any]) -> List[Dict[str, Any]]:
    raw_sums = node.get("summaries") or []
    sum_topics = (node.get("children") or {}).get("summary") or []
    by_id = {t.get("id"): t for t in sum_topics if isinstance(t, dict) and t.get("id")}
    out: List[Dict[str, Any]] = []
    for s in raw_sums:
        if not isinstance(s, dict):
            continue
        topic = by_id.get(s.get("topicId"))
        if not topic:
            continue
        rng = str(s.get("range", "")).strip("() ")
        parts = [p.strip() for p in rng.split(",") if p.strip().isdigit()]
        start = int(parts[0]) if len(parts) >= 1 else 0
        end = int(parts[1]) if len(parts) >= 2 else start
        title = str(topic.get("title", "")).strip()
        if title:
            out.append({"start": start, "end": end, "title": title})
    return out


def _simplify_node(
    node: Dict[str, Any],
    extras: Dict[str, bytes],
    stats: Dict[str, int],
    seq: List[int],
) -> Dict[str, Any]:
    seq[0] += 1
    nid = f"n{seq[0]}"
    stats["total"] += 1

    title = str(node.get("title", "") or "")
    if not title and isinstance(node.get("attributedTitle"), list):
        title = "".join(str(x.get("text", "")) for x in node["attributedTitle"] if isinstance(x, dict))

    prios, markers = _extract_markers(node)
    for p in prios:
        if p in ("P1", "P2", "P3"):
            stats[p] = stats.get(p, 0) + 1
    if any(m["id"] in ("symbol-exclam", "symbol-attention") for m in markers):
        stats["exclam"] += 1
    if any(m["id"] == "symbol-wrong" for m in markers):
        stats["failed"] += 1
    if any(m["id"] == "symbol-question" for m in markers):
        stats["question"] += 1

    note = get_note(node)
    if note:
        stats["notes"] += 1

    img_uri = _resolve_image_data_uri(node, extras)
    if img_uri:
        stats["images"] += 1

    summaries = _extract_summaries(node)
    if summaries:
        stats["summaries"] += len(summaries)

    children = [
        _simplify_node(c, extras, stats, seq)
        for c in get_attached(node)
        if isinstance(c, dict)
    ]
    if not children:
        stats["leaves"] += 1

    obj: Dict[str, Any] = {
        "id": nid,
        "t": title,
    }
    if prios:
        obj["p"] = prios
    if markers:
        obj["m"] = markers
    ts = get_task_status(node)
    if ts:
        obj["s"] = ts
    lbs = get_labels(node)
    if lbs:
        obj["l"] = lbs
    if note:
        obj["n"] = note
    href = get_href(node)
    if href:
        obj["h"] = href
    if img_uri:
        obj["img"] = img_uri
    if summaries:
        obj["sum"] = summaries
    if children:
        obj["c"] = children
    return obj


HTML_TEMPLATE = r"""<!DOCTYPE html>
<html lang="zh-CN">
<head>
<meta charset="UTF-8">
<meta name="viewport" content="width=device-width, initial-scale=1.0">
<title>__TITLE__ - Xmind 交互导图</title>
<style>
  :root {
    --bg: #f6f8fb;
    --canvas-bg: #ffffff;
    --canvas-dot: rgba(148, 163, 184, 0.22);
    --card: #ffffff;
    --toolbar-bg: rgba(255, 255, 255, 0.96);
    --hud-bg: rgba(255, 255, 255, 0.94);
    --fg: #181c25;
    --fg-2: #334155;
    --muted: #64748b;
    --border: #e2e8f0;
    --accent: #2563eb;
    --accent-soft: #eff6ff;
    --hit: #fef08a;
    --sum-bg: #fffbeb;
    --sum-border: #f59e0b;
    --root-bg: #1e293b;
    --root-fg: #ffffff;
    --hover: rgba(37, 99, 235, 0.06);
    --shadow-sm: 0 1px 3px rgba(15, 23, 42, 0.06);
    --shadow-md: 0 6px 22px rgba(15, 23, 42, 0.10);
  }
  body.dark {
    --bg: #0f131a;
    --canvas-bg: #131822;
    --canvas-dot: rgba(148, 163, 184, 0.12);
    --card: #1a202c;
    --toolbar-bg: rgba(22, 27, 37, 0.96);
    --hud-bg: rgba(26, 32, 44, 0.94);
    --fg: #edf2fa;
    --fg-2: #cbd5e1;
    --muted: #94a3b8;
    --border: #2a3345;
    --accent: #60a5fa;
    --accent-soft: rgba(96, 165, 250, 0.16);
    --hit: #854d0e;
    --sum-bg: #29200e;
    --sum-border: #d97706;
    --root-bg: #2563eb;
    --root-fg: #ffffff;
    --hover: rgba(96, 165, 250, 0.10);
    --shadow-sm: 0 1px 4px rgba(0, 0, 0, 0.25);
    --shadow-md: 0 8px 28px rgba(0, 0, 0, 0.40);
  }

  * { box-sizing: border-box; margin: 0; padding: 0; }
  html, body {
    width: 100%; height: 100%; overflow: hidden;
    font-family: "Microsoft YaHei UI", "PingFang SC", -apple-system, BlinkMacSystemFont, "Segoe UI", sans-serif;
    background: var(--bg); color: var(--fg);
    -webkit-font-smoothing: antialiased;
  }
  body { display: flex; flex-direction: column; }

  /* Slim single-row toolbar */
  header.topbar {
    min-height: 40px; padding: 5px 12px;
    background: var(--toolbar-bg); border-bottom: 1px solid var(--border);
    display: flex; align-items: center; gap: 6px; flex-wrap: nowrap;
    overflow-x: auto; scrollbar-width: none; flex-shrink: 0; z-index: 40;
  }
  header.topbar::-webkit-scrollbar { display: none; }
  body.embed .standalone-only { display: none !important; }
  .doc-title {
    font-size: 13.5px; font-weight: 700; white-space: nowrap;
    max-width: 220px; overflow: hidden; text-overflow: ellipsis; margin-right: 4px;
  }
  .search-wrap {
    position: relative; display: inline-flex; align-items: center; flex-shrink: 0;
  }
  #search {
    width: 176px; height: 28px; padding: 0 26px 0 9px;
    border: 1px solid var(--border); border-radius: 7px;
    background: var(--card); color: var(--fg); font-size: 12px; outline: none;
  }
  #search:focus { border-color: var(--accent); width: 210px; transition: width 0.15s; }
  #clearSearch {
    position: absolute; right: 5px; border: none; background: transparent;
    color: var(--muted); cursor: pointer; font-size: 12px; display: none; padding: 2px 4px;
  }
  #clearSearch.show { display: inline-block; }

  .pill-group { display: inline-flex; align-items: center; gap: 4px; flex-shrink: 0; }
  .sep { width: 1px; height: 18px; background: var(--border); margin: 0 2px; flex-shrink: 0; }
  .spacer { flex: 1; min-width: 8px; }

  button.tbtn {
    height: 27px; padding: 0 9px; border: 1px solid var(--border); border-radius: 7px;
    background: var(--card); color: var(--fg-2); font-size: 11.5px; font-weight: 500;
    cursor: pointer; white-space: nowrap; display: inline-flex; align-items: center; gap: 4px;
    transition: background 0.12s, border-color 0.12s, color 0.12s;
  }
  button.tbtn:hover { border-color: var(--accent); color: var(--accent); }
  button.tbtn.active { background: var(--accent); color: #fff; border-color: var(--accent); font-weight: 600; }
  button.tbtn.pill { border-radius: 999px; height: 25px; padding: 0 9px; }

  .view-seg {
    display: inline-flex; background: var(--bg); border: 1px solid var(--border);
    border-radius: 8px; padding: 2px; gap: 2px; flex-shrink: 0;
  }
  .view-seg button {
    height: 24px; padding: 0 9px; border: none; border-radius: 6px;
    background: transparent; color: var(--muted); font-size: 11.5px; font-weight: 500;
    cursor: pointer; white-space: nowrap;
  }
  .view-seg button:hover { color: var(--fg); }
  .view-seg button.active {
    background: var(--card); color: var(--fg); font-weight: 700;
    box-shadow: var(--shadow-sm);
  }

  /* Main body */
  .workspace { flex: 1; display: flex; min-height: 0; position: relative; }

  /* Collapsible TOC sidebar (works in ALL views!) */
  aside#toc {
    width: 242px; flex-shrink: 0; background: var(--card);
    border-right: 1px solid var(--border); overflow-y: auto;
    padding: 10px 8px 24px; display: flex; flex-direction: column; gap: 2px; z-index: 25;
  }
  body.hide-toc aside#toc { display: none; }
  .toc-head {
    font-size: 11px; font-weight: 700; color: var(--muted); padding: 2px 8px 8px;
    display: flex; align-items: center; justify-content: space-between;
  }
  .toc-item {
    display: flex; align-items: center; gap: 6px; padding: 5px 8px; border-radius: 6px;
    cursor: pointer; font-size: 12px; color: var(--fg-2); text-decoration: none;
  }
  .toc-item:hover { background: var(--hover); color: var(--accent); }
  .toc-item.lvl-0 { font-weight: 700; color: var(--fg); background: var(--bg); margin-bottom: 4px; }
  .toc-item.lvl-2 { padding-left: 20px; font-size: 11.5px; color: var(--muted); }
  .toc-dot { width: 7px; height: 7px; border-radius: 50%; flex-shrink: 0; }
  .toc-txt { flex: 1; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
  .toc-cnt { font-size: 10.5px; color: var(--muted); background: var(--bg); padding: 0 5px; border-radius: 99px; }

  /* ================= INFINITE CANVAS (Logic & Mindmap Views) ================= */
  #canvas-viewport {
    flex: 1; position: relative; overflow: hidden; display: none;
    background-color: var(--canvas-bg);
    background-image: radial-gradient(var(--canvas-dot) 1px, transparent 1px);
    background-size: 24px 24px;
    cursor: grab; user-select: none;
  }
  #canvas-viewport.grabbing { cursor: grabbing; }
  body.mode-logic #canvas-viewport, body.mode-mindmap #canvas-viewport { display: block; }

  #canvas-stage {
    position: absolute; left: 0; top: 0; transform-origin: 0 0; will-change: transform;
  }
  svg#edges-svg {
    position: absolute; left: 0; top: 0; overflow: visible; pointer-events: none;
  }
  #nodes-layer { position: absolute; left: 0; top: 0; }

  /* Mindmap / Logic nodes */
  .mm-node {
    position: absolute; box-sizing: border-box; cursor: default;
    user-select: text; width: max-content;
  }
  .mm-node.lvl-0 {
    background: var(--root-bg); color: var(--root-fg);
    border-radius: 10px; padding: 11px 20px; font-size: 16px; font-weight: 700;
    box-shadow: var(--shadow-md); line-height: 1.42; max-width: 320px;
  }
  .mm-node.lvl-1 {
    border-radius: 8px; padding: 8px 16px; font-size: 14px; font-weight: 700;
    border: 1.8px solid var(--bc); background: var(--bc-soft); color: var(--fg);
    line-height: 1.42; max-width: 320px; box-shadow: var(--shadow-sm);
  }
  /* Level 2+: 1:1 Xmind Borderless Underline Node! */
  .mm-node.lvl-deep {
    padding: 4px 8px 7px 6px; font-size: 13px; font-weight: 400; color: var(--fg);
    line-height: 1.5; max-width: 360px; background: transparent;
  }
  .mm-node.lvl-deep:hover { background: var(--hover); border-radius: 5px 5px 0 0; }
  .mm-node.hit-node { background: var(--hit) !important; border-radius: 5px; }
  .mm-node.flash-node { outline: 2.5px solid var(--accent); outline-offset: 2px; border-radius: 6px; }
  .mm-node.dim-node { opacity: 0.24; }

  .mm-row { display: flex; align-items: flex-start; gap: 5px; flex-wrap: nowrap; }
  .mm-text { word-break: break-word; white-space: pre-wrap; flex: 1; min-width: 0; }
  .mm-badges { display: inline-flex; align-items: center; gap: 4px; flex-shrink: 0; margin-top: 2px; }

  /* Crisp circular Xmind-style markers (matches screenshot's red '!' icon!) */
  .mk-ico {
    display: inline-flex; align-items: center; justify-content: center;
    width: 17px; height: 17px; border-radius: 50%; font-size: 11px; font-weight: 800;
    flex-shrink: 0; line-height: 1;
  }
  .mk-exclam { background: #ef4444; color: #fff; }
  .mk-warn { background: #dc2626; color: #fff; }
  .mk-question { background: #8b5cf6; color: #fff; }
  .mk-ok { background: #10b981; color: #fff; }
  .mk-info { background: #3b82f6; color: #fff; }
  .mk-p2 { background: #f97316; color: #fff; }
  .mk-p3 { background: #eab308; color: #fff; }
  .mk-other { background: #64748b; color: #fff; }

  .prio-chip {
    display: inline-flex; align-items: center; justify-content: center;
    padding: 0 5px; height: 17px; border-radius: 4px; font-size: 10.5px; font-weight: 700; flex-shrink: 0;
  }
  .p-P1 { background: #fee2e2; color: #b91c1c; }
  .p-P2 { background: #ffedd5; color: #c2410c; }
  .p-P3 { background: #fef9c3; color: #a16207; }
  .p-other { background: #e2e8f0; color: #475569; }
  body.dark .p-P1 { background: #450a0a; color: #fca5a5; }
  body.dark .p-P2 { background: #431407; color: #fdba74; }
  body.dark .p-P3 { background: #422006; color: #fde047; }

  .tag-chip {
    font-size: 10.5px; padding: 0 5px; border-radius: 4px;
    background: var(--accent-soft); color: var(--accent); font-weight: 600;
    display: inline-block; margin-top: 3px; margin-right: 4px;
  }
  .mm-note {
    margin-top: 4px; font-size: 11.5px; color: var(--muted);
    border-left: 2.5px solid var(--bc, var(--accent)); padding: 2px 7px;
    background: var(--bg); border-radius: 0 4px 4px 0; max-width: 330px;
    white-space: pre-wrap; word-break: break-word;
  }
  .mm-thumb {
    display: block; max-width: 220px; max-height: 132px; min-height: 64px; border-radius: 6px;
    border: 1px solid var(--border); margin-top: 6px; cursor: zoom-in;
    background: #fff; box-shadow: var(--shadow-sm); object-fit: contain;
  }
  .mm-thumb:hover { border-color: var(--accent); }

  /* Smart URL chip & JSON quick action button */
  .url-chip {
    display: inline-flex; align-items: center; gap: 4px;
    padding: 2px 8px; border-radius: 99px; font-size: 11.5px; font-weight: 600;
    background: var(--accent-soft); color: var(--accent); text-decoration: none;
    border: 1px solid rgba(37, 99, 235, 0.22); max-width: 280px;
    overflow: hidden; text-overflow: ellipsis; white-space: nowrap;
  }
  .url-chip:hover { background: var(--accent); color: #fff; }
  .json-btn {
    display: inline-flex; align-items: center; gap: 3px;
    margin-top: 4px; padding: 1px 7px; border-radius: 5px;
    border: 1px solid var(--border); background: var(--card); color: var(--accent);
    font-size: 11px; font-weight: 600; cursor: pointer;
  }
  .json-btn:hover { background: var(--accent); color: #fff; border-color: var(--accent); }

  /* Collapse/Expand circle button on branch tip */
  .fold-dot {
    position: absolute; width: 18px; height: 18px; border-radius: 99px;
    border: 1.5px solid var(--bc); background: var(--canvas-bg); color: var(--bc);
    font-size: 10px; font-weight: 700; display: flex; align-items: center; justify-content: center;
    cursor: pointer; z-index: 8; transform: translate(-50%, -50%);
    transition: transform 0.12s, background 0.12s, opacity 0.12s;
    padding: 0 4px; min-width: 18px; width: auto;
  }
  .fold-dot.expanded { opacity: 0.18; width: 14px; min-width: 14px; height: 14px; font-size: 10px; }
  .fold-dot.expanded:hover, .mm-node:hover + .fold-dot.expanded { opacity: 1; transform: translate(-50%, -50%) scale(1.15); }
  .fold-dot.collapsed { background: var(--bc); color: #fff; opacity: 1; box-shadow: var(--shadow-sm); }
  .fold-dot:hover { transform: translate(-50%, -50%) scale(1.12); }

  /* Summary label on canvas */
  .mm-summary {
    position: absolute; padding: 5px 10px; border-radius: 7px;
    background: var(--sum-bg); border: 1.5px solid var(--sum-border);
    color: var(--fg); font-size: 12px; font-weight: 600; width: max-content; max-width: 260px;
    box-shadow: var(--shadow-sm); z-index: 6; line-height: 1.4;
  }

  /* Floating bottom HUDs (Xmind-style) */
  .hud-bar {
    position: absolute; bottom: 14px; z-index: 30;
    background: var(--hud-bg); border: 1px solid var(--border); border-radius: 10px;
    box-shadow: var(--shadow-md); padding: 4px 8px;
    display: flex; align-items: center; gap: 6px; backdrop-filter: blur(8px);
    font-size: 12px; color: var(--fg-2);
  }
  #sheet-hud { left: 14px; }
  #zoom-hud { right: 14px; }
  .hud-btn {
    height: 25px; padding: 0 8px; border: none; border-radius: 6px;
    background: transparent; color: var(--fg-2); font-size: 12px; font-weight: 500;
    cursor: pointer; white-space: nowrap;
  }
  .hud-btn:hover { background: var(--hover); color: var(--accent); }
  .hud-btn.active { background: var(--accent-soft); color: var(--accent); font-weight: 700; }
  .hud-stat { color: var(--muted); font-size: 11.5px; padding: 0 4px; }

  /* ================= TREE & OUTLINE SCROLLABLE VIEWS ================= */
  #list-viewport {
    flex: 1; overflow-y: auto; padding: 14px 20px 60px; display: none;
    background: var(--bg);
  }
  body.mode-tree #list-viewport, body.mode-outline #list-viewport { display: block; }
  .sheet-card {
    max-width: 1120px; margin: 0 auto 18px; background: var(--card);
    border: 1px solid var(--border); border-radius: 12px; padding: 16px 20px;
    box-shadow: var(--shadow-sm);
  }
  ul.otree { list-style: none; padding-left: 20px; margin: 2px 0; border-left: 1.5px solid var(--border); }
  ul.otree.root { border-left: none; padding-left: 0; }
  body.mode-tree ul.otree { padding-left: 16px; border-left: 2px solid var(--bc-line, var(--border)); }
  li.onode { margin: 2px 0; }
  .orow {
    display: flex; align-items: flex-start; gap: 6px; padding: 4px 8px;
    border-radius: 7px; cursor: pointer; line-height: 1.5; font-size: 13.5px;
  }
  .orow:hover { background: var(--hover); }
  .orow.d0 { font-size: 16px; font-weight: 700; border-bottom: 1px solid var(--border); padding-bottom: 8px; margin-bottom: 8px; }
  .orow.d1 { font-size: 14.5px; font-weight: 700; margin-top: 6px; }
  .orow.d2 { font-size: 13.5px; font-weight: 600; }
  .orow.flash-node { outline: 2px solid var(--accent); background: var(--accent-soft); }
  .otog { width: 16px; text-align: center; color: var(--muted); flex-shrink: 0; font-size: 11px; margin-top: 3px; }
  .ocnt { margin-left: auto; font-size: 11px; color: var(--muted); background: var(--bg); padding: 0 7px; border-radius: 99px; flex-shrink: 0; }
  .onode.collapsed > ul.otree { display: none; }
  .onote { margin: 3px 0 5px 28px; font-size: 12px; color: var(--muted); border-left: 3px solid var(--accent); background: var(--bg); padding: 5px 10px; border-radius: 0 6px 6px 0; white-space: pre-wrap; }
  .oimg { margin: 5px 0 7px 28px; }
  .oimg img { max-width: min(500px, 95%); max-height: 300px; border-radius: 8px; border: 1px solid var(--border); cursor: zoom-in; background: #fff; padding: 3px; }
  .osum { margin: 5px 0 7px 24px; padding: 7px 12px; border-radius: 8px; background: var(--sum-bg); border-left: 4px solid var(--sum-border); font-size: 12.5px; }
  mark { background: var(--hit); color: inherit; border-radius: 3px; padding: 0 2px; }
  .empty-state { text-align: center; padding: 60px 20px; color: var(--muted); font-size: 14px; }

  /* Lightbox & JSON Modal */
  .modal-bg {
    position: fixed; inset: 0; z-index: 120; background: rgba(15, 23, 42, 0.82);
    display: none; align-items: center; justify-content: center; padding: 24px;
  }
  .modal-bg.open { display: flex; }
  #lightbox { cursor: zoom-out; }
  #lightbox img { max-width: 95vw; max-height: 90vh; border-radius: 8px; background: #fff; box-shadow: 0 12px 40px rgba(0,0,0,0.5); }
  #lightbox .lb-cap { position: fixed; bottom: 16px; left: 50%; transform: translateX(-50%); color: #f8fafc; background: rgba(0,0,0,0.65); padding: 4px 14px; border-radius: 99px; font-size: 12.5px; }

  .json-card {
    width: min(760px, 92vw); max-height: 82vh; background: var(--card); color: var(--fg);
    border: 1px solid var(--border); border-radius: 12px; display: flex; flex-direction: column;
    overflow: hidden; box-shadow: 0 20px 50px rgba(0,0,0,0.45);
  }
  .json-head {
    padding: 10px 14px; border-bottom: 1px solid var(--border);
    display: flex; align-items: center; justify-content: space-between; gap: 8px;
  }
  .json-head h3 { font-size: 13.5px; font-weight: 700; }
  .json-pre {
    flex: 1; overflow: auto; padding: 14px 16px; margin: 0;
    font-family: Consolas, "JetBrains Mono", monospace; font-size: 12.5px; line-height: 1.55;
    background: var(--bg); color: var(--fg); white-space: pre;
  }
  .jk { color: #2563eb; } body.dark .jk { color: #93c5fd; }
  .js { color: #15803d; } body.dark .js { color: #86efac; }
  .jn { color: #b45309; } body.dark .jn { color: #fcd34d; }
  .jb { color: #7c3aed; } body.dark .jb { color: #c4b5fd; }

  /* Off-screen DOM measurer for pixel-accurate layout */
  #measure-box { position: fixed; left: -99999px; top: 0; width: 1200px; visibility: hidden; pointer-events: none; }
</style>
</head>
<body class="mode-logic hide-toc">
<header class="topbar">
  <button class="tbtn" id="toggleToc" title="展开/收起目录导航">≡ 目录</button>
  <span class="doc-title standalone-only">__TITLE__</span>
  <div class="search-wrap">
    <input id="search" type="search" placeholder="搜索节点 / 备注 / 标签…">
    <button id="clearSearch" title="清空">✕</button>
  </div>
  <div class="pill-group" id="filterPills"></div>
  <div class="sep"></div>
  <div class="pill-group">
    <button class="tbtn pill depth-btn" data-depth="2">2层</button>
    <button class="tbtn pill depth-btn active" data-depth="3">3层</button>
    <button class="tbtn pill depth-btn" data-depth="4">4层</button>
    <button class="tbtn pill depth-btn" data-depth="99">全部</button>
  </div>
  <div class="spacer"></div>
  <div class="view-seg" id="viewSeg">
    <button data-mode="logic" class="active" title="Xmind 原版向右逻辑图（无框下划线 + 平滑曲线）">向右逻辑图</button>
    <button data-mode="mindmap" title="中心居中、左右均衡展开">左右导图</button>
    <button data-mode="tree" title="纵向紧凑缩进目录树">树状目录</button>
    <button data-mode="outline" title="文档大纲与检索视图">大纲</button>
  </div>
  <button class="tbtn standalone-only" id="toggleTheme" title="切换浅色/深色">🌙</button>
</header>

<div class="workspace">
  <aside id="toc"></aside>

  <div id="canvas-viewport">
    <div id="canvas-stage">
      <svg id="edges-svg"></svg>
      <div id="nodes-layer"></div>
    </div>
    <div class="hud-bar" id="sheet-hud"></div>
    <div class="hud-bar" id="zoom-hud">
      <span class="hud-stat" id="hudStats">主题: 0</span>
      <div class="sep"></div>
      <button class="hud-btn" id="zoomOut" title="缩小">－</button>
      <button class="hud-btn" id="zoomReset" title="重置为 100%">100%</button>
      <button class="hud-btn" id="zoomIn" title="放大">＋</button>
      <button class="hud-btn" id="fitBtn" title="自适应全览 (快捷键 0)">适应屏幕</button>
      <button class="hud-btn" id="centerBtn" title="居中定位根节点">居中</button>
    </div>
  </div>

  <main id="list-viewport"></main>
</div>

<div id="lightbox" class="modal-bg">
  <img id="lbImg" src="" alt="">
  <div class="lb-cap" id="lbCap"></div>
</div>

<div id="jsonModal" class="modal-bg">
  <div class="json-card">
    <div class="json-head">
      <h3 id="jsonModalTitle">JSON 云控配置美化预览</h3>
      <div style="display:flex;gap:6px;">
        <button class="tbtn" id="jsonCopyPretty">复制美化 JSON</button>
        <button class="tbtn" id="jsonCopyMin">复制压缩</button>
        <button class="tbtn active" id="jsonOpenApp">在 LogLens JSON 编辑器打开</button>
        <button class="tbtn" id="jsonClose">关闭</button>
      </div>
    </div>
    <pre class="json-pre" id="jsonPre"></pre>
  </div>
</div>

<div id="measure-box"></div>

<script>
const SHEETS = __DATA__;
const STATS = __STATS__;
const EMBED_MODE = __EMBED__;
const PALETTE = [
  "#df4e4e", "#2563eb", "#0d9488", "#d97706",
  "#7c3aed", "#0284c7", "#db2777", "#ea580c"
];

let currentMode = "logic"; // logic | mindmap | tree | outline
let activeSheet = 0;
let activeFilter = "ALL";
let defaultExpandDepth = 3;
const foldState = new Map(); // nid -> boolean (true = collapsed)

// Infinite canvas transform state
let tx = 60, ty = 60, zoom = 1;
let lastLayoutBounds = { minX: 0, minY: 0, maxX: 800, maxY: 600, rootX: 60, rootY: 300 };
let hasUserPanned = false;

if (EMBED_MODE) document.body.classList.add("embed");

function escHtml(s) {
  return String(s || "").replace(/[&<>"']/g, c => ({"&":"&amp;","<":"&lt;",">":"&gt;","\"":"&quot;","'":"&#39;"}[c]));
}

function hexAlpha(hex, alpha) {
  const c = hex.replace("#", "");
  const r = parseInt(c.slice(0, 2), 16), g = parseInt(c.slice(2, 4), 16), b = parseInt(c.slice(4, 6), 16);
  return `rgba(${r},${g},${b},${alpha})`;
}

function highlightHtml(text, q) {
  const safe = escHtml(text);
  if (!q) return safe;
  const escapedQ = q.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");
  return safe.replace(new RegExp(escapedQ, "gi"), m => `<mark>${m}</mark>`);
}

function parseSmartUrl(text) {
  const s = (text || "").trim();
  if (!/^https?:\/\/\S+$/i.test(s)) return null;
  try {
    const u = new URL(s);
    const h = u.hostname.toLowerCase();
    if (h.includes("alidocs.dingtalk.com") || h.includes("dingtalk.com")) return { label: "🔗 钉钉文档", url: s };
    if (h.includes("lanhuapp.com")) return { label: "🔗 蓝湖设计稿", url: s };
    if (h.includes("feishu.cn") || h.includes("larkoffice.com")) return { label: "🔗 飞书文档", url: s };
    if (h.includes("yuque.com")) return { label: "🔗 语雀文档", url: s };
    if (h.includes("figma.com")) return { label: "🔗 Figma 设计稿", url: s };
    if (h.includes("docs.google.com")) return { label: "🔗 Google 文档", url: s };
    return { label: "🔗 " + u.hostname + (u.pathname.length > 1 ? u.pathname.slice(0, 18) + (u.pathname.length > 18 ? "…" : "") : ""), url: s };
  } catch (e) {
    return { label: "🔗 外部链接", url: s };
  }
}

function extractJsonText(text) {
  const s = (text || "").trim();
  if (s.length < 8) return null;
  const firstObj = s.indexOf("{"), lastObj = s.lastIndexOf("}");
  const firstArr = s.indexOf("["), lastArr = s.lastIndexOf("]");
  let cand = "";
  if (firstObj >= 0 && lastObj > firstObj && (firstArr < 0 || firstObj < firstArr)) {
    cand = s.slice(firstObj, lastObj + 1);
  } else if (firstArr >= 0 && lastArr > firstArr) {
    cand = s.slice(firstArr, lastArr + 1);
  }
  if (!cand || cand.length < 6) return null;
  try {
    const parsed = JSON.parse(cand);
    if (parsed && typeof parsed === "object") return { raw: cand, obj: parsed };
  } catch (e) {}
  return null;
}

function countLeaves(n) {
  if (!n.c || !n.c.length) return 1;
  let k = 0;
  for (const ch of n.c) k += countLeaves(ch);
  return k;
}
function countDescendants(n) {
  if (!n.c || !n.c.length) return 0;
  let k = 0;
  for (const ch of n.c) k += 1 + countDescendants(ch);
  return k;
}

function isCollapsed(node, depth, forceExpand) {
  if (!node.c || !node.c.length) return false;
  if (forceExpand) return false;
  if (foldState.has(node.id)) return foldState.get(node.id);
  return depth >= defaultExpandDepth;
}

function nodeSelfMatches(n, q) {
  let okFilter = true;
  if (activeFilter === "P1" || activeFilter === "P2" || activeFilter === "P3") {
    okFilter = (n.p || []).includes(activeFilter);
  } else if (activeFilter === "EXCLAM") {
    okFilter = (n.m || []).some(x => x.id === "symbol-exclam" || x.id === "symbol-attention");
  } else if (activeFilter === "FAILED") {
    okFilter = (n.m || []).some(x => x.id === "symbol-wrong" || x.id === "flag-red");
  } else if (activeFilter === "QUESTION") {
    okFilter = (n.m || []).some(x => x.id === "symbol-question");
  } else if (activeFilter === "IMAGE") {
    okFilter = !!n.img;
  } else if (activeFilter === "NOTE") {
    okFilter = !!n.n;
  } else if (activeFilter === "SUMMARY") {
    okFilter = !!(n.sum && n.sum.length);
  }
  let okQ = true;
  if (q) {
    const hay = [n.t, n.n, (n.l || []).join(" "), (n.sum || []).map(x => x.title).join(" "), n.h].join(" ").toLowerCase();
    okQ = hay.includes(q);
  }
  return okFilter && okQ;
}

function collectMatchedIds(node, q, out) {
  let sub = false;
  for (const c of (node.c || [])) {
    if (collectMatchedIds(c, q, out)) sub = true;
  }
  const self = nodeSelfMatches(node, q);
  if (self) out.self.add(node.id);
  if (self || sub) {
    out.keep.add(node.id);
    return true;
  }
  return false;
}

function openLightbox(src, cap) {
  document.getElementById("lbImg").src = src;
  document.getElementById("lbCap").textContent = cap || "";
  document.getElementById("lightbox").classList.add("open");
}

let activeJsonObj = null;
function syntaxHighlightJson(pretty) {
  return escHtml(pretty).replace(
    /(&quot;(?:\\u[a-zA-Z0-9]{4}|\\[^u]|[^\\&])*?&quot;(\s*:)?|\b(true|false|null)\b|-?\d+(?:\.\d*)?(?:[eE][+\-]?\d+)?)/g,
    match => {
      let cls = "jn";
      if (/^&quot;/.test(match)) cls = /:$/.test(match) ? "jk" : "js";
      else if (/true|false|null/.test(match)) cls = "jb";
      return `<span class="${cls}">${match}</span>`;
    }
  );
}
function openJsonModal(title, obj) {
  activeJsonObj = obj;
  document.getElementById("jsonModalTitle").textContent = "JSON 配置美化预览";
  document.getElementById("jsonPre").innerHTML = syntaxHighlightJson(JSON.stringify(obj, null, 2));
  document.getElementById("jsonModal").classList.add("open");
}

function buildNodeInnerHtml(n, q) {
  let badges = "";
  if (n.s === "done") badges += `<span class="mk-ico mk-ok" title="已完成">✓</span>`;
  else if (n.s === "todo") badges += `<span class="mk-ico mk-info" title="待办">○</span>`;
  for (const p of (n.p || [])) {
    const cls = (p === "P1" || p === "P2" || p === "P3") ? `p-${p}` : "p-other";
    badges += `<span class="prio-chip ${cls}">${escHtml(p)}</span>`;
  }
  for (const mk of (n.m || [])) {
    badges += `<span class="mk-ico mk-${escHtml(mk.cls)}" title="${escHtml(mk.text)}">${escHtml(mk.icon)}</span>`;
  }

  const smartUrl = parseSmartUrl(n.t);
  let mainHtml = "";
  if (smartUrl) {
    mainHtml = `<a class="url-chip" href="${escHtml(smartUrl.url)}" target="_blank" title="${escHtml(smartUrl.url)}">${escHtml(smartUrl.label)}</a>`;
  } else {
    mainHtml = `<span class="mm-text">${highlightHtml(n.t || "(无标题)", q)}</span>`;
  }
  if (n.h) {
    const hInfo = parseSmartUrl(n.h) || { label: "🔗 链接", url: n.h };
    mainHtml += ` <a class="url-chip" href="${escHtml(n.h)}" target="_blank" title="${escHtml(n.h)}">${escHtml(hInfo.label)}</a>`;
  }

  let html = `<div class="mm-row">${badges ? `<span class="mm-badges">${badges}</span>` : ""}${mainHtml}</div>`;

  if (n.l && n.l.length) {
    html += `<div>` + n.l.map(x => `<span class="tag-chip">#${highlightHtml(x, q)}</span>`).join("") + `</div>`;
  }
  const jInfo = extractJsonText(n.t);
  if (jInfo) {
    html += `<div><button class="json-btn" data-json="1">{ } 美化查看 JSON</button></div>`;
  }
  if (n.n) {
    html += `<div class="mm-note">${highlightHtml(n.n, q)}</div>`;
  }
  if (n.img) {
    html += `<img class="mm-thumb" src="${n.img}" alt="内嵌截图" title="点击灯箱放大">`;
  }
  return html;
}

/* ==================== INFINITE CANVAS ENGINE (Logic & Mindmap) ==================== */

const GAP_X = 46;
const GAP_Y = 14;
const ROOT_GAP_X = 56;
const measureBox = document.getElementById("measure-box");

const imgDimCache = new Map();
let relayoutTimer = null;

function measureNodeSize(node, depth, color, q) {
  const el = document.createElement("div");
  el.className = "mm-node " + (depth === 0 ? "lvl-0" : (depth === 1 ? "lvl-1" : "lvl-deep"));
  el.style.position = "static";
  el.style.display = "inline-block";
  el.style.setProperty("--bc", color);
  el.style.setProperty("--bc-soft", hexAlpha(color, document.body.classList.contains("dark") ? 0.16 : 0.08));
  el.innerHTML = buildNodeInnerHtml(node, q);
  if (node.img) {
    const im = el.querySelector("img.mm-thumb");
    if (im) {
      const cached = imgDimCache.get(node.id);
      if (cached) {
        im.style.width = cached.w + "px";
        im.style.height = cached.h + "px";
      } else {
        im.style.width = "180px";
        im.style.height = "100px";
      }
    }
  }
  measureBox.innerHTML = "";
  measureBox.appendChild(el);
  const rect = el.getBoundingClientRect();
  return { w: Math.ceil(Math.max(48, rect.width + 2)), h: Math.ceil(Math.max(26, rect.height)) };
}

function buildLayoutTree(node, depth, dir, color, q, matchInfo, filtering) {
  const sz = measureNodeSize(node, depth, color, q);
  const folded = isCollapsed(node, depth, filtering);
  const item = {
    node, depth, dir, color,
    w: sz.w, h: sz.h,
    x: 0, y: 0,
    subH: sz.h,
    folded,
    children: [],
  };
  if (!folded && node.c && node.c.length) {
    for (let i = 0; i < node.c.length; i++) {
      const c = node.c[i];
      if (filtering && !matchInfo.keep.has(c.id)) continue;
      const cColor = depth === 0 ? PALETTE[i % PALETTE.length] : color;
      item.children.push(buildLayoutTree(c, depth + 1, dir, cColor, q, matchInfo, filtering));
    }
  }
  if (item.children.length) {
    let total = 0;
    for (let i = 0; i < item.children.length; i++) {
      total += item.children[i].subH;
      if (i > 0) total += GAP_Y;
    }
    item.subH = Math.max(item.h, total);
  }
  return item;
}

function placeSubtree(item, x, topY) {
  item.x = x;
  item.y = topY + (item.subH - item.h) / 2;
  if (!item.children.length) return;
  let total = 0;
  for (let i = 0; i < item.children.length; i++) {
    total += item.children[i].subH;
    if (i > 0) total += GAP_Y;
  }
  let curY = topY + (item.subH - total) / 2;
  const gap = item.depth === 0 ? ROOT_GAP_X : GAP_X;
  for (const ch of item.children) {
    const cx = item.dir > 0 ? (x + item.w + gap) : (x - gap - ch.w);
    placeSubtree(ch, cx, curY);
    curY += ch.subH + GAP_Y;
  }
}

function anchorRightY(it) {
  return it.depth <= 1 ? (it.y + it.h / 2) : (it.y + it.h);
}

function elbowPath(x1, y1, x2, y2, x3, dir) {
  const dy = y2 - y1;
  const absDy = Math.abs(dy);
  const trunkOffset = 18;
  const midX = x1 + dir * trunkOffset;
  if (absDy < 1.2) {
    return `M ${x1} ${y1} L ${x3} ${y2}`;
  }
  const sgn = dy > 0 ? 1 : -1;
  const r = Math.min(13, absDy / 2, trunkOffset - 2, Math.abs(x2 - midX) - 2);
  if (r <= 1) {
    return `M ${x1} ${y1} L ${midX} ${y1} L ${midX} ${y2} L ${x3} ${y2}`;
  }
  return (
    `M ${x1} ${y1} ` +
    `L ${midX - dir * r} ${y1} ` +
    `Q ${midX} ${y1}, ${midX} ${y1 + sgn * r} ` +
    `L ${midX} ${y2 - sgn * r} ` +
    `Q ${midX} ${y2}, ${midX + dir * r} ${y2} ` +
    `L ${x3} ${y2}`
  );
}

function renderCanvas(q, matchInfo, filtering) {
  const sheet = SHEETS[activeSheet] || SHEETS[0];
  if (!sheet) return;
  const root = sheet.root;
  const nodesLayer = document.getElementById("nodes-layer");
  const edgesSvg = document.getElementById("edges-svg");
  nodesLayer.innerHTML = "";
  edgesSvg.innerHTML = "";

  const isMindmap = currentMode === "mindmap";
  const rootSz = measureNodeSize(root, 0, "#2563eb", q);
  const rootItem = {
    node: root, depth: 0, dir: 1, color: "#2563eb",
    w: rootSz.w, h: rootSz.h, x: 0, y: 0, subH: rootSz.h,
    folded: false, children: [], leftChildren: [], rightChildren: [],
  };

  const visibleKids = (root.c || []).filter(c => !filtering || matchInfo.keep.has(c.id));
  if (isMindmap && visibleKids.length >= 2) {
    const splitAt = Math.ceil(visibleKids.length / 2);
    visibleKids.forEach((c, i) => {
      const col = PALETTE[i % PALETTE.length];
      if (i < splitAt) {
        rootItem.rightChildren.push(buildLayoutTree(c, 1, 1, col, q, matchInfo, filtering));
      } else {
        rootItem.leftChildren.push(buildLayoutTree(c, 1, -1, col, q, matchInfo, filtering));
      }
    });
    const sumH = arr => arr.reduce((acc, it, idx) => acc + it.subH + (idx ? GAP_Y : 0), 0);
    const rh = sumH(rootItem.rightChildren), lh = sumH(rootItem.leftChildren);
    const maxH = Math.max(rootItem.h, rh, lh);
    rootItem.x = 0;
    rootItem.y = (maxH - rootItem.h) / 2;
    let curY = (maxH - rh) / 2;
    for (const ch of rootItem.rightChildren) {
      placeSubtree(ch, rootItem.x + rootItem.w + ROOT_GAP_X, curY);
      curY += ch.subH + GAP_Y;
    }
    curY = (maxH - lh) / 2;
    for (const ch of rootItem.leftChildren) {
      placeSubtree(ch, rootItem.x - ROOT_GAP_X - ch.w, curY);
      curY += ch.subH + GAP_Y;
    }
    rootItem.children = [...rootItem.rightChildren, ...rootItem.leftChildren];
  } else {
    visibleKids.forEach((c, i) => {
      const col = PALETTE[i % PALETTE.length];
      rootItem.children.push(buildLayoutTree(c, 1, 1, col, q, matchInfo, filtering));
    });
    const totalH = rootItem.children.reduce((acc, it, idx) => acc + it.subH + (idx ? GAP_Y : 0), 0);
    rootItem.subH = Math.max(rootItem.h, totalH);
    placeSubtree(rootItem, 0, 0);
  }

  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  const svgPaths = [];
  const nodeFrag = document.createDocumentFragment();
  const isDark = document.body.classList.contains("dark");

  function emit(it) {
    minX = Math.min(minX, it.x);
    minY = Math.min(minY, it.y);
    maxX = Math.max(maxX, it.x + it.w);
    maxY = Math.max(maxY, it.y + it.h);

    const el = document.createElement("div");
    el.className = "mm-node " + (it.depth === 0 ? "lvl-0" : (it.depth === 1 ? "lvl-1" : "lvl-deep"));
    el.dataset.nid = it.node.id;
    el.style.left = it.x + "px";
    el.style.top = it.y + "px";
    el.style.width = it.w + "px";
    el.style.setProperty("--bc", it.color);
    el.style.setProperty("--bc-soft", hexAlpha(it.color, isDark ? 0.16 : 0.08));
    if (filtering && matchInfo.self.has(it.node.id)) el.classList.add("hit-node");
    el.innerHTML = buildNodeInnerHtml(it.node, q);

    // Wire image lightbox & JSON modal
    const imgEl = el.querySelector("img.mm-thumb");
    if (imgEl) {
      const cached = imgDimCache.get(it.node.id);
      if (cached) {
        imgEl.style.width = cached.w + "px";
        imgEl.style.height = cached.h + "px";
      } else {
        imgEl.addEventListener("load", () => {
          const nw = imgEl.naturalWidth || 180, nh = imgEl.naturalHeight || 100;
          const sc = Math.min(220 / nw, 132 / nh, 1);
          imgDimCache.set(it.node.id, { w: Math.max(48, Math.round(nw * sc)), h: Math.max(36, Math.round(nh * sc)) });
          clearTimeout(relayoutTimer);
          relayoutTimer = setTimeout(() => renderAll(false), 60);
        });
      }
      imgEl.addEventListener("click", ev => { ev.stopPropagation(); openLightbox(it.node.img, it.node.t); });
    }
    const jBtn = el.querySelector("button.json-btn");
    if (jBtn) {
      jBtn.addEventListener("click", ev => {
        ev.stopPropagation();
        const j = extractJsonText(it.node.t);
        if (j) openJsonModal(it.node.t, j.obj);
      });
    }
    nodeFrag.appendChild(el);

    // Draw parent->children smooth rounded curves + child underlines!
    const px = it.dir > 0 ? (it.x + it.w) : it.x;
    const py = anchorRightY(it);

    for (const ch of it.children) {
      const cDir = ch.dir;
      const startX = (it.depth === 0) ? (cDir > 0 ? it.x + it.w : it.x) : px;
      const startY = (it.depth === 0) ? (it.y + it.h / 2) : py;
      const cNearX = cDir > 0 ? ch.x : (ch.x + ch.w);
      const cFarX = cDir > 0 ? (ch.x + ch.w) : ch.x;
      const cy = anchorRightY(ch);

      // For depth 1 pills, stop at pill edge; for depth 2+ underline nodes, continue full underline!
      const endX = ch.depth <= 1 ? cNearX : cFarX;
      const d = elbowPath(startX, startY, cNearX, cy, endX, cDir);
      const sw = ch.depth === 1 ? 2.2 : 1.65;
      svgPaths.push(`<path d="${d}" fill="none" stroke="${ch.color}" stroke-width="${sw}" stroke-linecap="round" stroke-linejoin="round"/>`);
      emit(ch);
    }

    // Fold/expand dot on branch tip (for depth >= 1 with children)
    if (it.depth >= 1 && it.node.c && it.node.c.length) {
      const dot = document.createElement("button");
      dot.className = "fold-dot " + (it.folded ? "collapsed" : "expanded");
      dot.style.setProperty("--bc", it.color);
      dot.style.left = (px + it.dir * 2) + "px";
      dot.style.top = py + "px";
      const hiddenCount = countDescendants(it.node);
      dot.textContent = it.folded ? String(hiddenCount) : "−";
      dot.title = it.folded ? `点击展开 ${hiddenCount} 个子节点` : "点击折叠子分支";
      dot.addEventListener("click", ev => {
        ev.stopPropagation();
        foldState.set(it.node.id, !it.folded);
        renderAll(false);
      });
      nodeFrag.appendChild(dot);
    }

    // Xmind Summaries curly bracket hugging children [start..end]
    if (!it.folded && it.node.sum && it.node.sum.length && it.children.length) {
      for (const sm of it.node.sum) {
        const sIdx = Math.max(0, Math.min(sm.start, it.children.length - 1));
        const eIdx = Math.max(sIdx, Math.min(sm.end, it.children.length - 1));
        const slice = it.children.slice(sIdx, eIdx + 1);
        if (!slice.length) continue;
        const cDir = slice[0].dir;
        let sMinY = Infinity, sMaxY = -Infinity, edgeX = cDir > 0 ? -Infinity : Infinity;
        function scanBounds(sub) {
          sMinY = Math.min(sMinY, sub.y);
          sMaxY = Math.max(sMaxY, sub.y + sub.h);
          edgeX = cDir > 0 ? Math.max(edgeX, sub.x + sub.w) : Math.min(edgeX, sub.x);
          for (const g of sub.children) scanBounds(g);
        }
        slice.forEach(scanBounds);
        const bx = edgeX + cDir * 14;
        const midY = (sMinY + sMaxY) / 2;
        const braceD = `M ${bx} ${sMinY} Q ${bx + cDir * 10} ${sMinY}, ${bx + cDir * 10} ${sMinY + 10} L ${bx + cDir * 10} ${midY - 6} Q ${bx + cDir * 10} ${midY}, ${bx + cDir * 18} ${midY} Q ${bx + cDir * 10} ${midY}, ${bx + cDir * 10} ${midY + 6} L ${bx + cDir * 10} ${sMaxY - 10} Q ${bx + cDir * 10} ${sMaxY}, ${bx} ${sMaxY}`;
        svgPaths.push(`<path d="${braceD}" fill="none" stroke="#f59e0b" stroke-width="2" stroke-linecap="round"/>`);
        const sCard = document.createElement("div");
        sCard.className = "mm-summary";
        sCard.textContent = "概要：" + sm.title;
        const sx = cDir > 0 ? (bx + 24) : (bx - 24 - 220);
        sCard.style.left = sx + "px";
        sCard.style.top = (midY - 16) + "px";
        nodeFrag.appendChild(sCard);
        maxX = Math.max(maxX, sx + 220);
        minX = Math.min(minX, sx);
      }
    }
  }

  emit(rootItem);
  edgesSvg.innerHTML = svgPaths.join("");
  nodesLayer.appendChild(nodeFrag);

  lastLayoutBounds = { minX, minY, maxX, maxY, rootX: rootItem.x + rootItem.w / 2, rootY: rootItem.y + rootItem.h / 2 };
  if (!hasUserPanned) {
    fitOrCenterCanvas(true);
  } else {
    applyCanvasTransform();
  }
}

function applyCanvasTransform() {
  const stage = document.getElementById("canvas-stage");
  stage.style.transform = `translate(${tx}px, ${ty}px) scale(${zoom})`;
  document.getElementById("zoomReset").textContent = Math.round(zoom * 100) + "%";
}

function fitOrCenterCanvas(preferReadable) {
  const vp = document.getElementById("canvas-viewport");
  const vw = vp.clientWidth || 1000, vh = vp.clientHeight || 640;
  const bw = Math.max(200, lastLayoutBounds.maxX - lastLayoutBounds.minX + 120);
  const bh = Math.max(200, lastLayoutBounds.maxY - lastLayoutBounds.minY + 120);
  if (preferReadable) {
    const fitZ = Math.min(vw / bw, vh / bh);
    zoom = Math.max(0.65, Math.min(1.0, fitZ));
    if (currentMode === "mindmap") {
      tx = vw / 2 - lastLayoutBounds.rootX * zoom;
      ty = vh / 2 - lastLayoutBounds.rootY * zoom;
    } else {
      tx = 44 - lastLayoutBounds.minX * zoom;
      ty = vh / 2 - lastLayoutBounds.rootY * zoom;
    }
  } else {
    zoom = Math.max(0.25, Math.min(1.15, Math.min((vw - 60) / bw, (vh - 80) / bh)));
    const cx = (lastLayoutBounds.minX + lastLayoutBounds.maxX) / 2;
    const cy = (lastLayoutBounds.minY + lastLayoutBounds.maxY) / 2;
    tx = vw / 2 - cx * zoom;
    ty = vh / 2 - cy * zoom;
  }
  applyCanvasTransform();
}

function focusNodeOnCanvas(nid) {
  const el = document.querySelector(`#nodes-layer .mm-node[data-nid="${nid}"]`);
  if (!el) return;
  const vp = document.getElementById("canvas-viewport");
  const vw = vp.clientWidth || 1000, vh = vp.clientHeight || 640;
  const nx = parseFloat(el.style.left) + parseFloat(el.style.width) / 2;
  const ny = parseFloat(el.style.top) + el.offsetHeight / 2;
  zoom = Math.max(zoom, 0.9);
  tx = vw / 2 - nx * zoom;
  ty = vh / 2 - ny * zoom;
  hasUserPanned = true;
  applyCanvasTransform();
  el.classList.remove("flash-node");
  void el.offsetWidth;
  el.classList.add("flash-node");
  setTimeout(() => el.classList.remove("flash-node"), 1500);
}

/* ==================== TREE & OUTLINE LIST ENGINE ==================== */

function renderList(q, matchInfo, filtering) {
  const host = document.getElementById("list-viewport");
  host.innerHTML = "";
  let rendered = 0;

  function makeLi(node, depth, color) {
    const hasKids = !!(node.c && node.c.length);
    const li = document.createElement("li");
    li.className = "onode";
    li.dataset.nid = node.id;
    const folded = isCollapsed(node, depth, filtering);
    if (folded) li.classList.add("collapsed");

    const row = document.createElement("div");
    row.className = `orow d${Math.min(depth, 3)}`;
    if (depth === 1) row.style.color = color;

    const tog = document.createElement("span");
    tog.className = "otog";
    tog.textContent = hasKids ? (folded ? "▸" : "▾") : "•";
    row.appendChild(tog);

    const body = document.createElement("div");
    body.style.flex = "1";
    body.innerHTML = buildNodeInnerHtml(node, q);
    // Remove nested img/note from row so we render them full-width below
    const rowImg = body.querySelector("img.mm-thumb");
    if (rowImg) rowImg.remove();
    const rowNote = body.querySelector(".mm-note");
    if (rowNote) rowNote.remove();
    const jBtn = body.querySelector("button.json-btn");
    if (jBtn) {
      jBtn.addEventListener("click", ev => {
        ev.stopPropagation();
        const j = extractJsonText(node.t);
        if (j) openJsonModal(node.t, j.obj);
      });
    }
    row.appendChild(body);

    if (hasKids) {
      const cnt = document.createElement("span");
      cnt.className = "ocnt";
      cnt.textContent = String(countLeaves(node));
      row.appendChild(cnt);
      row.addEventListener("click", ev => {
        if (ev.target.closest("a, button")) return;
        const nextFold = !li.classList.contains("collapsed");
        li.classList.toggle("collapsed", nextFold);
        foldState.set(node.id, nextFold);
        tog.textContent = nextFold ? "▸" : "▾";
      });
    }
    li.appendChild(row);

    if (node.n) {
      const nd = document.createElement("div");
      nd.className = "onote";
      nd.innerHTML = highlightHtml(node.n, q);
      li.appendChild(nd);
    }
    if (node.img) {
      const iw = document.createElement("div");
      iw.className = "oimg";
      const im = document.createElement("img");
      im.src = node.img;
      im.onclick = () => openLightbox(node.img, node.t);
      iw.appendChild(im);
      li.appendChild(iw);
    }

    if (hasKids) {
      const ul = document.createElement("ul");
      ul.className = "otree";
      ul.style.setProperty("--bc-line", color);
      const sumByEnd = {};
      for (const sm of (node.sum || [])) (sumByEnd[sm.end] = sumByEnd[sm.end] || []).push(sm);
      node.c.forEach((c, idx) => {
        if (filtering && !matchInfo.keep.has(c.id)) return;
        const cCol = depth === 0 ? PALETTE[idx % PALETTE.length] : color;
        ul.appendChild(makeLi(c, depth + 1, cCol));
        if (sumByEnd[idx]) {
          for (const sm of sumByEnd[idx]) {
            const sc = document.createElement("div");
            sc.className = "osum";
            sc.innerHTML = `<b>📌 概要：</b>${highlightHtml(sm.title, q)}`;
            ul.appendChild(sc);
          }
        }
      });
      if (ul.childNodes.length) li.appendChild(ul);
    }
    return li;
  }

  SHEETS.forEach((s, idx) => {
    if (filtering && !matchInfo.keep.has(s.root.id)) return;
    const card = document.createElement("div");
    card.className = "sheet-card";
    const ul = document.createElement("ul");
    ul.className = "otree root";
    ul.appendChild(makeLi(s.root, 0, PALETTE[0]));
    card.appendChild(ul);
    host.appendChild(card);
    rendered++;
  });
  if (!rendered) {
    host.innerHTML = `<div class="empty-state">没有找到匹配当前筛选或搜索条件的内容</div>`;
  }
}

/* ==================== TOC, FILTERS, SHEETS & GLOBAL ORCHESTRATION ==================== */

function buildFilterPills() {
  const wrap = document.getElementById("filterPills");
  wrap.innerHTML = "";
  const items = [{ id: "ALL", label: `全部 (${STATS.total})` }];
  if (STATS.P1) items.push({ id: "P1", label: `P1 (${STATS.P1})` });
  if (STATS.P2) items.push({ id: "P2", label: `P2 (${STATS.P2})` });
  if (STATS.P3) items.push({ id: "P3", label: `P3 (${STATS.P3})` });
  if (STATS.exclam) items.push({ id: "EXCLAM", label: `⚠ 重点 (${STATS.exclam})` });
  if (STATS.failed) items.push({ id: "FAILED", label: `✕ 未通过 (${STATS.failed})` });
  if (STATS.question) items.push({ id: "QUESTION", label: `? 疑问 (${STATS.question})` });
  if (STATS.images) items.push({ id: "IMAGE", label: `🖼 图片 (${STATS.images})` });
  if (STATS.notes) items.push({ id: "NOTE", label: `📝 备注 (${STATS.notes})` });
  if (STATS.summaries) items.push({ id: "SUMMARY", label: `📌 概要 (${STATS.summaries})` });

  items.forEach(it => {
    const b = document.createElement("button");
    b.className = "tbtn pill" + (it.id === activeFilter ? " active" : "");
    b.textContent = it.label;
    b.onclick = () => {
      activeFilter = it.id;
      buildFilterPills();
      hasUserPanned = false;
      renderAll(true);
    };
    wrap.appendChild(b);
  });
}

function buildToc() {
  const toc = document.getElementById("toc");
  toc.innerHTML = `<div class="toc-head"><span>目录导航</span><span>${STATS.total} 节点</span></div>`;
  const sheet = SHEETS[activeSheet] || SHEETS[0];
  if (!sheet) return;

  function addRow(node, lvl, color) {
    const a = document.createElement("a");
    a.className = `toc-item lvl-${lvl}`;
    a.href = "#";
    const cnt = countLeaves(node);
    a.innerHTML = (lvl >= 1 ? `<span class="toc-dot" style="background:${color}"></span>` : "")
      + `<span class="toc-txt">${escHtml(node.t || "(无标题)")}</span>`
      + (cnt > 1 ? `<span class="toc-cnt">${cnt}</span>` : "");
    a.onclick = ev => {
      ev.preventDefault();
      // Ensure ancestors are unfolded
      foldState.set(node.id, false);
      if (currentMode === "logic" || currentMode === "mindmap") {
        renderAll(false);
        focusNodeOnCanvas(node.id);
      } else {
        const el = document.querySelector(`li.onode[data-nid="${node.id}"]`);
        if (el) {
          let cur = el.parentElement;
          while (cur) {
            if (cur.matches && cur.matches("li.onode.collapsed")) cur.classList.remove("collapsed");
            cur = cur.parentElement;
          }
          el.scrollIntoView({ behavior: "smooth", block: "center" });
          const row = el.querySelector(":scope > .orow");
          if (row) { row.classList.add("flash-node"); setTimeout(() => row.classList.remove("flash-node"), 1400); }
        }
      }
    };
    toc.appendChild(a);
  }

  addRow(sheet.root, 0, PALETTE[0]);
  (sheet.root.c || []).forEach((b1, i) => {
    const col = PALETTE[i % PALETTE.length];
    addRow(b1, 1, col);
    (b1.c || []).slice(0, 12).forEach(b2 => addRow(b2, 2, col));
  });
}

function buildSheetHud() {
  const hud = document.getElementById("sheet-hud");
  hud.innerHTML = "";
  SHEETS.forEach((s, idx) => {
    const b = document.createElement("button");
    b.className = "hud-btn" + (idx === activeSheet ? " active" : "");
    b.textContent = s.sheetTitle || `画布 ${idx + 1}`;
    b.onclick = () => {
      activeSheet = idx;
      hasUserPanned = false;
      buildSheetHud();
      buildToc();
      renderAll(true);
    };
    hud.appendChild(b);
  });
}

function renderAll(resetView) {
  const q = document.getElementById("search").value.trim().toLowerCase();
  document.getElementById("clearSearch").classList.toggle("show", !!q);
  const filtering = !!q || activeFilter !== "ALL";
  const matchInfo = { self: new Set(), keep: new Set() };
  if (filtering) {
    SHEETS.forEach(s => collectMatchedIds(s.root, q, matchInfo));
  }
  if (resetView) hasUserPanned = false;

  const hudStats = document.getElementById("hudStats");
  hudStats.textContent = filtering
    ? `命中: ${matchInfo.self.size} / ${STATS.total}`
    : `主题: ${STATS.total} · 叶子: ${STATS.leaves}`;

  if (currentMode === "logic" || currentMode === "mindmap") {
    renderCanvas(q, matchInfo, filtering);
  } else {
    renderList(q, matchInfo, filtering);
  }
}

function setViewMode(mode) {
  if (!["logic", "mindmap", "tree", "outline"].includes(mode)) mode = "logic";
  currentMode = mode;
  document.body.classList.remove("mode-logic", "mode-mindmap", "mode-tree", "mode-outline");
  document.body.classList.add("mode-" + mode);
  document.querySelectorAll("#viewSeg button").forEach(b => {
    b.classList.toggle("active", b.dataset.mode === mode);
  });
  hasUserPanned = false;
  renderAll(true);
}

/* ==================== INTERACTION BINDINGS ==================== */

// Pan & Zoom on infinite canvas
const vp = document.getElementById("canvas-viewport");
let dragging = false, dragX = 0, dragY = 0;
vp.addEventListener("mousedown", e => {
  if (e.button !== 0) return;
  if (e.target.closest(".hud-bar, button, a, img, input")) return;
  // Allow dragging even when clicking empty space or node border
  dragging = true;
  dragX = e.clientX - tx;
  dragY = e.clientY - ty;
  vp.classList.add("grabbing");
});
window.addEventListener("mousemove", e => {
  if (!dragging) return;
  tx = e.clientX - dragX;
  ty = e.clientY - dragY;
  hasUserPanned = true;
  applyCanvasTransform();
});
window.addEventListener("mouseup", () => {
  if (dragging) { dragging = false; vp.classList.remove("grabbing"); }
});
vp.addEventListener("wheel", e => {
  e.preventDefault();
  const rect = vp.getBoundingClientRect();
  const mx = e.clientX - rect.left, my = e.clientY - rect.top;
  if (e.ctrlKey || !e.shiftKey) {
    // Smooth zoom toward pointer (native Xmind / Figma feel!)
    const factor = e.deltaY < 0 ? 1.11 : 0.90;
    const nextZoom = Math.max(0.25, Math.min(2.2, zoom * factor));
    const ratio = nextZoom / zoom;
    tx = mx - (mx - tx) * ratio;
    ty = my - (my - ty) * ratio;
    zoom = nextZoom;
  } else {
    tx -= e.deltaY;
  }
  hasUserPanned = true;
  applyCanvasTransform();
}, { passive: false });
vp.addEventListener("dblclick", e => {
  if (e.target === vp || e.target.id === "canvas-stage") fitOrCenterCanvas(false);
});

document.getElementById("zoomIn").onclick = () => { zoom = Math.min(2.2, zoom * 1.18); hasUserPanned = true; applyCanvasTransform(); };
document.getElementById("zoomOut").onclick = () => { zoom = Math.max(0.25, zoom / 1.18); hasUserPanned = true; applyCanvasTransform(); };
document.getElementById("zoomReset").onclick = () => { zoom = 1; hasUserPanned = false; fitOrCenterCanvas(true); };
document.getElementById("fitBtn").onclick = () => { hasUserPanned = false; fitOrCenterCanvas(false); };
document.getElementById("centerBtn").onclick = () => { hasUserPanned = false; fitOrCenterCanvas(true); };

document.querySelectorAll("#viewSeg button").forEach(b => {
  b.onclick = () => setViewMode(b.dataset.mode);
});
document.querySelectorAll(".depth-btn").forEach(b => {
  b.onclick = () => {
    defaultExpandDepth = parseInt(b.dataset.depth, 10);
    foldState.clear();
    document.querySelectorAll(".depth-btn").forEach(x => x.classList.remove("active"));
    b.classList.add("active");
    renderAll(false);
  };
});
document.getElementById("toggleToc").onclick = () => {
  document.body.classList.toggle("hide-toc");
  if (!hasUserPanned && (currentMode === "logic" || currentMode === "mindmap")) setTimeout(() => fitOrCenterCanvas(true), 30);
};
document.getElementById("toggleTheme").onclick = e => {
  const isDark = document.body.classList.toggle("dark");
  e.target.textContent = isDark ? "☀" : "🌙";
  renderAll(false);
};

let searchTimer = null;
document.getElementById("search").addEventListener("input", () => {
  clearTimeout(searchTimer);
  searchTimer = setTimeout(() => renderAll(true), 120);
});
document.getElementById("clearSearch").onclick = () => {
  document.getElementById("search").value = "";
  renderAll(true);
};

// Lightbox & JSON modal handlers
document.getElementById("lightbox").onclick = () => document.getElementById("lightbox").classList.remove("open");
document.getElementById("jsonClose").onclick = () => document.getElementById("jsonModal").classList.remove("open");
document.getElementById("jsonModal").onclick = e => { if (e.target.id === "jsonModal") e.target.classList.remove("open"); };
document.getElementById("jsonCopyPretty").onclick = () => {
  if (activeJsonObj && navigator.clipboard) navigator.clipboard.writeText(JSON.stringify(activeJsonObj, null, 2));
};
document.getElementById("jsonCopyMin").onclick = () => {
  if (activeJsonObj && navigator.clipboard) navigator.clipboard.writeText(JSON.stringify(activeJsonObj));
};
document.getElementById("jsonOpenApp").onclick = () => {
  if (!activeJsonObj) return;
  const txt = JSON.stringify(activeJsonObj, null, 2);
  window.location.href = "loglens://json?text=" + encodeURIComponent(txt);
};

document.addEventListener("keydown", e => {
  if (e.key === "Escape") {
    document.getElementById("lightbox").classList.remove("open");
    document.getElementById("jsonModal").classList.remove("open");
  } else if (e.key === "0" && !e.target.matches("input, textarea")) {
    fitOrCenterCanvas(false);
  }
});

// LogLens JCEF live hooks
window.__loglensSetTheme = isDark => {
  document.body.classList.toggle("dark", !!isDark);
  const tb = document.getElementById("toggleTheme");
  if (tb) tb.textContent = isDark ? "☀" : "🌙";
  renderAll(false);
};
window.__loglensSetView = modeOrBool => {
  if (typeof modeOrBool === "boolean") setViewMode(modeOrBool ? "logic" : "outline");
  else setViewMode(String(modeOrBool || "logic"));
};
window.__loglensFitView = () => fitOrCenterCanvas(false);

if (__INIT_DARK__) {
  document.body.classList.add("dark");
  const tb = document.getElementById("toggleTheme");
  if (tb) tb.textContent = "☀";
}

buildFilterPills();
buildSheetHud();
buildToc();
renderAll(true);
window.addEventListener("resize", () => { if (!hasUserPanned) fitOrCenterCanvas(true); });
</script>
</body>
</html>
"""


def run(
    src_path: str | Path,
    output_path: Optional[str | Path] = None,
    initial_dark: bool = False,
    embed: bool = False,
) -> Tuple[Path, str]:
    data, extras, _ = load_xmind_data(src_path)
    stats = {
        "total": 0, "leaves": 0, "images": 0, "notes": 0,
        "exclam": 0, "failed": 0, "question": 0, "summaries": 0,
        "P1": 0, "P2": 0, "P3": 0,
    }
    seq = [0]
    sheets_payload: List[Dict[str, Any]] = []

    for idx, sheet in enumerate(data):
        root = sheet.get("rootTopic")
        if not isinstance(root, dict):
            continue
        sheets_payload.append({
            "sheetTitle": str(sheet.get("title") or f"画布 {idx + 1}"),
            "root": _simplify_node(root, extras, stats, seq),
        })

    stem = Path(src_path).stem
    safe_title = stem.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    payload_json = json.dumps(sheets_payload, ensure_ascii=False).replace("</script>", "<\\/script>")
    stats_json = json.dumps(stats, ensure_ascii=False)
    html = (
        HTML_TEMPLATE
        .replace("__TITLE__", safe_title)
        .replace("__DATA__", payload_json)
        .replace("__STATS__", stats_json)
        .replace("__INIT_DARK__", "true" if initial_dark else "false")
        .replace("__EMBED__", "true" if embed else "false")
    )

    dst = ensure_parent_dir(output_path or default_output_path(src_path, "_交互网页", ext=".html"))
    dst.write_text(html, encoding="utf-8")

    detail = f"{stats['total']} 节点"
    if stats["images"]:
        detail += f"、内嵌 {stats['images']} 张图片"
    if stats["summaries"]:
        detail += f"、{stats['summaries']} 个概要"
    if stats["exclam"]:
        detail += f"、{stats['exclam']} 处重点标记"
    return dst, f"已导出增强版离线 HTML：{dst.name}（{detail}）"
