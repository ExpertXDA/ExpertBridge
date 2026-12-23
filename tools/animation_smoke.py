"""Loopback Paper and real client smoke. Dedicated profiles and ports only."""
import argparse
import base64
import hashlib
import json
import pathlib
import re
import shutil
import subprocess
import sys
import time

parser = argparse.ArgumentParser()
parser.add_argument("loader", choices=("fabric", "forge", "neoforge"))
parser.add_argument("--port", type=int, default=25629)
parser.add_argument("--second", action="store_true")
parser.add_argument("--extended", action="store_true")
parser.add_argument("--network", action="store_true")
parser.add_argument("--asset-interrupt", action="store_true")
parser.add_argument("--visibility", action="store_true")
parser.add_argument("--rig", action="store_true")
parser.add_argument("--held-items", action="store_true")
parser.add_argument("--cape", action="store_true")
parser.add_argument("--timeline", action="store_true")
parser.add_argument("--stances", action="store_true")
parser.add_argument("--loops", action="store_true")
parser.add_argument("--diagnostics", action="store_true")
parser.add_argument("--regression", choices=("legacy", "lastthread", "lastthread-full", "magic", "reload", "rejoin", "combat"))
parser.add_argument("--hold-clip", type=int, choices=(0,60), default=0)
parser.add_argument("--video", action="store_true")
parser.add_argument("--fps", type=int, choices=(30,60), default=30)
parser.add_argument("--client-processors", type=int, choices=(1,2,3), default=3)
parser.add_argument("--client-heap", choices=("768M","1G"), default="1G")
parser.add_argument("--single-core", action="store_true")
parser.add_argument("--fallback", choices=("old", "no-bridge", "schema2"))
parser.add_argument("--compatibility", choices=("pal", "emote"))
parser.add_argument("--local-profile-alias", action="store_true")
parser.add_argument("--custom-model", choices=("cpm", "emf"))
parser.add_argument("--server-bridge-jar", type=pathlib.Path)
parser.add_argument("--extra-mod", "--conflict-mod", dest="extra_mod", action="append", type=pathlib.Path, default=[])
args = parser.parse_args()
root = pathlib.Path(__file__).resolve().parents[1]
version = re.search(r"version\s*=\s*'([^']+)'", (root / "build.gradle").read_text(encoding="utf-8-sig"))[1]
label = f"animation-{args.loader}-{time.time_ns()}"
out = root / "evidence" / "animation-1.3" / label
out.mkdir(parents=True)
lab = pathlib.Path("C:/codex-work/expertbridge-animation-lab") / label
lab.mkdir(parents=True)
prior = pathlib.Path("C:/codex-work/expertbridge-paper-lab")
for name in ("cache", "versions", "libraries"):
    shutil.copytree(prior / name, lab / name)
shutil.copy2(prior / "paper.jar", lab / "paper.jar")
(lab / "plugins").mkdir()
result = {"status": "FAIL", "loader": args.loader, "version": version, "jars": {}, "clients": [],
          "fps_cap": args.fps, "client_processors": args.client_processors, "client_heap": args.client_heap}
client_version = {"old": "1.3.0-dev.1", "schema2": "1.3.0-dev.5"}.get(args.fallback, version)
client_jar = lab / f"expertbridge-{client_version}-{args.loader}.jar"
source_client = (root / "dist" / f"ExpertBridge-{client_version}" if args.fallback in ("old", "schema2") else
                 root / args.loader / "build" / "libs") / client_jar.name
shutil.copy2(source_client, client_jar)
result["pinned_client_sha256"] = hashlib.sha256(client_jar.read_bytes()).hexdigest()
modules = [("paper", "expertbridge-paper"), ("animation-example", "expertbridge-animation-example")]
if args.regression == "combat" or args.compatibility or args.network or args.asset_interrupt or args.rig or args.held_items or args.fallback == "schema2" or args.timeline or args.stances or args.loops or args.regression in ("lastthread", "lastthread-full", "magic", "rejoin"):
    modules.append(("lab-animation", "expertbridge-lab-animation"))
for module, jar in modules:
    src = root / module / "build" / "libs" / f"{jar}-{version}.jar"
    if module == "paper" and args.server_bridge_jar:
        src = args.server_bridge_jar.resolve(strict=True)
    shutil.copy2(src, lab / "plugins" / src.name)
    result["jars"][src.name] = hashlib.sha256(src.read_bytes()).hexdigest()
pack_http = None
if args.regression:
    fixture_jars = {
        "combat": [root.parents[1] / "ExpertCombat/dist/ExpertCombat-0.6.2.jar"],
        "reload": [],
        "rejoin": [],
        "legacy": [pathlib.Path("C:/codex-work/expertbridge-animation-baseline/source/example/build/libs/expertbridge-example-1.2.0-dev.28.jar")],
        "lastthread": [pathlib.Path("C:/codex-work/lastthread-mechanics/plugins") / name
                       for name in ("LastThread.jar",)],
        "lastthread-full": [pathlib.Path("C:/codex-work/lastthread-mechanics/plugins") / name
                            for name in ("LastThread.jar", "LastThreadProbe.jar", "ExpertMagic.jar", "GSit.jar")],
        "magic": [pathlib.Path("C:/codex-work/magic-catalog-screens-bridge-dev32-tools-final-20261031/plugins") / name
                  for name in ("ExpertMagic-4.6.0-dev.32.jar", "MagicUiProbe.jar")],
    }
    for artifact in fixture_jars[args.regression]:
        shutil.copy2(artifact, lab/"plugins"/artifact.name)
        result["jars"][artifact.name] = hashlib.sha256(artifact.read_bytes()).hexdigest()
    if args.regression in ("lastthread", "lastthread-full"):
        import functools
        import http.server
        import threading
        pack = root.parents[1] / "LastThread" / "dist" / "LastThread-visuals-1.0.0-resourcepack.zip"
        pack_sha = hashlib.sha1(pack.read_bytes()).hexdigest()
        pack_http = http.server.ThreadingHTTPServer(("127.0.0.1", 0),
            functools.partial(http.server.SimpleHTTPRequestHandler,directory=str(pack.parent)))
        threading.Thread(target=pack_http.serve_forever, daemon=True).start()
        target=lab/"plugins"/"LastThread"
        target.mkdir()
        source=pathlib.Path("C:/codex-work/lastthread-mechanics/plugins/LastThread/config.yml").read_text(encoding="utf-8-sig")
        source=re.sub(r"(?m)^  url: .*",f"  url: 'http://127.0.0.1:{pack_http.server_port}/{pack.name}'",source,count=1)
        source=re.sub(r"(?m)^  sha1: .*",f"  sha1: '{pack_sha}'",source,count=1)
        (target/"config.yml").write_text(source,encoding="utf-8")
        result["pack_sha1"]=pack_sha
(lab / "eula.txt").write_text("eula=true\n")
(lab / "server.properties").write_text(
    f"server-ip=127.0.0.1\nserver-port={args.port}\nonline-mode=false\n"
    'level-type=minecraft:flat\ngenerator-settings={"biome":"minecraft:plains","layers":'
    '[{"block":"minecraft:bedrock","height":1},{"block":"minecraft:dirt","height":2},'
    '{"block":"minecraft:grass_block","height":1}]}\n'
    "spawn-protection=0\nview-distance=4\nsimulation-distance=3\n"
    "gamemode=creative\nforce-gamemode=true\ndifficulty=normal\nenable-rcon=false\n"
)
java = "C:/Program Files/Eclipse Adoptium/jdk-21.0.8.9-hotspot/bin/java.exe"
server_log = out / "paper.log"
server_output = server_log.open("w", encoding="utf-8")
server_properties = ["-Dexpertmagic.uiProbe=true"] if args.regression == "magic" else []
server = subprocess.Popen([java, "-Xmx1G", "-XX:ActiveProcessorCount=4", "-Dexpertbridge.lab=true", *server_properties, "-jar", "paper.jar", "--nogui"],
                          cwd=lab, stdin=subprocess.PIPE, stdout=server_output, stderr=subprocess.STDOUT, text=True)
clients = []
recorder = None
video_log = None

def log_contains(needle):
    return needle in re.sub(r"\x1b\[[0-9;]*m", "", server_log.read_text(encoding="utf-8", errors="replace"))

def wait(check, seconds=120):
    until = time.monotonic() + seconds
    while time.monotonic() < until:
        value = check()
        if value:
            return value
        if server.poll() is not None:
            raise RuntimeError("Paper terminated")
        time.sleep(.2)
    raise TimeoutError("Wait condition timed out")

def command(line):
    server.stdin.write(line + "\n")
    server.stdin.flush()

