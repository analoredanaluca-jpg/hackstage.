"""On-disk formats for the two optional ID artifacts."""
from io import BytesIO

import pillow_jxl  # registers the JPEG XL codec
from PIL import Image, ImageOps


def pack_int5(values: list[int]) -> bytes:
    if len(values) != 512 or any(type(v) is not int or not -16 <= v <= 15 for v in values):
        raise ValueError("Expected 512 signed integers from -16 to 15.")
    # Two's complement, first element in the lowest five bits.
    bits = sum((v & 31) << (5 * i) for i, v in enumerate(values))
    return bits.to_bytes(320, "little")


def unpack_int5(data: bytes) -> list[int]:
    if len(data) != 320:
        raise ValueError("A packed fingerprint must be 320 bytes.")
    bits = int.from_bytes(data, "little")
    return [(((bits >> (5 * i)) & 31) ^ 16) - 16 for i in range(512)]


def encode_thumbnail(image: Image.Image) -> bytes:
    image = ImageOps.exif_transpose(image).convert("RGB")
    image.thumbnail((256, 256), Image.Resampling.LANCZOS)
    image.info.clear()
    output = BytesIO()
    image.save(output, "JXL", quality=85, effort=4, num_threads=1)
    return output.getvalue()


def make_thumbnail(data: bytes) -> bytes:
    try:
        with Image.open(BytesIO(data), formats=["JPEG", "PNG", "JXL", "WEBP"]) as image:
            if image.width * image.height > 24_000_000 or getattr(image, "is_animated", False):
                raise ValueError("Unsupported dimensions or animation")
            return encode_thumbnail(image)
    except (OSError, RuntimeError, SyntaxError, ValueError, Image.DecompressionBombError) as exc:
        raise ValueError("Upload a valid still JPEG, PNG, WebP or JPEG XL up to 24 MP.") from exc


def preview_png(data: bytes) -> bytes:
    output = BytesIO()
    with Image.open(BytesIO(data), formats=["JXL"]) as image:
        image.save(output, "PNG")
    return output.getvalue()


def sync_thumbnail(data: bytes) -> bytes:
    """Encode a compact JPEG thumbnail suitable for batch scanner cache sync."""
    output = BytesIO()
    with Image.open(BytesIO(data), formats=["JXL"]) as image:
        image = image.convert("RGB")
        image.thumbnail((160, 160), Image.Resampling.LANCZOS)
        image.save(output, "JPEG", quality=75, optimize=True)
    return output.getvalue()
