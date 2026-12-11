package log_viewer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Pattern;

/**
 * Quantas vezes um criterio de busca aparece num arquivo, com a primeira e a ultima
 * ocorrencia. Serve para rastrear um erro em varios dias: um arquivo por pedido.
 *
 * Le os bytes direto, sem o indice de linhas (que guarda a posicao de cada linha e
 * pesaria em memoria para dezenas de arquivos grandes). A contagem e incremental e fica
 * em cache por arquivo e criterio: no server.log atual, cada pedido le so o trecho novo,
 * e nos dias anteriores repetir o rastreio nao le o arquivo de novo.
 *
 * Sem termo, conta so as entradas (linhas de cabecalho) que passam no filtro de nivel e
 * horario, e nao as linhas de continuacao (stack trace, SQL) de cada entrada.
 */
public final class ContagemLog {

    private static final int TAMANHO_CACHE = 128;
    private static final int TAMANHO_BLOCO = 1 << 20;
    private static final int BYTES_MAXIMOS_LINHA = 64 * 1024;

    private static final Map<String, ContagemLog> CACHE = new LinkedHashMap<String, ContagemLog>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, ContagemLog> mais_antigo) {
            return size() > TAMANHO_CACHE;
        }
    };

    private final Path arquivo;
    private final BuscaLog.Criterio criterio;
    private final Pattern padrao;

    private final IdentidadeArquivo identidade = new IdentidadeArquivo();
    private long posicao;
    private long tamanho_visto;
    private int linhas;
    private FormatoLog.Estado estado;
    private int total;
    private int primeira_linha;
    private int primeiro_minuto;
    private int ultima_linha;
    private int ultimo_minuto;
    private int linhas_ignoradas;

    private ContagemLog(Path arquivo, BuscaLog.Criterio criterio, Pattern padrao) {
        this.arquivo = arquivo;
        this.criterio = criterio;
        this.padrao = padrao;
        zerar();
    }

    /** Contagem do arquivo para o criterio, do cache ou nova. Regex invalida lanca RegexInvalida. */
    public static ContagemLog de(Path arquivo, BuscaLog.Criterio criterio) {
        Pattern padrao = BuscaLog.compilar(criterio);
        String chave = chave(arquivo, criterio);
        synchronized (CACHE) {
            return CACHE.computeIfAbsent(chave, nome -> new ContagemLog(arquivo, criterio, padrao));
        }
    }

    static String chave(Path arquivo, BuscaLog.Criterio criterio) {
        return arquivo.toAbsolutePath().normalize()
                + "\u0000" + (criterio.regex ? 1 : 0) + (criterio.maiusculas ? 1 : 0)
                + "\u0000" + String.join(",", new TreeSet<>(criterio.niveis))
                + "\u0000" + criterio.minuto_de + "\u0000" + criterio.minuto_ate
                + "\u0000" + criterio.termo;
    }

    static void limpar_cache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    private void zerar() {
        posicao = 0;
        tamanho_visto = 0;
        linhas = 0;
        estado = FormatoLog.Estado.DESCONHECIDO;
        total = 0;
        primeira_linha = -1;
        primeiro_minuto = -1;
        ultima_linha = -1;
        ultimo_minuto = -1;
        linhas_ignoradas = 0;
    }

    /**
     * Le o que falta do arquivo, ate o prazo. Devolve true quando chegou ao fim (a ultima
     * linha sem '\n', ainda sendo escrita, fica para o proximo pedido). Se o arquivo
     * encolheu ou foi trocado por outro (rotacao), recomeca do zero.
     */
    public synchronized boolean atualizar(long prazo_ms) throws IOException {
        boolean mesmo_arquivo = identidade.conferir(arquivo);
        long tamanho = Files.size(arquivo);
        if (!mesmo_arquivo || tamanho < posicao) {
            zerar();
        }
        tamanho_visto = tamanho;
        long prazo = System.nanoTime() + prazo_ms * 1_000_000L;

        byte[] linha = new byte[BYTES_MAXIMOS_LINHA];
        int tamanho_linha = 0;
        boolean cortada = false;
        long lido = posicao;

        try (FileChannel canal = FileChannel.open(arquivo, StandardOpenOption.READ)) {
            ByteBuffer bloco = ByteBuffer.allocate(TAMANHO_BLOCO);
            while (lido < tamanho) {
                bloco.clear();
                int quantidade = canal.read(bloco, lido);
                if (quantidade <= 0) {
                    break;
                }
                int disponiveis = (int) Math.min(quantidade, tamanho - lido);
                byte[] dados = bloco.array();
                for (int i = 0; i < disponiveis; i++) {
                    byte atual = dados[i];
                    if (atual != '\n') {
                        if (tamanho_linha < BYTES_MAXIMOS_LINHA) {
                            linha[tamanho_linha++] = atual;
                        } else {
                            cortada = true;
                        }
                        continue;
                    }
                    if (!processar(linha, tamanho_linha, cortada, prazo)) {
                        // Prazo do pedido acabou nesta linha: ela e refeita no proximo
                        return false;
                    }
                    tamanho_linha = 0;
                    cortada = false;
                    posicao = lido + i + 1;
                    if (System.nanoTime() > prazo) {
                        return false;
                    }
                }
                lido += disponiveis;
            }
        }
        return true;
    }

    /** Conta uma linha. Devolve false, sem mudar nada, se o prazo do pedido acabou nela. */
    private boolean processar(byte[] bytes, int tamanho, boolean cortada, long prazo) {
        int fim = tamanho;
        if (!cortada && fim > 0 && bytes[fim - 1] == '\r') {
            fim--;
        }
        String texto = new String(bytes, 0, fim, StandardCharsets.UTF_8);
        FormatoLog.Estado cabecalho = FormatoLog.ler_cabecalho(texto);
        FormatoLog.Estado estado_linha = cabecalho != null ? cabecalho : estado;
        int resultado = padrao == null && cabecalho == null
                ? BuscaLog.NAO
                : BuscaLog.conferir_com_prazo(texto, estado_linha, padrao, criterio, prazo);
        if (resultado == BuscaLog.PRAZO_DO_PEDIDO) {
            return false;
        }
        estado = estado_linha;
        int numero = linhas++;
        if (resultado == BuscaLog.IGNORADA) {
            linhas_ignoradas++;
            return true;
        }
        if (resultado != BuscaLog.SIM) {
            return true;
        }
        total++;
        if (primeira_linha < 0) {
            primeira_linha = numero;
            primeiro_minuto = estado.minuto;
        }
        ultima_linha = numero;
        ultimo_minuto = estado.minuto;
        return true;
    }

    public synchronized long bytes_processados() {
        return posicao;
    }

    public synchronized long bytes() {
        return tamanho_visto;
    }

    public synchronized int total() {
        return total;
    }

    public synchronized int primeira_linha() {
        return primeira_linha;
    }

    public synchronized int primeiro_minuto() {
        return primeiro_minuto;
    }

    public synchronized int ultima_linha() {
        return ultima_linha;
    }

    public synchronized int ultimo_minuto() {
        return ultimo_minuto;
    }

    public synchronized int linhas_ignoradas() {
        return linhas_ignoradas;
    }
}
