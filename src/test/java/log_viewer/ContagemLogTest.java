package log_viewer;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ContagemLogTest {

    private static final String LOG =
            "2026-12-10 10:00:00,001 INFO  [a.Servico] (t1) iniciando\n"                            // 0
                    + "2026-12-10 10:05:00,002 ERROR [a.Servico] (t2) Falha ao gravar pedido 123\n" // 1
                    + "java.lang.IllegalStateException: banco fora\n"                               // 2
                    + "\tat a.b.Servico.gravar(Servico.java:10)\n"                                  // 3
                    + "2026-12-10 10:07:00,003 ERROR [a.Servico] (t3) Falha ao gravar pedido 456\n" // 4
                    + "2026-12-10 11:30:00,004 WARN  [a.Fila] (t5) RESEND 13: init\n"               // 5
                    + "2026-12-10 12:00:00,006 ERROR [a.Mail] (t4) Falha 3\n";                      // 6

    @TempDir
    Path pasta;

    private Path arquivo;

    @BeforeEach
    void preparar() throws Exception {
        ContagemLog.limpar_cache();
        arquivo = Files.write(pasta.resolve("server.log"), LOG.getBytes(StandardCharsets.UTF_8));
    }

    private static BuscaLog.Criterio criterio(String termo, String... niveis) {
        BuscaLog.Criterio criterio = new BuscaLog.Criterio();
        criterio.termo = termo;
        criterio.niveis = Set.of(niveis);
        return criterio;
    }

    private ContagemLog contar(BuscaLog.Criterio criterio) throws Exception {
        ContagemLog contagem = ContagemLog.de(arquivo, criterio);
        assertTrue(contagem.atualizar(5000));
        return contagem;
    }

    @Test
    void contaTermoComPrimeiraEUltima() throws Exception {
        ContagemLog contagem = contar(criterio("gravar"));
        // Linhas 1, 3 (stack trace) e 4: com termo, conta toda linha que casa
        assertEquals(3, contagem.total());
        assertEquals(1, contagem.primeira_linha());
        assertEquals(10 * 60 + 5, contagem.primeiro_minuto());
        assertEquals(4, contagem.ultima_linha());
        assertEquals(10 * 60 + 7, contagem.ultimo_minuto());
        assertEquals(Files.size(arquivo), contagem.bytes_processados());
    }

    @Test
    void semTermoContaSoAsEntradasDoNivel() throws Exception {
        ContagemLog contagem = contar(criterio("", "ERROR"));
        assertEquals(3, contagem.total());
        assertEquals(1, contagem.primeira_linha());
        assertEquals(6, contagem.ultima_linha());
    }

    @Test
    void respeitaNivelEHorario() throws Exception {
        BuscaLog.Criterio criterio = criterio("Falha", "ERROR");
        criterio.minuto_de = 10 * 60 + 6;
        ContagemLog contagem = contar(criterio);
        assertEquals(2, contagem.total());
        assertEquals(4, contagem.primeira_linha());
        assertEquals(6, contagem.ultima_linha());
    }

    @Test
    void semOcorrenciaFicaComMenosUm() throws Exception {
        ContagemLog contagem = contar(criterio("nao existe"));
        assertEquals(0, contagem.total());
        assertEquals(-1, contagem.primeira_linha());
        assertEquals(-1, contagem.ultima_linha());
    }

    @Test
    void cachePorArquivoECriterio() throws Exception {
        assertSame(ContagemLog.de(arquivo, criterio("Falha")), ContagemLog.de(arquivo, criterio("Falha")));
        assertNotSame(ContagemLog.de(arquivo, criterio("Falha")), ContagemLog.de(arquivo, criterio("falha")));
        assertNotSame(ContagemLog.de(arquivo, criterio("Falha")), ContagemLog.de(arquivo, criterio("Falha", "ERROR")));
        BuscaLog.Criterio regex = criterio("Falha");
        regex.regex = true;
        assertNotSame(ContagemLog.de(arquivo, criterio("Falha")), ContagemLog.de(arquivo, regex));
    }

    @Test
    void continuaQuandoOArquivoCresce() throws Exception {
        ContagemLog contagem = contar(criterio("Falha"));
        assertEquals(3, contagem.total());
        Files.write(arquivo, "2026-12-10 13:00:00,007 ERROR [a.Mail] (t4) Falha 4\n2026-12-10 13:01:00,0"
                .getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        assertTrue(contagem.atualizar(5000));
        assertEquals(4, contagem.total());
        assertEquals(7, contagem.ultima_linha());

        // A linha sem '\n' ainda estava sendo escrita: entra quando terminar
        Files.write(arquivo, "08 ERROR [a.Mail] (t4) Falha 5\n".getBytes(StandardCharsets.UTF_8), StandardOpenOption.APPEND);
        assertTrue(contagem.atualizar(5000));
        assertEquals(5, contagem.total());
        assertEquals(8, contagem.ultima_linha());
        assertEquals(13 * 60 + 1, contagem.ultimo_minuto());
    }

    @Test
    void recomecaQuandoOArquivoEncolhe() throws Exception {
        ContagemLog contagem = contar(criterio("Falha"));
        assertEquals(3, contagem.total());
        Files.write(arquivo, "2026-12-11 00:00:01,000 ERROR [a.Mail] (t4) Falha 9\n".getBytes(StandardCharsets.UTF_8));
        assertTrue(contagem.atualizar(5000));
        assertEquals(1, contagem.total());
        assertEquals(0, contagem.primeira_linha());
        assertEquals(0, contagem.primeiro_minuto());
    }

    @Test
    void recomecaQuandoOArquivoETrocadoPorUmMaior() throws Exception {
        ContagemLog contagem = contar(criterio("Falha"));
        assertEquals(3, contagem.total());
        StringBuilder novo = new StringBuilder();
        for (int i = 0; i < 20; i++) {
            novo.append("2026-12-11 00:00:01,000 ERROR [a.Mail] (t4) Falha nova ").append(i).append('\n');
        }
        Files.delete(arquivo);
        Files.write(arquivo, novo.toString().getBytes(StandardCharsets.UTF_8));
        assertTrue(contagem.atualizar(5000));
        assertEquals(20, contagem.total());
        assertEquals(0, contagem.primeira_linha());
    }

    @Test
    void paraNoPrazoEContinuaDepois() throws Exception {
        StringBuilder grande = new StringBuilder();
        for (int i = 0; i < 50_000; i++) {
            grande.append("2026-12-10 10:00:00,000 ERROR [a.X] (t) Falha ").append(i).append('\n');
        }
        Files.write(arquivo, grande.toString().getBytes(StandardCharsets.UTF_8));
        ContagemLog contagem = ContagemLog.de(arquivo, criterio("Falha"));
        assertFalse(contagem.atualizar(0));
        assertTrue(contagem.bytes_processados() > 0);
        assertTrue(contagem.bytes_processados() < Files.size(arquivo));
        while (!contagem.atualizar(5000)) {
            // continua de onde parou
        }
        assertEquals(50_000, contagem.total());
        assertEquals(49_999, contagem.ultima_linha());
    }

    @Test
    void regexInvalidaNaoEntraNoCache() {
        BuscaLog.Criterio criterio = criterio("(sem fechar");
        criterio.regex = true;
        assertThrows(BuscaLog.RegexInvalida.class, () -> ContagemLog.de(arquivo, criterio));
    }
}
