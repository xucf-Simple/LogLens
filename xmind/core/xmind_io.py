# -*- coding: utf-8 -*-
"""跨平台 .xmind 文件读写与节点遍历核心工具（Windows / macOS 通用）。

.xmind（Xmind 8 Update 9+ / Xmind 2020+ / 2024+ / 2026）本质上是
包含 content.json、metadata.json、manifest.json 的标准 ZIP 压缩包。
"""

from __future__ import annotations

import copy
import json
import os
import re
import uuid
import xml.etree.ElementTree as ET
import zipfile
from dataclasses import dataclass, field
from pathlib import Path
from typing import Any, Callable, Dict, Iterator, List, Optional, Tuple


TASK_PROVIDER = "org.xmind.ui.task"
PRIORITY_PREFIX = "priority-"


@dataclass
class NodeMeta:
    """扁平化提取后的单个节点信息，供导出、统计、对比复用。"""

    sheet_title: str
    path: List[str]  # 从根节点到当前节点的所有标题（不含根或按需切片）
    title: str
    depth: int
    is_leaf: bool
    priorities: List[str] = field(default_factory=list)  # 例如 ["priority-1"]
    task_status: Optional[str] = None  # "todo" / "done" / None
    labels: List[str] = field(default_factory=list)
    note: str = ""
    href: str = ""

    @property
    def priority_text(self) -> str:
        """把 priority-1 转成 P1，多个以逗号分隔。"""
        if not self.priorities:
            return ""
        out = []
        for p in self.priorities:
            if p.startswith(PRIORITY_PREFIX):
                out.append(f"P{p[len(PRIORITY_PREFIX):]}")
            else:
                out.append(p)
        return ",".join(out)

    @property
    def priority_numbers(self) -> List[int]:
        nums = []
        for p in self.priorities:
            m = re.match(r"^priority-(\d+)$", p)
            if m:
                nums.append(int(m.group(1)))
        return nums


def new_id() -> str:
    return str(uuid.uuid4())


def ensure_parent_dir(path: str | Path) -> Path:
    p = Path(path)
    p.parent.mkdir(parents=True, exist_ok=True)
    return p


def default_output_path(
    src_path: str | Path,
    suffix: str,
    ext: Optional[str] = None,
    output_dir: Optional[str | Path] = None,
) -> Path:
    """生成不覆盖原文件的默认输出路径。"""
    src = Path(src_path)
    target_dir = Path(output_dir) if output_dir else src.parent
    target_dir.mkdir(parents=True, exist_ok=True)
    new_ext = ext if ext is not None else src.suffix
    if new_ext and not new_ext.startswith("."):
        new_ext = f".{new_ext}"
    return target_dir / f"{src.stem}{suffix}{new_ext}"


def _local_tag(tag: str) -> str:
    return tag.rsplit("}", 1)[-1] if "}" in tag else tag


def _parse_legacy_topic(el: ET.Element) -> Dict[str, Any]:
    node: Dict[str, Any] = {
        "id": el.attrib.get("id") or new_id(),
        "title": "",
    }
    href = ""
    for k, v in el.attrib.items():
        if _local_tag(k) == "href" and v:
            href = v
    if href:
        node["href"] = href
    if el.attrib.get("branch") == "folded":
        node["branch"] = "folded"

    attached: List[Dict[str, Any]] = []
    markers: List[Dict[str, str]] = []
    labels: List[str] = []
    note_parts: List[str] = []

    for child in el:
        tag = _local_tag(child.tag)
        if tag == "title":
            node["title"] = "".join(child.itertext()).strip()
        elif tag == "marker-refs":
            for mr in child:
                if _local_tag(mr.tag) == "marker-ref":
                    mid = mr.attrib.get("marker-id", "")
                    if mid:
                        markers.append({"markerId": mid})
        elif tag == "labels":
            for lb in child:
                if _local_tag(lb.tag) == "label":
                    txt = "".join(lb.itertext()).strip()
                    if txt:
                        labels.append(txt)
        elif tag == "notes":
            plain = next((c for c in child if _local_tag(c.tag) == "plain"), None)
            if plain is not None:
                txt = "".join(plain.itertext()).strip()
                if txt:
                    note_parts.append(txt)
            else:
                txt = "".join(child.itertext()).strip()
                if txt:
                    note_parts.append(txt)
        elif tag == "img":
            for k, v in child.attrib.items():
                if _local_tag(k) == "src" and v:
                    node["image"] = {"src": v}
                    break
        elif tag == "children":
            for topics_el in child:
                if _local_tag(topics_el.tag) == "topics":
                    t_type = topics_el.attrib.get("type", "attached")
                    if t_type == "attached":
                        for t in topics_el:
                            if _local_tag(t.tag) == "topic":
                                attached.append(_parse_legacy_topic(t))

    if markers:
        node["markers"] = markers
    if labels:
        node["labels"] = labels
    if note_parts:
        node["notes"] = {"plain": {"content": "\n".join(note_parts)}}
    if attached:
        node["children"] = {"attached": attached}
    return node


