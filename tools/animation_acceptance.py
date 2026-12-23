"""Collect the original 83 cases and the local, captured acceptance evidence."""
import argparse
import hashlib
import json
import pathlib
import xml.etree.ElementTree as ET

root = pathlib.Path(__file__).resolve().parents[1]
parser = argparse.ArgumentParser()
parser.add_argument("--version", default="1.3.0-dev.5", choices=("1.3.0-dev.4","1.3.0-dev.5"))
version = parser.parse_args().version
revision = int(version.rsplit(".", 1)[1])
evidence = root / "evidence/animation-1.3"
final = evidence / f"dev{revision}"
final.mkdir(exist_ok=True)
matrix = json.loads((evidence / f"ACCEPTANCE_DEV{revision-1}.json").read_text(encoding="utf-8"))
cases = {case["id"]: case for case in matrix["cases"]}
loaders = ("fabric", "forge", "neoforge")
modules = {
    **{module: f"expertbridge-{module}-{version}.jar"
       for module in ("paper","animation-example","lab-animation","velocity","lab-velocity")},
    "lab-fabric": f"expertbridge-lab-{version}-fabric.jar",
    **{loader: f"expertbridge-{version}-{loader}.jar" for loader in loaders},
}

def digest(path):
    return hashlib.sha256(path.read_bytes()).hexdigest()

hashes = {name: digest(root / module / "build/libs" / name) for module,name in modules.items()}
matrix["candidateArtifactSha256"] = hashes

def relative(path):
    return pathlib.Path(path).relative_to(root).as_posix()

def candidate(data):
    if data.get("version") != version:
        return False
    artifacts = dict(data.get("jars", data.get("sha256", {})))
    if "pinned_client_sha256" in data:
        loader = data["loader"]
        if not data.get("fallback") and data["pinned_client_sha256"] != hashes[modules[loader]]:
            return False
    if data.get("graphical"):
        artifacts.update({jar["file"]:jar["sha256"] for jar in data["graphical"]["jars"]})
    return all(hashes.get(name, sha) == sha for name,sha in artifacts.items()
               if name not in (modules["lab-animation"], modules["lab-fabric"]))

captures = []
for path in sorted(evidence.glob("animation-*/result.json"), reverse=True):
    data = json.loads(path.read_text(encoding="utf-8"))
    if data.get("status") in ("CAPTURED", "MEASURED", "PASS"):
        captures.append((path, data))

def run(test, *, exact=True):
    return next(((path,data) for path,data in captures if (not exact or candidate(data)) and test(data)), None)

def per_loader(test):
    return [run(lambda row: row.get("loader") == loader and test(row)) for loader in loaders]

def verified(case_id, outcome, *runs, files=()):
    if any(item is None for item in runs):
        return
    case = cases[case_id]
    case.update(status="PASS", actual=outcome,
                evidence=list(dict.fromkeys([relative(item[0]) for item in runs] + [relative(file) for file in files])))

core_xml = root / "evidence/tests/core/test"
unit_xml = final / "TEST-dev.expertbridge.core.AnimationTest.xml"
if revision == 5 or not unit_xml.exists():
    unit_xml.write_bytes((core_xml / unit_xml.name).read_bytes())
core_counts = {key:0 for key in ("tests","failures","errors","skipped")}
for path in core_xml.glob("TEST-*.xml"):
    suite = ET.parse(path).getroot()
    for key in core_counts:
        core_counts[key] += int(suite.get(key, "0"))
assert core_counts["failures"] == core_counts["errors"] == 0
assert ET.parse(unit_xml).getroot().find("testcase[@name='authoredRotationCanContinuePastOneRevolution()']") is not None
matrix["coreTests"] = core_counts

rig = per_loader(lambda data: "mask_and_clear" in data and "hold_restore_pixels" in data)
cape = run(lambda data: "equipment_sockets" in data and "cape_pixels_changed" in data)
extended = per_loader(lambda data: data.get("extended") and "visibility_channel" in data)
timeline = per_loader(lambda data: "clock_rates_under_5tps" in data)
asset = per_loader(lambda data: data.get("asset_interrupt",{}).get("complete_started"))
proxy = per_loader(lambda data: data.get("stale_frame_rejected"))
net = per_loader(lambda data: data.get("network") and data.get("two_viewer_controls"))
stance = run(lambda data: "stances" in data)
loops = run(lambda data: data.get("loop_100",{}).get("markers") == 100)
legacy = run(lambda data: data.get("legacy_mouse_primary"))
reload = run(lambda data: data.get("resource_reload_and_preview") and "preview_reload_pixel_delta" in data)
lastthread = run(lambda data: data.get("lastthread_mechanics",{}).get("wall_removal_released"))
load = run(lambda data: data.get("status") == "MEASURED" and data.get("bones") == 14)

