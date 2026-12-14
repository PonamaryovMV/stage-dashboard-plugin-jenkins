# Argo CD Demo Pipelines (`fleet-demo/fp-payments`)

Тестовые пайплайны, развёрнутые в `http://jenkins/job/fleet-demo/job/fp-payments/` для проверки всех сценариев Argo CD (`v0.2.0-rc1`) на кластере `dev`.

## 1. `demo-argo-aoa-filter` — App of Apps + `FLEET_ARGOCD_CHILD_APPS`
Показывает **Root Application** (`qa-ct-dev`) -> только выбранные **Child Application** (`qa-ct-api-dev`, `qa-ct-core-dev`) и все их K8s-ресурсы (`Synced`/`Healthy`, на `ConfigMap`/`Namespace`/`ResourceQuota` — `Synced`); `qa-ct-mgmt-dev` скрыт.

```groovy
pipeline {
  agent none
  stages {
    stage('Init Env') {
      steps {
        script {
          env.FLEET_ARGOCD_CLUSTER = 'dev'
          env.FLEET_ARGOCD_APP = 'qa-ct-dev'
          env.FLEET_ARGOCD_CHILD_APPS = 'qa-ct-api-dev,qa-ct-core-dev'
          env.FLEET_TAG_TEAM = 'qa-ct'
        }
      }
    }
    stage('Build') { steps { echo 'Build ok' } }
    stage('Argo Deploy') { steps { echo 'Deploy qa-ct-dev (filter: qa-ct-api-dev, qa-ct-core-dev)' } }
    stage('Verify') { steps { echo 'Verify ok' } }
  }
}
```

## 2. `demo-argo-aoa-all` — App of Apps без фильтра
Показывает **Root Application** (`qa-ct-dev`) и все 3 дочерних `Application` (`qa-ct-api-dev`, `qa-ct-core-dev`, `qa-ct-mgmt-dev`) с их K8s-ресурсами.

```groovy
pipeline {
  agent none
  stages {
    stage('Init Env') {
      steps {
        script {
          env.FLEET_ARGOCD_CLUSTER = 'dev'
          env.FLEET_ARGOCD_APP = 'qa-ct-dev'
          env.FLEET_TAG_TEAM = 'qa-ct'
        }
      }
    }
    stage('Build') { steps { echo 'Build ok' } }
    stage('Argo Deploy') { steps { echo 'Deploy qa-ct-dev (all children)' } }
  }
}
```

## 3. `demo-argo-leaf` — Leaf Application
Показывает конечное приложение `qa-ct-api-dev` и все его K8s-ресурсы (`Deployment`, `Service`, `Ingress`, `ReplicaSet`, `Pod`) со статусами `Synced` + `Healthy`.

```groovy
pipeline {
  agent none
  stages {
    stage('Init Env') {
      steps {
        script {
          env.FLEET_ARGOCD_CLUSTER = 'dev'
          env.FLEET_ARGOCD_APP = 'qa-ct-api-dev'
          env.FLEET_TAG_TEAM = 'qa-ct'
        }
      }
    }
    stage('Build') { steps { echo 'Build ok' } }
    stage('Argo Deploy') { steps { echo 'Deploy leaf app qa-ct-api-dev' } }
  }
}
```

## 4. `demo-argo-limit-exceeded` — Превышение глобального лимита дочерних ресурсов
Проверяет глобальную настройку **Hide Argo CD Child Resources When Count Exceeds Limit** (по умолчанию включена, лимит `50`): у `argocd` 465 дочерних K8s-ресурсов -> все K8s-карточки скрываются, остаются только карточки `Application` с пометкой `465 res (>50)`.

```groovy
pipeline {
  agent none
  stages {
    stage('Init Env') {
      steps {
        script {
          env.FLEET_ARGOCD_CLUSTER = 'dev'
          env.FLEET_ARGOCD_APP = 'argocd'
          env.FLEET_TAG_TEAM = 'platform'
        }
      }
    }
    stage('Build') { steps { echo 'Build ok' } }
    stage('Argo Deploy') { steps { echo 'Deploy argocd (75+ resources > limit 50)' } }
  }
}
```

## 5. `demo-argo-deferred` — Отложенная отрисовка (`Argo Deploy` в `RUNNING`)
Пока `Argo Deploy` выполняется (`sleep 15`), блок Argo CD не запрашивается и не отображается (`argoCd: null`); сразу после завершения `Argo Deploy` граф появляется.

```groovy
pipeline {
  agent none
  stages {
    stage('Init Env') {
      steps {
        script {
          env.FLEET_ARGOCD_CLUSTER = 'dev'
          env.FLEET_ARGOCD_APP = 'qa-ct-dev'
          env.FLEET_ARGOCD_CHILD_APPS = 'qa-ct-api-dev'
          env.FLEET_ARGOCD_STAGE = 'Argo Deploy'
          env.FLEET_TAG_TEAM = 'qa-ct'
        }
      }
    }
    stage('Build') { steps { echo 'Build ok' } }
    stage('Argo Deploy') {
      steps {
        echo 'Argo Deploy RUNNING - Argo graph must be hidden'
        sleep 15
        echo 'Argo Deploy finished'
      }
    }
    stage('Post Check') { steps { echo 'Post check ok' } }
  }
}
```
