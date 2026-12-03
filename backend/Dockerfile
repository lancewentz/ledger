# Back-end image: build the Spring Boot jar with the Maven wrapper, run it on a JRE as a non-root user.

FROM eclipse-temurin:21-jdk AS build
WORKDIR /src
# Dependencies first, so they stay cached until pom.xml changes.
COPY .mvn/ .mvn/
COPY mvnw pom.xml ./
RUN chmod +x mvnw && ./mvnw -B -q dependency:go-offline
COPY src/ src/
# Tests need Docker (Testcontainers) and run in `./mvnw verify` / CI, not inside the image build.
RUN ./mvnw -B -q -DskipTests package && cp target/ledger-*.jar /app.jar

FROM eclipse-temurin:21-jre
RUN useradd --system --uid 10001 ledger
USER ledger
COPY --from=build /app.jar /app/ledger.jar
EXPOSE 8080
ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-jar", "/app/ledger.jar"]
