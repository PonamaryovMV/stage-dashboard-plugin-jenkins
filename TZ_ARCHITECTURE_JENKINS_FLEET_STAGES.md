# Техническое задание и Архитектура: Jenkins Fleet Stages Plugin

> [!NOTE]
> Документ подготовлен как самодостаточный источник правды (Single Source of Truth) для переноса в новый репозиторий и последующей разработки Jenkins-плагина (`.hpi`).

---

## 1. Паспорт проекта и бизнес-контекст

### 1.1. Исходная проблема
В текущей инфраструктуре Jenkins используется организационная иерархия:
`АС (Автоматизированная система) → ФП (Функциональная подсистема) → АПП (Прикладное приложение) → Pipelines`.

На текущий момент джобы в папках `ФП / АПП` работают как тонкие обёртки, вызывающие единый централизованный пайплайн через `build job`. Это создаёт две критичные проблемы:
1. **Лишний расход экзекьюторов:** каждый запущенный пайп-обёртка удерживает flyweight-экзекьютор в ожидании дочернего центрального пайплайна.
2. **Непрозрачность для продуктовых команд:** в своей папке `АПП` команда не видит стадий и прогресса — только факт триггера центральной джобы.

При этом центральный пайплайн давал важное преимущество: на его странице **Pipeline Graph View (`Stages >`)** в одном окне были видны все прогоны, все стадии и массовые сбои.

### 1.2. Цель проекта
Обеспечить комфортный переезд пайплайнов на **Jenkins Shared Library** внутрь папок `АПП` без потери «единого окна» наблюдения:
- Создать легковесный плагин-компаньон **`jenkins-fleet-stages-plugin`** (`.hpi`), который собирает запуски со всех вложенных папок `ФП / АПП` в единую живую ленту стадий.
- Реализовать визуализацию **дочерних `build job`** (например, `SCA` → `sca-scanner #9145` или `Argo Deploy` → `argo-deploy #2208`, включая параллельные вызовы) в виде плавных метро-веток с возвратом в основную магистраль — **без внесения изменений в существующие `Jenkinsfile`**.
- Заложить расширяемость для последующей интеграции с **Argo CD API** (статус `Sync/Health`, дерево ресурсов и диагностика подов K8s).

---

## 2. Функциональные требования

### 2.1. Базовый скоуп (MVP / v1.0)
| ID | Требование | Описание |
| :--- | :--- | :--- |
| **FR-01** | Точки входа в Jenkins UI | Добавление пункта меню **Fleet Stages** в левую навигацию папок `AbstractFolder` (уровень `АС` и `ФП`) через `TransientActionFactory<AbstractFolder>`, плюс опциональная глобальная страница (`RootAction`). |
| **FR-02** | Мульти-папочная лента прогонов | Рекурсивный сбор последних `N` запусков (`WorkflowRun`) из всех дочерних папок `ФП / АПП`. Сортировка: активные (`RUNNING`) закреплены сверху, далее по времени старта (новые выше). |
| **FR-03** | Визуализация стадий (Subway Graph) | Отображение горизонтальной линии кружков-стадий (`Checkout`, `getFpData`, `HELM`, `Verify limits`, `Build`, `SCA`, `UnitTest`, `Argo Deploy`) с длительностью и статусом каждого узла. |
| **FR-04** | Автообнаружение downstream `build job` | Автоматическое определение дочерних билдов, запущенных из конкретной стадии (в т.ч. 2+ параллельных `build job` внутри одной стадии), и отрисовка их собственных стадий (глубина до 2 уровней). |
| **FR-05** | Сворачивание / раскрытие веток | Клик по хаб-узлу (`SCA`, `Argo Deploy`) сворачивает или раскрывает его метро-ветки. По умолчанию раскрываются ветки с ошибками (`FAILED`, `UNSTABLE`) и идущие прямо сейчас (`RUNNING`). |
| **FR-06** | Диагностика проблемного узла | На упавшей/нестабильной/активной стадии явно подсвечивается имя стадии, отображается компактный тег причины под кружком (из `ErrorAction` / `WarningAction`), а по клику лениво подгружается фрагмент лога именно этой стадии. |
| **FR-07** | Фильтрация и поиск | Фильтры над лентой: по подсистеме (`ФП`), статусу (`All`, `Running`, `Failed`, `Unstable`, `Success`), версии Shared Library (при наличии), и быстрый текстовый поиск (`/` — по `АПП`, `#build`, `ФП`). |
| **FR-08** | Live-обновление | Фоновый polling раз в 5 секунд при наличии активных (`RUNNING`) прогонов + ручная кнопка `Pause / Resume` и `Refresh`. |

