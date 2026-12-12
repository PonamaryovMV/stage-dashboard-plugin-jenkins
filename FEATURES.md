# FEATURES.md — Возможности Jenkins Fleet Stages Plugin

Полный перечень реализованных возможностей плагина `jenkins-fleet-stages-plugin` (`fleet-stages.hpi`).

## 1. Точки входа и область видимости
- **Дашборд папки (`AbstractFolder`):** добавляет раздел **Fleet Stages** (`/job/<Folder>/fleet-stages/`) через `FleetStagesFolderActionFactory` (`TransientActionFactory<AbstractFolder>`) и агрегирует `WorkflowRun` по всем вложенным подпапкам `ФП / АПП`.
- **Глобальный дашборд (`RootAction`):** добавляет пункт **Fleet Stages** (`/fleet-stages/`) в главное меню Jenkins по всем доступным корневым папкам.
- **Страница пайплайна (`WorkflowJob`, FR-15):** добавляет вкладку **Fleet Stages** и встроенную панель `jobMain.jelly` через `FleetStagesJobActionFactory`, управляемые настройкой `enableJobPageView` в **Manage Jenkins → System** (`FleetStagesConfiguration`).

## 2. Визуализация Subway SVG
- **Основная магистраль и статусы:** горизонтальная линия `4px` (`Y_MAIN`), динамический шаг без наложения подписей (`stageLabelSpan`, `82–148px`), названия стадий сверху в цвете статуса, длительность под узлом в табличном моноширинном шрифте и компактные капсулы `errorSummary`.
- **Набор иконок C и пользовательский маппинг (FR-11):** `StageIconMatcher` и `icon-pack-c.js` поддерживают 16 встроенных векторных иконок (`git`, `helm`, `argo`, `docker`, `build`, `db`, `artifact`, `vault`, `terraform`, `shield`, `test`, `notify`, `approve`, `perf`, `cleanup`, `default`) и хабы `sca` / `argo`, а также пользовательские правила `regex=iconKey` в `FleetStagesConfiguration`.
- **Анимация №1 и темы Jenkins:** `jfsDashFlow` (бегущий пунктир по активным рельсам) и `jfsSpinSlow` (вращающееся кольцо активных хабов) с поддержкой `prefers-reduced-motion`. Полная адаптация под светлую и тёмную темы Jenkins Design Library (включая кнопки тулбара/карточек в Jenkins `2.580.2` Dark Theme и фокус `:focus-visible` без белой рамки при клике мышью).
- **Симметричные параллельные ветки (Вариант 1):** `StageTreeExtractor` / `StageNodeSupport` и `ParallelBranchDto` группируют ветки `parallel { ... }` в `parallelBranches[]`; `subway-renderer.js` и `subway-geometry.js` разводят их симметрично выше и ниже `Y_MAIN` (`±50px` для 2 веток, шаг `78px` для 3+) с дугами `A 22 22`.
- **Выделенный Sub-Deck для дочерних `build job` (Option C):** `DownstreamStageAssembler` и `DownstreamSupport` связывают дочерние запуски через `DownstreamBuildAction` (`getEnclosingBlocks()`) и fallback по `Cause.UpstreamCause` (глубина `DEFAULT_MAX_DEPTH = 2`, максимум `HARD_MAX_DEPTH = 3`, до `10` джоб на стадию + `overflowCount`), а UI рисует локальный бункер **`DOWNSTREAM · <Stage>`** со ссылками `↳ <job> #<build> ↗`.
- **Карточки заметок над стадиями (FR-21):** pipeline-шаг `FleetNoteStep` (`fleetNote(text, title, tone)`) сохраняет `FleetStageNoteAction` на `FlowNode` и отображает компактную карточку над узлом стадии в SVG.

## 3. Метаданные, очередь и управление запусками
- **Сборки в очереди (FR-16):** `QueueRunCollector` и `FleetRunIndex#getQueuedRuns` показывают ожидающие `Queue.Item` вверху ленты со статусом `QUEUED`, временем ожидания, `queueId` и причиной `queueWhy`.
- **Агент/нода, Git и причина запуска (FR-13, FR-19):** `RunMetadataExtractor` и `StageTreeExtractor` извлекают ноду исполнения (`WorkspaceAction.getNode()`, нормализовано до `built-in`), `causeSummary` (`UserIdCause`, `UpstreamCause`, `Timer`, `SCM`), а также `gitBranch` и `gitCommitShort` (через рефлексию `BuildData` и переменные окружения без жёсткой зависимости от git-плагина).
- **Управление из UI (FR-20):** кнопки `Abort` (доступна при `Item.CANCEL`) и `Rebuild` (с сохранением `ParametersAction`, при `Item.BUILD`) обращаются к `@POST api/abort` и `@POST api/rebuild` через `fleet-actions.js` с передачей Jenkins CSRF Crumb.

