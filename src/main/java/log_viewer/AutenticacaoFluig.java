package log_viewer;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.servlet.http.HttpServletRequest;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Confere no proprio Fluig quem e o usuario da requisicao e se ele e administrador.
 *
 * Como funciona: o cookie de sessao que o navegador mandou para a widget e repassado,
 * so para o endereco local (127.0.0.1), as APIs publicas do Fluig:
 *   1. GET  /api/public/2.0/users/getCurrent       (quem esta logado)
 *   2. POST /api/public/ecm/dataset/datasets       (colleague.adminUser desse login)
 *
 * Nada aqui confia no que o navegador diz: login e admin vem sempre do Fluig.
 * O cookie nunca e gravado em log nem devolvido na resposta.
 */
public final class AutenticacaoFluig {

    private static final int TEMPO_LIMITE_MS = 8000;
    private static final int TAMANHO_MAXIMO_RESPOSTA = 1024 * 1024;
    private static final String CAMINHO_USUARIO_ATUAL = "/api/public/2.0/users/getCurrent";
    private static final String CAMINHO_DATASETS = "/api/public/ecm/dataset/datasets";

    private AutenticacaoFluig() {
    }

    /** Resposta HTTP simples: status e corpo em texto. */
    private static final class RespostaHttp {
        final int status;
        final String corpo;

        RespostaHttp(int status, String corpo) {
            this.status = status;
            this.corpo = corpo;
        }
    }

