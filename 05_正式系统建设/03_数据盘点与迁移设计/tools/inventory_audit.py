#!/usr/bin/env python3
"""Read-only inventory for the CCC migration package.

The script never modifies source data. Embedded data URLs are decoded only in
an operating-system temporary directory, hashed, and then deleted.
"""

from __future__ import annotations

import argparse
import base64
import csv
import hashlib
import json
import os
import posixpath
import re
import tempfile
import zipfile
from collections import Counter, defaultdict
from datetime import date, datetime, timedelta
from pathlib import Path
from typing import Any, Dict, Iterable, List, Optional, Sequence, Tuple
from xml.etree import ElementTree as ET


SCRIPT_PATH = Path(__file__).resolve()
REPO_ROOT = SCRIPT_PATH.parents[3]
DEFAULT_DATA_JSON = REPO_ROOT / "02_源码" / "data.json"
DEFAULT_SOURCE_ROOT = REPO_ROOT / "04_源数据"
DEFAULT_OUTPUT_DIR = SCRIPT_PATH.parents[1] / "盘点产物"

CERT_TOTAL_WORKBOOK = "04_源数据/CCC证书总台账-0930.xlsx"
WEIKAI_WORKBOOK = "04_源数据/威凯证书台账.xlsx"
EXTERNAL_CERTIFICATE_WORKBOOK = "04_源数据/证书台账.xlsx"
CERT_CLASSIFICATION_WORKBOOK = "04_源数据/相关附件/证书分类统计表.xlsx"

PRODUCT_NAMES = [
    "塑料安装盒",
    "智能坐便器",
    "燃气管",
    "配电箱",
    "电动晾衣架",
    "反渗透净饮机",
    "管线机",
    "广宣品",
]

MAIN_NS = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
REL_NS = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
PKG_REL_NS = "http://schemas.openxmlformats.org/package/2006/relationships"
NS = {"m": MAIN_NS, "r": REL_NS, "pr": PKG_REL_NS}

KNOWN_HEADER_TOKENS = (
    "序号",
    "证书编号",
    "产品名称",
    "类别",
    "证书数量",
    "发证日期",
    "有效期",
    "生产企业",
)

PRIMARY_KEY_HEADERS = ("证书编号", "CCC证书编号", "证书号")
DATE_HEADER_TOKENS = ("日期", "有效期", "时间")

SEVERITY_ORDER = {"P0": 0, "P1": 1, "P2": 2, "INFO": 3}


def sha256_bytes(value: bytes) -> str:
    digest = hashlib.sha256()
    digest.update(value)
    return digest.hexdigest()


def sha256_path(path: Path) -> str:
    digest = hashlib.sha256()
    with path.open("rb") as handle:
        for chunk in iter(lambda: handle.read(1024 * 1024), b""):
            digest.update(chunk)
    return digest.hexdigest()


def normalize_text(value: Any) -> str:
    if value is None:
        return ""
    text = str(value).replace("\u3000", " ").replace("\xa0", " ")
    return re.sub(r"\s+", " ", text).strip()


def normalize_header(value: Any) -> str:
    text = normalize_text(value)
    return re.sub(r"[\s/／()（）:：\-—_]+", "", text).lower()


def normalize_certificate_number(value: Any) -> str:
    return re.sub(r"[\s\-—]", "", normalize_text(value)).upper()


def safe_identifier(value: str) -> str:
    cleaned = re.sub(r"[^A-Za-z0-9._-]+", "_", value)
    return cleaned[:120] or "file"


def detect_mime(prefix: bytes, extension: str) -> str:
    ext = extension.lower().lstrip(".")
    if prefix.startswith(b"%PDF"):
        return "application/pdf"
    if prefix.startswith(b"PK\x03\x04"):
        return "application/zip"
    if prefix.startswith(b"\xd0\xcf\x11\xe0"):
        return "application/x-ole-storage"
    if prefix.startswith(b"\x89PNG"):
        return "image/png"
    if prefix.startswith(b"\xff\xd8\xff"):
        return "image/jpeg"
    return {
        "pdf": "application/pdf",
        "xlsx": "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        "doc": "application/msword",
        "docx": "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        "png": "image/png",
        "jpg": "image/jpeg",
        "jpeg": "image/jpeg",
    }.get(ext, "application/octet-stream")


def parse_data_url(value: str) -> Tuple[str, str, bool]:
    if not value:
        return "", "", False
    if not value.startswith("data:") or "," not in value:
        raise ValueError("data URL is missing an explicit media type and comma")
    metadata, payload = value.split(",", 1)
    metadata = metadata[5:]
    parts = metadata.split(";")
    media_type = parts[0] or "text/plain"
    is_base64 = any(part.lower() == "base64" for part in parts[1:])
    return media_type, payload, is_base64


def issue(
    severity: str,
    code: str,
    object_type: str,
    object_id: str,
    message: str,
    owner_hint: str,
) -> Dict[str, str]:
    return {
        "severity": severity,
        "code": code,
        "object_type": object_type,
        "object_id": object_id,
        "message": message,
        "owner_hint": owner_hint,
    }


def write_json(path: Path, value: Any) -> None:
    path.write_text(
        json.dumps(value, ensure_ascii=False, indent=2) + "\n",
        encoding="utf-8",
    )


def write_csv(path: Path, rows: Sequence[Dict[str, Any]], fieldnames: Sequence[str]) -> None:
    with path.open("w", encoding="utf-8", newline="") as handle:
        writer = csv.DictWriter(handle, fieldnames=fieldnames, lineterminator="\n")
        writer.writeheader()
        for row in rows:
            writer.writerow({key: row.get(key, "") for key in fieldnames})


def inventory_sources(source_root: Path) -> Tuple[List[Dict[str, Any]], List[Dict[str, Any]]]:
    files: List[Dict[str, Any]] = []
    for path in sorted(source_root.rglob("*")):
        if not path.is_file():
            continue
        digest = sha256_path(path)
        files.append(
            {
                "relative_path": path.relative_to(source_root).as_posix(),
                "bytes": path.stat().st_size,
                "sha256": digest,
                "extension": path.suffix.lower().lstrip("."),
            }
        )

    by_hash: Dict[str, List[str]] = defaultdict(list)
    for row in files:
        by_hash[row["sha256"]].append(row["relative_path"])

    issues: List[Dict[str, str]] = []
    for row in files:
        duplicates = by_hash[row["sha256"]]
        row["duplicate_count"] = len(duplicates)
        row["duplicate_paths"] = " | ".join(duplicates)
        if len(duplicates) > 1 and duplicates[0] == row["relative_path"]:
            issues.append(
                issue(
                    "P2",
                    "SRC-001",
                    "source_file",
                    row["relative_path"],
                    "源目录存在字节完全相同的重复副本，应确认保留路径。",
                    "数据责任人",
                )
            )
    return files, issues


def inventory_json_shape(data: Dict[str, Any]) -> Dict[str, Any]:
    fields: Dict[str, Any] = {}
    for key, value in data.items():
        if isinstance(value, list):
            element_types = Counter(type(item).__name__ for item in value)
            key_counts: Counter = Counter()
            for item in value:
                if isinstance(item, dict):
                    key_counts.update(item.keys())
            fields[key] = {
                "type": "array",
                "count": len(value),
                "element_types": dict(element_types),
                "object_key_frequency": dict(sorted(key_counts.items())),
            }
        elif isinstance(value, dict):
            fields[key] = {
                "type": "object",
                "count": len(value),
                "keys": sorted(value.keys()),
            }
        else:
            fields[key] = {"type": type(value).__name__}
    return fields


