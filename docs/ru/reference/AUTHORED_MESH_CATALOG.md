# Авторский mesh-каталог Bridge 3.0

`Visuals.prepareMeshCatalog(namespace, bundle)` читает уже подготовленный `PreparedResourceBundle` на worker. Метод выдаёт неизменяемые определения визуалов, их точные mesh-зависимости и хэши. Регистрация ресурсов и показ инстансов остаются в обычном `Visuals` API на потоке владельца.

Для bundles с авторскими определениями корневой `manifest.tsv` содержит строки в UTF-8 по четыре поля с разделителем TAB:

1. `ActionId` визуального определения.
2. `ActionId` меша с тем же namespace.
3. SHA-256 байтов записи `.mesh`.
4. `VisualResourceHash` определения с хэшем указанной mesh-зависимости.

Запись `mesh/<SHA-256>.mesh` содержит данные `VisualMeshCodec`. Запись `asset/<VisualResourceHash>.asset` содержит `VisualWire.Define` с метаданными кадра `epoch=0`, `sequence=0`, `sentMillis=0`. Дополнительные `.mesh` записи входят в лимиты архива и native residency. Манифест этого формата связывает одно определение с одним мешем. Bundles без манифеста и `.asset` по-прежнему поддерживаются.

Bridge проверяет ID, владельца и хэши на CPU до установки ресурсов. Сессия держит подготовленные определения после успешного GPU warmup. Полный reset сессии освобождает pins. Новая ревизия bundle повторяет staging и warmup по своему хэшу.

Завершение ERP commit, ответ на обычный offer Minecraft, подтверждение `resourceReady` и готовность конечного набора мешей наблюдаются отдельно. `catalogReady(viewer, namespace, bundleHash)` в текущем API относится к точному bundle. Для готовности комплексного игрового профиля дополнительно нужны его конкретные обычные паки, клипы, world programs и physics modules.
