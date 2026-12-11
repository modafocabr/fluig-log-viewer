package log_viewer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuscaLogTest {

    private static final String LOG =
            "2026-12-10 10:00:00,001 INFO  [a.Servico] (t1) iniciando processo\n"     // 0
                    + "2026-12-10 10:05:00,002 ERROR [a.Servico] (t2) Falha ao gravar\n" // 1
                    + "java.lang.IllegalStateException: banco fora\n"                    // 2
                    + "\tat a.b.Servico.gravar(Servico.java:10)\n"                       // 3
                    + "2026-12-10 11:30:00,003 WARN  [a.Outro] (t3) demorou 9s\n"        // 4
                    + "2026-12-10 11:31:00,004 WARNING [a.Jul] (t4) aviso jul\n"         // 5
                    + "2026-12-10 12:00:00,005 INFO  [a.Servico] (t5) FALHA resolvida\n"; // 6

    @TempDir
    Path pasta;

    private Path arquivo;
    private IndiceLinhas indice;

    @BeforeEach
    void preparar() throws Exception {
        IndiceLinhas.limpar_cache();
        arquivo = Files.write(pasta.resolve("server.log"), LOG.getBytes(StandardCharsets.UTF_8));
        indice = IndiceLinhas.de(arquivo);
    }

    private List<Integer> linhas(BuscaLog.Criterio criterio) throws Exception {
        return BuscaLog.buscar(arquivo, indice, criterio).resultados.stream().map(item -> item.numero).collect(Collectors.toList());
    }

    @Test
    void texto_sem_diferenciar_maiusculas() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "falha";
        assertEquals(List.of(1, 6), linhas(criterio));
    }

    @Test
    void texto_diferenciando_maiusculas() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "FALHA";
        criterio.maiusculas = true;
        assertEquals(List.of(6), linhas(criterio));
    }

    @Test
    void texto_com_caracteres_de_regex_e_literal() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "(Servico.java:10)";
        assertEquals(List.of(3), linhas(criterio));
    }

    @Test
    void regex() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "demorou \\d+s";
        criterio.regex = true;
        assertEquals(List.of(4), linhas(criterio));
    }

    @Test
    void regex_invalida_vira_erro_de_pedido() {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "(sem fechar";
        criterio.regex = true;
        assertThrows(BuscaLog.RegexInvalida.class, () -> BuscaLog.buscar(arquivo, indice, criterio));
    }

    @Test
    void sem_termo_so_entradas_do_nivel() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.niveis = Set.of("ERROR");
        assertEquals(List.of(1), linhas(criterio));
    }

    @Test
    void nivel_com_termo_vale_para_a_pilha_inteira() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.niveis = Set.of("ERROR");
        criterio.termo = "banco";
        assertEquals(List.of(2), linhas(criterio));
    }

    @Test
    void warning_do_jul_conta_como_warn() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.niveis = Set.of("WARN");
        assertEquals(List.of(4, 5), linhas(criterio));
    }

    @Test
    void filtro_de_horario_inclusive() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.minuto_de = FormatoLog.minuto_de_texto("10:05");
        criterio.minuto_ate = FormatoLog.minuto_de_texto("11:30");
        assertEquals(List.of(1, 4), linhas(criterio));
    }

    @Test
    void continua_de_onde_parou() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "a.";
        criterio.limite = 2;
        BuscaLog.Resposta primeira = BuscaLog.buscar(arquivo, indice, criterio);
        assertEquals(List.of(0, 1), primeira.resultados.stream().map(item -> item.numero).collect(Collectors.toList()));
        assertEquals("limite", primeira.parou_por);
        assertEquals(2, primeira.proxima_linha);

        criterio.linha_inicial = primeira.proxima_linha;
        criterio.limite = 100;
        BuscaLog.Resposta segunda = BuscaLog.buscar(arquivo, indice, criterio);
        assertEquals(List.of(2, 3, 4, 5, 6), segunda.resultados.stream().map(item -> item.numero).collect(Collectors.toList()));
        assertEquals("fim", segunda.parou_por);
        assertEquals(-1, segunda.proxima_linha);
    }

    @Test
    void continuacao_no_meio_herda_o_nivel_de_antes() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.niveis = Set.of("ERROR");
        criterio.termo = "a.b";
        criterio.linha_inicial = 3;
        assertEquals(List.of(3), linhas(criterio));
    }

    @Test
    void estado_vindo_do_pedido_anterior_vale_mais_que_o_calculado() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.niveis = Set.of("ERROR");
        criterio.termo = "a.b";
        criterio.linha_inicial = 3;
        criterio.estado_inicial = new FormatoLog.Estado("INFO", 600);
        assertEquals(List.of(), linhas(criterio));
    }

    @Test
    void devolve_o_estado_para_o_proximo_pedido() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "banco";
        criterio.limite = 1;
        BuscaLog.Resposta resposta = BuscaLog.buscar(arquivo, indice, criterio);
        assertEquals(3, resposta.proxima_linha);
        assertEquals("ERROR", resposta.estado_final.nivel);
        assertEquals(10 * 60 + 5, resposta.estado_final.minuto);
    }

    @Test
    void regex_catastrofica_nao_trava() throws Exception {
        Path pesado = Files.write(pasta.resolve("pesado.log"),
                ("a".repeat(40) + "!\n").repeat(3).getBytes(StandardCharsets.UTF_8));
        IndiceLinhas indice_pesado = IndiceLinhas.de(pesado);
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = "(a+)+$";
        criterio.regex = true;
        criterio.prazo_ms = 300;
        long inicio = System.nanoTime();
        BuscaLog.Resposta resposta = BuscaLog.buscar(pesado, indice_pesado, criterio);
        long decorrido_ms = (System.nanoTime() - inicio) / 1_000_000;
        assertTrue(resposta.resultados.isEmpty());
        assertTrue(decorrido_ms < 5000, "demorou " + decorrido_ms + " ms");
    }

    @Test
    void so_filtros_sem_termo() throws Exception {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        assertNull(BuscaLog.compilar(criterio));
        assertEquals(List.of(0, 1, 4, 5, 6), linhas(criterio));
    }
}
