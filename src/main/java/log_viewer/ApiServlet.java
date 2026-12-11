package log_viewer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import javax.servlet.http.HttpServlet;
import javax.servlet.http.HttpServletRequest;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.SecureRandom;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * API da widget, em /wcm_log_viewer/api/*. Toda rota exige usuario com papel admin.
 *
 *   GET sessao                      login do usuario
 *   GET arquivos                    arquivos de log da pasta do servidor
 *   GET info?arquivo=               tamanho e total de linhas
 *   GET linhas?arquivo=&inicio=&quantidade=
 *   GET busca?arquivo=&termo=&regex=&maiusculas=&niveis=&de=&ate=&inicio=&limite=&estado_nivel=&estado_minuto=
 *   GET resumo?arquivo=             ERROR e WARN por horario e agrupados
 *   GET contagem?arquivo=&termo=&regex=&maiusculas=&niveis=&de=&ate=
 *   GET preparar_download?arquivo=&zip=1   token de uso unico, valido por 60 s
 *   GET download?token=
 *
 * Toda rota, menos download, exige o cabecalho X-Log-Viewer: 1, que so o fetch da widget
 * manda: uma imagem ou link plantado em outra pagina (requisicao forjada com o cookie do
 * admin) nao consegue. O download e aberto por link, entao exige o token.
 *
 * Sem sessao: 401; sem papel admin: 403. Nos dois casos a resposta e so o codigo do erro.
 */
public class ApiServlet extends HttpServlet {

    private static final long serialVersionUID = 1L;
    private static final Logger LOG = Logger.getLogger("log_viewer");
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static final int MAXIMO_LINHAS_POR_PEDIDO = 2000;
    private static final int MAXIMO_GRUPOS_RESUMO = 300;
    private static final long PRAZO_RESUMO_MS = 15000;
    private static final long PRAZO_CONTAGEM_MS = 10000;
    private static final Set<String> NIVEIS_VALIDOS = Set.of("ERROR", "WARN", "INFO", "DEBUG", "TRACE");
    static final String CABECALHO_WIDGET = "X-Log-Viewer";
    private static final long VALIDADE_TOKEN_MS = 60_000L;
    /** A mesma leitura do mesmo usuario e arquivo vai para a auditoria no maximo uma vez nesse tempo. */
    private static final long JANELA_AUDITORIA_MS = 30L * 60 * 1000;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    /** Download autorizado: arquivo, formato e de quem, ate a validade. */
    private static final class TokenDownload {
        final String arquivo;
        final boolean zip;
        final String login;
        final long validade;

        TokenDownload(String arquivo, boolean zip, String login, long validade) {
            this.arquivo = arquivo;
            this.zip = zip;
            this.login = login;
            this.validade = validade;
        }
    }

