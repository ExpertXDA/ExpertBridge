# Журнал приёмки — 2026-10-29

Текущая разработка UI 1.2 описана отдельно в [UI_1_2_PROGRESS.md](UI_1_2_PROGRESS.md). Ниже сохранён исторический журнал; его PASS не переносится автоматически на новые JAR.

Версия: **1.0.0-dev.1**, Minecraft 1.21.11, Java 21, Windows, изолированные loopback-серверы. PASS относится только к указанным шагам и среде. Это не production-испытание и не подтверждение всех сочетаний клиента и сервера.

Computer Use не применялся. Сценарии запускают отдельные JVM, направляют сообщения ввода конкретному лабораторному окну, используют F2 и запись окна ffmpeg. Аудио отдельно не проверялось; собственных звуков у моста нет.

## Выполненные сценарии

| ID | Шаги и ожидаемый результат | Факт / доказательство | Статус |
|---|---|---|---|
| EB-PROTOTYPE-001 | Paper объявляет действие → реальный Fabric-клиент разрешает → меняет клавишу → PRESS на сервере → revoke без перезахода | `evidence/prototype-result.json`, первоначальный игровой цикл до полировки GUI | PASS |
| EB-UNIT-001 | Сборка core, тесты протокола, профилей, ввода, серверной валидации и gateway; ноль ошибок | 28 JUnit: BridgeTest 21, GatewayTest 7; XML в `evidence/tests/core/test` | PASS |
| EB-FABRIC-001 | Fabric 0.19.2 + API 0.141.6, RU, GUI Scale 2: согласие, переназначение, PRESS/RELEASE/HOLD/DOUBLE/CHORD, скрытие, чат, revoke/regrant | `evidence/e2e-fabric-ru_ru-scale2-result.json`, скриншоты и MP4 с тем же префиксом | PASS |
| EB-NEOFORGE-001 | NeoForge 21.11.48, EN, GUI Scale 1: такой же игровой цикл на Paper | `evidence/e2e-neoforge-en_us-scale1-result.json`, скриншоты, MP4 | PASS |
| EB-FORGE-001 | Forge 61.2.4, EN, GUI Scale 2: такой же игровой цикл на Paper | `evidence/e2e-forge-en_us-scale2-result.json`, скриншоты, MP4 | PASS |
| EB-SPIGOT-001 | Настоящий Spigot 1.21.11, Fabric RU Scale 2: полный цикл, кнопка мыши и сброс HOLD callback потери фокуса | `evidence/e2e-fabric-ru_ru-scale2-spigot-result.json`; сервер собран BuildTools, `spigot-build-pinned.log` | PASS |
| EB-CONSENT-001 | Отказ блокирует ввод; «Запомнить» переживает закрытие/новый запуск клиента; отзыв сохраняется и блокирует ввод; fallback доступен | `evidence/consent-result.json`, отдельные кадры каждого шага | PASS |
| EB-NO-MOD-001 | Клиент без ExpertBridge получает одну подсказку, три loader-ссылки и fallback; в пакетах реальные настроенные HTTPS URL и `open_url` | `evidence/no-mod-result.json`, `no-mod-chat-packets.json`. Клиент с Fabric/API, но без ExpertBridge; не чистая vanilla | PASS |
| EB-PROXY-NETWORK-001 | Velocity + два Paper: один запрос согласия, назначить K сетевому действию, 11 переходов, HOLD завершён при переходе, события на текущем backend, revoke | `evidence/proxy-result.json`, `proxy-*.log`, кадры `proxy-*` | PASS |
| EB-NATIVE-FABRIC | Настоящий выделенный Fabric dev-сервер: регистрация через публичный API → реальный упакованный клиент → PRESS → revoke → штатная остановка | `evidence/native-fabric-result.json`, серверный лог | PASS (dev runtime) |
| EB-NATIVE-NEOFORGE | Выделенный NeoForge dev-сервер, те же шаги | `evidence/native-neoforge-result.json`, серверный лог | PASS (dev runtime) |
| EB-NATIVE-FORGE | Выделенный Forge dev-сервер, те же шаги; отправка через Forge Channel | `evidence/native-forge-result.json`, серверный лог | PASS (dev runtime) |
| EB-LOAD-032 | 32 одновременных независимых Minecraft protocol-соединения, по 40 PRESS; replay, старый epoch, неизвестный action и oversized пакет не приняты; watchdog и TCP drop завершают HOLD | `evidence/load-32-result.json`: 32 готовы, 1280 событий, errors=[], rate limit 40, exit 0. Это headless-соединения, не 32 отрисовываемых клиента | PASS |
| EB-API-EXAMPLE | Собрать отдельный плагин из документированного API-примера | Модуль `docs-example`, JAR `expertbridge-minimal-example`; example — отдельный интерактивный интегратор | PASS (compile) |
| EB-REBUILD-001 | Пересобрать все 9 JAR с `--rerun-tasks`, сравнить SHA-256 | `evidence/reproducibility.json`, логи `rebuild-root.log`, `rebuild-forge.log`; результат определяется сравнением, не наличием старого файла | См. JSON |
| EB-ARCHIVE-001 | Проверить ZIP integrity, отсутствие lab/probe классов в продукте, RU/EN parity, Java 21, независимый API | `evidence/artifact-verification.json`, SHA256SUMS в поставке | См. JSON |

