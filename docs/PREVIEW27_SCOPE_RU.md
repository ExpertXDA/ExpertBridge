# Full27: тестовый кандидат, НЕ релиз

Bridge 1.3.0-dev.41-lovs-preview.18; LovsPlayer 0.1.31-lovs-preview.26.
Новая сборка и интеграционные проверки ещё не запускались. Предыдущие отчёты описывают отдельные проверенные части, не этот комплект.

Для worker preparation и protected dispatch нужны ОБА ключа ExpertBridge:
```yaml
transport:
  async-preparation: true
  async-protected-dispatch: true
```
По умолчанию оба false. Существующие конфиги не заменять. true/false включает только preparation; false/true недопустимо. Подтверждение runtime: `Outbound transport mode: ASYNC_PREPARATION_AND_PROTECTED_DISPATCH (Paper standalone)`.

При включённом async scheduler резервирует 8 мест для critical-задач и применяет fair aging. Это ограниченные очереди, не лимит всей памяти сервера и не гарантия TPS. Runtime по умолчанию сохраняет frame-budget64. Экспериментальный byte/time budget доступен только программно, НЕ через Paper config; действует на tick protected pump, не на весь outbound или manual pump(int).

Lovs: обход отношений ограничен online игроками, сохранены направление пары и шаг20ticks. Detached snapshot/encoder добавлен как подготовленный API, но сохранение relationships.lvp ВСЁ ЕЩЁ СИНХРОННОЕ. Async repository, lifecycle и UI receipts сюда НЕ включены. Snapshot capture остаётся O(всех пар).

Диагностика Together включается только существующей командой debug on. Она помогает локализовать старт/обрыв, но НЕ исправляет неизвестную причину живого сервера и НЕ доказывает паритет визуала. Без debug технический вывод выключен.

Не включены: optional discovery, новый protocol, coherent clock, pure RelationshipRepository, новые UI receipts. Сохраняются ранее включённые appearance async и ZIP hotfix.

Осталось: сборки и aggregate/package проверки этого кандидата, isolated Paper smoke OFF/ON, реальные клиенты Fabric/Forge/NeoForge и recovery/lowTPS; парные действия, F5/первое лицо/наблюдатель, вставание, волосы/броня и полный визуальный паритет. Эксперимент full26 с128получателями давал около30s вместо19.3s legacy; это synthetic fixture, не гарантия сетевой задержки или TPS.
