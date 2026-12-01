FROM eclipse-temurin:25.0.1_8-jdk-noble AS build
WORKDIR /workspace
COPY .mvn .mvn
COPY mvnw pom.xml ./
# Resolve dependencies in a separate layer so source edits do not re-download them
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q dependency:go-offline
COPY config config
COPY src src
RUN --mount=type=cache,target=/root/.m2 ./mvnw -B -q -DskipTests package \
    && mv target/*.jar target/app.jar \
    && java -Djarmode=tools -jar target/*.jar extract --layers --destination /workspace/extracted

FROM eclipse-temurin:25.0.1_8-jre-noble
RUN groupadd --system app && useradd --system --gid app --no-create-home app
WORKDIR /app
COPY --from=build --chown=app:app /workspace/extracted/dependencies/ ./
COPY --from=build --chown=app:app /workspace/extracted/spring-boot-loader/ ./
COPY --from=build --chown=app:app /workspace/extracted/snapshot-dependencies/ ./
COPY --from=build --chown=app:app /workspace/extracted/application/ ./
USER app
EXPOSE 8080
# The JRE image has neither curl nor wget: probe readiness (includes the DB) on the main port with bash /dev/tcp.
# The management port is loopback-only and is not needed here.
HEALTHCHECK --interval=15s --timeout=3s --start-period=40s --retries=3 \
  CMD ["bash", "-c", "exec 3<>/dev/tcp/127.0.0.1/8080 && printf 'GET /actuator/health/readiness HTTP/1.0\\r\\n\\r\\n' >&3 && head -n1 <&3 | grep -q ' 200 '"]
# exec form: java is PID 1 and receives SIGTERM for graceful shutdown
ENTRYPOINT ["java", "-jar", "app.jar"]