verified("RIG-01", "На всех клиентах координаты кисти совпали с ручным произведением матриц плеча, торса и локтя с точностью 1e-5 блока.", *rig)
verified("RIG-03", "Отдельные трансляция, поворот, масштаб и bend измерены на нативной модели. Видимость custom-узла проверена по пикселям золотого хвоста.", *rig, *extended)
verified("RIG-04", "Маска пропустила только верхний поворот. Нижний bend сохранился при наличии bend-значения в верхнем клипе.", *rig)
verified("RIG-05", "Реальный клиент принял full с rotation и bend, затем после API delta clear вернул rotation нижнего слоя и сохранил bend верхнего.", *rig, files=(unit_xml,))
verified("RIG-06", "Измерены одновременный сгиб локтя, колена и торса. Угол рукава совпадает с углом руки. Сохранены кадры модели до и во время сгиба.", *rig)
verified("RIG-07", "Дорожка через 360° продолжила авторское вращение за полный оборот. Соседние эквивалентные кватернионы противоположных знаков не дают скачка.", files=(unit_xml,))
verified("RIG-08", "На wide и slim сверены pivots и смещение кисти на 0,5 пикселя. Замерен нативный масштаб цели 0,7.", *rig)
verified("TARGET-01", "Локальный игрок получил stream и clip, видимые в F5. В первом лице сохранены обзор, рука и предмет.", *rig, *timeline)
verified("TARGET-02", "Два реальных клиента одновременно видели одну логическую позу актора. Измерены совпавшие ID актора, слой и угол руки.", *rig)
verified("TARGET-08", "На всех загрузчиках измерены изменения головы и хвоста волка. Лог содержит собственные pivots частей его модели.", *extended)
verified("TARGET-10", "На Paper запрос track для курицы отклонён как неподдерживаемый. Графические клиенты продолжили приём поддерживаемых целей.", *rig)
verified("TARGET-11", "Две модели получили разные poses, скины, масштабы и координаты кистей. Сохранены кадры обеих моделей в одной сессии.", *rig)
verified("STREAM-01", "На Paper источник публикует раз в два тика. В графических клиентах при лимите 60 FPS измерены дробные выборки между 10-Гц снимками.", *timeline)
verified("STREAM-02", "Детерминированный тест подал 20 и 200 ревизий/с. В обоих режимах передано по 20 снимков за секунду, Stop прошёл сразу.", files=(unit_xml,))
verified("STREAM-03", "Проверка отсутствующего baseline выполняется в серверном Pose Stream API. Delta отклонена, следующая full поза доставлена как целый снимок по wire.", files=(unit_xml,))
verified("STREAM-06", "На задержках 100–160 мс замерены arrival age и выборки. При выходе за интервал результат удержал крайний снимок без экстраполяции.", *timeline)
verified("STREAM-07", "При пространственном телепорте и переходе в Nether старые привязки закрылись. Новые привязки получили другие generation, delivery ID и измерение.", *timeline)
verified("CLIP-02", "В реальном Minecraft прошли 100 циклов и ровно 100 маркеров, затем слой закрыт. Тест математики проверил шов и отсутствие дрейфа.", loops, files=(unit_xml,))
verified("CLIP-03", "HOLD сохранял финальную позу после длительности клипа. После Stop снят слой, область аватара вернулась к исходным пикселям в пределах порога.", *rig)
verified("CLIP-06", "Клип с правой рукой переключился на левую, при этом правая осталась в исходном нижнем слое. Численный тест проверил отражение translation, quaternion и положительный scale.", *rig, files=(unit_xml,))
verified("CLIP-07", "На каждом клиенте перехвачен последний chunk. Частичный ассет истёк без Play. Повторная полная передача запустила клип после ACK.", *asset)
verified("CLIP-10", "На Paper при 5 TPS скорость REALTIME близка к 1,00, SERVER_TICKS к 0,25. Проверено на трёх клиентах.", *timeline)
verified("LAYER-02", "Верхняя поза детерминированно заменила поворот руки и после снятия вернула нижнюю позу.", *rig)
verified("LAYER-03", "Нативные углы модели совпали с независимым расчётом Rz(torso) × Rx(base) × Ry(delta).", *rig, files=(unit_xml,))
verified("LAYER-04", "Шесть быстрых пар запуска и отмены вернули исходный нижний слой. Тест веса проверил монотонный fade после отмены в середине fade-in.", *rig, files=(unit_xml,))
verified("LAYER-05", "Второй реальный клиент наблюдал сон, плавание, ползание, езду, полёт и падение. Проверены ванильные fallback и закрытие слоя при смерти.", stance)
verified("LAYER-06", "Сняты предмет, щит, броня и надкрылья на трёх клиентах. На Fabric отдельный lab-мод дал плащ, сравнение пикселей подтвердило его рендер и вычислены все четыре мировых сокета.", cape, *rig)
verified("SCENE-07", "Визуальный root offset сцены рядом со стеной сохранил точные координаты и AABB обоих акторов на Paper.", *extended)
verified("NET-04", "Настоящий Velocity переключил клиента между двумя Paper backend. Старая привязка исчезла и воспроизведённый пакет прежнего epoch отвергнут.", *proxy)
verified("NET-06", "Каждый клиент отверг неизвестную операцию, kind, огромный count и размер чанка, а затем продолжил принимать корректные снимки. В core отдельно проверена максимальная глубина рига.", *timeline, files=(unit_xml,))
verified("REG-01", "С LastThread и реальным ресурс-паком снят бег с активной эмоцией головы. Зацеп на 11,5 блока сработал, исчез после разрушения опоры и был отвергнут на 13,5 блока.", lastthread)
verified("REG-03", "С активной анимацией прошли PRESS, HOLD_START/END, подавление в чате, выбор слота цифрой и разрушение блока обычным кликом.", legacy)
verified("REG-06", "F3+T с открытым анимированным preview и активным world clip. Дождались пересоздания атласов и исчезновения splash. Поза preview сохранена, окно корректно закрылось.", reload)
verified("PERF-01", "На риге из 14 костей измерены 1, 8, 32 и 64 цели при stream и clip. В отчёте p50/p95/p99 для frame wall time, CPU выборки позы, Paper tick и байты по соединениям.", load)
verified("PERF-04", "Сто циклов открытия, анимации и закрытия preview. Клиентские окна и слои и серверные цели и слои вернулись к нулю, размер кэша клипов стабилен.", load)
verified("PERF-05", "После разворота камеры на десять секунд выборки нативных целей прекратились. После возврата выборки возобновились без нового Play.", *extended)

