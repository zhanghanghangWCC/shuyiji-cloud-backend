FROM eclipse-temurin:21-jre-jammy
WORKDIR /app
COPY shuyiji.jar /app/shuyiji.jar
ENV PORT=80 SPRING_PROFILES_ACTIVE=cloud
EXPOSE 80
ENTRYPOINT ["java","-XX:MaxRAMPercentage=70.0","-jar","/app/shuyiji.jar"]
