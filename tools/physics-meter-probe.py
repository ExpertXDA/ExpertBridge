"""Run the selected Chicory interpreter against bounded ABI feasibility fixtures."""

import argparse
import hashlib
import json
import os
import pathlib
import subprocess
import time


def leb(value):
    result = bytearray()
    while value >= 128:
        result.append((value & 127) | 128)
        value >>= 7
    result.append(value)
    return bytes(result)


def section(code, body):
    return bytes([code]) + leb(len(body)) + body


def wasm(instructions, host=False, auto_start=False):
    result_type = b'\x00' if auto_start else b'\x01\x7f'
    module = b'\x00asm\x01\x00\x00\x00' + section(1, b'\x01\x60\x00' + result_type)
    if host:
        module += section(2, b'\x01\x06bridge\x05query\x00\x00')
    module += section(3, b'\x01\x00') + section(5, b'\x01\x01\x01\x01')
    module += section(7, b'\x01\x03run\x00' + bytes([int(host)]))
    if auto_start:
        module += section(8, b'\x00')
    body = b'\x00' + instructions + b'\x0b'
    return module + section(10, b'\x01' + leb(len(body)) + body)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--java', required=True)
    parser.add_argument('--runtime', type=pathlib.Path, required=True)
    parser.add_argument('--wasm', type=pathlib.Path, required=True)
    parser.add_argument('--out', type=pathlib.Path, required=True)
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=False)
    fixtures = {
        'loop': wasm(b'\x03\x40\x0c\x00\x0b\x41\x00'),
        'recursion': wasm(b'\x10\x00'),
        'growth': wasm(b'\x41\x01\x40\x00'),
        'host': wasm(b'\x03\x40\x10\x00\x1a\x0c\x00\x0b\x41\x00', host=True),
        'state': wasm(b'\x41\x00\x28\x02\x00\x41\x01\x6a'),
        'bulk': wasm(b'\x41\x00\x41\x00\x41\x80\x20\xfc\x0b\x00\x41\x00'),
        'start': wasm(b'\x01', auto_start=True),
    }
    for name, module in fixtures.items():
        (args.out / f'{name}.wasm').write_bytes(module)
    command = [args.java, '-Xmx128m', '--class-path', os.pathsep.join(map(str, (args.runtime, args.wasm))),
               str(pathlib.Path(__file__).with_name('PhysicsMeterProbe.java')), str(args.out)]
    started = time.monotonic()
    completed = subprocess.run(command, capture_output=True, text=True, timeout=30)
    result = {'command': command, 'exit': completed.returncode, 'seconds': time.monotonic() - started,
              'stdout': completed.stdout, 'stderr': completed.stderr,
              'sha256': {path.name: hashlib.sha256(path.read_bytes()).hexdigest()
                         for path in (args.runtime, args.wasm, *args.out.glob('*.wasm'))}}
    (args.out / 'experiment.json').write_text(json.dumps(result, indent=2), encoding='utf-8')
    print(completed.stdout, end='')
    print(completed.stderr, end='')
    raise SystemExit(completed.returncode)


if __name__ == '__main__':
    main()
