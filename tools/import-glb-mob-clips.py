"""Bake rigid GLB 2.0 animation into Bridge clips for a matching flat-color catalog."""

import argparse
from bisect import bisect_right
import hashlib
import json
import math
from pathlib import Path
import re
import struct
from typing import NamedTuple


ZERO = (0.0, 0.0, 0.0)
IDENTITY = (0.0, 0.0, 0.0, 1.0)
MAX_GLTF_BYTES = 32_000_000
MAX_CATALOG_BYTES = 8 * 1024 * 1024
KEY = re.compile(r"[a-z0-9_]{1,48}")


class Pose(NamedTuple):
    position: tuple
    rotation: tuple
    scale: float


def bounded_read(path, limit):
    with path.open("rb") as stream:
        contents = stream.read(limit + 1)
    if not contents or len(contents) > limit:
        raise ValueError(f"{path.name} exceeds its size limit or is empty")
    return contents


def read_glb(path):
    raw = bounded_read(path, MAX_GLTF_BYTES)
    if len(raw) < 28 or struct.unpack_from("<4sII", raw) != (b"glTF", 2, len(raw)):
        raise ValueError("Expected a complete GLB 2.0")
    json_size, tag = struct.unpack_from("<I4s", raw, 12)
    if tag != b"JSON" or 28 + json_size > len(raw):
        raise ValueError("Missing GLB JSON")
    binary_size, tag = struct.unpack_from("<I4s", raw, 20 + json_size)
    if tag != b"BIN\0" or 28 + json_size + binary_size != len(raw):
        raise ValueError("Expected embedded GLB binary data")
    return json.loads(raw[20:20 + json_size]), memoryview(raw)[28 + json_size:]


def at(items, index):
    if type(index) is not int or not 0 <= index < len(items):
        raise ValueError(f"Invalid GLB index: {index}")
    return items[index]


def read_floats(document, binary, index, shape):
    accessor = at(document["accessors"], index)
    if (accessor["type"] != shape or accessor["componentType"] != 5126
            or "sparse" in accessor or accessor.get("normalized", False)):
        raise ValueError(f"Expected an ordinary float {shape} animation accessor")
    view = at(document["bufferViews"], accessor["bufferView"])
    decode = struct.Struct("<" + "f" * {"SCALAR": 1, "VEC3": 3, "VEC4": 4}[shape])
    start = view.get("byteOffset", 0)
    offset = accessor.get("byteOffset", 0)
    stride = view.get("byteStride", decode.size)
    count = accessor["count"]
    end = offset + stride * (count - 1) + decode.size
    if (view["buffer"] != 0 or start < 0 or offset < 0 or stride < decode.size
            or not 1 <= count <= 4096 or end > view["byteLength"]
            or start + view["byteLength"] > len(binary)):
        raise ValueError("Animation accessor exceeds its embedded buffer")
    data = [decode.unpack_from(binary, start + offset + i * stride) for i in range(count)]
    if not all(math.isfinite(value) for row in data for value in row):
        raise ValueError("Non-finite GLB animation value")
    return data


def add(a, b):
    return tuple(x + y for x, y in zip(a, b, strict=True))


def multiply(values, factor):
    return tuple(value * factor for value in values)


def dot(a, b):
    return sum(x * y for x, y in zip(a, b, strict=True))


def cross(a, b):
    x, y, z = a
    i, j, k = b
    return y * k - z * j, z * i - x * k, x * j - y * i


def rotate(q, vector):
    axis = q[:3]
    cross1 = cross(axis, vector)
    cross2 = cross(axis, cross1)
    return add(vector, add(multiply(cross1, 2 * q[3]), multiply(cross2, 2)))


def normalized(q):
    norm = math.sqrt(dot(q, q))
    if norm < .000001:
        raise ValueError("Zero quaternion in animation")
    return multiply(q, 1 / norm)


def compose(parent, child):
    a, b = parent.rotation, child.rotation
    xyz = add(add(multiply(a[:3], b[3]), multiply(b[:3], a[3])), cross(a[:3], b[:3]))
    rotation = normalized((*xyz, a[3] * b[3] - dot(a[:3], b[:3])))
    position = add(parent.position, rotate(a, multiply(child.position, parent.scale)))
    return Pose(position, rotation, parent.scale * child.scale)


def lerp(a, b, fraction):
    return tuple(x + (y - x) * fraction for x, y in zip(a, b, strict=True))


def slerp(a, b, fraction):
    similarity = dot(a, b)
    if similarity < 0:
        b = multiply(b, -1)
        similarity = -similarity
    if similarity > .9995:
        return normalized(lerp(a, b, fraction))
    angle = math.acos(similarity)
    return normalized(add(multiply(a, math.sin((1 - fraction) * angle)), multiply(b, math.sin(fraction * angle))))