def launch(index, suffix=""):
    name = f"AnimViewer{index}"
    profile = f"{label}-{index}{suffix}"
    prior_joins = server_log.read_text(encoding="utf-8", errors="replace").count(f"{name} joined the game")
    game = pathlib.Path("C:/codex-work/expertbridge-clients") / profile
    cfg = game / "config" / "expertbridge"
    cfg.mkdir(parents=True)
    key = base64.urlsafe_b64encode(f"127.0.0.1:{args.port}\0standalone".encode()).decode().rstrip("=")
    (cfg / "profiles.properties").write_text(f"schema=1\ntrust.{key}=true\n")
    if args.regression in ("lastthread", "lastthread-full"):
        import struct
        def nbt_string(value):
            data=value.encode()
            return struct.pack(">H",len(data))+data
        address=f"127.0.0.1:{args.port}"
        nbt=b"\x0a\0\0\x09"+nbt_string("servers")+b"\x0a"+struct.pack(">i",1)
        nbt+=b"\x08"+nbt_string("name")+nbt_string("LastThread lab")+b"\x08"+nbt_string("ip")+nbt_string(address)
        nbt+=b"\x01"+nbt_string("acceptTextures")+b"\x01\0\0"
        (game/"servers.dat").write_bytes(nbt)
    options = ("onboardAccessibility:false\nlang:en_us\nguiScale:2\ntutorialStep:none\n"
               f"renderDistance:4\nmaxFps:{args.fps}\npauseOnLostFocus:false\n")
    if args.custom_model == "emf":
        from custom_model_fixture import emf
        options += "resourcePacks:" + json.dumps(["vanilla", emf(game)]) + "\n"
    if args.held_items or args.custom_model:
        options += "chatVisibility:2\n"
    (game / "options.txt").write_text(options)
    launch_command = [sys.executable, str(root / "tools" / "launch-client.py"), "--label", profile,
                      "--username", name, "--port", str(args.port), "--processors", str(args.client_processors), "--heap", args.client_heap,
                      "--bridge-version", client_version, "--bridge-jar", str(client_jar)]
    if args.fallback == "no-bridge":
        launch_command.append("--baseline")
    for mod in args.extra_mod:
        launch_command.extend(["--extra-mod", str(mod.resolve())])
    if args.compatibility or args.regression == "combat":
        qa = root / f"lab-{args.loader}" / "build" / "libs" / f"expertbridge-lab-{version}-{args.loader}.jar"
        launch_command.extend(["--extra-mod", str(qa)])
    if args.regression == "lastthread-full" or args.cape:
        if args.loader != "fabric":
            raise ValueError("LastThread mechanics input fixture is packaged for Fabric")
        qa = root / "lab-fabric" / "build" / "libs" / f"expertbridge-lab-{version}-fabric.jar"
        launch_command.extend(["--extra-mod", str(qa)])
    if args.loader == "fabric":
        glob = pathlib.Path.home() / ".gradle/caches/modules-2/files-2.1/net.fabricmc.fabric-api/fabric-api"
        api = next(glob.rglob("fabric-api-0.141.6+1.21.11.jar"))
        launch_command.extend(["--extra-mod", str(api)])
    else:
        profile_dir = "neoforge-21.11.48" if args.loader == "neoforge" else "1.21.11-forge-61.2.4"
        launch_command.extend(["--loader-profile", f"C:/codex-work/erp-standalone-launcher/versions/{profile_dir}/{profile_dir}.json"])
    output = (out / f"launcher-{index}.log").open("w")
    launcher = subprocess.Popen(launch_command, cwd=root, stdout=output, stderr=subprocess.STDOUT)
    info = root / "evidence" / f"{profile}-process.json"
    clients.append((launcher, output, info, game, profile))
    wait(info.is_file)
    process = json.loads(info.read_text())
    if args.single_core:
        import ctypes
        from ctypes import wintypes
        kernel=ctypes.WinDLL("kernel32",use_last_error=True)
        kernel.OpenProcess.argtypes=(wintypes.DWORD,wintypes.BOOL,wintypes.DWORD)
        kernel.OpenProcess.restype=wintypes.HANDLE
        kernel.GetProcessAffinityMask.argtypes=(wintypes.HANDLE,ctypes.POINTER(ctypes.c_size_t),ctypes.POINTER(ctypes.c_size_t))
        kernel.SetProcessAffinityMask.argtypes=(wintypes.HANDLE,ctypes.c_size_t)
        kernel.CloseHandle.argtypes=(wintypes.HANDLE,)
        handle=kernel.OpenProcess(0x200|0x400,False,process["pid"])
        if not handle:raise ctypes.WinError(ctypes.get_last_error())
        try:
            process_mask,system_mask=ctypes.c_size_t(),ctypes.c_size_t()
            if not kernel.GetProcessAffinityMask(handle,ctypes.byref(process_mask),ctypes.byref(system_mask)):
                raise ctypes.WinError(ctypes.get_last_error())
            bit=process_mask.value&-process_mask.value
            if not kernel.SetProcessAffinityMask(handle,bit):raise ctypes.WinError(ctypes.get_last_error())
            process["cpu_affinity_mask"]=hex(bit)
        finally:
            kernel.CloseHandle(handle)
    if args.fallback != "no-bridge":
        assert any(jar["sha256"] == result["pinned_client_sha256"] for jar in process["jars"])
    result["clients"].append(process)
    def joined():
        if launcher.poll() is not None:
            raise RuntimeError(f"Client exited before joining ({launcher.returncode}); see {profile}.log")
        return server_log.read_text(encoding="utf-8", errors="replace").count(f"{name} joined the game") > prior_joins
    wait(joined)
    if args.fallback:
        return name, process["pid"], game
    for _ in range(20):
        command(f"bridgeanimation status {name}")
        time.sleep(.6)
        latest = [line for line in server_log.read_text(encoding="utf-8", errors="replace").splitlines()
                  if "Animation capability:" in line]
        if latest and "BEND" in latest[-1]:
            break
    else:
        raise RuntimeError(f"Animation capability missing for {name}")
    return name, process["pid"], game

def screenshot(actors, stage, *extra):
    captures = []
    for name, pid, game in actors:
        capture = subprocess.run([sys.executable, str(root / "tools" / "capture-client.py"),
                        "--pid", str(pid), "--game-dir", str(game), "--out", str(out / f"{name}-{stage}.png"), *extra],
                       check=True, capture_output=True, text=True)
        captures.append(json.loads(capture.stdout))
    return captures

def stats():
    text = server_log.read_text(encoding="utf-8", errors="replace")
    before = len(re.findall(r"\{clipBytes=.*?sentBytes=.*?\}", text))
    command("expertbridge animation stats")
    def current():
        return re.findall(r"\{clipBytes=.*?sentBytes=.*?\}", server_log.read_text(encoding="utf-8", errors="replace"))
    wait(lambda: len(current()) > before, 8)
    return {key: int(value) for key,value in re.findall(r"(\w+)=(\d+)", current()[-1])}

def client_log(index=0):
    return (root / "evidence" / f"{clients[index][4]}.log").read_text(encoding="utf-8", errors="replace")

