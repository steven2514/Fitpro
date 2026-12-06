FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /app
COPY pom.xml ./
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
RUN mvn -B -ntp package -DskipTests

FROM eclipse-temurin:21-jre AS runtime-base
WORKDIR /app
USER 10001:10001
ENV JAVA_TOOL_OPTIONS="-XX:MaxRAMPercentage=75"
ENV SPRING_PROFILES_ACTIVE=prod
ENV PORT=8080
EXPOSE 8080
ENTRYPOINT ["java","-jar","app.jar"]

FROM runtime-base AS from-jar
COPY --chown=10001:10001 target/fitpro-1.0.0.jar app.jar

FROM runtime-base AS runtime
COPY --from=build --chown=10001:10001 /app/target/fitpro-1.0.0.jar app.jar
