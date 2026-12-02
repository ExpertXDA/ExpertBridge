# Конфигурация ExpertBridge

## Paper и Leaf

После первого запуска проверь `plugins/ExpertBridge/config.yml`. `identity.network-id` задаёт идентификатор сети, а `identity.server-id` — конкретного backend. Для отдельного сервера подходит `standalone`. `client.minimum-version` и `recommended-version` управляют предупреждениями, а `missing-client-policy` — поведением при отсутствии клиента.

`resources.startup-idle-ms` закрывает сбор начального каталога после простоя. `resources.startup-watchdog-ms` ограничивает общее ожидание готовности. Статусы подготовки, native apply и CatalogReady проверяются отдельно. Настройки `transport.async-preparation` и `transport.async-protected-dispatch` управляют подготовкой ресурсов и защищённой отправкой.

`/expertbridge resources <игрок>` показывает согласованные возможности и стадию ресурсов. `/expertbridge physics` показывает объекты, очереди и счётчики работы. Диагностика использует административное право Bridge.

## Velocity

Положи JAR Velocity в `plugins` прокси и Paper JAR на backend. Включи `proxy.enabled` на backend, настрой общий секрет в его `config.yml` и в конфигурации Velocity. Храни файл конфигурации с секретом доступным только владельцу процесса. Для каждого backend укажи уникальный `server-id`, общий для сети `network-id` и согласованные настройки доверия. Перезапусти прокси и все затронутые backend, затем проверь переход между серверами на отдельном тестовом профиле.

## Fabric и ERP

Клиент хранит согласие по адресу и идентификатору сети. Встроенный ERP обслуживает обычный Minecraft pack на серверах без Bridge. `ui.showHud` в настройках ERP управляет видимостью индикатора передачи и подготовки ресурсов. Подробнее о готовности каталога см. [ResourceProfiles](RESOURCE_PROFILES.md).