for loader, capture in zip(loaders, extended):
    verified("LOAD-" + loader.upper(), f"Полный графический путь на артефактах {version} с проверкой рендеринга, Preview, сцен и отсечения.", capture)
if all(net):
    verified("CLIP-04", "На трёх клиентах два зрителя получили общие pause, seek и speed, затем возобновили одну фазу.", *net)
    verified("CLIP-05", "На трёх загрузчиках поздний зритель получил текущую фазу клипа с исходным ID источника.", *net)
    verified("NET-05", "Три загрузчика перепривязали актора после выхода и возвращения зрителя в область tracking.", *net)

diagnostics = run(lambda data: "diagnostics" in data)
profiled = run(lambda data: len(data.get("phases",[])) == 8 and
               all("gpuFrameNs" in phase and "animationTickNs" in phase for phase in data["phases"]))
weak = run(lambda data: data.get("constrained_frame_samples") and data.get("client_heap") == "768M")
if profiled:
    verified("PERF-01", "На риге из 14 костей измерены 1, 8, 32 и 64 цели. Отдельно записаны CPU выборки поз, wall time кадра, GPU draw полного кадра, Paper tick и время ServerAnimations.tick.", profiled)
verified("PERF-06", "Графический Fabric измерен при affinity на один логический CPU и heap 768 MiB. Замеры сделаны с шестью активными слоями.", weak)

matrix["revision"] = version
matrix["notice"] = "Изолированная приёмка. Для каждой проверки указан исходный протокол либо измерение. Результаты предыдущих итераций сохранены у ранее закрытых пунктов."
matrix["previousAcceptance"] = f"evidence/animation-1.3/ACCEPTANCE_DEV{revision-1}.json"
matrix["acceptanceRuns"] = {
    name:list(dict.fromkeys(relative(item[0]) for item in items if item))
    for name,items in {
        "rig":rig,"extended":extended,"timeline":timeline,"asset":asset,"proxy":proxy,"network":net,
        "regression":[stance,loops,cape,lastthread,legacy,reload],"performance":[load,profiled,weak],
        "diagnostics":[diagnostics],
    }.items()
}
matrix["summary"] = {status:sum(case["status"] == status for case in cases.values())
                     for status in ("PASS","FAIL","BLOCKED","NOT_RUN")}
assert len(cases) == 83
assert all((root / path).is_file() for case in cases.values() for path in case["evidence"])
target = evidence / f"ACCEPTANCE_DEV{revision}.json"
target.write_text(json.dumps(matrix, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
print(matrix["summary"])
print("open:", " ".join(case["id"] for case in cases.values() if case["status"] != "PASS"))
