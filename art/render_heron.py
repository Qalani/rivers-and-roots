"""Small textured ModelPart preview renderer used by the heron art generator.

The input mesh keeps Minecraft's model coordinates and vanilla box UVs. This is
a software model preview, not a Minecraft capture. Requires Pillow and NumPy.
"""
from __future__ import annotations

import math
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFont


def _font(size, bold=False):
    try:
        return ImageFont.truetype("DejaVuSans-Bold.ttf" if bold else "DejaVuSans.ttf", size)
    except OSError:
        return ImageFont.load_default()


def _transform(pivot, rotation, scale):
    """Match ModelPart: translate, rotate Z/Y/X, then scale the local geometry."""
    x, y, z = rotation
    cx, sx, cy, sy, cz, sz = math.cos(x), math.sin(x), math.cos(y), math.sin(y), math.cos(z), math.sin(z)
    rx = np.array(((1, 0, 0), (0, cx, -sx), (0, sx, cx)), dtype=np.float64)
    ry = np.array(((cy, 0, sy), (0, 1, 0), (-sy, 0, cy)), dtype=np.float64)
    rz = np.array(((cz, -sz, 0), (sz, cz, 0), (0, 0, 1)), dtype=np.float64)
    out = np.eye(4, dtype=np.float64)
    out[:3, :3] = (rz @ ry @ rx) * np.asarray(scale, dtype=np.float64)
    out[:3, 3] = pivot
    return out


def world_transforms(bones, pose_data):
    """Return each bone's full transform; also useful for geometry verification."""
    if len(bones) != len(pose_data):
        raise ValueError("Each bone must have exactly one pose row")
    transforms = {}
    for bone, delta in zip(bones, pose_data):
        name, parent, pivot, rotation, _ = bone
        if len(delta) != 9:
            raise ValueError("Pose rows are pitch/yaw/roll, x/y/z, scale x/y/z")
        matrix = _transform(
            [pivot[k] + delta[k + 3] for k in range(3)],
            [rotation[k] + delta[k] for k in range(3)],
            delta[6:9],
        )
        if parent is not None:
            if parent not in transforms:
                raise ValueError("Bones must appear after their parents: " + name)
            matrix = transforms[parent] @ matrix
        transforms[name] = matrix
    return transforms


def cube_vertices(offset, size):
    """Eight vertices in the same order as Minecraft ModelPart.Cuboid."""
    corners = np.array(((0, 0, 0), (1, 0, 0), (1, 1, 0), (0, 1, 0),
                        (0, 0, 1), (1, 0, 1), (1, 1, 1), (0, 1, 1)), dtype=np.float64)
    return np.column_stack((np.asarray(offset) + corners * np.asarray(size), np.ones(8)))


def box_faces(uv, size):
    """Indices, pixel UVs and normals following the vanilla Cuboid/Quad mapping."""
    u, v = uv
    x, y, z = size
    j, k, l, m, n, o = u, u + z, u + z + x, u + z + 2 * x, u + 2 * z + x, u + 2 * z + 2 * x
    p, q, r = v, v + z, v + z + y
    specs = (
        ((5, 4, 0, 1), (k, p, l, q), (0, -1, 0)),
        ((2, 3, 7, 6), (l, q, m, p), (0, 1, 0)),
        ((0, 4, 7, 3), (j, q, k, r), (-1, 0, 0)),
        ((1, 0, 3, 2), (k, q, l, r), (0, 0, -1)),
        ((5, 1, 2, 6), (l, q, n, r), (1, 0, 0)),
        ((4, 5, 6, 7), (n, q, o, r), (0, 0, 1)),
    )
    for indices, (u1, v1, u2, v2), normal in specs:
        yield indices, np.array(((u2, v1), (u1, v1), (u1, v2), (u2, v2))), normal


