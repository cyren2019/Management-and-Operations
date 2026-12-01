# syntax=docker/dockerfile:1.7
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build

COPY backend/pom.xml backend/pom.xml
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -f backend/pom.xml -DskipTests dependency:go-offline

COPY backend/src backend/src
COPY db/migration db/migration
RUN --mount=type=cache,target=/root/.m2 \
    mvn -B -q -f backend/pom.xml -DskipTests package

FROM eclipse-temurin:21-jre
WORKDIR /app

RUN apt-get update \
    && apt-get install -y --no-install-recommends curl tzdata \
    && rm -rf /var/lib/apt/lists/* \
    && groupadd -r ops \
    && useradd -r -g ops ops \
    && mkdir -p /data/attachments \
    && chown -R ops:ops /app /data

COPY --from=build /build/backend/target/ops-backend-0.1.0-SNAPSHOT.jar app.jar

USER ops
EXPOSE 10080
ENV JAVA_OPTS="-XX:MaxRAMPercentage=70 -Duser.timezone=Asia/Shanghai"
ENTRYPOINT ["sh", "-c", "java $JAVA_OPTS -jar /app/app.jar"]