## 4. Диагностика, фильтрация и навигация
- **Встроенный инспектор логов стадии по билду (FR-22):** клик по любому родительскому или дочернему кружку открывает drawer лога (`.jfs-log-drawer` в `fleet-log.js` + `fleet-log-helpers.js`) прямо внутри карточки запуска (`[data-run-uid]`) под Subway-графом:
  - единый синхронизированный скролл шагов и строк лога, общая длительность стадии в шапке, иконки + `data-tip` подсказки на кнопках управления и тулбара;
  - левый таймлайн шагов (`segments[]`: `command`, `detail`, `status`, `durationMillis`) с поиском «Поиск по командам...», кликом для фильтрации по шагу и кнопкой копирования лога отдельной команды (`Скопировать лог команды`);
  - правая консоль с безопасным рендерингом ANSI-цветов (SGR `30–37`, `90–97`, bold), кликабельными `http(s)://` ссылками, локальным форматом времени `DD.MM.YYYY HH:mm:ss` (`Время` / `Скрыть время`), подсветкой совпадений `<mark>` и счётчиком `↑ / ↓ (N / M)` («Поиск в логе...»), автопереходом к первой ошибке + кнопкой `К ошибке`, режимом `Только ошибки` с контекстом `±3` строк, сворачиванием повторяющихся строк скачивания (`>= 5` строк), кнопками `Весь лог` (`GET api/stage-log?full=true` до 1 МБ), `Скопировать лог` и умным `live-tail` с кнопкой `↓ Новые строки`.
- **Тулбар фильтров и smart polling:** фильтрация по подпапке (`ФП`), статусу (`All`, `Running`, `Failed`, `Unstable`, `Success`), быстрый поиск `/` (`app`, `#build`, `fp`), `Live 5s` / `Pause` / `Refresh` (опрос раз в `5s` при активных сборках, `30s` в покое, автопауза при скрытой вкладке).
- **Массовое управление ветками и масштаб (FR-17, FR-18):** кнопки `Expand All`, `Collapse All`, `Only Failed`; масштабирование `Zoom -`, `100%`, `Zoom +`, `Fit` и перетаскивание графа мышью (`fleet-actions.js`).

## 5. Производительность, безопасность и архитектура
- **O(1)-индексация и двухуровневое кэширование:** `FleetRunIndex` (`FolderRingBuffer` на `300` запусков на папку, асинхронный прогрев при старте и обновление в `O(1)` через `FleetRunListener`) + `GraphCache` (LRU-кэш на 500 завершённых графов с TTL 6 часов + 3-секундный микро-кэш для активных прогонов). На HTTP-запросах никогда не вызывается `Jenkins.getAllItems()` и не читаются файлы логов в `api/runs`.
- **RBAC и CSP/XSS:** строгая проверка `Item.READ` для папок, джоб, логов и дочерних сборок (маскировка `restricted: true` при отсутствии прав); `Item.CANCEL` / `Item.BUILD` + CSRF Crumb для `api/abort` / `api/rebuild`. Нулевой inline JS и нулевые `on*=` атрибуты.
- **ADR-001:** плагин использует только стабильные базовые API Jenkins (`workflow-api`, `workflow-job`, `workflow-cps`, `workflow-support`, `pipeline-graph-analysis`, `pipeline-stage-tags-metadata`, `pipeline-build-step`, `cloudbees-folder`) без зависимости от `pipeline-graph-view`.

## 6. Статус верификации и бэклог Этапа 4
- **Верифицированный релизный артефакт:** `.\build.ps1 package` прошёл **33/33** теста (`InjectedTest` 9, `StageIconMatcherTest` 6, `GraphCacheTest` 5, `StageTreeExtractorTest` 5, `FleetRunIndexTest` 3, `FleetStagesRestApiTest` 1, `DownstreamStageAssemblerTest` 1, `StageLogServiceTest` 1, `FleetStagesJobAndActionsTest` 1, `FleetNoteStepTest` 1; 0 падений, 0 ошибок, 0 пропущенных) и собрал `target/fleet-stages.hpi` (**118,741 байт**, ADR-001 и CSP/XSS проверены).
- **Планируемый бэклог (Этап 4):**
  - **FR-09:** кластеризация массовых ошибок с баннером-алертом по `(stageName + normalizedError)`.
  - **FR-10:** интеграция с Argo CD REST API (кластеры по точному `env.ENVNAME` + Secret text `StringCredentials` + `env.APPLICATION_NAME_ARGOCD`, визуализация как Inline Tail Extension справа от `Argo Deploy`).
  - **FR-12:** сохраняемые пресеты regex-фильтров в профиле пользователя (`UserProperty`) — **только для дашборда**.
  - **FR-14:** локализация UI Jenkins (`_ru.properties` / English).
  - **FR-21:** кнопка «Свернуть / Скрыть» в шапке блока на странице джобы (`localStorage`) + персональная настройка «Показывать Fleet Stages на страницах пайплайнов» на вкладке профиля **Appearance** (`UserPropertyCategory.Appearance`).
  - **FR-22:** встроенный инспектор единого лога стадии **прямо под карточкой выбранного билда** (Вариант 3: в шапке — длительность стадии; слева — «метро-линия шагов» с длительностью команд и поиском по командам; справа — единый лог с поиском, кнопкой скрытия таймстампов, «Весь лог», фильтром ошибок, ANSI-цветами, «Скопировать лог» и live-tail).
  - **FR-23:** теги пайплайна `env.TAG_FLEET_SORT_*` (формат `КЛЮЧ: значение`), полностью заменяющие выпадающий список `ALL ФП` в тулбаре.
  - **FR-24:** ограничение доступа к дашборду по группам в `GlobalConfiguration` (переключатель «Доступно всем» + список групп без зависимости от Matrix/Role-Based Strategy).
