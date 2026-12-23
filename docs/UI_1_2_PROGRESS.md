## Активное продолжение dev.16 / schema19

Универсальный UiCard: типизированные subtitle/badge/tint/selected и ограниченный
UiCanvas.Scene, нативные focus/keyboard/hitboxes, локальное свечение/кольца/появление,
reduced motion. Карточки учитывают общий бюджет2048сегментов. Schema18 их не принимает;
старые компоненты/ordinals/controls0–13 сохранены. `/bridgecards` — независимый SDK
потребитель форм/палитр, без игровых классов Magic в клиенте. Отдельные core тесты
codec/truncation/action/surface/schema/budget/reflow прошли; runtime и полный Bridge
181cases не закрыты. Общая приёмка Magic/Bridge остаётся открытой. Пользователь
отклонил прежний плоский визуал; текущая художественная переработка ещё незавершена.

# UI 1.2 — состояние разработки, 2026-10-31

Текущая ветка **1.2.0-dev.10**, UI schemas **9–15**. Полное ТЗ ещё **не реализовано**. Исходный комплект сохранён в `spec/ui-1.2.0`; его матрица 181 случая остаётся NOT_RUN, отдельные slice-прогоны не превращаются в PASS всей строки требования. Резервная копия исходников перед этапом — `evidence/ui-1.2.0/baseline-sources.zip` и `baseline-sha256.json`. Предыдущая редакция журнала — `evidence/ui-1.2.0/progress-history-before-20261030.md`.

## Фактическая база и сборка

Java 21; Minecraft 1.21.11; official Mojang mappings; Gradle 9.2.1; Loom 1.14.10; Fabric Loader 0.19.2/API 0.141.6+1.21.11; NeoForge 21.11.48/ModDev 2.0.148. Forge 61.2.4/ForgeGradle 7.0.40 собирается отдельным wrapper Gradle 9.5.1. Production-серверы и ExpertMagic не менялись.

Root-сборка api/core/paper/example/ui-example/status-example/Fabric/NeoForge/Velocity прошла. Отдельная Forge сборка прошла. **146 core-тестов, 0 failures/errors/skipped**. Логи `dev10-radio-hover-build.log`, `dev10-radio-forge-build.log`; UiPagedExample остаётся отдельным компилируемым примером; JUnit XML — `evidence/tests/core/test`.

SHA-256 и размеры текущих артефактов: `evidence/ui-1.2.0/development-build-manifest.json`. Это development-артефакты из build/libs, не новая завершённая поставка из dist.

## Реализованная цепочка

