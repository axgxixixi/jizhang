"""点选验证码图片生成：随机汉字 + 旋转 + 干扰元素，并记录每个字的精确 bbox。

（从独立验证码项目的 app/captcha.py 迁移；逻辑保持一致，只是把配置来源
改为本项目 `settings`。这是"防 OCR 定位"的核心——答案 bbox 只在服务端，
接口永远只回图片和提示文字。）

生成流程：
1. 随机抽 4 个目标汉字 + 3~4 个干扰汉字（互不重复）；
2. 每个字渲染到独立 RGBA 小图，随机旋转（-30°~30°），
   以 alpha 通道的实际墨迹范围作为该字的精确 bbox；
3. 拒绝采样放置：目标字之间保持间距（判定归属唯一），
   干扰字允许与任何字重叠以增强干扰强度（但最多遮住目标字一半，防止遮死）；
4. 背景优先使用 static/ 下的随机风景图（叠加半透明白色蒙版保证汉字的对比度），
   没有图片时回退为浅色底 + 噪点；背景之上叠加干扰线、再贴字（干扰字叠在上层）；
5. 输出 PNG 字节与答案数据。

本模块不依赖 Redis / 网络，可离线生成（`manage.py check` 会试跑一张验证字体可用）。
"""

from __future__ import annotations

import io
import logging
import math
import os
import random
from dataclasses import dataclass
from functools import lru_cache
from pathlib import Path
from typing import Any

from PIL import Image, ImageDraw, ImageFont, ImageOps

from app.config import BASE_DIR, settings
from app.services.captcha_words import CHAR_POOL

log = logging.getLogger(__name__)

TARGET_COUNT = 4
DISTRACTOR_MIN = 3
DISTRACTOR_MAX = 4

# 背景风景图目录：把照片（png/jpg/webp/...）丢进 testbackend/static/ 即自动随机选用；
# 目录不存在或加载失败时回退为程序化背景
STATIC_DIR = BASE_DIR / "static"
SCENERY_EXTS = {".png", ".jpg", ".jpeg", ".webp", ".bmp", ".gif"}
# 风景背景上叠加的白色蒙版不透明度（0~1）：越大背景越淡、汉字越清楚
BACKGROUND_MASK_ALPHA = 0.2


@dataclass
class CaptchaResult:
    png: bytes
    answer: list[dict]   # 目标字按点击顺序：[{"ch": "永", "bbox": [x0, y0, x1, y1]}, ...]
    tips: str            # 提示文本，如 "请依次点击：永 和 九 天"
    glyphs: list[dict]   # 全部字符（含干扰字）：[{"ch", "bbox", "target": bool}, ...]（供测试/调试）


@dataclass
class _Glyph:
    ch: str
    img: Image.Image
    box: tuple[int, int, int, int] = (0, 0, 0, 0)  # 主图坐标 (x0, y0, x1, y1)，放置后填充


def point_hits(box: Any, x: float, y: float, tol: int) -> bool:
    """点击点 (x, y) 是否落在 bbox 向外扩展 tol 的判定框内。"""
    x0, y0, x1, y1 = box
    return x0 - tol <= x <= x1 + tol and y0 - tol <= y <= y1 + tol


# ---------- 字体与单字渲染 ----------


def _font_path(path: str) -> str:
    """把相对路径按项目根目录（testbackend/）解析——换个目录启动也不会找不到字体。"""
    p = Path(path)
    return str(p if p.is_absolute() else BASE_DIR / p)


def load_font() -> ImageFont.FreeTypeFont:
    """加载配置的中文字体；缺失或无法解析时直接报错（刻意不做系统字体回退）。

    字体是出图的硬依赖：偷偷换成别的字体，等于线上看到的验证码样式
    和设计时不一致，不如让 `manage.py check` 和接口错误直接暴露出来。
    """
    resolved = _font_path(settings.CAPTCHA_FONT_PATH)
    if not os.path.exists(resolved):
        raise RuntimeError(
            f"验证码字体不存在：{resolved}（CAPTCHA_FONT_PATH={settings.CAPTCHA_FONT_PATH}，"
            "相对路径按 testbackend/ 解析）"
        )
    try:
        return ImageFont.truetype(resolved, settings.CAPTCHA_FONT_SIZE)
    except OSError as exc:
        raise RuntimeError(f"验证码字体无法加载：{resolved}（{exc}）") from exc


def _random_ink_color(rng: random.Random) -> tuple[int, int, int, int]:
    """深色系随机墨色，保证与浅色背景有足够对比度。"""
    return (rng.randint(20, 120), rng.randint(20, 120), rng.randint(20, 120), 255)


