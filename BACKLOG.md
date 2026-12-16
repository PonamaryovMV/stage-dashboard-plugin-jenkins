# BACKLOG.md — Список задач (v0.3.0+)

Актуальный список запланированных доработок для `jenkins-fleet-stages-plugin` после `v0.2.0-rc1`.

---

## 1. Производительность и надёжность (Argo CD & API)

- [x] **#21. Асинхронный Stale-While-Revalidate кэш и Circuit Breaker в `ArgoCdService`** *(Эффект: Высокий · Сложность: Средняя)*
  - **Проблема:** `ArgoCdService.enrichRun()` вызывается синхронно в цикле формирования `GET api/runs` (`FleetStagesRestApi.java`). При недоступности или медленном ответе кластера Argo CD тормозит вся лента.
  - **Решение:** Реализовано в `ArgoCdService`: 4-поточный `REFRESH_EXECUTOR`, bounded LRU (500), single-flight `IN_FLIGHT`, отдача stale кэша и Circuit Breaker на 30 секунд при сбое кластера.

- [x] **#13. Курсорная пагинация («Загрузить ещё») вместо потолка в 100 запусков** *(Эффект: Средний · Сложность: Низкая)*
  - **Решение:** В `FleetStagesRestApi` (`api/runs`), `FleetRunIndex` и `FleetRunsResponse` добавлены `beforeStartTime`, `offset`, `hasMore` и `nextBeforeStartTime`; в `fleet-dom.js` / `fleet-app.js` / `fleet-actions.js` добавлена кнопка «Загрузить ещё» с сохранением текущей ленты и сбросом при смене фильтров.

---

## 2. Настройки и администрирование

- [x] **#22. Кнопка `Test Connection` в настройках `ArgoClusterConfig`** *(Эффект: Высокий · Сложность: Низкая)*
  - **Решение:** Добавить `doTestConnection` (`@POST` + `Jenkins.ADMINISTER`) в `ArgoClusterConfig.java` для мгновенной проверки URL, TLS-сертификата и прав Bearer-токена (`/api/v1/session/userinfo` или `/api/v1/version`) прямо на странице `Manage Jenkins → System`.

- [ ] **#3. Regex-фильтр папок для отображения плагина в глобальных настройках** *(Эффект: Средний · Сложность: Низкая)*
  - **Уточнение:** Не усложнять настройками на уровне каждой папки (per-folder настройки — отложить на будущее). Добавить в глобальные настройки (`FleetStagesConfiguration`) regex-параметр, задающий, в каких папках отображать плагин/дашборд.

- [x] **#44. Граф стадий на странице статуса конкретного запуска (`WorkflowRun`) + глобальная галочка отключения** *(Эффект: Средний · Сложность: Низкая)*
  - **Описание:** На странице статуса конкретного запуска (например, `http://jenkins/job/qa-at/job/DAST/13/`) встраивается компактный граф стадий (`FleetStagesRunAction` + `summary.jelly` + `runPage` режим без левой мета-колонки).
  - **Настройка:** Глобальная галочка `enableRunPageView` (по умолчанию `true`) в `FleetStagesConfiguration` (`Manage Jenkins → System`).

---

## 3. UI/UX и фильтрация ленты

- [x] **#8. Галочка «Сворачивать повторяющиеся билды» (Latest Build per Job)** *(Эффект: Высокий · Сложность: Средняя)*
  - **Проблема:** В `FleetRunIndex.java` один активно перезапускаемый пайплайн вытесняет остальные сервисы из окна `limit`.
  - **Уточнение:** Реализовано в виде кнопки-пилюли `По 1 на джобу` (`latestPerJob=true` + `?latest=1` в URL) в тулбаре.

- [ ] **#12. Закрепление избранных джоб (Pin / Star Jobs)** *(Эффект: Средний · Сложность: Низкая)*
  - **Решение:** Кнопка-звёздочка на карточке пайплайна (хранение списка в `FleetStagesUserProperty.java`), закрепляющая выбранные сервисы вверху ленты и добавляющая фильтр «Только избранные».

- [x] **#15. Поповер / модальное окно `Rebuild with Parameters`** *(Эффект: Высокий · Сложность: Средняя)*
  - **Решение:** Добавлен `FleetRebuildSupport` (`GET api/rebuild-params` с маскированием `PasswordParameterDefinition`, `POST api/rebuild` с `paramsJson`), флаг `hasParams` в `RunGraphDto` и модальное окно редактирования `string`/`text`/`boolean`/`choice`/`password` в `fleet-actions.js` (`openRebuildModal`), открываемое при наличии переопределяемых параметров.