def _parse_legacy_content_xml(xml_bytes: bytes) -> List[Dict[str, Any]]:
    root = ET.fromstring(xml_bytes)
    sheets: List[Dict[str, Any]] = []
    for idx, el in enumerate(root):
        if _local_tag(el.tag) != "sheet":
            continue
        sheet_title = f"画布 {idx + 1}"
        root_topic: Optional[Dict[str, Any]] = None
        for child in el:
            tag = _local_tag(child.tag)
            if tag == "title":
                txt = "".join(child.itertext()).strip()
                if txt:
                    sheet_title = txt
            elif tag == "topic" and root_topic is None:
                root_topic = _parse_legacy_topic(child)
        if root_topic is not None:
            sheets.append({
                "id": el.attrib.get("id") or new_id(),
                "class": "sheet",
                "title": sheet_title,
                "rootTopic": root_topic,
            })
    return sheets


def load_xmind_data(xmind_path: str | Path) -> Tuple[List[Dict[str, Any]], Dict[str, bytes], List[zipfile.ZipInfo]]:
    """读取 .xmind 中的 content.json（自动兼容旧版 Xmind 8 content.xml）以及其余 ZIP 条目。"""
    path = Path(xmind_path)
    if not path.exists():
        raise FileNotFoundError(f"找不到文件：{path}")
    if not zipfile.is_zipfile(path):
        raise ValueError(f"文件不是有效的 ZIP/.xmind 格式：{path}")

    extras: Dict[str, bytes] = {}
    infos: List[zipfile.ZipInfo] = []
    content_data: Optional[List[Dict[str, Any]]] = None
    legacy_xml_bytes: Optional[bytes] = None

    with zipfile.ZipFile(path, "r") as zf:
        for info in zf.infolist():
            infos.append(info)
            raw = zf.read(info.filename)
            if info.filename == "content.json":
                content_data = json.loads(raw.decode("utf-8"))
            elif info.filename == "content.xml":
                legacy_xml_bytes = raw
                extras[info.filename] = raw
            else:
                extras[info.filename] = raw

    if content_data is None and legacy_xml_bytes is not None:
        content_data = _parse_legacy_content_xml(legacy_xml_bytes)
        if not content_data:
            raise ValueError(f"旧版 content.xml 未解析到有效画布：{path.name}")

    if content_data is None:
        raise ValueError(f"该 .xmind 文件不包含 content.json 或 content.xml：{path.name}")
    return content_data, extras, infos


def save_xmind_data(
    dst_path: str | Path,
    content_data: List[Dict[str, Any]],
    extras: Optional[Dict[str, bytes]] = None,
    infos: Optional[List[zipfile.ZipInfo]] = None,
) -> Path:
    """无损回写 .xmind 文件；若未提供原包条目，则生成最小合规 .xmind。"""
    dst = ensure_parent_dir(dst_path)
    tmp = dst.with_name(f".{dst.name}.{os.getpid()}.tmp")
    content_bytes = json.dumps(content_data, ensure_ascii=False, separators=(",", ":")).encode("utf-8")

    try:
        with zipfile.ZipFile(tmp, "w", compression=zipfile.ZIP_DEFLATED) as zf:
            if infos is not None and extras is not None:
                written_content = False
                for info in infos:
                    new_info = zipfile.ZipInfo(filename=info.filename, date_time=info.date_time)
                    new_info.compress_type = info.compress_type
                    new_info.external_attr = info.external_attr
                    if info.filename == "content.json":
                        zf.writestr(new_info, content_bytes)
                        written_content = True
                    elif info.filename in extras:
                        zf.writestr(new_info, extras[info.filename])
                if not written_content:
                    zf.writestr("content.json", content_bytes)
            else:
                manifest = {
                    "file-entries": {
                        "content.json": {},
                        "metadata.json": {},
                    }
                }
                metadata = {
                    "creator": {"name": "XmindTools", "version": "1.0.0"}
                }
                zf.writestr("content.json", content_bytes)
                zf.writestr("metadata.json", json.dumps(metadata, ensure_ascii=False).encode("utf-8"))
                zf.writestr("manifest.json", json.dumps(manifest, ensure_ascii=False).encode("utf-8"))
        os.replace(tmp, dst)
    except Exception:
        if tmp.exists():
            tmp.unlink(missing_ok=True)
        raise

    return dst


