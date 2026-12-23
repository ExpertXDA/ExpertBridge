"""Replay an old animation epoch across an actual loopback Velocity backend switch."""
import argparse
import base64
import hashlib
import json
import pathlib
import re
import secrets
import shutil
import subprocess
import sys
import time

parser = argparse.ArgumentParser()
parser.add_argument("loader", choices=("fabric", "forge", "neoforge"))
parser.add_argument("--port", type=int, default=25740)
parser.add_argument("--verify-input", action="store_true")
parser.add_argument("--work", type=pathlib.Path)
parser.add_argument("--paper-home", type=pathlib.Path, default=pathlib.Path("C:/codex-work/expertbridge-paper-lab"))
parser.add_argument("--velocity-jar", type=pathlib.Path, default=pathlib.Path("C:/codex-work/expertbridge-velocity-lab/velocity.jar"))
parser.add_argument("--assets-dir", type=pathlib.Path)
parser.add_argument("--video-frames", type=int, default=0)
parser.add_argument("--bridge-version", help="Use the production JARs of this version")
args = parser.parse_args()
root = pathlib.Path(__file__).resolve().parents[1]
version = args.bridge_version or re.search(r"version\s*=\s*'([^']+)'", (root / "build.gradle").read_text())[1]
label = f"animation-proxy-{args.loader}-{time.time_ns()}"
out = args.work.resolve() if args.work else root / "evidence" / "animation-1.3" / label
lab = out / "stand" if args.work else pathlib.Path("C:/codex-work/expertbridge-animation-lab") / label
out.mkdir(parents=True)
lab.mkdir(parents=True)
java = "C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe"
prior = args.paper_home.resolve()
secret = base64.b64encode(secrets.token_bytes(32)).decode()
result = {"status": "FAIL", "version": version, "loader": args.loader, "command": sys.argv,
          "sourceRevision": subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=root, text=True).strip(),
          "sha256": {}}
processes = {}
launcher = None
evidence = out / "launcher-evidence"
info = evidence / f"{label}-process.json"
client_log = evidence / f"{label}.log"

def pin(module, filename, dest):
    source = root / module / "build" / "libs" / f"{filename}-{version}.jar"
    shutil.copy2(source, dest)
    result["sha256"][source.name] = hashlib.sha256(dest.read_bytes()).hexdigest()

def start(name, folder, jar, heap):
    with (out / f"{name}.log").open("w") as log:
        command = [java, "-Dexpertbridge.lab=true", "-XX:ActiveProcessorCount=3", "-Xmx"+heap, "-jar", jar]
        if name != "proxy":
            command.append("--nogui")
        processes[name] = subprocess.Popen(command, cwd=folder, stdin=subprocess.PIPE, stdout=log,
                                            stderr=subprocess.STDOUT, text=True)

def console(name, line):
    processes[name].stdin.write(line + "\n")
    processes[name].stdin.flush()

def read(name):
    source = client_log if name == "client" else out / f"{name}.log"
    return source.read_text(encoding="utf-8", errors="replace") if source.exists() else ""

def wait(test, seconds=100):
    until = time.monotonic() + seconds
    while time.monotonic() < until:
        value = test()
        if value:
            return value
        if any(p.poll() is not None for p in processes.values()) or (launcher and launcher.poll() is not None):
            raise RuntimeError("Isolated game process exited")
        time.sleep(.1)
    raise TimeoutError("Velocity switch condition did not occur")

def verify_input(backend):
    console(backend, "bridgeexample grant AnimProxy")
    wait(lambda: "BRIDGE_AVAILABILITY grant AnimProxy" in read(backend), 12)
    wait(info.exists, 12)
    time.sleep(1)
    pid = json.loads(info.read_text())["pid"]
    subprocess.run([sys.executable, str(root / "tools/capture-client.py"), "--pid", str(pid),
                    "--game-dir", str(game), "--out", str(out / f"input-{backend}.png"),
                    "--key", "g"], check=True, stdout=subprocess.DEVNULL)
    wait(lambda: re.search(r"BRIDGE_INPUT .*type=PRESS synthetic=false", read(backend)), 12)


def stage_landmark(backend, block):
    console(backend, "fill -5 89 -5 5 89 12 minecraft:stone")
    console(backend, f"fill -2 90 8 2 94 8 minecraft:{block}_concrete")
    console(backend, "teleport AnimProxy 0.5 90 0.5 0 0")