- [x] **#43. Мульти-выбор тегов (`AND` / `OR`), отрицание `!tag` и фильтр «Мои сборки»** *(Эффект: Высокий · Сложность: Низкая)*
  - **Проблема:** Фильтр «Все теги» (`FleetPresetSupport.java`) сейчас принимает только один тег за раз.
  - **Решение:** Поддержка выбора нескольких тегов (`ENV: prod` И `TEAM: payments`), исключающих токенов (`-status:SUCCESS` / `!tag`) и быстрой кнопки «Мои запуски» (`UserIdCause == currentUser`).

- [x] **#49. Доработка фильтра «Все теги»: доступность на уровне пайплайна, скролл и поиск по тегам** *(Эффект: Средний · Сложность: Низкая)*
  - **Проблема:** Сейчас поповер «Все теги» (`tagPicker` в `fleet-dom.js`) скрыт в режиме страницы джобы/пайплайна (`compact`), а при большом количестве `FLEET_TAG_*` список в поповере не скроллится и не имеет поиска.
  - **Решение:** Включён `tagPicker` в `compact && !runPage` (`fleet-dom.js`, `fleet-app.js`), добавлены поле поиска `.jfs-tag-search` с i18n (`tags.searchPlaceholder`, `tags.noMatch`) и скролл `.jfs-tag-list` с `overscroll-behavior: contain` (`fleet-stages.css`).

- [x] **#50. Явное переопределение Git-ветки и коммита (`FLEET_GIT_BRANCH` / `FLEET_GIT_COMMIT`)** *(Эффект: Средний · Сложность: Низкая)*
  - **Проблема:** Когда `Jenkinsfile` и исходный код приложения лежат в разных репозиториях, Jenkins сначала чекаутит репозиторий с `Jenkinsfile` (первый `BuildData`), и `RunMetadataExtractor` показывает ветку и хеш репозитория с `Jenkinsfile` вместо кода.
  - **Решение:** Поддержать переменные окружения и параметры сборки `FLEET_GIT_BRANCH` и `FLEET_GIT_COMMIT` с приоритетом выше `BuildData` и `GIT_BRANCH`/`BRANCH_NAME`/`GIT_COMMIT` (с нормализацией `origin/` и укорачиванием SHA до 7 символов).

- [x] **#45. Отображение Upstream-запусков в Subway-графе** *(Эффект: Средний · Сложность: Средняя)*
  - **Решение:** Добавлены `UpstreamRunDto`, `DownstreamSupport#resolveUpstreamChain` (обход `Cause.UpstreamCause`, `DEFAULT_MAX_UPSTREAM_DEPTH = 2`, `HARD_MAX_UPSTREAM_DEPTH = 5`, защита от циклов и `Item.READ` с `restricted: true`) и компактные кликабельные бейджи перед `Start` в `subway-renderer.js` (`renderUpstreamPrefix`).

- [x] **#46. Отображение `currentBuild.displayName` для downstream-сборок (Timeline и Subway)** *(Эффект: Средний · Сложность: Низкая)*
  - **Решение:** В `DownstreamRunDto` и `DownstreamStageAssembler` добавлено поле `buildDisplayName` (`childRun.getDisplayName()`), а в `subway-geometry.js` (`formatDownstreamLabel`), `timeline-renderer.js`, `tiles-renderer.js` и `fleet-dom.js` выводится кастомный `displayName` сборки.

- [x] **#47. Кнопка скрытия `Queued`-запусков в верхнем тулбаре (`.jfs-actions`)** *(Эффект: Средний · Сложность: Низкая)*
  - **Решение:** Добавлена toggle-кнопка `Скрыть очередь` / `Hide Queued` (`hideQueuedBtn` в `fleet-dom.js`), параметр `hideQueued=true` в `GET api/runs`, сохранение в `localStorage` (`jfs-hide-queued`) и URL (`?hideQueued=1`), а также локализация в `Messages*.properties`.

- [x] **#48. Сохранение позиции скролла в открытом логе стадии при обновлении графа** *(Эффект: Высокий · Сложность: Низкая)*
  - **Проблема:** Если открыть лог стадии и пролистать его, а пайплайн продолжает выполняться и граф перестраивается, лог при каждом обновлении перекидывает обратно в начало (`scrollTop = 0`).
  - **Решение:** В `fleet-app.js` (`reconcileRuns`) карточка обновляется in-place без отрыва `.jfs-log-drawer` (+ резервное сохранение `scrollTop`/`scrollLeft` `.jfs-log-unified`); в `fleet-actions.js` (`liveTail`) статус/длительность стадии синхронизируются из свежего `run`, а дозапрос `api/stage-log` идёт только пока стадия `RUNNING` (+ 1 финальный запрос при завершении); в `fleet-log.js` (`setData`, `noiseBtn`) добавлены проверка `dataSig`, восстановление `scrollTop` для всех статусов и флаг `suppressScroll`.