def list_has_inconsistent_types(items: Iterable[Any]) -> Dict[str, Dict[str, int]]:
    counts: Dict[str, Counter] = defaultdict(Counter)
    for item in items:
        if isinstance(item, dict):
            for key, value in item.items():
                counts[key][type(value).__name__] += 1
    return {
        key: dict(sorted(value.items()))
        for key, value in sorted(counts.items())
        if len(value) > 1
    }


def object_field_types(items: Iterable[Any]) -> Dict[str, Dict[str, int]]:
    counts: Dict[str, Counter] = defaultdict(Counter)
    for item in items:
        if isinstance(item, dict):
            for key, value in item.items():
                counts[key][type(value).__name__] += 1
    return {
        key: dict(sorted(value.items()))
        for key, value in sorted(counts.items())
    }


def fingerprint_values(values: Iterable[str]) -> str:
    normalized = sorted(value for value in values if value)
    return sha256_bytes("\n".join(normalized).encode("utf-8"))


def decode_embedded_files(
    data: Dict[str, Any],
    source_files: Sequence[Dict[str, Any]],
    temp_root: Path,
) -> Tuple[List[Dict[str, Any]], List[Dict[str, str]]]:
    source_by_hash: Dict[str, List[str]] = defaultdict(list)
    source_by_name: Dict[str, List[str]] = defaultdict(list)
    for row in source_files:
        source_by_hash[row["sha256"]].append(row["relative_path"])
        source_by_name[row["relative_path"].rsplit("/", 1)[-1]].append(row["relative_path"])

    rows: List[Dict[str, Any]] = []
    issues: List[Dict[str, str]] = []
    file_ids = Counter()
    file_names: Dict[str, set] = defaultdict(set)
    hash_groups: Dict[str, List[str]] = defaultdict(list)
    product_names = set(PRODUCT_NAMES)

    for index, record in enumerate(data.get("files", [])):
        file_id = str(record.get("id") or f"__missing_id_{index}")
        file_ids[file_id] += 1
        extension = normalize_text(record.get("ext")).lower()
        name = normalize_text(record.get("name"))
        tags = [normalize_text(tag) for tag in record.get("tags", [])]
        product_hits = [tag for tag in tags if tag in product_names]
        payload_value = record.get("data") or ""
        has_payload = isinstance(payload_value, str) and payload_value.startswith("data:")
        decoded_path = ""
        decoded_bytes: Optional[int] = None
        digest = ""
        data_url_mime = ""
        detected_mime = ""
        source_match = ""

        if has_payload:
            try:
                data_url_mime, payload, is_base64 = parse_data_url(payload_value)
                if is_base64:
                    compact_payload = re.sub(r"\s+", "", payload)
                    raw = base64.b64decode(compact_payload, validate=True)
                else:
                    raw = payload.encode("utf-8")
                decoded_path = temp_root / f"{index:03d}_{safe_identifier(file_id)}.{safe_identifier(extension) or 'bin'}"
                decoded_path.write_bytes(raw)
                decoded_bytes = len(raw)
                digest = sha256_bytes(raw)
                detected_mime = detect_mime(raw[:16], extension)
                source_match = " | ".join(source_by_hash.get(digest, []))
                hash_groups[digest].append(file_id)
                file_names[name].add(digest)
                declared_kb = float(record.get("size") or 0)
                actual_kb = decoded_bytes / 1024
                tolerance = max(2.0, declared_kb * 0.03)
                if declared_kb and abs(declared_kb - actual_kb) > tolerance:
                    issues.append(
                        issue(
                            "P2",
                            "FILE-001",
                            "file",
                            file_id,
                            "登记大小与解码后大小偏差超过容差。",
                            "系统管理员",
                        )
                    )
                mime_matches_extension = (
                    extension == "pdf"
                    and detected_mime == "application/pdf"
                ) or (
                    extension in ("xlsx", "docx")
                    and detected_mime == "application/zip"
                ) or (
                    extension == "doc"
                    and detected_mime == "application/x-ole-storage"
                )
                if extension in ("pdf", "xlsx", "doc", "docx") and not mime_matches_extension:
                    issues.append(
                        issue(
                            "P1",
                            "FILE-002",
                            "file",
                            file_id,
                            "扩展名与文件头识别出的类型不一致。",
                            "数据责任人",
                        )
                    )
            except Exception as exc:  # noqa: BLE001 - report malformed records
                issues.append(
                    issue(
                        "P0",
                        "FILE-003",
                        "file",
                        file_id,
                        f"内嵌文件无法解码：{type(exc).__name__}。",
                        "系统管理员",
                    )
                )
        else:
            if record.get("tooLarge") is True:
                issues.append(
                    issue(
                        "P0",
                        "FILE-004",
                        "file",
                        file_id,
                        "文件仅有登记元数据且标记 tooLarge，包内没有可恢复原件；文件名匹配也不能替代哈希核验。",
                        "数据责任人",
                    )
                )
            else:
                issues.append(
                    issue(
                        "P0",
                        "FILE-005",
                        "file",
                        file_id,
                        "文件既无内嵌 payload，也未标记 tooLarge，来源不明。",
                        "系统管理员",
                    )
                )
            if name in source_by_name:
                source_match = "NAME_ONLY: " + " | ".join(source_by_name[name])

        rows.append(
            {
                "id": file_id,
                "name": name,
                "extension": extension,
                "declared_kb": record.get("size", ""),
                "has_payload": str(has_payload).lower(),
                "too_large": str(record.get("tooLarge") is True).lower(),
                "decoded_bytes": decoded_bytes if decoded_bytes is not None else "",
                "sha256": digest,
                "data_url_mime": data_url_mime,
                "detected_mime": detected_mime,
                "source_exact_match": source_match,
                "product_scope": " | ".join(product_hits) if product_hits else "UNSCOPED",
                "tags": " | ".join(tags),
                "folder": record.get("folder", ""),
                "sub": record.get("sub", ""),
            }
        )

    for file_id, count in file_ids.items():
        if count > 1:
            issues.append(
                issue("P0", "FILE-006", "file", file_id, "文件 ID 不唯一。", "系统管理员")
            )
    for name, digests in file_names.items():
        if len(digests) > 1:
            issues.append(
                issue(
                    "P1",
                    "FILE-007",
                    "file_name",
                    name,
                    "同名文件存在多个不同哈希，需确认是否为不同版本。",
                    "数据责任人",
                )
            )
    for digest, ids in hash_groups.items():
        if len(ids) > 1:
            issues.append(
                issue(
                    "P2",
                    "FILE-008",
                    "file_hash",
                    digest,
                    "多个文件登记指向完全相同的原件，可去重存储但需保留全部业务引用。",
                    "系统管理员",
                )
            )

    source_hashes = set(source_by_hash)
    decoded_hashes = set(hash_groups)
    for source in source_files:
        if source["sha256"] not in decoded_hashes:
            issues.append(
                issue(
                    "P1",
                    "FILE-009",
                    "source_file",
                    source["relative_path"],
                    "源目录文件未在 data.json 的内嵌文件哈希中找到对应项，需确认是否应迁移。",
                    "数据责任人",
                )
            )

    summary = {
        "registered_files": len(rows),
        "embedded_files": sum(row["has_payload"] == "true" for row in rows),
        "metadata_only_files": sum(row["has_payload"] == "false" for row in rows),
        "too_large_files": sum(row["too_large"] == "true" for row in rows),
        "decoded_bytes": sum(row["decoded_bytes"] for row in rows if row["decoded_bytes"] != ""),
        "unique_decoded_hashes": len(decoded_hashes),
        "source_files": len(source_files),
        "source_unique_hashes": len(source_hashes),
        "source_exact_matches": len(source_hashes & decoded_hashes),
        "files_without_source_hash_match": len(decoded_hashes - source_hashes),
    }
    return rows, issues + [issue("INFO", "SUMMARY", "file_inventory", "", json.dumps(summary, ensure_ascii=False), "")]