def save_video(folder):
    import csv
    import numpy as np
    from PIL import Image

    with (folder / "frames.csv").open(encoding="ascii") as times:
        frames = [(int(frame), int(at)) for frame, at in csv.reader(times)]
    phases = []
    for frame, at in frames:
        with Image.open(folder / f"frame-{frame:05}.png") as source:
            rgb = np.asarray(source.convert('RGB'), dtype=np.int16)
        h, w, _ = rgb.shape
        r, g, b = [rgb[h//2-24:h//2+24, w//2-24:w//2+24, channel] for channel in range(3)]
        green = np.mean((g - r > 20) & (g - b > 20))
        magenta = np.mean((r - g > 20) & (b - g > 20))
        phases.append((frame, at, 'one' if green > .5 else 'two' if magenta > .5 else 'other'))
    first = next((frame for frame, _, phase in phases if phase == 'one'), None)
    second = next((frame for frame, _, phase in phases if phase == 'two'), None)
    result['landmarks'] = {phase: sum(item[2] == phase for item in phases) for phase in ('one', 'two', 'other')}
    if first is not None:
        shutil.copyfile(folder / f"frame-{first:05}.png", out / 'backend-one.png')
    if second is not None:
        shutil.copyfile(folder / f"frame-{second:05}.png", out / 'backend-two.png')
    shutil.copyfile(folder / 'frames.csv', out / 'frame-times.csv')
    (out / 'landmarks.json').write_text(json.dumps(phases), encoding='utf-8')
    subprocess.run(['ffmpeg', '-hide_banner', '-loglevel', 'error', '-framerate', '10', '-i',
                    str(folder / 'frame-%05d.png'), '-pix_fmt', 'yuv420p', str(out / 'framebuffer.mp4')], check=True)
    return first is not None and second is not None and first < second and min(result['landmarks'][p] for p in ('one', 'two')) >= 5

try:
    for index, name in enumerate(("one", "two"), 1):
        folder = lab / name
        for entry in ("cache", "libraries", "versions"):
            shutil.copytree(prior / entry, folder / entry)
        shutil.copy2(prior / "paper.jar", folder / "paper.jar")
        result['sha256']['paper.jar'] = hashlib.sha256((folder / 'paper.jar').read_bytes()).hexdigest()
        config = folder / "plugins" / "ExpertBridge"
        config.mkdir(parents=True)
        pin("paper", "expertbridge-paper", config.parent / "expertbridge.jar")
        if args.verify_input:
            pin("example", "expertbridge-example", config.parent / "expertbridge-example.jar")
        (config / "config.yml").write_text(
            f"identity:\n  network-id: labnetwork\n  server-id: {name}\nproxy:\n  enabled: true\n  shared-secret: {secret}\n")
        (folder / "eula.txt").write_text("eula=true\n")
        (folder / "server.properties").write_text(
            f"server-ip=127.0.0.1\nserver-port={args.port+index}\nonline-mode=false\n"
            "level-type=minecraft:flat\nview-distance=3\nsimulation-distance=3\n"
            "force-gamemode=true\ngamemode=creative\ndifficulty=peaceful\n")
        start(name, folder, "paper.jar", "1G")
    config = lab / "plugins" / "expertbridge"
    config.mkdir(parents=True)
    metrics = config.parent / 'bStats'
    metrics.mkdir()
    (metrics / 'config.txt').write_text('enabled=false\n', encoding='ascii')
    pin("velocity", "expertbridge-velocity", config.parent / "expertbridge.jar")
    pin("lab-velocity", "expertbridge-lab-velocity", config.parent / "expertbridge-lab.jar")
    (config / "config.properties").write_text(f"identity.network-id=labnetwork\nproxy.shared-secret={secret}\n")
    shutil.copy2(args.velocity_jar, lab / "velocity.jar")
    result['sha256'][args.velocity_jar.name] = hashlib.sha256((lab / 'velocity.jar').read_bytes()).hexdigest()
    (lab / "velocity.toml").write_text(
        f'config-version = "2.7"\nbind = "127.0.0.1:{args.port}"\nonline-mode = false\n'
        'force-key-authentication = false\nplayer-info-forwarding-mode = "NONE"\nforwarding-secret-file = "forwarding.secret"\n[servers]\n'
        f'one = "127.0.0.1:{args.port+1}"\ntwo = "127.0.0.1:{args.port+2}"\ntry = ["one"]\n'
        '[forced-hosts]\n"lobby.example.com" = ["one"]\n"factions.example.com" = ["one"]\n"minigames.example.com" = ["one"]\n')
    start("proxy", lab, "velocity.jar", "512M")
    wait(lambda: all("Done (" in read(name) for name in processes), 120)
    game = pathlib.Path("C:/codex-work/expertbridge-clients") / label
    profile = game / "config" / "expertbridge"
    profile.mkdir(parents=True)
    key = base64.urlsafe_b64encode(f"127.0.0.1:{args.port}\0labnetwork".encode()).decode().rstrip("=")
    (profile / "profiles.properties").write_text(f"schema=1\ntrust.{key}=true\n")
    (game / "options.txt").write_text("onboardAccessibility:false\nlang:en_us\nrenderDistance:3\nmaxFps:30\n"
                                     "pauseOnLostFocus:false\ntutorialStep:none\n")
    bridge = lab / f"expertbridge-{version}-{args.loader}.jar"
    client_jar = root / args.loader / "build" / "libs" / bridge.name
    shutil.copy2(client_jar, bridge)
    result["sha256"][bridge.name] = hashlib.sha256(bridge.read_bytes()).hexdigest()
    launch = [sys.executable, str(root / "tools/launch-client.py"), "--label", label, "--username", "AnimProxy",
              "--port", str(args.port), "--bridge-version", version, "--bridge-jar", str(bridge),
              "--processors", "3", "--heap", "1G", "--evidence-dir", str(evidence)]
    if args.assets_dir:
        launch.extend(("--assets-dir", str(args.assets_dir.resolve())))
    if args.loader == "fabric":
        cache = pathlib.Path.home() / ".gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api/0.141.6+1.21.11"
        launch.extend(("--extra-mod", str(next(cache.rglob("fabric-api-0.141.6+1.21.11.jar")))))
    else:
        loader_profile = {"forge": "1.21.11-forge-61.2.4", "neoforge": "neoforge-21.11.48"}[args.loader]
        launch.extend(("--loader-profile",
                       f"C:/codex-work/erp-standalone-launcher/versions/{loader_profile}/{loader_profile}.json"))
    if args.video_frames:
        if args.loader != 'fabric':
            raise ValueError('This native framebuffer scenario requires the Fabric lab mod')
        framebuffer = root / 'lab-fabric' / 'build' / 'libs' / f'expertbridge-lab-{version}-fabric.jar'
        result['sha256'][framebuffer.name] = hashlib.sha256(framebuffer.read_bytes()).hexdigest()
        launch.extend(("--extra-mod", str(framebuffer)))
    with (out / "launcher.log").open("w") as log:
        launcher = subprocess.Popen(launch, stdout=log, stderr=subprocess.STDOUT)
    wait(lambda: "AnimProxy joined the game" in read("one"), 120)
    wait(lambda: re.search(r"ANIMATION_EPOCH old=0 new=[1-9]", read("client")), 20)
    time.sleep(1)
    if args.verify_input:
        verify_input("one")
    if args.video_frames:
        stage_landmark('one', 'lime')
        wait(lambda: 'Teleported AnimProxy' in read('one'), 10)
        time.sleep(2)
        (game / 'bridge300-record.txt').write_text(str(args.video_frames), encoding='ascii')
        frames = game / 'bridge300-frames'
        timestamps = frames / 'frames.csv'
        wait(lambda: timestamps.is_file() and len(timestamps.read_text(encoding='ascii').splitlines()) >= 12, 12)
    console("proxy", "bridge-lab-animation AnimProxy prime")
    fixture = wait(lambda: re.search(r"ANIMATION_PROXY_FIXTURE epoch=(\d+) kind=MODEL", read("client")), 8)
    console("proxy", "bridge-lab-switch AnimProxy two")
    wait(lambda: "AnimProxy joined the game" in read("two"), 30)
    if args.video_frames:
        stage_landmark('two', 'magenta')
    wait(lambda: f"ANIMATION_EPOCH old={fixture[1]} new=0 cleared_layers=1" in read("client"), 20)
    new = wait(lambda: next((epoch for epoch in re.findall(r"ANIMATION_EPOCH old=0 new=(\d+)", read("client"))
                             if epoch != fixture[1] and epoch != "0"), None), 20)
    time.sleep(1)
    console("proxy", "bridge-lab-animation AnimProxy replay")
    wait(lambda: f"ANIM_PROXY backend=two epoch={new} replay=true" in read("proxy"), 8)
    wait(lambda: "ANIMATION_STALE_FRAME reason=epoch sequence=2" in read("client"), 8)
    assert read("client").count("ANIMATION_PROXY_FIXTURE") == 1
    if args.verify_input:
        verify_input("two")
        result["input_relay"] = ["one", "two"]
    if args.video_frames:
        wait(lambda: (frames / 'finished.txt').is_file(), args.video_frames / 5 + 15)
        if not save_video(frames):
            raise RuntimeError('Native framebuffer did not show both backend markers in order')
    result.update(status="PASS", old_epoch=fixture[1], new_epoch=new, old_layers_cleared=1, stale_frame_rejected=True)
except Exception as error:
    result["error"] = repr(error)
finally:
    if info.exists():
        pid = json.loads(info.read_text())["pid"]
        subprocess.run(["taskkill", "/PID", str(pid), "/F"], capture_output=True)
    if launcher is not None and launcher.poll() is None:
        launcher.terminate()
    for name in ("proxy", "one", "two"):
        if name in processes and processes[name].poll() is None:
            console(name, "shutdown" if name == "proxy" else "stop")
            try:
                processes[name].wait(timeout=15)
            except subprocess.TimeoutExpired:
                processes[name].terminate()
    if client_log.exists():
        shutil.copy2(client_log, out / "client.log")
    (out / "result.json").write_text(json.dumps(result, indent=2))
    print(out)
sys.exit(0 if result["status"] == "PASS" else 1)
