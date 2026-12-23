# Full29: тестовый кандидат, не релиз
Bridge 1.3.0-dev.42-lovs-preview.19; LovsPlayer 0.1.33-lovs-preview.28.

Изменения: staged actor-control admission и проверяемый порядок запуска Together; wall-clock renewal для FreeTouch и scene pet leases. Это ограниченные исправления жизненного цикла, не полноценный универсальный presentation clock и не обещание исправления всех причин Carry/низкого TPS.

Полный presentation draft и camera precision НЕ включены. Async relationships из full28 сохраняется без config toggle. Outbound worker preparation/protected dispatch по-прежнему opt-in, оба флага transport.async-preparation и transport.async-protected-dispatch нужны true; defaults false. true/false только preparation, false/true недопустимо. Runtime подтверждает: Outbound transport mode: ASYNC_PREPARATION_AND_PROTECTED_DISPATCH (Paper standalone).

Все пять JAR должны собираться свежо с согласованными версиями, включая standalone Forge. На этапе freeze сборка и новые интеграционные проверки ещё НЕ выполнены. План: canonical76, portable staged admission/cancellation/lease chronology, async relationship/appearance/snapshot/diagnostics, outbound/scheduler/avatar, package UI/resources/Paper/converter и SHA/CRC/class provenance.

Остались actual Paper smoke отдельного кандидата, native клиентские сценарии трёх загрузчиков, recovery/низкий TPS, F5/первое лицо/наблюдатель, вставание, волосы/броня и сравнение визуала. Full28 строгая QA shutdown marker-проверка оставалась BLOCKED, это не закрыто новой source-композицией. Исходники пользователя/сервер/конфиги этим freeze не меняются.