### 2.2. Развитие (Фаза 2 / v1.5–v2.0)
| ID | Требование | Описание |
| :--- | :--- | :--- |
| **FR-09** | Детектор массовых ошибок | Автоматическая кластеризация упавших `АПП` по ключу `(stageName + normalizedError)` с баннером-алертом сверху ленты (например: *«3 АПП упали на стадии SCA: HTTP 504 SonarQube»*). |
| **FR-10** | Интеграция с Argo CD (Variant A Inline Insert & App of Apps, v0.2.0) | В `GlobalConfiguration` задаётся список кластеров Argo CD (точное имя `env.FLEET_ARGOCD_CLUSTER`, URL кластера, Credentials ID типа Secret text `StringCredentials`, опция игнорирования TLS) и глобальный порог скрытия дочерних K8s-ресурсов (`hideArgoChildResourcesOverLimit` / `maxArgoChildResources`, по умолчанию `true` / `50`). Плагин определяет кластер по `env.FLEET_ARGOCD_CLUSTER`, корневые приложения по `env.FLEET_ARGOCD_APP` (одно или через запятую, до 5 root-приложений), опциональный фильтр дочерних приложений в App of Apps (depth 1) по `env.FLEET_ARGOCD_CHILD_APPS` (через запятую) и стадию привязки по `env.FLEET_ARGOCD_STAGE`. Запрос `/api/v1/applications/{name}` (`status.resources[]` для `Synced`/`OutOfSync`) и `/resource-tree` выполняется только после завершения целевой стадии (или всего билда при отсутствии Argo-стадии); дерево встраивается в магистраль (Variant A Inline Insert) с отображением `Synced`/`OutOfSync` + `Healthy`/`Degraded` на рабочих ресурсах и `Synced`/`OutOfSync` на `ConfigMap`/`Secret`/`Namespace`. |
| **FR-11** | Расширенный набор иконок и маппинг | Расширение Набора C новыми векторными иконками по имени стадии (Docker, K8s/Helm, DB/Migration, Artifact/Nexus, Vault/Secrets, Terraform/Infra, Notify/Slack, Approve/Input, Load/Perf, Cleanup и др.) + конфигурация regex-правил «имя стадии → иконка» в `GlobalConfiguration`. |
| **FR-12** | Пользовательские сохранённые фильтры (Regex-пресеты) | **Только для дашборда** (папки и глобальный `/fleet-stages/`, не на странице отдельной джобы): создание, сохранение и переключение именованных regex-фильтров (по `jobFullName` / `app` / `fp`), хранимых в профиле пользователя (`UserProperty`). |
| **FR-13** | Отображение ноды (агента) запуска | Извлечение и отображение имени ноды/агента Jenkins (например, `built-in`, `k8s-agent-12`), на которой выполнялся пайплайн (или конкретная стадия), в метаданных карточки прогона и тултипах. |
| **FR-14** | Локализация под язык Jenkins (i18n) | Поддержка `ResourceBundle` (`_ru.properties` + default English) для `config.jelly`, `index.jelly` и передача локализованных строк в JS-интерфейс в соответствии с выбранным языком Jenkins. |
| **FR-15** | Отображение на странице пайплайна (`WorkflowJob`) | Опциональное (включаемое в `GlobalConfiguration`) отображение ленты стадий на уровне конкретной джобы `WorkflowJob` (через `TransientActionFactory<WorkflowJob>` / `jobMain.jelly`, по аналогии с `Pipeline Graph View`). |
| **FR-16** | Отображение прогонов в очереди (`Queue`) | Пока родительский или дочерний билд ждёт экзекьютор, показывать статус `Queued <время>` с причиной ожидания (`Queue.Item.getWhy()`). |
| **FR-17** | Массовое управление ветками (`Expand/Collapse All`, `Only Failed`) | Кнопки в тулбаре для быстрого раскрытия/сворачивания всех `parallel` и `Sub-Deck` блоков или показа только проблемных веток. |
| **FR-18** | Масштабирование графа (`Zoom / Pan` + `Fit to width`) | Масштабирование и панорамирование SVG-графа с кнопкой `Fit to width` для широких пайплайнов на 15+ стадий без горизонтального скролла. |
| **FR-19** | Git-контекст и триггер запуска | Отображение в карточке прогона кто/что запустило билд (`Cause`: пользователь, webhook/MR, cron, upstream), ветки/тега и короткого commit SHA. |
| **FR-20** | Кнопки `Остановить`, `Rebuild` и `Replay` | Остановка активного/ожидающего билда (`Остановить`, нейтральная кнопка с hover-подсветкой, `@POST api/abort` + `Item.CANCEL`), 1-click перезапуск (`Rebuild`, `@POST api/rebuild` + `ReplayAction.run2(...)` с fallback на `scheduleBuild2` + `Item.BUILD`) и ссылка `Replay` на `<buildUrl>replay/` в Jenkins, защищённые Jenkins CSRF Crumb. |
| **FR-21** | Персональное скрытие блока на странице пайплайна | Кнопка «Свернуть / Скрыть» прямо в шапке блока на странице джобы (`jobMain.jelly`, сохранение в `localStorage`) + общая персональная настройка «Показывать Fleet Stages на страницах пайплайнов» на вкладке профиля **Appearance** (`UserProperty` с `UserPropertyCategory.Appearance`) для синхронизации между браузерами. |
| **FR-22** | Встроенный инспектор единого лога под билдом (Вариант 3) | По клику на любую стадию открывается встроенная панель лога **прямо под карточкой этого билда**: в шапке — общая длительность стадии, кнопки `К ошибке` (автоскролл к первой ошибке при открытии `FAILED`/`UNSTABLE`), `Время / Скрыть время` (парсинг ISO-префиксов в локальный формат `DD.MM.YYYY HH:mm:ss`), `↓ Новые строки` (умная пауза автоскролла при прокрутке вверх), «Весь лог» (`full=true` до 1 МБ), фильтр «Только ошибки» (с контекстом `±3` строк и разделителем `···`), «Скопировать лог»; слева — синхронизированная по скроллу «метро-линия шагов» с длительностью, посимвольным поиском по командам и кнопкой копирования шага; справа — единый лог с поиском по логу (`<mark>` подсветкой и навигацией `↑ / ↓ (N / M)`), кликабельными `http(s)://`-ссылками, сворачиванием повторяющегося шума скачивания (`>= 5` строк), ANSI-цветами, live-tail при `RUNNING` и SVG-иконками + `data-tip` тултипами на кнопках. |
| **FR-23** | Теги из `env.FLEET_TAG_*` вместо фильтра `ALL ФП` | Извлечение переменных окружения `env.FLEET_TAG_<имя>` как пары `имя: значение` (например, `TEAM: payments`) и полная замена выпадающего списка `ALL ФП` в тулбаре на фильтр по тегам. |
| **FR-24** | Ограничение доступа по группам без сторонних плагинов | В `GlobalConfiguration` — переключатель «Доступно всем (с правом `Item.READ`)» (по умолчанию включён) + список разрешённых групп/пользователей через стандартный `Authentication.getAuthorities()` без зависимости от Matrix/Role-Based Strategy. |
| **FR-25** | Синхронизация фильтров в URL | Сохранение активных фильтров в адресной строке браузера (`?tag=...&status=...&q=...`) для прямой ссылки на отфильтрованный срез дашборда. |
| **FR-26** | Переключатель `Subway ↔ Timeline (Gantt)` *(low priority)* | Тоггл-переключатель в левой колонке карточки конкретного билда между Subway-графом и временной шкалой (Gantt, по макету `timeline_gantt_preview.html`) — без массового переключения всей ленты. |
| **FR-27** | Server-Sent Events (`SSE`) вместо polling раз в 5с | Мгновенное push-обновление стадий при событиях `FlowNode` по `SSE` и снижение нагрузки на контроллер при десятках открытых вкладок (с fallback на polling). |
| **FR-28** | Компактная плотность + `TV / Kiosk Mode` *(только для дашборда)* | Переключатель плотности (`Comfortable / Compact`) и полноэкранный `TV / Kiosk Mode` со скрытием хрома Jenkins для вывода 30–40 АПП на настенный экран дежурных (только на дашборде папок и `/fleet-stages/`). |
| **FR-21** | Заметки из пайплайна (`fleetNote`) | Pipeline Step `fleetNote` (`text`, `title`, `tone`: `info \| ok \| warn \| error`) прикрепляет `FleetStageNoteAction` прямо к `FlowNode` текущей стадии (без чтения логов) и рисует верхнюю карточку-выноску над узлом в Subway SVG. |
| **FR-22** | Синхронизация фильтров в URL | Двусторонняя синхронизация состояния фильтров (`?fp=...&status=...&q=...&hub=...`) через `history.replaceState` и чтение query-параметров при открытии, чтобы прямой ссылкой делиться с коллегой. |
| **FR-23** | Переключатель `Subway ↔ Timeline (Gantt)` | Переключение режима отображения карточки запуска между графом Subway и временной шкалой (Gantt) на тех же данных, чтобы сразу видеть длительность и критический путь параллельных и downstream-веток. |

