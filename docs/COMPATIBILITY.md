# Compatibility audit — 2026-10-29

Target: Minecraft 1.21.11, Java 21. Runtime results below refer to the isolated Windows/Java 21 laboratory. See ACCEPTANCE.md for exact scope and open gates.

| Component | Pinned dependency | Audit evidence | Runtime |
|---|---|---|---|
| Fabric | Loader 0.19.2; API 0.141.6+1.21.11; Loom 1.14.10 | Official Fabric metadata saved in evidence/audit-fabric-loader.txt; dependencies in Gradle cache | See acceptance |
| NeoForge | 21.11.48; ModDev 2.0.148 | Official Maven metadata saved; inspected RegisterPayloadHandlersEvent and PayloadRegistrar from published sources | See acceptance |
| Forge | 1.21.11-61.2.4; ForgeGradle 7.0.40 | Official Forge version page; Maven metadata request returned HTTP 403 (not proof of missing platform) | See acceptance |
| Spigot API | 1.21.11-R0.1-20251231.154832-9 | Official snapshot metadata saved in evidence/audit-spigot.txt; shaded compile dependency downloaded from official Spigot repository | See acceptance |
| Paper | 1.21.11, isolated cached server (exact runtime build recorded by launch log) | Bukkit plugin channels, service registry and Bukkit main-thread scheduling | See acceptance |
| Velocity | 3.4.0-SNAPSHOT build 563; API 3.4.0-20260121.190037-118 | Proxy cannot infer or trust a backend identity from client data. Internal backend traffic must be authenticated and tied to the current ServerConnection | See acceptance |

Sources:
- https://www.fabricmc.net/2025/12/05/12111.html
- https://meta.fabricmc.net/v2/versions/loader/1.21.11
- https://maven.fabricmc.net/net/fabricmc/fabric-api/fabric-api/0.141.6+1.21.11/
- https://neoforged.net/news/21.11release/
- https://maven.neoforged.net/releases/net/neoforged/neoforge/maven-metadata.xml
- https://files.minecraftforge.net/net/minecraftforge/forge/index_1.21.11.html
- https://hub.spigotmc.org/nexus/content/repositories/snapshots/org/spigotmc/spigot-api/1.21.11-R0.1-SNAPSHOT/maven-metadata.xml

1.21.11 changes verified in mapped source: `Identifier` replaces earlier resource-location naming in this mapping set; keyboard callback is `keyPress(long,int,KeyEvent)`, mouse callback is `onButton(long,MouseButtonInfo,int)`. Do not copy older input callback signatures.

Fabric uses typed play payload registry and server/client networking APIs. NeoForge optional play payload registration allows a Paper server without requiring the NeoForge handshake. Dedicated server classloading must be tested separately from client loading.

Bukkit outgoing messages impose a lower frame ceiling than the proposed 65536-byte manifest budget. Protocol frames are capped at 32700 bytes; larger manifests are split into ordered revisions. Up to 128 actions are retained per player. No manifest is sent every tick.

First runtime gate passed before GUI polish: actual client received manifest, showed consent, changed binding, sent PRESS to Paper and removed action after revoke without reconnect. No Computer Use tool is used; launch/input/capture are scripted in the isolated laboratory.

## Actual runtime matrix

| Client/server | Result | Evidence |
|---|---|---|
| Fabric 0.19.2 + Fabric API 0.141.6+1.21.11 client → Paper | PASS, RU scale 2 | e2e-fabric-ru_ru-scale2-result.json |
| Forge 61.2.4 client → Paper | PASS, EN scale 2 | e2e-forge-en_us-scale2-result.json |
| NeoForge 21.11.48 client → Paper | PASS, EN scale 1 | e2e-neoforge-en_us-scale1-result.json |
| Fabric client → Spigot 1.21.11-R0.2-SNAPSHOT | PASS, RU scale 2, mouse/focus | e2e-fabric-ru_ru-scale2-spigot-result.json |
| Fabric client → Velocity 3.4.0 build 563 → two Paper backends | PASS, network bindings, 11 switches | proxy-result.json |
| Fabric client → dedicated Fabric dev-server | PASS, API/PRESS/revoke | native-fabric-result.json |
| Fabric client → dedicated Forge dev-server | PASS, API/PRESS/revoke | native-forge-result.json |
| Fabric client → dedicated NeoForge dev-server | PASS, API/PRESS/revoke | native-neoforge-result.json |

