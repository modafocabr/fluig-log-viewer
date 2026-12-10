package log_viewer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Sonda: confirma, no servidor de destino, o que o visualizador de log vai precisar.
 *
 * GET /log_viewer/api/sonda
 *   - sempre: como a autenticacao foi resolvida (sem cookie, sem token);
 *   - so para administrador: pasta de log, arquivos com tamanho e data, dados do no
 *     e as ultimas linhas do server.log.
 */
public class SondaServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;
    private static final int LINHAS_FINAIS = 50;
    private static final int BYTES_FINAIS = 64 * 1024;
    private static final int TAMANHO_MAXIMO_LINHA = 2000;

    private static final Gson GSON = new GsonBuilder().serializeNulls().setPrettyPrinting().create();

    private static final Logger LOG = Logger.getLogger("log_viewer");

    @Override
    protected void doGet(HttpServletRequest requisicao, HttpServletResponse resposta) throws IOException {
        try {
            processar(requisicao, resposta);
        } catch (Throwable erro) {
            // Vai para o server.log com a pilha completa; na resposta, so os tipos e a mensagem curta
            LOG.log(Level.SEVERE, "log_viewer: falha na sonda", erro);
            if (resposta.isCommitted()) {
                return;
            }
            resposta.reset();
            resposta.setStatus(HttpServletResponse.SC_INTERNAL_SERVER_ERROR);
            resposta.setContentType("application/json");
            resposta.setCharacterEncoding("UTF-8");
            resposta.setHeader("Cache-Control", "no-store");
            resposta.getWriter().write(json_de_erro(erro));
        }
    }

    /** Montado a mao, sem Gson, para funcionar mesmo se a falha for no proprio Gson. */
    static String json_de_erro(Throwable erro) {
        StringBuilder causas = new StringBuilder();
        Throwable atual = erro;
        int profundidade = 0;
        while (atual != null && profundidade < 8) {
            if (causas.length() > 0) {
                causas.append(',');
            }
            causas.append('"').append(escapar_json(atual.getClass().getName())).append('"');
            atual = atual.getCause();
            profundidade++;
        }
        String mensagem = erro.getMessage() == null ? "" : erro.getMessage();
        if (mensagem.length() > 300) {
            mensagem = mensagem.substring(0, 300);
        }
        return "{\"erro\":\"" + escapar_json(erro.getClass().getName()) + "\","
                + "\"mensagem\":\"" + escapar_json(mensagem) + "\","
                + "\"cadeia\":[" + causas + "]}";
    }

    private static String escapar_json(String texto) {
        StringBuilder saida = new StringBuilder();
        for (char caractere : texto.toCharArray()) {
            if (caractere == '"' || caractere == '\\') {
                saida.append('\\').append(caractere);
            } else if (caractere < 0x20 || caractere == '<' || caractere == '>' || caractere == '&') {
                saida.append(String.format("\\u%04x", (int) caractere));
            } else {
                saida.append(caractere);
            }
        }
        return saida.toString();
    }

    private void processar(HttpServletRequest requisicao, HttpServletResponse resposta) throws IOException {
        resposta.setContentType("application/json");
        resposta.setCharacterEncoding("UTF-8");
        resposta.setHeader("Cache-Control", "no-store");
        resposta.setHeader("X-Content-Type-Options", "nosniff");

        JsonObject relatorio = new JsonObject();
        relatorio.addProperty("versao_sonda", "0.1.1");
        relatorio.addProperty("gerado_em", Instant.now().toString());

        AutenticacaoFluig.Resultado autenticacao = AutenticacaoFluig.verificar(requisicao);
        relatorio.add("autenticacao", GSON.toJsonTree(autenticacao));
        relatorio.add("container", dados_container(requisicao));

        if (!autenticacao.autenticado) {
            resposta.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            resposta.getWriter().write(GSON.toJson(relatorio));
            return;
        }
        if (!autenticacao.admin) {
            resposta.setStatus(HttpServletResponse.SC_FORBIDDEN);
            resposta.getWriter().write(GSON.toJson(relatorio));
            return;
        }

        relatorio.add("servidor", dados_servidor());
        File pasta_log = pasta_de_log();
        relatorio.add("log", dados_log(pasta_log));
        resposta.getWriter().write(GSON.toJson(relatorio));
    }

    /** Outras formas de saber o usuario, so para comparar com a principal. */
    private static JsonObject dados_container(HttpServletRequest requisicao) {
        JsonObject container = new JsonObject();
        Principal principal = requisicao.getUserPrincipal();
        container.addProperty("user_principal", principal == null ? null : principal.getName());
        container.addProperty("remote_user", requisicao.getRemoteUser());
        container.addProperty("porta_local", requisicao.getLocalPort());
        container.addProperty("esquema", requisicao.getScheme());
        container.addProperty("sdk_fluig_visivel", classe_existe("com.fluig.sdk.api.FluigAPI"));
        container.addProperty("servlet_api", requisicao.getServletContext().getMajorVersion() + "." + requisicao.getServletContext().getMinorVersion());
        container.addProperty("servidor_aplicacao", requisicao.getServletContext().getServerInfo());
        return container;
    }

    private static JsonObject dados_servidor() {
        JsonObject servidor = new JsonObject();
        servidor.addProperty("no", System.getProperty("jboss.node.name"));
        servidor.addProperty("nome_servidor", System.getProperty("jboss.server.name"));
        try {
            servidor.addProperty("host", InetAddress.getLocalHost().getHostName());
        } catch (Exception erro) {
            servidor.addProperty("host", (String) null);
        }
        servidor.addProperty("java", System.getProperty("java.version"));
        servidor.addProperty("sistema", System.getProperty("os.name"));
        servidor.addProperty("codificacao_padrao", Charset.defaultCharset().name());
        servidor.addProperty("fuso", java.util.TimeZone.getDefault().getID());
        servidor.addProperty("jboss_server_log_dir", System.getProperty("jboss.server.log.dir"));
        servidor.addProperty("jboss_server_base_dir", System.getProperty("jboss.server.base.dir"));
        return servidor;
    }

    private static File pasta_de_log() {
        String pasta = System.getProperty("jboss.server.log.dir");
        if (pasta == null || pasta.isEmpty()) {
            String base = System.getProperty("jboss.server.base.dir");
            if (base == null) {
                return null;
            }
            pasta = base + File.separator + "log";
        }
        return new File(pasta);
    }

    private static JsonObject dados_log(File pasta_log) {
        JsonObject log = new JsonObject();
        if (pasta_log == null) {
            log.addProperty("erro", "pasta de log nao encontrada nas propriedades do servidor");
            return log;
        }
        log.addProperty("pasta", pasta_log.getAbsolutePath());
        log.addProperty("pasta_existe", pasta_log.isDirectory());
        log.addProperty("pasta_legivel", pasta_log.canRead());

        File[] arquivos = pasta_log.listFiles(File::isFile);
        JsonArray lista = new JsonArray();
        if (arquivos != null) {
            Arrays.sort(arquivos, Comparator.comparingLong(File::lastModified).reversed());
            for (File arquivo : arquivos) {
                JsonObject item = new JsonObject();
                item.addProperty("nome", arquivo.getName());
                item.addProperty("bytes", arquivo.length());
                item.addProperty("modificado_em", Instant.ofEpochMilli(arquivo.lastModified()).toString());
                item.addProperty("legivel", arquivo.canRead());
                lista.add(item);
            }
        }
        log.addProperty("quantidade_arquivos", lista.size());
        log.add("arquivos", lista);

        File server_log = new File(pasta_log, "server.log");
        if (server_log.isFile() && server_log.canRead()) {
            try {
                log.add("ultimas_linhas_server_log", ultimas_linhas(server_log));
            } catch (IOException erro) {
                log.addProperty("erro_leitura", erro.getClass().getSimpleName() + " " + erro.getMessage());
            }
        } else {
            log.addProperty("erro_leitura", "server.log nao encontrado ou sem permissao");
        }
        return log;
    }

    /** Le so o fim do arquivo, sem carregar tudo na memoria. */
    private static JsonArray ultimas_linhas(File arquivo) throws IOException {
        byte[] bytes;
        long inicio;
        try (RandomAccessFile leitor = new RandomAccessFile(arquivo, "r")) {
            long tamanho = leitor.length();
            inicio = Math.max(0, tamanho - BYTES_FINAIS);
            bytes = new byte[(int) (tamanho - inicio)];
            leitor.seek(inicio);
            leitor.readFully(bytes);
        }
        String texto = new String(bytes, StandardCharsets.UTF_8);
        String[] partes = texto.split("\r?\n");
        List<String> linhas = new ArrayList<>(Arrays.asList(partes));
        // A primeira linha pode ter sido cortada no meio
        if (inicio > 0 && !linhas.isEmpty()) {
            linhas.remove(0);
        }
        int primeira = Math.max(0, linhas.size() - LINHAS_FINAIS);
        JsonArray resultado = new JsonArray();
        for (String linha : linhas.subList(primeira, linhas.size())) {
            resultado.add(linha.length() > TAMANHO_MAXIMO_LINHA ? linha.substring(0, TAMANHO_MAXIMO_LINHA) : linha);
        }
        return resultado;
    }

    private static boolean classe_existe(String nome) {
        try {
            Class.forName(nome, false, Thread.currentThread().getContextClassLoader());
            return true;
        } catch (Throwable erro) {
            return false;
        }
    }
}