def inventory_inline_assets(
    data: Dict[str, Any], temp_root: Path
) -> Tuple[List[Dict[str, Any]], List[Dict[str, str]], Dict[str, Any]]:
    rows: List[Dict[str, Any]] = []
    issues: List[Dict[str, str]] = []
    product_by_icon = {
        normalize_text(product.get("iconKey")): normalize_text(product.get("name"))
        for product in data.get("products", [])
        if isinstance(product, dict)
    }
    sources: List[Tuple[str, str, str]] = [
        ("icons", normalize_text(key), value)
        for key, value in sorted(data.get("icons", {}).items())
    ]
    for product in data.get("products", []):
        if not isinstance(product, dict):
            continue
        image = product.get("img")
        if isinstance(image, str) and image.startswith("data:"):
            sources.append(
                (
                    "products.img",
                    normalize_text(product.get("id")),
                    image,
                )
            )
    for index, (source_path, owner_key, data_url) in enumerate(sources):
        try:
            media_type, payload, is_base64 = parse_data_url(data_url)
            if not is_base64:
                raise ValueError("inline asset is not base64 encoded")
            raw = base64.b64decode(re.sub(r"\s+", "", payload), validate=True)
            temp_path = temp_root / f"asset_{index:03d}_{safe_identifier(owner_key)}.bin"
            temp_path.write_bytes(raw)
            detected_mime = detect_mime(raw[:16], media_type.split("/")[-1])
            rows.append(
                {
                    "source_path": source_path,
                    "owner_key": owner_key,
                    "product_name": product_by_icon.get(owner_key, owner_key)
                    if source_path == "icons"
                    else next(
                        (
                            normalize_text(product.get("name"))
                            for product in data.get("products", [])
                            if normalize_text(product.get("id")) == owner_key
                        ),
                        owner_key,
                    ),
                    "data_url_mime": media_type,
                    "detected_mime": detected_mime,
                    "bytes": len(raw),
                    "sha256": sha256_bytes(raw),
                }
            )
            if media_type.startswith("image/") and not detected_mime.startswith("image/"):
                issues.append(
                    issue(
                        "P1",
                        "ASSET-001",
                        "inline_asset",
                        f"{source_path}:{owner_key}",
                        "Data URL 声明为图片，但文件头不是可识别的图片格式。",
                        "系统管理员",
                    )
                )
        except Exception as exc:  # noqa: BLE001 - report malformed records
            issues.append(
                issue(
                    "P1",
                    "ASSET-002",
                    "inline_asset",
                    f"{source_path}:{owner_key}",
                    f"内嵌资源无法解码：{type(exc).__name__}。",
                    "系统管理员",
                )
            )
    summary = {
        "count": len(rows),
        "bytes": sum(row["bytes"] for row in rows),
        "unique_hashes": len({row["sha256"] for row in rows}),
        "types": dict(sorted(Counter(row["detected_mime"] for row in rows).items())),
    }
    return rows, issues, summary


def split_cell_ref(reference: str) -> Tuple[str, int]:
    match = re.fullmatch(r"([A-Z]+)(\d+)", reference)
    if not match:
        return reference, 0
    return match.group(1), int(match.group(2))


def excel_column_index(column: str) -> int:
    result = 0
    for char in column:
        result = result * 26 + (ord(char) - ord("A") + 1)
    return result


def column_label(index: int) -> str:
    label = ""
    while index:
        index, remainder = divmod(index - 1, 26)
        label = chr(ord("A") + remainder) + label
    return label


def is_date_format(number_format_id: str, custom_formats: Dict[str, str]) -> bool:
    builtin = {
        "14",
        "15",
        "16",
        "17",
        "18",
        "19",
        "20",
        "21",
        "22",
        "27",
        "28",
        "29",
        "30",
        "31",
        "32",
        "33",
        "34",
        "35",
        "36",
        "45",
        "46",
        "47",
        "50",
        "51",
        "52",
        "53",
        "54",
        "55",
        "56",
        "57",
        "58",
    }
    if number_format_id in builtin:
        return True
    custom = custom_formats.get(number_format_id, "")
    lowered = custom.lower()
    return bool(re.search(r"[ymdhis]", lowered)) and not any(
        token in lowered for token in ("general", "text", "@")
    )


def convert_excel_serial(value: str, date_1904: bool) -> Optional[str]:
    try:
        serial = float(value)
    except (TypeError, ValueError):
        return None
    base = datetime(1904, 1, 1) if date_1904 else datetime(1899, 12, 30)
    try:
        return (base + timedelta(days=serial)).date().isoformat()
    except (OverflowError, ValueError):
        return None


def parse_date_value(value: str) -> Optional[str]:
    text = normalize_text(value)
    if not text:
        return None
    text = text.replace("年", "-").replace("月", "-").replace("日", "")
    for fmt in (
        "%Y.%m.%d",
        "%Y-%m-%d",
        "%Y/%m/%d",
        "%Y.%m.%d %H:%M:%S",
        "%Y-%m-%d %H:%M:%S",
    ):
        try:
            return datetime.strptime(text, fmt).date().isoformat()
        except ValueError:
            continue
    return None


def xml_text(element: ET.Element) -> str:
    return "".join(node.text or "" for node in element.iter(f"{{{MAIN_NS}}}t"))


def read_shared_strings(archive: zipfile.ZipFile) -> List[str]:
    path = "xl/sharedStrings.xml"
    if path not in archive.namelist():
        return []
    root = ET.fromstring(archive.read(path))
    return [xml_text(item) for item in root.findall("m:si", NS)]


def read_styles(archive: zipfile.ZipFile) -> Tuple[List[str], Dict[str, str]]:
    path = "xl/styles.xml"
    if path not in archive.namelist():
        return [], {}
    root = ET.fromstring(archive.read(path))
    custom_formats: Dict[str, str] = {}
    for item in root.findall("m:numFmts/m:numFmt", NS):
        custom_formats[item.attrib.get("numFmtId", "")] = item.attrib.get("formatCode", "")
    styles: List[str] = []
    for item in root.findall("m:cellXfs/m:xf", NS):
        styles.append(item.attrib.get("numFmtId", "0"))
    return styles, custom_formats


def resolve_sheet_path(target: str) -> str:
    if target.startswith("/"):
        return target.lstrip("/")
    return posixpath.normpath(posixpath.join("xl", target))


