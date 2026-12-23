# Покрытие требований UI 1.2

Рабочая карта реализации: исходный аудит dev.10 с дополнениями dev.13, а не заполненная приёмочная матрица. `Частично` означает, что в коде есть работающая часть требования; это не PASS всего требования. Исходные 181 случая в `spec/ui-1.2.0/ACCEPTANCE_MATRIX.json` сохранены без изменения. Фактические отдельные прогоны и их хеши перечисляет [UI_1_2_PROGRESS.md](UI_1_2_PROGRESS.md).

| Требование | Реализованная часть | Что ещё требуется |
| --- | --- | --- |
| REQ-001, границы | Отдельные API/core/client/loader и публичные потребители; прямым дополнением пользователя теперь разрешена и обязательна полная совместная работа с Magic | Довести весь обязательный объём, включая предметы и адаптеры |
| REQ-002, аудит | Зафиксированы исходники, версии, сборки и отдельные доказательства | Актуализировать итоговый аудит после завершения |
| REQ-003, совместимость | Общий API, три loader JAR, независимые Input/Rendering, проверки старого/нового UI | Полная регрессия старых потребителей и безопасный доступ к постоянным предметам без мода |
| REQ-004, capabilities | Schema ACK/fallback, catalog по surface/schema, supports(document), отказ неизвестным видам | Структурированные причины и отдельные возможности всех HUD/adapter/item/asset операций |
| REQ-005, ответственность | Сервер подтверждает действия; клиент хранит только локальное представление | Подключить эту модель к постоянным предметным операциям |
| REQ-006, API | Owner/register/open/update/close/events/document, HUD/inventory grants, UiNodes/UiPages/UiTables | Публичные ресурсы, semantic screen anchors, реальные ItemStores и их события |
| REQ-007, модель | Immutable tree, stable keys, revision/session/epoch; сохранение draft/focus/scroll, bounded connection-local navigation memory | Стили/привязки/другие локальные состояния полного каталога |
| REQ-008, компоненты | Базовые native controls, virtual list, table, graph, multiline, dropdown, radio | Tabs/tree/context menu/modal/toast, полный набор изображений/индикаторов и другие обязательные виды |
| REQ-009, разметка | Логические координаты, flow row/column, clipping, scroll; schema17 ADAPTIVE:1/2/3 measured columns и независимые scroll | Anchors/min-max/flex/grid/content sizing, защищённые зоны и вся resolution/scale матрица |
| REQ-010, оформление | Читаемая нейтральная палитра и native состояния основных контролов | Полный каталог тем/ресурсов/переходов и реальная audible/input/loader матрица; palette, bounded canvas/timelines, reduced-motion и sound/volume delivery уже добавлены в dev.12 |
| REQ-011, ввод | Native focus/Tab/Enter/editing, локальный escape/reset, graph/dropdown routing | Полная Shift+Tab/clipboard/accessibility матрица, modal stack и все перекрытия |
| REQ-012, окна | Одно персональное окно, ready/close reasons, tombstones, teardown | Стек до восьми окон/диалогов и полная приёмка всех причин закрытия |
| REQ-013, обновления | Полные bounded snapshots, revision checks, coalescing, drafts/debounce и сохранение локального состояния | Дельты с base revision/resync, configurable debounce и типизированные timers |
| REQ-014, собственный HUD | Независимые группы text/progress/item icons, обновление и снятие | Якоря/layers/cooldown/cinematic/защищённые области и точные политики видимости вместо общего скрытия |
| REQ-015, vanilla HUD | Отдельный overlay hook на трёх loader | Каталог semantic elements, move/scale/hide/replace и восстановление каждого обязательного элемента |
| REQ-016, локальный HUD | Локальное выключение серверных UI и восстановление через F8 | HUD editor, per-group профили/масштаб/доступность/reset без OP |
| REQ-017, screen API | InventoryScreen context, независимые группы и отказ неподдерживаемой поверхности | Публичный семантический контракт расширения всех типов экранов и конфликтов |
| REQ-018, адаптеры | Обычный InventoryScreen | Остальные обязательные контейнеры, редакторы и неинвентарные экраны точной версии |
| REQ-019, дополнительные слоты | Read-only SDK группы; lab RAM-слот с реальным курсором на трёх loader | Постоянные группы реальных слотов, все адаптивные зоны и полный runtime контракт |
| REQ-020, хранилище | ItemStores API зарезервирован, ItemJournal/PlayerSlotData codecs | Runtime service, player/shared namespaces, revision/participants, filters и доступ. hasItemStores=false |
| REQ-021, транзакция | Pure transfer planner; lab L/R transfer с vanilla cursor и rollback | Координатор journal + vanilla playerdata/cursor/world; подтверждение durable commit |
| REQ-022, предметные действия | Planner L/R/split/merge/swap/filter/route; native lab L/R | Runtime Shift/drag/double/hotbar/offhand/drop/creative и остальные обязательные операции |
| REQ-023, специальные слоты | Точный Paper ItemStack codec и проверка before-image в lab | Crafting/output/equipment/vanilla events/automation в рабочем координаторе |
| REQ-024, сохранение | Forced atomic journal, checksum/exclusive writer, crash/replay/quarantine; bounded async queue | Связать journal с native participant checkpoints и реальным восстановлением после process kill |
| REQ-025, игровые переходы | UI teardown при disconnect/switch/reset/disable | Предметы при смерти/keepInventory/respawn/правах/входе без мода и возврат без потерь |
| REQ-026, изоляция | Owner/player/session isolation и повторная проверка доступа UiPages | Shared item storage, concurrent viewers, real permission races и аудит |
| REQ-027, несколько плагинов | Независимые owners/HUD/inventory groups, два SDK consumer проекта с одним модом | Полные priority/conflict политики, полный Inventory Extension demo и все совместные сценарии |
| REQ-028, протокол | Bounded chunks/assembly/queues, strict UTF-8, sequences/ready/replay, authenticated proxy relay | Дельты, согласование всех лимитов/asset/item capabilities и полный reconnect/failure набор |
| REQ-029, ресурсы | Используются уже существующие item icons/Rendering механизмы | UI assets catalog, trust/cache/reload/invalid-resource lifecycle |
| REQ-030, validation | Ключи/типы/числа/глубина/размеры/ссылки, ограничения окон/HUD/slots/graph/pages, per-player budgets | Полный согласованный бюджет соединения и validation всех будущих видов/ресурсов/операций |
| REQ-031, потоки | Server-thread API, async page providers с admission/timeout limits и item journal, bounded work; stale-result rejection | Native item reservation/coordinator с изменением vanilla участника; полная остановка всех adapters |
| REQ-032, нагрузка | Виртуализация, coalescing, bounded queues, unit lifecycle loops | Профили CPU/p95/p99/memory/bytes, 100 соединений, 60 минут и 1000 настоящих GUI циклов |
| REQ-033, настройки | F8/Settings RU/EN, trust/reset, фактическая версия мода, status/download/update notice | HUD editor, все adapter/storage/recovery admin операции, конфликты/метрики/обезличенный export |
| REQ-034, SDK | RU/EN guides, compiled docs-example, standalone generator, независимые публичные демо | Полный Showcase с preview/tabs/HUD replacement и Inventory Extension 6+2/shared/death |
| REQ-035, миграция | Старые схемы и teardown текущих UI owners | Полная миграция persistent stores, recovery/возврат при downgrade и удалении владельца |
| REQ-036, проверка | Скриптовые собственные Minecraft JVM, F2/ffmpeg, тестовые Paper/Velocity; Computer Use не применяется | Все графические/звуковые/предметные сценарии и воспроизводимые измерения |
| REQ-037, матрица | Отдельные slice результаты, raw attempts, frozen source/build/evidence | Полностью раскрыть и реально выполнить исходные 181 случая по платформам/адаптерам |
| REQ-038, порядок | Аудит → UI slice → native cursor slice → три loader → дальнейший движок | Завершить постоянную предметную модель, остальные adapters, полную приёмку и упаковку |
| REQ-039, готовность | Проверяемые development JAR, исходники, SDK и scoped evidence | Все обязательные gates; текущая ветка не является готовым релизом 1.2 |
| REQ-040, допущения | Фактическая база и границы доказательств записаны отдельно от проектных чисел | Обосновать изменения проектных значений после полного измерения |

Приёмочный PASS требует выполнения всего случая и каждого обязательного варианта. Два независимых SDK-проекта с counter/text доказывают публичную интеграцию, но не заменяют демонстрацию дополнительных постоянных слотов. Crash-test внутреннего журнала не доказывает атомарность с vanilla. Выключенный `hasItemStores` не скрывает готовую функцию: постоянный runtime backend ещё нужно реализовать.
