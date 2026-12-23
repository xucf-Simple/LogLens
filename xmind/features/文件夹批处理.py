# -*- coding: utf-8 -*-
"""文件夹批处理 — 对整个文件夹内的所有 .xmind 批量执行任意单文件功能。"""

from __future__ import annotations

from pathlib import Path
from typing import Callable, List, Optional, Tuple

from core.xmind_io import find_xmind_files


def run(
    folder_path: str | Path,
    handler: Callable[[Path, Path], Tuple[Optional[Path], str]],
    recursive: bool = False,
    output_dir: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    """
    handler(src_file, target_dir) -> (dst_file, msg)
    默认将结果输出到 <folder_path>/_批处理输出，不覆盖原文件。
    """
    folder = Path(folder_path)
    files = find_xmind_files(folder, recursive=recursive)
    if not files:
        raise ValueError(f"文件夹内未找到任何 .xmind 文件：{folder}")

    out_root = Path(output_dir) if output_dir else (folder / "_批处理输出")
    out_root.mkdir(parents=True, exist_ok=True)

    ok_count = 0
    fail_logs: List[str] = []

    for f in files:
        # 避免重复处理输出目录里的文件
        try:
            if out_root in f.parents:
                continue
        except ValueError:
            pass
        rel_parent = f.parent.relative_to(folder) if recursive else Path(".")
        target_dir = out_root / rel_parent
        target_dir.mkdir(parents=True, exist_ok=True)
        try:
            handler(f, target_dir)
            ok_count += 1
        except Exception as exc:
            fail_logs.append(f"  [失败] {f.name}: {exc}")

    summary = f"批处理完成：成功 {ok_count} 个，失败 {len(fail_logs)} 个（输出目录：{out_root}）"
    if fail_logs:
        summary += "\n" + "\n".join(fail_logs)
    return out_root, summary
