package log_viewer;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Indice do inicio de cada linha de um arquivo de log, para ler qualquer trecho sem
 * percorrer o arquivo inteiro.
 *
 * Linha termina so em '\n' (o '\r' antes dele e removido). A busca usa a mesma regra,
 * entao o numero de linha e sempre o mesmo nas duas.
 *
 * O server.log do dia cresce: o indice continua de onde parou. Se o arquivo for trocado
 * (rotacao a meia-noite) ou encolher, o indice e refeito.
 */
public final class IndiceLinhas {

    private static final int MAXIMO_INDICES_EM_CACHE = 4;
    private static final int TAMANHO_BLOCO = 1024 * 1024;
    public static final int TAMANHO_MAXIMO_LINHA = 8000;
    public static final String MARCA_CORTE = " [...]";
    /** Varredura acima disso espera a vez: no maximo duas ao mesmo tempo (arquivos de 180 MB). */
    private static final long VARREDURA_GRANDE = 16L * 1024 * 1024;
    private static final Semaphore VARREDURAS_GRANDES = new Semaphore(2);

    private static final Map<String, IndiceLinhas> CACHE = new LinkedHashMap<String, IndiceLinhas>(8, 0.75f, true) {
        private static final long serialVersionUID = 1L;

        @Override
        protected boolean removeEldestEntry(Map.Entry<String, IndiceLinhas> mais_antigo) {
            return size() > MAXIMO_INDICES_EM_CACHE;
        }
    };

    private final Path arquivo;
    private long[] inicios = new long[1024];
    private int quantidade_inicios;
    private long bytes_varridos;
    private long tamanho;
    /** O ultimo byte varrido foi '\n': a proxima linha comeca em bytes_varridos quando o arquivo crescer. */
    private boolean linha_pendente;
    private final IdentidadeArquivo identidade = new IdentidadeArquivo();
    /**
     * Muda cada vez que o indice e refeito do zero (arquivo trocado na rotacao). A tela
     * compara com o valor anterior para saber que as linhas que ela tem nao valem mais.
     */
    private static final AtomicLong GERACOES = new AtomicLong();
    private long geracao = GERACOES.incrementAndGet();

    private IndiceLinhas(Path arquivo) {
        this.arquivo = arquivo;
    }

    /** Indice em cache, atualizado com o tamanho atual do arquivo. */
    public static IndiceLinhas de(Path arquivo) throws IOException {
        IndiceLinhas indice;
        synchronized (CACHE) {
            indice = CACHE.get(arquivo.toString());
            if (indice == null) {
                indice = new IndiceLinhas(arquivo);
                CACHE.put(arquivo.toString(), indice);
            }
        }
        indice.atualizar();
        return indice;
    }

    /** Para testes. */
    static void limpar_cache() {
        synchronized (CACHE) {
            CACHE.clear();
        }
    }

    public synchronized void atualizar() throws IOException {
        boolean mesmo_arquivo = identidade.conferir(arquivo);
        long tamanho_atual = Files.size(arquivo);
        if (!mesmo_arquivo || tamanho_atual < bytes_varridos) {
            if (bytes_varridos > 0) {
                geracao = GERACOES.incrementAndGet();
            }
            inicios = new long[1024];
            quantidade_inicios = 0;
            bytes_varridos = 0;
            linha_pendente = false;
        }
        if (quantidade_inicios == 0 && tamanho_atual > 0) {
            adicionar_inicio(0);
        }
        if (tamanho_atual > bytes_varridos) {
            if (linha_pendente) {
                adicionar_inicio(bytes_varridos);
                linha_pendente = false;
            }
            boolean grande = tamanho_atual - bytes_varridos > VARREDURA_GRANDE;
            if (grande) {
                VARREDURAS_GRANDES.acquireUninterruptibly();
            }
            try (FileChannel canal = FileChannel.open(arquivo, StandardOpenOption.READ)) {
                ByteBuffer bloco = ByteBuffer.allocate(TAMANHO_BLOCO);
                long posicao = bytes_varridos;
                while (posicao < tamanho_atual) {
                    bloco.clear();
                    int lidos = canal.read(bloco, posicao);
                    if (lidos <= 0) {
                        break;
                    }
                    int limite = (int) Math.min(lidos, tamanho_atual - posicao);
                    byte[] dados = bloco.array();
                    for (int i = 0; i < limite; i++) {
                        if (dados[i] == '\n') {
                            long proximo = posicao + i + 1;
                            if (proximo < tamanho_atual) {
                                adicionar_inicio(proximo);
                            } else {
                                linha_pendente = true;
                            }
                        }
                    }
                    posicao += limite;
                }
                bytes_varridos = posicao;
            } finally {
                if (grande) {
                    VARREDURAS_GRANDES.release();
                }
            }
        }
        tamanho = tamanho_atual;
    }

