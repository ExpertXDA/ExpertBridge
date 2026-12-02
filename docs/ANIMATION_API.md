# ExpertBridge Animation API

В 1.3.0-dev.6 добавлен расширенный профиль для вращения и смещения удерживаемого предмета. Клиент с согласием объявляет схемы 5, 4, 3 и 2, сервер выбирает наивысшую общую. Базовый риг и его клипы по-прежнему работают по схеме 2.

Серверный адаптер проверяется на standalone Paper 1.21.11. В standalone Bukkit-сборке он требует Entity.getTrackedBy. В consumer проверяй `hasAnimations()`. Анимации доставляются после согласия игрока и согласования схемы через существующий канал `expertbridge:main`.

## Подключение

Добавь `expertbridge-api` как `compileOnly`, а `ExpertBridge` как зависимость в plugin.yml. Получи `ExpertBridgeApi` из Bukkit ServicesManager. Для ассетов используй namespace, равный имени consumer-плагина в нижнем регистре.

```java
var bridge = Bukkit.getServicesManager().load(ExpertBridgeApi.class);
if (bridge == null || !bridge.hasAnimations()) {
    // Выбрать fallback consumer-плагина.
    return;
}
var animation = bridge.animations();
var owner = animation.owner(plugin.getName());
var target = owner.track(entity.getUniqueId());
var stream = owner.openStream(target, Animations.Layer.additive("wave"));
var lift = Animations.Quaternion.axisAngle(1, 0, 0, 1.2f);
stream.publish(Animations.PoseFrame.full(1,
    Map.of("right_arm", Animations.Transform.rotate(lift))));
```

Публикуй позы из своей timeline, обычно каждые два серверных тика. Можно собрать immutable `PoseFrame` в worker и доставить его через серверный scheduler. Все вызовы сервиса, регистрация, публикация и Bukkit-доступ идут в серверном потоке. Устаревшая ревизия или неизвестный baseline возвращает `false`. Отправь полную позу со следующей ревизией. Для закрытия используются `close()` на stream, playback, target или owner. На Paper обработчик выключения consumer также закрывает его owner. Один consumer может держать свои слои на том же игроке, что и другой.

## Цели и каналы

| Профиль | Привязка | Каналы |
|---|---|---|
| Игрок, Mannequin, зомби | `owner.track(UUID)` | Translation, rotation, scale. Сгиб вдоль локальной оси X у конечностей и торса |
| Пакетный Mannequin или пакетный Player | `registerTarget(..., PACKET_NPC, HUMANOID, provider)` | Профиль humanoid. Provider сообщает UUID из spawn-пакета, мир и entity ID отдельно для каждого зрителя |
| Волк | `owner.track(UUID)` | Translation, rotation, scale. Отдельные `tail`, `upper_body`, четыре лапы |
| GUI-аватар | `registerTarget(..., PREVIEW, HUMANOID, provider)` | Отдельная поза в узле Bridge UI. Привязка через `Binding.preview(world, window, node)` |
| Модель Bridge | `registerTarget(..., MODEL, rig, provider)` | TRS и visibility по объявленным узлам. `Binding.model` содержит UUID и generation существующего `Visuals.Instance` |

Provider возвращает видимых зрителей после отправки spawn или публикации Visuals. При untrack убери binding. При замене актора закрой прежнюю цель и зарегистрируй новую. UUID логической цели и UUID из spawn могут отличаться. ID повторно используемого entity должен приходить с новым spawn UUID. Клиент также закрепляет конкретный объект сущности и принимает обновления только для уже открытой привязки.

Для произвольного рига используй одинаковые имена и порядок родителей в Rig и Visuals.Asset. Привязка по имени узла, bind-позу рендера задаёт сам Visuals.Asset. Для ванильных моделей bind-поза берётся из ModelPart конкретного рендера. Дельта локальная, +X вправо, +Y вверх, −Z вперёд, длины в блоках, кватернион XYZW. Если движок отдаёт мировые трансформации, сначала пересчитай их в локальные относительно родителя и убери bind-позу. Пиксели преобразуй в блоки до публикации. У нового движка должна быть явная таблица соответствия костей, особенно для root, torso и head.

Маска выбирает кости и целые каналы. Пустая маска разрешает все переданные каналы. В delta кадре `clear` снимает указанные каналы, а `pose` устанавливает переданные значения. Канал появляется или снимается на границе снимка. Клиент интерполирует численные значения каналов, присутствующих в обоих снимках. `REPLACE_REST` смешивает затронутые каналы к bind-позе плюс дельта. `ADDITIVE` накладывает локальный поворот справа от уже применённого поворота, то есть `base × delta`. Клиент сортирует слои по приоритету и стабильному ID серверной сессии. Отмена во время fade-in фиксирует достигнутый вес и плавно снижает его до нуля.