The mod-server rows are actual dedicated Gradle runServer tests. Installing the final JAR into freshly installed dedicated loader servers remains NOT_RUN. Other client/server combinations are not implied by this matrix. No cross-OS claim. Exact Paper build banner is retained in each paper-*.log.


## Animation API 1.3.0-dev.1

Кандидат для Minecraft 1.21.11 и Java 21. Целевые клиенты собраны на Fabric Loader 0.19.2 / Fabric API 0.141.6+1.21.11, Forge 61.2.4 и NeoForge 21.11.48. Используются official Mojang mappings. Стенд Paper 1.21.11 build 132 c5eb079. Статус игрового прогона и хеши каждого комплекта лежат в evidence/animation-1.3. Полная приёмка по всем трём загрузчикам остаётся открытой.

Новые пакеты согласуются после consent отдельной схемой. Старые клиенты используют существующую схему Bridge без пакетов анимаций. Proxy backend, Velocity и модовые серверные адаптеры возвращают отсутствие сервиса. Для standalone Bukkit адаптер требует Entity.getTrackedBy. Paper является проверяемым серверным профилем Animation API.


### Animation schema 2 в 1.3.0-dev.2

Schema 2 добавляет подтверждение ассетов, серверный tick clock, маркеры, групповой старт и GUI binding. Клиент 1.3.0-dev.1 продолжает базовую работу Bridge, пока схема анимаций 2 требует обновления. В dev.2–dev.9 fallback при обнаружении Emotecraft/PAL действовал только на Animation API; в dev.10 его заменяет [совместное наложение поз](ANIMATION_COMPATIBILITY.md). Сторонние анимационные JAR в пакет ExpertBridge не входят.

Графические прогоны и лабораторные профили перечислены в evidence/animation-1.3/ACCEPTANCE_DEV2.json.


### Animation lifecycle и playback lease в 1.3.0-dev.3

На сервере добавлены owner-local lifecycle events. Клиенты этой сборки снимают активные клипы при истечении playback lease, даже когда соединение Minecraft остаётся открытым. Heartbeat и запрос обновления дополняют схему анимаций 2. Клиент dev.2 не интерпретирует heartbeat и сохраняет прежнюю политику Stop. Клиент dev.3 включает lease только после получения heartbeat от поддерживающего сервера.

Исходы локальных проверок и точные хеши см. в evidence/animation-1.3/ACCEPTANCE_DEV3.json.

### Сокеты экипировки и повтор передачи в 1.3.0-dev.4

Visuals v4 нужен для сокетов кистей, плаща и надкрылий. Остальные операции сохраняют прежние версии формата. Клиент объявляет поддержку v1–v4 для подключения к серверам предыдущих версий. Сервер v4 отклоняет публикацию сокета для зрителя с Visuals v1–v3. Animation schema остаётся 2.

Paper сбрасывает поколение цели при телепорте, а частично полученный клип освобождается с таймаутом и может быть доставлен повторно. Изолированный тест Velocity проверяет смену epoch и отклонение запоздавшего кадра. Animation API доступен на standalone Paper.

### Диагностика и маппер в 1.3.0-dev.5

Paper выводит состояние целей, сессий и очередей. Диагностические команды защищены `expertbridge.admin.status` и включаются настройкой `animation.debug-commands`. `AnimationMapping` преобразует декларативные данные внешнего движка в PoseFrame и Clip и возвращает отчёт о неподдержанных костях и каналах. Демо перечитывает авторские параметры клипа из файла.

Результаты приёмки и хеши лежат в `evidence/animation-1.3/ACCEPTANCE_DEV5.json`. Матрица сохраняет доказательства предыдущих итераций и отдельно перечисляет прогоны на финальных JAR.