def build_minimal_sheet(title: str, root_title: str, attached: Optional[List[Dict[str, Any]]] = None) -> Dict[str, Any]:
    """构建一个最小合规的 Xmind 画布（Sheet）。"""
    root_topic: Dict[str, Any] = {
        "id": new_id(),
        "class": "topic",
        "title": root_title,
        "structureClass": "org.xmind.ui.logic.right",
    }
    if attached:
        root_topic["children"] = {"attached": attached}
    return {
        "id": new_id(),
        "class": "sheet",
        "title": title,
        "rootTopic": root_topic,
    }


def make_topic(
    title: str,
    children: Optional[List[Dict[str, Any]]] = None,
    priority: Optional[int] = None,
    task_status: Optional[str] = None,
    labels: Optional[List[str]] = None,
    note: str = "",
    href: str = "",
    folded: bool = False,
) -> Dict[str, Any]:
    node: Dict[str, Any] = {
        "id": new_id(),
        "title": title,
    }
    if priority is not None and 1 <= priority <= 9:
        node["markers"] = [{"markerId": f"{PRIORITY_PREFIX}{priority}"}]
    if task_status in ("todo", "done"):
        node["extensions"] = [
            {"provider": TASK_PROVIDER, "content": {"status": task_status}}
        ]
    if labels:
        node["labels"] = [str(x).strip() for x in labels if str(x).strip()]
    if note:
        node["notes"] = {"plain": {"content": note}}
    if href:
        node["href"] = href
    if folded:
        node["branch"] = "folded"
    if children:
        node["children"] = {"attached": children}
    return node


def get_attached(node: Dict[str, Any]) -> List[Dict[str, Any]]:
    children = node.get("children")
    if isinstance(children, dict):
        attached = children.get("attached")
        if isinstance(attached, list):
            return attached
    return []


def get_priorities(node: Dict[str, Any]) -> List[str]:
    markers = node.get("markers")
    if not isinstance(markers, list):
        return []
    out = []
    for m in markers:
        if isinstance(m, dict):
            mid = m.get("markerId", "")
            if isinstance(mid, str) and mid.startswith(PRIORITY_PREFIX):
                out.append(mid)
    return out


def set_priority(node: Dict[str, Any], priority: Optional[int]) -> None:
    """设置单一优先级（1..9），传 None 表示清除所有优先级标记（保留其他 marker）。"""
    markers = node.get("markers")
    kept = []
    if isinstance(markers, list):
        kept = [
            m for m in markers
            if not (isinstance(m, dict) and str(m.get("markerId", "")).startswith(PRIORITY_PREFIX))
        ]
    if priority is not None:
        if not (1 <= priority <= 9):
            raise ValueError(f"优先级必须在 1~9 之间，当前为：{priority}")
        kept.insert(0, {"markerId": f"{PRIORITY_PREFIX}{priority}"})
    if kept:
        node["markers"] = kept
    else:
        node.pop("markers", None)


def get_task_status(node: Dict[str, Any]) -> Optional[str]:
    exts = node.get("extensions")
    if not isinstance(exts, list):
        return None
    for ext in exts:
        if isinstance(ext, dict) and ext.get("provider") == TASK_PROVIDER:
            content = ext.get("content")
            if isinstance(content, dict):
                return str(content.get("status", "todo"))
            return "todo"
    return None


def remove_task_extension(node: Dict[str, Any]) -> int:
    exts = node.get("extensions")
    if not isinstance(exts, list):
        return 0
    kept = [
        e for e in exts
        if not (isinstance(e, dict) and e.get("provider") == TASK_PROVIDER)
    ]
    removed = len(exts) - len(kept)
    if kept:
        node["extensions"] = kept
    else:
        node.pop("extensions", None)
    return removed