Во время сна, плавания, ползания, езды, полёта на надкрыльях и смерти слои Bridge не применяются: остаётся поза vanilla и установленных аниматоров. При обычном падении слой продолжает работать. В первом лице базовый риг использует ванильную камеру, руку и предмет. Начиная с dev.10 наличие Emotecraft, Player Animation Library или Player Animator не отключает Animation API. Поза игрока накладывается в конце PlayerModel.setupAnim после сторонних аниматоров: ADDITIVE использует текущую позу, REPLACE_REST заменяет только заданные каналы маски. Порядок слоёв Bridge не сравнивается с числовыми приоритетами PAL. Глобальная трансформация тела PAL также учитывается в креплениях Visual API. Точные версии, проверки и границы поддержки описаны в [ANIMATION_COMPATIBILITY.md](ANIMATION_COMPATIBILITY.md).

`Visuals.Bone.LEFT_HAND` и `RIGHT_HAND` привязывают вложения к кистям с учётом slim-модели и сгиба локтя. `CAPE` и `ELYTRA` дают точки крепления на торсе. Симуляция плаща, движение крыльев и ванильные движения активного предмета рассчитываются соответствующими рендерами поверх этих точек. Новые сокеты требуют `visuals.version(viewer) >= 4`. Старые виды креплений сохраняют прежний формат. При телепорте с изменением координат или измерения Paper закрывает привязку цели. Для продолжения после телепорта заново вызови `track` и открой стрим с полной позы.

### Предметы в руках

`Animations.HUMANOID_HELD_ITEMS` включает все каналы `HUMANOID` и две дополнительные кости `right_item`, `left_item`. Регистрируй клипы с расширенным ригом либо используй `owner.openStream(target, layer, Animations.HUMANOID_HELD_ITEMS)` для полной позы. Цель получай обычным `owner.track(UUID)`. Маску можно ограничить отдельной стороной и каналами `ROTATION` / `TRANSLATION`.

Трансформация локальна относительно предплечья и применяется после сгиба локтя. Поворот идёт вокруг центра ванильного крепления предмета в третьем лице. Она распространяется на нативный предмет и сокет кисти в Visuals. В первом лице к предмету локального игрока применяется ослабленное вращение с пределом 32° и смещение до 0,16 блока. Ванильная камера и рендер собственной модели работают по прежним правилам.

`animations.capabilities(viewer)` содержит `HELD_ITEM_SOCKETS` после согласования схемы 3. Расширенные клипы и стримы доставляются только таким зрителям. Для остальных зрителей consumer может выбрать базовый слой либо ванильный показ предмета. В одном owner можно использовать оба рига на одной цели с разными ID слоёв.

## Клипы и сцены

`registerClip` принимает отсортированные ключи, одну дорожку на кость и режим LINEAR, STEP или SMOOTH. Длинный оборот задавай несколькими ключами с разницей меньше 180°. `play` поддерживает ONCE, ограниченный LOOP и HOLD. Хэндл умеет pause, resume, seek и speed. Mirror доступен для встроенных ригов. `replaceClip` устанавливает новую версию для следующих запусков. Активные сессии сохраняют прежний клип и его хеш.

`Playback.clock()` выбирает REALTIME или SERVER_TICKS. В режиме SERVER_TICKS сервер присылает общий счётчик тиков только зрителям, у которых идёт такой клип. Клиент интерполирует показания в ограниченном буфере и останавливает ход анимации на последнем известном тике, если сервер перестал отвечать. `Marker` поддерживает декоративные CHIME и SPARK. CHIME проигрывается локально, SPARK выводится возле мировой сущности. Позднее подключение и seek пропускают уже пройденные маркеры. Маркеры не управляют командами или игровыми механиками.

`playScene` валидирует от 2 до 8 ролей до запуска. В одной сцене можно объединить клипы и стримы. У каждой стримовой роли опубликуй первый full через `scene.streams()`. Consumer проверяет согласие и передаёт список согласившихся игроков. В течение пяти секунд обязательные зрители должны видеть все роли и подтвердить проверенные ассеты. Сцена переходит из PREPARING в RUNNING либо завершается с VIEWER_TIMEOUT. Старт ролей отправляется одним сообщением или атомарно собираемой последовательностью частей. Поздний зритель получает текущее время видимых ему ролей. `ALL_ON_PARTICIPANT_END` закрывает остальные роли при остановке или исчезновении одной из целей.