def read_sheet_cells(
    archive: zipfile.ZipFile,
    sheet_path: str,
    shared_strings: Sequence[str],
    styles: Sequence[str],
    custom_formats: Dict[str, str],
    date_1904: bool,
) -> Dict[int, Dict[str, Dict[str, Any]]]:
    root = ET.fromstring(archive.read(sheet_path))
    rows: Dict[int, Dict[str, Dict[str, Any]]] = {}
    for row in root.findall(".//m:sheetData/m:row", NS):
        row_number = int(row.attrib.get("r", "0"))
        row_cells: Dict[str, Dict[str, Any]] = {}
        for cell in row.findall("m:c", NS):
            reference = cell.attrib.get("r", "")
            column, _ = split_cell_ref(reference)
            cell_type = cell.attrib.get("t", "n")
            style_index = int(cell.attrib.get("s", "0") or 0)
            number_format_id = styles[style_index] if style_index < len(styles) else "0"
            raw_value = ""
            value_node = cell.find("m:v", NS)
            if value_node is not None and value_node.text is not None:
                raw_value = value_node.text
            if cell_type == "s" and raw_value:
                value = shared_strings[int(raw_value)]
                numeric = False
            elif cell_type == "inlineStr":
                inline = cell.find("m:is", NS)
                value = xml_text(inline) if inline is not None else ""
                numeric = False
            elif cell_type == "b":
                value = "TRUE" if raw_value == "1" else "FALSE"
                numeric = False
            elif cell_type == "e":
                value = raw_value
                numeric = False
            else:
                numeric = bool(raw_value)
                if raw_value and is_date_format(number_format_id, custom_formats):
                    value = convert_excel_serial(raw_value, date_1904) or raw_value
                else:
                    value = raw_value
            row_cells[column] = {
                "value": normalize_text(value),
                "numeric": numeric,
                "date_format": is_date_format(number_format_id, custom_formats),
            }
        if row_cells:
            rows[row_number] = row_cells
    return rows


def choose_header_row(rows: Dict[int, Dict[str, Dict[str, Any]]]) -> Optional[int]:
    best_row: Optional[int] = None
    best_score = -1
    for row_number in sorted(rows)[:12]:
        values = [cell["value"] for cell in rows[row_number].values() if cell["value"]]
        if not values:
            continue
        token_hits = sum(any(token in value for token in KNOWN_HEADER_TOKENS) for value in values)
        score = len(values) + token_hits * 5
        if score > best_score:
            best_row = row_number
            best_score = score
    return best_row


def unique_headers(
    cells: Dict[str, Dict[str, Any]]
) -> Tuple[List[str], Dict[str, str]]:
    columns = sorted(cells, key=excel_column_index)
    headers: List[str] = []
    label_to_column: Dict[str, str] = {}
    counts: Counter = Counter()
    for column in columns:
        original = normalize_text(cells[column]["value"]) or f"Column {column}"
        base = original
        counts[base] += 1
        header = base if counts[base] == 1 else f"{base}_{counts[base]}"
        headers.append(header)
        label_to_column[header] = column
    return headers, label_to_column


def row_values(
    row: Dict[str, Dict[str, Any]], headers: Sequence[str], label_to_column: Dict[str, str]
) -> Dict[str, str]:
    return {
        header: row.get(label_to_column[header], {}).get("value", "")
        for header in headers
    }


def find_header(headers: Sequence[str], candidates: Sequence[str]) -> Optional[str]:
    normalized_candidates = [normalize_header(item) for item in candidates]
    for header in headers:
        normalized = normalize_header(header)
        if any(candidate in normalized for candidate in normalized_candidates):
            return header
    return None


def find_workbook(
    results: Sequence[Dict[str, Any]], expected_path: str
) -> Optional[Dict[str, Any]]:
    return next((item for item in results if item["path"] == expected_path), None)


def inventory_xlsx(path: Path, as_of: date) -> Dict[str, Any]:
    try:
        display_path = path.resolve().relative_to(REPO_ROOT).as_posix()
    except ValueError:
        display_path = path.as_posix()
    result: Dict[str, Any] = {
        "path": display_path,
        "bytes": path.stat().st_size,
        "sha256": sha256_path(path),
        "sheets": [],
    }
    with zipfile.ZipFile(path) as archive:
        shared_strings = read_shared_strings(archive)
        styles, custom_formats = read_styles(archive)
        workbook = ET.fromstring(archive.read("xl/workbook.xml"))
        date_1904 = (
            workbook.find("m:workbookPr", NS) is not None
            and workbook.find("m:workbookPr", NS).attrib.get("date1904") in ("1", "true")
        )
        rels = ET.fromstring(archive.read("xl/_rels/workbook.xml.rels"))
        relmap = {
            rel.attrib["Id"]: rel.attrib["Target"]
            for rel in rels.findall("pr:Relationship", NS)
        }
        for sheet in workbook.findall("m:sheets/m:sheet", NS):
            relationship_id = sheet.attrib[f"{{{REL_NS}}}id"]
            sheet_path = resolve_sheet_path(relmap[relationship_id])
            rows = read_sheet_cells(
                archive,
                sheet_path,
                shared_strings,
                styles,
                custom_formats,
                date_1904,
            )
            header_row_number = choose_header_row(rows)
            sheet_info: Dict[str, Any] = {
                "name": sheet.attrib.get("name", ""),
                "path": sheet_path,
                "non_empty_rows": len(rows),
                "header_row": header_row_number,
                "headers": [],
                "data_rows": 0,
                "primary_key": None,
                "duplicate_primary_key_count": 0,
                "duplicate_primary_key_rows": [],
                "blank_primary_key_rows": [],
                "unique_primary_key_count": 0,
                "primary_key_fingerprint": "",
                "date_columns": {},
                "category_counts": {},
            }
            if header_row_number is None:
                result["sheets"].append(sheet_info)
                continue

            headers, label_to_column = unique_headers(rows[header_row_number])
            sheet_info["headers"] = headers
            data_rows = [
                (row_number, row_values(row, headers, label_to_column))
                for row_number, row in sorted(rows.items())
                if row_number > header_row_number
                and any(cell["value"] for cell in row.values())
            ]
            sheet_info["data_rows"] = len(data_rows)

            primary_header = find_header(headers, PRIMARY_KEY_HEADERS)
            if primary_header:
                sheet_info["primary_key"] = primary_header
                seen: Dict[str, List[int]] = defaultdict(list)
                blank_rows: List[int] = []
                for row_number, values in data_rows:
                    key = normalize_certificate_number(values.get(primary_header))
                    if not key:
                        blank_rows.append(row_number)
                    else:
                        seen[key].append(row_number)
                duplicates = [rows for key, rows in seen.items() if len(rows) > 1]
                sheet_info["duplicate_primary_key_count"] = sum(len(group) for group in duplicates)
                sheet_info["duplicate_primary_key_rows"] = [group for group in duplicates]
                sheet_info["blank_primary_key_rows"] = blank_rows
                sheet_info["unique_primary_key_count"] = len(seen)
                sheet_info["primary_key_fingerprint"] = fingerprint_values(seen)

            for header in headers:
                if not any(token in normalize_text(header) for token in DATE_HEADER_TOKENS):
                    continue
                parsed_dates: List[str] = []
                invalid_rows: List[int] = []
                for row_number, values in data_rows:
                    raw = values.get(header, "")
                    if not raw:
                        continue
                    parsed = parse_date_value(raw)
                    if parsed:
                        parsed_dates.append(parsed)
                    else:
                        invalid_rows.append(row_number)
                if parsed_dates or invalid_rows:
                    date_info = {
                        "parsed_count": len(parsed_dates),
                        "invalid_count": len(invalid_rows),
                        "invalid_rows": invalid_rows,
                        "earliest": min(parsed_dates) if parsed_dates else "",
                        "latest": max(parsed_dates) if parsed_dates else "",
                    }
                    if "有效期" in header:
                        parsed_objects = [date.fromisoformat(value) for value in parsed_dates]
                        date_info.update(
                            {
                                "as_of": as_of.isoformat(),
                                "expired_as_of_count": sum(
                                    value < as_of for value in parsed_objects
                                ),
                                "expiring_within_90_days_count": sum(
                                    as_of <= value <= as_of + timedelta(days=90)
                                    for value in parsed_objects
                                ),
                            }
                        )
                    sheet_info["date_columns"][header] = date_info

            category_header = find_header(headers, ("类别",))
            count_header = find_header(headers, ("证书数量",))
            if category_header and count_header:
                category_counts: Dict[str, int] = {}
                for _, values in data_rows:
                    category = normalize_text(values.get(category_header))
                    count_text = normalize_text(values.get(count_header))
                    match = re.search(r"\d+", count_text)
                    if category and match:
                        category_counts[category] = int(match.group(0))
                sheet_info["category_counts"] = category_counts
            result["sheets"].append(sheet_info)
    return result


