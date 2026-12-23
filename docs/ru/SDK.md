# Java SDK

Подключи JAR нужной версии `expertbridge-api` с областью `compileOnly`. Для Paper укажи `depend: [ExpertBridge]` и получи сервис Bukkit при включении плагина.

```java
var bridge = getServer().getServicesManager().load(ExpertBridgeApi.class);
if (bridge != null && bridge.hasPhysics()) {
    getLogger().info("Bridge Physics is available");
}
```

| API | Назначение |
| --- | --- |
| `input()`, `clients()` | Регистрация действий, ввод, согласованные возможности и события сессии |
| `uis()`, `itemStores()` | GUI-документы, слоты и сохранение предметов |
| `visuals()`, `worldVisuals()` | Локальные визуальные ресурсы и мировые программы |
| `animations()`, `cameras()`, `actorControl()` | Позы игроков, камера и управление актёрами |
| `resourceProfiles()` | Версионированные зависимости и готовность на зрителя |
| `physics()` | Общие программы движения и авторитетные обновления |
| `sceneMedia()`, `clientNotices()` | Проигрывание сцен и уведомления клиента |
| `multimedia()` | [Голос, видео и программные источники](MULTIMEDIA_API.md) |

Проверяй наличие сервиса и возможности зрителя. Регистрируй объекты на потоке владельца. Перед обработкой ввода перепроверяй владельца и игровые права. При отключении плагина закрывай владельцев и подписки.

Физические блоки, предметы, мобов, чертежи и сети на Paper можно получить из Bukkit Services Manager как `CustomBlocks`, `CustomItems`, `CustomMobs`, `Blueprints` и `NetworkVisuals`. Для передачи нативного `ItemStack` и создания шаблонов мировых дисплеев на Paper добавь серверный JAR в `compileOnly` и используй публичный адаптер `PaperContent`. См. [API контента](reference/FOUNDATION_CONTENT_API.md), [кастомные предметы и броню](reference/CUSTOM_ITEMS.md) и демоплагин [ExpertBridgeContentDemo](../../examples/content-demo/README.md).

[Интерфейсы общения](reference/COMMUNICATION_UI.md) описывают панель стандартного чата, локальные черновики, измеряемые списки, вложения и уведомления с действиями.

Установи [пример Spring-chain](../../examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java) и выполни `bridgephysics <игрок>`. Пример регистрирует собственный Wasm-модуль. Его [исходник на WAT](../../examples/visual-examples/src/main/resources/physics/spring-chain.wat) находится в репозитории. Другие интеграции описаны в [примерах Java API](reference/API.md) и [быстром старте GUI](reference/PLUGIN_QUICKSTART.md).