Для выравнивания сцены передай `SceneAnchor` с общей мировой точкой, ориентацией и локальными смещениями ролей. Bridge считывает корни всех участников в один серверный тик при старте и преобразует anchor в локальные визуальные дельты. Provider для внешней цели должен реализовать `root()`. При отсутствии подходящего корня, другом мире или дельте дальше одного блока возвращается ANCHOR_UNAVAILABLE. Consumer отдельно отвечает за реальные перемещения, проверку препятствий и расстояния.

Для GUI дождись `Uis.Owner.onReady` и привяжи detached-цель к ID окна и ключу узла Entity Preview. Закрывай серверный handle в `onClose`. Клиент удаляет свои слои этого окна при закрытии и сохраняет мировые сессии.

## События жизненного цикла

`Owner.onLifecycle(listener)` подписывает consumer на последующие изменения его хэндлов. Обработчики вызываются на серверном потоке после применения изменений. Используй возвращённый `Subscription` для отписки. Закрытие owner завершает его сессии и подписки.

- `TargetEvent` сообщает регистрацию и закрытие цели или собственного lease цели.
- `SessionEvent` сообщает открытие и закрытие слоя. Причины различают ручное снятие, истечение потока, конец клипа, потерю цели и остановку Bridge.
- `DeliveryEvent` сообщает создание и снятие привязки слоя к зрителю. В событии есть ID сетевой доставки, binding и generation актора. Оно отражает состояние отправителя. Ассет подтверждается отдельно.
- `SceneEvent` сообщает PREPARING, RUNNING и конечное состояние сцены.
- `LifecycleOverflow` указывает на переполнение очереди при перегрузке listener. В этом случае сверяйся с текущим состоянием собственных хэндлов.

## Адаптер внешнего движка

`AnimationMapping` принимает явную таблицу имён, целевой rig и число блоков в единице источника. Сначала приведи исходную позу к parent-local дельте и осям Bridge. Для пикселей задай коэффициент `1d / 16`. Одна таблица используется для `full(revision, poses)` и `clip(id, duration, tracks, markers)`. `validate(poses)` возвращает имена исходных костей и причины отказа. При ошибке `full` и `clip` останавливают преобразование целиком.

| Кость примера | Целевая кость |
|---|---|
| `source.arm.R` | `right_arm` |
| `source.skull` | `head` |

Встроенный demo использует этот конвертер для клипа `wave`. Файл `plugins/ExpertBridgeAnimationExample/animations/wave.properties` задаёт углы в радианах. Команда `/bridgeanimation reload` перечитывает файл. Следующий запуск берёт новую версию клипа, а уже активные клипы продолжают с исходным ассетом.

В релизном каталоге `assets` лежат экспортированные клипы `wave`, `nod`, `look-independent`, `upper-body-walking`, `elbow-bend`, `full-body-loop`, `handoff-offer`, `handoff-receive` и `custom-tail`. Исходники ключей находятся в `tools/AnimationFixtures.java`. Генератор запускается Java 21 с JAR API и core в classpath и принимает каталог экспорта. Каждый `.ebclip` проверен декодером Animation schema 2. Два клипа handoff запускаются как роли одной сцены, игровое действие с предметом задаёт consumer.

## Доставка и диагностика

Wire 1 сохраняет старые операции 0–20. Операция 21 согласует animation schema, операция 22 несёт epoch, последовательность и тип animation message. Операция 23 подтверждает проверенный ассет или сообщает о его выпадении из кэша. Операция 24 запрашивает актуальные привязки текущего epoch после истечения lease. Версия анимационной схемы 2–3 согласуется отдельно от базового Bridge Wire 1. Pose Stream принимает full и delta со стороны Java API. На клиент идут коалесцированные полные снимки слоя до 20 Гц. Буфер 100 мс, TTL 750 мс, fade из настройки слоя. Базу для delta хранит сервер, так что wire-дельты и клиентский запрос их восстановления этой схеме не нужны.