def scene_nodes(document, filter_parts):
    order, parents, rest, parts = [], {}, {}, {}

    def visit(index, parent, depth):
        if index in parents or depth > 64 or len(order) >= 512:
            raise ValueError("Expected a bounded GLB tree with unique nodes")
        node = at(document["nodes"], index)
        if set(node) & {"rotation", "scale", "matrix", "skin"}:
            raise ValueError("Use the same translation-only rest pose as the static catalog")
        local = tuple(node.get("translation", ZERO))
        if len(local) != 3 or not all(math.isfinite(component) for component in local):
            raise ValueError("Invalid GLB node translation")
        parents[index] = parent
        order.append(index)
        rest[index] = Pose(local, IDENTITY, 1)
        if "mesh" in node:
            key = re.sub(r"[^a-z0-9_]+", "_", node.get("name", "").lower()).strip("_")[:35] or "part"
            if not filter_parts or filter_parts.search(key):
                parts[index] = f"{key}_{len(parts) + 1}"
        for child in node.get("children", []):
            visit(child, index, depth + 1)

    for node in at(document["scenes"], document.get("scene", 0))["nodes"]:
        visit(node, None, 0)
    if not 1 <= len(parts) <= 32:
        raise ValueError("Bridge catalog must contain 1 to 32 selected mesh parts")
    return order, parents, rest, parts


def world_poses(order, parents, local):
    world = {}
    for index in order:
        pose = local[index]
        parent = parents[index]
        world[index] = pose if parent is None else compose(world[parent], pose)
    return world


def tracks(document, binary, animation, rest):
    result = {}
    for channel in animation["channels"]:
        target = channel["target"]
        node, path = at(document["nodes"], target["node"]), target["path"]
        index = target["node"]
        if index not in rest:
            continue
        if path not in {"translation", "rotation", "scale"} or target.get("extensions"):
            raise ValueError(f"Unsupported motion {path!r} on node {node.get('name', index)!r}")
        sampler = at(animation["samplers"], channel["sampler"])
        if sampler.get("interpolation", "LINEAR") != "LINEAR":
            raise ValueError(f"Bake sampler for node {node.get('name', index)!r} to LINEAR")
        times = tuple(row[0] for row in read_floats(document, binary, sampler["input"], "SCALAR"))
        values = read_floats(document, binary, sampler["output"], "VEC4" if path == "rotation" else "VEC3")
        if (len(times) != len(values) or times[0] < 0 or times[-1] > 60
                or any(after <= before for before, after in zip(times, times[1:])) or (index, path) in result):
            raise ValueError("Invalid or duplicate animation sampler")
        if path == "rotation":
            values = [normalized(value) for value in values]
        if path == "scale" and any(value[0] <= 0 or max(value) - min(value) > .000001 for value in values):
            raise ValueError(f"Bake non-uniform or negative scale on node {node.get('name', index)!r}")
        result[index, path] = (times, values)
    return result


def sample_key(sampler, moment, interpolate):
    times, values = sampler
    i = bisect_right(times, moment)
    if i == 0:
        return values[0]
    if i == len(times):
        return values[-1]
    amount = (moment - times[i - 1]) / (times[i] - times[i - 1])
    return interpolate(values[i - 1], values[i], amount)


