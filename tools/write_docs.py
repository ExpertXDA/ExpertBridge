from pathlib import Path
R=Path(__file__).resolve().parents[1]
def put(p,s):p=R/p;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(s.strip()+'\n',encoding='utf-8')
put('README.md',r'''
# ExpertBridge — динамическое управление для Minecraft

Minecraft Java **1.21.11**, Java **21**. Версия реализации: **1.0.0-dev.1**. Статус dev сохраняется до закрытия всей матрицы приёмки. Фактические проверки и ограничения находятся в [журнале приёмки](docs/ACCEPTANCE.md). Сборка сама по себе не подтверждает игровую поддержку.

ExpertBridge позволяет отдельным серверным плагинам объявлять действия игрока и получать события назначенных им клавиш. Мост не реализует способности, предметы, атаки или права доступа. Шарф в примере — отдельный плагин без игровой механики.

## Для игрока

1. Установи клиентский JAR под свой загрузчик: Fabric, Forge или NeoForge. Все сборки предназначены строго для 1.21.11. Fabric дополнительно требует Fabric API.
2. При первом входе мод покажет адрес источника и доступные действия. Выбери **«Один раз»**, **«Запомнить»** или **«Отказать»**. Мод не начинает загрузку файлов и не выполняет серверные скрипты.
3. Открой меню клавишей **F8**. Новые действия появляются автоматически; рекомендуемые клавиши подставляются, если ты ещё не назначал свои. Нажми на клавишу справа, введи новую клавишу или сочетание и отпусти одну из клавиш. Escape отменяет назначение, Delete/Backspace убирает его.
4. Кнопка **−** скрывает действие и отключает его ввод; **+** возвращает. Исчезнувшая у игрока способность удаляется из списка автоматически. Её прежнее назначение сохраняется и вернётся при повторной выдаче.
5. В **«Настройках»** находятся доверие серверу, подробности конфликтов и индивидуальный сброс. На широком экране доступен общий сброс; на узком используй сбросы у отдельных действий. Обычный экран не показывает epoch, seq и внутренние состояния протокола.

Язык интерфейса и встроенных подсказок выбирается автоматически из языка Minecraft: **русский / английский**. Для других языков используется английский. Имена действий могут передаваться плагином сразу на RU/EN; отдельный ресурспак для этого не нужен.

Предупреждение «Клавиша уже используется» означает конфликт с другим доступным действием, ванилью или модом, зарегистрировавшим KeyMapping. ExpertBridge не меняет чужие настройки. Клавиша F8 зарезервирована для меню. В чате, инвентаре, чужих экранах, текстовых полях и при потере фокуса игровые действия не отправляются.

## Установка на отдельный сервер Paper / Spigot

1. Останови сервер. Скопируй `expertbridge-paper-1.0.0-dev.1.jar` из `dist` в `plugins`.
2. Запусти сервер на Java 21 и Minecraft 1.21.11. Конфиг появится в `plugins/ExpertBridge/config.yml`.
3. Задай стабильный `identity.server-id`. Для отдельного сервера оставь `proxy.enabled: false`.
4. При необходимости заполни `client.download-links.fabric`, `forge`, `neoforge` реальными **HTTPS**-ссылками. Пустые ссылки не публикуются; выдуманных адресов в поставке нет. Ссылки Dropbox можно заменить другими HTTPS-адресами в конфиге с последующим рестартом, пересборка не нужна.
5. Установи плагины-интеграторы. Без них список действий будет пустым — это нормальное состояние.

`/expertbridge status` показывает состояние клиента. `/expertbridge download` повторяет подсказку с настроенными кликабельными ссылками. Без ответа на handshake сервер ставит `NOT_DETECTED`, по умолчанию не кикает и допускает fallback интегрирующего плагина. Это не категоричное доказательство отсутствия мода.

Обычный `/reload` не является поддерживаемой процедурой обновления. Меняй JAR и конфиги через штатную остановку/запуск.

## Выделенные Fabric / Forge / NeoForge серверы

Один loader-JAR работает как клиентский мод и как серверный адаптер соответствующего загрузчика. Положи его в `mods` выделенного сервера. Для Fabric установи Fabric API. Не ставь Paper-плагин на mod-loader сервер и не смешивай JAR разных загрузчиков.

Конфиг: `config/expertbridge-server.properties`. Названия параметров имеют точечный вид, например:

```properties
identity.network-id=standalone
identity.server-id=survival
client.minimum-version=1.0.0
protocol.handshake-timeout-ms=5000
limits.max-actions-per-player=128
limits.max-input-events-per-second=40
limits.max-manifest-bytes=65536
client.download-links.fabric=
client.download-links.forge=
client.download-links.neoforge=
proxy.enabled=false
proxy.shared-secret=
```

Серверный API доступен через `BridgeServices.require()` на серверном потоке. Детали и пример находятся в [API.md](docs/API.md).

## Сеть Velocity

Для Java 21 зафиксирована **Velocity 3.4.0-SNAPSHOT build 563**, API `3.4.0-20260121.190037-118`. Новая Velocity 4.2 требует Java 25 и не подменяет эту проверенную цель.

1. Установи `expertbridge-velocity-1.0.0-dev.1.jar` в `plugins` прокси и запусти его один раз.
2. В `plugins/expertbridge/config.properties` появится случайный `proxy.shared-secret`. Сохрани его приватно. Прокси создаёт секрет сам, но не подключает чужие серверы и не меняет их настройки.
3. Для каждого backend установи подходящий адаптер. В его конфиге включи `proxy.enabled` и укажи тот же `proxy.shared-secret`.
4. **Backend `identity.server-id` обязан точно совпадать с именем этого сервера в секции `[servers]` Velocity.** Это имя включается в HMAC-подпись.
5. Общий `identity.network-id` задаётся на прокси. Клиентские сообщения обслуживает прокси; внутренние сообщения принимаются только от текущего backend. Общие сетевые действия объявляются со `Scope.NETWORK`.
6. В реальной сети отдельно настрой штатное безопасное forwarding Velocity и защиту backend от прямого входа. Лабораторный режим `NONE`/offline используется только на `127.0.0.1` для воспроизводимых тестов и не является примером production-конфига.

Внутренний канал `expertbridge:internal` использует HMAC-SHA256, независимые случайные challenge/token для подключения backend, привязку UUID/имени backend и возрастающую последовательность. Клиентские попытки писать во внутренний канал прокси поглощает. Неподписанные пакеты и replay отбрасываются.

При смене backend меняется session epoch, удержания завершаются, backend-действия прежнего сервера снимаются. Сетевые назначения остаются в общем профиле. Для обработки общего действия на новом backend его интегратор также должен объявить определение и фактическую доступность игроку. Разные определения одного ActionId, одновременно используемые разными backend, отклоняются как конфликт; присвоение чужого namespace автоматически не разрешается.

Одноразовое согласие сохраняется на время одного физического соединения с тем же origin и NetworkId. Новый сервер с совпавшим NetworkId не наследует разрешения другого адреса.

## Пример отдельного плагина

`expertbridge-example-1.0.0-dev.1.jar` — необязательный демонстрационный плагин Paper/Spigot. Его исходник — `example/src/main/java/dev/expertbridge/example/ScarfExample.java`.

```text
/bridgeexample grant PlayerName
/bridgeexample revoke PlayerName
/bridgeexample fallback
```

Grant/revoke доступны консоли или permission `expertbridge.example.admin` (по умолчанию OP). Игрок должен находиться онлайн. Список выданных владельцев сохраняется в конфиге самого примера. После рестарта пример снова выдаёт действия своим владельцам. Fallback доступен владельцу, когда мост сообщает, что клиент не ACTIVE. Никаких настоящих атак пример не выполняет.

Производственный плагин должен заменить демонстрационный список владельцев своей моделью владения, прав, cooldown и безопасного выполнения способностей.

## Локальные данные и границы

`config/expertbridge/profiles.properties` в игровой папке хранит назначения, скрытые действия и доверие. Схема версионируется; запись идёт через временный файл, force и атомарную замену. Неизвестная будущая схема не затирается. Файловые операции выполняются отдельным потоком. При штатном закрытии клиент ждёт очередь записи до двух секунд; аварийное завершение до фиксации последней операции может сохранить предыдущий атомарный снимок.

Настройки времени при необходимости задаются в этом файле:

```properties
input.double-press-ms=250
input.hold-ms=300
```

Допустимый диапазон — 1..5000 мс; неверное значение заменяется стартовым. Для применения времён переподключись. HOLD передаётся START/END и heartbeat раз в секунду; серверный watchdog завершает его после 3 секунд без heartbeat. Мод не отправляет поток произвольных клавиш, введённый текст или пароли.

## Сборка и проверка

Используй Java 21. Обычная сборка API/core/Paper/example/Fabric/NeoForge/Velocity:

```powershell
.\gradlew.bat build
```

Forge собирается отдельно ForgeGradle 7:

```powershell
.\forge\gradlew.bat -p forge build
```

На этой Windows-машине предоставлен `tools/build.ps1`, который копирует исходники в короткий ASCII-путь `C:\codex-work\expertbridge-build` для обхода проблем моддинговых инструментов с длинными Unicode-путями. Его путь Java и каталог сборки можно изменить под свою систему. Скрипт возвращает код ошибки Gradle; не считай наличие старого JAR новой успешной сборкой.

`tools/fetch_spigot.py` загружает зафиксированный compile-only Spigot API с официального репозитория. В `tools/lib` находятся compile-only зависимости; они не встраиваются в платформенные JAR. Протокол и API не зависят от Bukkit/Minecraft.

Тестовые `lab-*` JAR и `lab-common` нужны исключительно для изолированной приёмки, в production-поставку не включаются. Скрипты `platform_test.py`, `proxy_test.py`, `native_test.py` запускают изолированные серверы/клиенты, направляют ввод конкретному тестовому JVM-окну и снимают framebuffer-скриншоты. Computer Use не используется. Не запускай сценарии с одинаковым лабораторным портом одновременно.

См. [API](docs/API.md), [English guide](docs/README_EN.md), [протокол](docs/PROTOCOL.md), [совместимость](docs/COMPATIBILITY.md), [приёмку](docs/ACCEPTANCE.md).
''')
put('docs/API.md',r'''
# Публичный Java API ExpertBridge

Версия контракта: `1.0.0-dev.1` (SemVer). API-JAR независим от Bukkit, Minecraft, Fabric, Forge, NeoForge и Velocity. Он содержит ActionId, ActionDefinition, Scope, EventType, ClientState, InputEvent, ExpertBridgeApi, ActionHandle, Subscription и BridgeServices.

## Подключение зависимости

Для собственного Gradle-плагина положи API-JAR в `libs` и используй:

```groovy
dependencies {
    compileOnly files('libs/expertbridge-api-1.0.0-dev.1.jar')
}
```

Не включай копии API-классов в JAR интегратора: API предоставляет установленный ExpertBridge. Для Paper/Spigot добавь `depend: [ExpertBridge]` в plugin.yml. Для loader-мода объяви обязательную зависимость `expertbridge`; для Velocity — зависимость от plugin ID `expertbridge`.

## Полный небольшой Paper-плагин

```java
package example;

import dev.expertbridge.api.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;
import java.util.List;
import java.util.Objects;
import java.util.Set;

public final class MyBridgePlugin extends JavaPlugin implements Listener {
    private ExpertBridgeApi bridge;
    private ActionHandle grab;

    @Override
    public void onEnable() {
        bridge = Objects.requireNonNull(
            Bukkit.getServicesManager().load(ExpertBridgeApi.class),
            "ExpertBridge service is unavailable"
        );
        grab = bridge.action(new ActionDefinition(
            new ActionId("myplugin:scarf/grab"),
            "Scarf", "Grab", "Activate grab",
            Set.of(EventType.PRESS), List.of(71), Scope.BACKEND
        ).localized("ru_ru", "Шарф", "Схватить", "Активировать захват"));

        grab.onInput(event -> {
            Player player = Bukkit.getPlayer(event.player());
            if (player == null || !player.hasPermission("myplugin.grab")) return;
            player.sendMessage("Grab received");
        });
        Bukkit.getPluginManager().registerEvents(this, this);
        for (Player player : Bukkit.getOnlinePlayers()) refresh(player);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        refresh(event.getPlayer());
    }

    private void refresh(Player player) {
        if (player.hasPermission("myplugin.grab")) grab.grant(player.getUniqueId());
        else grab.revoke(player.getUniqueId());
    }

    @Override
    public void onDisable() {
        if (grab != null) grab.close();
    }
}
```

`71` — GLFW G. Пример получает событие и отправляет подтверждение; это полный обработчик, а не реализация способности шарфа. Скомпилированный проект `example` показывает дополнительно команды grant/revoke, сохранение владельцев и fallback. Его обработчик можно использовать как основу реального предметного плагина.

## Жизненный цикл и методы

| Задача | Вызов |
|---|---|
| Удобная регистрация с управлением жизненным циклом | `ActionHandle handle = api.action(definition)` |
| Выдать / отозвать для UUID | `handle.grant(uuid)` / `handle.revoke(uuid)` |
| Подписаться только на это действие | `Subscription s = handle.onInput(handler)` |
| Обновить определение, сохранив ID | `handle.update(definition)` |
| Снять обработчики и регистрацию | `handle.close()` |
| Низкоуровневая регистрация / обновление / удаление | `register` / `update` / `unregister` |
| Установить доступность | `api.availability(uuid, actionId, boolean)` |
| Общий обработчик всех действий | `api.onInput(handler)` |
| События сессии | `api.onSession(handler)` |
| Статус / возможности | `api.state(uuid)` / `api.capabilities(uuid)` |
| Требуется запасное управление | `api.fallbackRequired(uuid)` |

`Subscription.close()` не требует checked exception. `ActionHandle.close()` идемпотентен. Закрой handle при отключении своего плагина. Сама регистрация не выдаёт действие всем игрокам — доступность назначается явно. `register` существующего ID и `update` неизвестного ID выбрасывают исключение, вместо скрытого перехвата чужого действия.

Не меняй ActionId при переименовании: обнови ActionDefinition с тем же ID. Клиентские назначения привязаны к ID, scope, сети, backend и origin; отображаемая подпись идентификатором не является. Revoke удаляет действие из доступного манифеста, завершая HOLD, но не удаляет локальную настройку игрока.

`localized("ru_ru", category, name, description)` добавляет RU-тексты прямо в манифест. Можно так же добавить `en_us`. Без выбранной локали используется `en_us`, затем основные строки определения. Допускаются также ключи Minecraft/resource-pack локализации, но это необязательный путь. Максимум — RU/EN; строки ограничены и не исполняются как код.

## Потоки

**Paper/Spigot:** вызывай API из Bukkit main thread. Все input/session listeners вызываются на этом же потоке. Для завершения async-операции сначала вернись через scheduler своего плагина, затем вызывай API. Folia в данном релизе не заявлена.

**Fabric/Forge/NeoForge:** получай `BridgeServices.require()` после запуска сервера; вызывай API на Minecraft server thread. События сетевых адаптеров переводятся на правильный поток. При остановке сервера service снимается. Никогда не обращайся к клиентским классам из общего серверного entrypoint.

**Velocity:** у него нет Bukkit-подобного main thread. Модуль сериализует работу в собственном executor. Получи экземпляр `VelocityBridge` через PluginManager и вызывай `execute(api -> { ... })`. Подписки исполняются в том же executor; на Bukkit API отсюда вызывать нельзя. Обычно удобнее интегрироваться на backend через тот же API: при `proxy.enabled=true` адаптер сам доставляет определения, доступность и события по защищённому каналу.

Ошибочный поток приводит к `IllegalStateException`. Исключения одного listener логируются и не ломают остальные обработчики. Не делай долгие I/O и вычисления внутри listener.

## Ввод

`EventType`: `PRESS`, `RELEASE`, `HOLD_START`, `HOLD_END`, `DOUBLE_PRESS`, `CHORD`.

* OS key repeat игнорируется. PRESS не генерируется заново каждый кадр.
* DOUBLE_PRESS сравнивает время двух реальных нажатий; граница 250 мс включена. Третье нажатие начинает новую пару. Окно меняется локальным `input.double-press-ms`.
* HOLD_START наступает после порога (300 мс по умолчанию, граница включена). HOLD_END приходит при отпускании, revoke, reset, разрыве либо watchdog. `InputEvent.synthetic()` отличает серверное принудительное завершение.
* Комбинация имеет приоритет перед одиночными действиями из тех же клавиш. Потенциальные одиночные участники комбинации откладываются до отпускания или порога HOLD: если комбинация собралась, одиночное событие не отправляется. После уже начатого одиночного HOLD поздняя комбинация ждёт нового цикла отпускания/нажатия. Это исключает одновременный запуск одиночной и составной способности.
* При назначении комбинации действию без типа CHORD формируется его PRESS; при поддержке CHORD формируется CHORD. RELEASE и HOLD доступны, если объявлены в events.
* Для удерживаемой способности объявляй **обе** границы `HOLD_START` и `HOLD_END` и обрабатывай synthetic end. Heartbeat не приходит в игровой listener.
* Скрытые или недоступные действия не генерируют input. На чужих GUI, в чате и без фокуса клиент завершает текущий ввод.
* Клавиши — GLFW codes, кнопки мыши — `-1` (левая) .. `-8`. Не передавай текстовые символы вместо физических key codes. Количество клавиш в сочетании ограничено четырьмя.

## Fallback, права и безопасность

```java
if (bridge.fallbackRequired(player.getUniqueId())) {
    // В своём уже существующем command/item handler выбери запасной путь.
}
```

Это условие выбора управления, не обход прав. Для способности всё равно проверяй реальное владение, контекст, право, дистанцию, cooldown и состояние мира. Проверку предмета/владельца делай повторно в обработчике; доступность в UI не заменяет игровую авторизацию.

Сервер моста проверяет UUID реального соединения, согласие и ACTIVE, action/type, доступность, epoch, возрастающий seq, текущий backend и rate limit. До актуального ACK события не принимаются. Встроенных команд, запуска скриптов и выполнения переданного клиентом текста в API нет.

Capabilities описывают поддерживаемые типы событий согласованного протокола. Пустой набор означает отсутствие ACTIVE-клиента; проверяй state, чтобы отличить отказ, несовместимость и отсутствие handshake.

## Scope и Velocity

`BACKEND` — отдельное назначение для каждого ServerId. `NETWORK` — общее назначение в пределах NetworkId **и того же реального endpoint**. Совпавший NetworkId другого адреса не даёт ему доверие.

Backend должен запускаться в явном proxy-режиме с секретом и server-id, совпадающим с именем в Velocity. Интегратор на backend продолжает пользоваться обычным API, без самостоятельного HMAC и plugin-message обработки. После смены сервера снова объяви доступность из реальной модели владения (например, в join/load событии своего плагина). Общая способность должна быть зарегистрирована на backend, который будет её обрабатывать.

Не пересылай своё состояние управления через неаутентифицированные пользовательские plugin channels. Встроенный `expertbridge:internal` — внутренний контракт адаптеров, он не предназначен для ручной отправки интеграторами.
''')
put('docs/PROTOCOL.md',r'''
# ExpertBridge protocol v1 (development)

All frame data is big-endian. Channel: `expertbridge:main`. A packet carries one frame, with no extra byte-array length wrapper. UTF-8 strings use an unsigned 16-bit byte count, strict decoding and bounded character counts. Custom payload and Bukkit plugin-message framing are byte-compatible.

| Type byte | Frame |
|---|---|
| 0 | HELLO: int protocol, bounded client version |
| 1 | WELCOME: long epoch, NetworkId, ServerId |
| 2 | CONSENT: long epoch, canonical boolean |
| 3 | MANIFEST: epoch, revision, snapshot flag, bounded upserts/removals |
| 4 | ACK: epoch, revision |
| 5 | INPUT: epoch, sequence, ActionId, event enum |
| 6 | RESET: epoch |
| 7 | HELD: epoch, bounded distinct list of currently held ActionIds |
| 8 | PROBE: request a fresh HELLO after backend readiness |

An action contains stable ActionId, category/name/description, event mask, up to four recommended physical key codes, scope, and up to two RU/EN translations of category/name/description. Future protocol versions require explicit negotiation; unknown packet/event/scope values are rejected.

Hard frame ceiling: 32700 bytes, chosen below Bukkit's plugin-message limit. Manifests are partitioned into ordered revisions. A manifest's per-player byte budget defaults to 65536 and action count to 128. The limit values are design defaults, not performance measurements. INPUT uses a rolling 1000-ms rate window (default 40). An additional frame limiter bounds malformed/administrative frame processing.

WELCOME is followed by an initial manifest preview. ACK alone cannot activate a session: explicit allowed CONSENT must precede it. Server publishes a new snapshot on allowed consent; only ACK of the latest revision enters ACTIVE. Each dynamic change requires an ACK before subsequent inputs are accepted. Denial/revocation terminates holds and enters DENIED. A stale epoch, reused seq, unavailable action, wrong event type or old backend event is discarded.

HOLD_START/HOLD_END are input events. HELD refreshes only existing, still permitted holds; it cannot start one or invoke gameplay. Clients send it once per second while needed. Server watchdog ends a hold after 3000 ms without refresh; disconnect/revoke/backend switch end holds immediately. Forced end carries `synthetic=true` to Java listeners.

Backend readiness probes begin after 500 ms while UNKNOWN and repeat at most once per second until the handshake timeout. A late HELLO may recover NOT_DETECTED. A network warning is emitted once per core connection session; `/expertbridge download` is an explicit repetition.

Local profiles are keyed by actual configured connection endpoint, NetworkId, scope-specific ServerId and ActionId. The network ID is a namespace, not proof of ownership or cryptographic endpoint identity. The bridge uses Minecraft's authenticated connection UUID; it does not accept player identity or arbitrary keys from INPUT.

## Proxy/backend envelope

Internal channel: `expertbridge:internal`. Format: envelope version byte, kind byte, UUID player, UUID token, long seq, body, 32-byte HMAC-SHA256. Backend name and a delimiter are included in the MAC domain. Kind 4 CHALLENGE carries a fresh backend nonce; proxy kind 0 SYNC returns that nonce and a new independent proxy token. Kind 1 carries bounded action manifests, kind 2 authenticated accepted inputs with a synthetic flag, kind 3 client session state.

Both endpoints validate UUID and the active connection challenge/token. Subsequent messages require increasing seq. A stale SYNC cannot initialize a new backend connection because its nonce differs. Proxy checks that ServerConnection is the player's currently selected backend; client-origin internal messages are consumed without forwarding. Secret is at least 32 random bytes encoded as Base64. No secret is sent to the Minecraft client.

The proxy owns the public client session epoch. Backend adapters continue to expose the platform-thread API through RemoteApi and perform their own action/availability checks. Each backend must grant actual availability after player state loads. Definition conflicts across active backends are rejected explicitly.
''')
put('docs/README_EN.md',r'''
# ExpertBridge installation and integration

Target: Minecraft Java 1.21.11, Java 21, development version 1.0.0-dev.1. See ACCEPTANCE.md for actual runtime evidence and remaining gates. Do not treat successful compilation as full release acceptance.

## Players

Install the matching Fabric, Forge or NeoForge JAR. Fabric also needs Fabric API. On first connection choose Allow once, Remember or Deny. Press F8 to open the compact action list. Click the key next to an action, press the desired key/chord and release. Escape cancels capture; Delete/Backspace unbinds. Use minus/plus to hide/show an action. Server-side revoke removes an action automatically while retaining its local assignment.

Detailed trust controls, resets and conflict information live under Settings. UI language follows Minecraft: Russian and English, with English fallback. Plugins may send both localized action labels directly, without a resource pack. Conflicts are reported; other mods' and vanilla bindings are never changed automatically. No action input is sent in chat, text fields, other GUI screens or while unfocused.

## Servers

Paper/Spigot: install the paper JAR in plugins and restart. Edit plugins/ExpertBridge/config.yml. Native servers: install the matching loader JAR in mods; edit config/expertbridge-server.properties. Keep proxy.enabled false for standalone deployment. Native integration uses BridgeServices.require() on the server thread; Bukkit integration uses ServicesManager.

Configure real HTTPS download-links for each loader. Empty/invalid links are omitted; downloads are never started automatically. `/expertbridge status` reports client state; `/expertbridge download` repeats the configured links. NOT_DETECTED is a handshake timeout, not definitive proof that no mod is installed. Missing clients are not kicked by default, and individual plugins can implement fallback controls.

## Velocity

Java-21 testing targets Velocity 3.4.0 build 563. Newer 4.2 requires Java 25. Install the Velocity module on the proxy and the appropriate adapter on every backend. Copy the proxy-generated shared-secret into backend configs, enable proxy mode, and make each backend server-id exactly match its name in Velocity's servers table. Keep the secret private. Configure secure Velocity forwarding and backend access protection independently for production.

Client sessions are owned by the proxy. The internal HMAC channel validates backend identity, player UUID, fresh connection challenges/tokens and monotonic sequence numbers. Backend switches reset holds and backend-scoped actions, while network assignments stay under the same origin and NetworkId. Regrant actual availability when each backend loads the player's state. A different endpoint using the same NetworkId does not inherit trust.

## Developers

Use expertbridge-api as compileOnly; do not shade its classes into your own plugin. Depend on ExpertBridge in your platform metadata. Register through `api.action(definition)`, grant/revoke via ActionHandle, subscribe through handle.onInput, and close the handle when disabling your plugin. ActionId must remain stable across label changes. All Bukkit/native API calls and listeners run on the owning server thread. Velocity integrations use the bridge's serialized executor.

ActionDefinition supports `.localized("ru_ru", category, name, description)` and `en_us`. The API handles consent, transport, input validation and profile isolation. Your plugin owns permissions, equipment/ownership, cooldowns, context and the gameplay operation. Fallback selection is `api.fallbackRequired(uuid)` and must enforce the same gameplay authorization.

See API.md for complete source, lifecycle, event timing and thread contracts. The separately compiled example plugin demonstrates persistent owner grant/revoke and a fallback command, without adding actual scarf abilities.

## Build and evidence

Use the Gradle wrappers, Java 21 and pinned loader dependencies. Build the root project with `gradlew build`; Forge uses its separate `forge/gradlew -p forge build`. Windows tools/build.ps1 copies sources into a short ASCII path. Laboratory modules are test-only and excluded from distribution.

Local profile writes use forced temporary files and atomic replacement on a background worker. Unknown future schemas are preserved. Graceful shutdown waits up to two seconds for queued writes; a crash may retain the preceding atomic snapshot. Binding timing defaults to 250 ms double press and 300 ms hold, configurable locally.

Automated scripts launch actual Minecraft and isolated loopback servers, inject input only into the laboratory client window and collect framebuffer screenshots/logs. No Computer Use is used. Acceptance statuses distinguish PASS, FAIL, BLOCKED and NOT_RUN.
''')