---

## 3. Утверждённая спецификация UI / UX (Target Visual Spec)

Визуальная концепция зафиксирована и проверена на интерактивных прототипах.

### 3.1. Геометрия графа — Subway Graph (v4)
- **Основная магистраль:** равномерная горизонтальная линия толщиной `4px`, проходящая по оси `Y_MAIN = 56px`.
- **Плавные дуги ответвления и слияния (как в GitLab Flow):**
  - Вместо искажённых S-кривых используются **строгие четверть-окружности SVG (`A 24 24`)** с радиусом `R = 24px` + прямые вертикальные участки рельсов (`3.5px`).
  - Ветка плавно уходит вниз от правого края хаб-узла (`SCA`), бежит горизонтально через стадии дочернего `build job`, и плавно возвращается вверх в основную магистраль перед следующей стадией (`UnitTest`).
  - На прямых вертикальных участках рельсов строго по центру размещаются двойные шевроны направления (`⌄⌄` на спуске, `⌃⌃` на возврате в магистраль), на горизонтальных переходах — `»`.
- **Параллельные downstream-ветки:** при наличии нескольких `build job` в одной стадии (`sca-api #9145` и `sca-consumer #9146`) они делят общую вертикальную направляющую с шагом по вертикали `ΔY = 84px`.
- **Сетка без коллизий:** фиксированный шаг между центрами кружков `74–80px` гарантирует читаемость полных названий стадий без наложения подписей.
- **Индикация проблемного узла:**
  - Полное название стадии сверху (жирным в цвете статуса: `--error`, `--warning`, `--primary`).
  - Кружок статуса с мягким внешним ореолом (`fill-opacity: 0.16`).
  - Длительность снизу (`monospace`, `tabular-nums`).
  - Компактная капсула-тег причины прямо под временем (`HTTP 504 · Sonar`, `Coverage 76%`, `2/3 Ready`).

### 3.2. Набор иконок — Набор C (Смысловые K8s / CI)
Все иконки — чистые векторные inline SVG (консистентная толщина штриха `1.6px–2.1px`, **никаких эмодзи**). Статус всегда дублируется и цветом, и формой/глифом (доступность WCAG).

| Паттерн имени стадии (regex, case-insensitive) | Тип узла | Векторная иконка |
| :--- | :--- | :--- |
| `checkout\|git\|clone\|scm` | Обычный (`r=11.5`) | Ветка Git (branch glyph) |
| `helm\|chart\|k8s\|manifest` | Обычный (`r=11.5`) | Штурвал Helm |
| `build\|compile\|docker\|image\|package` | Обычный (`r=11.5`) | Контейнер / изометрический куб |
| `verify\|lint\|depcheck\|sonar\|sec` | Обычный (`r=11.5`) | Щит безопасности |
| `test\|unit\|qa\|e2e` | Обычный (`r=11.5`) | Галочка / пробирка |
| `sca\|security` *(если есть downstream)* | **Hub (`r=18`)** | Залитый хаб со **Щитом** + внешнее кольцо статуса + угловой бейдж (`!` / `✕` / число джоб) |
| `argo\|deploy\|rollout\|release` *(если есть downstream)* | **Hub (`r=18`)** | Хаб с **изометрическим кубом K8s/Argo** + внешнее вращающееся/статусное кольцо |
| Любая упавшая / нестабильная стадия | Акцентная | Приоритетный глиф `✕` (fail) или `!` (warn) + подсветка ореолом |

