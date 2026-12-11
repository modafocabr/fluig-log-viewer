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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ResumoLogTest {

    private static final String LOG =
            "2026-12-10 10:00:00,001 INFO  [a.Servico] (t1) iniciando\n"                                       // 0
                    + "2026-12-10 10:05:00,002 ERROR [a.Servico] (t2) Falha ao gravar pedido 123\n"            // 1
                    + "java.lang.IllegalStateException: banco fora\n"                                          // 2
                    + "\tat a.b.Servico.gravar(Servico.java:10)\n"                                             // 3
                    + "2026-12-10 10:07:00,003 ERROR [a.Servico] (t3) Falha ao gravar pedido 456\n"            // 4
                    + "2026-12-10 11:30:00,004 WARN  [a.Fila] (Thread-1 (ActiveMQ-threads)) RESEND 13: init\n" // 5
                    + "2026-12-10 11:31:00,005 WARNING [a.Fila] (Thread-2 (ActiveMQ-threads)) RESEND 178: init\n" // 6
                    + "2026-12-10 12:00:00,006 ERROR [a.Mail] (t4) Falha 3\n";                                  // 7

    @TempDir
    Path pasta;

    private Path arquivo;

    @BeforeEach
    void preparar() throws Exception {
        IndiceLinhas.limpar_cache();
        ResumoLog.limpar_cache();
        arquivo = Files.write(pasta.resolve("server.log"), LOG.getBytes(StandardCharsets.UTF_8));
    }

    private ResumoLog resumir() throws Exception {
        ResumoLog resumo = ResumoLog.de(arquivo);
        assertTrue(resumo.atualizar(IndiceLinhas.de(arquivo), 5000));
        return resumo;
    }

    @Test
    void contaErrosEAvisosSemContarContinuacao() throws Exception {
        ResumoLog resumo = resumir();
        assertEquals(3, resumo.total_erros());
        assertEquals(2, resumo.total_avisos());
        assertEquals(8, resumo.linhas_processadas());
    }

    @Test
    void agrupaPelaMensagemSemNumeros() throws Exception {
        List<ResumoLog.Grupo> grupos = resumir().principais_grupos(10);
        assertEquals(3, grupos.size());

        // Empate em 2: o mais recente (fila, linha 6) vem antes
        ResumoLog.Grupo gravar = grupos.get(1);
        assertEquals(2, gravar.total);
        assertEquals("ERROR", gravar.nivel);
        assertEquals("a.Servico", gravar.categoria);
        assertEquals("Falha ao gravar pedido 123", gravar.mensagem);
        assertEquals(1, gravar.primeira_linha);
        assertEquals(4, gravar.ultima_linha);
        assertEquals(10 * 60 + 5, gravar.primeiro_minuto);
        assertEquals(10 * 60 + 7, gravar.ultimo_minuto);
        assertEquals("Falha ao gravar pedido", gravar.chave_busca);

        ResumoLog.Grupo fila = grupos.get(0);
        assertEquals(2, fila.total);
        assertEquals("WARN", fila.nivel);
        assertEquals("RESEND 13: init", fila.mensagem);
    }

    @Test
    void chaveCurtaUsaACategoria() throws Exception {
        ResumoLog.Grupo mail = resumir().principais_grupos(10).get(2);
        assertEquals("[a.Mail]", mail.chave_busca);
    }

    @Test
    void chaveUsaOMaiorTrechoSemNumeros() {
        ResumoLog.Entrada entrada = ResumoLog.separar(
                "2026-12-10 14:00:39,706 ERROR [org.jboss.as.ejb3.invocation] (t1) WFLYEJB0034: EJB Invocation failed on component x");
        assertEquals(": EJB Invocation failed on component x", ResumoLog.chave_busca(entrada));
    }

    @Test
    void separaThreadComParentesesDentro() {
        ResumoLog.Entrada entrada = ResumoLog.separar(
                "2026-12-10 14:00:39,706 WARN  [com.x.WCMDeployMDBBean] (Thread-156 (ActiveMQ-client-global-threads)) *** Could not process");
        assertEquals("WARN", entrada.nivel);
        assertEquals("com.x.WCMDeployMDBBean", entrada.categoria);
        assertEquals("*** Could not process", entrada.mensagem);
        assertEquals(14 * 60, entrada.minuto);
        assertNull(ResumoLog.separar("\tat a.b.C.d(C.java:1)"));
    }

    @Test
    void normalizaIdsENumeros() {
        assertEquals("sessao # do usuario # em #ms",
                ResumoLog.normalizar("sessao 9f86d081884c7d65 do usuario 42 em 300ms"));
        assertEquals("id #", ResumoLog.normalizar("id 123e4567-e89b-12d3-a456-426614174000"));
    }

    @Test
    void linhaDoTempoPorIntervaloComPrimeiraLinha() throws Exception {
        List<int[]> intervalos = resumir().linha_do_tempo();
        // 10:00-10:09 (linhas 0 a 4), 11:30-11:39 (5 e 6), 12:00-12:09 (7)
        assertEquals(3, intervalos.size());
        int[] dez_horas = intervalos.get(0);
        assertEquals(60, dez_horas[0]);
        assertEquals(2, dez_horas[1]);
        assertEquals(0, dez_horas[2]);
        assertEquals(0, dez_horas[3]);
        int[] onze_e_meia = intervalos.get(1);
        assertEquals(69, onze_e_meia[0]);
        assertEquals(0, onze_e_meia[1]);
        assertEquals(2, onze_e_meia[2]);
        assertEquals(5, onze_e_meia[3]);
    }

    @Test
    void continuaDeOndeParouQuandoOArquivoCresce() throws Exception {
        ResumoLog resumo = resumir();
        Files.write(arquivo, "2026-12-10 13:00:00,007 ERROR [a.Servico] (t5) Falha ao gravar pedido 789\n"
                .getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        assertTrue(resumo.atualizar(IndiceLinhas.de(arquivo), 5000));
        assertEquals(4, resumo.total_erros());
        ResumoLog.Grupo gravar = resumo.principais_grupos(10).get(0);
        assertEquals(3, gravar.total);
        assertEquals(8, gravar.ultima_linha);
    }

    @Test
    void ultimaLinhaSemQuebraFicaParaDepois() throws Exception {
        Files.write(arquivo, "2026-12-10 13:00:00,007 ERROR [a.X] (t5) escrevendo".getBytes(StandardCharsets.UTF_8),
                StandardOpenOption.APPEND);
        ResumoLog resumo = resumir();
        assertEquals(3, resumo.total_erros());
        Files.write(arquivo, " ainda\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        assertTrue(resumo.atualizar(IndiceLinhas.de(arquivo), 5000));
        assertEquals(4, resumo.total_erros());
        assertEquals("escrevendo ainda", resumo.principais_grupos(10).stream()
                .filter(grupo -> grupo.categoria.equals("a.X")).findFirst().get().mensagem);
    }

    @Test
    void arquivoTrocadoPorUmMaiorComecaDeNovo() throws Exception {
        ResumoLog resumo = resumir();
        StringBuilder novo = new StringBuilder();
        for (int i = 0; i < 40; i++) {
            novo.append("2026-12-11 00:00:01,000 WARN  [a.Y] (t1) novo dia ").append(i).append('\n');
        }
        Files.delete(arquivo);
        Files.write(arquivo, novo.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(Files.size(arquivo) > LOG.length());
        assertTrue(resumo.atualizar(IndiceLinhas.de(arquivo), 5000));
        assertEquals(0, resumo.total_erros());
        assertEquals(40, resumo.total_avisos());
    }

    @Test
    void arquivoRecriadoComecaDeNovo() throws Exception {
        ResumoLog resumo = resumir();
        Files.write(arquivo, "2026-12-11 00:00:01,000 WARN  [a.Y] (t1) novo dia\n".getBytes(StandardCharsets.UTF_8));
        IndiceLinhas.limpar_cache();
        assertTrue(resumo.atualizar(IndiceLinhas.de(arquivo), 5000));
        assertEquals(0, resumo.total_erros());
        assertEquals(1, resumo.total_avisos());
        assertFalse(resumo.principais_grupos(10).isEmpty());
    }
}
