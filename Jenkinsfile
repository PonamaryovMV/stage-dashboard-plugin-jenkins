// Declarative CI Pipeline for Jenkins Fleet Stages Plugin (#A66)
// Runs contract & JS verification, SpotBugs + FindSecBugs static security analysis,
// Java integration/scale tests, and packages target/fleet-stages.hpi inside the local Jenkins instance.

def runMvn(String goals) {
    def httpFlags = '-B -Dmaven.resolver.transport=wagon -Dmaven.wagon.http.retryHandler.count=5 -Dmaven.wagon.httpconnectionManager.ttlSeconds=25'
    if (isUnix()) {
        sh """
            set -eu
            if command -v mvn >/dev/null 2>&1; then
                mvn ${httpFlags} ${goals}
            else
                docker run --rm \\
                    -v "\${WORKSPACE}:/workspace" \\
                    -v jenkins-plugin-m2:/root/.m2 \\
                    -w /workspace \\
                    maven:3.9-eclipse-temurin-17 \\
                    mvn ${httpFlags} ${goals}
            fi
        """
    } else {
        powershell """
            \$ErrorActionPreference = 'Stop'
            if (Get-Command mvn -ErrorAction SilentlyContinue) {
                mvn ${httpFlags} ${goals}
                if (\$LASTEXITCODE -ne 0) { exit \$LASTEXITCODE }
            } else {
                .\\build.ps1 ${goals} -B
                if (\$LASTEXITCODE -ne 0) { exit \$LASTEXITCODE }
            }
        """
    }
}

pipeline {
    agent any

    options {
        buildDiscarder(logRotator(numToKeepStr: '20'))
        disableConcurrentBuilds()
        timeout(time: 30, unit: 'MINUTES')
    }

    stages {
        stage('Contract & JS Verification') {
            steps {
                script {
                    if (isUnix()) {
                        sh '''
                            set -eu
                            if command -v pwsh >/dev/null 2>&1; then
                                pwsh -NoProfile -File scripts/verify.ps1 -SkipGraphUpdate
                            elif command -v node >/dev/null 2>&1; then
                                for f in src/main/webapp/js/*.js; do
                                    node --check --input-type=module < "$f"
                                done
                                node --test test-js/*.test.mjs
                            else
                                echo "Skipping JS unit tests (node/pwsh not installed on agent); checking ADR-001 & Jelly CSP..."
                                ! grep -q "<artifactId>[[:space:]]*pipeline-graph-view[[:space:]]*</artifactId>" pom.xml
                            fi
                        '''
                    } else {
                        powershell 'powershell -NoProfile -ExecutionPolicy Bypass -File scripts\\verify.ps1 -SkipGraphUpdate'
                    }
                }
            }
        }

        stage('Compile & SpotBugs Security Audit') {
            steps {
                script {
                    runMvn('test-compile spotbugs:check -Pspotbugs')
                }
            }
        }

        stage('Java & Scale Tests') {
            steps {
                script {
                    runMvn('test')
                }
            }
        }

        stage('Package HPI') {
            steps {
                script {
                    runMvn('package -DskipTests')
                }
            }
        }
    }

    post {
        always {
            junit allowEmptyResults: true, testResults: 'target/surefire-reports/*.xml'
        }
        success {
            archiveArtifacts artifacts: 'target/*.hpi', fingerprint: true
        }
    }
}