- Неизменяемое UI-дерево, типизированные numeric/toggle properties, builder UiNodes, каталог UiCapabilities; проверка namespace/ключей, размеров, глубины и типов.
- ServerUis/Owner, onReady/onAction/onClose/current, одно окно на игрока и независимые HUD/inventory grants. Публичный Paper helper UiOwners связывает handle с отключением плагина.
- Bounded UiWire/UiAssembly: UUID/epoch/revision, strict UTF-8, целые снимки до 512 KiB, фрагменты 24 KiB, срок сборки 10 с. Queue/coalescing и общий per-player bulk budget.
- Проверка готовности, sequence/replay, ответ результата действия, ограниченные повторы того же запроса. Отклонённое дерево не активируется частично. Закрытие снимает очереди и обработчики.
- Новое в dev.3: виртуальный постраничный LIST, всего до 1 000 000 записей при странице до 128 строк; generation для смены набора; UiPages — асинхронная загрузка с проверкой доступа, coalescing, таймаутом и отбрасыванием старых ответов. owner.document и UiTrees.replace позволяют обновлять только нужное поддерево.
- Новое в dev.3: согласование схем 9–10 с ACK/fallback. Базовые окна кодируются для старого мода; новые компоненты требуют supports(document) и понятного предложения обновиться. Поля ожидают ACK, сохраняя следующий локальный ввод; счётчик больше не стирает текст формы.
- Новое в dev.4: UiTables — сортируемая таблица с типизированным выделением строк, read-only ячейками, компактными заголовками, виртуальным списком и native Tab/Enter/narration. Версия компонента — schema 11.
- Новое в dev.5: schema 12 GRAPH, до 64 native узлов/128 связей на граф; локальные pan/zoom, непредметный drag с серверным подтверждением. Исправлено наследование disabled и сохранение фокуса до native rebuild. Граф проверен на всех трёх загрузчиках; результаты привязаны к хешам своих сборок.
- Новое в dev.6: native MULTILINE с debounce/coalescing, переносом строк, cursor/selection/scroll через resize; gameplay требует UiReady каждой текущей ревизии. Генератор tools/new-ui-plugin.py создаёт независимый готовый проект с уникальными namespace/command, RU/EN, правами и teardown. Два сгенерированных плагина реально проверены вместе.
- Новое в dev.8: schema 14 DROPDOWN, до 128 типизированных вариантов, whitelist значений на сервере, native focus/keyboard, bounded overlay, вверх/вниз по свободному месту, прокрутка, переносимый tooltip. Каталог видов теперь исключает компоненты старше согласованной схемы. Клавиатурное выделение не меняется из render или повторного stationary mouseMoved.
- Новое в dev.9: UiPages.Limits ограничивает незавершённые provider stages; deadline/close не освобождают admission преждевременно, очередные viewport requests coalesce до последнего. Проверяются effective enabled предков и состояние после access callback. Общий listener демо больше не применяет business revision guard к read-only ranges.
- Новое в dev.10: schema 15 RADIO, типизированный Choice, один native focus target, взаимно исключающий выбор со строгим server ACK, arrows/Home/End, локальный scroll, bounded tooltip/narration и сохранение viewport. Четыре новых core-теста, компилируемый UiRadioExample и отдельный RU/EN Showcase.
- WINDOW: PANEL/ROW/COLUMN/TEXT/BUTTON/TEXT_FIELD/SEARCH/NUMBER_FIELD/SLIDER/CHECKBOX/TOGGLE/SCROLL/LIST/PROGRESS/ICON/GRAPH/MULTILINE/DROPDOWN/RADIO. Native focus/Tab/editing/narration основных контролов, clips/hitboxes, сохранение draft/focus/caret/selection/scroll при применимых обновлениях.
- Неинтерактивные HUD-группы с текстом/прогрессом/item icons, скрытие F1/другой экран/пауза/смерть/spectator/Tab/F3; Forge hook отдельно исправлен с TAIL на RETURN.
- Обычный InventoryScreen: декларации переживают закрытие; отдельные screenContext/session защищают новое открытие от старых снимков, группы сортируются и имеют общую прокрутку. Сторонний отказ не создаёт бесконечную пересылку. ITEM_SLOT и READ_ONLY_SLOT различаются; независимого второго курсора нет.
- Локальное Ctrl+Shift+F8 отключает UI; включение в F8 → Настройки. Input API продолжает работать после UI reset.
- Клиент сообщает фактическую версию из generated build resource. Paper показывает свою/чужую версию и рекомендует обновление совместимому старому клиенту; корректный SemVer и HTTPS-ссылки, одна подсказка за подключение. RemoteApi передаёт версию через существующий authenticated internal channel.
- Два независимых публичных SDK consumer JAR: ui-example и status-example. Примеры RU/EN; данные полей не логируются вне opt-in лабораторного режима.
- Полный Paper ItemStack codec и чистый ItemTransfers planner для L/R/filter/max-stack/route. Асинхронный устойчивый ItemJournal с crash/replay/quarantine tests. PlayerSlotData codec личного checkpoint. **Журнал пока не координируется с runtime vanilla playerdata; hasItemStores=false.**

- BackendUiRelay + RemoteApi: UI за Velocity с проверкой текущего backend, HMAC/token/sequence/epoch; teardown при switch, передача фактической версии мода и согласование UI после SYNC.

## Игровые доказательства

Изолированный настоящий Paper 1.21.11 build 132, offline loopback-стенд и собственные JVM клиентов. Тестовый ввод через сообщения окна; кадры — native F2, видео — ffmpeg. Computer Use не используется. Стенд не трогает production и сохраняет предыдущие попытки в evidence/ui-1.2.0/attempts.

Отдельно ранее прошли минимальное окно, настоящий курсор и HUD на Fabric/Forge/NeoForge; эти старые результаты относятся к своим хешам и не считаются автоматическим PASS новой схемы.

Завершённый dev.2: **13 игровых сценариев PASS**, запись `evidence/ui-1.2.0/dev2-batch.json`; неизменяемые копии 185 файлов в `dev2-verified/index.json`, 100 core-тестов и собственный build manifest/source checkpoint. Набор: typed controls, предметные компоненты/три reopen/два независимых плагина, HUD для Fabric/Forge/NeoForge; закрытое окно/поздний snapshot/basic scroll для всех трёх; настоящий Velocity с двумя Paper backend, открытием UI, действиями, switch, инвентарём и emergency reset. Это доказательства dev.2, не автоматический PASS dev.3.

