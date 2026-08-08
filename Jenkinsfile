def VERSION

pipeline {
    agent any
    environment {
        GIT_HASH = GIT_COMMIT.take(8)
    }
    stages {
        stage('Version') {
            steps {
                script {
                    if (env.TAG_NAME) {
                        VERSION = "${TAG_NAME.replaceAll('/', '-')}"
                    } else {
                        // Match the BoatLabs plugin fleet: <branch>-<build#> (no git hash),
                        // so bin/ci.sh + bin/deploy.sh can resolve/delete the jar by exact name.
                        VERSION = "${BRANCH_NAME.replaceAll('/', '-')}-${BUILD_NUMBER}"
                    }
                }
            }
        }
        stage('Build') {
            steps {
                script {
                    sh 'chmod +x gradlew'
                    sh "./gradlew -Pversion=${VERSION} clean build"
                    archiveArtifacts artifacts: "build/libs/*.jar", fingerprint: true
                }
            }
        }
    }
}