def certificate_numbers_from_rows(
    rows: Sequence[Sequence[Any]],
) -> Tuple[Optional[int], Optional[int], List[str]]:
    header_row_index: Optional[int] = None
    primary_column_index: Optional[int] = None
    for index, row in enumerate(rows[:12]):
        normalized = [normalize_header(value) for value in row]
        for candidate in PRIMARY_KEY_HEADERS:
            target = normalize_header(candidate)
            for column, value in enumerate(normalized):
                if target in value:
                    header_row_index = index
                    primary_column_index = column
                    break
            if header_row_index is not None:
                break
        if header_row_index is not None:
            break
    if header_row_index is None or primary_column_index is None:
        return None, None, []
    numbers = []
    for row in rows[header_row_index + 1 :]:
        value = row[primary_column_index] if primary_column_index < len(row) else ""
        normalized = normalize_certificate_number(value)
        if normalized:
            numbers.append(normalized)
    return header_row_index + 1, primary_column_index + 1, numbers


def inventory_references(data: Dict[str, Any]) -> Tuple[Dict[str, Any], List[Dict[str, str]]]:
    file_ids = {normalize_text(item.get("id")) for item in data.get("files", [])}
    doc_text = data.get("docText", {})
    search_counts = data.get("searchCounts", {})
    orphan_doc_ids = sorted(set(doc_text) - file_ids)
    orphan_search_ids = sorted(set(search_counts) - file_ids)
    issues: List[Dict[str, str]] = []
    for file_id in orphan_doc_ids:
        issues.append(
            issue("P1", "REF-001", "docText", file_id, "全文索引引用了不存在的文件 ID。", "系统管理员")
        )
    for file_id in orphan_search_ids:
        issues.append(
            issue("P1", "REF-002", "searchCounts", file_id, "搜索统计引用了不存在的文件 ID。", "系统管理员")
        )
    return {
        "doc_text_file_count": len(doc_text),
        "doc_text_page_count": sum(len(value) for value in doc_text.values() if isinstance(value, list)),
        "doc_text_character_count": sum(
            len(normalize_text(page))
            for value in doc_text.values()
            if isinstance(value, list)
            for page in value
        ),
        "search_count_file_count": len(search_counts),
        "orphan_doc_text_ids": orphan_doc_ids,
        "orphan_search_count_ids": orphan_search_ids,
    }, issues


def product_inventory(
    data: Dict[str, Any], embedded_rows: Sequence[Dict[str, Any]]
) -> Tuple[Dict[str, Any], List[Dict[str, str]]]:
    products = data.get("products", [])
    result: Dict[str, Any] = {"products": [], "known_product_names": PRODUCT_NAMES}
    issues: List[Dict[str, str]] = []
    for product in products:
        name = normalize_text(product.get("name"))
        related_files = [row for row in embedded_rows if name in row["product_scope"].split(" | ")]
        cert_files = [
            row
            for row in related_files
            if "CCC证书" in row["tags"].split(" | ")
        ]
        result["products"].append(
            {
                "id": product.get("id", ""),
                "name": name,
                "model_count": product.get("modelCount"),
                "cert_count": product.get("certCount"),
                "standard_count": product.get("stdCount"),
                "registered_file_count": len(related_files),
                "registered_certificate_file_count": len(cert_files),
                "responsible_label": f"{name}负责人",
            }
        )
        if product.get("certCount") != len(cert_files):
            issues.append(
                issue(
                    "P2",
                    "PROD-001",
                    "product",
                    str(product.get("id", "")),
                    "产品证书数量与带 CCC证书 标签的登记文件数量不同；前者可能代表台账证书而后者代表附件，需在迁移时分层。",
                    "数据责任人",
                )
            )
    missing_products = sorted(set(PRODUCT_NAMES) - {item["name"] for item in result["products"]})
    for name in missing_products:
        issues.append(
            issue("P0", "PROD-002", "product", name, "已确认产品类别未出现在 products 中。", "业务负责人")
        )
    unscoped = [row["id"] for row in embedded_rows if row["product_scope"] == "UNSCOPED"]
    result["unscoped_file_count"] = len(unscoped)
    return result, issues


def inventory_declared_state(
    data: Dict[str, Any],
    cert_result: Dict[str, Any],
    embedded_rows: Sequence[Dict[str, Any]],
) -> Tuple[Dict[str, Any], List[Dict[str, str]]]:
    kpi = data.get("kpi", {}) if isinstance(data.get("kpi"), dict) else {}
    cert_check = data.get("certCheck", {}) if isinstance(data.get("certCheck"), dict) else {}
    product_names = {
        normalize_text(product.get("name"))
        for product in data.get("products", [])
        if isinstance(product, dict)
    }
    kpi_categories = kpi.get("cat", {}).get("subs", []) if isinstance(kpi.get("cat"), dict) else []
    category_aliases = {"饮净水机": "反渗透净饮机"}
    canonical_kpi_categories = [
        category_aliases.get(normalize_text(category), normalize_text(category))
        for category in kpi_categories
    ]
    duplicate_tag_file_count = sum(
        1
        for record in data.get("files", [])
        if isinstance(record, dict)
        and isinstance(record.get("tags"), list)
        and len(record["tags"]) != len(set(record["tags"]))
    )
    folder_alias_types = sorted(
        {
            type(record.get("folderAlias")).__name__
            for record in data.get("files", [])
            if isinstance(record, dict)
        }
    )
    total_certificates = cert_result.get("cert_total_rows", {}).get(
        "unique_certificate_count"
    )
    kpi_valid = kpi.get("certs", {}).get("valid") if isinstance(kpi.get("certs"), dict) else None
    kpi_invalid = (
        kpi.get("certs", {}).get("invalid") if isinstance(kpi.get("certs"), dict) else None
    )
    cert_check_total = cert_check.get("total")

    issues: List[Dict[str, str]] = []
    if all(isinstance(value, int) for value in (total_certificates, kpi_valid, kpi_invalid)):
        if kpi_valid + kpi_invalid != total_certificates:
            issues.append(
                issue(
                    "P1",
                    "KPI-001",
                    "kpi.certs",
                    "",
                    "首页有效与失效证书数之和与证书总台账唯一证书号数量不一致。",
                    "质量体系组",
                )
            )
    if isinstance(total_certificates, int) and isinstance(cert_check_total, int):
        if cert_check_total != total_certificates:
            issues.append(
                issue(
                    "P1",
                    "KPI-002",
                    "certCheck.total",
                    "",
                    "证书查验摘要总数与证书总台账唯一证书号数量不一致。",
                    "质量体系组",
                )
            )
    if kpi_categories and canonical_kpi_categories != [
        normalize_text(product.get("name"))
        for product in data.get("products", [])
        if isinstance(product, dict)
    ]:
        issues.append(
            issue(
                "P2",
                "TERM-001",
                "kpi.cat.subs",
                "",
                "首页产品类别名称与产品主数据存在别名或顺序不一致，迁移时须使用产品类别 ID。",
                "质量体系组",
            )
        )
    if product_names and any(name not in product_names for name in canonical_kpi_categories):
        issues.append(
            issue(
                "P1",
                "TERM-002",
                "kpi.cat.subs",
                "",
                "首页产品类别在规范化后仍无法匹配产品主数据。",
                "质量体系组",
            )
        )
    if duplicate_tag_file_count:
        issues.append(
            issue(
                "P2",
                "FILE-010",
                "files",
                "",
                f"{duplicate_tag_file_count} 条文件登记含有重复标签，迁移时须去重但保留标签顺序。",
                "系统管理员",
            )
        )
    if len(folder_alias_types) > 1:
        issues.append(
            issue(
                "P2",
                "FILE-011",
                "files.folderAlias",
                "",
                "folderAlias 同时出现 " + "、".join(folder_alias_types) + " 类型，迁移时统一为空数组或空值。",
                "系统管理员",
            )
        )

    return {
        "kpi": kpi,
        "cert_check": cert_check,
        "kpi_categories_raw": kpi_categories,
        "kpi_categories_canonical": canonical_kpi_categories,
        "duplicate_tag_file_count": duplicate_tag_file_count,
        "folder_alias_types": folder_alias_types,
        "registered_files": len(embedded_rows),
    }, issues


