# ExpertBridge

ExpertBridge связывает плагины Paper и Leaf с клиентом Minecraft. Плагины могут регистрировать действия, интерфейсы, анимации, камеру, локальные визуальные эффекты, ресурсы и переносимые программы движения. Игровые события и урон остаются на сервере.

## Установка

1. На Minecraft 1.21.11 с Java 21 положи серверный JAR Bridge для Paper в `plugins`. Leaf использует тот же JAR.
2. Установи Fabric Loader 0.19.2 и Fabric API 0.141.6+1.21.11. Положи клиентский Bridge в `mods` и подтверди доверие серверу в игре.
3. Проверь своё подключение командой `/expertbridge`. Администратор может использовать `/expertbridge status <игрок>`, `/expertbridge resources <игрок>` и `/expertbridge physics`.

ERP 1.2.1 уже вложен в клиентский Fabric JAR. Тот же артефакт доступен как отдельный ERP. На сервере без Bridge встроенный ERP обслуживает обычные ресурс-паки. При загрузке ресурсов Bridge этот же интерфейс показывает передачу, проверку, применение и подготовку.

Velocity устанавливается отдельным JAR на прокси. Настрой идентификаторы и общий секрет по [инструкции конфигурации](docs/CONFIGURATION.md).

## Быстрый старт SDK

Добавь `expertbridge-api` в класспас плагина с областью `compileOnly`. Получи сервис через Bukkit после загрузки Bridge.

```java
ExpertBridgeApi bridge = getServer().getServicesManager().load(ExpertBridgeApi.class);
if (bridge != null && bridge.hasPhysics()) {
    // Здесь адаптер может подключить собственный модуль через bridge.physics().
}
```

[Пример Spring-chain](examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java) запускается командой `bridgephysics <игрок>` после установки JAR примера. [Навигатор документации](docs/README.md) ведёт к контрактам сервисов, Wasm ABI, ресурсам и протоколу.

## Сборка и обновление

[Сборка, проверка и откат](docs/BUILD_UPDATE.md) описывают wrapper, зависимости, отдельный checkout ERP и безопасную замену JAR. [Совместимость](docs/COMPATIBILITY.md) перечисляет подтверждённые платформы и границы текущего кандидата.

Текущая версия — `3.0.0-dev.19`. Состояние предрелиза описано в [changelog](CHANGELOG.md). Условия распространения приведены в [уведомлениях](docs/NOTICES.md).

[English](docs/README_EN.md)
