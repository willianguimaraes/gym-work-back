# Imagem de produção da API (usada no Render; funciona em qualquer host com Docker).
# Build: docker build -t gym-work-api .
# Os testes rodam no CI/local (precisam do Docker para o Testcontainers); aqui só empacota.

FROM eclipse-temurin:17.0.16_8-jdk-jammy AS build
WORKDIR /app
COPY .mvn .mvn
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -q -B dependency:go-offline
COPY src src
RUN ./mvnw -q -B package -DskipTests && cp target/gym-work-api-*.jar app.jar

FROM eclipse-temurin:17.0.16_8-jre-jammy
WORKDIR /app
RUN useradd --system --uid 1001 gymwork && mkdir -p /data/photos && chown gymwork /data/photos
COPY --from=build /app/app.jar app.jar
USER gymwork

ENV SPRING_PROFILES_ACTIVE=prod \
    STORAGE_DIR=/data/photos \
    # pouca memória (512 MB no plano grátis): heap limitado, GC simples e partida mais rápida
    JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=70 -XX:+UseSerialGC -XX:TieredStopAtLevel=1 -Xss512k -XX:+ExitOnOutOfMemoryError"

EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]
