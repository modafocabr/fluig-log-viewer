package log_viewer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Resumo de um arquivo de log: ERROR e WARN por intervalo de tempo (linha do tempo)
 * e agrupados por assinatura (nivel, categoria e mensagem sem numeros e ids).
 *
 * A varredura e incremental e fica em cache: no server.log atual, cada pedido le so o
 * trecho novo. Cada pedido tem prazo; quando ele acaba, o resumo volta parcial e o
 * proximo pedido continua de onde parou.
 */
public final class ResumoLog {

    public static final int MINUTOS_POR_INTERVALO = 10;
    public static final int INTERVALOS = 24 * 60 / MINUTOS_POR_INTERVALO;
    static final int MAXIMO_GRUPOS = 5000;
    static final int TAMANHO_MAXIMO_MENSAGEM = 500;
    private static final int TAMANHO_MAXIMO_CHAVE_BUSCA = 120;
    private static final int TAMANHO_MINIMO_CHAVE_BUSCA = 12;
    private static final int TAMANHO_BLOCO = 1 << 20;
    private static final int BYTES_MAXIMOS_LINHA = 64 * 1024;

    // Ids longos (hex, uuid) antes dos numeros, senao viram varios '#'
    private static final Pattern ID_LONGO = Pattern.compile("\\b[0-9a-fA-F][0-9a-fA-F-]{7,}\\b");
    private static final Pattern NUMERO = Pattern.compile("\\d+");
    private static final Pattern ESPACOS = Pattern.compile("\\s+");

