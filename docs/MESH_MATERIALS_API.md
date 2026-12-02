# Mesh lighting — ExpertBridge 1.3.0-dev.13

Visuals **v8**, Minecraft 1.21.11 / Java 21. Совместимое расширение для consumer meshes;
существующие assets, книга, GUI и WORLD-рендер по умолчанию сохраняются.

## Почему яркая текстура становилась тёмной

NativeVisualMesh до этого всегда использовал `entityCutoutNoCull` с обычным lightmap.
В точной версии MC 1.21.11 этот pipeline включает `PER_FACE_LIGHTING`. Шейдер `core/entity`
сначала умножает vertex RGB на направленный свет (нижний коэффициент .4), затем на
lightmap. Яркий оранжевый RGB (255,128,64) при коэффициенте .4 превращается примерно в
(102,51,26), то есть коричневый. При слабом lightmap цвет темнеет дополнительно.

`Surface.minBrightness=1` лишь убирает локальное затемнение vertex color. Он не выключает
направленное освещение и lightmap. Передача `FULL_BRIGHT` убирает только вторую часть.
Даже vanilla `entityTranslucentEmissive` в MC 1.21.11 всё ещё задаёт `PER_FACE_LIGHTING`;
поэтому простая смена на этот RenderType недостаточна.

Двусторонний shader корректно учитывает направление normals и `gl_FrontFacing`; менять
цветовую палитру или все normals ради компенсации затенения не требуется.

## Минимальный контракт

```java
boolean accepted = visuals.material(viewer, new Visuals.Material(
    instanceId, "seal_outer", Visuals.Lighting.EMISSIVE, 1.0f));
```

- `WORLD` — прежний `entityCutoutNoCull`, мировое и направленное освещение.
- `EMISSIVE` — исходный RGB текстуры, без world lightmap и направленного shading.
- `brightness` — конечное число 0..1, ограниченное умножение RGB; это не HDR и не bloom.
- Без Material действует прежний WORLD с коэффициентом 1.
- Поддерживаются только зарегистрированные bounded mesh MODEL nodes. Для native item
  models, отсутствующего instance/node и viewer до v8 метод возвращает false.

Material задаётся отдельно для instance/node, коалесцируется и передаётся только при
изменении. Snapshot восстанавливает состояние; новая generation/attachment/asset,
remove, lease expiry, Clear и disconnect снимают его. Velocity переводит instance ID
в scoped identity. Новая операция добавлена в конец wire, tag17; v7 не получает её.
Клиент v13 продолжает договариваться со старым сервером о предыдущей версии протокола.
Прокси также объявляет backend полный диапазон selected..1: новый backend сохраняет
максимум 8, backend с поддержкой до 7 отвергает 8 и выбирает 7, а последующие пакеты
6..1 не понижают уже согласованный максимум. Это проверяется отдельными Velocity tests.


`Surface` и Material независимы: пульс поверхности умножается на brightness материала.
Для постоянно яркой печати используйте EMISSIVE/1 без Surface либо Surface с
minBrightness=1. Потоки формы могут сохранять осмысленное локальное изменение яркости.

## Рендер и безопасность

Bridge использует встроенный доверенный MC `core/entity` shader: EMISSIVE,
NO_CARDINAL_LIGHTING, NO_OVERLAY, без PER_FACE_LIGHTING/Sampler2. Сервер не передаёт
shader, выражения или исполняемый код. Pipeline сохраняет alpha cutout .1, no-cull,
LEQUAL depth test, depth write и обычный fog. Эффект не просвечивает сквозь стены,
не освещает мир и не меняет gameplay.

Native renderer/texture budget остаётся прежним. Кэш RenderType освобождается вместе
с соответствующей динамической текстурой. Книга не получает Material автоматически;
в ядре нет названий аспектов или consumer-specific условий.

## Проверки

Core tests проверяют числовые ограничения, append-only codec, отказ v7,
coalescing/snapshot, сохранение Surface clock, новые поколения, expiry и Velocity.
Fabric tests проверяют реальные поля RenderPipeline (оба источника затенения выключены,
depth test сохранён) и композицию brightness. Loader JAR собираются настоящими
Fabric/Forge/NeoForge toolchains. Сборка и эти tests не заменяют дневной framebuffer:
его проверяет отдельный изолированный графический стенд Magic.

Предыдущие zero-particles/network результаты dev.12 относятся к прежней художественной
итерации. Новая итерация намеренно возвращает атмосферные частицы и наземные круги;
эти старые цифры не являются её приёмкой.