def bake_animation(document, binary, animation, scene, scale, frame_limit):
    order, parents, rest, parts = scene
    samplers = tracks(document, binary, animation, rest)
    if not samplers:
        raise ValueError("No compatible animation tracks in the selected scene")
    source_times = sorted({0, *(time for times, _ in samplers.values() for time in times)})
    if len(source_times) > 4096:
        raise ValueError("Too many distinct source key times to verify")
    duration = round(source_times[-1] * 1000)
    if duration < 1:
        raise ValueError("Bridge clips need a positive duration")
    authored = world_poses(order, parents, rest)
    moving = {index for index, _ in samplers}
    for index in order:
        if parents[index] in moving:
            moving.add(index)
    active_parts = {index: name for index, name in parts.items() if index in moving}
    if not active_parts:
        raise ValueError("No selected mesh is affected by the animation")

    def sample(moment):
        local = dict(rest)
        for (index, target), channel in samplers.items():
            pose = local[index]
            if target == "translation":
                local[index] = Pose(sample_key(channel, moment, lerp), pose.rotation, pose.scale)
            elif target == "rotation":
                local[index] = Pose(pose.position, sample_key(channel, moment, slerp), pose.scale)
            else:
                local[index] = Pose(pose.position, pose.rotation, sample_key(channel, moment, lerp)[0])
        animated = world_poses(order, parents, local)
        deltas = {}
        for index in active_parts:
            current = animated[index]
            # The static catalog has already baked each mesh's bind translation into its vertices.
            origin = rotate(current.rotation, multiply(authored[index].position, current.scale))
            offset = multiply(add(current.position, multiply(origin, -1)), scale)
            if max(map(abs, offset)) > 16 or not 0 < current.scale <= 16:
                raise ValueError(f"Bridge transform limit on {parts[index]}")
            deltas[index] = Pose(offset, current.rotation, current.scale)
        return deltas

    key_times = sorted({round(time * 1000) for time in source_times} | {duration})
    if len(key_times) > frame_limit:
        key_times = [round(index * duration / (frame_limit - 1)) for index in range(frame_limit)]
    baked = [sample(time / 1000) for time in key_times]

    position_error, rotation_error, scale_error = 0, 0, 0
    for time in source_times:
        i = min(max(1, bisect_right(key_times, time * 1000)), len(key_times) - 1)
        fraction = min(1, max(0, (time * 1000 - key_times[i - 1]) / (key_times[i] - key_times[i - 1])))
        expected = sample(time)
        for part, precise in expected.items():
            a, b = baked[i - 1][part], baked[i][part]
            position_error = max(position_error, math.dist(lerp(a.position, b.position, fraction), precise.position))
            rotation = slerp(a.rotation, b.rotation, fraction)
            angle = math.degrees(2 * math.acos(min(1, abs(dot(precise.rotation, rotation)))))
            rotation_error = max(rotation_error, angle)
            scale_error = max(scale_error, abs(lerp((a.scale,), (b.scale,), fraction)[0] - precise.scale))
    return key_times, baked, active_parts, {
        "durationMillis": duration, "tracks": len(active_parts), "keyframesPerTrack": len(key_times),
        "maxTranslationErrorBlocks": round(position_error, 6), "maxRotationErrorDegrees": round(rotation_error, 6),
        "maxScaleError": round(scale_error, 6),
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("glb", type=Path)
    parser.add_argument("catalog", type=Path, help="The Bridge ZIP baked from the same GLB pose")
    parser.add_argument("out", type=Path)
    parser.add_argument("--scale", type=float, default=1, help="The same scale passed to the geometry exporter")
    parser.add_argument("--parts", help="The same mesh filter passed to the geometry exporter")
    parser.add_argument("--clip", action="append", required=True, help="Exact GLB clip name; repeat for more clips")
    parser.add_argument("--loop", action="append", default=[], help="Name of a selected looping clip")
    parser.add_argument("--frames", type=int, choices=range(2, 17), default=16, help="Maximum keys per Bridge track")
    args = parser.parse_args()
    if not 0 < args.scale <= 10 or len(set(args.clip)) != len(args.clip) or len(args.clip) > 32:
        parser.error("Use a positive scale up to 10 and 1 to 32 distinct clip names")
    if not set(args.loop).issubset(args.clip) or any(not KEY.fullmatch(key) for key in args.clip):
        parser.error("Clip names must use lowercase ASCII letters, digits and underscores")
    try:
        document, binary = read_glb(args.glb)
        scene = scene_nodes(document, re.compile(args.parts) if args.parts else None)
        bundle_hash = hashlib.sha256(bounded_read(args.catalog, MAX_CATALOG_BYTES)).hexdigest()
        lines, report = [f"bridge-mob-clips-v1\t{bundle_hash}"], {}
        for name in args.clip:
            matches = [animation for animation in document.get("animations", []) if animation.get("name") == name]
            if len(matches) != 1:
                raise ValueError(f"Expected exactly one GLB animation named {name!r}")
            times, poses, parts, report[name] = bake_animation(document, binary, matches[0], scene, args.scale, args.frames)
            lines.append(f"clip\t{name}\t{str(name in args.loop).lower()}\t1")
            for index, key in parts.items():
                lines.append(f"track\t{key}")
                for time, sample in zip(times, poses, strict=True):
                    position, rotation, scale = sample[index]
                    values = "\t".join(f"{value:.9g}" for value in (*position, *rotation, scale))
                    lines.append(f"frame\t{time}\t{values}")
        with args.out.open("x", encoding="ascii", newline="\n") as output:
            output.write("\n".join(lines) + "\n")
        print(json.dumps({"catalogSha256": bundle_hash, "clips": report}))
    except (OSError, ValueError, KeyError, TypeError, struct.error) as error:
        parser.exit(2, f"{args.glb.name}: {error}\n")


if __name__ == "__main__":
    main()
