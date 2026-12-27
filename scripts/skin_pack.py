#!/usr/bin/env python3
import argparse
import json
import sys
import zipfile
from pathlib import Path

MAX_FILE_BYTES = 8 * 1024 * 1024
MAX_PACKAGE_BYTES = 32 * 1024 * 1024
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


def validate_image(path):
    if not path.is_file():
        raise ValueError(f"Görsel bulunamadı: {path.name}")
    if path.stat().st_size > MAX_FILE_BYTES:
        raise ValueError(f"Görsel çok büyük: {path.name}")
    with path.open("rb") as handle:
        header = handle.read(12)
    if path.suffix.lower() == ".png" and not header.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError(f"Geçersiz PNG: {path.name}")
    if path.suffix.lower() == ".webp" and not (
        header.startswith(b"RIFF") and header[8:12] == b"WEBP"
    ):
        raise ValueError(f"Geçersiz WebP: {path.name}")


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
