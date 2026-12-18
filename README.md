# Jenkins Fleet Stages Plugin (`fleet-stages.hpi`)

Автономный плагин-компаньон для Jenkins, который собирает запуски **всех** пайплайнов (`WorkflowRun`) — из любых папок (`AbstractFolder`), глобально по всему контроллеру (`/fleet-stages/`) и со страниц отдельных `WorkflowJob` — в единую живую ленту стадий с векторным **Subway SVG-графом**, отображением вложенных параллельных веток, автоматическим inline-встраиванием дочерних `build job` (с полным деревом их шагов и `parallel`-веток), встроенной вставкой графа ресурсов **Argo CD (Variant A Inline Insert)** после целевой стадии (`env.FLEET_ARGOCD_STAGE`) и фильтрацией по тегам (`env.FLEET_TAG_*`) — **без изменения существующих `Jenkinsfile`**.

---

## Скриншоты

### Общий дашборд: массовые сбои, Subway-граф, `parallel`, `downstream` и `fleetNote`
![Fleet Stages Dashboard](docs/images/dashboard.png)

### Живой граф ресурсов Argo CD (Inline Tail Extension)
![Argo CD Inline Tail](docs/images/argo-tail.png)

### Переключатель `Timeline (Gantt)` и встроенное окно логов стадии
| Timeline (Gantt) | Лог стадии с таймлайном шагов |
| --- | --- |
| ![Timeline Gantt](docs/images/timeline-gantt.png) | ![Stage Log Drawer](docs/images/stage-log.png) |

### Встроенный блок на странице конкретного Pipeline (`WorkflowJob`)
![Job Page Block](docs/images/job-page.png)

### Сравнение запусков (`Compare`)
![Run Compare Modal](docs/images/compare-modal.png)