def add_task_extension(node: Dict[str, Any], status: str = "todo") -> bool:
    if status not in ("todo", "done"):
        status = "todo"
    if get_task_status(node) is not None:
        return False
    exts = node.setdefault("extensions", [])
    exts.append({"provider": TASK_PROVIDER, "content": {"status": status}})
    return True


def get_labels(node: Dict[str, Any]) -> List[str]:
    labels = node.get("labels")
    if isinstance(labels, list):
        return [str(x) for x in labels if str(x).strip()]
    return []


def get_note(node: Dict[str, Any]) -> str:
    notes = node.get("notes")
    if isinstance(notes, dict):
        plain = notes.get("plain")
        if isinstance(plain, dict):
            return str(plain.get("content", ""))
        realhtml = notes.get("realHTML")
        if isinstance(realhtml, dict):
            html = str(realhtml.get("content", ""))
            return re.sub(r"<[^>]+>", "", html).strip()
    return ""


def get_href(node: Dict[str, Any]) -> str:
    href = node.get("href")
    return str(href) if href else ""


def walk_topics(
    root: Dict[str, Any],
    callback: Callable[[Dict[str, Any], List[str], bool, int], Any],
    include_root: bool = True,
) -> None:
    """深度优先遍历 attached 子树。"""

    def _dfs(node: Dict[str, Any], path: List[str], depth: int) -> None:
        title = str(node.get("title", ""))
        attached = get_attached(node)
        is_leaf = len(attached) == 0
        cur_path = path + [title]
        if include_root or depth > 0:
            callback(node, cur_path, is_leaf, depth)
        for child in attached:
            if isinstance(child, dict):
                _dfs(child, cur_path, depth + 1)

    _dfs(root, [], 0)


def iter_node_metas(content_data: List[Dict[str, Any]], include_root: bool = False) -> Iterator[NodeMeta]:
    """遍历所有画布并返回 NodeMeta。"""
    for idx, sheet in enumerate(content_data):
        sheet_title = str(sheet.get("title") or f"画布 {idx + 1}")
        root = sheet.get("rootTopic")
        if not isinstance(root, dict):
            continue
        collected: List[NodeMeta] = []

        def _collect(node: Dict[str, Any], path: List[str], is_leaf: bool, depth: int) -> None:
            collected.append(
                NodeMeta(
                    sheet_title=sheet_title,
                    path=path,
                    title=str(node.get("title", "")),
                    depth=depth,
                    is_leaf=is_leaf,
                    priorities=get_priorities(node),
                    task_status=get_task_status(node),
                    labels=get_labels(node),
                    note=get_note(node),
                    href=get_href(node),
                )
            )

        walk_topics(root, _collect, include_root=include_root)
        yield from collected


def clone_topic_with_new_ids(node: Dict[str, Any]) -> Dict[str, Any]:
    """深拷贝节点并重新生成所有 id，避免合并后 id 冲突。"""
    cloned = copy.deepcopy(node)

    def _reassign(n: Dict[str, Any]) -> None:
        if "id" in n:
            n["id"] = new_id()
        for child in get_attached(n):
            if isinstance(child, dict):
                _reassign(child)
        detached = n.get("children", {}).get("detached", []) if isinstance(n.get("children"), dict) else []
        for child in detached:
            if isinstance(child, dict):
                _reassign(child)

    _reassign(cloned)
    return cloned


def find_xmind_files(folder: str | Path, recursive: bool = False) -> List[Path]:
    """查找目录中的 .xmind 文件，跳过隐藏临时文件。"""
    root = Path(folder)
    if not root.is_dir():
        raise NotADirectoryError(f"不是有效文件夹：{root}")
    pattern = "**/*.xmind" if recursive else "*.xmind"
    files = [
        p for p in root.glob(pattern)
        if p.is_file() and not p.name.startswith(".") and not p.name.startswith("~$")
    ]
    return sorted(files, key=lambda x: str(x).lower())


def parse_priority_input(text: str) -> Optional[int]:
    """把 'P1' / 'p1' / '1' / '优先级1' 解析为整数 1..9，空/无 返回 None。"""
    s = (text or "").strip().lower()
    if not s or s in ("无", "none", "clear", "清除", "0"):
        return None
    m = re.match(r"^(?:p|priority-?|优先级)?\s*([1-9])$", s)
    if not m:
        raise ValueError(f"无法识别的优先级：{text}（请填写 P1~P9、1~9 或留空）")
    return int(m.group(1))
