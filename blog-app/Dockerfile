# 基础镜像，可以先执行 docker pull openjdk:17-jdk-slim
FROM openjdk:17-jdk-slim

# MP4 music imports use ffprobe to select the audio codec and ffmpeg to extract it.
RUN apt-get update && apt-get install -y --no-install-recommends ffmpeg \
    && rm -rf /var/lib/apt/lists/*

# 作者
MAINTAINER xiaofuge

# 配置
ENV PARAMS=""

# 时区
ENV TZ=PRC
RUN ln -snf /usr/share/zoneinfo/$TZ /etc/localtime && echo $TZ > /etc/timezone

# 添加应用
ADD target/blog-app.jar /blog-app.jar

ENTRYPOINT ["sh","-c","java -jar $JAVA_OPTS /blog-app.jar $PARAMS"]
