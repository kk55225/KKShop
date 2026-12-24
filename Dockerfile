FROM node:22-bookworm-slim AS ui
WORKDIR /build/web
COPY web/package*.json ./
RUN npm ci
COPY web/ ./
RUN npm run build

FROM maven:3.9-eclipse-temurin-21 AS build
WORKDIR /build
COPY pom.xml .
COPY src/ src/
COPY --from=ui /build/src/main/resources/static/ src/main/resources/static/
RUN mvn -B -ntp verify

FROM eclipse-temurin:21-jre
WORKDIR /opt/shop
COPY --from=build /build/target/kkshop.jar shop.jar
USER 10001:10001
EXPOSE 4180
ENTRYPOINT ["java","-jar","shop.jar"]
