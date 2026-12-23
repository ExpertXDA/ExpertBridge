# Отдельный UI-плагин за один запуск

Нужны Python 3, JDK 21 и собранный текущий ExpertBridge. Генератор берёт только публичный API JAR и локальный Bukkit API, копирует проверенный Gradle wrapper и создаёт самостоятельный проект. Исходники core, Minecraft и загрузчиков в его classpath не входят.

```powershell
python -X utf8 .\tools\new-ui-plugin.py --name MyBridgeAddon --out C:\Development\MyBridgeAddon
cd C:\Development\MyBridgeAddon
.\gradlew.bat build --offline
```

По умолчанию namespace — имя проекта строчными буквами, команда — namespace + `ui`. Для примера это `/mybridgeaddonui`, право `mybridgeaddon.ui`. Первая загрузка самого Gradle wrapper требует его кеша или сети; Java-зависимости уже лежат в libs. Нужен установленный JDK 21.

```powershell
python -X utf8 .\tools\new-ui-plugin.py --name MyBridgeAddon --namespace myaddon --package dev.expertx.myaddon --command myui --out C:\Development\MyAddon
```

Параметры namespace, package и command необязательны. Путь назначения должен отсутствовать или быть пустым: существующий проект не перезаписывается. Имя ExpertBridge для addon запрещено, чтобы не получить зависимость от самого себя. Разным плагинам нужны разные namespace и команды; стандартные значения выводятся из имени проекта.

## Что уже находится в проекте

- Полный JavaPlugin: подключение через Bukkit ServicesManager, регистрация Owner, проверки capabilities, компактное окно, счётчик и текстовое поле, onAction/onClose/onDisable.
- RU/EN-подписи по locale игрока и право доступа с default OP. Каждое действие повторно проверяет право на сервере.
- Состояние формы отдельно для каждого игрока, сохранение при повторном открытии и очистка при выходе. Это память, а не постоянное хранилище.
- compileOnly-зависимости, plugin.yml, .gitignore и sdk-dependencies.json с версиями и SHA-256. API/Bukkit не включаются в итоговый JAR.

Поставь JAR из build/libs вместе с Paper ExpertBridge в plugins сервера, а общий клиентский мод — в mods Minecraft. Разреши возможности сервера и выполни свою команду. Не копируй source JAR и не добавляй shading Bridge.

Основное изменение делается в BridgeAddonPlugin.document и action. Для новых компонентов проверяй capabilities.supports(document), держи ActionId и key стабильными, перепроверяй права и игровые условия на каждом действии. Полный SDK: [UI_API.md](UI_API.md). Слоты и гарантии сохранения: [ITEM_STORAGE.md](ITEM_STORAGE.md). Рабочие компилируемые примеры составных компонентов находятся в docs-example.

## Фактическая проверка генератора

В dev.6 два проекта собраны отдельными Gradle-сборками offline, проверены CRC/Java 21/отсутствие shading, затем оба одновременно загружены на настоящий Paper. На одном клиентском JAR открыты их разные окна; счётчики и текст пережили переход к другому владельцу без смешивания. Артефакты: dev6-sdk-scaffold-result.json, dev6-sdk-reproducibility.json и сценарии ui-sdk-*. Это проверка SDK-потребителей, не закрытие всех требований ТЗ 1.2.

В dev.9 генератор повторно создал NewVersionSdk; отдельная offline-сборка на Java 21 прошла. Его JAR реально работает вместе с прежним SDK-плагином dev.6 на одном неизменённом моде. В frozen dev9-verified сохранены starter-project.zip и compile-proof из SDK case. Публичные свойства страниц и bounded provider example описаны в UI_API.md и UiPagedExample из docs-example.