Клипы передаются кусками до 24 КиБ, проверяются SHA-256 и декодируются после полной сборки. Сервер отправляет Play после подтверждения клиента. Клиент освобождает частичный ассет через пять секунд простоя. При отсутствии подтверждения активная доставка повторяется в пределах трёх попыток с интервалом 6,5 секунды. При выпадении ранее подтверждённого ассета из кэша клиент запрашивает его повторно в пределах текущего epoch и лимита частоты. Максимум 64 кости, 8 слоёв на цель, 20 000 ключей на клип, 128 клипов в библиотеке, 2 МиБ распакованных данных на клип, 32 МиБ активной библиотеки на сервере и кэша на клиенте. По истечении TTL стрим закрывается. Плейбек после доставки клипа передаёт команды и фазу, кадры строит клиент. Для активного плейбека Paper отправляет один heartbeat в секунду на зрителя. Если связь с сервисом пропала на 3,5 секунды, клиент снимает оставшиеся активные клипы и запрашивает новый снимок. Это работает и при отключении Bridge без выхода игрока с сервера. Явный Stop сохраняет заданный fade. Старый клиент или клиент без согласия не получает данные анимаций.

`/expertbridge animation stats` выводит число целей, слоёв, зрителей, клипов, исходящих пакетов и байтов, отдельно число кадров позы и heartbeat. Нужен `expertbridge.admin.status`. Demo-плагин предоставляет `/bridgeanimation setup <viewer>`, `pose`, `clip`, `ticks`, `scene <viewer>`, `mixed <viewer>`, `anchor <viewer>`, `preview <viewer>`, `preview-pose <viewer>`, `markers`, `stop`, `clear` и `status <viewer>`. Packet fixture использует Mojang-mapped Paper 1.21.11, остальной consumer использует Bukkit и публичный API Bridge.

На локальном Paper для разбора сессий можно включить `animation.debug-commands` в конфиге. С тем же серверным разрешением доступны `/expertbridge animation inspect <player|uuid>`, `sessions [player|uuid]`, `stop <session-uuid>` и `validate <namespace:clip>`. Список содержит слой, источник, часы, фазу и число зрителей. Проверка клипа показывает SHA-256 и параметры декодированного ассета.

## Установка и откат

Для локального теста поставь Paper JAR в plugins, клиентский JAR соответствующего loader в mods и отдельный demo JAR в plugins. API JAR нужен сборщику consumer. Перед заменой сохрани комплект server/client JAR и конфиги. Для отката останови стенд, верни прежний комплект и запусти заново. Сохранённые профили и настройки используют прежние схемы.

Статус сценариев, ограничения тестовых профилей и хеши сборок хранятся в `evidence/animation-1.3/ACCEPTANCE_DEV3.json`. Установка в production требует отдельной приёмки.


## Schema 4: exact scalar profile curves

`SCALAR_CURVES` adds bounded, immutable `ScalarTrack` values to `Clip`, evaluated by
`AnimationMath.sampleScalars` on the same playback phase and clock as transform tracks.
`ClientAnimations.Sample.scalars()` is the immutable per-frame result for a registered
render profile. This is not a pose stream or a second playback engine.

A scalar track declares its target path, unit (`UNITLESS`, `DEGREES`, `RADIANS`,
`PIXELS`, `BLOCKS`), interpolation and strictly ordered double-precision keys.
Times are milliseconds, explicit Hermite tangents are units per millisecond.
`STEP`, `LINEAR`, cubic `SMOOTH`, quintic `SMOOTHER`, `MONOTONE_CUBIC` and
explicit-tangent `HERMITE` are distinct algorithms. Monotone cubic uses zero endpoint
tangents and weighted harmonic interior tangents, with zero at a sign change.
No Euler wrapping, quaternion conversion or unit conversion happens in this sampler.
Outside the authored keys it clamps to the endpoint. Rendering profiles own axes,
source float conversion, clamping and final transform composition.

For the imported humanoid profile, names are `bone.<original-id>.<channel>`:
`rx/ry/rz` use degrees, `shiftX/height/shiftZ` use source pixels. Positive height
subtracts source model Y. Rotations remain Euler until the profile's Z-Y-X matrix
composition. Root-motion and non-bone targets require an explicitly supported profile.
A consumer must not treat arbitrary scalar paths as supported renderer channels.

Limits: 1024 scalar tracks, 20000 keys shared with transform tracks, duration at most
600000 ms, minimum scalar interval 0.000001 ms, finite values/tangents with absolute
value at most 1000000. Rig/profile validation may impose tighter semantic bounds.
Scalar clips cannot use the built-in mirror flag: profile-specific mirroring has not
been defined. The server rejects that combination rather than rendering it incorrectly.

The extended Clip constructor includes `loopStartMs` and `loopEndMs`. For LOOP,
the initial pass is `[0, loopEndMs)`, followed by repeated `[loopStartMs, loopEndMs)`;
the final finite repetition holds `loopEndMs`. ONCE/HOLD still use full duration.
Repeated ranges use the same server/client lifetime, seek, marker and pause machinery.

