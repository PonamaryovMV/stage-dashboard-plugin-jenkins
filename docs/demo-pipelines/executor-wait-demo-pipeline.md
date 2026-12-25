# Demo Pipelines: Executor Wait Queue (`linux` & `k8s`)

Тестовые пайплайны для проверки обработки ожидания свободных экзекьюторов (`Waiting for next available executor on ‘linux’` / `‘k8s’`), сводной таблицы **«Очередь экзекьюторов»** (Вариант 5) и рельса ожидания до первого `stage`:

1. `fleet-demo/fp-payments/demo-executor-wait-prestage` — ожидание `linux` **до первого `stage`** (`stages = []`).
2. `fleet-demo/fp-payments/demo-executor-wait-stage` — успешные начальные стадии на `built-in` и ожидание `k8s` **внутри стадии `Deploy to k8s`**.

Если запустить оба пайплайна одновременно (при отсутствии агентов с метками `linux` и `k8s`), на общем дашборде `fleet-demo` в единой таблице **«Очередь экзекьюторов»** появятся два фильтруемых чипа (`linux (1)` и `k8s (1)`). Оба пайплайна имеют `timeout(time: 2, unit: 'MINUTES')`, чтобы не висеть бесконечно после демонстрации.

## 1. `demo-executor-wait-prestage` (ожидание до 1-го stage)

```groovy
properties([
  parameters([
    string(name: 'AGENT_LABEL', defaultValue: 'linux', description: 'Метка экзекьютора (оставьте linux для демонстрации ожидания, либо укажите built-in)')
  ])
])

timeout(time: 2, unit: 'MINUTES') {
  node(params.AGENT_LABEL ?: 'linux') {
    stage('Build') {
      echo "Running on ${env.NODE_NAME}"
      sleep 2
    }
    stage('Smoke Check') {
      echo 'All checks passed'
    }
  }
}
```

## 2. `demo-executor-wait-stage` (ожидание внутри stage `Deploy to k8s`)

```groovy
pipeline {
  agent none
  options {
    timestamps()
    timeout(time: 2, unit: 'MINUTES')
  }
  parameters {
    string(name: 'DEPLOY_AGENT_LABEL', defaultValue: 'k8s', description: 'Метка экзекьютора для стадии деплоя')
  }
  stages {
    stage('Checkout') {
      steps {
        echo 'Checked out sources'
        sleep 1
      }
    }
    stage('Build & Test') {
      steps {
        echo 'Build and unit tests passed'
        sleep 2
      }
    }
    stage('Deploy to k8s') {
      agent { label "${params.DEPLOY_AGENT_LABEL ?: 'k8s'}" }
      steps {
        echo "Deployed on ${env.NODE_NAME}"
        sleep 2
      }
    }
  }
}
```