### 3.3. Анимация — Вариант №1 (Бегущий пунктир + вращение)
- **Активный рельс (`RUNNING`):** `stroke-dasharray: 7 5`, плавное смещение `stroke-dashoffset` (`dashFlow 0.85s linear infinite`).
- **Активный узел / хаб:** вращающаяся внешняя пунктирная дуга (`spinSlow 1.5s linear infinite`, `transform-box: fill-box`).
- **Доступность:** при `@media (prefers-reduced-motion: reduce)` все анимации отключаются автоматически.

### 3.4. Трёхуровневые токены и совместимость с темами Jenkins
Компонентные CSS-переменные плагина (`.jfs-root`) маппятся на стандартные CSS-переменные Jenkins Design Library (поддержка Light и Dark Mode «из коробки»):
- Поверхности: `--jfs-bg: var(--background)`, `--jfs-card: var(--card-background)`, `--jfs-border: var(--card-border-color)`.
- Текст: `--jfs-fg: var(--text-color)`, `--jfs-muted: var(--text-color-secondary)`.
- Статусы: `--jfs-ok: var(--success-color)`, `--jfs-warn: var(--warning-color)`, `--jfs-err: var(--error-color)`, `--jfs-primary: var(--accent-color)`.

---

## 4. Техническая архитектура

### 4.1. ADR-001: Выбор базового стека (совместимость vs скорость)
> [!IMPORTANT]
> **Принятое решение:** плагин строится как **полностью автономный** поверх **стабильных базовых API-плагинов Jenkins** (`workflow-api`, `pipeline-graph-analysis`, `pipeline-stage-tags-metadata`, `pipeline-build-step`, `cloudbees-folder`) — **БЕЗ runtime-зависимости от `pipeline-graph-view` в `pom.xml`**.

