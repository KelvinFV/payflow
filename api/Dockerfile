FROM eclipse-temurin:25-jdk-alpine AS build
WORKDIR /build
COPY .mvn .mvn
COPY mvnw pom.xml ./
COPY src/main src/main
# O cache guarda o Maven e as dependências entre builds, mesmo quando o pom muda.
# Os testes precisam do Docker e rodam no CI, não aqui.
RUN --mount=type=cache,target=/root/.m2 \
    sh mvnw -B -ntp -Dmaven.test.skip=true package \
    && cp target/payflow-api-*.jar app.jar \
    && java -Djarmode=tools -jar app.jar extract --layers --destination layers

FROM eclipse-temurin:25-jre-alpine
RUN addgroup -S -g 10001 payflow && adduser -S -D -H -u 10001 -G payflow payflow
WORKDIR /app
# Da camada que menos muda para a que mais muda.
COPY --from=build /build/layers/dependencies/ ./
COPY --from=build /build/layers/spring-boot-loader/ ./
COPY --from=build /build/layers/snapshot-dependencies/ ./
COPY --from=build /build/layers/application/ ./
USER 10001:10001
EXPOSE 8080
# Metade do limite do contêiner para o heap; o resto fica para metaspace, threads e buffers.
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=50", "-XX:+ExitOnOutOfMemoryError", "-jar", "app.jar"]
