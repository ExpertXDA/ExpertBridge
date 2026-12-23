# Документация ExpertBridge

| Задача | Документ |
| --- | --- |
| Установка, конфигурация и прокси | [Конфигурация](CONFIGURATION.md) |
| Сборка, проверка и откат | [Сборка](BUILD_UPDATE.md) |
| Выбор платформы и проверенной комбинации | [Совместимость](COMPATIBILITY.md) |
| Границы модулей и владельцы состояния | [Архитектура](ARCHITECTURE.md) |
| Java API и рабочий пример | [Java SDK](API.md), [Spring-chain](../../../examples/visual-examples/src/main/java/dev/expertbridge/examples/SpringExample.java) |
| Блоки, предметы, мобы и визуальные сцены | [Публичный API контента](FOUNDATION_CONTENT_API.md), [кастомные предметы и броня](CUSTOM_ITEMS.md) |
| Готовность ресурсов до запуска эффекта | [ResourceProfiles](RESOURCE_PROFILES.md), [подготовка пакета](RESOURCE_PREPARATION.md), [каталог моделей](AUTHORED_MESH_CATALOG.md), [GUI-ресурсы](GUI_RESOURCE_BUNDLES.md) |
| Переносимый модуль движения | [Physics ABI v1](PHYSICS_ABI_V1.md) |
| Анимации, камера и аватары | [Animations](ANIMATION_API.md), [Камера](CAMERA_API.md), [управление актёром](ACTOR_CONTROL_API.md), [Avatar Contacts](AVATAR_CONTACTS_API.md) |
| Интерфейсы и действия | [UI](UI_API.md), [HUD](HUD_PROGRAM_API.md), [UI quickstart](PLUGIN_QUICKSTART.md), [уведомления клиентского чата](CLIENT_NOTICES_API.md) |
| Звуки и локальные сцены | [Scene Media](SCENE_MEDIA_API.md), [Casting Visuals](CAST_VISUALS_API.md) |
| Версии транспорта | [Протокол](PROTOCOL.md) |

О прежних версиях отключённых загрузчиков и старых игровых прогонов сверяйся с [совместимостью](COMPATIBILITY.md).

## Дополнительные разделы

- [Сторонние аниматоры и кастомизация](ANIMATION_COMPATIBILITY.md)
- [Рендерер Arcane Renaissance](ARCANE_RENDERER.md)
- [Подготовка аватара и активация в free-touch](AVATAR_ACTIVATION_POLICY.md)
- [Подготовка клипов пробуждения](AWAKENING_PROFILES.md)
- [Предметные данные: реализованный код и границы](ITEM_STORAGE.md)
- [Mesh lighting — ExpertBridge 1.3.0-dev.13](MESH_MATERIALS_API.md)
- [Области клика в canvas — UI23](UI_CANVAS_HIT_AREAS.md)
- [Предпросмотр сущностей в GUI](UI_ENTITY_PREVIEW.md)
- [Редактор предпросмотра](UI_PREVIEW_EDITOR.md)
- [Собственная 3D-геометрия в UI (schema 21)](UI_MESH.md)
- [Радиальное меню с удержанием](UI_RADIAL.md)
- [Интерфейс ExpertBridge: как открыть и использовать](UI_USAGE.md)
- [Высота окна с иллюстрациями](UI_WINDOW_SIZING.md)
- [Текст и штатные элементы управления](UI_TEXT_PRESENTATION.md)
- [Оформление окна](UI_STYLED_LAYOUT.md)
- [Поле зрения камеры](CAMERA_FOV_API.md)
- [Камера, выход из free-touch и завершение визуала](FREE_TOUCH_VIEW_LIFECYCLE.md)
- [Исходная поза для программы участника](PEER_POSE_BASE_API.md)
- [Программы реакций](REACTION_PROGRAM_API.md)
- [Первое отображение скалярного потока](INITIAL_STREAM_GATE.md)
- [Очистка владельца при сбое транспорта](SERVER_OWNER_CLEANUP.md)
- [Декларативный Visual API](VISUAL_API.md)
- [Точные кадры и локальные программы WorldVisuals](WORLD_VISUALS_API.md)

[Справочник на английском](../../en/reference/README.md)
