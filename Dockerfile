# One image for the API and the worker. SPRING_PROFILES_ACTIVE chooses which one starts.
FROM node:26-alpine AS web
WORKDIR /web
COPY web/package.json web/package-lock.json ./
RUN npm ci --no-fund --no-audit
COPY web/ ./
RUN npm run build

FROM eclipse-temurin:17-jdk-noble AS backend
WORKDIR /backend
COPY backend/.mvn .mvn
COPY backend/mvnw backend/pom.xml ./
RUN ./mvnw -q -B dependency:go-offline
COPY backend/src src
COPY --from=web /web/dist src/main/resources/static
RUN ./mvnw -q -B package -DskipTests

FROM eclipse-temurin:17-jre-noble
RUN useradd --system --no-create-home app
WORKDIR /app
COPY --from=backend /backend/target/account-pulse.jar .
COPY simulator/accounts.json demo-accounts.json
USER app
# Two JVMs, Kafka and PostgreSQL share a $30 per month budget: see docs/deployment.md.
ENV JAVA_TOOL_OPTIONS="-Xmx192m -XX:MaxMetaspaceSize=128m -XX:ReservedCodeCacheSize=48m -XX:+UseSerialGC -Xss512k -XX:+ExitOnOutOfMemoryError"
ENTRYPOINT ["java", "-jar", "account-pulse.jar"]
