FROM eclipse-temurin:17-jre-jammy

# 音乐导入需要 ffprobe/ffmpeg，对话中的 PDF 正文提取需要 pdftotext。
RUN apt-get update \
    && apt-get install -y --no-install-recommends curl ffmpeg poppler-utils \
    && rm -rf /var/lib/apt/lists/*

ENV TZ=Asia/Shanghai SPRING_PROFILES_ACTIVE=prod
WORKDIR /opt/blog
COPY target/blog-app.jar /opt/blog/blog-app.jar
EXPOSE 8091
ENTRYPOINT ["sh", "-c", "exec java $JAVA_OPTS -jar /opt/blog/blog-app.jar $PARAMS"]