    /*
     * HttpURLConnection (modulo java.base) e nao java.net.http.HttpClient: o WildFly 18
     * do Fluig isola os modulos do JDK por deployment e o java.net.http pode nao estar visivel.
     */
    private static RespostaHttp chamar(String metodo, String url, String cookies, String corpo_json) throws IOException {
        HttpURLConnection conexao = (HttpURLConnection) new URL(url).openConnection();
        try {
            conexao.setRequestMethod(metodo);
            conexao.setInstanceFollowRedirects(false);
            conexao.setUseCaches(false);
            conexao.setConnectTimeout(TEMPO_LIMITE_MS);
            conexao.setReadTimeout(TEMPO_LIMITE_MS);
            conexao.setRequestProperty("Cookie", cookies);
            conexao.setRequestProperty("Accept", "application/json");
            if (corpo_json != null) {
                byte[] bytes = corpo_json.getBytes(StandardCharsets.UTF_8);
                conexao.setDoOutput(true);
                conexao.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
                conexao.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream saida = conexao.getOutputStream()) {
                    saida.write(bytes);
                }
            }
            int status = conexao.getResponseCode();
            InputStream entrada = status >= 400 ? conexao.getErrorStream() : conexao.getInputStream();
            return new RespostaHttp(status, ler_tudo(entrada));
        } finally {
            conexao.disconnect();
        }
    }

    private static String ler_tudo(InputStream entrada) throws IOException {
        if (entrada == null) {
            return "";
        }
        try (InputStream fluxo = entrada) {
            ByteArrayOutputStream acumulado = new ByteArrayOutputStream();
            byte[] bloco = new byte[8192];
            int lidos;
            while ((lidos = fluxo.read(bloco)) != -1) {
                if (acumulado.size() + lidos > TAMANHO_MAXIMO_RESPOSTA) {
                    throw new IOException("resposta maior que o limite");
                }
                acumulado.write(bloco, 0, lidos);
            }
            return new String(acumulado.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** Resultado da verificacao, com o diagnostico de cada tentativa (sem dado sensivel). */
    public static final class Resultado {
        public boolean autenticado;
        public boolean admin;
        /** false quando a consulta de admin falhou (rede, dataset): a resposta nao vai para o cache. */
        public boolean admin_conclusivo;
        public String login;
        public String codigo_usuario;
        public String empresa;
        public String endereco_usado;
        public List<String> campos_usuario_atual = new ArrayList<>();
        public List<String> tentativas = new ArrayList<>();
    }

    /**
     * Resultado guardado pela impressao (SHA-256) do cookie, nunca pelo cookie: 30 s para
     * sessao conferida (logout ou papel retirado valem em ate 30 s) e 5 s para "sem sessao"
     * (cookie invalido repetido nao gera uma chamada ao Fluig a cada pedido).
     */
    private static final long VALIDADE_CACHE_MS = 30_000L;
    private static final long VALIDADE_SEM_SESSAO_MS = 5_000L;
    private static final int MAXIMO_CACHE = 500;

    private static final class Guardado {
        final Resultado resultado;
        final long validade;

        Guardado(Resultado resultado, long validade) {
            this.resultado = resultado;
            this.validade = validade;
        }
    }

    /** Cheio, sai o mais antigo (e nao o cache inteiro, que obrigaria todos a conferir de novo). */
    private static final Map<String, Guardado> CACHE = new LinkedHashMap<String, Guardado>(64, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Guardado> mais_antigo) {
            return size() > MAXIMO_CACHE;
        }
    };

    public static Resultado verificar(HttpServletRequest requisicao) {
        String cookies = requisicao.getHeader("Cookie");
        if (cookies == null || cookies.isEmpty()) {
            Resultado resultado = new Resultado();
            resultado.tentativas.add("sem cookie de sessao na requisicao");
            return resultado;
        }
        String chave = impressao(cookies);
        long agora = System.currentTimeMillis();
        synchronized (CACHE) {
            Guardado guardado = CACHE.get(chave);
            if (guardado != null && guardado.validade > agora) {
                return guardado.resultado;
            }
        }
        Resultado resultado = verificar_no_fluig(requisicao, cookies);
        long validade = 0;
        if (!resultado.autenticado) {
            validade = VALIDADE_SEM_SESSAO_MS;
        } else if (resultado.admin_conclusivo) {
            validade = VALIDADE_CACHE_MS;
        }
        if (validade > 0) {
            synchronized (CACHE) {
                CACHE.put(chave, new Guardado(resultado, System.currentTimeMillis() + validade));
            }
        }
        return resultado;
    }

    private static String impressao(String texto) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(texto.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexadecimal = new StringBuilder();
            for (byte valor : hash) {
                hexadecimal.append(String.format("%02x", valor));
            }
            return hexadecimal.toString();
        } catch (NoSuchAlgorithmException erro) {
            throw new IllegalStateException(erro);
        }
    }

    private static Resultado verificar_no_fluig(HttpServletRequest requisicao, String cookies) {
        Resultado resultado = new Resultado();
        for (String endereco_base : enderecos_locais(requisicao)) {
            JsonObject usuario = buscar_usuario_atual(endereco_base, cookies, resultado);
            if (usuario == null) {
                continue;
            }
            resultado.endereco_usado = endereco_base;
            resultado.autenticado = true;
            for (String chave : usuario.keySet()) {
                resultado.campos_usuario_atual.add(chave);
            }
            resultado.login = texto(usuario, "login");
            resultado.codigo_usuario = texto(usuario, "code");
            resultado.empresa = texto(usuario, "tenantId");
            resultado.admin = consultar_admin(endereco_base, cookies, resultado);
            return resultado;
        }
        return resultado;
    }

    /** So enderecos locais: o Host da requisicao nao e usado, para nao mandar o cookie a outro lugar. */
    private static Set<String> enderecos_locais(HttpServletRequest requisicao) {
        // 8080 primeiro: no Fluig cloud a porta local da requisicao e 443 (HTTPS) e recusa HTTP
        Set<String> enderecos = new LinkedHashSet<>();
        enderecos.add("http://127.0.0.1:8080");
        enderecos.add("http://127.0.0.1:" + requisicao.getLocalPort());
        return enderecos;
    }

    private static JsonObject buscar_usuario_atual(String endereco_base, String cookies, Resultado resultado) {
        String url = endereco_base + CAMINHO_USUARIO_ATUAL;
        try {
            RespostaHttp resposta = chamar("GET", url, cookies, null);
            resultado.tentativas.add("getCurrent em " + endereco_base + ": HTTP " + resposta.status);
            if (resposta.status != 200) {
                return null;
            }
            JsonElement corpo = JsonParser.parseString(resposta.corpo);
            if (!corpo.isJsonObject()) {
                resultado.tentativas.add("getCurrent em " + endereco_base + ": resposta nao e JSON de objeto");
                return null;
            }
            JsonObject objeto = corpo.getAsJsonObject();
            JsonElement conteudo = objeto.get("content");
            if (conteudo != null && conteudo.isJsonObject()) {
                return conteudo.getAsJsonObject();
            }
            resultado.tentativas.add("getCurrent em " + endereco_base + ": sem campo content");
            return null;
        } catch (Exception erro) {
            resultado.tentativas.add("getCurrent em " + endereco_base + ": " + erro.getClass().getSimpleName() + " " + mensagem(erro));
            return null;
        }
    }

    /** Le colleague.adminUser do proprio usuario, com a sessao dele. */
    private static boolean consultar_admin(String endereco_base, String cookies, Resultado resultado) {
        String[][] filtros = {
                {"login", resultado.login},
                {"colleaguePK.colleagueId", resultado.codigo_usuario}
        };
        for (String[] filtro : filtros) {
            String campo = filtro[0];
            String valor = filtro[1];
            if (valor == null || valor.isEmpty()) {
                continue;
            }
            JsonObject corpo = new JsonObject();
            corpo.addProperty("name", "colleague");
            JsonArray campos = new JsonArray();
            campos.add("colleaguePK.colleagueId");
            campos.add("login");
            campos.add("adminUser");
            corpo.add("fields", campos);
            JsonObject restricao = new JsonObject();
            restricao.addProperty("_field", campo);
            restricao.addProperty("_initialValue", valor);
            restricao.addProperty("_finalValue", valor);
            restricao.addProperty("_type", 1);
            JsonArray restricoes = new JsonArray();
            restricoes.add(restricao);
            corpo.add("constraints", restricoes);

            try {
                RespostaHttp resposta = chamar("POST", endereco_base + CAMINHO_DATASETS, cookies, corpo.toString());
                resultado.tentativas.add("colleague por " + campo + ": HTTP " + resposta.status);
                if (resposta.status != 200) {
                    continue;
                }
                JsonObject conteudo = JsonParser.parseString(resposta.corpo).getAsJsonObject().getAsJsonObject("content");
                JsonArray linhas = conteudo == null ? null : conteudo.getAsJsonArray("values");
                if (linhas == null || linhas.size() != 1) {
                    resultado.tentativas.add("colleague por " + campo + ": " + (linhas == null ? "sem values" : linhas.size() + " linhas"));
                    continue;
                }
                String admin_usuario = texto(linhas.get(0).getAsJsonObject(), "adminUser");
                resultado.tentativas.add("colleague por " + campo + ": adminUser=" + admin_usuario);
                resultado.admin_conclusivo = true;
                return "true".equalsIgnoreCase(admin_usuario);
            } catch (Exception erro) {
                resultado.tentativas.add("colleague por " + campo + ": " + erro.getClass().getSimpleName() + " " + mensagem(erro));
            }
        }
        return false;
    }

    private static String texto(JsonObject objeto, String chave) {
        JsonElement valor = objeto.get(chave);
        if (valor == null || valor.isJsonNull()) {
            return null;
        }
        return valor.isJsonPrimitive() ? valor.getAsString() : valor.toString();
    }

    private static String mensagem(Exception erro) {
        String texto = erro.getMessage();
        if (texto == null) {
            return "";
        }
        return texto.length() > 200 ? texto.substring(0, 200) : texto;
    }
}