Old Clip constructors and legacy clip asset bytes (format 2) are preserved. Extended
clips use asset format 3, require negotiated schema 4, and are withheld from schema 2/3
viewers. Schema 3 retains held-item support and its 128-clip cache. Per-frame scalar
math and compilation tests do not establish live visual equivalence; profile rendering,
external animator compatibility and final game scenes still need live acceptance.


### Scalar pose snapshots (schema 4)

`PoseFrame.full(revision, transforms, new ScalarPose(values))` atomically publishes
continuous Euler/scalar values with the ordinary transform snapshot. Each value is a
`ScalarValue(unit, value, interpolation)` with STEP, LINEAR, SMOOTH or SMOOTHER.
The registered profile validates paths, units and discrete channel semantics before
admission. Flags and identifiers must use STEP and must not be numerically blended.

A provided ScalarPose replaces all scalar channels. An empty ScalarPose clears them.
An old-style full PoseFrame resets scalar state; an old-style delta preserves it.
Existing revision/baseline checks, scene start batching, buffering, stop/fade, owner
cleanup and TTL apply unchanged. `Sample.scalars()` shares the ordinary sample clock.
Channels appear/disappear at snapshot boundaries; incompatible units never interpolate.

Legacy pose packet type 0 remains byte-compatible. Scalar sessions use packet type 9
and SceneStart role tag 2, only for schema 4 peers. Clearing an established scalar
session remains type 9 even when the scalar map is empty. Snapshots are bounded to
1024 entries and 16384 encoded scalar bytes, inside the existing message budget.

Snapshots capture exact submitted states, not arbitrary continuous source trajectories.
Interpolating tick snapshots does not prove exact per-frame transition equivalence:
use authored curves or a supported procedural envelope when the source trajectory
contains nonlinear gait or pose-dependent geometry.


## Schema 5: bounded procedural scalar expressions

`SCALAR_EXPRESSIONS` adds optional `Clip.scalarProgram()`. Old Clip constructors remain
available; a ninth constructor argument supplies `ScalarProgram(nodes, outputs)`.
Programs use the existing clip phase, pause/seek/speed, loop, layer and asset lifecycle.
They have no independent clock, external state, dynamic callbacks, source code or I/O.

A `ScalarNode(op, a, b, c, constant)` references only earlier nodes; unused indices are
-1 and unused constants are zero. Constructors `constant`, `time`, `unary`, `binary`
and `ternary` make this explicit. TIME_MS is the bounded clip phase in milliseconds.
Supported operators: CONSTANT, TIME_MS, ADD, SUBTRACT, MULTIPLY, DIVIDE, MIN, MAX,
SIN, CEIL, FLOOR, CLAMP, WRAP_DEGREES, FLOAT32, LESS and SELECT. CLAMP inputs are
value/lower/upper; SELECT chooses b when a is nonzero, otherwise c. WRAP_DEGREES is
[-180,180). FLOAT32 performs an explicit Java float conversion, then returns double.
All other arithmetic is double, so source float rounding must be encoded explicitly.

Programs are eagerly evaluated in topological order, including both SELECT branches.
A division by zero, inverted clamp, nonfinite result or out-of-range result rejects
the entire sample. No partially evaluated pose is returned. Intermediate magnitudes
are limited to 1e12; output magnitudes to 1e6. Profile bounds can be tighter. Outputs
are `ScalarOutput(target, unit, node)` and cannot duplicate another program output
or an authored scalar track. The registered profile validates units and target names
at asset admission and each resulting scalar value before rendering.

Limits are 4096 nodes and 1024 outputs per program. Node evaluation plus output copy
counts toward a 65536-operation admission budget per viewer, across that viewer's
owners, actors and layers, matching the shared client render-frame evaluation budget.
The server manages delivery and clocks; it does not evaluate scalar programs and does
not sum the work of unrelated viewers. It preflights current/required audiences before
attaching any scene role, then rechecks new deliveries as audiences and bindings change.
Paused/held layers and delivered fade-outs retain their reservations. A synchronous
admission failure throws `AnimationCapacityException` with `VIEWER_SCALAR_OPERATIONS`.
A newly exposed over-budget viewer gets a `DeliveryRejected` lifecycle event; existing
viewers continue, and delivery retries when capacity is available. A required scene
viewer that cannot be admitted ends the scene with `RENDER_BUDGET_EXCEEDED`.
`diagnostics().rejectedViewerDeliveries` counts refusal episodes. Client-side budget
exhaustion or invalid arithmetic still drops the whole affected sample and stops that
playback rather than leaking NaN or partial transforms into the renderer.