### Компактный граф на странице статуса запуска (`WorkflowRun`) и `Test Connection` в настройках Argo CD
| Страница статуса запуска (#44) | Настройки `ArgoClusterConfig` (#22) |
| --- | --- |
| ![Build Status Page](docs/images/build-status.png) | ![Argo CD Test Connection](docs/images/argo-test-connection.png) |

---

## Что нового в `v0.4.0`

- **Сравнение запусков (`GET api/compare`, `#A50`):** кнопка `Сравнить` на карточке и странице запуска открывает модальное окно сравнения с последним успешным или предыдущим билдом (дифф длительности и статусов стадий, Git и JUnit-тестов).
- **Бейджи результатов JUnit (`#A52`) и честная шкала Gantt (`#A46`):** кликабельные бейджи `✓ N` / `✕ F / N` со ссылкой на `/testReport/`, а также реальные `startTimeMillis` в `Timeline` с отображением простоев/ожиданий.
- **Описание стадий (`fleet_stage_description`, `#A73`) и кластеризация `downstream`-сбоев (`#A48`):** шаг `fleet_stage_description` / переменная окружения выводят иконку `?` с поповером на графе, а баннер массовых сбоев группирует падения и по дочерним пайплайнам.
- **Улучшения Subway-графа, логов и сессии (`#A74`–`#A82`):** Squircle-хабы (`34×34`), разделение клика на хабе (логи самой стадии) и бейджа `−`/`+N`, раздельное копирование команды и лога шага, чистые непрозрачные рельсы, дедупликация плашек `parallel`, защита от наложения пилюль ошибок, удаление `run.fp` из подзаголовка и дружелюбный баннер при истечении сессии (`401`/`403`).
- **Доступность, диагностика и CI (`#A60`–`#A70`):** Roving Tabindex и focus trap на графе и модалках, адаптивные тултипы, эндпоинт `GET api/diagnostics` (JSON + Prometheus) + сводка в `Manage Jenkins → System`, `Jenkinsfile`, `SpotBugs` + `FindSecBugs` и нагрузочный тест `FleetScaleBenchmarkTest`.

---

## Что нового в `RC-0.3.0` (`0.3.0-rc3`)

- **Сохранение позиции горизонтального скролла при клике на стадию и live-обновлениях:** клик по узлу/хабу больше не сбрасывает прокрутку длинного графа в начало (`e.preventDefault()` на `mousedown` по `[data-hub-id]`/`[data-stage-node]` предотвращает фокус-скачок SVG в Chromium), `reconcileRuns()` сохраняет и восстанавливает `scrollLeft`/`scrollTop` для `.jfs-graph-wrap` при перерисовках/SSE, а переход к ошибке/поиску в инспекторе лога скроллит только внутренний контейнер лога (`scrollInsideUnified`).

- **Вложенные `parallel`, последовательные подстадии и inline `downstream` (Вариант А):** единая рекурсивная раскладка и отрисовка вложенных `parallelBranches`, последовательных шагов внутри веток и дочерних `build job` **напрямую inline без тёмного прямоугольника Sub-Deck** — одиночный top-level downstream автоматически разворачивается по основной линии со всеми шагами и `parallel`-ветками, а вложенные depth-2 хабы (например, `SCA`) раскрываются по клику или при ошибке.
- **Глобальное отключение блока «Массовые сбои» (`enableFailureClustering`):** новая опция в `Manage Jenkins → System → Fleet Stages Plugin` (по умолчанию включена) позволяет отключить кластеризацию массовых ошибок (FR-09) — при отключении сервер пропускает расчёт кластеров в `GET api/runs`, а баннер скрывается на всех дашбордах.
- **Стабильная анимация активных шагов в RDP/VDI:** бегущий пунктир и вращающееся кольцо для `RUNNING`-шагов больше не отключаются политикой `prefers-reduced-motion: reduce` (отключаются только hover-переходы узлов).
- **Timeline (Gantt) без моргания при наведении:** у строк Timeline отключена hover-анимация масштабирования (отдельный класс `.jfs-timeline-row` вместо `.jfs-node-hit`) и добавлена прозрачная область наведения на всю ширину строки для стабильных тултипов и кликов.

---

## Что нового в `v0.2.0`

- **Argo CD Variant A Inline Insert & App of Apps (depth-1):** встраивание графа K8s-ресурсов после целевой стадии (`env.FLEET_ARGOCD_STAGE`), поддержка CSV-списка приложений (`env.FLEET_ARGOCD_APP`), фильтра дочерних приложений (`env.FLEET_ARGOCD_CHILD_APPS`), глобального лимита дочерних ресурсов (`maxArgoChildResources = 50`) и кнопки **`Test Connection`** (#22) в `Manage Jenkins → System`.
- **Граф стадий на странице статуса запуска (`WorkflowRun`, #44):** компактный граф прямо на странице конкретного билда с глобальной галочкой отключения `enableRunPageView`.
- **Мульти-выбор тегов (`AND` / `OR`), отрицание `!tag` и фильтр «Мои запуски» (#43):** фильтрация по нескольким тегам, исключающим токенам (`!tag`, `-status:...`) и быстрая кнопка «Мои запуски».
- **Унифицированные `FLEET_*` переменные:** `env.FLEET_TAG_*` и `env.FLEET_ARGOCD_*`.

---

## Основные возможности

- **Четыре точки входа в UI Jenkins:**
  - **На уровне папки (`AbstractFolder`):** пункт **Fleet Stages** в левом меню (`/job/<Folder>/fleet-stages/`) со сбором прогонов из всех вложенных папок и пайплайнов.
  - **Глобальный обзор (`RootAction`):** страница **Fleet Stages** (`/fleet-stages/`) в корневом меню Jenkins.
  - **На уровне пайплайна (`WorkflowJob`, FR-15):** вкладка **Fleet Stages** и компактный виджет прямо на странице джобы (`jobMain.jelly`), управляемые настройкой `enableJobPageView`.
  - **На уровне статуса запуска (`WorkflowRun`, #44):** компактный граф стадий прямо на странице Status конкретного билда (`summary.jelly`), управляемый настройкой `enableRunPageView`.
- **Subway SVG-граф (Набор иконок C + Анимация №1):**
  - 16 встроенных векторных иконок (`git`, `helm`, `argo`, `docker`, `build`, `db`, `artifact`, `vault`, `terraform`, `shield`, `test`, `notify`, `approve`, `perf`, `cleanup`, `default`) и хабы `sca` / `argo`, плюс пользовательские правила `regex=iconKey` (FR-11).
  - Плавная бегущая пунктирная линия и вращающееся кольцо на активных шагах (работают и в RDP/VDI при `prefers-reduced-motion: reduce`; hover-переходы узлов отключаются при `prefers-reduced-motion`).
  - Симметричное разветвление для блоков `parallel { ... }` (Вариант 1) с дугами `A 22 22` и коллизионно-безопасной шириной подписей.
- **Встраиваемый inline-граф для дочерних `build job` (Вариант А):**
  - Автоматически связывает вызовы `build job` с родительской стадией через `DownstreamBuildAction` (и fallback по `Cause.UpstreamCause`) на глубину до 2 уровней (потолок 3, до 10 джоб на стадию + `+N` overflow) и рисует дочерний пайплайн **напрямую inline без тёмного бункера** со ссылкой `↳ <job> #<build> ↗`, всеми названиями шагов и полным рекурсивным деревом его `parallel`-веток (одиночный top-level downstream раскрывается на основной линии автоматически).
- **Очередь, метаданные и управление прогонами:**
  - **Очередь Jenkins (FR-16):** ожидающие сборки (`Queue.Item`) отображаются со статусом `QUEUED`, временем ожидания и причиной (`queueWhy`) вверху ленты.
  - **Контекст запуска (FR-13, FR-19):** агент/нода (`WorkspaceAction`, включая `built-in`), причина запуска (`causeSummary`), Git-ветка и короткий SHA коммита.
  - **Карточки заметок `fleetNote` (FR-21):** необязательный pipeline-шаг `fleetNote(text: '...', title: '...', tone: 'info|ok|warn|error')` для вывода компактного callout-блока прямо над кружком стадии.
  - **Управление из UI (FR-20):** кнопки `Abort` (отмена элемента очереди или остановка активной сборки) и `Rebuild` (перезапуск с сохранением `ParametersAction`) через защищённые `@POST`-эндпоинты.
- **Диагностика, фильтры и темы оформления:**
  - Ленивая подгрузка хвоста лога стадии (`GET api/stage-log`, до 32 КБ) по клику на любой узел графа + краткие капсулы `errorSummary` под упавшими/нестабильными шагами.
  - Фильтрация по тегам (`env.FLEET_TAG_*`), статусу (`All`, `Running`, `Failed`, `Unstable`, `Success`), сохранённым regex-пресетам и быстрому поиску `/`, массовое управление ветками (`Expand All`, `Collapse All`, `Only Failed`), масштабирование и перетаскивание (`Zoom -`, `100%`, `Zoom +`, `Fit`), SSE live-обновления и smart polling (`5s` / `30s` / `Pause`).
  - **Argo CD Inline Insert (Variant A, v0.2.0):** при задании `env.FLEET_ARGOCD_CLUSTER`, `env.FLEET_ARGOCD_APP` (одно приложение или список через запятую, до 5 root-приложений), опционального `env.FLEET_ARGOCD_CHILD_APPS` (CSV-фильтр дочерних приложений в **App of Apps depth-1**) и `env.FLEET_ARGOCD_STAGE` (по умолчанию последняя стадия, содержащая `argo`, либо последняя стадия графа) дерево K8s-ресурсов запрашивается и встраивается в магистраль **после завершения целевой стадии** с продолжением к последующим шагам (`DAST`, `CMDB` и др.). На всех рабочих ресурсах отображаются оба статуса (`Synced`/`OutOfSync` + `Healthy`/`Degraded`), на `ConfigMap`/`Secret`/`Namespace` — `Synced`/`OutOfSync`, а глобальный лимит дочерних ресурсов (`Hide Argo CD Child Resources When Count Exceeds Limit`, по умолчанию `50`) защищает граф от перегрузки на крупных приложениях.
  - Нативная поддержка светлой и тёмной тем Jenkins Design Library (проверено на Jenkins `2.580.2`).
- **Производительность и безопасность (ADR-001):**
  - Без `Jenkins.getAllItems()` на HTTP-запросах: `FleetRunIndex` (`RingBuffer` на 300 запусков на корневую папку, `O(1)`-обновление через `FleetRunListener`, асинхронный прогрев) и двухуровневый `GraphCache` (LRU на 500 записей / 6 часов для завершённых сборок + 3-секундный микро-кэш для активных).
  - Без runtime-зависимости от `pipeline-graph-view`. Строгие проверки `Item.READ`, `Item.CANCEL`, `Item.BUILD`, Jenkins CSRF Crumb и соответствие строгой политике CSP (без inline-скриптов и inline-обработчиков).

---

## Быстрый старт и установка

### Требования
- **Jenkins LTS:** `2.462.3+` (протестировано на `2.462.3` и `2.580.2`).
- **Java:** `17` или `21` на контроллере Jenkins.
- **Базовые плагины-зависимости (ADR-001):** `workflow-api`, `workflow-job`, `workflow-cps`, `workflow-support`, `pipeline-graph-analysis`, `pipeline-stage-tags-metadata`, `pipeline-build-step`, `cloudbees-folder`.

### Установка `.hpi`
1. Соберите `target/fleet-stages.hpi` (или возьмите готовый `.hpi`-артефакт).
2. Откройте в Jenkins **Manage Jenkins → Plugins → Advanced settings → Deploy Plugin**.
3. Загрузите файл `target/fleet-stages.hpi` и при необходимости перезапустите Jenkins.
4. Откройте любую папку (`AbstractFolder`) → пункт меню **Fleet Stages** (`/job/<Folder>/fleet-stages/`), глобальный раздел `/fleet-stages/` или страницу конкретного Pipeline (`/job/<Job>/fleet-stages/`).

---

## Примеры для `Jenkinsfile`

Плагин работает с существующими `Jenkinsfile` без их модификации (включая `parallel` и `build job`), а для дополнительных заметок над стадиями можно использовать шаг `fleetNote`:

```groovy
pipeline {
    agent any
    stages {
        stage('Checkout') {
            steps {
                echo 'Cloning repository...'
            }
        }
        stage('Parallel Checks') {
            parallel {
                stage('UnitTest') {
                    steps {
                        echo 'Running unit tests'
                        fleetNote(title: 'Tests', text: '142/142 passed', tone: 'ok')
                    }
                }
                stage('Lint') {
                    steps {
                        echo 'Running linter'
                    }
                }
            }
        }
        stage('SCA') {
            steps {
                build job: 'shared/sca-scanner', wait: true
            }
        }
        stage('Argo Deploy') {
            steps {
                fleetNote(title: 'Rollout', text: '2/3 pods ready in stage', tone: 'info')
                build job: 'shared/argo-deploy', wait: true
            }
        }
    }
}
```

Поддерживаемые значения `tone` для `fleetNote`: `info` (по умолчанию), `ok` (`success`), `warn` (`warning`), `error` (`err`, `fail`).

---

## Настройка (`Manage Jenkins → System → Fleet Stages Plugin`)

Для каждого поля в интерфейсе Jenkins доступна встроенная кнопка справки **`(?)`** с подробным описанием (EN/RU), примерами и ограничениями.

| Параметр | По умолчанию | Описание |
| :--- | :--- | :--- |
| `maxRunsPerFolder` | `300` (`50..1000`) | Максимальное число запусков в кольцевом буфере `FleetRunIndex` на одну корневую папку. |
| `defaultRunLimit` | `5` (`1..100`) | Количество прогонов на страницу по умолчанию в `GET api/runs`. |
| `maxDownstreamDepth` | `2` (`1..3`) | Максимальная глубина рекурсивного раскрытия дочерних `build job`. |
| `downstreamStagePatterns` | `(?i).*(sca\|argo\s*deploy\|deploy\|security).*` | Regex для выделения хаб-стадий с дочерними пайплайнами. |
| `enableJobPageView` | `true` | Включает вкладку **Fleet Stages** и встроенную панель `jobMain.jelly` на страницах `WorkflowJob`. |
| `enableRunPageView` | `true` | Включает отображение компактного графа стадий (`summary.jelly`) на страницах статуса конкретного запуска `WorkflowRun`. |
| `customIconMappings` | `""` | Пользовательские правила иконок в формате `regex=iconKey` построчно (например, `(?i).*flyway.*=db`). |
| `allowAllAuthenticated` | `true` | Разрешает доступ всем аутентифицированным пользователям с `Item.READ` (при отключении — только администраторам и `allowedGroups`). |
| `allowedGroups` | `""` | Список разрешённых групп/пользователей через запятую при отключённом `allowAllAuthenticated`. |
| `hideArgoChildResourcesOverLimit` | `true` | Скрывает дочерние K8s-ресурсы Argo CD при превышении порога `maxArgoChildResources`, оставляя карточки `Application`. |
| `maxArgoChildResources` | `50` (`1..2000`) | Порог числа дочерних K8s-ресурсов Argo CD перед скрытием. |
| `argoClusters` | `[]` | Список кластеров Argo CD (`clusterName`, `serverUrl`, `credentialsId` типа `Secret text`, `ignoreTls`). |

---

## Права доступа и безопасность

- **Чтение папок, джоб и логов (`Item.READ`):** `api/runs` и `api/stage-log` возвращают только объекты, доступные текущему пользователю; недоступные дочерние `build job` маскируются заглушкой `{ "restricted": true }` без раскрытия имени джобы и стадий.
- **Прерывание и перезапуск (`Item.CANCEL` / `Item.BUILD` + CSRF):** `POST api/abort` требует `Item.CANCEL`, `POST api/rebuild` требует `Item.BUILD`; все `@POST`-запросы защищены Jenkins CSRF Crumb.
- **CSP и защита от XSS:** в `.jelly`-шаблонах отсутствуют inline `<script>` и inline-атрибуты `on*=`; конфигурация передаётся через `data-*` атрибуты `#jfs-root`, динамический текст экранируется через `escapeXml()` / `textContent`, а ссылки проверяются через `safeJenkinsUrl()`.

---

## Сборка из исходников в Docker

Локальная установка Java или Maven на хост не требуется — все команды выполняются внутри официального образа `maven:3.9-eclipse-temurin-17` с постоянным Docker volume `jenkins-plugin-m2` для `/root/.m2` и устойчивыми HTTP-настройками Wagon (до 3 повторов при сетевых сбоях):

```powershell
# Полная прогонка тестов (unit + JenkinsRule + InjectedTest) и сборка target/fleet-stages.hpi
.\build.ps1 package

# Только запуск всех тестов
.\build.ps1 test

# Быстрая пересборка .hpi без повторного прогона тестов
.\build.ps1 package -DskipTests
```

Или через `Makefile`:

```sh
make package
make test
make warmup
```
