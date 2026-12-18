# Demo Pipeline: Mixed Logs & Errors (`fleet-demo/fp-payments/demo-logs-and-errors`)

Тестовый пайплайн, развёрнутый в `http://jenkins/job/fleet-demo/job/fp-payments/job/demo-logs-and-errors/`, для проверки инспектора логов (`FR-22`) и раздельного копирования команды/лога (`#A74`).

## Что проверяет
1. **Stage `Build & Prep` (`SUCCESS`)** — `echo` + многострочный `sh` с ANSI-цветами, ссылкой `https://...`, 6 строками `Downloading:` (сворачивание шума) и длинным `fullCommand`.
2. **Stage `Warn & Unstable` (`UNSTABLE`)** — шаги до предупреждения, `WARNING:` / `WARN:`, `catchError(buildResult: 'UNSTABLE', stageResult: 'UNSTABLE')` с ошибкой и шагом `echo` после `catchError`.
3. **Stage `Deploy & Fail` (`FAILED`)** — несколько успешных шагов до сбоя (`Step 1`, `Step 2` с циклом) + падающий `sh` с обычными строками вывода перед `ERROR:` / `Exception:` и `exit 1`. Подтверждает, что при наличии ошибки в стадии выводятся **все** логи стадии (включая предыдущие шаги и обычный вывод до ошибки), а не только строка ошибки (фильтр `Только ошибки` включается только вручную).

## Jenkinsfile

```groovy
pipeline {
  agent any
  stages {
    stage('Build & Prep') {
      steps {
        echo 'INFO: Starting demo-logs-and-errors pipeline'
        sh '''
          echo "INFO: compiling modules..."
          echo "Docs: https://jenkins.io/doc/book/pipeline/"
          printf '\033[32mOK: compilation finished\033[0m\n'
          for i in 1 2 3 4 5 6; do
            echo "Downloading: https://repo.maven.apache.org/maven2/org/example/lib-${i}.jar"
          done
        '''
      }
    }
    stage('Warn & Unstable') {
      steps {
        echo 'INFO: Running linter and contract checks'
        sh 'echo "WARNING: deprecated API endpoint /v1/legacy"; echo "WARN: cache miss for key=demo"'
        catchError(buildResult: 'UNSTABLE', stageResult: 'UNSTABLE') {
          sh '''
            echo "Running contract suite..."
            echo "Check 1/3: OK"
            echo "Check 2/3: OK"
            echo "ERROR: contract mismatch on field statusCode" >&2
            exit 2
          '''
        }
        echo 'INFO: Post-catchError cleanup completed'
      }
    }
    stage('Deploy & Fail') {
      steps {
        echo 'Step 1: preflight checks passed'
        sh 'echo "Step 2: checking environment..."; for i in 1 2 3 4 5; do echo "  env-check line $i"; done'
        sh '''
          echo "Step 3: starting database migration..."
          echo "Applying 001_create_tables.sql..."
          echo "Applying 002_seed_data.sql..."
          echo "ERROR: Connection refused to db-prod:5432" >&2
          echo "Exception in thread main: java.lang.IllegalStateException: migration aborted" >&2
          exit 1
        '''
      }
    }
  }
}
```