`Owner.registerClips(List<Clip>)` validates and encodes the entire batch before an
atomic cache admission. On failure no role is registered. `AnimationCapacityException`
identifies registered-count, encoded-byte or decoded-byte pressure; malformed clips,
duplicate IDs and other state errors are not cache-pressure signals.
`Owner.releaseClipsIfUnused(Set<ActionId>)` releases the complete set or leaves it
unchanged when any version is playing/preparing or transferring. Consumers can evict
idle pairs and retry under actual pressure without touching live/preparing/observed
catalog generations. Existing `releaseClip` and `replaceClip` keep pinned versions
charged until the final playback/transfer pin ends. The limits remain 128 registered
clips, 32 MiB encoded and 64 MiB decoded; `decodedClipBytes` reports decoded usage.

An unfinished asset transfer expires after five seconds without a successfully sent
chunk, matching the client's partial-assembly timeout. Expiry releases the transfer
pin, not the independent registration or active/preparing-playback pin. Abandoned
retired assets are then reclaimed; later demand restarts at chunk zero. It never
continues from an index belonging to an expired client assembly. `expiredTransfers`
counts these expirations.

A failed `Stop` send remains pending with its exact delivery ID and fade duration,
even after its session or owner closes. Its scalar work remains reserved until the
Stop is accepted by the transport or the viewer epoch is invalidated. Every new
play/scene/stream delivery to that viewer waits behind pending Stops, preventing
stale-binding duplicates and bounding the pending queue by previously delivered
sessions, including zero-scalar-cost layers. Other viewers continue independently.
Retries are round-robin, at most 40 per tick, and at least 250 ms apart per record.
The fade reservation begins on the accepted send, not the failed attempt. A renewed
heartbeat is not evidence that an old layer stopped; no heartbeat/lease timeout is
used to release pending Stop work. `pendingStops` and `stopRetryAttempts` expose the
cleanup state. Owner lifecycle close events still describe server-side closure,
not client rendering acknowledgments. Disconnect/reconnect discards the old epoch's
pending Stops and fades; old Stop IDs are never replayed into the new epoch.

Programs use asset format 4 and require schema 5; schema-4 finite curves retain asset
format 3, while ordinary legacy clips retain asset format 2. The server never sends
program assets to older peers. Unknown versions and malformed DAG references reject.

Pose-dependent grounding is a second-stage operation of an installed render profile,
not a server-supplied function. The segmented profile owns transition ground targets,
source model scale and final pose floor queries; server gameplay coordinates remain
authoritative. Source transitions can therefore express sine gait, staged easing,
angle wrapping and explicit float rounding without streaming approximate 20Hz poses.

Verification checkpoint: full actual API/core/Minecraft-common compilation and 401
core tests passed. Independent source transition conversion compared 394548 values
with zero error across ENTER/JOIN/LEAVE, fractional ages and distance/angle boundaries.
These numeric checks do not establish complete live renderer or gameplay equivalence.

## Packed scalar storage (schema 9 capability, unchanged wire format 7)

`ScalarTrack` retains its record constructor and immutable `List<ScalarKey> keys()`
contract. The list now owns an interleaved primitive double array containing exact
`timeMs, value, tangent` triples. It retains no per-key objects. `keys().get(i)` and
iteration materialize immutable values on demand; object identity of keys is not a
contract. List equality/hash codes, signed zero, exact double tangents and source
float-interpolation arithmetic are preserved. A track constructed from another
track's immutable key list safely shares storage. Other lists are copied.

`keyCount()`, `keyTime(i)`, `keyValue(i)` and `keyTangent(i)` provide allocation-free
indexed reads. The core sampler and both scalar codecs use these primitives.
`ScalarTrack.fromPacked(target, unit, interpolation, triples)` defensively copies
its array and applies the same size, finite-number, unit, ordering and minimum-time-
interval validation as the list constructor. No caller receives a mutable array.

The conservative decoded cache charge is now based on actual retained storage:
4096 bytes per clip, 1024 per rig bone, 384 per marker, 512 per transform track plus
256 per transform key, 512 per scalar track plus 24 per scalar key, 80 per expression
node and 384 per expression output. Fixed terms cover strings, object/array headers,
list references and alignment for 64-bit HotSpot with references up to 8 bytes and
alignment up to 16 bytes. Shared objects/arrays are deliberately charged again.
This is a conservative admission estimate, not a process-heap or peak-GC guarantee.

