# Структура ExpertBridge

## Публичный контракт

`api` содержит типы, которые использует плагин-потребитель. Bukkit-плагины получают `ExpertBridgeApi` через ServicesManager. Модовые серверные адаптеры публикуют тот же контракт через `BridgeServices`. Для сборки потребителю нужен `expertbridge-api` как `compileOnly`.

| Область | Вход |
|---|---|
| Действия, доступность, контексты и события ввода | `bridge.input()` |
| Согласованные возможности, версия клиента и жизненный цикл подключения | `bridge.clients()` |
| GUI, модели, анимации, хранилища предметов | `bridge.uis()`, `bridge.visuals()`, `bridge.animations()`, `bridge.itemStores()` |
| Подготовка ресурсов до начала эффекта | `bridge.resourceProfiles()` |
| Авторитетная симуляция и предсказание | `bridge.physics()` |

```java
var bridge = Bukkit.getServicesManager().load(ExpertBridgeApi.class);
var grab = bridge.input().action(grabDefinition);
var sessions = bridge.clients().onSession(event -> updateFallback(event.player()));
```

Прямые методы `ExpertBridgeApi` доступны через наследуемые интерфейсы, включая методы с реализацией по умолчанию. Плагины, переведённые на `input()` и `clients()`, нужно запускать с Bridge 1.3.0-dev.9 или новее. Подписки и хэндлы по-прежнему закрываются владельцем на серверном потоке.

## Слои проекта

| Каталог | Ответственность |
|---|---|
| `api/` | Типы и контракты для интеграций |
| `core/` | Сессии, реестр действий, манифесты, протоколы и серверные сервисы |
| `paper/`, `velocity/` | События платформы, транспорт и локальные команды |
| `minecraft-common/` | Общий код Minecraft, состояния клиента, ввод, UI и рендер |
| `fabric/`, `forge/`, `neoforge/` | Входные точки и привязки загрузчиков |
| `examples/` | Компилируемые примеры и демонстрационные плагины |
| `labs/` | Стендовые плагины, пробы и общие фикстуры |
| `tools/` | Сборка, локальные сценарии и исторические скрипты разработки |

В core `BridgeServer` ведёт сессии. `BridgeActionCatalog` хранит действия и контексты, `BridgeManifest` разбивает их на ревизии. `ServerAnimations` управляет целями, таймлайнами и сценами, `AnimationDelivery` обслуживает зрителей и кэш. `UiOutboundQueue` собирает очередь отправки UI с бюджетом.

На клиенте `ClientBridge` ведёт соединение и состояние согласия. `ClientInputRouter` обрабатывает жесты и переназначение клавиш, `ClientProfileStore` сохраняет пользовательские настройки, `ClientRemoteUi` ведёт окна и HUD. Состояние анимаций и применение поз остаются в отдельных компонентах.

Gradle-пути и каталоги артефактов сохранились после переноса исходников. Например, `:animation-example:build` читает `examples/animation-example` и пишет JAR в `animation-example/build/libs`. Forge и его стендовый мод используют отдельные wrapper.

## Локальная проверка

```powershell
.\tools\build.ps1 -Tasks @('build', '--offline')
Push-Location forge
.\gradlew.bat build --offline
Pop-Location
```

Для отката связанной сборки верни предыдущий комплект Bridge и предыдущие JAR мигрированных потребителей вместе. У новых потребителей в байткоде есть вызовы `input()` и `clients()`.