def _triangle(frame, depths, screen, uv, texture, shade):
    height, width = depths.shape
    xmin = max(0, int(math.floor(float(screen[:, 0].min()))))
    xmax = min(width - 1, int(math.ceil(float(screen[:, 0].max()))))
    ymin = max(0, int(math.floor(float(screen[:, 1].min()))))
    ymax = min(height - 1, int(math.ceil(float(screen[:, 1].max()))))
    if xmin > xmax or ymin > ymax:
        return
    a, b, c = screen
    denominator = (b[1] - c[1]) * (a[0] - c[0]) + (c[0] - b[0]) * (a[1] - c[1])
    if abs(denominator) < 1e-8:
        return
    py, px = np.mgrid[ymin:ymax + 1, xmin:xmax + 1]
    px = px.astype(np.float64) + 0.5
    py = py.astype(np.float64) + 0.5
    wa = ((b[1] - c[1]) * (px - c[0]) + (c[0] - b[0]) * (py - c[1])) / denominator
    wb = ((c[1] - a[1]) * (px - c[0]) + (a[0] - c[0]) * (py - c[1])) / denominator
    wc = 1.0 - wa - wb
    z = wa * a[2] + wb * b[2] + wc * c[2]
    depth_area = depths[ymin:ymax + 1, xmin:xmax + 1]
    mask = (wa >= -1e-7) & (wb >= -1e-7) & (wc >= -1e-7) & (z < depth_area)
    if not np.any(mask):
        return
    tex_u = wa * uv[0, 0] + wb * uv[1, 0] + wc * uv[2, 0]
    tex_v = wa * uv[0, 1] + wb * uv[1, 1] + wc * uv[2, 1]
    tu = np.clip(np.floor(tex_u).astype(np.int32), 0, texture.shape[1] - 1)
    tv = np.clip(np.floor(tex_v).astype(np.int32), 0, texture.shape[0] - 1)
    samples = texture[tv, tu]
    # Match the cutout character of Minecraft entity textures; transparent texels
    # do not hide geometry behind them or update the depth buffer.
    mask &= samples[:, :, 3] >= 26
    if not np.any(mask):
        return
    area = frame[ymin:ymax + 1, xmin:xmax + 1]
    alpha = samples[:, :, 3:4].astype(np.float32) / 255.0
    rgb = np.clip(samples[:, :, :3].astype(np.float32) * shade, 0, 255)
    blended = rgb * alpha + area * (1.0 - alpha)
    area[mask] = blended[mask].astype(np.uint8)
    depth_area[mask] = z[mask]


def render_preview(bones, pose_data, texture, width=640, height=540, label=None, subtitle=None):
    """Render a posed mesh with its actual pixel texture onto a pastel backdrop.

    ``texture`` accepts a Pillow image or an image path. Bones use the generator's
    (name, parent, pivot, rotation, cubes) tuples; each cube is
    (name, offset, size, uv, colour). The colour is intentionally ignored because
    the donor texture is used directly. Parent transforms and all scale channels
    are applied, including an optional modelRoot carrying the donor adult scale.
    """
    if isinstance(texture, (str, Path)):
        with Image.open(texture) as source:
            pixels = np.asarray(source.convert("RGBA"))
    else:
        pixels = np.asarray(texture.convert("RGBA"))
    image = Image.new("RGB", (width, height), (239, 243, 234))
    draw = ImageDraw.Draw(image)
    scale = height / 39.0
    cx = width * 0.49
    ground = height * 0.86
    cy = ground - 24.0 * math.cos(0.12) * scale
    draw.ellipse((cx - 12 * scale, ground - 0.9 * scale, cx + 12 * scale, ground + 2.5 * scale), fill=(221, 232, 221))
    draw.ellipse((cx - 7 * scale, ground - 0.35 * scale, cx + 7 * scale, ground + 1.7 * scale), fill=(199, 217, 208))
    frame = np.asarray(image).copy()
    depths = np.full((height, width), np.inf, dtype=np.float64)
    camera = _transform((0, 0, 0), (-0.12, -0.62, 0), (1, 1, 1))
    transforms = world_transforms(bones, pose_data)
    light = np.array((-0.35, -0.70, -0.62), dtype=np.float64)
    light /= np.linalg.norm(light)
    for name, _, _, _, cubes in bones:
        matrix = camera @ transforms[name]
        normal_matrix = np.linalg.pinv(matrix[:3, :3]).T
        for _, offset, size, uv, _ in cubes:
            vertices = (matrix @ cube_vertices(offset, size).T).T[:, :3]
            screen = vertices.copy()
            screen[:, 0] = cx + screen[:, 0] * scale
            screen[:, 1] = cy + screen[:, 1] * scale
            # Box UV uses whole-pixel sizes, as in the generated Java model.
            for indices, face_uv, normal in box_faces(uv, tuple(max(1, math.ceil(s - 1e-6)) for s in size)):
                transformed_normal = normal_matrix @ normal
                norm = np.linalg.norm(transformed_normal)
                if norm < 1e-12:
                    continue
                transformed_normal /= norm
                shade = 0.68 + 0.32 * max(0.0, float(transformed_normal @ light))
                face = screen[list(indices)]
                for triangle in ((0, 1, 2), (0, 2, 3)):
                    order = list(triangle)
                    _triangle(frame, depths, face[order], face_uv[order], pixels, shade)
    image = Image.fromarray(frame, "RGB")
    draw = ImageDraw.Draw(image)
    if label:
        draw.text((22, 19), label, font=_font(22 if width >= 500 else 19, True), fill=(30, 63, 61))
    if subtitle:
        draw.text((22, height - 25), subtitle, font=_font(12), fill=(92, 116, 109))
    return image
