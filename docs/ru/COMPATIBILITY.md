# Совместимость

| Цель | Версия | Артефакт |
| --- | --- | --- |
| Fabric | Minecraft 1.21.11, Loader 0.19.2, Fabric API 0.141.6+1.21.11 | Fabric Bridge с ERP 1.2.1 |
| Paper | Minecraft 1.21.11, Java 21 | Paper Bridge |
| Leaf | Minecraft 1.21.11, Java 21 | Paper Bridge |
| Velocity | Ветка 3.4.0, Java 21 | Velocity relay и Paper Bridge на backend |
| NeoForge и Forge | Профили сборки Minecraft 1.21.11 | JAR своего загрузчика |

Старый клиент работает в пределах согласованных возможностей. Сервер применяет настроенную политику, когда Bridge отсутствует. Standalone ERP и Fabric Bridge могут обработать обычный пак на сервере без Bridge.

Успешная компиляция или unit-тест подтверждают свою стадию. Видимость, видеотайминг, звук и сетевые переходы проверяются в игре на указанных версиях. Статус кандидата см. в [changelog](../../CHANGELOG.md), команды — в [сборке](BUILD.md).
