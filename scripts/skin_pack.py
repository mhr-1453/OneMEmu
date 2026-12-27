#!/usr/bin/env python3
import argparse
import json
import sys
import zipfile
from pathlib import Path

MAX_FILE_BYTES = 8 * 1024 * 1024
MAX_PACKAGE_BYTES = 32 * 1024 * 1024
MAX_IMAGE_DIMENSION = 2048
MAX_IMAGE_PIXELS = 4_000_000
IMAGE_EXTENSIONS = {".png", ".webp"}


def image_name(value):
    if not isinstance(value, str) or not value or Path(value).name != value:
        raise ValueError("Geçersiz görsel adı")
    if ".." in value or "\\" in value or "/" in value:
        raise ValueError("Görsel adı yol içeremez")
    path = Path(value)
    if path.suffix.lower() not in IMAGE_EXTENSIONS:
        raise ValueError("Yalnızca PNG veya WebP desteklenir")
    return value


def image_dimensions(path, header):
    if path.suffix.lower() == ".png":
        if len(header) < 24 or header[12:16] != b"IHDR":
            raise ValueError(f"Geçersiz PNG: {path.name}")
        return int.from_bytes(header[16:20], "big"), int.from_bytes(header[20:24], "big")
    if len(header) < 30:
        raise ValueError(f"WebP başlığı okunamadı: {path.name}")
    chunk = header[12:16]
    if chunk == b"VP8X" and len(header) >= 30:
        width = 1 + int.from_bytes(header[24:27], "little")
        height = 1 + int.from_bytes(header[27:30], "little")
        return width, height
    if chunk == b"VP8 ":
        if header[23:26] != b"\x9d\x01\x2a":
            raise ValueError(f"Geçersiz WebP: {path.name}")
        width = int.from_bytes(header[26:28], "little") & 0x3FFF
        height = int.from_bytes(header[28:30], "little") & 0x3FFF
        return width, height
    if chunk == b"VP8L":
        if header[20] != 0x2F:
            raise ValueError(f"Geçersiz WebP: {path.name}")
        bits = int.from_bytes(header[21:25], "little")
        return 1 + (bits & 0x3FFF), 1 + ((bits >> 14) & 0x3FFF)
    raise ValueError(f"Desteklenmeyen WebP biçimi: {path.name}")


def validate_image(path):
    if not path.is_file():
        raise ValueError(f"Görsel bulunamadı: {path.name}")
    if path.stat().st_size > MAX_FILE_BYTES:
        raise ValueError(f"Görsel çok büyük: {path.name}")
    with path.open("rb") as handle:
        header = handle.read(64)
    if path.suffix.lower() == ".png" and not header.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError(f"Geçersiz PNG: {path.name}")
    if path.suffix.lower() == ".webp" and not (
        header.startswith(b"RIFF") and header[8:12] == b"WEBP"
    ):
        raise ValueError(f"Geçersiz WebP: {path.name}")
    width, height = image_dimensions(path, header)
    if (
        width <= 0
        or height <= 0
        or width > MAX_IMAGE_DIMENSION
        or height > MAX_IMAGE_DIMENSION
        or width * height > MAX_IMAGE_PIXELS
    ):
        raise ValueError(
            f"Görsel boyutları sınırları aşıyor (en fazla {MAX_IMAGE_DIMENSION}x{MAX_IMAGE_DIMENSION}"
            f" ve {MAX_IMAGE_PIXELS} piksel): {path.name} ({width}x{height})"
        )


def main():
    parser = argparse.ArgumentParser(description="OneMEmu overlay skin ZIP paketi oluştur")
    parser.add_argument("source", type=Path, help="skin.json ve görselleri içeren klasör")
    parser.add_argument("output", type=Path, help="çıktı .onememu-skin dosyası")
    args = parser.parse_args()
    try:
        source = args.source.resolve()
        metadata_path = source / "skin.json"
        metadata = json.loads(metadata_path.read_text(encoding="utf-8"))
        if metadata.get("format") != 1:
            raise ValueError("skin.json format alanı 1 olmalı")
        platform = metadata.get("platform")
        if platform is not None and (
            not isinstance(platform, str)
            or platform.upper() not in {"NES", "SNES", "GB", "GBC", "GBA"}
        ):
            raise ValueError("Geçersiz platform")
        references = [image_name(metadata.get("overlay"))]
        for key in ("portrait", "landscape"):
            value = metadata.get(key)
            if value:
                references.append(image_name(value))
        if len(set(references)) != len(references):
            raise ValueError("Aynı görsel birden fazla alanda kullanılamaz")
        total_bytes = metadata_path.stat().st_size
        for name in references:
            path = source / name
            validate_image(path)
            total_bytes += path.stat().st_size
        if total_bytes > MAX_PACKAGE_BYTES:
            raise ValueError("Paket çok büyük")
        args.output.parent.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(args.output, "w", zipfile.ZIP_DEFLATED) as archive:
            archive.write(metadata_path, "skin.json")
            for name in references:
                archive.write(source / name, name)
        print(args.output)
    except (OSError, ValueError, json.JSONDecodeError) as error:
        print(f"skin_pack: {error}", file=sys.stderr)
        raise SystemExit(2)


if __name__ == "__main__":
    main()