    private void adicionar_inicio(long posicao) {
        if (quantidade_inicios == inicios.length) {
            inicios = Arrays.copyOf(inicios, inicios.length * 2);
        }
        inicios[quantidade_inicios++] = posicao;
    }

    public synchronized int total_linhas() {
        return quantidade_inicios;
    }

    public synchronized long tamanho() {
        return tamanho;
    }

    /** Total de linhas, tamanho e inicio de uma linha, lidos juntos. */
    public static final class Retrato {
        public final int total_linhas;
        public final long tamanho;
        /** -1 se a linha nao existe. */
        public final long inicio_linha;
        public final long geracao;

        Retrato(int total_linhas, long tamanho, long inicio_linha, long geracao) {
            this.total_linhas = total_linhas;
            this.tamanho = tamanho;
            this.inicio_linha = inicio_linha;
            this.geracao = geracao;
        }
    }

    /**
     * Retrato coerente do indice: outra requisicao pode refazer o indice (rotacao) entre
     * duas leituras separadas, e o total de uma nao bateria com a posicao da outra.
     */
    public synchronized Retrato retrato(int linha) {
        long inicio = linha >= 0 && linha < quantidade_inicios ? inicios[linha] : -1;
        return new Retrato(quantidade_inicios, tamanho, inicio, geracao);
    }

    /** Linhas [inicio, inicio + quantidade), cortadas em TAMANHO_MAXIMO_LINHA caracteres. */
    public List<String> ler(int inicio, int quantidade) throws IOException {
        long posicao_inicial;
        long posicao_final;
        long[] posicoes;
        synchronized (this) {
            if (inicio < 0 || inicio >= quantidade_inicios || quantidade <= 0) {
                return new ArrayList<>();
            }
            int fim = Math.min(quantidade_inicios, inicio + quantidade);
            posicoes = Arrays.copyOfRange(inicios, inicio, fim);
            posicao_inicial = inicios[inicio];
            posicao_final = fim < quantidade_inicios ? inicios[fim] : tamanho;
        }
        List<String> linhas = new ArrayList<>(posicoes.length);
        try (RandomAccessFile leitor = new RandomAccessFile(arquivo.toFile(), "r")) {
            for (int i = 0; i < posicoes.length; i++) {
                long comeco = posicoes[i];
                long termino = i + 1 < posicoes.length ? posicoes[i + 1] : posicao_final;
                linhas.add(ler_trecho(leitor, comeco, termino));
            }
        }
        return linhas;
    }

    /** Le uma linha entre duas posicoes, sem o '\n' (e '\r') final e com corte no tamanho maximo. */
    private static String ler_trecho(RandomAccessFile leitor, long comeco, long termino) throws IOException {
        long tamanho_linha = termino - comeco;
        // 4 bytes por caractere no pior caso de UTF-8
        int bytes_lidos = (int) Math.min(tamanho_linha, (long) TAMANHO_MAXIMO_LINHA * 4);
        byte[] bytes = new byte[bytes_lidos];
        leitor.seek(comeco);
        // O arquivo pode ter encolhido (rotacao) depois do indice: le o que houver
        int total_lido = 0;
        while (total_lido < bytes_lidos) {
            int lidos = leitor.read(bytes, total_lido, bytes_lidos - total_lido);
            if (lidos < 0) {
                break;
            }
            total_lido += lidos;
        }
        if (total_lido < bytes_lidos) {
            bytes = Arrays.copyOf(bytes, total_lido);
            tamanho_linha = total_lido;
        }
        int fim = bytes.length;
        boolean cortada = bytes.length < tamanho_linha;
        if (!cortada) {
            if (fim > 0 && bytes[fim - 1] == '\n') {
                fim--;
            }
            if (fim > 0 && bytes[fim - 1] == '\r') {
                fim--;
            }
        }
        String texto = new String(bytes, 0, fim, StandardCharsets.UTF_8);
        if (cortada || texto.length() > TAMANHO_MAXIMO_LINHA) {
            return texto.substring(0, Math.min(texto.length(), TAMANHO_MAXIMO_LINHA)) + MARCA_CORTE;
        }
        return texto;
    }

    /**
     * Estado (nivel, minuto) herdado pela linha: o do ultimo cabecalho antes dela,
     * procurando ate `limite` linhas para tras.
     */
    public FormatoLog.Estado estado_antes_de(int linha, int limite) throws IOException {
        int inicio = Math.max(0, linha - limite);
        List<String> anteriores = ler(inicio, linha - inicio);
        for (int i = anteriores.size() - 1; i >= 0; i--) {
            FormatoLog.Estado estado = FormatoLog.ler_cabecalho(anteriores.get(i));
            if (estado != null) {
                return estado;
            }
        }
        return FormatoLog.Estado.DESCONHECIDO;
    }
}
