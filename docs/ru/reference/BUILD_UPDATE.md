# Сборка, проверки и откат

Основные команды, варианты поставки ERP и проверка хешей описаны в [руководстве по сборке](../BUILD.md). Состав архива смотри в [описании релиза](../RELEASE.md).

## Требования

- Java 21 и Gradle 9.2.1 из wrapper.
- Python 3 для подгрузки зафиксированных compile-only JAR и упаковки.
- ERP 1.2.1 в соседнем проекте `../ExpertResourcePacks`. Для другого пути передай `-PerpSource=<каталог>`. Fabric-композит собирает один и тот же remapped JAR для вложенной и отдельной поставки ERP.

## Сборка

```powershell
python tools/fetch-dependencies.py
.\gradlew.bat :api:jar :core:test :velocity:test :paper:test :fabric:test :paper:jar :velocity:jar :fabric:remapJar :visual-examples:jar
python -m unittest discover -s tools/tests -p "test_*.py"
```

На Linux используй `./gradlew`. Для локальной проверки NeoForge добавь `:neoforge:jar`. У Forge есть отдельный wrapper в `forge`. Графические испытания этих загрузчиков записываются отдельно.

Выходные JAR находятся в каталогах проектов `api/build/libs`, `paper/build/libs`, `velocity/build/libs`, `fabric/build/libs` и `visual-examples/build/libs`. Сценарии реальной игры запускаются на production JAR с отдельным миром и профилем клиента. Unit-тесты и проверка состава ZIP входят в сборку. Кадры и аудио относятся к конкретному игровому прогону и сверяются по SHA.

## Обновление и откат

Сохрани действующие серверные JAR, клиентский профиль и конфигурацию. Останови сервер и прокси, замени согласованный комплект, затем проверь вход и диагностику. Каталог `plugins` должен содержать один Bridge каждого используемого типа. Fabric-клиенту нужен один Bridge с вложенным ERP.

Для отката верни прежние JAR и конфиги из резервной копии. Если старый клиент использовал отдельный ERP, верни его вместе со старым JAR. Потеря содержимого локального кэша приводит к повторной загрузке ресурсов.
