FROM eclipse-temurin:17-jre-alpine
WORKDIR /app
RUN addgroup -S spring && adduser -S spring -G spring && mkdir -p /app/logs && chown -R spring:spring /app
COPY --chown=spring:spring ranking-service/target/*.jar app.jar
USER spring:spring
EXPOSE 8088
ENTRYPOINT ["java", "-jar", "app.jar"]