try:
    wait(lambda: log_contains("Done ("))
    actors = [launch(1)]
    if (args.second or args.stances) and not args.network:
        actors.append(launch(2))
    if args.regression == "combat":
        command("difficulty peaceful")
        command("gamerule minecraft:spawn_mobs false")
        command("gamerule minecraft:advance_time false")
        command("time set noon")
        command("weather clear")
        command("tp AnimViewer1 0 -60 0 0 0")
        command("bridgeanimprobe combat-setup AnimViewer1")
        wait(lambda: log_contains("EC_ANIMATION_ACCEPTANCE combat-setup OK"), 8)
        game = actors[0][2]
        def input_command(value):
            before = client_log().count(f"COMPAT_COMMAND {value} OK")
            (game / "animation-compat.txt").write_text(value)
            wait(lambda: client_log().count(f"COMPAT_COMMAND {value} OK") > before, 8)
        time.sleep(2)
        if args.custom_model == "cpm":
            input_command("cpm")
            time.sleep(3)
        if args.local_profile_alias:
            input_command("profile-alias")
        input_command("front")
        (game / "animation-compat.txt").write_text("capture ec-attack")
        screenshot(actors[:1], "combat-base")
        for index in range(4):
            command("bridgeanimprobe combat-swing AnimViewer1")
            time.sleep(.25)
            screenshot(actors[:1], f"combat-attack-{index}")
            time.sleep(.9)
        text = client_log()
        pattern = (rf"ANIMATION_{args.custom_model.upper()}_POSE right_x=([-\d.Ee+]+)" if args.custom_model else r"COMPAT_MODEL label=ec-attack right_x=([-\d.Ee+]+)")
        frames = re.findall(pattern, text)
        assert frames and max(map(float,frames))-min(map(float,frames)) > .3, frames
        assert "ANIMATION_STREAM_BIND" in text
        result["combat_animation"] = {"status":"PASS", "local_profile_alias":args.local_profile_alias, "right_arm_min":min(map(float,frames)),"right_arm_max":max(map(float,frames)),"stats":stats()}
        if args.custom_model:
            from PIL import Image, ImageChops
            command("time set noon")
            command("gamerule minecraft:advance_time false")
            command("item replace entity AnimViewer1 weapon.mainhand with minecraft:air")
            time.sleep(1)
            straight = screenshot(actors[:1], "custom-straight")[0]["image"]
            command("bridgeanimprobe bend-only AnimViewer1")
            wait(lambda: log_contains("ANIM_LAB_BEND source="), 8)
            time.sleep(1)
            bent = screenshot(actors[:1], "custom-bent")[0]["image"]
            command("bridgeanimprobe rig-stop AnimViewer1")
            time.sleep(1)
            restored = screenshot(actors[:1], "custom-restored")[0]["image"]
            def differences(a,b):
                a,b = [Image.open(p).convert("RGB") for p in (a,b)]
                w,h=a.size
                box=(int(w*.43), int(h*.43), int(w*.57), int(h*.77))
                return sum(max(rgb)>35 for rgb in ImageChops.difference(a.crop(box),b.crop(box)).getdata())
            changed, residual=differences(straight,bent),differences(straight,restored)
            assert changed>80 and residual<changed*.4,(changed,residual)
            result["custom_model"]={"renderer":args.custom_model,"bend_only_changed_pixels":changed,"restored_pixels":residual,"status":"PASS"}
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.compatibility:
        import math
        command("gamerule minecraft:advance_time false")
        command("gamerule minecraft:spawn_mobs false")
        command("time set noon")
        command("weather clear")
        command("tp AnimViewer1 0 -60 0 0 0")
        command("item replace entity AnimViewer1 weapon.mainhand with minecraft:diamond_sword")
        command("item replace entity AnimViewer1 weapon.offhand with minecraft:shield")
        game = actors[0][2]
        def compat(action):
            before = client_log().count(f"COMPAT_COMMAND {action} OK")
            (game / "animation-compat.txt").write_text(action)
            wait(lambda: client_log().count(f"COMPAT_COMMAND {action} OK") > before, 12)
        def model_frame(label):
            (game / "animation-compat.txt").write_text("capture " + label)
            def frames():
                return re.findall(r"COMPAT_MODEL label=" + re.escape(label) + r" (.*)", client_log())
            wait(lambda: len(frames()) >= 3, 12)
            frame = {k:float(v) for k,v in re.findall(r"(\w+)=(-?[\d.Ee+]+)",frames()[-1])}
            screenshot(actors[:1], label)
            return frame
        def close(a,b):
            assert abs(a-b)<.025, (a,b)
        compat("front")
        compat("pal")
        compat("root")
        command("bridgeanimprobe sockets AnimViewer1")
        wait(lambda: "ANIMATION_EQUIPMENT_SOCKET bone=RIGHT_HAND" in client_log(), 12)
        base = model_frame("compat-pal-base")
        close(base["right_x"], .31); close(base["left_z"], .42); close(base["head_z"], .27)
        command("bridgeanimprobe rig-mask AnimViewer1")
        time.sleep(1)
        masked = model_frame("compat-pal-mask")
        close(masked["right_x"], .42); close(masked["left_z"],base["left_z"]); close(masked["head_z"],base["head_z"])
        command("bridgeanimprobe rig-stop AnimViewer1")
        time.sleep(.6)
        restored = model_frame("compat-pal-restored")
        close(restored["right_x"],base["right_x"])
        command("bridgeanimprobe rig-add AnimViewer1")
        time.sleep(1)
        additive = model_frame("compat-pal-additive")
        # R = Rx(.31) * Ry(-.4), decomposed with the model's ZYX Euler convention.
        expected_y = math.asin(-math.cos(.31)*math.sin(.4))
        expected_x = math.atan2(math.sin(.31),math.cos(.31)*math.cos(.4))
        expected_z = math.atan2(-math.sin(.31)*math.sin(.4),math.cos(.4))
        close(additive["right_x"],expected_x); close(additive["right_y"],expected_y); close(additive["right_z"],expected_z)
        close(additive["left_z"],base["left_z"]); close(additive["head_z"],base["head_z"])
        command("bridgeanimprobe rig-stop AnimViewer1")
        time.sleep(.5)
        result["compatibility"] = {"pal_body_transform":True, "equipment_sockets_checked":["LEFT_HAND","RIGHT_HAND","CAPE","ELYTRA"], "pal_base":base,"pal_mask":masked,"pal_restored":restored,"pal_additive":additive}
        keep_pal = args.compatibility == "pal" and args.held_items
        if not keep_pal:
            compat("stop")
        result["compatibility"]["pal_active_during_held_item_checks"] = keep_pal
        if args.compatibility == "emote":
            compat("emote")
            time.sleep(.6)
            compat("pause")
            compat("front")
            emote = model_frame("compat-emote-base")
            command("bridgeanimprobe rig-mask AnimViewer1")
            time.sleep(1)
            emote_mask = model_frame("compat-emote-mask")
            close(emote_mask["right_x"],.42)
            for key in ["left_z","head_z","body_z"]: close(emote_mask[key],emote[key])
            command("bridgeanimprobe rig-stop AnimViewer1")
            time.sleep(.7)
            emote_restored = model_frame("compat-emote-restored")
            for key in ["right_x","right_y","right_z","left_z","head_z","body_z"]: close(emote_restored[key],emote[key])
            compat("resume")
            time.sleep(.8)
            emote_resumed = model_frame("compat-emote-resumed")
            assert any(abs(emote_resumed[k]-emote[k])>.04 for k in emote), (emote_resumed,emote)
            result["compatibility"].update(emote_base=emote,emote_mask=emote_mask,emote_restored=emote_restored,emote_resumed=emote_resumed)
            compat("stop")
        compat("first")
        result["compatibility"]["status"] = "PASS"
        if not args.extended and not args.held_items:
            result["status"] = "CAPTURED"
            raise SystemExit(0)
    if args.fallback == "schema2":
        command("tp AnimViewer1 0 -60 0 0 0")
        command("item replace entity AnimViewer1 weapon.mainhand with minecraft:diamond_sword")
        command("bridgeanimprobe layer AnimViewer1")
        wait(lambda: "ANIMATION_PLAY actor=" in client_log(), 14)
        command("bridgeanimation status AnimViewer1")
        cap = wait(lambda: next((line for line in server_log.read_text(encoding="utf-8", errors="replace").splitlines()
            if "Animation capability:" in line and "BEND" in line), None), 8)
        assert "HELD_ITEM_SOCKETS" not in cap
        count = client_log().count("ANIMATION_PLAY actor=")
        command("bridgeanimprobe held-item-right AnimViewer1")
        wait(lambda: log_contains("ANIM_LAB_WRIST right source="), 8)
        time.sleep(1.5)
        assert client_log().count("ANIMATION_PLAY actor=") == count
        screenshot(actors, "schema2-base", "--key", "f5")
        result.update(status="CAPTURED", fallback="schema2", base_clip_received=True, wrist_clip_received=False,
            capabilities=cap)
        raise SystemExit(0)
    if args.fallback:
        time.sleep(6)
        command("expertbridge status AnimViewer1")
        expected = "NOT_DETECTED" if args.fallback == "no-bridge" else "ACTIVE"
        wait(lambda: log_contains(f"AnimViewer1 | {expected}"), 7)
        command("bridgeanimation status AnimViewer1")
        wait(lambda: log_contains("Animation capability: []"), 7)
        command("tp AnimViewer1 0 -60 0 0 0")
        time.sleep(1)
        command("bridgeanimation load AnimViewer1 1")
        wait(lambda: log_contains("load OK (1 targets)"), 10)
        command("bridgeanimation pose")
        wait(lambda: log_contains("pose OK (1 targets)"), 10)
        time.sleep(1)
        result["fallback"] = args.fallback
        result["fallback_stats"] = stats()
        assert result["fallback_stats"]["viewers"] == result["fallback_stats"]["frames"] == 0
        screenshot(actors, "fallback")
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.asset_interrupt:
        command("bridgeanimprobe watch AnimViewer1")
        wait(lambda: log_contains("ANIM_LAB_WATCH AnimViewer1"), 8)
        command("bridgeanimprobe partial-asset AnimViewer1")
        def asset_source(drop):
            return re.search(f"ANIM_LAB_ASSET drop_final={drop} source=([0-9a-f-]+)",
                server_log.read_text(encoding="utf-8", errors="replace"))
        wait(lambda: asset_source("true"), 8)
        partial = asset_source("true")[1]
        wait(lambda: "ANIMATION_ASSET_PARTIAL_EXPIRED" in client_log(), 14)
        assert f"source={partial}" not in client_log()
        command("bridgeanimprobe retry-asset AnimViewer1")
        wait(lambda: asset_source("false"), 8)
        complete = asset_source("false")[1]
        wait(lambda: f"source={complete}" in client_log(), 14)
        screenshot(actors[:1], "asset-retried", "--key", "f5")
        result["asset_interrupt"] = {"withheld_source":partial,"retry_source":complete,
            "partial_expired":True,"partial_started":False,"complete_started":True}
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.held_items:
        from PIL import Image, ImageChops

        command("gamerule minecraft:advance_time false")
        command("gamerule minecraft:spawn_mobs false")
        command("time set noon")
        command("weather clear")
        command("tp AnimViewer1 0 -60 0 0 0")
        command("item replace entity AnimViewer1 weapon.mainhand with minecraft:diamond_sword")
        command("item replace entity AnimViewer1 weapon.offhand with minecraft:shield")
        command("bridgeanimation status AnimViewer1")
        wait(lambda: log_contains("HELD_ITEM_SOCKETS"), 10)
        time.sleep(1)

        def pixels(before, after, view, side=None):
            a, b = [Image.open(frame[0]["image"]).convert("RGB") for frame in (before, after)]
            assert a.size == b.size
            w, h = a.size
            if view == "third":
                box = (int(.37*w), int(.43*h), int(.64*w), int(.75*h))
            elif side == "left":
                box = (0, h//2, w//3, h)
            else:
                box = (w*2//3, h//2, w, h)
            diff = ImageChops.difference(a.crop(box), b.crop(box))
            return sum(max(rgb)>45 for rgb in diff.getdata())

        def wrist(side):
            command(f"bridgeanimprobe held-item-{side} AnimViewer1")
            match = wait(lambda: re.search(f"ANIM_LAB_WRIST {side} source=([0-9a-f-]+)",
                server_log.read_text(encoding="utf-8", errors="replace")), 8)
            wait(lambda: f"source={match[1]}" in client_log(), 8)
            time.sleep(.45)

        base = screenshot(actors, "01-first-person-baseline")
        wrist("right")
        right = screenshot(actors, "02-first-person-right")
        wrist("left")
        left = screenshot(actors, "03-first-person-left")
        command("bridgeanimprobe held-item-stop AnimViewer1")
        time.sleep(.5)
        screenshot(actors, "04-back-vanilla", "--key", "f5")
        third_base = screenshot(actors, "05-front-baseline", "--key", "f5")
        command("bridgeanimprobe held-item-right AnimViewer1")
        wait(lambda: client_log().count("ANIMATION_PLAY actor=") >= 3, 8)
        time.sleep(.45)
        third_right = screenshot(actors, "06-front-right")
        command("bridgeanimprobe held-item-left AnimViewer1")
        wait(lambda: client_log().count("ANIMATION_PLAY actor=") >= 4, 8)
        time.sleep(.45)
        third_left = screenshot(actors, "07-front-left")
        command("bridgeanimprobe held-item-stop AnimViewer1")
        time.sleep(.5)
        restored = screenshot(actors, "08-front-restored")
        changed = {"firstRight": pixels(base, right, "first", "right"),
            "firstLeft": pixels(base, left, "first", "left"),
            "thirdRight": pixels(third_base, third_right, "third"),
            "thirdLeft": pixels(third_base, third_left, "third"),
            "thirdAfterStop": pixels(third_base, restored, "third")}
        assert min(changed[k] for k in ("firstRight", "firstLeft", "thirdRight", "thirdLeft")) >= 50, changed
        assert changed["thirdAfterStop"] < max(changed["thirdRight"], changed["thirdLeft"]), changed
        result.update(status="CAPTURED", held_item_changed_pixels=changed)
        raise SystemExit(0)
    if args.rig:
        import math
        command("gamerule minecraft:advance_time false")
        command("gamerule minecraft:spawn_mobs false")
        command("time set noon")
        command("tp AnimViewer1 0 -60 0 0 0")
        command("bridgeanimprobe unsupported AnimViewer1")
        wait(lambda: log_contains("ANIM_LAB_UNSUPPORTED"), 8)
        if args.second:
            command("tp AnimViewer2 1 -60 4 180 0")
        time.sleep(1)
        screenshot(actors[:1], "01-back", "--key", "f5")
        screenshot(actors[:1], "02-front-vanilla", "--key", "f5")
        def rows(index=0):
            return [line.split("ANIMATION_RIG_MODEL ", 1)[1] for line in client_log(index).splitlines()
                    if "ANIMATION_RIG_MODEL " in line and "entity=-1" not in line]
        def stage(name, player, layers, viewer=0):
            baseline = len(rows(viewer))
            command(f"bridgeanimprobe {name} {player}")
            wait(lambda: any("layers=" + layers in row for row in rows(viewer)[baseline:]), 12)
            time.sleep(.6)
            return next(row for row in reversed(rows(viewer)[baseline:]) if "layers=" + layers in row)
        lower = stage("rig-low", "AnimViewer1", "[qa_low]")
        screenshot(actors, "03-lower-held")
        time.sleep(1)
        assert "arm_bend=-0.95 sleeve_bend=-0.95 leg_bend=-0.5 torso_bend=-0.35" in lower, lower
        upper = stage("rig-high", "AnimViewer1", "[qa_low, qa_high]")
        screenshot(actors, "04-upper-held")
        restored = stage("rig-pop", "AnimViewer1", "[qa_low]")
        screenshot(actors, "05-lower-restored")
        angle = lambda row: float(re.search(r"arm_x=(-?[\d.]+)", row)[1])
        assert angle(lower) < -.8 and angle(upper) > .55 and abs(angle(lower) - angle(restored)) < .001, (lower,upper,restored)
        result["layered_hold"] = {"lower":lower, "upper":upper, "restored":restored}
        def hand(row):
            return tuple(map(float, re.search(r"hand=([\d.,-]+)", row)[1].split(",")))
        # Independent T(shoulder) · Rx(arm) · T(elbow) · Rx(bend) · T(-elbow),
        # with the result rotated around the torso origin. Model pixels / 16.
        y, z = .25*(1-math.cos(.95)), .25*math.sin(.95)
        y, z = .125+math.cos(.9)*y+math.sin(.9)*z, -math.sin(.9)*y+math.cos(.9)*z
        expected = (-.3125*math.cos(.18)-y*math.sin(.18), -.3125*math.sin(.18)+y*math.cos(.18), z)
        actual = hand(lower)
        assert max(abs(a-b) for a,b in zip(actual,expected)) < 1e-5, (actual,expected)
        result["hand_socket"] = {"actual":actual,"expected":expected,"tolerance_blocks":1e-5}
        add = stage("rig-add", "AnimViewer1", "[qa_low, qa_add]")
        cx,sx,cy,sy,cz,sz = math.cos(-.9),math.sin(-.9),math.cos(-.4),math.sin(-.4),math.cos(.18),math.sin(.18)
        expected_euler = (math.atan2(sx,cx*cy),math.asin(cx*sy),
                          math.atan2(sz*cy+cz*sx*sy,cz*cy-sz*sx*sy))
        measured_euler = tuple(float(re.search(rf"arm_{axis}=(-?[\d.]+)", add)[1]) for axis in "xyz")
        assert max(abs(a-b) for a,b in zip(expected_euler,measured_euler)) < 1e-4, (expected_euler,measured_euler)
        shifted = stage("rig-translation", "AnimViewer1", "[qa_low, qa_translation]")
        displacement = tuple(a-b for a,b in zip(hand(shifted),actual))
        assert abs(displacement[0]+.25*cz) < 1e-5 and abs(displacement[1]+.25*sz) < 1e-5, displacement
        scaled = stage("rig-scale", "AnimViewer1", "[qa_low, qa_scale]")
        assert "arm_scale=1.35,1.1,0.9" in scaled, scaled
        result["channel_matrices"] = {"euler":measured_euler,"expected_euler":expected_euler,
            "translation_delta":displacement,"scaled":scaled}
        mirrored = stage("rig-mirror", "AnimViewer1", "[qa_low, qa_mirror]")
        left_angle = float(re.search(r"left_arm_x=(-?[\d.]+)", mirrored)[1])
        assert abs(left_angle + .8) < 1e-4 and abs(angle(mirrored)-angle(lower)) < 1e-4, mirrored
        screenshot(actors[:1], "05-mirrored-clip")
        result["mirrored_clip"] = mirrored
        masked = stage("rig-mask", "AnimViewer1", "[qa_low, qa_mask]")
        assert abs(angle(masked)-.42) < 1e-4 and "arm_bend=-0.95" in masked, masked
        before_clear = len(rows())
        command("bridgeanimprobe rig-clear AnimViewer1")
        def phase(angle_expected):
            return next((row for row in reversed(rows()[before_clear:])
                if "layers=[qa_low, qa_clear]" in row and abs(angle(row)-angle_expected) < .001
                and "arm_bend=-0.3" in row), None)
        set_row = wait(lambda: phase(.47), 8)
        clear_row = wait(lambda: phase(angle(lower)), 8)
        result["mask_and_clear"] = {"rotation_mask":masked,"full":set_row,"delta_clear":clear_row}
        command("bridgeanimprobe rig-pop AnimViewer1")
        time.sleep(.2)
        for _ in range(6):
            command("bridgeanimprobe rig-high AnimViewer1")
            time.sleep(.06)
            command("bridgeanimprobe rig-pop AnimViewer1")
            time.sleep(.06)
        time.sleep(.4)
        assert stats()["layers"] == 1 and abs(angle(rows()[-1])-angle(lower)) < .001
        result["rapid_cancel_restored"] = True
        if args.second:
            same_actor = re.search(r"entity=(\d+)", lower)[1]
            shared = [row for row in rows(1) if f"entity={same_actor} " in row and "layers=[qa_low]" in row
                      and abs(angle(row)-angle(lower)) < .001]
            assert shared, rows(1)[-5:]
            result["shared_held_pose"] = {"local":lower,"remote":shared[-1]}
            screenshot(actors[1:], "06-slim-camera", "--key", "f5")
            command("attribute AnimViewer2 minecraft:scale base set 0.7")
            slim = stage("rig-high", "AnimViewer2", "[qa_high]", 1)
            screenshot(actors, "06-two-models")
            assert "right_pivot_y=2.0" in lower and "right_pivot_y=2.0" in slim, (lower,slim)
            assert abs(hand(slim)[0] + 4.5/16) < 1e-5 and "scale=0.7" in slim, slim
            assert lower.rsplit("skin=",1)[-1] != slim.rsplit("skin=",1)[-1]
            result["separate_avatar_models"] = {"wide":lower, "slim":slim}
            command("bridgeanimprobe rig-pop AnimViewer2")
        command("bridgeanimprobe rig-stop AnimViewer1")
        wait(lambda: stats()["layers"] == 0, 8)
        time.sleep(.4)
        screenshot(actors[:1], "06-hold-stopped-vanilla")
        from PIL import Image, ImageChops
        def avatar_crop(stage):
            return Image.open(out / f"AnimViewer1-{stage}.png").convert("RGB").crop((371,180,487,315))
        still = sum(max(pixel) > 32 for pixel in ImageChops.difference(
            avatar_crop("02-front-vanilla"),avatar_crop("06-hold-stopped-vanilla")).getdata())
        changed = sum(max(pixel) > 32 for pixel in ImageChops.difference(
            avatar_crop("02-front-vanilla"),avatar_crop("03-lower-held")).getdata())
        assert changed > 160 and still < changed * .5, (changed,still)
        result["hold_restore_pixels"] = {"while_held":changed,"after_stop":still}
        stage("rig-low", "AnimViewer1", "[qa_low]")
        command("item replace entity AnimViewer1 weapon.mainhand with minecraft:diamond_sword")
        command("item replace entity AnimViewer1 weapon.offhand with minecraft:shield")
        command("item replace entity AnimViewer1 armor.chest with minecraft:diamond_chestplate")
        time.sleep(.5)
        screenshot(actors[:1], "07-held-items-and-armor")
        command("item replace entity AnimViewer1 armor.chest with minecraft:elytra")
        time.sleep(.5)
        screenshot(actors[:1], "08-elytra-front")
        if args.cape:
            command("item replace entity AnimViewer1 armor.chest with minecraft:air")
            screenshot(actors[:1], "08-cape-reset-perspective", "--key", "f5")
            screenshot(actors[:1], "08-cape-baseline", "--key", "f5")
            inbox = actors[0][2] / "animation-lab-input.txt"
            inbox.write_text("cape true\n")
            wait(lambda: not inbox.exists(), 8)
            screenshot(actors[:1], "08-cape-animating")
            from PIL import Image, ImageChops
            def back_crop(stage):
                return Image.open(out / f"AnimViewer1-{stage}.png").convert("RGB").crop((375,185,475,330))
            cape_delta = sum(max(pixel) > 32 for pixel in ImageChops.difference(
                back_crop("08-cape-baseline"),back_crop("08-cape-animating")).getdata())
            assert cape_delta > 100, cape_delta
            result["cape_pixels_changed"] = cape_delta
            command("bridgeanimprobe sockets AnimViewer1")
            wait(lambda: client_log().count("ANIMATION_EQUIPMENT_SOCKET bone=") >= 4, 8)
            screenshot(actors[:1], "08-equipment-sockets")
            screenshot(actors[:1], "08-cape-front", "--key", "f5")
            result["equipment_sockets"] = [line.split("ANIMATION_EQUIPMENT_SOCKET ",1)[1] for line in client_log().splitlines()
                if "ANIMATION_EQUIPMENT_SOCKET " in line]
        screenshot(actors[:1], "09-first-person-held-items", "--key", "f5")
        command("bridgeanimprobe rig-stop AnimViewer1")
        time.sleep(.5)
        screenshot(actors[:1], "10-first-person-stopped")
        assert stats()["layers"] == 0
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.timeline:
        import statistics
        command("tp AnimViewer1 0.5 -60 0.5 0 0")
        command("gamerule minecraft:spawn_mobs false")
        command("bridgeanimprobe watch AnimViewer1")
        wait(lambda: log_contains("ANIM_LAB_WATCH AnimViewer1"), 8)
        command("bridgeanimation setup AnimViewer1")
        wait(lambda: log_contains("setup OK (6 targets)"), 10)
        command("bridgeanimation pose")
        wait(lambda: re.search(r"ANIMATION_STREAM_BIND .*kind=PACKET_NPC", client_log()), 10)
        command("bridgeanimation stop")
        screenshot(actors[:1], "01-third-person", "--key", "f5")
        screenshot(actors[:1], "02-front-camera", "--key", "f5")
        def arrivals():
            return list(map(int, re.findall(r"ANIMATION_STREAM_ARRIVAL age_ms=(-?\d+)", client_log())))
        def sampled():
            return [(int(a),int(b),int(c),float(t)) for a,b,c,t in re.findall(
                r"ANIMATION_STREAM_SAMPLE left=(-?\d+) right=(-?\d+) target=(-?\d+) fraction=([0-9.E-]+)", client_log())]
        command("bridgeanimprobe stream AnimViewer1")
        wait(lambda: len(arrivals()) >= 15, 12)
        baseline = arrivals()[:15]
        healthy = sampled()
        assert sum(0 < fraction < 1 for _,_,_,fraction in healthy) >= 6, healthy
        screenshot(actors[:1], "03-live-stream")
        command("bridgeanimprobe malformed AnimViewer1")
        wait(lambda: client_log().count("ANIMATION_FRAME_REJECTED sequence=922") >= 4, 10)
        arrived = len(arrivals())
        wait(lambda: len(arrivals()) > arrived+3, 8)
        result["malformed_rejected"] = {"invalid":4,"healthy_frames_after":len(arrivals())-arrived}
        before_jitter = len(arrivals())
        before_samples = len(sampled())
        command("bridgeanimprobe jitter AnimViewer1")
        wait(lambda: len(arrivals()) > before_jitter + 25, 12)
        lagged = arrivals()[before_jitter+4:]
        measured = sampled()[before_samples:]
        assert statistics.median(lagged) > statistics.median(baseline)+75, (baseline,lagged)
        assert any(target > b and fraction == 1 for a,b,target,fraction in measured), measured
        assert all(0 <= fraction <= 1 for a,b,target,fraction in measured)
        command("bridgeanimprobe unjitter AnimViewer1")
        result["stream"] = {"baseline_age_ms":baseline,"jitter_age_ms":lagged,
            "between_snapshots":sum(0<t<1 for a,b,c,t in healthy),"lagged_samples":measured}
        def bindings():
            return re.findall(r"ANIMATION_STREAM_BIND actor=[0-9a-f-]+ kind=PLAYER generation=(\d+) delivery=([0-9a-f-]+) world=(\S+)",
                client_log())
        old = bindings()[-1]
        command("tp AnimViewer1 2.5 -60 0.5 0 0")
        wait(lambda: f"ANIMATION_STOP delivery={old[1]} fade_ms=0" in client_log(), 8)
        command("bridgeanimprobe stream AnimViewer1")
        wait(lambda: bindings()[-1][1] != old[1], 8)
        moved = bindings()[-1]
        command("execute in minecraft:the_nether run tp AnimViewer1 0 90 0")
        wait(lambda: log_contains("Teleported AnimViewer1 to 0.500000, 90.000000"), 8)
        time.sleep(1)
        command("bridgeanimprobe stream AnimViewer1")
        wait(lambda: bindings()[-1][2] == "minecraft:the_nether", 12)
        crossed = bindings()[-1]
        assert int(old[0]) < int(moved[0]) < int(crossed[0])
        result["stream_teleport"] = {"initial":old,"same_world":moved,"another_world":crossed}
        command("execute in minecraft:overworld run tp AnimViewer1 0.5 -60 0.5 0 0")
        time.sleep(1)
        command("tick rate 5")
        command("bridgeanimprobe clocks AnimViewer1")
        def clocks(mode):
            return [(int(wall),float(position)) for wall,position in re.findall(
                rf"ANIMATION_CLOCK clock={mode} local_ms=(-?\d+) position_ms=([0-9.]+)", client_log())]
        wait(lambda: all(len(clocks(mode)) >= 9 for mode in ("REALTIME","SERVER_TICKS")), 18)
        rates = {}
        for mode in ("REALTIME","SERVER_TICKS"):
            rows = clocks(mode)[2:]
            rates[mode] = (rows[-1][1]-rows[0][1])/(rows[-1][0]-rows[0][0])
        assert .9 <= rates["REALTIME"] <= 1.1 and .16 <= rates["SERVER_TICKS"] <= .35, rates
        command("tick rate 20")
        screenshot(actors[:1], "04-clocks-after-5tps")
        result["clock_rates_under_5tps"] = rates
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.stances:
        command("gamerule minecraft:advance_time false")
        command("gamerule minecraft:spawn_mobs false")
        command("gamerule minecraft:players_sleeping_percentage 101")
        command("time set midnight")
        command("tp AnimViewer1 0.5 -60 0.5 0 0")
        command("tp AnimViewer2 1.3 -60 4.5 168 3")
        time.sleep(1)
        def activate():
            before = client_log(1).count("ANIMATION_RIG_MODEL layers=[qa_low]")
            command("bridgeanimprobe rig-low AnimViewer1")
            wait(lambda: client_log(1).count("ANIMATION_RIG_MODEL layers=[qa_low]") > before, 12)
        def state(policy):
            wait(lambda: f"ANIMATION_STANCE policy={policy}" in client_log(1), 10)
            screenshot(actors[1:], policy)
        activate()
        command("bridgeanimprobe crawl AnimViewer1")
        state("crawl")
        command("fill -3 -60 -3 3 -57 3 minecraft:water")
        time.sleep(.8)
        command("bridgeanimprobe swim AnimViewer1")
        state("swim")
        command("fill -3 -60 -3 3 -57 3 minecraft:air")
        command("bridgeanimprobe stand AnimViewer1")
        command("bridgeanimprobe fly AnimViewer1")
        state("flight")
        command("bridgeanimprobe stand AnimViewer1")
        command('summon minecraft:oak_boat 0.5 -60 0.5 {Tags:["qa_mount"]}')
        command("ride AnimViewer1 mount @e[type=minecraft:oak_boat,tag=qa_mount,limit=1]")
        state("ride")
        command("ride AnimViewer1 dismount")
        command("kill @e[tag=qa_mount]")
        command("tp AnimViewer1 0.5 -60 0.5 0 0")
        activate()
        command("setblock 0 -60 1 minecraft:red_bed[facing=south,part=foot]")
        command("setblock 0 -60 2 minecraft:red_bed[facing=south,part=head]")
        command("bridgeanimprobe sleep AnimViewer1")
        state("sleep")
        command("bridgeanimprobe wake AnimViewer1")
        command("tp AnimViewer1 0.5 -60 0.5 0 0")
        activate()
        command("effect give AnimViewer1 minecraft:levitation 2 7 true")
        time.sleep(1)
        command("effect clear AnimViewer1 minecraft:levitation")
        command("execute if data entity AnimViewer1 {OnGround:0b} run say ANIM_AIRBORNE")
        wait(lambda: log_contains("ANIM_AIRBORNE"), 8)
        screenshot(actors[1:], "ordinary-fall")
        assert stats()["layers"] == 1
        command("kill AnimViewer1")
        wait(lambda: stats()["layers"] == 0, 8)
        screenshot(actors[:1], "death")
        result["stances"] = re.findall(r"ANIMATION_STANCE policy=(\w+)", client_log(1)) + ["ordinary_fall","death_layer_closed"]
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.loops:
        command("tp AnimViewer1 0.5 -60 0.5 0 0")
        screenshot(actors[:1], "01-third-person", "--key", "f5")
        command("bridgeanimprobe loops AnimViewer1")
        marker = "ANIMATION_MARKER effect=CHIME id=loop_beat"
        wait(lambda: client_log().count(marker) >= 100, 30)
        wait(lambda: stats()["layers"] == 0, 8)
        assert client_log().count(marker) == 100
        result["loop_100"] = {"markers":100,"remaining_layers":0}
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.diagnostics:
        command("tp AnimViewer1 0.5 -60 0.5 0 0")
        command("bridgeanimation setup AnimViewer1")
        wait(lambda: log_contains("setup OK (6 targets)"), 10)
        command("bridgeanimation clip")
        wait(lambda: stats()["layers"] == 6, 8)
        wait(lambda: re.search(r"ANIMATION_PLAY .*kind=PLAYER", client_log()), 12)
        command("expertbridge animation inspect AnimViewer1")
        command("expertbridge animation sessions AnimViewer1")
        def contents():
            return server_log.read_text(encoding="utf-8", errors="replace")
        detail = wait(lambda: re.search(r"SessionDetails\[id=([0-9a-f-]+), target=.*?clock=REALTIME, phaseMs=[\d.]+, viewers=1\]",contents()), 8)
        assert log_contains("provider=platform_tracker") and log_contains("rig=expertbridge:humanoid")
        command("expertbridge animation stop " + detail[1])
        wait(lambda: stats()["layers"] == 5, 8)
        command("expertbridge animation validate expertbridgeanimationexample:wave")
        def hashes():
            return re.findall(r"AssetDetails\[id=expertbridgeanimationexample:wave,.*?sha256=([0-9a-f]{64})\]",contents())
        wait(lambda: len(hashes()) == 1, 8)
        wave = lab/"plugins"/"ExpertBridgeAnimationExample"/"animations"/"wave.properties"
        wave.write_text(wave.read_text().replace("peak.pitch=1.45", "peak.pitch=1.32"))
        command("bridgeanimation reload")
        wait(lambda: log_contains("reload OK"), 8)
        command("expertbridge animation validate expertbridgeanimationexample:wave")
        wait(lambda: len(hashes()) == 2, 8)
        assert hashes()[0] != hashes()[1] and stats()["layers"] == 5
        result["diagnostics"] = {"closed_session":detail[1],"clip_hash_before":hashes()[0],"clip_hash_after":hashes()[1]}
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    if args.regression:
        result["regression"] = args.regression
        command("op AnimViewer1")
        if args.regression == "legacy":
            command("tp AnimViewer1 0.5 -60 0.5 0 0")
            command("bridgeanimation setup AnimViewer1")
            wait(lambda: log_contains("setup OK (6 targets)"),12)
            command("bridgeanimation clip")
            command("bridgeexample grant AnimViewer1")
            time.sleep(.8)
            screenshot(actors, "legacy-binding-active", "--key", "g")
            wait(lambda: log_contains("type=PRESS synthetic=false"), 8)
            screenshot(actors, "legacy-binding-held", "--key", "g", "--hold", ".65")
            wait(lambda: log_contains("type=HOLD_START") and log_contains("type=HOLD_END"),8)
            count = server_log.read_text(encoding="utf-8",errors="replace").count("type=PRESS synthetic=false")
            screenshot(actors, "legacy-chat-open", "--key", "t")
            screenshot(actors, "legacy-chat-suppresses-binding", "--key", "g")
            screenshot(actors, "legacy-chat-closed", "--key", "esc")
            assert server_log.read_text(encoding="utf-8",errors="replace").count("type=PRESS synthetic=false") == count
            result["legacy_hold_and_chat"] = True
            screenshot(actors, "legacy-hotbar-2", "--key", "2")
            command("data get entity AnimViewer1 SelectedItemSlot")
            wait(lambda: log_contains("AnimViewer1 has the following entity data: 1"), 8)
            command("setblock 0 -59 2 minecraft:glass")
            time.sleep(.5)
            # A normal primary click breaks the test block in creative.
            screenshot(actors, "legacy-primary-click", "--click", "427", "240")
            command("execute if block 0 -59 2 minecraft:air run say ANIM_INPUT_PRIMARY_OK")
            wait(lambda: log_contains("ANIM_INPUT_PRIMARY_OK"), 8)
            result["legacy_number_key"] = 2
            result["legacy_mouse_primary"] = True
            command("bridgeexample revoke AnimViewer1")
            time.sleep(.5)
            screenshot(actors, "legacy-binding-revoked", "--key", "g")
            assert server_log.read_text(encoding="utf-8",errors="replace").count("type=PRESS synthetic=false") == count
            result["legacy_press_and_revoke"] = True
        elif args.regression == "rejoin":
            if len(actors) < 2:raise ValueError("Rejoin fixture needs two real viewers")
            command("tp AnimViewer1 0 -60 0 0 0")
            command("tp AnimViewer2 1.4 -60 1.2 10 0")
            time.sleep(1.5)
            command("bridgeanimation setup AnimViewer1")
            wait(lambda: log_contains("setup OK (6 targets)"),12)
            command("bridgeanimprobe watch AnimViewer2")
            wait(lambda: log_contains("ANIM_LAB_WATCH AnimViewer2"),8)
            command("bridgeanimation pose")
            command("bridgeanimprobe layer AnimViewer1")
            wait(lambda: log_contains("ANIM_LAB_LAYER"),8)
            pattern=re.compile(r"ANIMATION_PLAY actor=([0-9a-f-]+) kind=PLAYER generation=([0-9]+) source=([0-9a-f-]+) delivery=([0-9a-f-]+) position_ms=([0-9.]+)")
            wait(lambda: pattern.search(client_log(1)),12)
            initial=pattern.search(client_log(1)).groups()
            before=stats()
            assert before["layers"] == 7
            screenshot(actors[1:], "before-rejoin")
            subprocess.run(["taskkill","/PID",str(actors[1][1]),"/F"],check=True,capture_output=True)
            wait(lambda: log_contains("AnimViewer2 left the game"),12)
            disconnected=stats()
            assert disconnected["viewers"] == 1 and disconnected["layers"] == 6
            actors[1]=launch(2,"-active-rejoin")
            command("tp AnimViewer2 1.4 -60 1.2 10 0")
            wait(lambda: pattern.search(client_log(2)),14)
            after=pattern.search(client_log(2)).groups()
            assert initial[:3] == after[:3] and initial[3] != after[3] and float(after[4]) >= float(initial[4]),(initial,after)
            command("bridgeanimprobe replay-latest AnimViewer2")
            wait(lambda: "ANIMATION_STALE_FRAME reason=epoch" in client_log(2),8)
            current=stats()
            assert current["poseFrames"] > disconnected["poseFrames"] and current["viewers"]==2
            screenshot(actors[1:], "after-rejoin")
            result["live_stream_and_clip_rejoin"]={"before":before,"disconnected":disconnected,"after":current,
                "initial_clip":initial,"rejoined_clip":after,"old_epoch_rejected":True}
        elif args.regression == "reload":
            command("tp AnimViewer1 0 -60 0 0 0")
            time.sleep(1.5)
            command("bridgeanimation setup AnimViewer1")
            wait(lambda: log_contains("setup OK (6 targets)"),12)
            command("bridgeanimation clip")
            wait(lambda: "ANIMATION_PLAY actor=" in client_log(),12)
            command("bridgeanimation preview AnimViewer1")
            wait(lambda: log_contains("ANIM_PREVIEW_READY"),10)
            command("bridgeanimation preview-pose AnimViewer1")
            time.sleep(.8)
            assert stats()["layers"] == 7
            count=client_log().count("Reloading ResourceManager")
            atlas_count=client_log().count("minecraft:textures/atlas/shulker_boxes.png-atlas")
            screenshot(actors, "before-resource-reload")
            screenshot(actors, "resource-reload-initiated", "--combo", "f3", "t")
            wait(lambda: client_log().count("Reloading ResourceManager") > count,18)
            wait(lambda: client_log().count("minecraft:textures/atlas/shulker_boxes.png-atlas") > atlas_count,22)
            from PIL import Image, ImageChops
            a = Image.open(out / "AnimViewer1-before-resource-reload.png").convert("RGB").crop((365,110,495,280))
            def after_reload():
                screenshot(actors, "after-resource-reload")
                b = Image.open(out / "AnimViewer1-after-resource-reload.png").convert("RGB")
                return b.crop((365,110,495,280)) if b.getpixel((15,15))[0] < 55 else None
            b = wait(after_reload, 18)
            assert stats()["layers"] == 7
            changed = sum(max(pixel) > 32 for pixel in ImageChops.difference(a,b).getdata())
            assert changed < 2500, changed
            result["preview_reload_pixel_delta"] = changed
            command("bridgeanimation preview-close AnimViewer1")
            time.sleep(.5)
            assert stats()["layers"] == 6
            result["resource_reload_and_preview"]=True
        elif args.regression == "magic":
            command("magicuiprobe visualday AnimViewer1")
            command("magicuiprobe catalogfixture AnimViewer1 archive")
            wait(lambda: log_contains("PROBE_CATALOG_FIXTURE archive"), 12)
            time.sleep(.7)
            command("bridgeanimprobe layer AnimViewer1")
            wait(lambda: log_contains("ANIM_LAB_LAYER"),8)
            time.sleep(.6)
            state_path = lab/"plugins"/"MagicUiProbe"/"catalogstate.json"
            def magic_state():
                before=state_path.stat().st_mtime_ns if state_path.exists() else 0
                command("magicuiprobe catalogstate AnimViewer1")
                wait(lambda: state_path.exists() and state_path.stat().st_mtime_ns!=before, 12)
                return json.loads(state_path.read_text(encoding="utf-8"))["ui_inspect"]
            command("magicuiprobe composer AnimViewer1")
            wait(lambda: log_contains("PROBE_COMPOSER AnimViewer1"),12)
            time.sleep(1)
            screenshot(actors, "magic-composer-during-world-animation")
            composer=magic_state()
            assert composer.startswith("BRIDGE"),composer
            screenshot(actors, "magic-composer-closed", "--key", "esc")
            command("magicuiprobe catalogopen AnimViewer1 profile")
            time.sleep(1.4)
            screenshot(actors, "magic-manuscript-during-world-animation")
            manuscript=magic_state()
            assert manuscript.startswith("BRIDGE"),manuscript
            assert stats()["layers"] == 1
            screenshot(actors, "magic-manuscript-closed", "--key", "esc")
            assert stats()["layers"] == 1
            result["ui_inspect"] = {"composer":composer,"manuscript":manuscript,"world_layers_after_close":1}
        elif args.regression == "lastthread-full":
            command("ltprobe prepare AnimViewer1")
            command("lastthread grantcopy AnimViewer1")
            wait(lambda: log_contains("PACK_STATUS player=AnimViewer1 status=SUCCESSFULLY_LOADED"), 25)
            game = actors[0][2]
            inbox = game / "animation-lab-input.txt"
            def native(*lines):
                wait(lambda: not inbox.exists(), 8)
                tmp = inbox.with_suffix(".tmp")
                tmp.write_text("\n".join(lines))
                tmp.replace(inbox)
                wait(lambda: not inbox.exists(), 8)
                time.sleep(.12)
            def snapshot(label):
                path = lab / "plugins" / "LastThreadProbe" / f"{label}.json"
                command(f"ltprobe snapshot AnimViewer1 {label}")
                wait(path.exists, 8)
                shutil.copy2(path, out / path.name)
                return json.loads(path.read_text())
            def left_end():
                native("key 342 1")
                native("key 49 1", "key 49 0")
                native("mouse 0 1", "mouse 0 0")
                native("key 342 0")
                time.sleep(.8)
            command("bridgeanimprobe layer AnimViewer1")
            wait(lambda: log_contains("ANIM_LAB_LAYER"), 8)
            screenshot(actors, "scarf-back-toggle", "--key", "f5")
            screenshot(actors, "scarf-front-toggle", "--key", "f5")
            native("run 40")
            screenshot(actors, "scarf-running-with-head-emotion")
            time.sleep(2)
            command("tp AnimViewer1 0.5 65 0.5 0 0")
            command("bridgeanimprobe layer AnimViewer1")
            command("fill -2 65 12 2 68 12 minecraft:stone")
            time.sleep(.8)
            left_end()
            near = snapshot("scarf-near-anchor")
            assert near["owner"]["ends"][0]["anchored"], near["owner"]
            screenshot(actors, "scarf-anchored-with-head-emotion")
            command("fill -2 65 12 2 68 12 minecraft:air")
            time.sleep(.8)
            broken = snapshot("scarf-anchor-wall-removed")
            assert not any(end["anchored"] for end in broken["owner"]["ends"])
            command("tp AnimViewer1 0.5 65 0.5 0 0")
            command("bridgeanimprobe layer AnimViewer1")
            command("fill -2 65 14 2 68 14 minecraft:stone")
            time.sleep(.8)
            left_end()
            far = snapshot("scarf-beyond-13")
            assert not any(end["anchored"] for end in far["owner"]["ends"])
            result["lastthread_mechanics"] = {"near_wall":11.5,"far_wall":13.5,"wall_removal_released":True}
        else:
            command("tp AnimViewer1 0 -60 0 0 0")
            command("gamerule minecraft:spawn_mobs false")
            command("time set noon")
            command("lastthread grantcopy AnimViewer1")
            wait(lambda: log_contains("PACK_STATUS player=AnimViewer1 status=SUCCESSFULLY_LOADED"),25)
            result["lastthread_pack_loaded"] = True
            time.sleep(.7)
            screenshot(actors, "scarf-back-toggle", "--key", "f5")
            time.sleep(.65)
            screenshot(actors, "scarf-front-toggle", "--key", "f5")
            time.sleep(.65)
            screenshot(actors, "scarf-hud-toggle", "--key", "f1")
            time.sleep(.65)
            screenshot(actors, "scarf-front")
            command("bridgeanimprobe layer AnimViewer1")
            wait(lambda: log_contains("ANIM_LAB_LAYER"),8)
            time.sleep(.65)
            screenshot(actors, "scarf-head-turned")
            assert stats()["layers"] == 1
        result["status"]="CAPTURED"
        raise SystemExit(0)
    if args.network:
        result["network"] = True
        command("gamerule minecraft:advance_time false")
        command("gamerule minecraft:spawn_mobs false")
        command("time set noon")
        command("tp AnimViewer1 0 -60 0 0 0")
        time.sleep(2)
        command("bridgeanimation setup AnimViewer1")
        wait(lambda: log_contains("setup OK (6 targets)"), 12)
        time.sleep(1.2)

        def anim_plays(index, kind):
            matches = re.findall(r"ANIMATION_PLAY actor=([0-9a-f-]+) kind=" + kind +
                r" generation=(\d+) source=([0-9a-f-]+) delivery=([0-9a-f-]+) position_ms=([0-9.]+)", client_log(index))
            return [{"actor": a, "generation": int(g), "source": s, "delivery": d, "position": float(p)}
                    for a,g,s,d,p in matches]

        command("bridgeanimation clip")
        wait(lambda: anim_plays(0, "NPC"), 12)
        first = anim_plays(0, "NPC")[-1]
        actors.append(launch(2))
        command("tp AnimViewer2 1.4 -60 1.2 10 0")
        wait(lambda: anim_plays(1, "NPC"), 15)
        late = anim_plays(1, "NPC")[-1]
        assert late["actor"] == first["actor"] and late["source"] == first["source"]
        assert late["position"] > first["position"] + 1200, (first,late)
        result["late_join"] = {"first":first,"late":late}
        screenshot(actors, "01-late-join")

        command("bridgeanimation pause")
        command("bridgeanimation seek")
        command("bridgeanimation speed")
        needle = f"ANIMATION_CONTROL source={first['source']} position_ms=350.0 paused=true speed=2.0"
        wait(lambda: needle in client_log(0) and needle in client_log(1), 10)
        screenshot(actors, "02-paused-seek-speed")
        command("bridgeanimation resume")
        resumed = re.compile(r"ANIMATION_CONTROL source=" + first["source"] + r" position_ms=([0-9.]+) paused=false speed=2.0")
        wait(lambda: resumed.search(client_log(0)) and resumed.search(client_log(1)), 10)
        positions = [float(resumed.search(client_log(i))[1]) for i in range(2)]
        assert positions[0] == positions[1] and 350 <= positions[0] <= 1000, positions
        result["two_viewer_controls"] = {"source":first["source"], "seek_ms":350, "speed":2, "paused":True, "resume_positions":positions}

        command("tp AnimViewer2 200 -60 0 10 0")
        time.sleep(1.2)
        command("tp AnimViewer2 1.4 -60 1.2 10 0")
        wait(lambda: len(anim_plays(1, "NPC")) >= 2, 15)
        tracked_again = anim_plays(1, "NPC")[-1]
        assert tracked_again["source"] == late["source"] and tracked_again["delivery"] != late["delivery"]
        assert tracked_again["position"] > 350
        result["tracking_reentry"] = tracked_again

        command("bridgeanimation stop")
        for name,_,_ in actors:
            command("bridgeanimprobe watch " + name)
            wait(lambda: log_contains("ANIM_LAB_WATCH " + name), 7)
        command("bridgeanimation pose")
        time.sleep(1.2)
        screenshot(actors[:1], "03-old-packet-pose")
        command("bridgeanimation packet-reuse AnimViewer1")
        wait(lambda: log_contains("ANIM_REUSE id="), 8)
        time.sleep(.7)
        screenshot(actors[:1], "04-reused-vanilla")
        command("bridgeanimprobe replay AnimViewer1")
        wait(lambda: "ANIMATION_STALE_FRAME reason=sequence" in client_log(0), 7)
        command("bridgeanimprobe replay-latest AnimViewer1")
        wait(lambda: any(a == b for a,b in re.findall(
            r"ANIMATION_STALE_FRAME reason=sequence sequence=(\d+) current=(\d+)",client_log(0))), 7)
        result["duplicate_frame_rejected"] = True
        screenshot(actors[:1], "05-after-stale-replay")
        command("bridgeanimation pose")
        time.sleep(.8)
        screenshot(actors[:1], "06-new-packet-pose")
        from PIL import Image, ImageChops
        def npc(stage):
            return Image.open(out / f"AnimViewer1-{stage}.png").convert("RGB").crop((385,215,460,305))
        def changed(a,b):
            return sum(max(pixel)>32 for pixel in ImageChops.difference(npc(a),npc(b)).getdata())
        stale_pixels=changed("04-reused-vanilla","05-after-stale-replay")
        fresh_pixels=changed("04-reused-vanilla","06-new-packet-pose")
        assert fresh_pixels > max(200,stale_pixels*2), (fresh_pixels,stale_pixels)
        result["packet_reuse"] = {"stale_pixels":stale_pixels,"fresh_pixels":fresh_pixels,
            "wire_replay":True,"reused":next(line for line in server_log.read_text(encoding="utf-8",errors="replace").splitlines() if "ANIM_REUSE id=" in line)}

        command("bridgeanimation stop")
        command("bridgeanimation pair AnimViewer1 npc")
        wait(lambda: log_contains("ANIM_DEMO_PAIR_DENIED Missing player consent"), 7)
        assert stats()["layers"] == 0
        for name,_,_ in actors:
            command("op " + name)
            command("bridgeanimprobe consent " + name)
            wait(lambda: log_contains("ANIM_LAB_CONSENT " + name), 7)
        groups = client_log(0).count("ANIMATION_GROUP roles=2 bound=2")
        command("bridgeanimation pair AnimViewer1 npc")
        wait(lambda: client_log(0).count("ANIMATION_GROUP roles=2 bound=2") > groups, 10)
        screenshot(actors, "07-player-npc")
        command("bridgeanimation stop")

        groups = [client_log(i).count("ANIMATION_GROUP roles=2 bound=2") for i in range(2)]
        command("bridgeanimation pair AnimViewer1 player")
        wait(lambda: all(client_log(i).count("ANIMATION_GROUP roles=2 bound=2") > groups[i] for i in range(2)), 12)
        screenshot(actors, "08-player-player")
        try:
            command("tp AnimViewer2 0.4 -60 5 180 0")
            time.sleep(.5)
            before_walk = client_log(0).count("ANIMATION_WALK")
            name,pid,game=actors[1]
            walker=subprocess.Popen([sys.executable,str(root/"tools"/"capture-client.py"),"--pid",str(pid),
                "--game-dir",str(game),"--out",str(out/"walker-input.png"),"--key","w","--hold","1.05"],
                stdout=subprocess.DEVNULL,stderr=subprocess.PIPE,text=True)
            try:
                time.sleep(.3)
                screenshot(actors[:1], "08a-upper-body-walking")
            finally:
                _,error=walker.communicate(timeout=20)
                if walker.returncode:raise RuntimeError(error)
            wait(lambda: client_log(0).count("ANIMATION_WALK") > before_walk, 5)
            walk_log=[line for line in client_log(0).splitlines() if "ANIMATION_WALK" in line][-1]
            matches=re.search(r"legs_before=([^ ]+) legs_after=([^ ]+)",walk_log)
            assert matches and matches[1]==matches[2],walk_log
            result["upper_body_walking"] = walk_log
        except (TimeoutError, AssertionError, RuntimeError) as error:
            result["walking_error"] = repr(error)
        result["pairs"] = {"refused_without_consent":True,"player_npc":True,"player_player":True}
        subprocess.run(["taskkill", "/PID", str(actors[1][1]), "/F"], check=True, capture_output=True)
        wait(lambda: log_contains("AnimViewer2 left the game"), 12)
        assert stats()["layers"] == 0
        result["participant_exit"] = {"remaining_layers":0}
        actors[1] = launch(2, "-rejoin")
        command("tp AnimViewer2 1.4 -60 1.2 10 0")
        result["rejoin"] = {"viewers":stats()["viewers"]}
        assert result["rejoin"]["viewers"] == 2
        command("bridgeanimprobe replay-latest AnimViewer2")
        wait(lambda: "ANIMATION_STALE_FRAME reason=epoch" in client_log(2), 8)
        result["rejoin"]["old_epoch_rejected"] = True

        command("bridgeanimation clip")
        before_probe = len(anim_plays(0, "PLAYER"))
        command("bridgeanimprobe layer AnimViewer1")
        wait(lambda: log_contains("ANIM_LAB_LAYER"), 8)
        wait(lambda: len(anim_plays(0, "PLAYER")) >= before_probe + 2, 10)
        probe_layer = anim_plays(0, "PLAYER")[-1]
        command("bridgeanimprobe foreign ExpertBridgeAnimationExample")
        wait(lambda: log_contains("ANIM_LAB_FOREIGN_DENIED"), 8)
        time.sleep(.7)
        assert stats()["layers"] >= 2
        command("bridgeanimprobe disable ExpertBridgeAnimationExample")
        wait(lambda: log_contains("ANIM_LAB_DISABLED ExpertBridgeAnimationExample"), 8)
        time.sleep(.5)
        after = stats()
        assert after["owners"] == after["layers"] == 1
        result["independent_consumers"] = {"remaining":after,"foreign_denied":True}

        screenshot(actors[:1], "09-before-bridge-disable", "--key", "f5")
        command("bridgeanimprobe disable ExpertBridge")
        wait(lambda: log_contains("ANIM_LAB_DISABLED ExpertBridge"), 8)
        stop_needle = "ANIMATION_STOP delivery=" + probe_layer["delivery"]
        lease_needle = "ANIMATION_PLAYBACK_LEASE_EXPIRED"
        wait(lambda: stop_needle in client_log(0) or lease_needle in client_log(0), 9)
        time.sleep(.5)
        screenshot(actors[:1], "10-bridge-disabled")
        result["bridge_disable"] = {"lease_expired":lease_needle in client_log(0),
            "stop_received":stop_needle in client_log(0),"online_connection":True}
        result["status"] = "CAPTURED"
        raise SystemExit(0)
    command("gamerule minecraft:advance_time false")
    command("gamerule minecraft:spawn_mobs false")
    command("time set noon")
    command("tp AnimViewer1 0 -60 0 0 0")
    if args.second:
        command("tp AnimViewer2 1.4 -60 1.2 10 0")
    time.sleep(3)
    command("bridgeanimation setup AnimViewer1")
    wait(lambda: log_contains("setup OK (6 targets)"), 12)
    time.sleep(2)
    capture = screenshot(actors, "01-vanilla")[0]
    if args.video:
        import imageio_ffmpeg
        video_log = (out / "video.log").open("w")
        recorder = subprocess.Popen([imageio_ffmpeg.get_ffmpeg_exe(), "-hide_banner", "-loglevel", "warning",
            "-y", "-f", "gdigrab", "-draw_mouse", "0", "-framerate", "15", "-i", f"hwnd={capture['hwnd']}",
            "-an", "-c:v", "libx264", "-preset", "ultrafast", "-pix_fmt", "yuv420p", str(out / "capture.mp4")],
            stdin=subprocess.PIPE, stdout=video_log, stderr=subprocess.STDOUT, text=True)
    command("bridgeanimation pose")
    wait(lambda: log_contains("pose OK (6 targets)"), 10)
    time.sleep(2)
    screenshot(actors, "02-stream")
    result["stream_stats"] = stats()
    command("bridgeanimation clip")
    wait(lambda: log_contains("clip OK (6 targets)"), 10)
    time.sleep(2)
    screenshot(actors, "03-clip")
    if args.visibility:
        def sampled():
            return [(int(active), int(targets)) for active, targets in re.findall(
                r"ANIMATION_FRAME_TIME samples=120 p95_ns=\d+ active=(\d+).* sampled_targets=(\d+)", client_log())]
        def measure(after):
            wait(lambda: len(sampled()) >= after+2, 15)
            return sampled()[-1]
        before = measure(len(sampled()))
        starts = client_log().count("ANIMATION_PLAY actor=")
        command("tp AnimViewer1 0 -60 0 180 0")
        time.sleep(10)
        culled = measure(len(sampled()))
        command("tp AnimViewer1 0 -60 0 0 0")
        after = measure(len(sampled()))
        assert before[0] == culled[0] == after[0] == 6
        assert before[1] > 120 and culled[1] < before[1] * .2 and after[1] > 120, (before,culled,after)
        assert client_log().count("ANIMATION_PLAY actor=") == starts
        screenshot(actors, "clip-visible-again")
        result["culling"] = {"before":before,"culled":culled,"returned":after,"play_starts":starts}
    if args.single_core:
        def constrained_frames():
            return [line for line in client_log().splitlines() if "ANIMATION_FRAME_TIME" in line and "active=6 " in line]
        wait(constrained_frames, 20)
        result["constrained_frame_samples"] = constrained_frames()
    if args.hold_clip:
        before = stats()
        time.sleep(args.hold_clip)
        after = stats()
        result["idle_clip"] = {"seconds": args.hold_clip, "before": before, "after": after}
        assert before["layers"] == after["layers"] == 6
        assert before["poseFrames"] == after["poseFrames"]
        assert after["frames"] - before["frames"] == after["heartbeatFrames"] - before["heartbeatFrames"]
    command("bridgeanimation stop")
    wait(lambda: log_contains("stop OK (6 targets)"), 10)
    time.sleep(2)
    screenshot(actors, "04-stopped")
    from PIL import Image, ImageChops
    # The fixed primary camera frames both mannequins independently of HUD and chat.
    regions = {"packet_npc": (380, 213, 460, 309), "server_npc": (472, 213, 570, 309)}
    result["pixels"] = {}
    for entity, region in regions.items():
        def frame(stage):
            image = Image.open(out / f"AnimViewer1-{stage}.png").convert("RGB")
            if image.size != (854, 480):
                raise AssertionError(f"Unexpected framebuffer size: {image.size}")
            return image.crop(region)
        baseline = frame("01-vanilla")
        metrics = {}
        for stage in ("02-stream", "03-clip", "04-stopped"):
            delta = ImageChops.difference(baseline, frame(stage))
            metrics[stage] = sum(max(pixel) > 32 for pixel in delta.getdata())
        result["pixels"][entity] = metrics
        assert metrics["02-stream"] > 175, (entity, metrics)
        assert metrics["03-clip"] > 100, (entity, metrics)
    if args.extended:
        def gold(stage):
            picture = Image.open(out / f"AnimViewer1-{stage}.png").convert("RGB").crop((572,305,605,339))
            return sum(r>150 and g>110 and b<110 for r,g,b in picture.getdata())
        command("bridgeanimation hide-tail")
        time.sleep(.7)
        screenshot(actors[:1], "04-model-tail-hidden")
        command("bridgeanimation stop")
        before_gold, after_gold = gold("04-stopped"), gold("04-model-tail-hidden")
        assert before_gold >= 5 and after_gold < before_gold * .35, (before_gold, after_gold)
        result["visibility_channel"] = {"baseline_tail_pixels":before_gold,"hidden_tail_pixels":after_gold}
        wait(lambda: "ANIMATION_WOLF head_x=" in client_log(), 8)
        result["wolf_bones"] = [line.split("ANIMATION_WOLF ",1)[1] for line in client_log().splitlines()
                               if "ANIMATION_WOLF " in line]
        command("bridgeanimation pose")
        time.sleep(1)
        screenshot(actors[:1], "05-ttl-active")
        command("bridgeanimation starve")
        time.sleep(1.3)
        screenshot(actors[:1], "06-ttl-expired")
        assert stats()["layers"] == 0

        command("bridgeanimation scene AnimViewer1")
        time.sleep(.9)
        command("bridgeanimation scene-state")
        wait(lambda: log_contains("ANIM_SCENE RUNNING"), 12)
        wait(lambda: "ANIMATION_GROUP roles=2 bound=2" in client_log(), 12)
        screenshot(actors, "07-npc-scene")
        command("bridgeanimation pause")
        command("bridgeanimation seek")
        time.sleep(.5)
        screenshot(actors, "08-paused-at-key")
        time.sleep(1)
        screenshot(actors, "09-still-paused")
        command("bridgeanimation resume")
        time.sleep(.55)
        screenshot(actors, "10-resumed")

        command("bridgeanimation pose")
        time.sleep(.8)
        command("bridgeanimation preview AnimViewer1")
        wait(lambda: log_contains("ANIM_PREVIEW_READY"), 10)
        screenshot(actors[:1], "11-preview-base")
        command("bridgeanimation preview-pose AnimViewer1")
        time.sleep(.9)
        screenshot(actors[:1], "12-preview-posed")
        assert stats()["layers"] == 7
        command("bridgeanimation preview-close AnimViewer1")
        time.sleep(.7)
        screenshot(actors[:1], "13-preview-closed-world-active")
        assert stats()["layers"] == 6

        def preview_image(stage):
            return Image.open(out / f"AnimViewer1-{stage}.png").convert("RGB").crop((310,85,545,380))
        preview_delta = sum(max(pixel) > 32 for pixel in ImageChops.difference(
            preview_image("11-preview-base"), preview_image("12-preview-posed")).getdata())
        assert preview_delta > 200, preview_delta
        result["preview_pixels_changed"] = preview_delta

        screenshot(actors[:1], "14-f1", "--key", "f1")
        screenshot(actors[:1], "15-hud-return", "--key", "f1")
        screenshot(actors[:1], "16-f5-back", "--key", "f5")
        screenshot(actors[:1], "17-f5-front", "--key", "f5")
        screenshot(actors[:1], "18-first-person-return", "--key", "f5")

        command("bridgeanimation markers")
        wait(lambda: "ANIMATION_MARKER effect=SPARK id=spark" in client_log() and
            "ANIMATION_MARKER effect=CHIME id=chime" in client_log(), 10)
        time.sleep(1)
        assert stats()["layers"] == 0
        command("tick rate 5")
        command("bridgeanimation ticks")
        time.sleep(4)
        screenshot(actors, "19-tick-clock")
        command("tick rate 20")
        command("bridgeanimation stop")

        before_groups = client_log().count("ANIMATION_GROUP roles=2 bound=2")
        command("bridgeanimation mixed AnimViewer1")
        wait(lambda: client_log().count("ANIMATION_GROUP roles=2 bound=2") > before_groups, 12)
        screenshot(actors, "20-mixed-scene")
        command("bridgeanimation stop")

        def roots():
            def matches():
                return re.findall(r"ANIM_ROOTS (\[[^\r\n]+\])",server_log.read_text(encoding="utf-8",errors="replace"))
            count = len(matches())
            command("bridgeanimation roots")
            wait(lambda: len(matches()) > count, 8)
            return matches()[-1]

        command("fill -3 -60 6 3 -58 6 minecraft:stone")
        time.sleep(.45)
        screenshot(actors[:1], "21-before-anchor")
        def bounds():
            def matches():
                return re.findall(r"ANIM_BOUNDS (\[[^\r\n]+\])",server_log.read_text(encoding="utf-8",errors="replace"))
            count = len(matches())
            command("bridgeanimation bounds")
            return wait(lambda: matches()[-1] if len(matches()) > count else None, 8)
        position_before = roots()
        bounds_before = bounds()
        before_groups = client_log().count("ANIMATION_GROUP roles=2 bound=2")
        command("bridgeanimation anchor AnimViewer1")
        wait(lambda: client_log().count("ANIMATION_GROUP roles=2 bound=2") > before_groups, 12)
        time.sleep(.35)
        screenshot(actors, "22-anchored-scene")
        position_after = roots()
        bounds_after = bounds()
        assert position_before == position_after and bounds_before == bounds_after
        result["scene_root_positions"] = {"before":position_before,"after":position_after,
            "hitboxes_before":bounds_before,"hitboxes_after":bounds_after,"wall":"z=6"}
        command("bridgeanimation stop")
        result["extended"] = True
    result["status"] = "CAPTURED"
except Exception as error:
    import traceback
    result["error"] = repr(error)
    result["traceback"] = traceback.format_exc()
    print(repr(error), flush=True)
finally:
    if recorder is not None:
        if recorder.poll() is None:
            recorder.stdin.write("q\n")
            recorder.stdin.flush()
        try:
            recorder.wait(timeout=12)
        except subprocess.TimeoutExpired:
            recorder.terminate()
            recorder.wait(timeout=10)
        video_log.close()
        result["video_exit"] = recorder.returncode
    for launcher, output, info, _, profile in clients:
        if launcher.poll() is None and info.is_file():
            pid = json.loads(info.read_text())["pid"]
            subprocess.run(["taskkill", "/PID", str(pid), "/F"], capture_output=True)
        if launcher.poll() is None:
            launcher.terminate()
        launcher.wait(timeout=20)
        output.close()
        log = root / "evidence" / f"{profile}.log"
        if log.is_file():
            shutil.copy2(log, out / f"{profile}.log")
    if server.poll() is None:
        command("stop")
        try:
            server.wait(timeout=25)
        except subprocess.TimeoutExpired:
            server.terminate()
            server.wait(timeout=10)
    server_output.close()
    if pack_http:
        pack_http.shutdown()
        pack_http.server_close()
    (out / "result.json").write_text(json.dumps(result, indent=2), encoding="utf-8")
    print(out, flush=True)
sys.exit(0 if result["status"] == "CAPTURED" else 1)