Во время старого набора внешнее прерывание среды остановило один запуск JVM до работы приложения; сведения `dev2-interruption.json`, старые попытки сохранены, оставшиеся случаи затем прошли отдельно.

Завершённый dev.3: **9 игровых сценариев PASS**, 114 core-тестов. Две комбинации старого/нового мода и плагина, каталог 10 000 записей на трёх loader, сохранение ввода/закрытые сессии на трёх loader и Velocity. Результат `dev3-batch.json`; frozen-набор `dev3-verified/index.json`, 138 файлов и собственные manifest/source checkpoint. Первый технический сбой harness (команда console status без player) исправлен; неудачная попытка сохранена в attempts.

Завершённый dev.4: **8 игровых сценариев PASS**, 118 core-тестов. Таблица на Fabric/Forge/NeoForge с мышью и Tab/Enter, четыре комбинации клиент/сервер версий 2/3/4, настоящий proxy с sort/paging/selection. Геометрия таблицы и выбранных строк проверена по кадрам. Frozen-набор `dev4-verified/index.json`, 125 файлов и собственные manifest/source checkpoint.

Завершённый dev.5: **11 игровых сценариев PASS**, 123 core-теста; frozen dev5-verified/index.json, 184 файла. Граф на Fabric/Forge/NeoForge с мышью/клавиатурой и сравнением фактического pan/zoom/Home, базовые формы/поздние пакеты на трёх loader, старые версии, настоящий курсор с полными компонентами и proxy с графом/таблицей. Первые визуальные FAIL сохранены: native rebuild стирал focus до init; сдвиг зависел от промежуточного drag callback. Исправлены предварительным сохранением фокуса и абсолютным pointer gesture с учётом последнего положения на release.

Завершённый dev.6: **14 игровых сценариев PASS**, 125 core-тестов. MULTILINE на трёх loader: native выделение слова, реальное изменение framebuffer 854×480 → 894×500, сохранение выделения и замена, серверный текст после counter update/reopen. Shift-сценарий не объявлен пройденным: нужен отдельный тест; проверено выделение мышью. Остальные случаи: формы/поздние snapshots на трёх loader, client5/server6 и client6/server5, client6/server2, таблица, полный предметный probe, proxy с multiline, один и два независимых SDK-потребителя.

Два новых потребителя собраны из генератора в отдельных Gradle-проектах offline; CRC, Java 21, compileOnly-изоляция и повторяемый хеш явного template подтверждены. Последняя неудачная попытка SDK была ошибкой стенда: Paper remap index связывал два исходных хеша с одним переиспользованным filename. Сохранены индекс/кэш и попытка; harness изолирует имена по хешу, проверяет включение обоих плагинов до сценария. Повтор прошёл и по серверу, и по кадрам. Источник — dev6-batch.json, индивидуальные JSON/geometry, логи и видео. Frozen dev6-verified/index.json: 234 файла, исходники 342 файлов в dev6-source-checkpoint.zip, собственный manifest.

В dev.7 ограничены IO queue/retained payload предметного журнала, исправлено закрытие writer при полной очереди и освобождение channel после ошибки release. 129 core-тестов PASS, включая четыре новые проверки backpressure/IO failure/close. UI-схема остаётся 13, виджеты не менялись; два smoke/compatibility сценария PASS (клиент dev.7 + SDK dev.6 и клиент dev.6 + сервер dev.7), JSON относятся к своим dev.7 хешам, полный dev.6 набор не объявляется автоматически PASS новых бинарников. Runtime item backend по-прежнему выключен.

1000 unit-циклов lifecycle — серверная модель, не 1000 открытий реального клиента. Crash-тест внутреннего журнала не доказывает атомарность vanilla/world.

## Что остаётся

Остальные обязательные компоненты (вкладки/деревья/model preview/context menu/тосты и др.), полная приёмка таблицы/графа, anchors/flex/grid/min-max/themes/animations/reduced motion/audio, modal stack, расширенные focus/accessibility, дельты и дополнительные negotiated capabilities, assets/cache/trust, HUD replacement/editor/protected zones, все остальные vanilla/container adapters и адаптивность по полной resolution/scale матрице.

Предметная часть: persistent runtime backend, координация с vanilla playerdata/cursor, реальные server events/filter/migration/recovery path, shared storage, Shift/drag/double/hotbar/offhand/drop/creative на runtime, смерть/keepInventory/права/отключение владельца без потерь, world/external adapters. Лабораторный RAM-слот не является таким backend.

