# Декларативные поверхности и вид от первого лица — 1.3.0-dev.12

Совместимое расширение Visuals **v7**, Minecraft 1.21.11, Java 21. Анимационные клипы,
слои и финальные sockets используют существующий Animation API. Имена аспектов,
формулы и игровые правила в Bridge не добавляются.

## Подготовка и единственный backend

`registerMesh(VisualMesh.Asset)` и `register(Visuals.Asset)` регистрируют неизменяемые
числовые ресурсы. Затем `prepare(viewer, asset)` передаёт ресурсы без видимого instance.
`ready(viewer, asset)` становится true после клиентского ACK: проверены SHA-256 всех
mesh, декодирован PNG, создана нативная texture и разрешены группы модели. Получение
manifest и отправка последнего chunk сами по себе ready не устанавливают.

ACK содержит epoch, asset, составной content hash и монотонный request. ACK предыдущего
snapshot, другой hash или epoch игнорируется. Snapshot сбрасывает ready до нового ACK.
При ошибке подготовки consumer продолжает адресный vanilla fallback. Старый viewer
v1–v6 получает false от новых методов; его старые компоненты продолжают работать.

```java
if (visuals.prepare(viewer, asset.id()) && visuals.ready(viewer, asset.id())) {
    visuals.put(viewer, instance);
    visuals.lease(viewer, List.of(instance.id()), 6000);
} else {
    // Consumer рисует существующий ограниченный адресный fallback.
}
```

Consumer выбирает один backend каждого компонента и снимает предыдущий до snapshot
нового. Подготовка ресурса не блокирует gameplay. Для Velocity scoped mesh/asset IDs
перехешируются; readiness обратно в backend переводится в его исходные IDs, hash и
request, включая последующий сброс готовности.

## Локальное движение света

`surfaceAt(viewer, new Visuals.Surface(instanceId, node, cyclesPerSecond, wavelength,
minBrightness), elapsedMillis)` запускает бегущую яркость по координате `UV.v`.
Геометрия не отрывается от поверхности, не меняются pose, hitbox и depth testing.
Каждый следующий кадр вычисляется локально. Surface сохраняет start через snapshot;
remove, новая generation, lease expiry и Clear снимают его.

Частота 0–4 Гц, длина волны .05–8 UV, минимальная яркость .1–1; отрицательные/NaN/Infinity
отклоняются. Для reduced-motion частота 0; `minBrightness=1` оставляет статичную поверхность.
Нативные ресурсы ограничены 64 mesh и 16 MiB декодированных texture; общий encoded cache
остаётся 4 MiB. Генерируемые текстуры не освобождают чужие ресурсы.

## Первый и третий вид

`presentation(viewer, new Visuals.Presentation(instanceId, offset, scale))` задаёт
периферийный профиль только для владельца в первом лице с обычной камерой. Offset
задаётся в camera space: +X вправо, +Y вверх, -Z вперёд. Допустимы x ±1.25,
y от -1.25 до .5, z от -2 до -.3, scale .1–2. Camera profile заменяет world
translation/rotation instance, сохраняя его scale и node animations.

F5 и detached camera немедленно возвращают полный world transform. Наблюдатель
сохраняет world attachment. `View.FIRST_PERSON` — отдельная группа, видимая только
владельцу в этом локальном режиме; `View.THIRD_PERSON` скрыта в нём, `View.ALWAYS`
видима в обоих. Assets с FIRST_PERSON не отправляются клиентам до v7.

Для формы consumer может совместить final-bone поверхности THIRD_PERSON и небольшой
INHERIT marker FIRST_PERSON в одном instance. Это минимальный сигнал формы в первом
лице; он не доказывает полноценную отрисовку вен на first-person руках/произвольной броне.

Положение TORSO/LEFT_ARM/RIGHT_ARM/ног извлекается после окончательного compositor.
Публичные оси +X вправо, +Y вверх; плечевые поверхности простираются вниз по -Y.
LEFT_HAND/RIGHT_HAND — финальные item sockets с дополнительным преобразованием
предмета; они отличаются от плечевых осей.

Mesh vertices задаются непосредственно в авторских bone-local координатах, без сдвига
или зеркалирования. Полная цепочка MC 1.21.11: ItemDisplayRenderer `Ry(pi)` →
`ItemTransform.NO_TRANSFORM.apply` с `T(-.5,-.5,-.5)` → NativeVisualMesh
`T(+.5,+.5,+.5)*Ry(pi)`. Сдвиги и повороты компенсируются. Центр печати `(0,0,0)`
остаётся в socket origin. Старое смещение некоторых consumer meshes не является ABI;
его нельзя переносить на новые источники. Проверять надо всю цепочку, включая
реализацию `ItemTransform.apply`, а не только вызывающий её ItemStackRenderState.

Seal XY имеет нормаль Z; для плечевого
attachment поворот X на pi/2 ставит его поперёк вытянутого предплечья.

Клипы используют публичную систему осей, а не сырые углы `ModelPart`. Для руки,
которая в rest направлена вдоль -Y, **положительный** pitch X поворачивает её вперёд
к -Z. Native compositor конвертирует quaternion в `(-x,-y,z,w)`. Передача native
отрицательного угла как public quaternion отправит руку назад за тело; отсутствие
видимого жеста при работающем network/runtime в таком случае не означает сбой Bridge.


## Lease и скрытая аудитория

`lease(viewer, ids, timeoutMillis)` — агрегированное продление существующих instances.
В Magic обновление раз в 40 тиков с TTL 6000 мс. Lease не создаёт и не перезапускает
эффект. Сервер и replica удаляют просроченные instances, поверхности, анимации и дочерние
attachments. Старые поколения/поздние Animate/Lease не воскрешают эффект. Остаточный TTL
передаётся при snapshot, а не начинается заново на полную длительность.

`Owner.playTo(target, layer, clip, playback, audiencePredicate)` фильтрует аудиторию
**до** передачи asset/Play. Predicate вызывается на platform thread; потеря видимости
сразу посылает Stop с нулевым fade. Фильтр относится к этому playback, поэтому другой
plugin на том же tracked actor не получает чужие ограничения. Ошибка predicate закрывает
слой безопасно. Обычный `play` сохраняет прежнее поведение для старых потребителей.

## Проверки и границы

Core regressions включают stale hash/request/epoch, snapshot и прокси readiness,
локальный Surface timeline, приватный playback, lease expiry и owner-only presentation.
Сборки Paper/Fabric/Forge/NeoForge и тесты не заменяют подтверждение игровым framebuffer.
Исторические кадры/совместимость dev.11 нельзя выдавать за визуальную приёмку dev.12.
Причину жалобы на серверные анимации нужно привязывать к фактически загруженному JAR,
маршруту observer/asset/Play и новому кадру; одного чтения API для такого вывода недостаточно.
