FROM maven:3.9-eclipse-temurin-21-noble AS build

WORKDIR /build

# Önce sadece pom.xml: kod değişse de pom aynıysa alttaki bağımlılık katmanı önbellekten gelir
COPY pom.xml .

# Bağımlılıklar image katmanına (/root/.m2) iner.
# Cache mount KULLANILMIYOR: CI'da cache mount saklanmıyor, katman ise type=gha ile saklanıyor
RUN mvn -B -ntp dependency:go-offline

COPY src ./src

# Derle ve paketle (testler CI'daki "Derle ve test et" işinde zaten koşuyor)
RUN mvn -B -ntp package -Dmaven.test.skip=true \
 && cp target/*.jar app.jar \
 && java -Djarmode=tools -jar app.jar extract --layers --launcher --destination extracted


FROM eclipse-temurin:21-jre-noble AS runtime

# Uygulama root olarak çalışmasın
RUN groupadd --system spring \
    && useradd --system --gid spring --no-create-home spring

WORKDIR /app

# Az değişenden çok değişene: kütüphaneler önce, kendi kodumuz en son
COPY --from=build /build/extracted/dependencies/ ./
COPY --from=build /build/extracted/spring-boot-loader/ ./
COPY --from=build /build/extracted/snapshot-dependencies/ ./
COPY --from=build /build/extracted/application/ ./

USER spring:spring

EXPOSE 8080

ENTRYPOINT ["java", "-XX:MaxRAMPercentage=75", "-XX:+ExitOnOutOfMemoryError", "org.springframework.boot.loader.launch.JarLauncher"]