UI relay реализован, но это не закрывает всю матрицу proxy/reconnect/предметных отказов. Полная приёмка 181 случая, нагрузка 60 минут/100 клиентов, реальные 1000 GUI-циклов и все визуальные/звуковые/performance gates ещё не пройдены. Старые dist/Dropbox не являются новой поставкой 1.2.

Инструкция игроку — [UI_USAGE.md](UI_USAGE.md); SDK — [UI_API.md](UI_API.md), [UI_API_EN.md](UI_API_EN.md); предметные границы — [ITEM_STORAGE.md](ITEM_STORAGE.md).

Быстрый старт отдельного плагина: [PLUGIN_QUICKSTART.md](PLUGIN_QUICKSTART.md), [PLUGIN_QUICKSTART_EN.md](PLUGIN_QUICKSTART_EN.md).


## Завершённый dev.8

Собраны все десять development-артефактов, CRC/версии и 134 core-теста проверены. Набор `dev8-batch.json`: **9 игровых сценариев PASS** — dropdown на трёх loader, старые/новые версии, базовые формы, graph/table и настоящий Velocity. Геометрия dropdown/notes/graph/table проверена отдельно по native кадрам; старые версии проверены своими бинарниками. Исходники и хеши закреплены в dev8-source-checkpoint.zip/json и dev8-build-manifest.json; неизменяемая копия scoped evidence — dev8-verified/index.json. Неудачные попытки ввода списка сохранены; исправлены изменения выделения из render и обработка повторных неподвижных pointer callbacks. Native screenshots и серверные действия сверяются отдельно.

Карта оставшегося объёма по каждому REQ-001…040: [UI_REQUIREMENT_COVERAGE.md](UI_REQUIREMENT_COVERAGE.md). Она не меняет исходную приёмочную матрицу и не назначает ей PASS по частичным сценариям.


## Завершённый dev.9

Схема остаётся 14. 142 core-теста PASS; 12 из них проверяют UiPages, включая восемь новых admission/timeout/close/ancestor/reentrant-access случаев. Новый отдельный lab-pages использует только публичный API, держит управляемые CompletionStage и работает лишь с флагом изолированного стенда. Нативный сценарий показывает timeout, coalescing, восстановление, отключённого предка и невозможность обойти admission через close/reopen; кадры проверяются на фактическое сообщение ошибки и строки после восстановления. Этот тест не притворяется измерением реального DB/HTTP IO.

Набор dev9-batch.json: **7 игровых сценариев PASS** — текущий/старый dev.8 мод с новым источником, каталог на трёх loader, Velocity и два независимых SDK-плагина, один из которых заново сгенерирован/скомпилирован против dev.9. Проект с bounded source executor добавлен в docs-example; его компиляция прошла. Полная предметная модель и прочий остаток карты требований не объявлены выполненными.

Source/build checkpoint dev9-source-checkpoint.zip/json и dev9-build-manifest.json; frozen evidence dev9-verified/index.json. В SDK case сохранены ZIP готового внешнего starter-проекта и compile-proof с хешами API/JAR; это отдельный исходный проект, не shaded API внутри plugin JAR.


## Завершённый dev.10

146 core-тестов PASS и десять собранных development JAR. Schema 15 добавляет RADIO без изменения Input/Rendering или аутентифицированного proxy envelope. **10 игровых сценариев PASS** в dev10-batch.json: radio/geometry на Fabric/Forge/NeoForge, старый/новый клиент и сервер, dropdown, управляемый источник страниц, graph, настоящий Velocity с radio и два внешних SDK-плагина. Полный остаток требований по-прежнему указан в UI_REQUIREMENT_COVERAGE.md.

Dev.10 закреплён в dev10-source-checkpoint.zip/json, dev10-build-manifest.json и frozen dev10-verified/index.json. Starter-проект заново сгенерирован/собран против API dev.10; plugin JAR байт-в-байт совпал с реально выполненным SDK9 JAR, что подтверждено compile-proof и хешами server_jars. ZIP нового исходного проекта содержит актуальный SDK; API не включён в сам plugin JAR.

## Dev.11 — opt-in live values для потребителя Magic

