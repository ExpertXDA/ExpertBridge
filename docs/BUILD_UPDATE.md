# Пересборка после изменений пользователя — 2026-10-29

Архивы заново собраны из текущего рабочего каталога после локальных изменений пользователя. Текущая версия проекта — `1.1.0-dev.1`; выдаваемые файлы различаются по SHA-256 в актуальных `SHA256SUMS.txt` и `ARCHIVE-SHA256SUMS.txt`. Прошли 34 теста: BridgeTest 21, ContextInputTest 6, GatewayTest 7.

Выполнена полная пересборка API/core, Paper, примеров, Fabric, NeoForge и Velocity с `--rerun-tasks`, а затем отдельная сборка Forge. Результаты текущей сборки: `evidence/build-user-update.log` и `evidence/build-user-update-forge.log`. Проверка архивов и локализаций выполняется заново упаковщиком.

Игровые прогоны после этих изменений не запускались по просьбе пользователя. Остальные игровые JSON/скриншоты/видео, а также `reproducibility.json` относятся к предыдущему этапу, с записанными там хешами. Их наличие не является подтверждением игрового поведения или воспроизводимости новой редакции исходников.

## UI 1.2, разработка 2026-10-31

Исторический раздел выше относится к сборке 1.1. Текущая разработка — 1.2.0-dev.10; состояние UI и разграничение игровых доказательств см. UI_1_2_PROGRESS.md. Нельзя выдавать старые dist/Dropbox за новую поставку.

```powershell
.\tools\build.ps1 -Tasks @(':core:test', ':paper:build', ':velocity:build', ':ui-example:build', ':status-example:build', ':docs-example:build', ':example:build', ':lab-velocity:build', ':fabric:build', ':neoforge:build', '--offline')
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-21.0.8.9-hotspot'
& C:\codex-work\expertbridge-build\forge\gradlew.bat -p C:\codex-work\expertbridge-build\forge build --offline --console=plain
Copy-Item C:\codex-work\expertbridge-build\forge\build\libs\* forge/build/libs -Force
python -X utf8 tools/ui_build_manifest.py
```

Helper синхронизирует source в ASCII build-каталог; Forge использует отдельный wrapper. Manifest проверяет версии и CRC десяти артефактов, отсутствие test-классов и shading SDK в независимых потребителях. Это проверка сборки; реальные игровые сценарии, кадры и видео имеют отдельные результаты. Frozen-наборы dev2/dev3/dev4/dev5/dev6/dev7/dev8/dev9/dev10 сохраняют собственные артефакты и хеши исходников.
