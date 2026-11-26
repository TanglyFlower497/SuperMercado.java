#!/bin/sh
# O Render informa a porta pela variável PORT; o Tomcat passa a escutar nela.
sed -i "s/port=\"8080\"/port=\"${PORT:-8080}\"/" /usr/local/tomcat/conf/server.xml
exec catalina.sh run
