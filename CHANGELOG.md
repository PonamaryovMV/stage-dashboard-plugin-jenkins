# Changelog

Все заметные изменения в `jenkins-fleet-stages-plugin` фиксируются здесь.
Секция `## [Unreleased]` используется как готовый список изменений перед `git push`, PR или публикацией релиза на GitHub.

## [Unreleased]

## [0.3.0] - 2026-12-16

### Fixed
- **Поллинг при `hideQueued=true` (`FleetStagesRestApi`):** убрано условие `hideQueued ||` в проверке `sinceRev` (`HTTP 304 Not Modified`), чтобы при наличии элементов в очереди Jenkins дашборд не пропускал переход запуска из очереди в `RUNNING`.

### Added
- **Переопределение Git-ветки и коммита (`FLEET_GIT_BRANCH` / `FLEET_GIT_COMMIT`) (#50):** в `RunMetadataExtractor` добавлена поддержка переменных окружения и параметров сборки `FLEET_GIT_BRANCH` и `FLEET_GIT_COMMIT` с приоритетом выше `BuildData` и `GIT_BRANCH`/`BRANCH_NAME`/`GIT_COMMIT` (с нормализацией `origin/` и укорачиванием SHA до 7 символов); добавлен тест `overridesGitBranchAndCommitViaFleetEnvVarsAndParams` в `TagsAndPresetsTest`.
- **Фильтр «По 1 на джобу» (`latestPerJob`) (#8):** добавлена кнопка `По 1 на джобу` в тулбар (`fleet-dom.js`, `fleet-app.js`, `fleet-actions.js`, `Messages*.properties`, `FleetStagesRestApi`, `FleetRunIndex`), показывающая по одному последнему билду каждой джобы с синхронизацией `?latest=1` в URL.
- **Отображение `Post Actions` на графе:** в `StageNodeSupport` (`isPostStage`, `isSyntheticStage`) и `StageTreeExtractor` (`classifyStageNode`, `filterEmptyPostStages`) блок `Declarative: Post Actions` (`SyntheticStage.getPost()`) больше не отбрасывается как синтетический и выводится в конце графа под именем `"Post Actions"` (при условии, что внутри реально выполнялись шаги, были ошибки или ветки; кликабелен для просмотра логов и downstream).
- **Нейтральные терминальные узлы `Start` и `End` и сведение веток:** в `icon-pack-c.js` (`renderTerminalNode`) и `subway-renderer.js` (`renderSubwaySvg`, `renderNeutralRail`) добавлены нейтральные узлы `Start` и `End` в начале и конце пайплайна, а для последнего `parallel`/`downstream`-хаба теперь всегда рисуется сведение веток к `joinX` перед `End`.

### Changed
- **O(1)-индекс `UpstreamCause` и быстрый старт/выборка `FleetRunIndex`:** заменён глобальный $O(N \times M)$ fallback в `DownstreamStageAssembler` на O(1)-индекс `downstreamByUpstream` в `FleetRunIndex` и пропущено клонирование `cloneStages()` при отсутствии downstream; глобальный `warmupSync()` переведён на потоковый `RunRef` через `job.getLastBuild()`, добавлены per-folder блокировки `folderWarmupLocks`, сортировка `RunRef` до чтения билдов с диска, кэш `Item.READ` на запрос, динамический `maxRunsPerFolder` в `FolderRingBuffer`, а также `GraphCache` увеличен с 500 до 3000 записей.
- **Лёгкие live-обновления через `sinceRev` (`HTTP 304`) вместо блокирующего SSE:** UI (`fleet-app.js`, `FleetStagesRestApi`, `FleetEventBus`, `FleetRunsResponse`) переведён на опрос `GET api/runs?sinceRev=N` (`HTTP 304 Not Modified` при отсутствии изменений, остановка опроса на завершённом `runPage`, `includeI18n=false` после первой загрузки) без удержания 6 HTTP/1.1-сокетов браузера и потоков Jetty.
- **Async Stale-While-Revalidate и Circuit Breaker для Argo CD (#21):** `ArgoCdService` переведён на 4-поточный `REFRESH_EXECUTOR`, single-flight дедупликацию с таймаутом `1.5s` на холодный промах, 30-секундный Circuit Breaker, ограниченный 500-записями LRU-кэш и строгий лимит `MAX_CHILD_APPS = 20`.
- **Оптимизации CPU, диска, памяти и рендера:** убраны дублирующий `getEnvironment()` (`RunMetadataExtractor`), парсинг `changelog.xml` (`StageTreeExtractor`) и лишние `hasPermission()` в `TransientActionFactory`; добавлены защита от `ReDoS` (`BoundedCharSequence` в `QueueRunCollector`), кэш regex в `StageIconMatcher` и словарей в `FleetI18nService`, обратный обход логов в пределах бюджета байт (`StageLogService`), ранняя фильтрация тегов (`FleetStagesRestApi`), `content-visibility: auto` (`fleet-stages.css`) и батч-обновление масштаба (`applyZoom` в `fleet-actions.js`).
- **Прямая отрисовка одиночной ветки `parallel`:** в `subway-geometry.js` (`stackTrackOffsets`, `parallelOffsets`) единственная ветка `parallel` теперь рендерится по прямой на основной линии `yMain` (`dy = 0`), без изгиба вниз и пунктирной заглушки — аналогично одиночному `downstream`.

### Fixed
- **Утечка потоков при вытеснении SSE-подписчиков и порядок фильтрации `latestPerJob`:** в `FleetEventBus` добавлен poison-pill `CLOSE` для закрытия вытесненных подписчиков; в `FleetRunIndex` вызов `seenJobs.add()` перенесён после проверки фильтра статуса/поиска (чтобы сервис не пропадал при сочетании `По 1 на джобу` + фильтр статуса); в `FleetStagesRestApi` исправлена привязка `includeI18n` со Stapler `Boolean` на `String`.
- **Статус, цвет линии и текст причины для стадий с перехваченной ошибкой (`try/catch`, `catchError`):** в `StageNodeSupport` (`isErrorCaughtBeforeStage`, `caughtErrorSummary` / `resolveErrorSummary`) и `StageTreeExtractor` перехваченный внутри стадии `ErrorAction` больше не переводит `UNSTABLE`/`SUCCESS`-стадию в ложный `FAILED`, но сохраняет свой текст как fallback для капсулы `errorSummary` на `UNSTABLE`/`FAILED`/`ABORTED`-стадиях, если у `WarningAction` не задан `message` (при этом `SUCCESS`-стадия остаётся без капсулы ошибки). В `subway-renderer.js` (`renderTrunkSegment`) жёлтая линия после `UNSTABLE`-стадии (`var(--jfs-warn)`) имеет приоритет над последующим `SKIPPED`; добавлен тест `caughtErrorInUnstableStageDoesNotMarkStageFailed` в `StageTreeExtractorTest`.
- **Сохранение горизонтального скролла при раскрытии/сворачивании хабов:** в `fleet-dom.js` (`renderCardGraphHtml`) и `fleet-app.js` клик по `[data-hub-id]` (включая дочерние пайплайны со своими стадиями) теперь обновляет `.jfs-graph-wrap` in-place без пересоздания карточки `.jfs-run-card`, удерживая нажатый узел в той же позиции экрана + добавлено `requestAnimationFrame`-восстановление скролла в `reconcileRuns`.
- **Высота поля поиска тега в поповере фильтра тегов:** в `fleet-stages.css` правило `.jfs-search` (`flex: 1 1 200px`) перенесено выше `.jfs-tag-search`, чтобы оно не перекрывало `flex: none; height: 26px` в вертикальном flex-контейнере `.jfs-tag-popover` и не растягивало поле «Поиск тега...» до 200px по высоте.


## [0.3.0-rc3] - 2026-12-14

### Fixed
- **Сохранение позиции горизонтального скролла при клике на стадию и live-обновлениях:** в `fleet-actions.js`, `fleet-app.js` и `fleet-log.js` предотвращён фокус-скачок SVG при клике на стадию/хаб, добавлено сохранение `scrollLeft`/`scrollTop` в `reconcileRuns()` и изолированный скролл внутри контейнера лога (`scrollInsideUnified`). Пересобран и опубликован pre-release `RC-0.3.0 (0.3.0-rc3)` (`target/fleet-stages.hpi`).

## [0.3.0-rc2] - 2026-12-14

### Added
- **Глобальное отключение блока «Массовые сбои» (FR-09):** добавлена настройка `enableFailureClustering` (по умолчанию `true`) в `FleetStagesConfiguration.java`, чекбокс `Enable Mass Failure Clustering Banner` в `config.jelly` и парная справка EN/RU (`help-enableFailureClustering.html`, `help-enableFailureClustering_ru.html`). При отключении `FleetStagesRestApi#doRuns()` пропускает расчёт `FailureClusterDetector.detect(runs)` и возвращает `clusters: []`, скрывая `.jfs-cluster-banner` на всех дашбордах. Добавлен интеграционный тест `failureClusteringCanBeDisabledInGlobalConfig` в `FleetStagesRestApiTest.java`.

### Changed
- **Подготовка и публикация `RC-0.3.0 (0.3.0-rc2)`:** обновлена версия в `pom.xml`, синхронизированы `CONTEXT.md`, `FEATURES.md`, `README.md`, пересобран и опубликован ассет `target/fleet-stages.hpi` в GitHub Release `RC-0.3.0`.