**Обоснование решения:**
- `pipeline-graph-view` — это UI-плагин, чьи внутренние Java-классы (`PipelineGraphApi`, `treescanner`) активно рефакторятся и не гарантируют обратной совместимости. Runtime-зависимость от него несёт высокий риск `NoSuchMethodError` при плановом обновлении плагинов в Jenkins.
- Базовые API-плагины (`pipeline-graph-analysis`, `workflow-api`, `pipeline-stage-tags-metadata`) держат обратную совместимость годами — именно на них работают и сам `pipeline-graph-view`, и Stage View, и Blue Ocean.
- **Что заимствуем из `pipeline-graph-view` как проверенный референс (без привязки в `pom.xml`):**
  1. Правила фильтрации служебных/синтетических узлов (`Declarative: Checkout SCM`, `Declarative: Post Actions`, скрытые обёртки) и извлечения параллельных веток (`ThreadNameAction`).
  2. Матрицу приоритетов статусов (`FAILED > ABORTED > UNSTABLE > IN_PROGRESS > PAUSED_PENDING_INPUT > SKIPPED > SUCCESS`).
  3. Подход к нативному темингу через CSS-токены Jenkins Design Library (полная совместимость Light/Dark Mode).
  4. Подход к привязке дочерних билдов через `DownstreamBuildAction` (как в PR #1528 / Issue #1310).

### 4.2. Диаграмма компонентов системы

```mermaid
flowchart TB
    subgraph JenkinsCore["Jenkins Core & Stable API Plugins"]
        Folders["cloudbees-folder (AbstractFolder: АС / ФП / АПП)"]
        WF["workflow-api & workflow-job (WorkflowRun / FlowExecution)"]
        PGA["pipeline-graph-analysis (ForkScanner / StatusAndTiming)"]
        PSTM["pipeline-stage-tags-metadata (StageStatus / WarningAction)"]
        PBS["pipeline-build-step (DownstreamBuildAction)"]
    end

    subgraph FleetPlugin["jenkins-fleet-stages-plugin (.hpi)"]
        Listener["FleetRunListener (RunListener O1 updates)"]
        Index["FleetRunIndex (RingBuffer + Async Warmup)"]
        Cache["GraphCache (LRU Completed + 3s Micro-Cache Active)"]
        Extractor["StageTreeExtractor (Own ForkScanner Visitor)"]
        Assembler["DownstreamStageAssembler (Parent + Child Joiner)"]
        Action["FleetStagesFolderAction (TransientActionFactory)"]
        Rest["FleetStagesRestApi (Stapler JSON Endpoints)"]
        UI["Jelly Shell + Vanilla ES6 SVG Subway Renderer"]
    end

    WF -->|"onStarted / onCompleted / onDeleted"| Listener
    Listener --> Index
    Folders --> Action
    Action --> UI
    UI -->|"GET api/runs (smart polling)"| Rest
    UI -->|"GET api/stage-log (lazy on click)"| Rest
    Rest -->|"RBAC check (Item.READ)"| Index
    Rest --> Cache
    Cache -->|"cache miss / active TTL"| Assembler
    Assembler --> Extractor
    Extractor --> PGA
    Extractor --> PSTM
    Assembler --> PBS
```

### 4.3. Алгоритм извлечения стадий и связывания Downstream `build job`
Это ядро бэкенда (~250 строк чистого, полностью контролируемого Java-кода):

1. **Извлечение стадий (`StageTreeExtractor`):**
   - Используем стабильный `ForkScanner` (из `pipeline-graph-analysis`) по `run.getExecution().getCurrentHeads()`.
   - Находим узлы стадий (`BlockStartNode` с `LabelAction`, исключая технические обёртки без `StageAction` / с `ThreadNameAction` обрабатываем как параллельные ветки).
   - Вычисляем длительность через `TimingAction` (`endTime - startTime`, для активной стадии `now - startTime`).
   - Вычисляем статус по приоритетам: не перехваченный на выходе стадии `ErrorAction` → `FAILED` (или `ABORTED`), `WarningAction` → `UNSTABLE` (ошибки, перехваченные внутри `try/catch`, `catchError`, `warnError`, не переводят завершённую стадию в `FAILED`), `TagsAction` (`StageStatus.getSkippedForConditional()` / `getSkippedForFailure()`) → `SKIPPED`, отсутствие парного `BlockEndNode` при `run.isBuilding()` → `RUNNING`, иначе `SUCCESS`.
   - Извлекаем короткую причину (`errorSummary`, до 120 символов) строго из `ErrorAction.getError().getMessage()` или `WarningAction.getMessage()` — **без чтения файлов логов** (для `UNSTABLE`/`FAILED`/`ABORTED`-стадии без текста в `WarningAction`, например `catchError` без `message`, используется fallback на текст перехваченного `ErrorAction`; для `SUCCESS`-стадии перехваченная ошибка не показывается).
2. **Поиск дочерних `build job` (`DownstreamStageAssembler`):**
   - Читаем с родительского билда экшен **`DownstreamBuildAction`** (`run.getAction(DownstreamBuildAction.class)`). В каждом `DownstreamBuild` есть `flowNodeId`, `jobFullName`, `buildNumber`.
   - Находим `FlowNode` по `flowNodeId` через `run.getExecution().getNode(flowNodeId)`, поднимаемся по `node.getEnclosingBlocks()` до первого `BlockStartNode` с `LabelAction` — его `id` точно совпадает с `nodeId` родительской стадии (`SCA`, `Argo Deploy`)!
   - Если `DownstreamBuildAction` пуст (нестандартный триггер), делаем легковесный fallback-поиск по `Cause.UpstreamCause` среди последних запусков в `FleetRunIndex`.
3. **Рекурсивный разбор дочернего билда с защитами:**
   - Резолвим дочерний `WorkflowRun` через `Jenkins.get().getItemByFullName(jobFullName, Job.class)`.
   - **RBAC-изоляция:** `if (!childJob.hasPermission(Item.READ))` → возвращаем заглушку `{ restricted: true }` без имени джобы и стадий.
   - **Защита от циклов и перегрузки:** `Set<String> visitedRuns`, `maxDepth = 2` (жёсткий потолок `3`), `maxDownstreamPerStage = 10` (если запущено >10 дочерних джоб, отдаём первые 10 + поле `overflowCount`).
   - Прогоняем дочерний `WorkflowRun` через тот же `StageTreeExtractor` (также через `GraphCache`!) и прикрепляем в `downstream[]` родительской стадии.

### 4.4. Последовательность загрузки данных (Sequence)

```mermaid
sequenceDiagram
    participant Browser as "Browser (Subway SVG UI)"
    participant Action as "FleetStagesRestApi (Stapler)"
    participant Index as "FleetRunIndex & GraphCache"
    participant Assembler as "DownstreamStageAssembler"
    participant Extractor as "StageTreeExtractor (ForkScanner)"

    Browser->>Action: GET api/runs?fp=ALL&limit=25
    Action->>Index: getRecentRuns(folder, limit)
    Index-->>Action: List<RunRef> (filtered by Item.READ)
    loop For each run
        alt Completed run in LRU cache OR Active run in 3s micro-cache
            Index-->>Action: Cached RunGraphDto
        else Cache miss
            Action->>Assembler: buildGraph(run, depth=0)
            Assembler->>Extractor: extractStages(run)
            Extractor-->>Assembler: Stages + Timings + ErrorSummary
            Assembler->>Assembler: resolve DownstreamBuildAction -> enclosing stage
            Assembler->>Extractor: extractStages(childRun)
            Extractor-->>Assembler: Child Stages
            Assembler-->>Index: put in GraphCache
            Assembler-->>Action: RunGraphDto
        end
    end
    Action-->>Browser: Lightweight JSON (no console logs)
    Note over Browser: Diff-update SVG Subway (R=24 arcs, Icon Pack C, Anim #1)

    Browser->>Action: Click circle -> GET api/stage-log?job=...&build=...&nodeId=...
    Action->>Action: checkPermission(Item.READ)
    Action-->>Browser: Tail 32KB of stage LogAction
```

---

## 5. Контракт REST / Stapler API

Базовый путь действия на папке: `/job/<АС>/fleet-stages/` (или `/job/<АС>/job/<ФП>/fleet-stages/`).

### 5.1. `GET api/runs`
**Параметры запроса:**
- `fp` (string, optional) — имя дочерней папки `ФП` для фильтрации.
- `status` (string, optional) — `RUNNING | FAILED | UNSTABLE | SUCCESS`.
- `q` (string, optional) — подстрока поиска по `app`, `fp`, `buildNumber`.
- `limit` (int, default `25`, max `100`) — количество запусков.
- `maxDepth` (int, default `2`, max `3`) — глубина раскрытия `build job`.

**Пример JSON-ответа:**
```json
{
  "generatedAt": 1797024800000,
  "hasRunning": true,
  "folders": ["ФП-Платежи", "ФП-Кредиты", "ФП-Отчетность"],
  "runs": [
    {
      "uid": "ФП-Платежи/payments-api#412",
      "fp": "ФП-Платежи",
      "app": "payments-api",
      "jobFullName": "AC-Core/ФП-Платежи/payments-api",
      "jobUrl": "/jenkins/job/AC-Core/job/FP-Payments/job/payments-api/",
      "buildNumber": 412,
      "buildUrl": "/jenkins/job/AC-Core/job/FP-Payments/job/payments-api/412/",
      "status": "UNSTABLE",
      "building": true,
      "startTimeMillis": 1797024420000,
      "durationMillis": 343000,
      "sharedLibVersion": "v2.4",
      "changesCount": 1,
      "stages": [
        {
          "nodeId": "6",
          "name": "Checkout",
          "status": "SUCCESS",
          "durationMillis": 2000,
          "iconHint": "git",
          "errorSummary": null,
          "downstream": []
        },
        {
          "nodeId": "24",
          "name": "SCA (2)",
          "status": "UNSTABLE",
          "durationMillis": 72000,
          "iconHint": "sca",
          "errorSummary": null,
          "downstream": [
            {
              "jobFullName": "shared/sca-scanner",
              "displayName": "sca-api",
              "buildNumber": 9145,
              "buildUrl": "/jenkins/job/shared/job/sca-scanner/9145/",
              "status": "UNSTABLE",
              "durationMillis": 62000,
              "restricted": false,
              "stages": [
                {
                  "nodeId": "18",
                  "name": "Quality Gate",
                  "status": "UNSTABLE",
                  "durationMillis": 10000,
                  "iconHint": "shield",
                  "errorSummary": "Coverage 76% < 80%"
                }
              ]
            }
          ]
        }
      ]
    }
  ]
}
```

### 5.2. `GET api/stage-log`
**Параметры:** `job` (fullName), `build` (int), `nodeId` (string), `maxBytes` (int, default `32768`).
**Ответ:**
```json
{
  "jobFullName": "shared/sca-scanner",
  "buildNumber": 9145,
  "nodeId": "18",
  "stageName": "Quality Gate",
  "truncated": false,
  "lines": [
    "[22:59:52] Checking SonarQube Quality Gate for payments-api...",
    "[22:59:59] WARN: New Code Coverage = 76.4% (threshold 80.0%)"
  ]
}
```

---

## 6. Структура нового репозитория и стек сборки

### 6.1. Технологический стек и сборка в контейнере
- **JDK:** Java 17 (совместимо с Jenkins LTS 2.440+ / 2.479+ и Java 21).
- **Сборка строго в Docker (без локальной установки Java/Maven на хост):**
  - Используется официальный образ `maven:3.9-eclipse-temurin-17` (с монтированием репозитория и локального кэша `~/.m2` через Docker volume `jenkins-plugin-m2` для быстрой пересборки).
  - Команда сборки `.hpi`: `docker run --rm -v "$PWD:/workspace" -v jenkins-plugin-m2:/root/.m2 -w /workspace maven:3.9-eclipse-temurin-17 mvn package`.
  - Готовый артефакт `target/fleet-stages.hpi` деплоится на уже развёрнутый тестовый Jenkins (UI *Manage Jenkins → Plugins → Deploy* или через CLI/volume).
- **Фронтенд:** Vanilla ES6 Modules + SVG + CSS Variables (без тяжёлого React/Webpack пайплайна — сборка `.hpi` занимает секунды, минимум уязвимостей в `node_modules`). При необходимости на Фазе 2 легко мигрируется на Vite/TypeScript.

### 6.2. Дерево файлов проекта
```text
jenkins-fleet-stages-plugin/
├── pom.xml                                       # Зависимости Jenkins BOM, workflow-api, pipeline-graph-analysis, pipeline-stage-tags-metadata, pipeline-build-step, cloudbees-folder
├── README.md
├── CONTEXT.md                                    # Краткий контекст архитектуры для быстрой навигации
├── local-dev/
│   └── casc.yaml                                 # JCasC-конфиг для локального mvn hpi:run с тестовыми папками ФП/АПП и build job
├── src/
│   ├── main/
│   │   ├── java/io/jenkins/plugins/fleetstages/
│   │   │   ├── action/
│   │   │   │   ├── FleetStagesFolderAction.java          # UI-страница внутри папки АС/ФП + Stapler маршруты
│   │   │   │   ├── FleetStagesFolderActionFactory.java   # TransientActionFactory<AbstractFolder>
│   │   │   │   └── FleetStagesRootAction.java            # Опциональный глобальный вход в левом меню Jenkins
│   │   │   ├── api/
│   │   │   │   └── FleetStagesRestApi.java               # doRuns() и doStageLog() с проверкой RBAC
│   │   │   ├── index/
│   │   │   │   ├── FleetRunIndex.java                    # Потокобезопасный RingBuffer последних N запусков + async warmup
│   │   │   │   ├── GraphCache.java                       # Двухуровневый кэш: LRU для завершённых + 3s micro-cache для активных
│   │   │   │   └── FleetRunListener.java                 # @Extension RunListener<WorkflowRun> (O(1) обновление индекса)
│   │   │   ├── service/
│   │   │   │   ├── StageTreeExtractor.java               # Собственный стабильный обходчик на базе ForkScanner (pipeline-graph-analysis)
│   │   │   │   ├── DownstreamStageAssembler.java         # Связка Stage + DownstreamBuildAction (+ fallback UpstreamCause)
│   │   │   │   ├── StageLogService.java                  # Ленивое чтение хвоста LogAction конкретного FlowNode
│   │   │   │   └── StageIconMatcher.java                 # Regex-классификатор стадий -> Набор иконок C
│   │   │   ├── model/
│   │   │   │   ├── FleetRunsResponse.java                # DTO ответа api/runs
│   │   │   │   ├── RunGraphDto.java                      # DTO одного запуска
│   │   │   │   ├── StageNodeDto.java                     # DTO стадии + errorSummary + note + downstream[]
│   │   │   │   ├── FleetStageNoteAction.java             # FlowNode InvisibleAction для заметок fleetNote
│   │   │   │   └── DownstreamRunDto.java                 # DTO дочернего build job
│   │   │   ├── step/
│   │   │   │   └── FleetNoteStep.java                    # Pipeline Step fleetNote(text, title, tone)
│   │   │   └── config/
│   │   │       └── FleetStagesConfiguration.java         # GlobalConfiguration (лимиты, regex иконок, позже Argo CD URL/Creds)
│   │   ├── resources/
│   │   │   └── io/jenkins/plugins/fleetstages/action/FleetStagesFolderAction/
│   │   │       └── index.jelly                           # Страница внутри нативного layout Jenkins (<l:layout>)
│   │   └── webapp/
│   │       ├── css/fleet-stages.css                      # Трёхуровневые токены, анимации dashFlow & spinSlow
│   │       └── js/
│   │           ├── fleet-app.js                          # Состояние, фильтры, smart polling, diff-рендер, инспектор логов
│   │           ├── subway-renderer.js                    # Математический SVG-рендерер (дуги A 24 24, динамический layout)
│   │           └── icon-pack-c.js                        # Векторные SVG-глифы Набора C (Git, Helm, Build, Shield, Argo)
│   └── test/
│       └── java/io/jenkins/plugins/fleetstages/
│           ├── StageTreeExtractorTest.java               # Проверка синтетических стадий, parallel, skipped, unstable, errorSummary
│           ├── DownstreamStageAssemblerTest.java         # JenkinsRule тест: Folder/App -> build job -> проверка привязки к SCA
│           ├── FleetRunIndexTest.java                    # Тест RingBuffer, LRU/micro-cache и обновления через RunListener
│           └── SecurityRbacTest.java                     # Проверка скрытия недоступных папок и restricted downstream
```

### 6.3. Ключевые зависимости `pom.xml` (только стабильные API)
- `org.jenkins-ci.plugins.workflow:workflow-api`, `workflow-job`, `workflow-cps`, `workflow-support` — `WorkflowRun`, `FlowNode`, `BlockStartNode`, `ErrorAction`, `WarningAction`, `LogAction`.
- `org.jenkins-ci.plugins:pipeline-graph-analysis` — `ForkScanner`, `TimingAction`, `StatusAndTiming`.
- `org.jenkins-ci.plugins:pipeline-stage-tags-metadata` — `StageStatus`, `TagsAction` (точное определение `SKIPPED`).
- `org.jenkins-ci.plugins.pipeline:pipeline-build-step` — `DownstreamBuildAction` (привязка `build job` к `flowNodeId`).
- `org.jenkins-ci.plugins:cloudbees-folder` — `AbstractFolder` для `TransientActionFactory`.
- *(Без зависимости от `pipeline-graph-view` — максимальная совместимость при обновлениях Jenkins!)*

---

## 7. Нефункциональные требования (Производительность, Безопасность, Тесты)

### 7.1. Производительность (архитектурные гарантии для 100+ АПП)
- **Ноль обхода дерева папок на HTTP-запросе:** `GET api/runs` никогда не вызывает `Jenkins.getAllItems()` — список берётся за `O(limit)` из потокобезопасного `FleetRunIndex` (кольцевой буфер на последние `300` запусков на корневую папку `АС`), обновляемого за `O(1)` событиями `RunListener`.
- **Неблокирующий холодный старт:** при перезапуске Jenkins `FleetRunIndex` прогревается **асинхронно в фоновом потоке** (не тормозит загрузку контроллера), читая только последние `3` билда каждой джобы.
- **Двухуровневый `GraphCache` (защита от «эффекта толпы»):**
  - *Завершённые билды (`!run.isBuilding()`):* парсятся `StageTreeExtractor` **ровно один раз** и хранятся в ограниченном LRU-кэше (до `500` графов, `expireAfterAccess = 6h`, расход RAM `< 10 MB`).
  - *Активные билды (`run.isBuilding()`):* кэшируются на `3 секунды` (TTL micro-cache) — даже если страницу откроют одновременно 30 инженеров, контроллер Jenkins пересоберёт граф активного билда не чаще 1 раза в 3 секунды.
- **Запрет чтения консольных логов в `api/runs`:** `api/runs` никогда не читает файлы `log` с диска; `errorSummary` берётся из памяти/метаданных `FlowNode`. Полный хвост стадии (макс. `32 KB`) читается лениво через `api/stage-log` только по клику пользователя.
- **Жёсткие лимиты защиты:** `maxDepth = 2` (потолок `3`), `maxDownstreamPerStage = 10` (+ бейдж `+N ещё`), целевое время ответа `api/runs` `< 250 ms`.
- **Лёгкий фронтенд без подёргиваний:** diff-обновление только изменившихся строк (не перерисовывает весь DOM на каждом polling), автоматическая пауза polling при свёрнутой вкладке (`document.hidden === true`) и переход на редкий опрос (`30s`) при `hasRunning === false`.

### 7.2. Безопасность (Jenkins Security Best Practices)
- **Строгий RBAC:** на каждый `Job` (родительский и каждый дочерний `build job`) вызывается `job.hasPermission(Item.READ)`. Для `api/stage-log` дополнительно проверяется `Item.READ` перед чтением `LogAction`.
- **Защита от XSS:** в `subway-renderer.js` и панели логов все пользовательские строки (имена стадий, сообщения об ошибках, строки лога) вставляются через `textContent` / строгое экранирование XML/HTML, а `URL` проверяются на относительный путь.
- **Ограничение рекурсии:** жёсткий предел `maxDepth = 3` и защита от циклических ссылок (`visitedSet`) против DoS.
- **CSRF и HTTP-методы:** все read-only эндпоинты помечены `@GET`, любые будущие мутирующие действия (`Rebuild`, `Argo Sync`) обязаны быть `@POST` с проверкой `Item.BUILD` и Jenkins Crumb.

### 7.3. Стратегия тестирования
1. **Unit-тесты:** `StageIconMatcher`, расчёт нормализованных сигнатур ошибок, обрезка и экранирование логов.
2. **Интеграционные тесты (`JenkinsRule`):**
   - Программное создание иерархии `Folder("AC") → Folder("FP-1") → WorkflowJob("payments-api")` + `WorkflowJob("sca-scanner")`.
   - Запуск реального пайплайна с `stage('SCA') { parallel(api: { build job: 'sca-scanner' }, ...) }`.
   - Проверка, что `DownstreamStageAssembler` привязал `#1` от `sca-scanner` именно к узлу `SCA` и вытащил его внутренние стадии.
   - Проверка RBAC (`MockAuthorizationStrategy`): пользователь без прав на `FP-2` или `sca-scanner` не получает их данные в JSON.
3. **Локальная песочница (`mvn hpi:run`):** JCasC-конфиг автоматически создаёт 3 папки `ФП`, 5 тестовых `АПП` и 2 дочерние джобы (`sca-scanner`, `argo-deploy`) для визуальной отладки в браузере на `http://localhost:8080/jenkins`.

---

## 8. Пошаговая дорожная карта реализации (Roadmap)

### Этап 0 — Инициализация и контейнерная сборка (0.5 дня)
- [ ] Создать новый git-репозиторий, настроить `pom.xml` с Jenkins Plugin Parent + BOM под целевую версию Jenkins.
- [ ] Добавить `Dockerfile.build` / скрипт сборки (`.ps1` / `Makefile`) на базе `maven:3.9-eclipse-temurin-17` с кэш-volume для `/root/.m2` (без установки Java/Maven на хост).
- [ ] Проверить контейнерную сборку (`mvn test` и `mvn package` → `target/fleet-stages.hpi`) и тестовую загрузку `.hpi` на развёрнутый стендовый Jenkins.

### Этап 1 — MVP: Мульти-папочная лента + Subway SVG (1–2 дня)
- [ ] Реализовать `FleetRunIndex` (RingBuffer + async warmup) + `GraphCache` (LRU + 3s micro-cache) + `FleetRunListener`.
- [ ] Реализовать `StageTreeExtractor` на стабильном `ForkScanner` (`pipeline-graph-analysis`) + unit-тесты на синтетические стадии, `parallel`, `SKIPPED`, `UNSTABLE`.
- [ ] Реализовать `FleetStagesFolderAction` + `FleetStagesRestApi#doRuns` с проверкой `Item.READ`.
- [ ] Собрать фронтенд (`index.jelly` + `subway-renderer.js` + `icon-pack-c.js` + `fleet-stages.css`): основная магистраль, Набор иконок C, Анимация №1, адаптация под светлую/тёмную тему Jenkins.
- **Definition of Done:** в локальном Jenkins на папке `АС` открывается вкладка *Fleet Stages* и показывает прогоны из всех вложенных `ФП / АПП`.

### Этап 2 — Downstream `build job` и метро-дуги (1–2 дня)
- [ ] Реализовать `DownstreamStageAssembler`: чтение `DownstreamBuildAction` + подъём по `getEnclosingBlocks()` до родительской стадии + рекурсивный разбор дочерних стадий (`maxDepth = 2`) + RBAC-маскировка `restricted`.
- [ ] Добавить в `subway-renderer.js` динамический расчёт координат и SVG-дуг `A 24 24` (поддержка 1, 2 и более параллельных веток в одной стадии, и нескольких хабов в одной строке).
- [ ] Реализовать сворачивание/раскрытие веток по клику на хаб + авто-раскрытие проблемных и активных веток.
- **Definition of Done:** интеграционный тест `DownstreamStageAssemblerTest` зелёный; в UI из-под `SCA (2)` плавно выходят две параллельные ветки и вливаются обратно перед `UnitTest`.

### Этап 3 — Диагностика, фильтры и live-режим (1 день)
- [ ] Реализовать `StageLogService` + `GET api/stage-log` (ленивое чтение хвоста лога `FlowNode`).
- [ ] Добавить панель просмотра лога по клику на любой кружок (родительский или downstream).
- [ ] Вывод короткого тега причины под проблемным узлом (`ErrorAction` / `WarningAction`).
- [ ] Добавить тулбар фильтров (`ФП`, статус, поиск `/`, кнопка `Раскрыть/Свернуть все`, `Live 5s` с паузой).
- **Definition of Done:** рабочий `.hpi` готов к установке на тестовый/стендовый Jenkins команды.

### Этап 4 — Расширения v1.5 / v2.0 (опционально)
- [ ] Кластеризация массовых ошибок (алерт-баннер над лентой при ≥ 2 одинаковых сбоях).
- [ ] Выявление версии Shared Library (из `LibrariesAction` на `WorkflowRun`) и фильтр по ней.
- [ ] Интеграция с Argo CD REST API (статус `Sync/Health`, дерево ресурсов и события подов K8s в инспекторе `Argo Deploy`).

---

## 9. Чеклист вводных перед стартом в новом проекте

Перед генерацией `pom.xml` в новом репозитории достаточно уточнить 4 параметра целевого Jenkins:
1. **Версия Jenkins LTS** в вашем контуре (например, `2.462.x` или `2.479.x`).
2. **Установленная версия `pipeline-build-step`** (и наличие `cloudbees-folder` / `pipeline-graph-analysis`).
3. **Версия Java** на контроллере Jenkins (Java 17 или Java 21).
4. **Паттерны имён стадий**, которые чаще всего запускают `build job` (сейчас учтены `SCA` и `Argo Deploy`, легко расширить конфигом).
