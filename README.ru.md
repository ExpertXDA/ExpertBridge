# ExpertBridge

[English](README.md) | [Документация на русском](docs/ru/README.md)

ExpertBridge связывает плагины Paper и Leaf с клиентом Minecraft. Плагины могут регистрировать действия, интерфейсы, анимации, локальные эффекты, управление камерой, ресурсы и переносимые программы движения. Игровые события и урон остаются на сервере.

## Установка

1. Используй Minecraft 1.21.11 и Java 21. Положи Paper-версию Bridge в каталог `plugins` сервера Paper или Leaf. [Скачать текущий релиз](https://github.com/ExpertXDA/ExpertBridge/releases/latest).
2. Положи клиентский JAR для Fabric, Forge или NeoForge в `mods`. Для Fabric установи Fabric Loader 0.19.2 и Fabric API 0.141.6+1.21.11.
3. Подключись и разреши возможности Bridge этому серверу. `/expertbridge` показывает твою сессию. Для администратора доступны `/expertbridge status <игрок>`, `/expertbridge resources <игрок>` и `/expertbridge physics`.

Fabric Bridge включает ERP 1.2.1. Тот же артефакт доступен отдельно. Встроенный ERP обслуживает обычные паки на сервере без Bridge. При передаче ресурсов Bridge интерфейс ERP показывает загрузку, проверку, применение и подготовку.

В Fabric 1.21.11 [серверные каталоги рецептов](docs/JEI-CATALOG.md) работают с JEI 27.55.0.122 и новее. Сервер передаёт каждому игроку доступные категории, предметы и рецепты. Сам JEI необязателен.

[Серверные расширения](docs/SERVER-EXTENSIONS.md) позволяют добавить кнопки в верстак, загрузить гардероб, модели и анимации. Игроку достаточно Bridge. На серверах без поставщика эти функции не активируются.

## Разработка

Подключи JAR `expertbridge-api` нужной версии с областью `compileOnly`. На Paper получи `ExpertBridgeApi` из Bukkit `ServicesManager`. Установи [пример Spring-chain](examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java) и выполни `bridgephysics <игрок>`, чтобы запустить независимый Wasm-модуль.

- [Java SDK](docs/ru/SDK.md)
- [Установка и настройка](docs/ru/INSTALL.md)
- [Сборка, проверки и откат](docs/ru/BUILD.md)
- [Совместимость](docs/ru/COMPATIBILITY.md)
- [Безопасность](docs/ru/SECURITY.md)
- [Лицензия](docs/ru/LICENSE.md)

Для ExpertBridge 4 доступны [Multimedia API](docs/ru/MULTIMEDIA_API.md), [настройка голоса](docs/ru/VOICE_COMPATIBILITY.md) и [миграция SDK](docs/ru/API_MIGRATION_3_TO_4.md).

Изменения перечислены в [журнале версий](CHANGELOG.md). Условия распространения указаны в [уведомлениях](docs/ru/NOTICES.md).
