package br.edu.ifsuldeminas.supermercado.servico;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.MessagingException;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import java.io.InputStream;
import java.io.UnsupportedEncodingException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.KeyStore;
import java.util.Properties;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Envio do e-mail de recuperação de senha via SMTP (Jakarta Mail).
 *
 * Configuração por variáveis de ambiente (ou -D na JVM):
 *   MAIL_USER  conta SMTP (ex.: seuemail@gmail.com)
 *   MAIL_PASS  senha da conta; no Gmail use uma "Senha de app" (exige verificação em 2 etapas)
 *   MAIL_HOST  padrão smtp.gmail.com
 *   MAIL_PORT  padrão 587 (STARTTLS); 465 usa SSL direto
 *   MAIL_FROM  remetente exibido; padrão = MAIL_USER
 */
public class EmailServico {

    private static final Logger LOG = Logger.getLogger(EmailServico.class.getName());

    // Remetente padrão (precisa estar VERIFICADO no Brevo). Pode ser sobrescrito pela variável MAIL_FROM.
    private static final String MAIL_FROM_PADRAO = "supermercadokahi.sistema@gmail.com";

    // Chave da API do Brevo. ATENÇÃO: não coloque a chave real aqui se for subir o código para o GitHub.
    // O ideal é usar a variável de ambiente BREVO_API_KEY (Render). Enquanto este texto não for
    // trocado, ele é ignorado e o sistema usa o SMTP/modo desenvolvimento.
    private static final String BREVO_API_KEY_PADRAO = "chave Brave aqui";

    private EmailServico() {
    }