def inspect_cert_data(
    data: Dict[str, Any],
    xlsx_results: Sequence[Dict[str, Any]],
    as_of: date,
) -> Tuple[Dict[str, Any], List[Dict[str, str]]]:
    issues: List[Dict[str, str]] = []
    result: Dict[str, Any] = {}

    total_rows = data.get("certTotalRows", [])
    json_header_row, _, json_numbers = certificate_numbers_from_rows(total_rows)
    json_counter = Counter(json_numbers)
    result["cert_total_rows"] = {
        "row_count_including_title_and_header": len(total_rows),
        "header_row_number": json_header_row,
        "certificate_count": len(json_numbers),
        "unique_certificate_count": len(json_counter),
        "duplicate_certificate_numbers": sum(count - 1 for count in json_counter.values() if count > 1),
        "certificate_fingerprint": fingerprint_values(json_numbers),
    }
    if len(json_counter) != len(json_numbers):
        issues.append(
            issue(
                "P0",
                "CERT-001",
                "certTotalRows",
                "",
                "JSON 证书总台账存在重复证书号。",
                "数据责任人",
            )
        )

    ledger = data.get("certLedger", {})
    items = ledger.get("items", []) if isinstance(ledger, dict) else []
    report_items = [
        item
        for report in ledger.get("reports", [])
        for item in report.get("items", [])
    ] if isinstance(ledger, dict) else []
    item_numbers = [
        normalize_certificate_number(item.get("no"))
        for item in items
        if isinstance(item, dict) and normalize_certificate_number(item.get("no"))
    ]
    report_numbers = [
        normalize_certificate_number(item.get("no"))
        for item in report_items
        if isinstance(item, dict) and normalize_certificate_number(item.get("no"))
    ]
    item_only_numbers = sorted(set(item_numbers) - set(json_numbers))
    result["cert_ledger"] = {
        "item_count": len(items),
        "unique_item_certificate_count": len(set(item_numbers)),
        "duplicate_item_certificate_count": len(item_numbers) - len(set(item_numbers)),
        "item_field_types": object_field_types(items),
        "item_inconsistent_field_types": list_has_inconsistent_types(items),
        "report_count": len(ledger.get("reports", [])) if isinstance(ledger, dict) else 0,
        "report_item_count": len(report_items),
        "unique_report_certificate_count": len(set(report_numbers)),
        "item_certificates_in_total": len(set(item_numbers) & set(json_numbers)),
        "item_certificates_not_in_total": len(item_only_numbers),
        "item_only_certificate_fingerprint": fingerprint_values(item_only_numbers),
        "report_certificates_in_total": len(set(report_numbers) & set(json_numbers)),
    }
    if len(item_numbers) != len(set(item_numbers)):
        issues.append(
            issue(
                "P0",
                "CERT-002",
                "certLedger.items",
                "",
                "威凯证书台账在线数据存在重复证书号。",
                "数据责任人",
            )
        )
    if item_only_numbers:
        issues.append(
            issue(
                "P0",
                "CERT-007",
                "certLedger.items",
                "",
                f"威凯证书台账有 {len(item_only_numbers)} 个证书不在总台账中；迁移前必须确认合并、排除或独立建账。",
                "质量体系组",
            )
        )

    cert_stats = data.get("certStats", [])
    raw_stat_counts = {
        normalize_text(item.get("c")): item.get("n")
        for item in cert_stats
        if isinstance(item, dict)
    }
    category_aliases = {"饮净水机": "反渗透净饮机"}
    stat_counts = {
        category_aliases.get(category, category): count
        for category, count in raw_stat_counts.items()
    }
    result["cert_stats_raw"] = raw_stat_counts
    result["cert_stats_canonical"] = stat_counts
    result["cert_stats_total"] = sum(
        value for value in stat_counts.values() if isinstance(value, (int, float))
    )

    total_xlsx = find_workbook(xlsx_results, CERT_TOTAL_WORKBOOK)
    if total_xlsx:
        sheet = total_xlsx["sheets"][0]
        result["cert_total_xlsx"] = {
            "data_rows": sheet["data_rows"],
            "duplicate_primary_key_count": sheet["duplicate_primary_key_count"],
            "blank_primary_key_count": len(sheet["blank_primary_key_rows"]),
            "unique_primary_key_count": sheet["unique_primary_key_count"],
            "primary_key_fingerprint": sheet["primary_key_fingerprint"],
        }
        json_data_rows = max(0, len(total_rows) - (json_header_row or 0))
        if json_data_rows != sheet["data_rows"]:
            issues.append(
                issue(
                    "P0",
                    "CERT-003",
                    "certTotalRows",
                    "",
                    "JSON 证书总台账数据行数与源 XLSX 不一致。",
                    "数据责任人",
                )
            )
        if result["cert_total_rows"]["certificate_fingerprint"] != sheet["primary_key_fingerprint"]:
            issues.append(
                issue(
                    "P0",
                    "CERT-006",
                    "certTotalRows",
                    "",
                    "JSON 证书总台账与源 XLSX 的证书号集合不一致。",
                    "数据责任人",
                )
            )
        expiry_header = next(
            (header for header in sheet["headers"] if "有效期" in header),
            None,
        )
        if expiry_header:
            expiry_info = sheet["date_columns"].get(expiry_header, {})
            result["cert_total_xlsx"]["expiry_header"] = expiry_header
            result["cert_total_xlsx"]["latest_expiry"] = expiry_info.get("latest")
            result["cert_total_xlsx"]["expired_as_of_count"] = expiry_info.get(
                "expired_as_of_count"
            )
            result["cert_total_xlsx"]["expiring_within_90_days_count"] = expiry_info.get(
                "expiring_within_90_days_count"
            )

    weikai_xlsx = find_workbook(xlsx_results, WEIKAI_WORKBOOK)
    if weikai_xlsx:
        sheet = weikai_xlsx["sheets"][0]
        item_fingerprint = fingerprint_values(item_numbers)
        result["weikai_xlsx"] = {
            "data_rows": sheet["data_rows"],
            "primary_key_fingerprint": sheet["primary_key_fingerprint"],
            "matches_cert_ledger_items": item_fingerprint == sheet["primary_key_fingerprint"],
        }
        if item_fingerprint != sheet["primary_key_fingerprint"]:
            issues.append(
                issue(
                    "P0",
                    "CERT-008",
                    "certLedger.items",
                    "",
                    "威凯在线台账与源 XLSX 的证书号集合不一致。",
                    "数据责任人",
                )
            )

    external_xlsx = find_workbook(xlsx_results, EXTERNAL_CERTIFICATE_WORKBOOK)
    if external_xlsx:
        sheet = external_xlsx["sheets"][0]
        result["external_certificate_xlsx"] = {
            "data_rows": sheet["data_rows"],
            "primary_key_fingerprint": sheet["primary_key_fingerprint"],
            "matches_item_only_certificates": (
                sheet["primary_key_fingerprint"]
                == fingerprint_values(item_only_numbers)
            ),
        }

    classification = find_workbook(xlsx_results, CERT_CLASSIFICATION_WORKBOOK)
    if classification:
        sheet = classification["sheets"][0]
        category_header = find_header(sheet["headers"], ("类别",))
        count_header = find_header(sheet["headers"], ("证书数量",))
        result["cert_classification_xlsx"] = {
            "headers": sheet["headers"],
            "data_rows": sheet["data_rows"],
            "category_header": category_header,
            "count_header": count_header,
            "category_counts": sheet["category_counts"],
        }
        source_counts = {
            category_aliases.get(normalize_text(category), normalize_text(category)): count
            for category, count in sheet["category_counts"].items()
        }
        comparable_categories = sorted(set(source_counts) | set(stat_counts))
        deltas = {
            category: {
                "cert_stats": stat_counts.get(category),
                "xlsx": source_counts.get(category),
                "delta": (
                    stat_counts.get(category, 0) - source_counts.get(category, 0)
                    if isinstance(stat_counts.get(category, 0), (int, float))
                    else None
                ),
            }
            for category in comparable_categories
        }
        result["cert_classification_xlsx"]["comparison_to_cert_stats"] = deltas
        result["cert_classification_xlsx"]["source_total"] = sum(source_counts.values())
        result["cert_classification_xlsx"]["total_delta"] = (
            result["cert_stats_total"] - sum(source_counts.values())
        )
        if stat_counts and any(
            isinstance(value["cert_stats"], (int, float))
            and isinstance(value["xlsx"], (int, float))
            and value["cert_stats"] != value["xlsx"]
            for value in deltas.values()
        ):
            issues.append(
                issue(
                    "P1",
                    "CERT-005",
                    "certStats",
                    "",
                    "JSON 证书统计与 04_源数据 中的证书分类统计表可能属于不同时点，需数据责任人确认有效基线。",
                    "质量体系组",
                )
            )

    return result, issues


