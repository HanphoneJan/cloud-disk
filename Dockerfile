FROM eclipse-temurin:21-jre-alpine AS builder
RUN addgroup -S clouddisk && adduser -S clouddisk -G clouddisk

FROM builder
ARG MODULE
ARG JVM_OPTS="-Xms128m -Xmx256m"

WORKDIR /app
COPY ${MODULE}/target/*.jar app.jar

ENV JVM_OPTS=${JVM_OPTS}
USER clouddisk

EXPOSE 8080
ENTRYPOINT exec java ${JVM_OPTS} --enable-preview -jar app.jar
