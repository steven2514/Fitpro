FROM maven:3.9-eclipse-temurin-21@sha256:99e61abcff91a9b1333463bd8451fb18495d6eba9250ac66a338b518f8278320 AS build
WORKDIR /app
COPY pom.xml ./
RUN mvn -B -ntp dependency:go-offline
COPY src ./src
RUN mvn -B -ntp package -DskipTests

FROM eclipse-temurin:21.0.13.1_2-jre@sha256:6685f53f44eb3e4878625c6995e05384066e9d400df2eb18fcc7888740492ec7 AS runtime-base
RUN apt-get update && apt-get install -y --only-upgrade libc-bin libc-gconv-modules-extra libc6 locales \
    && for package in libc-bin libc-gconv-modules-extra libc6 locales; do \
        dpkg --compare-versions "$(dpkg-query -W -f='${Version}' "$package")" ge 2.43-2ubuntu2.8 || exit 1; \
    done && rm -rf /var/lib/apt/lists/*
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
