package log_viewer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class IndiceLinhasTest {

    @TempDir
    Path pasta;

    @BeforeEach
    void limpar() {
        IndiceLinhas.limpar_cache();
    }

    private Path escrever(String nome, String conteudo) throws Exception {
        return Files.write(pasta.resolve(nome), conteudo.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void conta_e_le_linhas_com_crlf_e_acento() throws Exception {
        Path arquivo = escrever("a.log", "um\r\ndois ção\nsem quebra no fim");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        assertEquals(3, indice.total_linhas());
        assertEquals(List.of("um", "dois ção", "sem quebra no fim"), indice.ler(0, 10));
        assertEquals(List.of("dois ção"), indice.ler(1, 1));
    }

    @Test
    void carriage_return_sozinho_nao_quebra_linha() throws Exception {
        Path arquivo = escrever("b.log", "a\rb\nc\n");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        assertEquals(2, indice.total_linhas());
        assertEquals("a\rb", indice.ler(0, 1).get(0));
    }

    @Test
    void arquivo_vazio_e_fora_do_intervalo() throws Exception {
        Path arquivo = escrever("vazio.log", "");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        assertEquals(0, indice.total_linhas());
        assertTrue(indice.ler(0, 5).isEmpty());
        assertTrue(indice.ler(-1, 5).isEmpty());
    }

    @Test
    void acompanha_arquivo_que_cresce() throws Exception {
        Path arquivo = escrever("c.log", "1\n2\n");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        assertEquals(2, indice.total_linhas());

        Files.write(arquivo, "3\n4".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        indice = IndiceLinhas.de(arquivo);
        assertEquals(4, indice.total_linhas());
        assertEquals(List.of("3", "4"), indice.ler(2, 5));

        Files.write(arquivo, "5\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        indice = IndiceLinhas.de(arquivo);
        assertEquals(4, indice.total_linhas());
        assertEquals("45", indice.ler(3, 1).get(0));
    }

    @Test
    void refaz_quando_o_arquivo_encolhe() throws Exception {
        Path arquivo = escrever("d.log", "linha longa 1\nlinha longa 2\nlinha longa 3\n");
        assertEquals(3, IndiceLinhas.de(arquivo).total_linhas());
        escrever("d.log", "nova\n");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        assertEquals(1, indice.total_linhas());
        assertEquals("nova", indice.ler(0, 1).get(0));
    }

    @Test
    void refaz_quando_o_arquivo_e_trocado_por_um_maior() throws Exception {
        Path arquivo = escrever("r.log", "2026-12-10 23:59:00,000 INFO  [a] (t) dia velho\n");
        assertEquals(1, IndiceLinhas.de(arquivo).total_linhas());
        // Rotacao: o arquivo do dia vira outro e nasce um novo, ja maior que o antigo
        Files.delete(arquivo);
        escrever("r.log", "2026-12-11 00:00:00,000 INFO  [a] (t) dia novo 1\n"
                + "2026-12-11 00:00:01,000 INFO  [a] (t) dia novo 2\n"
                + "2026-12-11 00:00:02,000 INFO  [a] (t) dia novo 3\n");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        assertEquals(3, indice.total_linhas());
        assertEquals("2026-12-11 00:00:00,000 INFO  [a] (t) dia novo 1", indice.ler(0, 1).get(0));
    }

    @Test
    void corta_linha_muito_longa() throws Exception {
        String longa = "x".repeat(IndiceLinhas.TAMANHO_MAXIMO_LINHA + 500);
        Path arquivo = escrever("e.log", longa + "\ncurta\n");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        String lida = indice.ler(0, 1).get(0);
        assertTrue(lida.endsWith(IndiceLinhas.MARCA_CORTE));
        assertEquals(IndiceLinhas.TAMANHO_MAXIMO_LINHA + IndiceLinhas.MARCA_CORTE.length(), lida.length());
        assertEquals("curta", indice.ler(1, 1).get(0));
    }

    @Test
    void indice_atravessa_varios_blocos() throws Exception {
        StringBuilder conteudo = new StringBuilder();
        for (int i = 0; i < 200_000; i++) {
            conteudo.append("linha ").append(i).append('\n');
        }
        Path arquivo = escrever("f.log", conteudo.toString());
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        assertEquals(200_000, indice.total_linhas());
        assertEquals(List.of("linha 123456", "linha 123457"), indice.ler(123_456, 2));
        assertEquals("linha 199999", indice.ler(199_999, 1).get(0));
    }

    @Test
    void estado_herdado_pela_continuacao() throws Exception {
        Path arquivo = escrever("g.log",
                "2026-12-10 13:31:08,315 ERROR [x] (t) falhou\n"
                        + "\tat a.b.C.d(C.java:1)\n"
                        + "\tat a.b.C.e(C.java:2)\n");
        IndiceLinhas indice = IndiceLinhas.de(arquivo);
        FormatoLog.Estado estado = indice.estado_antes_de(2, 500);
        assertEquals("ERROR", estado.nivel);
        assertEquals(13 * 60 + 31, estado.minuto);
    }
}
