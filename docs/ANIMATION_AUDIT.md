# Аудит базы Animation API

Папка ExpertBridge без .git. База 1.2.0-dev.28, следующий локально свободный MINOR 1.3.0. Сборка помечена 1.3.0-dev.1 до полной приёмки. ZIP источников до изменений создан 04.11.2026, контрольная сумма сохранена в evidence. Baseline Forge собрался из рабочего каталога. Корневой baseline полностью собрался и прогнал тесты из короткого пути после сбоя запуска Gradle test worker под OneDrive.

| Компонент | На базе | Точка интеграции |
|---|---|---|
| Публичный сервис, согласие, epoch | PRESENT | ExpertBridgeApi, BridgeServer, ClientBridge |
| Канал, ограничение размера, опциональные расширения | PRESENT | Wire, UiWire, VisualWire |
| Узлы визуальных моделей и viewer-specific instances | PRESENT | Visuals, ServerVisuals, VisualReplica, ClientVisuals |
| Render-state, native attachments, разделение torso/head | PRESENT | NativeBones, PreviewPoseMixin, VisualHeldPose |
| GUI-preview с изолированным состоянием | PRESENT | PreviewAvatarState, PreviewPoseMixin |
| Универсальная мировая скелетная поза и единый runtime слоёв | MISSING | Добавлены Animations, ServerAnimations, AnimationWire, ClientAnimations |
| Старые Visuals.Animation для анимации vanilla-актора | INCOMPATIBLE | Оперирует узлом визуального ассета. Оставлено действующим для прежних consumer |
| Pose Stream, клипы, трекинг Paper и packet NPC | MISSING | Новый необязательный адаптер standalone Paper |
| Атомарное подтверждение всех клиентских ассетов, tick clock и GUI-инстансы нового runtime | MISSING | Готовность сцены подтверждают ассеты и первый снимок каждой стримовой роли. Плейбек выбирает отдельные часы. GUI использует изолированные привязки по окну |

Проверенные координаты исходной сборки сохранены. Minecraft 1.21.11, Java 21, Fabric Loader 0.19.2 с Fabric API 0.141.6+1.21.11 и official Mojang mappings, Forge 61.2.4 с official mappings, NeoForge 21.11.48. Изолированный Paper 1.21.11 build 132 c5eb079. Spigot API используется в compileOnly. Velocity, proxy backend и модовые серверные адаптеры продолжают собираться без animation capability. Standalone Bukkit-адаптер определяет доступность по Entity.getTrackedBy, игровой прогон проведён на Paper. Новый runtime использует ванильный рендер и код Bridge без стороннего animation backend.
