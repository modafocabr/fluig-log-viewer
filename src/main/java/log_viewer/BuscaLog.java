package log_viewer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Busca em um arquivo de log, no servidor, a partir de uma linha.
 *
 * Para quando acha `limite` resultados, quando passa do prazo ou no fim do arquivo,
 * e devolve a linha onde continuar. Assim um arquivo de centenas de MB e varrido em
 * varias chamadas curtas, sem segurar o servidor.
 */
public final class BuscaLog {

    public static final int LIMITE_MAXIMO = 1000;
    private static final int TAMANHO_BLOCO = 1024 * 1024;
    /** Bytes de uma linha usados na comparacao; o resto e ignorado. */
    private static final int BYTES_MAXIMOS_LINHA = 64 * 1024;
    private static final int TAMANHO_TEXTO_RESULTADO = 2000;
    /** Uma linha cuja regex passa disso e ignorada (e contada em linhas_ignoradas). */
    static final long PRAZO_POR_LINHA_NS = 1_000_000_000L;
    /** Quantas linhas olhar para tras atras do cabecalho, quando o estado nao vem no pedido. */
    static final int LINHAS_ATRAS_DO_CABECALHO = 3000;

    /**
     * O que procurar. Sem termo, so as linhas de cabecalho (entradas) que passam nos
     * filtros de nivel e horario: as de continuacao (stack trace, SQL) ficam de fora.
     */
    public static final class Criterio {
        public String termo = "";
        public boolean regex;
        public boolean maiusculas;
        public Set<String> niveis = Collections.emptySet();
        public int minuto_de = -1;
        public int minuto_ate = -1;
        public int linha_inicial;
        public int limite = 200;
        public long prazo_ms = 8000;
        /**
         * Nivel e minuto da entrada em que linha_inicial cai, devolvidos pelo pedido anterior.
         * Null: procurado para tras no arquivo.
         */
        public FormatoLog.Estado estado_inicial;
    }

    public static final class Resultado {
        public final int numero;
        public final String texto;
        public final String nivel;

        Resultado(int numero, String texto, String nivel) {
            this.numero = numero;
            this.texto = texto;
            this.nivel = nivel;
        }
    }

    public static final class Resposta {
        public List<Resultado> resultados = new ArrayList<>();
        /** Linha onde continuar; -1 quando chegou ao fim. */
        public int proxima_linha = -1;
        public int linhas_varridas;
        public String parou_por;
        /** Linhas em que a regex passou do prazo por linha (ficaram de fora). */
        public int linhas_ignoradas;
        /** Nivel e minuto em vigor em proxima_linha, para mandar no proximo pedido. */
        public FormatoLog.Estado estado_final = FormatoLog.Estado.DESCONHECIDO;
    }

    /** Erro de regex escrita pelo usuario: vira HTTP 400. */
    public static final class RegexInvalida extends RuntimeException {
        private static final long serialVersionUID = 1L;

        RegexInvalida(String mensagem) {
            super(mensagem);
        }
    }

    /** Regex que passou do prazo numa linha so (retrocesso catastrofico). */
    static final class PrazoEsgotado extends RuntimeException {
        private static final long serialVersionUID = 1L;

        PrazoEsgotado() {
            super("prazo esgotado", null, false, false);
        }
    }

    private BuscaLog() {
    }

    public static Pattern compilar(Criterio criterio) {
        if (criterio.termo == null || criterio.termo.isEmpty()) {
            return null;
        }
        int opcoes = criterio.maiusculas ? 0 : Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
        if (!criterio.regex) {
            opcoes |= Pattern.LITERAL;
        }
        try {
            return Pattern.compile(criterio.termo, opcoes);
        } catch (java.util.regex.PatternSyntaxException erro) {
            throw new RegexInvalida(erro.getDescription());
        }
    }

    /** Para o pedido na linha atual (prazo do pedido acabou no meio dela). */
    private static final class Parar extends RuntimeException {
        private static final long serialVersionUID = 1L;

        Parar() {
            super("parar", null, false, false);
        }
    }

