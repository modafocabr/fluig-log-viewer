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

    /** O que procurar. termo vazio = so os filtros de nivel e horario. */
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

    public static Resposta buscar(Path arquivo, IndiceLinhas indice, Criterio criterio) throws IOException {
        Resposta resposta = new Resposta();
        Pattern padrao = compilar(criterio);
        int total = indice.total_linhas();
        int limite = Math.max(1, Math.min(criterio.limite, LIMITE_MAXIMO));
        if (criterio.linha_inicial < 0 || criterio.linha_inicial >= total) {
            resposta.parou_por = "fim";
            return resposta;
        }

        long prazo = System.nanoTime() + criterio.prazo_ms * 1_000_000L;
        FormatoLog.Estado estado = indice.estado_antes_de(criterio.linha_inicial, 500);
        long posicao = indice.inicio_da_linha(criterio.linha_inicial);
        long fim_arquivo = indice.tamanho();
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
                    estado = avaliar(linha, tamanho_linha, linha_cortada, numero, estado, padrao, criterio, prazo, resposta);
                    numero++;
                    resposta.linhas_varridas++;
                    tamanho_linha = 0;
                    linha_cortada = false;
                    if (resposta.resultados.size() >= limite) {
                        resposta.proxima_linha = numero < total ? numero : -1;
                        resposta.parou_por = numero < total ? "limite" : "fim";
                        return resposta;
                    }
                    if ((numero & 0x3FF) == 0 && System.nanoTime() > prazo) {
                        resposta.proxima_linha = numero < total ? numero : -1;
                        resposta.parou_por = numero < total ? "prazo" : "fim";
                        return resposta;
                    }
                }
                posicao += disponiveis;
            }
        }
        // Ultima linha sem '\n' no fim do arquivo
        if (tamanho_linha > 0 && numero < total) {
            avaliar(linha, tamanho_linha, linha_cortada, numero, estado, padrao, criterio, prazo, resposta);
            resposta.linhas_varridas++;
        }
        resposta.proxima_linha = -1;
        resposta.parou_por = "fim";
        return resposta;
    }

    /** Confere uma linha e devolve o estado (nivel, minuto) que vale para as seguintes. */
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

        try {
            if (!confere(texto, estado, padrao, criterio, prazo)) {
                return estado;
            }
        } catch (PrazoEsgotado erro) {
            return estado;
        }
        String exibido = texto.length() > TAMANHO_TEXTO_RESULTADO
                ? texto.substring(0, TAMANHO_TEXTO_RESULTADO) + IndiceLinhas.MARCA_CORTE
                : (cortada ? texto + IndiceLinhas.MARCA_CORTE : texto);
        resposta.resultados.add(new Resultado(numero, exibido, estado.nivel));
        return estado;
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