    public static boolean enviarLinkRecuperacao(String destino, String nomeUsuario, String link, int validadeMinutos) {
        // Hospedagens como o plano gratuito do Render bloqueiam SMTP (portas 25/465/587).
        // Se BREVO_API_KEY existir, o envio é feito por API HTTPS (porta 443), que não é bloqueada.
        final String chaveBrevo = AppConfig.get("BREVO_API_KEY", BREVO_API_KEY_PADRAO);
        if (chaveBrevo != null && !chaveBrevo.isBlank() && !chaveBrevo.equals("chave Brave aqui")) {
            return enviarViaBrevo(chaveBrevo, destino, nomeUsuario, link, validadeMinutos);
        }

        final String usuarioSmtp = AppConfig.get("MAIL_USER", null);
        final String senhaSmtp = AppConfig.get("MAIL_PASS", null);

        if (usuarioSmtp == null || senhaSmtp == null) {
            // Modo desenvolvimento: sem SMTP configurado, mostra o link no log do servidor.
            LOG.warning("[DEV] MAIL_USER/MAIL_PASS não configurados: e-mail NÃO enviado. "
                    + "Link de recuperação para " + destino + ": " + link);
            return false;
        }

        String host = AppConfig.get("MAIL_HOST", "smtp.gmail.com");
        int porta = Integer.parseInt(AppConfig.get("MAIL_PORT", "587"));
        String remetente = AppConfig.get("MAIL_FROM", usuarioSmtp);

        Properties props = new Properties();
        props.put("mail.smtp.host", host);
        props.put("mail.smtp.port", String.valueOf(porta));
        props.put("mail.smtp.auth", "true");
        if (porta == 465) {
            props.put("mail.smtp.ssl.enable", "true");
        } else {
            props.put("mail.smtp.starttls.enable", "true");
            props.put("mail.smtp.starttls.required", "true");
        }
        // Sempre confere se o certificado pertence mesmo ao servidor SMTP (anti "man-in-the-middle")
        props.put("mail.smtp.ssl.checkserveridentity", "true");
        configurarConfiancaTls(props, host);
        props.put("mail.smtp.connectiontimeout", "10000");
        props.put("mail.smtp.timeout", "10000");
        props.put("mail.smtp.writetimeout", "10000");

        Session sessao = Session.getInstance(props, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(usuarioSmtp, senhaSmtp);
            }
        });

        String corpo = montarCorpo(nomeUsuario, link, validadeMinutos);

        try {
            MimeMessage msg = new MimeMessage(sessao);
            msg.setFrom(new InternetAddress(remetente, "Atacado"));
            msg.setRecipients(Message.RecipientType.TO, InternetAddress.parse(destino, false));
            msg.setSubject("Recuperação de senha - Atacado", "UTF-8");
            msg.setText(corpo, "UTF-8");
            Transport.send(msg);
            return true;
        } catch (MessagingException | UnsupportedEncodingException e) {
            // registra a exceção completa (inclui a causa: senha recusada, timeout, TLS, etc.)
            LOG.log(Level.SEVERE, "Falha ao enviar e-mail de recuperação via " + host + ":" + porta + " como "
                    + usuarioSmtp, e);
            return false;
        }
    }

    private static String montarCorpo(String nomeUsuario, String link, int validadeMinutos) {
        return "Olá, " + nomeUsuario + "!\n\n"
                + "Recebemos um pedido para redefinir a senha da sua conta no sistema Atacado.\n"
                + "Para escolher uma nova senha, acesse o link abaixo (válido por " + validadeMinutos
                + " minutos e utilizável uma única vez):\n\n"
                + link + "\n\n"
                + "Se você não fez esse pedido, ignore este e-mail: sua senha continua a mesma.\n";
    }

    /**
     * Envio pela API HTTP do Brevo (https://api.brevo.com/v3/smtp/email).
     * Variáveis: BREVO_API_KEY (chave da API) e MAIL_FROM (remetente JÁ VERIFICADO no Brevo).
     */
    private static boolean enviarViaBrevo(String chave, String destino, String nomeUsuario,
            String link, int validadeMinutos) {
        final String remetente = AppConfig.get("MAIL_FROM", MAIL_FROM_PADRAO);
        String json = "{\"sender\":{\"name\":\"Atacado\",\"email\":\"" + jsonEscape(remetente) + "\"},"
                + "\"to\":[{\"email\":\"" + jsonEscape(destino) + "\"}],"
                + "\"subject\":\"Recuperação de senha - Atacado\","
                + "\"textContent\":\"" + jsonEscape(montarCorpo(nomeUsuario, link, validadeMinutos)) + "\"}";
        try {
            HttpClient cliente = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://api.brevo.com/v3/smtp/email"))
                    .timeout(Duration.ofSeconds(20))
                    .header("accept", "application/json")
                    .header("content-type", "application/json; charset=utf-8")
                    .header("api-key", chave)
                    .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = cliente.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                return true;
            }
            LOG.severe("Brevo recusou o envio. HTTP " + resp.statusCode() + ": " + resp.body());
            return false;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            LOG.log(Level.SEVERE, "Envio via Brevo interrompido", e);
            return false;
        } catch (Exception e) {
            LOG.log(Level.SEVERE, "Falha ao enviar e-mail via API do Brevo", e);
            return false;
        }
    }

    private static String jsonEscape(String t) {
        StringBuilder sb = new StringBuilder(t.length() + 16);
        for (char c : t.toCharArray()) {
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c)); else sb.append(c);
            }
        }
        return sb.toString();
    }

    /**
     * O GlassFish aponta a JVM para o próprio "cacerts.jks" (-Djavax.net.ssl.trustStore), que é antigo e pode
     * não conter a autoridade certificadora do Google, causando "PKIX path building failed".
     * Aqui o envio de e-mail passa a confiar nas CAs do cacerts do JDK (muito mais atualizado),
     * SEM mexer no restante do servidor.
     *
     * Último recurso (inseguro, desligado por padrão): MAIL_TRUST_HOST=true faz o JavaMail aceitar
     * qualquer certificado apresentado por este host. Use só se a rede interceptar o TLS e você não
     * puder importar a CA dela; na prática, só para demonstração.
     */
    private static void configurarConfiancaTls(Properties props, String host) {
        if ("true".equalsIgnoreCase(AppConfig.get("MAIL_TRUST_HOST", "false"))) {
            LOG.warning("MAIL_TRUST_HOST=true: o certificado de " + host + " NÃO será validado (inseguro).");
            props.put("mail.smtp.ssl.trust", host);
            return;
        }
        try {
            Path cacerts = Paths.get(System.getProperty("java.home"), "lib", "security", "cacerts");
            if (!Files.isReadable(cacerts)) {
                LOG.warning("cacerts do JDK não encontrado em " + cacerts + "; usando o truststore padrão da JVM.");
                return;
            }
            KeyStore ks = KeyStore.getInstance(KeyStore.getDefaultType());
            try (InputStream in = Files.newInputStream(cacerts)) {
                ks.load(in, "changeit".toCharArray()); // senha padrão do cacerts do JDK
            }
            TrustManagerFactory tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            tmf.init(ks);
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(null, tmf.getTrustManagers(), null);
            SSLSocketFactory fabrica = ctx.getSocketFactory();
            props.put("mail.smtp.ssl.socketFactory", fabrica);
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Não foi possível carregar o cacerts do JDK; usando o truststore padrão da JVM.", e);
        }
    }
}