    private static final Map<String, TokenDownload> TOKENS = new LinkedHashMap<String, TokenDownload>(16, 0.75f, false) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, TokenDownload> mais_antigo) {
            return size() > 200;
        }
    };

    private static final Map<String, Long> AUDITADOS = new LinkedHashMap<String, Long>(64, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Long> mais_antigo) {
            return size() > 2000;
        }
    };

    @Override
    protected void doGet(HttpServletRequest requisicao, HttpServletResponse resposta) throws IOException {
        resposta.setHeader("Cache-Control", "no-store");
        resposta.setHeader("X-Content-Type-Options", "nosniff");

        String rota = requisicao.getPathInfo() == null ? "" : requisicao.getPathInfo();
        if (!"/download".equals(rota) && !"1".equals(requisicao.getHeader(CABECALHO_WIDGET))) {
            erro_json(resposta, HttpServletResponse.SC_FORBIDDEN, "requisicao_invalida");
            return;
        }

        AutenticacaoFluig.Resultado usuario;
        try {
            usuario = AutenticacaoFluig.verificar(requisicao);
        } catch (RuntimeException erro) {
            LOG.log(Level.SEVERE, "log_viewer: falha ao conferir a sessao", erro);
            erro_json(resposta, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "falha_autenticacao");
            return;
        }
        if (!usuario.autenticado) {
            erro_json(resposta, HttpServletResponse.SC_UNAUTHORIZED, "nao_autenticado");
            return;
        }
        if (!usuario.admin) {
            erro_json(resposta, HttpServletResponse.SC_FORBIDDEN, "sem_permissao");
            return;
        }

        try {
            switch (rota) {
                case "/sessao":
                    rota_sessao(usuario, resposta);
                    break;
                case "/arquivos":
                    rota_arquivos(resposta);
                    break;
                case "/info":
                    rota_info(requisicao, resposta, usuario);
                    break;
                case "/linhas":
                    rota_linhas(requisicao, resposta, usuario);
                    break;
                case "/busca":
                    rota_busca(requisicao, resposta, usuario);
                    break;
                case "/resumo":
                    rota_resumo(requisicao, resposta, usuario);
                    break;
                case "/contagem":
                    rota_contagem(requisicao, resposta, usuario);
                    break;
                case "/preparar_download":
                    rota_preparar_download(requisicao, resposta, usuario);
                    break;
                case "/download":
                    rota_download(requisicao, resposta, usuario);
                    break;
                default:
                    erro_json(resposta, HttpServletResponse.SC_NOT_FOUND, "rota_inexistente");
            }
        } catch (PedidoInvalido erro) {
            erro_json(resposta, HttpServletResponse.SC_BAD_REQUEST, erro.codigo, erro.getMessage());
        } catch (BuscaLog.RegexInvalida erro) {
            erro_json(resposta, HttpServletResponse.SC_BAD_REQUEST, "regex_invalida", erro.getMessage());
        } catch (Exception | StackOverflowError erro) {
            LOG.log(Level.SEVERE, "log_viewer: falha na rota " + rota, erro);
            if (!resposta.isCommitted()) {
                // Usuario ja confirmado como admin: o tipo do erro ajuda a diagnosticar
                erro_json(resposta, HttpServletResponse.SC_INTERNAL_SERVER_ERROR, "interno", erro.getClass().getSimpleName());
            }
        }
    }

    private void rota_sessao(AutenticacaoFluig.Resultado usuario, HttpServletResponse resposta) throws IOException {
        JsonObject corpo = new JsonObject();
        corpo.addProperty("login", usuario.login);
        corpo.addProperty("admin", true);
        enviar_json(resposta, corpo);
    }

    private void rota_arquivos(HttpServletResponse resposta) throws IOException {
        PastaLog pasta = PastaLog.do_servidor();
        JsonObject corpo = new JsonObject();
        corpo.add("arquivos", GSON.toJsonTree(pasta.listar()));
        enviar_json(resposta, corpo);
    }

    private void rota_info(HttpServletRequest requisicao, HttpServletResponse resposta, AutenticacaoFluig.Resultado usuario) throws IOException {
        Path arquivo = arquivo_pedido(requisicao);
        IndiceLinhas.Retrato retrato = IndiceLinhas.de(arquivo).retrato(0);
        JsonObject corpo = new JsonObject();
        corpo.addProperty("arquivo", arquivo.getFileName().toString());
        corpo.addProperty("bytes", retrato.tamanho);
        corpo.addProperty("total_linhas", retrato.total_linhas);
        corpo.addProperty("geracao", retrato.geracao);
        corpo.addProperty("modificado_em", Files.getLastModifiedTime(arquivo).toInstant().toString());
        enviar_json(resposta, corpo);
        auditar_uma_vez(requisicao, usuario, "leu", arquivo.getFileName().toString(), null);
    }

    private void rota_resumo(HttpServletRequest requisicao, HttpServletResponse resposta, AutenticacaoFluig.Resultado usuario) throws IOException {
        Path arquivo = arquivo_pedido(requisicao);
        auditar_uma_vez(requisicao, usuario, "resumiu", arquivo.getFileName().toString(), null);
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        ResumoLog resumo = ResumoLog.de(arquivo);
        boolean completo = resumo.atualizar(indice, PRAZO_RESUMO_MS);

        JsonObject corpo = new JsonObject();
        corpo.addProperty("completo", completo);
        corpo.addProperty("linhas_processadas", resumo.linhas_processadas());
        corpo.addProperty("total_linhas", indice.total_linhas());
        corpo.addProperty("minutos_por_intervalo", ResumoLog.MINUTOS_POR_INTERVALO);
        corpo.addProperty("total_erros", resumo.total_erros());
        corpo.addProperty("total_avisos", resumo.total_avisos());
        corpo.addProperty("quantidade_grupos", resumo.quantidade_grupos());
        corpo.addProperty("entradas_fora_dos_grupos", resumo.entradas_fora_dos_grupos());

        JsonArray linha_do_tempo = new JsonArray();
        for (int[] intervalo : resumo.linha_do_tempo()) {
            JsonObject item = new JsonObject();
            item.addProperty("i", intervalo[0]);
            item.addProperty("e", intervalo[1]);
            item.addProperty("w", intervalo[2]);
            item.addProperty("l", intervalo[3]);
            linha_do_tempo.add(item);
        }
        corpo.add("linha_do_tempo", linha_do_tempo);
        corpo.add("grupos", GSON.toJsonTree(resumo.principais_grupos(MAXIMO_GRUPOS_RESUMO)));
        enviar_json(resposta, corpo);
    }

    private void rota_linhas(HttpServletRequest requisicao, HttpServletResponse resposta, AutenticacaoFluig.Resultado usuario) throws IOException {
        Path arquivo = arquivo_pedido(requisicao);
        auditar_uma_vez(requisicao, usuario, "leu", arquivo.getFileName().toString(), null);
        int inicio = inteiro(requisicao, "inicio", 0, 0, Integer.MAX_VALUE);
        int quantidade = inteiro(requisicao, "quantidade", 500, 1, MAXIMO_LINHAS_POR_PEDIDO);
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        List<String> linhas = indice.ler(inicio, quantidade);
        FormatoLog.Estado estado = inicio > 0
                ? indice.estado_antes_de(inicio, BuscaLog.LINHAS_ATRAS_DO_CABECALHO)
                : FormatoLog.Estado.DESCONHECIDO;

        JsonArray lista = new JsonArray();
        for (String texto : linhas) {
            FormatoLog.Estado cabecalho = FormatoLog.ler_cabecalho(texto);
            if (cabecalho != null) {
                estado = cabecalho;
            }
            JsonObject linha = new JsonObject();
            linha.addProperty("t", texto);
            linha.addProperty("n", estado.nivel);
            linha.addProperty("c", cabecalho == null);
            lista.add(linha);
        }
        JsonObject corpo = new JsonObject();
        corpo.addProperty("inicio", inicio);
        corpo.addProperty("total_linhas", indice.total_linhas());
        corpo.add("linhas", lista);
        enviar_json(resposta, corpo);
    }

    private void rota_busca(HttpServletRequest requisicao, HttpServletResponse resposta, AutenticacaoFluig.Resultado usuario) throws IOException {
        Path arquivo = arquivo_pedido(requisicao);
        BuscaLog.Criterio criterio = criterio_pedido(requisicao);
        if (criterio.termo.isEmpty() && criterio.niveis.isEmpty() && criterio.minuto_de < 0 && criterio.minuto_ate < 0) {
            throw new PedidoInvalido("criterio_vazio", "informe um termo, um nivel ou um horario");
        }
        criterio.linha_inicial = inteiro(requisicao, "inicio", 0, 0, Integer.MAX_VALUE);
        criterio.limite = inteiro(requisicao, "limite", 200, 1, BuscaLog.LIMITE_MAXIMO);
        criterio.estado_inicial = estado_pedido(requisicao);
        if (criterio.linha_inicial == 0) {
            auditar(requisicao, usuario, "buscou em", arquivo.getFileName().toString(), descrever(criterio));
        }

        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        BuscaLog.Resposta resultado = BuscaLog.buscar(arquivo, indice, criterio);
        JsonObject corpo = new JsonObject();
        JsonArray lista = new JsonArray();
        for (BuscaLog.Resultado item : resultado.resultados) {
            JsonObject linha = new JsonObject();
            linha.addProperty("l", item.numero);
            linha.addProperty("t", item.texto);
            linha.addProperty("n", item.nivel);
            lista.add(linha);
        }
        corpo.add("resultados", lista);
        corpo.addProperty("proxima_linha", resultado.proxima_linha);
        corpo.addProperty("linhas_varridas", resultado.linhas_varridas);
        corpo.addProperty("parou_por", resultado.parou_por);
        corpo.addProperty("linhas_ignoradas", resultado.linhas_ignoradas);
        corpo.addProperty("estado_nivel", resultado.estado_final.nivel);
        corpo.addProperty("estado_minuto", resultado.estado_final.minuto);
        corpo.addProperty("total_linhas", indice.total_linhas());
        enviar_json(resposta, corpo);
    }

    private void rota_contagem(HttpServletRequest requisicao, HttpServletResponse resposta, AutenticacaoFluig.Resultado usuario) throws IOException {
        Path arquivo = arquivo_pedido(requisicao);
        BuscaLog.Criterio criterio = criterio_pedido(requisicao);
        if (criterio.termo.isEmpty() && criterio.niveis.isEmpty()) {
            throw new PedidoInvalido("criterio_vazio", "informe um termo ou um nivel");
        }
        // Um rastreio passa por dezenas de arquivos: uma linha de auditoria por criterio
        auditar_uma_vez(requisicao, usuario, "rastreou", "server.log*", descrever(criterio));
        ContagemLog contagem = ContagemLog.de(arquivo, criterio);
        boolean completo = contagem.atualizar(PRAZO_CONTAGEM_MS);

        JsonObject corpo = new JsonObject();
        corpo.addProperty("arquivo", arquivo.getFileName().toString());
        corpo.addProperty("completo", completo);
        corpo.addProperty("bytes_processados", contagem.bytes_processados());
        corpo.addProperty("bytes", contagem.bytes());
        corpo.addProperty("total", contagem.total());
        corpo.addProperty("primeira_linha", contagem.primeira_linha());
        corpo.addProperty("primeiro_minuto", contagem.primeiro_minuto());
        corpo.addProperty("ultima_linha", contagem.ultima_linha());
        corpo.addProperty("ultimo_minuto", contagem.ultimo_minuto());
        corpo.addProperty("linhas_ignoradas", contagem.linhas_ignoradas());
        enviar_json(resposta, corpo);
    }

    private void rota_preparar_download(HttpServletRequest requisicao, HttpServletResponse resposta, AutenticacaoFluig.Resultado usuario) throws IOException {
        Path arquivo = arquivo_pedido(requisicao);
        byte[] bytes = new byte[24];
        ALEATORIO.nextBytes(bytes);
        StringBuilder token = new StringBuilder();
        for (byte valor : bytes) {
            token.append(String.format("%02x", valor));
        }
        boolean zip = "1".equals(requisicao.getParameter("zip"));
        synchronized (TOKENS) {
            TOKENS.put(token.toString(), new TokenDownload(arquivo.getFileName().toString(), zip, usuario.login,
                    System.currentTimeMillis() + VALIDADE_TOKEN_MS));
        }
        JsonObject corpo = new JsonObject();
        corpo.addProperty("token", token.toString());
        enviar_json(resposta, corpo);
    }

    private void rota_download(HttpServletRequest requisicao, HttpServletResponse resposta, AutenticacaoFluig.Resultado usuario) throws IOException {
        String token = requisicao.getParameter("token");
        TokenDownload pedido;
        synchronized (TOKENS) {
            pedido = token == null ? null : TOKENS.remove(token);
        }
        if (pedido == null || pedido.validade < System.currentTimeMillis() || !pedido.login.equals(usuario.login)) {
            erro_json(resposta, HttpServletResponse.SC_FORBIDDEN, "token_invalido");
            return;
        }
        Path arquivo = PastaLog.do_servidor().resolver(pedido.arquivo);
        if (arquivo == null) {
            throw new PedidoInvalido("arquivo_invalido", "arquivo inexistente ou nao permitido");
        }
        String nome = arquivo.getFileName().toString();
        auditar(requisicao, usuario, "baixou", nome, pedido.zip ? "zip" : null);

        // O arquivo e aberto antes de a resposta comecar: se ele sumiu, sai um erro, nao um zip vazio.
        // O server.log do dia cresce durante a copia: vai so o tamanho do momento da abertura.
        try (FileChannel canal = FileChannel.open(arquivo, StandardOpenOption.READ)) {
            long tamanho = canal.size();
            InputStream entrada = Channels.newInputStream(canal);
            // O nome ja passou pelo padrao de PastaLog: so letras, numeros, ponto, hifen e sublinhado
            if (pedido.zip) {
                resposta.setContentType("application/zip");
                resposta.setHeader("Content-Disposition", "attachment; filename=\"" + nome + ".zip\"");
                try (ZipOutputStream saida_zip = new ZipOutputStream(resposta.getOutputStream())) {
                    saida_zip.putNextEntry(new ZipEntry(nome));
                    copiar(entrada, saida_zip, tamanho);
                    saida_zip.closeEntry();
                }
                return;
            }
            resposta.setContentType("text/plain; charset=UTF-8");
            resposta.setHeader("Content-Disposition", "attachment; filename=\"" + nome + "\"");
            resposta.setContentLengthLong(tamanho);
            try (OutputStream saida = resposta.getOutputStream()) {
                copiar(entrada, saida, tamanho);
            }
        }
    }

    private static void copiar(InputStream entrada, OutputStream saida, long quantidade) throws IOException {
        byte[] bloco = new byte[64 * 1024];
        long restante = quantidade;
        while (restante > 0) {
            int lidos = entrada.read(bloco, 0, (int) Math.min(bloco.length, restante));
            if (lidos < 0) {
                break;
            }
            saida.write(bloco, 0, lidos);
            restante -= lidos;
        }
    }

    // ---- auditoria ----

    /** Registra no server.log quem fez o que, com o IP. Texto do usuario vai limpo (sem quebra de linha). */
    private static void auditar(HttpServletRequest requisicao, AutenticacaoFluig.Resultado usuario,
                                String acao, String arquivo, String detalhe) {
        StringBuilder linha = new StringBuilder("log_viewer: ")
                .append(limpar(usuario.login))
                .append(usuario.codigo_usuario != null && !usuario.codigo_usuario.equals(usuario.login)
                        ? " (" + limpar(usuario.codigo_usuario) + ")" : "")
                .append(" de ").append(limpar(requisicao.getRemoteAddr()));
        String encaminhado = requisicao.getHeader("X-Forwarded-For");
        if (encaminhado != null && !encaminhado.isEmpty()) {
            linha.append(" [X-Forwarded-For ").append(limpar(encaminhado)).append(']');
        }
        linha.append(' ').append(acao).append(' ').append(arquivo);
        if (detalhe != null) {
            linha.append(": ").append(detalhe);
        }
        LOG.info(linha.toString());
    }

    /** Como auditar, mas a mesma combinacao so uma vez por JANELA_AUDITORIA_MS (paginas, repeticoes). */
    private static void auditar_uma_vez(HttpServletRequest requisicao, AutenticacaoFluig.Resultado usuario,
                                        String acao, String arquivo, String detalhe) {
        String chave = usuario.login + '|' + requisicao.getRemoteAddr() + '|' + acao + '|' + arquivo + '|' + detalhe;
        long agora = System.currentTimeMillis();
        synchronized (AUDITADOS) {
            Long ultima = AUDITADOS.get(chave);
            if (ultima != null && agora - ultima < JANELA_AUDITORIA_MS) {
                return;
            }
            AUDITADOS.put(chave, agora);
        }
        auditar(requisicao, usuario, acao, arquivo, detalhe);
    }

    private static String descrever(BuscaLog.Criterio criterio) {
        StringBuilder texto = new StringBuilder();
        texto.append('"').append(limpar(criterio.termo)).append('"');
        if (criterio.regex) {
            texto.append(" regex");
        }
        if (!criterio.niveis.isEmpty()) {
            texto.append(' ').append(String.join(",", new TreeSet<>(criterio.niveis)));
        }
        return texto.toString();
    }

    /** Sem caractere de controle (quebra de linha forjaria linhas no log) e no maximo 200 caracteres. */
    static String limpar(String texto) {
        if (texto == null) {
            return "";
        }
        String limpo = texto.replaceAll("[\\p{Cntrl}\\u2028\\u2029]", " ");
        return limpo.length() > 200 ? limpo.substring(0, 200) + "..." : limpo;
    }

    // ---- apoio ----

    /** Pedido com parametro invalido: vira HTTP 400. */
    static final class PedidoInvalido extends RuntimeException {
        private static final long serialVersionUID = 1L;
        final String codigo;

        PedidoInvalido(String codigo, String mensagem) {
            super(mensagem);
            this.codigo = codigo;
        }
    }

    private static Path arquivo_pedido(HttpServletRequest requisicao) {
        Path arquivo = PastaLog.do_servidor().resolver(requisicao.getParameter("arquivo"));
        if (arquivo == null) {
            throw new PedidoInvalido("arquivo_invalido", "arquivo inexistente ou nao permitido");
        }
        return arquivo;
    }

    /** Estado (nivel, minuto) devolvido pela busca anterior; null se nao veio. */
    private static FormatoLog.Estado estado_pedido(HttpServletRequest requisicao) {
        String minuto = requisicao.getParameter("estado_minuto");
        if (minuto == null || minuto.isEmpty()) {
            return null;
        }
        int valor = inteiro(requisicao, "estado_minuto", -1, -1, 24 * 60 - 1);
        String nivel = requisicao.getParameter("estado_nivel");
        nivel = nivel == null ? null : nivel.trim().toUpperCase(Locale.ROOT);
        return new FormatoLog.Estado(nivel != null && NIVEIS_VALIDOS.contains(nivel) ? nivel : null, valor);
    }

    /** Termo, regex, maiusculas, niveis e horario, iguais na busca e na contagem. */
    private static BuscaLog.Criterio criterio_pedido(HttpServletRequest requisicao) {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        String termo = requisicao.getParameter("termo");
        criterio.termo = termo == null ? "" : termo;
        if (criterio.termo.length() > 500) {
            throw new PedidoInvalido("termo_longo", "termo com mais de 500 caracteres");
        }
        criterio.regex = "1".equals(requisicao.getParameter("regex"));
        criterio.maiusculas = "1".equals(requisicao.getParameter("maiusculas"));
        criterio.niveis = niveis(requisicao.getParameter("niveis"));
        criterio.minuto_de = FormatoLog.minuto_de_texto(requisicao.getParameter("de"));
        criterio.minuto_ate = FormatoLog.minuto_de_texto(requisicao.getParameter("ate"));
        return criterio;
    }

    private static int inteiro(HttpServletRequest requisicao, String nome, int padrao, int minimo, int maximo) {
        String texto = requisicao.getParameter(nome);
        if (texto == null || texto.isEmpty()) {
            return padrao;
        }
        try {
            int valor = Integer.parseInt(texto);
            if (valor < minimo || valor > maximo) {
                throw new PedidoInvalido("parametro_invalido", nome + " fora do intervalo");
            }
            return valor;
        } catch (NumberFormatException erro) {
            throw new PedidoInvalido("parametro_invalido", nome + " nao e numero");
        }
    }

    static Set<String> niveis(String texto) {
        Set<String> niveis = new HashSet<>();
        if (texto == null || texto.isEmpty()) {
            return niveis;
        }
        for (String nivel : texto.split(",")) {
            String normalizado = nivel.trim().toUpperCase(Locale.ROOT);
            if (NIVEIS_VALIDOS.contains(normalizado)) {
                niveis.add(normalizado);
            }
        }
        return niveis;
    }

    private static void enviar_json(HttpServletResponse resposta, JsonObject corpo) throws IOException {
        resposta.setContentType("application/json");
        resposta.setCharacterEncoding("UTF-8");
        resposta.getWriter().write(GSON.toJson(corpo));
    }

    private static void erro_json(HttpServletResponse resposta, int status, String codigo) throws IOException {
        erro_json(resposta, status, codigo, null);
    }

    private static void erro_json(HttpServletResponse resposta, int status, String codigo, String detalhe) throws IOException {
        resposta.setStatus(status);
        JsonObject corpo = new JsonObject();
        corpo.addProperty("erro", codigo);
        if (detalhe != null) {
            corpo.addProperty("detalhe", detalhe);
        }
        enviar_json(resposta, corpo);
    }
}
