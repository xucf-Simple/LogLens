# -*- coding: utf-8 -*-
"""LogLens Xmind Toolbox Engine — JSON stdin/stdout bridge for all 22 XmindTools modules + LogLens synergies."""

from __future__ import annotations

import json
import sys
import traceback
from collections import Counter, defaultdict
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional, Tuple

ROOT = Path(__file__).resolve().parent
VENDOR = ROOT / "vendor"
for p in (str(ROOT), str(VENDOR)):
    if p not in sys.path:
        sys.path.insert(0, p)

if hasattr(sys.stdout, "reconfigure"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")
if hasattr(sys.stdin, "reconfigure"):
    sys.stdin.reconfigure(encoding="utf-8", errors="replace")

from core.xmind_io import (
    default_output_path,
    get_attached,
    get_href,
    get_labels,
    get_note,
    get_priorities,
    get_task_status,
    iter_node_metas,
    load_xmind_data,
    parse_priority_input,
)
from features import (
    Excel转Xmind,
    Xmind转CSV,
    Xmind转Excel,
    压缩包基础加密,
    按优先级筛选导出,
    导出HTML离线网页,
    导出Markdown,
    导出OPML,
    导出PPT大纲,
    导出Word,
    导出测试执行报告,
    导出禅道Excel,
    批量去除前缀,
    批量合并多个Xmind,
    批量展开或折叠分支,
    批量标注或调整优先级,
    批量查找替换,
    批量添加复选框,
    批量添加或移除标签,
    批量移除复选框,
    文件夹批处理,
    提取全部内嵌图片,
    提取备注与外链,
    用例库全文检索,
    版本对比Diff,
    统计优先级与标签,
)


def _out_path(src: Path, out_dir: str, suffix: str, ext: Optional[str] = None) -> Optional[Path]:
    if not out_dir or not out_dir.strip():
        return None
    d = Path(out_dir.strip())
    d.mkdir(parents=True, exist_ok=True)
    target_ext = ext if ext is not None else src.suffix
    return d / f"{src.stem}{suffix}{target_ext}"


def _inspect(req: Dict[str, Any]) -> Dict[str, Any]:
    src = Path(req["path"])
    data, extras, _ = load_xmind_data(src)
    all_nodes = list(iter_node_metas(data, include_root=False))
    leaves = [m for m in all_nodes if m.is_leaf]

    prio_counter: Counter[str] = Counter()
    task_counter: Counter[str] = Counter()
    label_counter: Counter[str] = Counter()
    marker_counter: Counter[str] = Counter()
    mod_counter: Counter[str] = Counter()

    images_count = 0
    summaries_count = 0
    notes_count = 0
    hrefs_count = 0
    max_depth = 0

    def _walk_raw(node: Dict[str, Any], depth: int) -> None:
        nonlocal images_count, summaries_count, max_depth
        if depth > max_depth:
            max_depth = depth
        if isinstance(node.get("image"), dict) and node["image"].get("src"):
            images_count += 1
        sums = node.get("summaries")
        if isinstance(sums, list):
            summaries_count += len(sums)
        for mk in node.get("markers", []) or []:
            if isinstance(mk, dict) and mk.get("markerId"):
                mid = str(mk["markerId"])
                if not mid.startswith("priority-") and not mid.startswith("task-"):
                    marker_counter[mid] += 1
        for child in get_attached(node):
            if isinstance(child, dict):
                _walk_raw(child, depth + 1)

    sheet_titles: List[str] = []
    root_title = src.stem
    for idx, sheet in enumerate(data):
        sheet_titles.append(str(sheet.get("title", f"画布 {idx + 1}")))
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            if idx == 0 and root.get("title"):
                root_title = str(root.get("title"))
            _walk_raw(root, 0)

    for m in leaves:
        mod_name = m.path[1] if len(m.path) >= 2 else "(顶层)"
        mod_counter[mod_name] += 1
        if m.priorities:
            for p in m.priorities:
                prio_counter[f"P{p[9:]}" if p.startswith("priority-") else p] += 1
        else:
            prio_counter["未标注"] += 1
        if m.task_status == "done":
            task_counter["已完成"] += 1
        elif m.task_status == "todo":
            task_counter["未完成"] += 1
        else:
            task_counter["无复选框"] += 1

    for m in all_nodes:
        for lb in m.labels:
            label_counter[lb] += 1
        if m.note:
            notes_count += 1
        if m.href:
            hrefs_count += 1

    preview_html_out = req.get("previewHtmlPath")
    initial_dark = bool(req.get("dark", False))
    embed_mode = bool(req.get("embed", True))
    preview_path_str = ""
    if preview_html_out:
        out_p, _ = 导出HTML离线网页.run(src, preview_html_out, initial_dark=initial_dark, embed=embed_mode)
        preview_path_str = str(out_p)

    exec_info = 导出测试执行报告._collect_execution(src)
    links: List[Dict[str, str]] = []
    seen_hrefs = set()
    for m in all_nodes:
        if m.href and m.href not in seen_hrefs and len(links) < 40:
            seen_hrefs.add(m.href)
            links.append({"title": m.title or m.href, "url": m.href})
        elif m.title and (m.title.startswith("http://") or m.title.startswith("https://")) and m.title not in seen_hrefs and len(links) < 40:
            seen_hrefs.add(m.title)
            label = m.path[-2] if len(m.path) >= 2 else m.title
            links.append({"title": label, "url": m.title})

    modules = [{"name": k, "count": v} for k, v in mod_counter.most_common(20)]
    priorities = [
        {"name": k, "count": prio_counter[k]}
        for k in sorted(prio_counter.keys(), key=lambda x: (x == "未标注", x))
    ]
    labels = [{"name": k, "count": v} for k, v in label_counter.most_common(30)]
    markers = [{"id": k, "count": v} for k, v in marker_counter.most_common(20)]

    _, stats_text = 统计优先级与标签.run(src, save_report=False)

    return {
        "file": str(src),
        "fileName": src.name,
        "rootTitle": root_title,
        "sheetCount": len(data),
        "sheets": sheet_titles,
        "totalNodes": len(all_nodes) + len(data),
        "leafCount": len(leaves),
        "maxDepth": max_depth,
        "imagesCount": images_count,
        "notesCount": notes_count,
        "hrefsCount": max(hrefs_count, len(links)),
        "summariesCount": summaries_count,
        "exclamCount": marker_counter.get("symbol-exclam", 0) + marker_counter.get("symbol-attention", 0),
        "questionCount": marker_counter.get("symbol-question", 0),
        "passedCount": len(exec_info["passed"]),
        "failedCount": len(exec_info["failed"]),
        "pendingCount": len(exec_info["pending"]),
        "passRate": exec_info["passRate"],
        "legacyFormat": "content.xml" in extras and "content.json" not in extras,
        "priorities": priorities,
        "tasks": dict(task_counter),
        "labels": labels,
        "markers": markers,
        "modules": modules,
        "links": links,
        "statsText": stats_text,
        "previewHtmlPath": preview_path_str,
    }


def _export_checklist(req: Dict[str, Any]) -> Dict[str, Any]:
    src = Path(req["path"])
    only_priorities = set(req.get("priorities") or [])
    only_exclam = bool(req.get("onlyExclam", False))
    data, _, _ = load_xmind_data(src)
    leaves = [m for m in iter_node_metas(data, include_root=False) if m.is_leaf]

    # Build marker index if filtering exclam
    exclam_paths = set()
    if only_exclam:
        def _mark_exclam(node: Dict[str, Any], path: List[str], has_ex: bool) -> None:
            cur_ex = has_ex or any(
                isinstance(mk, dict) and mk.get("markerId") == "symbol-exclam"
                for mk in (node.get("markers") or [])
            )
            cur_path = path + [str(node.get("title", ""))]
            ch = get_attached(node)
            if not ch and cur_ex:
                exclam_paths.add(tuple(cur_path))
            for c in ch:
                if isinstance(c, dict):
                    _mark_exclam(c, cur_path, cur_ex)
        for s in data:
            r = s.get("rootTopic")
            if isinstance(r, dict):
                _mark_exclam(r, [], False)

    items: List[Dict[str, Any]] = []
    for m in leaves:
        if only_priorities:
            p_set = {f"P{p[9:]}" if p.startswith("priority-") else p for p in m.priorities}
            if not (p_set & only_priorities):
                continue
        if only_exclam and tuple(m.path) not in exclam_paths:
            continue
        category = m.path[1] if len(m.path) >= 2 else (m.sheet_title or "默认分组")
        sub_path = " / ".join(m.path[2:-1]) if len(m.path) > 3 else ""
        prefix = f"[{m.priority_text}] " if m.priority_text else ""
        title = prefix + m.title
        desc_parts = []
        if sub_path:
            desc_parts.append(sub_path)
        if m.labels:
            desc_parts.append(" ".join("#" + lb for lb in m.labels))
        if m.note:
            desc_parts.append("备注: " + m.note.replace("\n", " "))
        if m.href:
            desc_parts.append(m.href)
        items.append({
            "category": category,
            "title": title,
            "description": " · ".join(desc_parts),
            "query": "",
            "done": m.task_status == "done",
            "note": m.note or "",
        })

    root_title = src.stem
    if data and isinstance(data[0].get("rootTopic"), dict) and data[0]["rootTopic"].get("title"):
        root_title = str(data[0]["rootTopic"]["title"])

    return {
        "checklistName": root_title,
        "count": len(items),
        "items": items,
    }


def _export_notes(req: Dict[str, Any]) -> Dict[str, Any]:
    src = Path(req["path"])
    data, _, _ = load_xmind_data(src)
    lines: List[str] = []
    root_title = src.stem
    if data and isinstance(data[0].get("rootTopic"), dict) and data[0]["rootTopic"].get("title"):
        root_title = str(data[0]["rootTopic"]["title"])

    def _walk(node: Dict[str, Any], depth: int) -> None:
        title = str(node.get("title", "")).strip()
        ps = get_priorities(node)
        p_tag = ("[" + ",".join(f"P{p[9:]}" if p.startswith("priority-") else p for p in ps) + "] ") if ps else ""
        ex_tag = "⚠ " if any(isinstance(mk, dict) and mk.get("markerId") == "symbol-exclam" for mk in (node.get("markers") or [])) else ""
        ts = get_task_status(node)
        cb = "[x] " if ts == "done" else ("[ ] " if ts == "todo" else "")
        lbs = get_labels(node)
        lb_str = (" " + " ".join(f"`#{x}`" for x in lbs)) if lbs else ""
        full = f"{ex_tag}{p_tag}{title}{lb_str}".strip()
        children = get_attached(node)
        if depth == 0:
            lines.append(f"# {full}")
            lines.append("")
        elif depth <= 3 and children:
            lines.append(f"{'#' * (depth + 1)} {full}")
        else:
            indent = "  " * max(depth - 2, 0)
            lines.append(f"{indent}- {cb}{full}")
        note = get_note(node)
        if note:
            for nl in note.splitlines():
                lines.append(f"> 备注：{nl}")
        href = get_href(node)
        if href:
            lines.append(f"> 链接：{href}")
        for c in children:
            if isinstance(c, dict):
                _walk(c, depth + 1)

    for idx, sheet in enumerate(data):
        if idx > 0:
            lines.append("\n---\n")
        root = sheet.get("rootTopic")
        if isinstance(root, dict):
            _walk(root, 0)

    return {
        "title": root_title,
        "markdown": "\n".join(lines).strip() + "\n",
    }


def _diff_data(req: Dict[str, Any]) -> Dict[str, Any]:
    old_path = Path(req["oldPath"])
    new_path = Path(req["newPath"])
    out_dir = str(req.get("outputDir", "") or "")
    save_report = bool(req.get("saveReport", False))

    old_idx = 版本对比Diff._index_file(old_path)
    new_idx = 版本对比Diff._index_file(new_path)
    old_keys = set(old_idx.keys())
    new_keys = set(new_idx.keys())

    added = sorted(new_keys - old_keys)
    removed = sorted(old_keys - new_keys)
    modified: List[Dict[str, str]] = []
    for k in sorted(old_keys & new_keys):
        o = old_idx[k][0]
        n = new_idx[k][0]
        diffs: List[str] = []
        if o.priority_text != n.priority_text:
            diffs.append(f"优先级 {o.priority_text or '无'} → {n.priority_text or '无'}")
        if (o.task_status or "") != (n.task_status or ""):
            diffs.append(f"复选框 {o.task_status or '无'} → {n.task_status or '无'}")
        if o.labels != n.labels:
            diffs.append(f"标签 {o.labels} → {n.labels}")
        if o.note != n.note:
            diffs.append("备注已变更")
        if o.href != n.href:
            diffs.append(f"链接 {o.href or '无'} → {n.href or '无'}")
        if len(old_idx[k]) != len(new_idx[k]):
            diffs.append(f"同名数量 {len(old_idx[k])} → {len(new_idx[k])}")
        if diffs:
            modified.append({"path": k, "detail": "；".join(diffs)})

    report_path = ""
    summary = f"对比完成：新增 {len(added)} / 删除 {len(removed)} / 变更 {len(modified)}"
    if save_report:
        dst = _out_path(new_path, out_dir, f"_对比_{old_path.stem}", ".txt")
        out_p, summary = 版本对比Diff.run(old_path, new_path, dst)
        report_path = str(out_p)

    return {
        "oldFile": old_path.name,
        "newFile": new_path.name,
        "added": added,
        "removed": removed,
        "modified": modified,
        "addedCount": len(added),
        "removedCount": len(removed),
        "modifiedCount": len(modified),
        "reportPath": report_path,
        "message": summary,
    }


def _build_single_handler(feature: str, params: Dict[str, Any], out_dir: str) -> Callable[[Path, Optional[Path]], Tuple[Optional[Path], str]]:
    if feature == "to_excel":
        only_leaves = bool(params.get("onlyLeaves", True))
        return lambda p, o=None: Xmind转Excel.run(p, o or _out_path(p, out_dir, "_测试用例", ".xlsx"), only_leaves=only_leaves)
    if feature == "to_zentao":
        return lambda p, o=None: 导出禅道Excel.run(p, o or _out_path(p, out_dir, "_禅道用例", ".xlsx"))
    if feature == "exec_report":
        return lambda p, o=None: 导出测试执行报告.run(p, o or _out_path(p, out_dir, "_执行报告", ".md"))
    if feature == "extract_images":
        return lambda p, o=None: 提取全部内嵌图片.run(p, o or (Path(out_dir) / f"{p.stem}_内嵌图片" if out_dir else None))
    if feature == "to_csv":
        only_leaves = bool(params.get("onlyLeaves", True))
        return lambda p, o=None: Xmind转CSV.run(p, o or _out_path(p, out_dir, "_测试用例", ".csv"), only_leaves=only_leaves)
    if feature == "excel_to_xmind":
        add_cb = bool(params.get("addCheckbox", False))
        return lambda p, o=None: Excel转Xmind.run(p, o or _out_path(p, out_dir, "_导图", ".xmind"), add_checkbox=add_cb)
    if feature == "stats":
        save_report = bool(params.get("saveReport", True))
        return lambda p, o=None: 统计优先级与标签.run(p, o or _out_path(p, out_dir, "_统计报告", ".txt"), save_report=save_report)
    if feature == "filter_priority":
        raw_prios = params.get("priorities") or []
        prios = [parse_priority_input(str(x)) for x in raw_prios if str(x).strip()]
        labels = params.get("labels") or []
        return lambda p, o=None: 按优先级筛选导出.run(p, priorities=prios, labels=labels, output_path=o or _out_path(p, out_dir, "_筛选导出", ".xmind"))
    if feature == "remove_checkbox":
        return lambda p, o=None: 批量移除复选框.run(p, o or _out_path(p, out_dir, "_无复选框", ".xmind"))
    if feature == "add_checkbox":
        only_leaves = bool(params.get("onlyLeaves", True))
        status = str(params.get("status", "todo") or "todo")
        return lambda p, o=None: 批量添加复选框.run(p, o or _out_path(p, out_dir, "_已加复选框", ".xmind"), only_leaves=only_leaves, status=status)
    if feature == "set_priority":
        raw_target = str(params.get("targetPriority", "") or "").strip()
        target = None if raw_target.lower() in ("", "clear", "none", "清除") else parse_priority_input(raw_target)
        keyword = str(params.get("keyword", "") or "")
        use_regex = bool(params.get("useRegex", False))
        only_leaves = bool(params.get("onlyLeaves", True))
        only_unlabeled = bool(params.get("onlyUnlabeled", False))
        raw_old = str(params.get("matchOldPriority", "") or "").strip()
        old_p = parse_priority_input(raw_old) if raw_old else None
        return lambda p, o=None: 批量标注或调整优先级.run(
            p, target_priority=target, keyword=keyword, use_regex=use_regex,
            only_leaves=only_leaves, only_unlabeled=only_unlabeled, match_old_priority=old_p,
            output_path=o or _out_path(p, out_dir, "_优先级已调整", ".xmind"),
        )
    if feature == "labels":
        label = str(params.get("label", "") or "").strip()
        mode = str(params.get("mode", "add") or "add")
        keyword = str(params.get("keyword", "") or "")
        use_regex = bool(params.get("useRegex", False))
        only_leaves = bool(params.get("onlyLeaves", False))
        return lambda p, o=None: 批量添加或移除标签.run(
            p, label=label, mode=mode, keyword=keyword, use_regex=use_regex,
            only_leaves=only_leaves, output_path=o or _out_path(p, out_dir, "_标签已更新", ".xmind"),
        )
    if feature == "find_replace":
        find_text = str(params.get("findText", "") or "")
        replace_text = str(params.get("replaceText", "") or "")
        use_regex = bool(params.get("useRegex", False))
        include_notes = bool(params.get("includeNotes", True))
        return lambda p, o=None: 批量查找替换.run(
            p, find_text=find_text, replace_text=replace_text, use_regex=use_regex,
            include_notes=include_notes, output_path=o or _out_path(p, out_dir, "_已替换", ".xmind"),
        )
    if feature == "strip_prefix":
        prefixes = params.get("prefixes") or []
        strip_nums = bool(params.get("stripLeadingNumbers", True))
        return lambda p, o=None: 批量去除前缀.run(
            p, prefixes=prefixes, strip_leading_numbers=strip_nums,
            output_path=o or _out_path(p, out_dir, "_已去前缀", ".xmind"),
        )
    if feature == "fold":
        action = str(params.get("action", "expand") or "expand")
        min_depth = int(params.get("foldMinDepth", 1))
        suffix = "_已全部展开" if action == "expand" else "_已折叠子分支"
        return lambda p, o=None: 批量展开或折叠分支.run(
            p, action=action, fold_min_depth=min_depth, output_path=o or _out_path(p, out_dir, suffix, ".xmind")
        )
    if feature == "extract_notes":
        fmt = str(params.get("format", "md") or "md")
        ext = ".csv" if fmt == "csv" else ".md"
        return lambda p, o=None: 提取备注与外链.run(p, o or _out_path(p, out_dir, "_备注与外链", ext), fmt=fmt)
    if feature == "to_word":
        return lambda p, o=None: 导出Word.run(p, o or _out_path(p, out_dir, "", ".docx"))
    if feature == "to_markdown":
        style = str(params.get("style", "heading") or "heading")
        return lambda p, o=None: 导出Markdown.run(p, o or _out_path(p, out_dir, "", ".md"), style=style)
    if feature == "to_opml":
        return lambda p, o=None: 导出OPML.run(p, o or _out_path(p, out_dir, "", ".opml"))
    if feature == "to_html":
        return lambda p, o=None: 导出HTML离线网页.run(p, o or _out_path(p, out_dir, "_交互网页", ".html"))
    if feature == "to_pptx":
        max_b = int(params.get("maxBullets", 12))
        return lambda p, o=None: 导出PPT大纲.run(p, o or _out_path(p, out_dir, "_大纲", ".pptx"), max_bullets_per_slide=max_b)
    if feature == "encrypt":
        pwd = str(params.get("password", "") or "")
        return lambda p, o=None: 压缩包基础加密.encrypt(p, pwd, o or _out_path(p, out_dir, "_加密", ".zip"))
    if feature == "decrypt":
        pwd = str(params.get("password", "") or "")
        return lambda p, o=None: 压缩包基础加密.decrypt(p, pwd, o or (Path(out_dir) / f"{p.stem}_已解密" if out_dir else None))
    raise ValueError(f"未知功能：{feature}")


def _run_feature(req: Dict[str, Any]) -> Dict[str, Any]:
    feature = str(req["feature"])
    params = req.get("params") or {}
    out_dir = str(req.get("outputDir", "") or "").strip()
    batch_mode = bool(req.get("batchMode", False))
    recursive = bool(req.get("recursive", False))

    if feature == "merge":
        paths = [Path(x) for x in (params.get("paths") or []) if str(x).strip()]
        if len(paths) < 2:
            raise ValueError("批量合并至少需要选择 2 个 .xmind 文件")
        mode = str(params.get("mode", "sheets") or "sheets")
        root_title = str(params.get("mergedRootTitle", "合并汇总") or "合并汇总")
        dst = _out_path(paths[0], out_dir, "_合并结果", ".xmind")
        out_p, msg = 批量合并多个Xmind.run(paths, output_path=dst, mode=mode, merged_root_title=root_title)
        return {"outputPath": str(out_p), "outputDir": str(out_p.parent), "message": msg}

    if feature == "diff":
        old_p = Path(params["oldPath"])
        new_p = Path(params["newPath"])
        dst = _out_path(new_p, out_dir, f"_对比_{old_p.stem}", ".txt")
        out_p, msg = 版本对比Diff.run(old_p, new_p, dst)
        return {"outputPath": str(out_p), "outputDir": str(out_p.parent), "message": msg}

    target = Path(req["path"])
    handler = _build_single_handler(feature, params, out_dir)

    if batch_mode or target.is_dir():
        if not target.is_dir():
            raise ValueError(f"文件夹批处理模式需要选择有效目录：{target}")
        if feature in ("excel_to_xmind", "decrypt"):
            raise ValueError("该功能不支持文件夹批处理模式，请切换单文件模式后选择对应文件")
        created_files: List[str] = []
        def _batch_fn(p: Path, target_dir: Path) -> Tuple[Optional[Path], str]:
            sub_handler = _build_single_handler(feature, params, str(target_dir))
            dst, m = sub_handler(p, None)
            if dst:
                created_files.append(str(dst))
            return dst, m
        out_root, summary = 文件夹批处理.run(target, _batch_fn, recursive=recursive, output_dir=out_dir or None)
        return {
            "outputPath": created_files[-1] if created_files else str(out_root),
            "outputDir": str(out_root),
            "files": created_files,
            "message": summary,
        }

    if not target.is_file():
        raise FileNotFoundError(f"找不到目标文件：{target}")

    out_p, msg = handler(target, None)
    return {
        "outputPath": str(out_p) if out_p else "",
        "outputDir": str(out_p.parent) if out_p else (out_dir or str(target.parent)),
        "message": msg,
    }


def dispatch(req: Dict[str, Any]) -> Dict[str, Any]:
    action = str(req.get("action", "")).strip()
    if action == "ping":
        import openpyxl
        import cryptography
        return {
            "engine": "loglens-xmind",
            "python": sys.version.split()[0],
            "openpyxl": getattr(openpyxl, "__version__", "bundled"),
            "cryptography": getattr(cryptography, "__version__", "bundled"),
            "featuresCount": 26,
        }
    if action == "list_library":
        files = 用例库全文检索.list_xmind_files(req["dir"], max_files=int(req.get("maxFiles", 500)))
        return {"dir": str(req["dir"]), "count": len(files), "files": files}
    if action == "search_library":
        return 用例库全文检索.search_library(req["dir"], str(req.get("query", "")), max_hits=int(req.get("maxHits", 200)))
    if action == "inspect":
        return _inspect(req)
    if action == "export_checklist":
        return _export_checklist(req)
    if action == "export_notes":
        return _export_notes(req)
    if action == "diff_data":
        return _diff_data(req)
    if action == "run_feature":
        return _run_feature(req)
    raise ValueError(f"未知操作：{action}")


def main() -> int:
    if len(sys.argv) >= 2 and sys.argv[1] == "--help":
        print("LogLens Xmind Toolbox Engine (22 features, JSON stdin/stdout)")
        return 0
    raw = sys.stdin.read().strip()
    if not raw:
        print(json.dumps({"ok": False, "error": "缺少输入参数"}, ensure_ascii=False))
        return 1
    try:
        req = json.loads(raw)
        res = dispatch(req)
        print(json.dumps({"ok": True, "result": res}, ensure_ascii=False))
        return 0
    except Exception as exc:
        print(
            json.dumps(
                {"ok": False, "error": str(exc), "trace": traceback.format_exc(limit=4)},
                ensure_ascii=False,
            )
        )
        return 1


if __name__ == "__main__":
    raise SystemExit(main())
