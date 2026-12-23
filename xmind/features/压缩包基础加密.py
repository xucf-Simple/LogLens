# -*- coding: utf-8 -*-
"""压缩包基础加密 / 解密 — 标准 WinZip AES-256 (AE-2) ZIP 加密。

基于 LogLens Win / Mac 内置的 cryptography 库实现（零额外平台原生扩展），
完全兼容 7-Zip、WinRAR、macOS 解压工具与 pyzipper。
注意：与 Xmind 客户端自带密码格式不互通。
"""

from __future__ import annotations

import datetime
import hashlib
import hmac
import os
import struct
import zipfile
import zlib
from pathlib import Path
from typing import Dict, List, Optional, Tuple

from cryptography.hazmat.primitives.ciphers import Cipher, algorithms, modes

from core.xmind_io import default_output_path, ensure_parent_dir

_AES_EXTRA_ID = 0x9901
_AES_STRENGTH_TO_KEYLEN = {1: 16, 2: 24, 3: 32}
_AES_STRENGTH_TO_SALTLEN = {1: 8, 2: 12, 3: 16}


def _dos_time_date(ts: float) -> Tuple[int, int]:
    dt = datetime.datetime.fromtimestamp(ts)
    year = max(1980, min(2107, dt.year))
    dos_time = (dt.hour << 11) | (dt.minute << 5) | (dt.second // 2)
    dos_date = ((year - 1980) << 9) | (dt.month << 5) | dt.day
    return dos_time, dos_date


def _aes_ctr_le_xor(key: bytes, data: bytes) -> bytes:
    """WinZip AES-CTR uses a 128-bit little-endian counter starting at 1."""
    if not data:
        return b""
    num_blocks = (len(data) + 15) // 16
    # Generate all little-endian counter blocks at once, encrypt with AES-ECB in C (fast!)
    counters = bytearray(num_blocks * 16)
    pack_into = struct.pack_into
    for i in range(num_blocks):
        pack_into("<QQ", counters, i * 16, i + 1, 0)
    encryptor = Cipher(algorithms.AES(key), modes.ECB()).encryptor()
    keystream = encryptor.update(bytes(counters)) + encryptor.finalize()
    # Fast chunked XOR via int.from_bytes
    chunk_size = 65536
    out = bytearray(len(data))
    for off in range(0, len(data), chunk_size):
        end = min(off + chunk_size, len(data))
        seg_len = end - off
        a = int.from_bytes(data[off:end], "little")
        b = int.from_bytes(keystream[off:end], "little")
        out[off:end] = (a ^ b).to_bytes(seg_len, "little")
    return bytes(out)


def _derive_keys(password: bytes, salt: bytes, key_len: int) -> Tuple[bytes, bytes, bytes]:
    dk = hashlib.pbkdf2_hmac("sha1", password, salt, 1000, dklen=2 * key_len + 2)
    return dk[:key_len], dk[key_len : 2 * key_len], dk[2 * key_len :]


def _parse_extra_fields(extra: bytes) -> Dict[int, bytes]:
    fields: Dict[int, bytes] = {}
    pos = 0
    n = len(extra)
    while pos + 4 <= n:
        hid, size = struct.unpack_from("<HH", extra, pos)
        pos += 4
        if pos + size > n:
            break
        fields[hid] = extra[pos : pos + size]
        pos += size
    return fields


def encrypt(
    src_path: str | Path,
    password: str,
    output_path: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    if not password:
        raise ValueError("加密密码不能为空")

    src = Path(src_path)
    if not src.exists() or not src.is_file():
        raise FileNotFoundError(f"找不到文件：{src}")

    raw = src.read_bytes()
    comp = zlib.compressobj(zlib.Z_DEFAULT_COMPRESSION, zlib.DEFLATED, -15)
    compressed = comp.compress(raw) + comp.flush()

    salt = os.urandom(16)
    enc_key, hmac_key, pwd_verify = _derive_keys(password.encode("utf-8"), salt, 32)
    ciphertext = _aes_ctr_le_xor(enc_key, compressed)
    auth_code = hmac.new(hmac_key, ciphertext, hashlib.sha1).digest()[:10]

    payload = salt + pwd_verify + ciphertext + auth_code
    arcname_bytes = src.name.encode("utf-8")
    dos_time, dos_date = _dos_time_date(src.stat().st_mtime)

    # AE-2 extra field (0x9901): data_len=7 -> ae_ver=2 (H), vendor='AE' (2s), strength=3 AES-256 (B), actual_method=8 DEFLATE (H)
    aes_extra = struct.pack("<HHH2sBH", _AES_EXTRA_ID, 7, 2, b"AE", 3, 8)
    flags = 0x0801  # Bit 0: encrypted, Bit 11: UTF-8 filename
    crc32_val = 0  # AE-2 mandates CRC=0 (authenticated by HMAC-SHA1-80)

    local_header = struct.pack(
        "<IHHHHHIIIHH",
        0x04034B50,
        51,  # Version needed 5.1 (AES)
        flags,
        99,  # Compression method 99 = WinZip AES
        dos_time,
        dos_date,
        crc32_val,
        len(payload),
        len(raw),
        len(arcname_bytes),
        len(aes_extra),
    ) + arcname_bytes + aes_extra

    cd_offset = len(local_header) + len(payload)
    central_header = struct.pack(
        "<IHHHHHHIIIHHHHHII",
        0x02014B50,
        (3 << 8) | 51,
        51,
        flags,
        99,
        dos_time,
        dos_date,
        crc32_val,
        len(payload),
        len(raw),
        len(arcname_bytes),
        len(aes_extra),
        0,
        0,
        0,
        0o100644 << 16,
        0,
    ) + arcname_bytes + aes_extra

    eocd = struct.pack(
        "<IHHHHIIH",
        0x06054B50,
        0,
        0,
        1,
        1,
        len(central_header),
        cd_offset,
        0,
    )

    dst = ensure_parent_dir(output_path or default_output_path(src, "_加密", ext=".zip"))
    dst.write_bytes(local_header + payload + central_header + eocd)
    return dst, f"已生成 AES-256 加密包：{dst.name}（请妥善保存密码）"


def decrypt(
    zip_path: str | Path,
    password: str,
    output_dir: Optional[str | Path] = None,
) -> Tuple[Path, str]:
    if not password:
        raise ValueError("解密密码不能为空")

    src = Path(zip_path)
    if not src.exists() or not src.is_file():
        raise FileNotFoundError(f"找不到加密包：{src}")

    out_dir = Path(output_dir) if output_dir else (src.parent / f"{src.stem}_已解密")
    out_dir.mkdir(parents=True, exist_ok=True)
    out_root = out_dir.resolve()

    raw_zip = src.read_bytes()
    pwd_bytes = password.encode("utf-8")
    extracted: List[str] = []

    with zipfile.ZipFile(src, "r") as zf:
        for info in zf.infolist():
            if info.is_dir():
                continue
            # Safe output path check (prevent Zip-Slip)
            target = (out_root / Path(info.filename)).resolve()
            if out_root not in target.parents and target != out_root:
                raise ValueError(f"压缩包内存在非法路径：{info.filename}")
            target.parent.mkdir(parents=True, exist_ok=True)

            if info.compress_type == 99:
                # Parse local header to locate exact encrypted payload
                lh_off = info.header_offset
                if raw_zip[lh_off : lh_off + 4] != b"PK\x03\x04":
                    raise ValueError(f"ZIP 本地头损坏：{info.filename}")
                fname_len, extra_len = struct.unpack_from("<HH", raw_zip, lh_off + 26)
                local_extra = raw_zip[lh_off + 30 + fname_len : lh_off + 30 + fname_len + extra_len]
                fields = _parse_extra_fields(local_extra)
                if _AES_EXTRA_ID not in fields:
                    fields = _parse_extra_fields(info.extra)
                if _AES_EXTRA_ID not in fields or len(fields[_AES_EXTRA_ID]) < 7:
                    raise ValueError(f"缺少 WinZip AES 元数据：{info.filename}")

                ae_ver, vendor, strength, actual_method = struct.unpack_from("<H2sBH", fields[_AES_EXTRA_ID], 0)
                if vendor != b"AE" or strength not in _AES_STRENGTH_TO_KEYLEN:
                    raise ValueError(f"不支持的 AES 加密规格：{info.filename}")

                key_len = _AES_STRENGTH_TO_KEYLEN[strength]
                salt_len = _AES_STRENGTH_TO_SALTLEN[strength]
                data_start = lh_off + 30 + fname_len + extra_len
                payload = raw_zip[data_start : data_start + info.compress_size]
                if len(payload) < salt_len + 2 + 10:
                    raise ValueError(f"加密数据不完整：{info.filename}")

                salt = payload[:salt_len]
                stored_verify = payload[salt_len : salt_len + 2]
                ciphertext = payload[salt_len + 2 : -10]
                stored_auth = payload[-10:]

                enc_key, hmac_key, calc_verify = _derive_keys(pwd_bytes, salt, key_len)
                if not hmac.compare_digest(stored_verify, calc_verify):
                    raise ValueError("解密密码错误")
                calc_auth = hmac.new(hmac_key, ciphertext, hashlib.sha1).digest()[:10]
                if not hmac.compare_digest(stored_auth, calc_auth):
                    raise ValueError("解密校验失败（密码错误或文件已损坏）")

                plain_compressed = _aes_ctr_le_xor(enc_key, ciphertext)
                if actual_method == 0:
                    plaintext = plain_compressed
                elif actual_method == 8:
                    plaintext = zlib.decompress(plain_compressed, -15)
                else:
                    raise ValueError(f"不支持的内部压缩方式：{actual_method}")

                if ae_ver == 1 and info.CRC:
                    if (zlib.crc32(plaintext) & 0xFFFFFFFF) != info.CRC:
                        raise ValueError("解压后 CRC32 校验失败")
                target.write_bytes(plaintext)
                extracted.append(info.filename)
            else:
                data = zf.read(info, pwd=pwd_bytes if (info.flag_bits & 0x1) else None)
                target.write_bytes(data)
                extracted.append(info.filename)

    return out_dir, f"已解密 {len(extracted)} 个文件到：{out_dir}"