The 8 MiB per-clip, 64 MiB decoded-cache and 32 MiB encoded-cache limits are unchanged.
`MAX_COMPACT_KEYS = 200,000` remains the historical schema-8 contract. Schema 9 uses
`MAX_PACKED_SCALAR_KEYS = floor(8 MiB / 24) = 349,525` as an absolute aggregate
allocation ceiling, derived from the minimum actual payload cost. This is not an
admissible clip size by itself: the full charge above reserves all metadata and the
higher transform-key cost. For example, one bone and six scalar tracks leave room
for exactly 349,184 keys, whose full charge is exactly 8 MiB; one more key rejects.
Noncompact clips still allow only 20,000 total keys shared by transform and scalar
tracks. Every clip, including compact formats 7/8/9, also retains a separate
20,000-key aggregate limit across all transform tracks. Compact storage does not
expand transform-key admission. Transform keys still count toward the combined
packed key ledger and their full decoded-byte charge.

The 65,535 per-track limit applies only to scalar curves and typed binary32 data
curves, not transform tracks. The 128 sampled-curve, 4096 node, 1024 output, 2 MiB
asset and 65,536 scalar-operation limits remain unchanged.

Compact decoding carries one cumulative count/byte ledger through direct and sampled
curves. It charges every alias separately, counts existing transform/rig/program data,
and reserves each track's 512-byte metadata plus payload before allocating. Counts,
vector lengths and available bytes are checked before arrays; final Clip construction
independently checks the complete graph. Time-vector count is bounded by the enclosing
track limit (1024 direct, 128 sampled), and their summed lengths cannot exceed the
remaining key/byte allowance. The absolute temporary ceiling is 349,525 doubles per
section, with the 2 MiB input imposing a smaller actual wire-time payload ceiling.
Only one section's vectors and one per-track scratch array (65,535 triples) are live
in addition to retained decoded data and encoded input. The defensive factory's copy
becomes the retained array. This bounds reachable scratch data, not total JVM heap or
uncollected garbage from multiple decodes. No per-key ScalarKey is retained.
Wire encoding shares exact time vectors without temporary boxed Double/ScalarKey
lists. Existing schema/format bytes and float-only-when-exact rules are unchanged.

Pure-Java verification includes immutable-list/array-input checks, bit-exact all-mode
sampling against the previous sampler, byte-identical compact encoding against the
previous encoder, malformed/truncated payload rejection, measured sampler allocation,
and retained-graph measurement with compressed and uncompressed JVM references.
Original-valid 523,995-byte and 517,175-byte stress files now retain about 4.3/4.5 MiB
rather than failing the old object-per-key estimate. This addresses decoded storage,
not every possible source-envelope bound or native visual/audio/network equivalence.

### Packed-storage capability negotiation

Schema 9 introduced the appended
`PACKED_SCALAR_STORAGE` capability. Existing capability ordinals and all asset
formats/bytes are unchanged. `COMPACT_SCALAR_CURVES` still starts at schema 8.
`Clip.requiresPackedScalarStorage()` reproduces the former decoded-admission
formula (4096 base, 256/track, 192/transform key, 48/scalar key, 64/node,
160/output), and requires schema 9 if the old estimate exceeds 8 MiB or the
aggregate count exceeds the historical 200,000 keys. An ordinary compact clip
that fits both old admission predicates remains valid for schema 8.
The compatibility charge is intentionally distinct from the current retained-size
estimate; decreasing the latter cannot silently broaden an old peer's contract.

The current client advertises supported schemas from `Animations.SCHEMA` down to
`MIN_SCHEMA`. The server retains the highest valid schema within the same epoch;
unknown versions and stale-epoch declarations do not grant capabilities. Therefore
new clients also negotiate with old servers that ignore newer schemas and accept
schema 8. A connection reset discards the previous peer's negotiated state.

`AnimationDelivery.supports` and `deliver` reject packed-dependent clips before
sending any asset chunk to a schema-8-or-older peer. Unsolicited ready ACKs cannot
turn an unsent asset into a supported one. For scenes, an unsupported required
viewer cannot start any role: normal preparation waits for compatible capability
and readiness, then emits existing `VIEWER_TIMEOUT` at five seconds if absent.
An unsupported optional observer is omitted without stopping supported required
participants. Supported peers still must successfully decode and ACK; a missing
or failed readiness ACK is not treated as success. Other cache/operation limits
remain independent and are not waived by schema 9.

### Count coverage is not full source-envelope coverage