    private static final Map<String, ResumoLog> CACHE = new LinkedHashMap<String, ResumoLog>(8, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ResumoLog> mais_antigo) {
            return size() > 4;
        }
    };

    /** Um grupo de entradas com a mesma assinatura. */
    public static final class Grupo {
        public final String nivel;
        public final String categoria;
        public final String mensagem;
        public final String chave_busca;
        public int total;
        public int primeira_linha;
        public int ultima_linha;
        public int primeiro_minuto;
        public int ultimo_minuto;

        Grupo(String nivel, String categoria, String mensagem, String chave_busca, int linha, int minuto) {
            this.nivel = nivel;
            this.categoria = categoria;
            this.mensagem = mensagem;
            this.chave_busca = chave_busca;
            this.primeira_linha = linha;
            this.primeiro_minuto = minuto;
        }

        Grupo copia() {
            Grupo copia = new Grupo(nivel, categoria, mensagem, chave_busca, primeira_linha, primeiro_minuto);
            copia.total = total;
            copia.ultima_linha = ultima_linha;
            copia.ultimo_minuto = ultimo_minuto;
            return copia;
        }
    }

    /** Uma entrada de log ja separada em partes. */
    static final class Entrada {
        final String nivel;
        final String categoria;
        final String mensagem;
        final int minuto;

        Entrada(String nivel, String categoria, String mensagem, int minuto) {
            this.nivel = nivel;
            this.categoria = categoria;
            this.mensagem = mensagem;
            this.minuto = minuto;
        }
    }

    private final Path arquivo;
    private final IdentidadeArquivo identidade = new IdentidadeArquivo();
    private long posicao;
    private int linhas_processadas;
    private final int[] erros = new int[INTERVALOS];
    private final int[] avisos = new int[INTERVALOS];
    private final int[] primeira_linha_intervalo = new int[INTERVALOS];
    private final Map<String, Grupo> grupos = new LinkedHashMap<>();
    private int total_erros;
    private int total_avisos;
    private int entradas_fora_dos_grupos;

    private ResumoLog(Path arquivo) {
        this.arquivo = arquivo;
        zerar();
    }

    public static ResumoLog de(Path arquivo) {
        String chave = arquivo.toAbsolutePath().normalize().toString();
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(chave, nome -> new ResumoLog(arquivo));
        }
    }

    static void limpar_cache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    private void zerar() {
        posicao = 0;
        linhas_processadas = 0;
        Arrays.fill(erros, 0);
        Arrays.fill(avisos, 0);
        Arrays.fill(primeira_linha_intervalo, -1);
        grupos.clear();
        total_erros = 0;
        total_avisos = 0;
        entradas_fora_dos_grupos = 0;
    }

    /**
     * Le o que falta do arquivo, ate o prazo. Devolve true quando chegou ao fim
     * (a ultima linha sem '\n', ainda sendo escrita, fica para o proximo pedido).
     */
    public synchronized boolean atualizar(IndiceLinhas indice, long prazo_ms) throws IOException {
        indice.atualizar();
        long tamanho = indice.retrato(0).tamanho;
        if (!identidade.conferir(arquivo) || tamanho < posicao) {
            // Arquivo trocado (rotacao) ou recriado: comeca de novo
            zerar();
        }
        long prazo = System.nanoTime() + prazo_ms * 1_000_000L;
        byte[] linha = new byte[BYTES_MAXIMOS_LINHA];
        int tamanho_linha = 0;

        try (FileChannel canal = FileChannel.open(arquivo, StandardOpenOption.READ)) {
            ByteBuffer bloco = ByteBuffer.allocate(TAMANHO_BLOCO);
            long leitura = posicao;
            while (leitura < tamanho) {
                bloco.clear();
                int lidos = canal.read(bloco, leitura);
                if (lidos <= 0) {
                    break;
                }
                int disponiveis = (int) Math.min(lidos, tamanho - leitura);
                byte[] dados = bloco.array();
                for (int i = 0; i < disponiveis; i++) {
                    byte atual = dados[i];
                    if (atual != '\n') {
                        if (tamanho_linha < BYTES_MAXIMOS_LINHA) {
                            linha[tamanho_linha++] = atual;
                        }
                        continue;
                    }
                    processar(linha, tamanho_linha, linhas_processadas);
                    linhas_processadas++;
                    tamanho_linha = 0;
                    posicao = leitura + i + 1;
                    if ((linhas_processadas & 0x3FF) == 0 && System.nanoTime() > prazo) {
                        return false;
                    }
                }
                leitura += disponiveis;
            }
        }
        return true;
    }

    private void processar(byte[] bytes, int tamanho, int numero) {
        // So cabecalho interessa, e cabecalho comeca com a data
        if (tamanho < 24 || bytes[0] < '0' || bytes[0] > '9') {
            return;
        }
        int fim = tamanho;
        if (bytes[fim - 1] == '\r') {
            fim--;
        }
        Entrada entrada = separar(new String(bytes, 0, fim, StandardCharsets.UTF_8));
        if (entrada == null) {
            return;
        }
        int intervalo = entrada.minuto / MINUTOS_POR_INTERVALO;
        if (intervalo >= 0 && intervalo < INTERVALOS && primeira_linha_intervalo[intervalo] < 0) {
            primeira_linha_intervalo[intervalo] = numero;
        }
        boolean erro = "ERROR".equals(entrada.nivel);
        boolean aviso = "WARN".equals(entrada.nivel);
        if (!erro && !aviso) {
            return;
        }
        if (erro) {
            total_erros++;
            if (intervalo >= 0 && intervalo < INTERVALOS) {
                erros[intervalo]++;
            }
        } else {
            total_avisos++;
            if (intervalo >= 0 && intervalo < INTERVALOS) {
                avisos[intervalo]++;
            }
        }
        String assinatura = entrada.nivel + '|' + entrada.categoria + '|' + normalizar(entrada.mensagem);
        Grupo grupo = grupos.get(assinatura);
        if (grupo == null) {
            if (grupos.size() >= MAXIMO_GRUPOS) {
                entradas_fora_dos_grupos++;
                return;
            }
            grupo = new Grupo(entrada.nivel, entrada.categoria, cortar(entrada.mensagem, TAMANHO_MAXIMO_MENSAGEM),
                    chave_busca(entrada), numero, entrada.minuto);
            grupos.put(assinatura, grupo);
        }
        grupo.total++;
        grupo.ultima_linha = numero;
        grupo.ultimo_minuto = entrada.minuto;
    }

    /**
     * Separa "DATA HORA NIVEL [categoria] (thread) mensagem". A thread pode ter
     * parenteses dentro: "(Thread-156 (ActiveMQ-client-global-threads))".
     */
    static Entrada separar(String linha) {
        FormatoLog.Estado estado = FormatoLog.ler_cabecalho(linha);
        if (estado == null) {
            return null;
        }
        // Depois de "AAAA-MM-DD HH:mm:ss,SSS " vem o nivel
        int i = 24;
        while (i < linha.length() && linha.charAt(i) != ' ') {
            i++;
        }
        i = pular_espacos(linha, i);
        String categoria = "";
        if (i < linha.length() && linha.charAt(i) == '[') {
            int fecha = linha.indexOf(']', i);
            if (fecha > i) {
                categoria = linha.substring(i + 1, fecha);
                i = pular_espacos(linha, fecha + 1);
            }
        }
        if (i < linha.length() && linha.charAt(i) == '(') {
            int profundidade = 0;
            int j = i;
            for (; j < linha.length(); j++) {
                char c = linha.charAt(j);
                if (c == '(') {
                    profundidade++;
                } else if (c == ')' && --profundidade == 0) {
                    break;
                }
            }
            if (j < linha.length()) {
                i = pular_espacos(linha, j + 1);
            }
        }
        String mensagem = i < linha.length() ? linha.substring(i) : "";
        return new Entrada(estado.nivel, categoria, mensagem, estado.minuto);
    }

    private static int pular_espacos(String texto, int i) {
        while (i < texto.length() && texto.charAt(i) == ' ') {
            i++;
        }
        return i;
    }

    /** Mensagem sem o que muda de uma ocorrencia para outra (numeros, ids). */
    static String normalizar(String mensagem) {
        String texto = cortar(mensagem, 1000);
        texto = ID_LONGO.matcher(texto).replaceAll("#");
        texto = NUMERO.matcher(texto).replaceAll("#");
        texto = ESPACOS.matcher(texto).replaceAll(" ").trim();
        return cortar(texto, 300);
    }

    /**
     * Texto para achar as ocorrencias do grupo com a busca comum (sem regex): o maior
     * trecho da mensagem sem numeros, que e igual em todas as ocorrencias. Curto demais,
     * usa a categoria entre colchetes.
     */
    static String chave_busca(Entrada entrada) {
        String mensagem = cortar(entrada.mensagem, 1000);
        String maior = "";
        int inicio = 0;
        for (int i = 0; i <= mensagem.length(); i++) {
            if (i == mensagem.length() || Character.isDigit(mensagem.charAt(i))) {
                String trecho = mensagem.substring(inicio, i).trim();
                if (trecho.length() > maior.length()) {
                    maior = trecho;
                }
                inicio = i + 1;
            }
        }
        if (maior.length() >= TAMANHO_MINIMO_CHAVE_BUSCA || entrada.categoria.isEmpty()) {
            return cortar(maior, TAMANHO_MAXIMO_CHAVE_BUSCA);
        }
        return "[" + entrada.categoria + "]";
    }

    private static String cortar(String texto, int tamanho) {
        return texto.length() <= tamanho ? texto : texto.substring(0, tamanho);
    }

    public synchronized int linhas_processadas() {
        return linhas_processadas;
    }

    public synchronized int total_erros() {
        return total_erros;
    }

    public synchronized int total_avisos() {
        return total_avisos;
    }

    public synchronized int entradas_fora_dos_grupos() {
        return entradas_fora_dos_grupos;
    }

    public synchronized int quantidade_grupos() {
        return grupos.size();
    }

    /** Intervalos com alguma entrada: {indice, erros, avisos, primeira linha}. */
    public synchronized List<int[]> linha_do_tempo() {
        List<int[]> lista = new ArrayList<>();
        for (int i = 0; i < INTERVALOS; i++) {
            if (primeira_linha_intervalo[i] >= 0) {
                lista.add(new int[] {i, erros[i], avisos[i], primeira_linha_intervalo[i]});
            }
        }
        return lista;
    }

    /** Os grupos mais frequentes (empate: o mais recente primeiro). */
    public synchronized List<Grupo> principais_grupos(int quantidade) {
        List<Grupo> lista = new ArrayList<>(grupos.values());
        lista.sort(Comparator.comparingInt((Grupo grupo) -> grupo.total).reversed()
                .thenComparing(Comparator.comparingInt((Grupo grupo) -> grupo.ultima_linha).reversed()));
        List<Grupo> copias = new ArrayList<>();
        for (int i = 0; i < Math.min(quantidade, lista.size()); i++) {
            copias.add(lista.get(i).copia());
        }
        return copias;
    }
}