def render_glyph(
    ch: str, font: ImageFont.FreeTypeFont, angle: float, color: tuple[int, int, int, int]
) -> Image.Image | None:
    """把单个字渲染成精确裁剪（旋转后墨迹范围）的 RGBA 贴图；字体缺字时返回 None。"""
    probe = ImageDraw.Draw(Image.new("RGBA", (1, 1)))
    left, top, right, bottom = probe.textbbox((0, 0), ch, font=font, anchor="lt")
    w, h = math.ceil(right - left), math.ceil(bottom - top)
    if w < 1 or h < 1:
        return None  # 字体缺字（渲染为空）

    # 画到带 padding 的小图上，再按实际墨迹裁剪
    pad = 8
    tile = Image.new("RGBA", (w + 2 * pad, h + 2 * pad), (0, 0, 0, 0))
    ImageDraw.Draw(tile).text((pad - left, pad - top), ch, font=font, fill=color, anchor="lt")
    ink = tile.getbbox()
    if ink is None:
        return None
    tile = tile.crop(ink)

    # 旋转（必须显式 BICUBIC；默认 NEAREST 会严重锯齿）
    rot = tile.rotate(angle, resample=Image.Resampling.BICUBIC, expand=True, fillcolor=(0, 0, 0, 0))
    # BICUBIC 边缘会留低 alpha 光晕，先阈值化再取框，得到干净的墨迹范围
    mask = rot.getchannel("A").point(lambda p: 255 if p >= 24 else 0)
    box = mask.getbbox()
    if box is None:
        return None
    return rot.crop(box)


# ---------- 放置与背景 ----------


def _rects_overlap(a: tuple, b: tuple) -> bool:
    return not (a[2] <= b[0] or b[2] <= a[0] or a[3] <= b[1] or b[3] <= a[1])


def _overlap_ratio(outer: tuple, inner: tuple) -> float:
    """inner 与 outer 的相交面积占 outer 面积的比例（0.0 ~ 1.0）。"""
    ix = min(outer[2], inner[2]) - max(outer[0], inner[0])
    iy = min(outer[3], inner[3]) - max(outer[1], inner[1])
    if ix <= 0 or iy <= 0:
        return 0.0
    area = (outer[2] - outer[0]) * (outer[3] - outer[1])
    return (ix * iy / area) if area > 0 else 0.0


# 干扰字压在单个目标字上的最大面积比例：保证目标字至少一半可见、可点击
MAX_TARGET_OVERLAP = 0.5


def _place(glyphs: list[_Glyph], size: tuple[int, int], margin: int, rng: random.Random, tries: int = 600) -> bool:
    """拒绝采样放置。

    - 目标字之间：扩展矩形（外扩 margin）互不相交，保证各自的可点区域独立、
      判定归属唯一；
    - 干扰字：允许与任何字重叠（增强干扰强度），但与每个目标字的相交面积
      不得超过 MAX_TARGET_OVERLAP，防止目标字被遮死无法点击。
    """
    width, height = size
    target_ext: list[tuple[int, int, int, int]] = []    # 目标字的扩展矩形（间距检查）
    target_rects: list[tuple[int, int, int, int]] = []  # 目标字的实际矩形（遮挡检查）
    for idx, g in enumerate(glyphs):
        w, h = g.img.size
        if w > width or h > height:
            return False
        is_target = idx < TARGET_COUNT
        for _ in range(tries):
            x = rng.randint(0, width - w)
            y = rng.randint(0, height - h)
            rect = (x, y, x + w, y + h)
            if is_target:
                ext = (x - margin, y - margin, x + w + margin, y + h + margin)
                ok = all(not _rects_overlap(ext, r) for r in target_ext)
            else:
                ok = all(_overlap_ratio(t, rect) <= MAX_TARGET_OVERLAP for t in target_rects)
            if ok:
                if is_target:
                    target_ext.append((x - margin, y - margin, x + w + margin, y + h + margin))
                    target_rects.append(rect)
                g.box = (x, y, x + w, y + h)
                break
        else:
            return False
    return True


@lru_cache(maxsize=32)
def _load_scaled_scenery(path: str, mtime: float, width: int, height: int) -> Image.Image:
    """加载风景图并等比缩放到画布尺寸（居中裁剪，不拉伸变形）。

    - mtime 参与缓存键：同名文件被替换后缓存自动失效；
    - 缓存的是缩放后的小图，避免每次请求都解码数 MB 的原图。
    """
    with Image.open(path) as im:
        im = ImageOps.exif_transpose(im)  # 处理手机照片的 EXIF 方向
        return ImageOps.fit(im.convert("RGBA"), (width, height), method=Image.Resampling.LANCZOS)


