FROM node:24-bookworm-slim AS web
WORKDIR /build/web
COPY web/package*.json ./
RUN npm ci --no-audit --no-fund
COPY web/index.html web/vite.config.js ./
COPY web/public public
COPY web/src src
RUN npm run build

FROM eclipse-temurin:25-jdk AS build
WORKDIR /build/server
COPY server/.mvn .mvn
COPY server/mvnw server/pom.xml ./
COPY server/src src
COPY --from=web /build/web/dist /build/web/dist
RUN chmod +x mvnw && ./mvnw -B -ntp package -DskipTests
FROM scratch AS artifact
COPY --from=build /build/server/target/classaegis-server-0.1.0-SNAPSHOT.jar /server.jar
FROM eclipse-temurin:25-jre
WORKDIR /app
ENV JAVA_TOOL_OPTIONS="-Xms64m -Xmx512m -XX:MaxDirectMemorySize=96m -XX:ReservedCodeCacheSize=96m"
RUN mkdir -p /app/secrets /app/logs /app/backups && chown -R 10001:10001 /app
COPY --from=artifact /server.jar /app/server.jar
USER 10001
EXPOSE 8080
ENTRYPOINT ["java","-jar","/app/server.jar"]
