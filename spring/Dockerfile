FROM eclipse-temurin:21-jre-alpine
WORKDIR /app

COPY build/libs/*.jar app.jar

EXPOSE 8080

# YouTube가 바뀌어 재생목록 가져오기가 실패하면 이 버전을 올릴 것 (https://pypi.org/project/yt-dlp/)
ARG YT_DLP_VERSION=2026.12.12
RUN apk add --no-cache python3 py3-pip \
    && pip install --no-cache-dir --break-system-packages "yt-dlp==${YT_DLP_VERSION}"

ENTRYPOINT ["java", "-jar", "-Xms256m", "-Xmx1024m", "-Duser.timezone=Asia/Seoul", "app.jar"]