def _pick_scenery(rng: random.Random, size: tuple[int, int]) -> Image.Image | None:
    """从 static/ 随机挑一张风景图并缩放到画布尺寸；没有图片或加载失败时返回 None。"""
    try:
        files = [
            p for p in STATIC_DIR.iterdir()
            if p.is_file() and p.suffix.lower() in SCENERY_EXTS
        ]
    except OSError:
        return None
    if not files:
        return None
    path = rng.choice(files)
    try:
        return _load_scaled_scenery(str(path), path.stat().st_mtime, size[0], size[1])
    except Exception:
        log.warning("背景图片加载失败，本次回退程序化背景：%s", path, exc_info=True)
        return None


def _draw_background(canvas: Image.Image, rng: random.Random) -> None:
    """背景 + 干扰线（必须在贴字之前调用）。

    优先：static/ 下随机风景图 + 半透明白色蒙版（压低背景对比度，保证深色汉字可读）；
    回退：浅色底 + 噪点。两种情况最后都叠加干扰线。
    """
    width, height = canvas.size

    scenery = _pick_scenery(rng, (width, height))
    if scenery is not None:
        canvas.alpha_composite(scenery)
        mask = Image.new("RGBA", (width, height), (255, 255, 255, int(255 * BACKGROUND_MASK_ALPHA)))
        canvas.alpha_composite(mask)
    else:
        draw = ImageDraw.Draw(canvas)
        base = rng.randint(238, 252)
        draw.rectangle((0, 0, width, height), fill=(base, base, base, 255))
        for _ in range(width * height // 18):
            x = rng.randrange(width)
            y = rng.randrange(height)
            v = base - rng.randint(12, 45)
            draw.point((x, y), fill=(v, v, v, 255))

    # 干扰线
    draw = ImageDraw.Draw(canvas)
    for _ in range(rng.randint(2, 4)):
        p1 = (rng.randrange(width), rng.randrange(height))
        p2 = (rng.randrange(width), rng.randrange(height))
        v = rng.randint(130, 190)
        draw.line((*p1, *p2), fill=(v, v, v, 255), width=1)


# ---------- 主入口 ----------


def generate(rng: random.Random) -> CaptchaResult:
    """生成一张验证码（纯 CPU，几十毫秒；调用方在线程池里跑，别卡事件循环）。"""
    pool = list(dict.fromkeys(CHAR_POOL))  # 保险去重
    font = load_font()
    size = (int(settings.CAPTCHA_WIDTH), int(settings.CAPTCHA_HEIGHT))
    tolerance = int(settings.CAPTCHA_TOLERANCE)

    # margin >= tolerance 保证：任意两个目标字的容差判定框互不相交
    margin0 = max(tolerance, int(settings.CAPTCHA_MIN_GAP) // 2)

    for attempt in range(20):
        margin = max(tolerance, margin0 - attempt * 2)  # 空间不足时逐步放宽间距
        targets = rng.sample(pool, TARGET_COUNT)
        rest = [c for c in pool if c not in targets]
        distractors = rng.sample(rest, rng.randint(DISTRACTOR_MIN, DISTRACTOR_MAX))

        glyphs: list[_Glyph] = []
        missing = False
        for ch in targets + distractors:
            img = render_glyph(ch, font, rng.uniform(-30.0, 30.0), _random_ink_color(rng))
            if img is None:  # 字体缺字，换一批字重试
                missing = True
                break
            glyphs.append(_Glyph(ch=ch, img=img))
        if missing:
            continue
        if not _place(glyphs, size, margin, rng):
            continue

        canvas = Image.new("RGBA", size, (0, 0, 0, 0))
        _draw_background(canvas, rng)
        for g in glyphs:
            x0, y0, _, _ = g.box
            canvas.alpha_composite(g.img, (x0, y0))

        buf = io.BytesIO()
        canvas.convert("RGB").save(buf, format="PNG")

        target_glyphs = glyphs[:TARGET_COUNT]
        return CaptchaResult(
            png=buf.getvalue(),
            answer=[{"ch": g.ch, "bbox": list(g.box)} for g in target_glyphs],
            tips="请依次点击：" + " ".join(g.ch for g in target_glyphs),
            glyphs=[
                {"ch": g.ch, "bbox": list(g.box), "target": i < TARGET_COUNT}
                for i, g in enumerate(glyphs)
            ],
        )

    raise RuntimeError(
        "验证码生成失败：画布太小或字体缺字过多，请调大 CAPTCHA_WIDTH / CAPTCHA_HEIGHT 或更换字体"
    )