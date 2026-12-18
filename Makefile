IMAGE := maven:3.9-eclipse-temurin-17
M2_VOL := jenkins-plugin-m2
MVN_HTTP_FLAGS := -Dmaven.resolver.transport=wagon -Dmaven.wagon.http.retryHandler.count=5 -Dmaven.wagon.httpconnectionManager.ttlSeconds=25
DOCKER_MVN := docker run --rm -v "$(CURDIR):/workspace" -v $(M2_VOL):/root/.m2 -w /workspace $(IMAGE) mvn $(MVN_HTTP_FLAGS)

.PHONY: package test compile clean verify spotbugs warmup

package:
	$(DOCKER_MVN) package

test:
	$(DOCKER_MVN) test

compile:
	$(DOCKER_MVN) test-compile

verify:
	$(DOCKER_MVN) verify

spotbugs:
	$(DOCKER_MVN) compile spotbugs:check -Pspotbugs

warmup:
	$(DOCKER_MVN) dependency:resolve-plugins dependency:go-offline

clean:
	$(DOCKER_MVN) clean