## Границы доказательств

Каждый игровой JSON содержит SHA-256 использованного клиентского JAR. Ранние этапы выполнялись на предыдущих сборках этой dev-версии; они оставлены как история проверки конкретного поведения. Хеши выдаваемых файлов находятся в SHA256SUMS. Финальные повторные игровые прогоны имеют суффикс `-paper` и поле `final_artifacts` в JSON, если они выполнены упаковочным прогоном. Не следует приписывать всем ранним сценариям хеш последней сборки.

Тесты точных временных границ и арбитража сочетаний — JUnit с управляемым временем; игровой прогон подтверждает доставку реального ввода, но не является измерением точности до миллисекунды. Сброс фокуса проверяется callback тестового окна; полный ручной Alt-Tab/разные оконные менеджеры отдельно не принимались. Логи `load-32-server.log` сохраняют серверные измерения; фиксированный бюджет CPU/RAM и долгий soak не подтверждены.

## Незакрытые сценарии

| ID | Ожидаемая проверка | Статус / причина |
|---|---|---|
| EB-NATIVE-INSTALLED | Установленные с нуля dedicated Fabric/Forge/NeoForge с готовыми production JAR, а не Gradle runServer | NOT_RUN: выполнены отдельные dev-server прогоны; это другой способ загрузки |
| EB-CLEAN-MACHINE | Сборка/установка вне подготовленного кэша этой Windows-машины | NOT_RUN |
| EB-OS-MATRIX | Linux/macOS и разные оконные менеджеры | NOT_RUN: доступна Windows-среда |
| EB-CRASH-MATRIX | Принудительное завершение в каждой точке записи профиля, повторные запуски и проверка файлов | NOT_RUN: есть атомарная запись, тесты схемы и штатного сохранения, но не полный fault-injection |
| EB-SOAK | Длительная нагрузка, измеренные CPU/RAM бюджеты, 30+ полноценных графических клиентов | NOT_RUN: короткий прогон 32 protocol-клиентов подтверждён отдельно |
| EB-A11Y-MATRIX | Полная клавиатурная навигация всех веток/масштабов и визуальная матрица сторонних GUI/модов | NOT_RUN полностью: Tab-навигация предусмотрена виджетами; отдельная исчерпывающая игровая приёмка не проведена |
| EB-OLD-CLIENT | Реальный отдельный устаревший мод: несовместимый handshake и игроку подсказка | NOT_RUN как реальный старый клиент; отклонение версий/пакетов покрыто протокольными тестами |

Именно эти границы сохраняют статус **dev**. Наличие обработчика, успешная компиляция и автоматический unit-тест не заменяют перечисленные игровые/установочные проверки.

## Повторение

Сначала Java 21 и `python tools/fetch-dependencies.py`, затем Gradle build (Forge отдельно). Команды и версии — в README и COMPATIBILITY. Лабораторные скрипты требуют подготовленных официальных клиентских/серверных кэшей и loader-профилей этой машины; пути видны в скриптах. Они не являются автоматическим установщиком Minecraft для чужого компьютера.

Основные сценарии: `python -X utf8 tools/platform_test.py --loader fabric --lang ru_ru --scale 2 --server paper --video`, аналогично forge/neoforge; `--server spigot`; `tools/proxy_network_test.py`; `tools/consent_test.py`; `tools/no_mod_test.py`; `tools/native_test.py fabric|forge|neoforge`. Не запускать одинаковые лабораторные порты одновременно. Тестовые mod/plugin JAR лежат только в сборке исходников, не в каталоге платформенных файлов поставки.
