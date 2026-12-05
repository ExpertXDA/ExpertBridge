# Illustrated window sizing

For a `WINDOW` containing a `CARD`, `ENTITY_PREVIEW` or `ACTOR_SCENE`, a root height of at least 80 sets the preferred height in logical pixels. The viewport height minus 60 caps that preference. Measured fixed text, padding, gaps and footer controls may increase the preferred height while leaving at least 16 logical pixels for each direct `SCROLL` or `ADAPTIVE` block inside the viewport. The default and heights below 80 retain the previous viewport-filling layout. The width remains limited by the authored maximum and the viewport width minus 48.

Place long descriptions in `SCROLL`. The client measures text using its actual font and keeps the font at its normal size. If fixed content alone exceeds the viewport, move that content into a scroll block. The layout preserves component keys, ActionIds and the existing schema and wire tags. Older clients keep their historical layout. Consumers need a usable layout and fallback for the negotiated schema.

`UiIllustratedWindowSizeTest`, `UiCardTest` and the adaptive layout tests cover the sizing behavior introduced in dev.28. Loader, SDK and consumer checks are recorded separately. See the ExpertMagic dev.22 findings for the corresponding client scenarios.
