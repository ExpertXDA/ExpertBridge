# Сборка, проверки и откат

Используй Java 21, Gradle wrapper 9.2.1 из репозитория и Python 3. Размести ERP 1.2.1 в соседнем checkout `ExpertResourcePacks`. Другой путь передаётся параметром `-PerpSource=<каталог>`. Для сборки со standalone JAR сверь его SHA-256 с инвентарём релиза и передай `-PerpArtifact=<jar>`. Gradle возьмёт API из этого JAR и вложит тот же файл в Fabric-версию.

```powershell
python tools/fetch-dependencies.py
.\gradlew.bat :api:jar :core:test :paper:test :velocity:test :fabric:test :paper:jar :velocity:jar :fabric:remapJar :visual-examples:jar
python -m unittest discover -s tools/tests -p "test_*.py"
```

На Linux используй `./gradlew`. Скрипт проверяет закреплённые SHA-256 библиотек платформ до того, как Gradle возьмёт их для компиляции. Для NeoForge добавь `:neoforge:jar`. У Forge есть отдельный wrapper в `forge`. Статус игровых проверок см. в [совместимости](COMPATIBILITY.md).

Перед обновлением сохрани текущие серверные и клиентские JAR, настройки прокси и живую конфигурацию. Останови затронутые процессы, замени согласованный комплект и проверь вход, ресурсы и игровое поведение в отдельном профиле. Держи предыдущий комплект до окончания проверки.

Для отката останови процессы и верни сохранённый комплект с конфигурацией. Восстанови standalone ERP, если его использовал прежний клиент. При отсутствии локального кэша ресурсы загрузятся заново. Инвентарь production JAR описан в [упаковке релиза](RELEASE.md).
