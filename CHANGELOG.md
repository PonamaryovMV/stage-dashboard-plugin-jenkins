# Changelog

Все заметные изменения в `jenkins-fleet-stages-plugin` фиксируются здесь.
Секция `## [Unreleased]` используется как готовый список изменений перед `git push`, PR или публикацией релиза на GitHub.

## [Unreleased]

### Added
- **Отображение `Post Actions` на графе:** в `StageNodeSupport` (`isPostStage`, `isSyntheticStage`) и `StageTreeExtractor` (`classifyStageNode`, `filterEmptyPostStages`) блок `Declarative: Post Actions` (`SyntheticStage.getPost()`) больше не отбрасывается как синтетический и выводится в конце графа под именем `"Post Actions"` (при условии, что внутри реально выполнялись шаги, были ошибки или ветки; кликабелен для просмотра логов и downstream).
- **Нейтральные терминальные узлы `Start` и `End` и сведение веток:** в `icon-pack-c.js` (`renderTerminalNode`) и `subway-renderer.js` (`renderSubwaySvg`, `renderNeutralRail`) добавлены нейтральные узлы `Start` и `End` в начале и конце пайплайна, а для последнего `parallel`/`downstream`-хаба теперь всегда рисуется сведение веток к `joinX` перед `End`.

### Changed
- **Прямая отрисовка одиночной ветки `parallel`:** в `subway-geometry.js` (`stackTrackOffsets`, `parallelOffsets`) единственная ветка `parallel` теперь рендерится по прямой на основной линии `yMain` (`dy = 0`), без изгиба вниз и пунктирной заглушки — аналогично одиночному `downstream`.

### Fixed
- **Статус, цвет линии и текст причины для стадий с перехваченной ошибкой (`try/catch`, `catchError`):** в `StageNodeSupport` (`isErrorCaughtBeforeStage`, `caughtErrorSummary` / `resolveErrorSummary`) и `StageTreeExtractor` перехваченный внутри стадии `ErrorAction` больше не переводит `UNSTABLE`/`SUCCESS`-стадию в ложный `FAILED`, но сохраняет свой текст как fallback для капсулы `errorSummary` на `UNSTABLE`/`FAILED`/`ABORTED`-стадиях, если у `WarningAction` не задан `message` (при этом `SUCCESS`-стадия остаётся без капсулы ошибки). В `subway-renderer.js` (`renderTrunkSegment`) жёлтая линия после `UNSTABLE`-стадии (`var(--jfs-warn)`) имеет приоритет над последующим `SKIPPED`; добавлен тест `caughtErrorInUnstableStageDoesNotMarkStageFailed` в `StageTreeExtractorTest`.
- **Сохранение горизонтального скролла при раскрытии/сворачивании хабов:** в `fleet-dom.js` (`renderCardGraphHtml`) и `fleet-app.js` клик по `[data-hub-id]` (включая дочерние пайплайны со своими стадиями) теперь обновляет `.jfs-graph-wrap` in-place без пересоздания карточки `.jfs-run-card`, удерживая нажатый узел в той же позиции экрана + добавлено `requestAnimationFrame`-восстановление скролла в `reconcileRuns`.