The production LovsPlayer compiler's non-overflowing source-duration domain has a
conservative pre-reduction key ceiling of `(78 + 4) * 2048 + 25 * 4800 = 287,936`
with face data, or `(112 + 4) * 2048 = 237,568` with representable items and no face.
The 78 base curves are 72 body + 5 motion + 1 lead; native lead correction adds at
most four curves. Face lowering adds 2 time metadata + 20 numeric before/after +
3 flags. Item lowering adds 7 IDs + 3 attachments + 3 hidden + 21 numeric instead
of face. Entry blending/clock inlining adds nodes, not duplicate sampled curves.

These ceilings fit the absolute packed count bound. They do not prove wire, memory,
node, output or work admission for every source. A strict-valid 438,368-byte / 85,129-
node source still has 200,271 keys after exact body/face compaction; it now roundtrips
at 902,889 encoded bytes and a 4,930,872-byte decoded charge. A strict-valid c1 variant
of 467,786 bytes has 209,868 keys and a 5,161,200-byte decoded charge but exceeded the
unchanged 2 MiB encoded limit in format 7. The explicit schema-10 repair below admits
that exact fixture without raising the cap. Original parsing can also
accept integer-overflowed duration or non-finite metadata; those are not covered by
the useful finite-duration count argument. All these limits remain explicit rather
than silently dropping channels or claiming complete original-source parity.

### Explicit sparse tangents (schema 10, asset format 8)

`SPARSE_SCALAR_TANGENTS` is appended to the capability enum; prior ordinals stay
unchanged. `Clip.sparseScalarTangents` is an explicit opt-in and requires
`compactScalars=true`. All existing constructors default the new field to false,
retaining their format-7 bytes and schema-8/9 compatibility. Schema 9 continues to
mean packed decoded storage/count admission, not support for new wire syntax.

`Clip.withSparseTangentsIfNeeded()` is an API-only import-time selection helper.
It returns the same Clip when its exact format-7 bytes fit the existing 2 MiB cap.
Otherwise it selects one explicit sparse Clip, and rejects if that still exceeds
the cap. Existing explicit sparse opt-ins are never downgraded. It does not register
alternate assets, choose per-viewer payloads, or introduce another animation clock.
The shared `CompactScalarEncoding` immutable layout plans exact time-vector indices,
value/tangent flags and sizes without per-key objects or encoded buffers. Header
sizing includes Java modified UTF, transforms, markers and program fields. The core
writer consumes that layout, enforces the cap before buffer growth and verifies its
final size equals the planner. An unplanned compact field fails closed. The single
named cap is `Animations.MAX_CLIP_ENCODED_BYTES`; `AnimationWire.ASSET_BYTES` aliases it.

Format 8 retains format 7's grammar except for the permitted tangent-mask flag:
- Bit 0: values are float32 only if every value is exactly representable, including
  signed zero. Otherwise values remain doubles.
- Bit 1: a double tangent follows every value, as in format 7.
- Bit 2: immediately after the curve header, exactly `ceil(keyCount/8)` bytes give
  a tangent-presence mask, low bit first. Each value is followed by its double
  tangent only when that key's bit is set. An absent tangent means positive zero.
- Bits 1 and 2 cannot both be set. Unknown flags and nonzero final-mask padding
  reject. Format 7 still rejects any flag above 3, so new syntax cannot be smuggled
  into schema-8/9 assets. No caller-supplied mask length, count or index is allocated.

The writer chooses a mask only when its exact cost is less than dense tangents.
Every raw-bit-nonzero tangent is present, including negative zero, subnormals and
rare nonzero doubles. All original double time bits and tangent bits are retained.
Mask memory is at most 8192 bytes per curve. Payload availability is checked before
allocating the key array; the existing cumulative decoded ledger reserves the same
24 bytes per key plus all metadata, regardless of the compact wire size. The 8 MiB
clip, 64 MiB decoded/32 MiB encoded caches, count, node and operation guards stay.

`AnimationDelivery.supports`, detached `prepareClip`/`clipReady`, normal delivery,
required scenes and optional observers all require schema 10 for opted-in clips,
before any chunk. Schema-9 packed peers cannot obtain readiness with an unsolicited
ACK. Supported peers still need the normal successful decode ACK. There is no
silent format downgrade or data omission for older viewers.

The exact strict-valid 467,786-byte c1 source regression retains 209,868 keys and
5,161,200 decoded bytes. Format 7 requires 2,120,923 bytes; explicitly selected
format 8 uses 960,283 bytes. All 645,690 source/raw-bit checks pass. This repairs that
wire-expansion counterexample, not a proof of all original-valid content coverage
or native visual/audio/network parity. Numeric-domain guards are unchanged.
