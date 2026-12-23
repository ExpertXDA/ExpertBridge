# Generic asynchronous action visuals, dev.15

UI schema18 не изменён. `UiActionVisuals` теперь сохраняет DELIVERED track до
exact-sequence domain reply или ограниченного6s deadline. Транспортная доставка не
означает business success и не должна стирать track через cosmetic220ms, пока consumer
сохраняет данные асинхронно. Opacity остаётся1 в PENDING/DELIVERED; ACCEPTED/REJECTED
по-прежнему приходят только из typed server reply. Reduced motion не превращает delivery
в success. Общий бюджет16 tracks и bounded cleanup сохранены.

Core172tests, root API/Paper/Velocity/Fabric/NeoForge/examples и standalone Forge build
прошли. Scoped настоящий Fabric/Paper consumer проверил writer contention SQLite:
до commit accepted counter0, после — exact-sequence ACCEPTED; закрытие окна не отменяет
durable server operation и не вызывает unsolicited reopen. Это не полная приёмка всех
loaders/181scenarios. Полный отчёт и hashes находятся в ExpertMagic docs/bridgegui/dev6-*.

Private code не содержит правил Magic, знаний, наград, server actions или связей с его БД.
Это общий consumer-independent fix. Persistent ItemStores/vanilla coordination и прочий
остаток исходного ТЗ этим исправлением не реализованы; hasItemStores остаётся false.