    public static Resposta buscar(Path arquivo, IndiceLinhas indice, Criterio criterio) throws IOException {
        Resposta resposta = new Resposta();
        Pattern padrao = compilar(criterio);
        IndiceLinhas.Retrato retrato = indice.retrato(criterio.linha_inicial);
        int total = retrato.total_linhas;
        int limite = Math.max(1, Math.min(criterio.limite, LIMITE_MAXIMO));
        if (criterio.linha_inicial < 0 || retrato.inicio_linha < 0) {
            resposta.parou_por = "fim";
            return resposta;
        }

        long prazo = System.nanoTime() + criterio.prazo_ms * 1_000_000L;
        FormatoLog.Estado estado = criterio.estado_inicial != null
                ? criterio.estado_inicial
                : (criterio.linha_inicial > 0
                    ? indice.estado_antes_de(criterio.linha_inicial, LINHAS_ATRAS_DO_CABECALHO)
                    : FormatoLog.Estado.DESCONHECIDO);
        long posicao = retrato.inicio_linha;
        long fim_arquivo = retrato.tamanho;
        int numero = criterio.linha_inicial;

        byte[] linha = new byte[BYTES_MAXIMOS_LINHA];
        int tamanho_linha = 0;
        boolean linha_cortada = false;

        try (FileChannel canal = FileChannel.open(arquivo, StandardOpenOption.READ)) {
            ByteBuffer bloco = ByteBuffer.allocate(TAMANHO_BLOCO);
            while (posicao < fim_arquivo && numero < total) {
                bloco.clear();
                int lidos = canal.read(bloco, posicao);
                if (lidos <= 0) {
                    break;
                }
                int disponiveis = (int) Math.min(lidos, fim_arquivo - posicao);
                byte[] dados = bloco.array();
                for (int i = 0; i < disponiveis; i++) {
                    byte atual = dados[i];
                    if (atual != '\n') {
                        if (tamanho_linha < BYTES_MAXIMOS_LINHA) {
                            linha[tamanho_linha++] = atual;
                        } else {
                            linha_cortada = true;
                        }
                        continue;
                    }
                    FormatoLog.Estado novo;
                    try {
                        novo = avaliar(linha, tamanho_linha, linha_cortada, numero, estado, padrao, criterio, prazo, resposta);
                    } catch (Parar parar) {
                        return parar_em(resposta, numero, total, estado, "prazo");
                    }
                    estado = novo;
                    numero++;
                    resposta.linhas_varridas++;
                    tamanho_linha = 0;
                    linha_cortada = false;
                    if (resposta.resultados.size() >= limite) {
                        return parar_em(resposta, numero, total, estado, "limite");
                    }
                    if (System.nanoTime() > prazo) {
                        return parar_em(resposta, numero, total, estado, "prazo");
                    }
                }
                posicao += disponiveis;
            }
        }
        // Ultima linha sem '\n' no fim do arquivo
        if (tamanho_linha > 0 && numero < total) {
            try {
                estado = avaliar(linha, tamanho_linha, linha_cortada, numero, estado, padrao, criterio, prazo, resposta);
                resposta.linhas_varridas++;
            } catch (Parar parar) {
                return parar_em(resposta, numero, total, estado, "prazo");
            }
        }
        resposta.proxima_linha = -1;
        resposta.parou_por = "fim";
        resposta.estado_final = estado;
        return resposta;
    }

    private static Resposta parar_em(Resposta resposta, int numero, int total, FormatoLog.Estado estado, String motivo) {
        boolean fim = numero >= total;
        resposta.proxima_linha = fim ? -1 : numero;
        resposta.parou_por = fim ? "fim" : motivo;
        resposta.estado_final = estado;
        return resposta;
    }