def xlsx_issues(results: Sequence[Dict[str, Any]]) -> List[Dict[str, str]]:
    issues: List[Dict[str, str]] = []
    seen_hashes: Dict[str, List[str]] = defaultdict(list)
    for workbook in results:
        seen_hashes[workbook["sha256"]].append(workbook["path"])
        for sheet in workbook["sheets"]:
            if sheet["header_row"] is None:
                continue
            if not sheet["headers"]:
                issues.append(
                    issue("P1", "XLSX-001", "xlsx_sheet", f'{workbook["path"]}#{sheet["name"]}', "未识别到表头。", "数据责任人")
                )
            if sheet["duplicate_primary_key_count"]:
                issues.append(
                    issue(
                        "P0",
                        "XLSX-002",
                        "xlsx_sheet",
                        f'{workbook["path"]}#{sheet["name"]}',
                        f'证书编号重复行数和为 {sheet["duplicate_primary_key_count"]}。',
                        "数据责任人",
                    )
                )
            if sheet["blank_primary_key_rows"]:
                issues.append(
                    issue(
                        "P0",
                        "XLSX-003",
                        "xlsx_sheet",
                        f'{workbook["path"]}#{sheet["name"]}',
                        f'证书编号为空的行数为 {len(sheet["blank_primary_key_rows"])}。',
                        "数据责任人",
                    )
                )
            for header, date_info in sheet["date_columns"].items():
                if date_info["invalid_count"]:
                    issues.append(
                        issue(
                            "P1",
                            "XLSX-004",
                            "xlsx_sheet",
                            f'{workbook["path"]}#{sheet["name"]}:{header}',
                            f'存在 {date_info["invalid_count"]} 个无法解析的日期值。',
                            "数据责任人",
                        )
                    )
    for digest, paths in seen_hashes.items():
        if len(paths) > 1:
            issues.append(
                issue(
                    "P2",
                    "XLSX-005",
                    "xlsx",
                    digest,
                    f"存在 {len(paths)} 份字节完全相同的 Excel 副本。",
                    "数据责任人",
                )
            )
    return issues


def source_inventory_summary(source_files: Sequence[Dict[str, Any]]) -> Dict[str, Any]:
    extensions = Counter(row["extension"] for row in source_files)
    return {
        "file_count": len(source_files),
        "total_bytes": sum(row["bytes"] for row in source_files),
        "extension_counts": dict(sorted(extensions.items())),
        "unique_sha256": len({row["sha256"] for row in source_files}),
    }


def build_summary(
    data_json: Path,
    source_files: Sequence[Dict[str, Any]],
    embedded_rows: Sequence[Dict[str, Any]],
    asset_rows: Sequence[Dict[str, Any]],
    asset_summary: Dict[str, Any],
    xlsx_results: Sequence[Dict[str, Any]],
    data: Dict[str, Any],
) -> Dict[str, Any]:
    embedded_count = sum(row["has_payload"] == "true" for row in embedded_rows)
    metadata_only = sum(row["has_payload"] == "false" for row in embedded_rows)
    unique_hashes = {row["sha256"] for row in embedded_rows if row["sha256"]}
    metadata_by_product = Counter(
        row["product_scope"]
        for row in embedded_rows
        if row["has_payload"] == "false"
    )
    return {
        "input": {
            "data_json": data_json.relative_to(REPO_ROOT).as_posix(),
            "data_json_bytes": data_json.stat().st_size,
            "data_json_sha256": sha256_path(data_json),
        },
        "json": {
            "base_id": data.get("baseId"),
            "version": data.get("version"),
            "updated_at": data.get("updatedAt"),
            "data_updated_at": data.get("dataUpdatedAt"),
        },
        "business_counts": {
            "products": len(data.get("products", [])),
            "files": len(data.get("files", [])),
            "cert_total_rows_including_title_and_header": len(data.get("certTotalRows", [])),
            "cert_ledger_items": len(data.get("certLedger", {}).get("items", [])),
            "catalog": len(data.get("catalog", [])),
            "catalog_categories": len(data.get("catalogCats", [])),
            "faq": len(data.get("faqItems", [])),
            "flow_steps": len(data.get("flowSteps", [])),
            "new_progress": len(data.get("newProgress", [])),
            "progress_summaries": len(data.get("progress", [])),
            "ai_alerts": len(data.get("aiAlerts", [])),
            "catalog_changes": len(data.get("cncaCatalogChanges", [])),
            "announcements": len(data.get("cncaNotifs", [])),
            "update_log_entries": len(data.get("updateLog", [])),
            "search_count_entries": len(data.get("searchCounts", {})),
            "legacy_folders": len(data.get("folders", [])),
        },
        "files": {
            "registered": len(embedded_rows),
            "embedded": embedded_count,
            "metadata_only": metadata_only,
            "metadata_only_by_product": dict(sorted(metadata_by_product.items())),
            "unique_embedded_hashes": len(unique_hashes),
            "embedded_binary_bytes": sum(
                row["decoded_bytes"] for row in embedded_rows if row["decoded_bytes"] != ""
            ),
        },
        "source": source_inventory_summary(source_files),
        "inline_assets": asset_summary,
        "xlsx": {
            "file_count": len(xlsx_results),
            "unique_hash_count": len({item["sha256"] for item in xlsx_results}),
            "sheet_count": sum(len(item["sheets"]) for item in xlsx_results),
        },
    }


