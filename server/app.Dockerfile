# Backend: mit Maven bauen, mit schlanker Java-Laufzeit und ohne Root-Rechte betreiben
FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY backend/pom.xml .
RUN mvn -q -B dependency:go-offline
COPY backend/src src
COPY fh-plugin /fh-plugin
RUN mvn -q -B package -Dmaven.test.skip=true

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 vornfahren && mkdir -p /data && chown vornfahren /data
COPY --from=build /build/target/*.jar /app/app.jar
USER vornfahren
ENV IMPORT_DIR=/data/imports MEDIA_DIR=/data/media
EXPOSE 8090
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-jar", "/app/app.jar"]