    /**
     * Confere uma linha e devolve o estado (nivel, minuto) que vale para as seguintes.
     * Lanca Parar se o prazo do pedido acabou durante a regex: a linha e refeita no proximo.
     */
    private static FormatoLog.Estado avaliar(byte[] bytes, int tamanho, boolean cortada, int numero,
                                             FormatoLog.Estado estado_anterior, Pattern padrao,
                                             Criterio criterio, long prazo, Resposta resposta) {
        int fim = tamanho;
        if (!cortada && fim > 0 && bytes[fim - 1] == '\r') {
            fim--;
        }
        String texto = new String(bytes, 0, fim, StandardCharsets.UTF_8);
        FormatoLog.Estado cabecalho = FormatoLog.ler_cabecalho(texto);
        FormatoLog.Estado estado = cabecalho != null ? cabecalho : estado_anterior;
        if (padrao == null && cabecalho == null) {
            return estado;
        }
        int resultado = conferir_com_prazo(texto, estado, padrao, criterio, prazo);
        if (resultado == PRAZO_DO_PEDIDO) {
            throw new Parar();
        }
        if (resultado == IGNORADA) {
            resposta.linhas_ignoradas++;
            return estado;
        }
        if (resultado == NAO) {
            return estado;
        }
        String exibido = texto.length() > TAMANHO_TEXTO_RESULTADO
                ? texto.substring(0, TAMANHO_TEXTO_RESULTADO) + IndiceLinhas.MARCA_CORTE
                : (cortada ? texto + IndiceLinhas.MARCA_CORTE : texto);
        resposta.resultados.add(new Resultado(numero, exibido, estado.nivel));
        return estado;
    }

    static final int SIM = 1;
    static final int NAO = 0;
    /** A regex passou do prazo por linha ou estourou a pilha: a linha fica de fora. */
    static final int IGNORADA = 2;
    /** O prazo do pedido acabou durante a linha: refazer a linha no proximo pedido. */
    static final int PRAZO_DO_PEDIDO = 3;

    /**
     * confere() com dois prazos: o da linha (1 s) e o do pedido. Usado pela busca e
     * pela contagem, para as duas tratarem do mesmo jeito a regex lenta.
     */
    static int conferir_com_prazo(String texto, FormatoLog.Estado estado, Pattern padrao,
                                  Criterio criterio, long prazo_pedido) {
        long inicio = System.nanoTime();
        long prazo_linha = Math.min(prazo_pedido, inicio + PRAZO_POR_LINHA_NS);
        try {
            return confere(texto, estado, padrao, criterio, prazo_linha) ? SIM : NAO;
        } catch (PrazoEsgotado erro) {
            // Prazo do pedido: so conta como dele se a linha nao chegou a usar o 1 s inteiro
            return prazo_linha == prazo_pedido && prazo_pedido - inicio < PRAZO_POR_LINHA_NS ? PRAZO_DO_PEDIDO : IGNORADA;
        } catch (StackOverflowError erro) {
            return IGNORADA;
        }
    }

    /**
     * Filtro de nivel, horario e padrao de uma linha, com o estado (nivel, minuto) da
     * entrada a que ela pertence. Lanca PrazoEsgotado se a regex passar do prazo.
     */
    static boolean confere(String texto, FormatoLog.Estado estado, Pattern padrao, Criterio criterio, long prazo) {
        if (!criterio.niveis.isEmpty() && (estado.nivel == null || !criterio.niveis.contains(estado.nivel))) {
            return false;
        }
        if (criterio.minuto_de >= 0 && (estado.minuto < 0 || estado.minuto < criterio.minuto_de)) {
            return false;
        }
        if (criterio.minuto_ate >= 0 && (estado.minuto < 0 || estado.minuto > criterio.minuto_ate)) {
            return false;
        }
        return padrao == null || padrao.matcher(new TextoComPrazo(texto, prazo)).find();
    }

    /**
     * Texto que interrompe a regex quando passa do prazo. O java.util.regex le os
     * caracteres por charAt: conferir o relogio ali corta o retrocesso catastrofico.
     */
    static final class TextoComPrazo implements CharSequence {
        private final CharSequence texto;
        private final long prazo;
        private int contador;

        TextoComPrazo(CharSequence texto, long prazo) {
            this.texto = texto;
            this.prazo = prazo;
        }

        @Override
        public char charAt(int indice) {
            if ((++contador & 0xFFFF) == 0 && System.nanoTime() > prazo) {
                throw new PrazoEsgotado();
            }
            return texto.charAt(indice);
        }

        @Override
        public int length() {
            return texto.length();
        }

        @Override
        public CharSequence subSequence(int inicio, int fim) {
            return new TextoComPrazo(texto.subSequence(inicio, fim), prazo);
        }

        @Override
        public String toString() {
            return texto.toString();
        }
    }
}
