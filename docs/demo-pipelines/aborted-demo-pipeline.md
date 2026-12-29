# Demo Pipelines: ABORTED Grey Status & Per-Segment Rail (`#A94`)

Пара пайплайнов для визуальной проверки нейтрального серого статуса `ABORTED` и посегментного перехода линии с зелёного на серый начиная со стадии отмены (как на вложенном `downstream` пайплайне с параллельной веткой внутри).

## 1. `fleet-demo/demo-aborted-child`

```groovy
pipeline {
  agent any
  stages {
    stage('Output Parameters') {
      steps { echo 'params ok' }
    }
    stage('Checkout Project') {
      steps { echo 'checkout ok' }
    }
    stage('Get VALUES') {
      steps { echo 'values ok' }
    }
    stage('Build') {
      parallel {
        stage('esiadapter') {
          steps {
            echo 'Building esiadapter...'
            sleep time: 60, unit: 'SECONDS'
          }
        }
      }
    }
    stage('Update Vars') {
      steps { echo 'update vars' }
    }
    stage('SAST') {
      steps { echo 'sast scan' }
    }
    stage('Deploy') {
      steps { echo 'deploy' }
    }
  }
}
```

## 2. `fleet-demo/demo-aborted-parent`

```groovy
pipeline {
  agent any
  stages {
    stage('BuildAndDeploy') {
      steps {
        build job: 'demo-aborted-child', wait: true
      }
    }
  }
}
```

## Как воспроизвести
1. Запустить `fleet-demo/demo-aborted-parent`.
2. Дождаться, пока `demo-aborted-child` пройдёт зелёные стадии (`Output Parameters` → `Checkout Project` → `Get VALUES`) и остановится на `Build` / `esiadapter`.
3. Нажать **Stop** в карточке запуска (или вызвать `POST .../fleet-stages/api/abort`).
4. Ожидаемый результат:
   - Левый Bento-блок (корешок `.jfs-spine`, точка, пилюля `ABORTED`) — спокойный серый (`--jfs-aborted`).
   - Внутри `BuildAndDeploy` линия зелёная на участке `Output Parameters` → `Checkout Project` → `Get VALUES`.
   - Начиная с `Build` → `esiadapter` (серый узел со значком стоп `■`) и далее на `Update Vars` → `SAST` → `Deploy` (`SKIPPED`) линия становится серой.
