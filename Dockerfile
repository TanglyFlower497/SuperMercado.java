# ---------- Etapa 1: compila o projeto e gera o WAR ----------
FROM maven:3.9-eclipse-temurin-17 AS build
WORKDIR /app
COPY pom.xml .
RUN mvn -B -q dependency:go-offline
COPY src ./src
RUN mvn -B -q clean package -DskipTests

# ---------- Etapa 2: Tomcat 10.1 + Java 17 ----------
FROM tomcat:10.1-jdk17-temurin

# Fontes: necessárias para o JasperReports (PDF) e o Apache POI (Excel) no Linux
RUN apt-get update \
 && apt-get install -y --no-install-recommends fontconfig fonts-dejavu-core \
 && rm -rf /var/lib/apt/lists/*

# Remove os apps de exemplo do Tomcat e publica o WAR na raiz (https://app.onrender.com/)
RUN rm -rf /usr/local/tomcat/webapps/*
COPY --from=build /app/target/Supermercado.war /usr/local/tomcat/webapps/ROOT.war

# Memória enxuta (plano gratuito do Render tem 512 MB) e modo headless
ENV CATALINA_OPTS="-Xms64m -Xmx320m -Djava.awt.headless=true -Dfile.encoding=UTF-8"

# Script de inicialização: ajusta a porta (variável PORT do Render) e sobe o Tomcat
COPY start.sh /start.sh
RUN sed -i 's/\r$//' /start.sh && chmod +x /start.sh
CMD ["/start.sh"]
