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
| Отключение игрока | `api.onDisconnect(handler)`; `event.connected() == false` |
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

## Версия клиентского мода

`api.clientVersion(UUID)` возвращает `Optional<String>`: значение из HELLO либо empty, пока handshake не получен/после отключения. В proxy-режиме версия передаётся backend через аутентифицированный канал Velocity. Это заявление клиента, а не криптографическое доказательство установленного JAR.

Paper: `/expertbridge status` показывает свою версию. `/expertbridge status PlayerName` работает из консоли и с permission `expertbridge.admin.status` (default OP).

`client.minimum-version` по-прежнему задаёт минимум для работы моста. Независимо от него `client.recommended-version` задаёт рекомендуемую полную SemVer-версию для уведомления; если параметр отсутствует, используется версия Paper-плагина. `client.notify-updates: true` включает уведомление один раз за подключение к этому backend. Совместимому клиенту предложение обновиться не отключает ввод/рендер. Ссылки берутся из `client.download-links.fabric|forge|neoforge`; принимается HTTPS. Изменения конфига применяются после штатного перезапуска. Поиска последней версии в интернете нет.

Пример:

```yaml
client:
  minimum-version: '2.0.0'
  recommended-version: '2.0.1'
  notify-updates: true
```

Bridge проверяет основную версию клиента и нижнюю границу внутри неё. Сохранённое значение `1.0.0` привязывает сервер к клиентам 1.x. При переводе сервера на клиентов 2.x укажи минимум своей ветки, например `2.0.0`, и перезапусти сервер. Установка JAR сохраняет настройку администратора.

В сети с несколькими Paper backend сообщение может появиться при подключении к каждому backend. Версию и правила обновления нужно согласованно настроить в сети. Новые сообщения внутреннего канала требуют обновить proxy/backend вместе.