После окончания исходного процесса dev.10, в рамках интеграции Magic добавлен
`Uis.Owner.updateLive`. Схема остаётся 15. Обычный update строгий; новый opt-in
сохраняет readiness для неизменившихся controls при readonly обновлениях.
UiInteractionGuard проверяет полные интерактивные Node, пути и effective enabled.
Disable→enable, изменённый control и смена action создают новую barrier.
Managed Paper owner делегирует вызов; RemoteApi использует тот же ServerUis.

150 core tests PASS (четыре новых теста barrier/ACK/replay), полный root build и
отдельный Forge build PASS. Версия Forge задаётся отдельно и тоже dev.11. Первая
попытка Forge build сохранила прежний номер dev.10; её JAR оставлены в staging
Magic, прежние проверенные dev.10 артефакты восстановлены из baseline, после чего
выполнена корректная сборка dev.11. Исходники назад не копировались.

Реальные отдельные Paper/Fabric прогоны Magic подтвердили profile/live mana и
composer editing/shared draft/consent fallback. Это узкая интеграционная проверка,
не полная повторная приёмка Bridge. Magic с серверным dev.10 также прошёл composer
через безопасный strict fallback. Forge/NeoForge dev.11 runtime, LastThread,
Velocity и вся исходная матрица этим изменением заново не проверены. Темы,
bounded animations и сетевой diff этим методом не реализуются.

Хеши, checkpoint ZIP/diffs и сохранённые FAIL/PASS этого этапа находятся у
потребителя в `ExpertMagic/docs/bridgegui/dev2-manifest.json`,
`dev2-validation.json`, `bridge-dev2-source.patch`. Полное исходное ТЗ Bridge
по-прежнему не объявлено выполненным.

## Dev.12 — локальные timeline/canvas и window presentation

Schema16 добавляет UiCanvas.Scene, UiPresentation и selected button state. Codec
сохраняет предыдущие tags/kind ordinals; capabilities требуют нового schema только
для новых свойств. Ограничены primitives/points/keyframes/duration/document budget.
Нет executable payload, world entity, игрового понятия потребителя или callback
завершения. UiTransitions двигает native widgets по стабильным keys; pending ACK
остаётся сетевым состоянием. UiPresentation действует на окно, сохраняет прежний
вид/звук без opt-in и не меняет чужие HUD/global settings.

156 core tests PASS; полный root build и отдельный Forge build PASS, все три
client JAR собраны. В собственном Paper/Fabric проверены Magic composer и
независимый /bridgecanvas consumer, разные кадры при неизменной server revision,
сохранение local clock при mana update и статический reduced motion. Старый
client11 на server12 получает статические компоненты; Magic проверен с APIs2/10/11,
а без UI API (Bridge1.1) и без Bridge — через legacy. Восемь узких PASS на
финальном Magic hash; верные dependency hashes и прежние FAIL сохранены у
потребителя: ExpertMagic/docs/bridgegui/dev3-manifest.json / dev3-validation.json.

Это не полное закрытие Bridge/Magic: новый canvas readonly (hit testing/rune editor
ещё отсутствуют), root scroll height не заменяет responsive grid, style/font family
и full word-animation grammar не закончены, sound flag не заменяет audible test.
Forge/NeoForge dev12 runtime, Velocity, LastThread, full matrix/load/recovery не
проверены этим этапом. hasItemStores по-прежнему не объявлен готовым. Источник
итога/ограничений — также dev3-checkpoint.md и dev3-validation-report.md у Magic.


## Продолжение совместного прогона Magic/Bridge — dev.13

Прямым дополнением пользователя объём этого чата ExpertMagic расширен до полного завершения исходного Bridge ТЗ и его приёмки вместе с Magic. Это заменяет прежнее ограничение «Magic не менять». Другой Bridge чат проверен idle перед правками; сообщений туда не отправлялось.

Schema17: общий ADAPTIVE/Adaptive и measured reflow одной/двух/трёх SCROLL-колонок; UiNavigationMemory (ограниченный visual cache, lifecycle clear), независимый /bridgepanes SDK consumer. Подробный контракт в UI_API.md/EN.162 core tests проходят; root build и отдельный Forge build проходят. Реальные варианты /BridgeMagic/старыеAPI/старыйclient хранятся с SHA каждого прогона в Magic/docs/bridgegui/evidence. Ни один ранний PASS не переносится на новый JAR без сверки хеша.

REQ-009 и REQ-010 остаются частичными, полный REQ-037 не закрыт. Ни постоянный item coordinator, ни остальные обязательные screen adapters не появились от добавления колонок. hasItemStores=false. Следовать текущему checkpoint Magic, не дублировать активный lab25644; полная работа продолжается.
