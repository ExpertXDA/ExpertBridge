# Illustrated window sizing — dev.28, schema unchanged

For a WINDOW containing CARD, ENTITY_PREVIEW or ACTOR_SCENE, the root node height
is a preferred logical height when >=80. It is capped by viewport height minus60.
Measured fixed text, padding, gaps and footer may increase that preference to keep
at least16 logical pixels per direct SCROLL/ADAPTIVE block, within the viewport.
Default/unspecified root heights below80 retain the previous viewport-filling policy.
Width retains the existing authored maximum and viewport-minus48 cap.

Put long descriptions inside SCROLL. The preference is not an instruction to
shrink fonts or clip fixed action controls. Oversized fixed content that alone
exceeds the viewport still requires the consumer to move that content into SCROLL.
Text is measured using the actual client font. Layout does not send actions or
change gameplay, component keys or ActionIds. Existing schema/wire tags remain.
Older clients continue their own historical layout; consumers must remain usable
with their negotiated schema and fallback.

Размер корня иллюстрированного WINDOW теперь задаёт предпочитаемую высоту в
логических пикселях при значении>=80. Максимум ограничен высотой viewport минус60.
Измеренные подписи, отступы и нижние кнопки могут увеличить её, оставляя минимум16
пикселей каждому прямому SCROLL/ADAPTIVE. Неуказанная высота<80 сохраняет прежнее
заполнение viewport. Шрифт не масштабируется; длинные описания размещай в SCROLL.
Если одни фиксированные элементы выше viewport, потребитель должен перенести их
в прокручиваемый блок. Новых пакетов, игровых действий и изменений схемы нет.

Unit evidence: UiIllustratedWindowSizeTest plus existing UiCardTest and adaptive
tests. Actual loader/SDK/consumer evidence is separate; see Magic dev22 reports.
This change does not complete REQ-009 or the full Bridge acceptance matrix.