def parse_as_of(value: str) -> date:
    try:
        return datetime.strptime(value, "%Y-%m-%d").date()
    except ValueError as exc:
        raise argparse.ArgumentTypeError("--as-of must use YYYY-MM-DD") from exc


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--data-json", type=Path, default=DEFAULT_DATA_JSON)
    parser.add_argument("--source-root", type=Path, default=DEFAULT_SOURCE_ROOT)
    parser.add_argument("--output", type=Path, default=DEFAULT_OUTPUT_DIR)
    parser.add_argument("--as-of", type=parse_as_of, default=date.today())
    args = parser.parse_args()

    data_json = args.data_json.resolve()
    source_root = args.source_root.resolve()
    output_dir = args.output.resolve()
    output_dir.mkdir(parents=True, exist_ok=True)

    print(f"[1/5] Reading JSON: {data_json}")
    with data_json.open("r", encoding="utf-8") as handle:
        data = json.load(handle)

    print(f"[2/5] Hashing source files: {source_root}")
    source_files, source_issues = inventory_sources(source_root)

    print("[3/5] Decoding embedded files in a temporary directory")
    with tempfile.TemporaryDirectory(prefix="ccc-migration-audit-") as temporary:
        temp_root = Path(temporary)
        embedded_rows, file_issues = decode_embedded_files(data, source_files, temp_root)
        asset_rows, asset_issues, asset_summary = inventory_inline_assets(data, temp_root)

    print("[4/5] Reading workbook XML")
    xlsx_results = [
        inventory_xlsx(path, args.as_of)
        for path in sorted(source_root.rglob("*.xlsx"))
        if path.is_file()
    ]

    print("[5/5] Writing inventory artifacts")
    shape = inventory_json_shape(data)
    product_result, product_issues = product_inventory(data, embedded_rows)
    reference_result, reference_issues = inventory_references(data)
    cert_result, cert_issues = inspect_cert_data(data, xlsx_results, args.as_of)
    declared_result, declared_issues = inventory_declared_state(
        data, cert_result, embedded_rows
    )
    workbook_issues = xlsx_issues(xlsx_results)
    summary = build_summary(
        data_json,
        source_files,
        embedded_rows,
        asset_rows,
        asset_summary,
        xlsx_results,
        data,
    )

    data_catalog = {
        "source": {
            "path": data_json.relative_to(REPO_ROOT).as_posix(),
            "sha256": sha256_path(data_json),
            "bytes": data_json.stat().st_size,
        },
        "top_level_fields": shape,
        "inconsistent_element_types": {
            key: object_field_types(value)
            for key, value in data.items()
            if isinstance(value, list)
            and any(isinstance(item, dict) for item in value)
        },
        "products": product_result,
        "references": reference_result,
        "certificates": cert_result,
        "declared_state": declared_result,
        "inline_assets": asset_summary,
    }

    all_issues = (
        source_issues
        + file_issues
        + asset_issues
        + product_issues
        + reference_issues
        + cert_issues
        + declared_issues
        + workbook_issues
    )
    deduplicated_issues: List[Dict[str, str]] = []
    seen_issues = set()
    for item in all_issues:
        signature = (item["code"], item["object_type"], item["object_id"], item["message"])
        if signature in seen_issues:
            continue
        seen_issues.add(signature)
        deduplicated_issues.append(item)
    deduplicated_issues.sort(
        key=lambda item: (
            SEVERITY_ORDER.get(item["severity"], 99),
            item["code"],
            item["object_id"],
        )
    )
    summary["as_of"] = args.as_of.isoformat()
    summary["issue_counts"] = dict(
        sorted(Counter(item["severity"] for item in deduplicated_issues).items())
    )

    write_json(output_dir / "summary.json", summary)
    write_json(output_dir / "data_catalog.json", data_catalog)
    write_json(output_dir / "xlsx_inventory.json", xlsx_results)
    write_csv(
        output_dir / "source_files.csv",
        source_files,
        [
            "relative_path",
            "bytes",
            "sha256",
            "extension",
            "duplicate_count",
            "duplicate_paths",
        ],
    )
    write_csv(
        output_dir / "embedded_files.csv",
        embedded_rows,
        [
            "id",
            "name",
            "extension",
            "declared_kb",
            "has_payload",
            "too_large",
            "decoded_bytes",
            "sha256",
            "data_url_mime",
            "detected_mime",
            "source_exact_match",
            "product_scope",
            "tags",
            "folder",
            "sub",
        ],
    )
    metadata_only_rows = [
        {
            "id": row["id"],
            "name": row["name"],
            "extension": row["extension"],
            "declared_kb": row["declared_kb"],
            "product_scope": row["product_scope"],
            "tags": row["tags"],
            "folder": row["folder"],
            "sub": row["sub"],
            "reason": "tooLarge=true, no embedded payload",
            "requested_action": "补交原始文件并计算 SHA-256，或由数据责任人书面确认不迁移原件",
            "owner_hint": "数据责任人",
        }
        for row in embedded_rows
        if row["has_payload"] == "false"
    ]
    write_csv(
        output_dir / "metadata_only_files.csv",
        metadata_only_rows,
        [
            "id",
            "name",
            "extension",
            "declared_kb",
            "product_scope",
            "tags",
            "folder",
            "sub",
            "reason",
            "requested_action",
            "owner_hint",
        ],
    )
    write_csv(
        output_dir / "inline_assets.csv",
        asset_rows,
        [
            "source_path",
            "owner_key",
            "product_name",
            "data_url_mime",
            "detected_mime",
            "bytes",
            "sha256",
        ],
    )
    write_csv(
        output_dir / "data_quality_issues.csv",
        deduplicated_issues,
        ["severity", "code", "object_type", "object_id", "message", "owner_hint"],
    )

    counts = Counter(item["severity"] for item in deduplicated_issues)
    print(
        "Inventory complete: "
        f"{summary['files']['registered']} files, "
        f"{summary['files']['embedded']} embedded, "
        f"{summary['files']['metadata_only']} metadata-only, "
        f"{counts.get('P0', 0)} P0 / {counts.get('P1', 0)} P1 / "
        f"{counts.get('P2', 0)} P2 issues."
    )
    print(f"Artifacts: {output_dir}")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
