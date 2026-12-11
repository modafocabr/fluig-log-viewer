package log_viewer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PastaLogTest {

    @TempDir
    Path raiz;

    private PastaLog criar_pasta() throws Exception {
        Path pasta = Files.createDirectory(raiz.resolve("log"));
        Files.write(pasta.resolve("server.log"), "hoje\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pasta.resolve("server.log.2026-12-09"), "ontem\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pasta.resolve("audit.log"), "a\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pasta.resolve("RequestPipeline.renderPage.home.csv"), "x\n".getBytes(StandardCharsets.UTF_8));
        Files.write(pasta.resolve("segredo.txt"), "nao\n".getBytes(StandardCharsets.UTF_8));
        Files.createDirectory(pasta.resolve("subpasta.log"));
        Files.write(raiz.resolve("fora.log"), "fora\n".getBytes(StandardCharsets.UTF_8));
        return new PastaLog(pasta);
    }

    @Test
    void lista_so_arquivos_permitidos() throws Exception {
        PastaLog pasta = criar_pasta();
        List<String> nomes = pasta.listar().stream().map(item -> item.nome).sorted().collect(Collectors.toList());
        assertEquals(List.of("RequestPipeline.renderPage.home.csv", "audit.log", "server.log", "server.log.2026-12-09"), nomes);
    }

    @Test
    void classifica_tipo_data_e_atual() throws Exception {
        PastaLog pasta = criar_pasta();
        PastaLog.ArquivoLog ontem = pasta.listar().stream().filter(item -> item.nome.equals("server.log.2026-12-09")).findFirst().orElseThrow();
        PastaLog.ArquivoLog hoje = pasta.listar().stream().filter(item -> item.nome.equals("server.log")).findFirst().orElseThrow();
        assertEquals("server", ontem.tipo);
        assertEquals("2026-12-09", ontem.data);
        assertEquals("2026-12-09", ontem.dia);
        assertFalse(ontem.atual);
        assertTrue(hoje.atual);
        assertNull(hoje.data);
        // Sem data no nome: o dia vem da ultima escrita, no fuso do servidor
        assertEquals(java.time.Instant.ofEpochMilli(pasta.caminho().resolve("server.log").toFile().lastModified())
                .atZone(java.time.ZoneId.systemDefault()).toLocalDate().toString(), hoje.dia);
        assertEquals("desempenho", PastaLog.tipo_do_arquivo("x.csv"));
    }

    @Test
    void resolve_nome_valido() throws Exception {
        PastaLog pasta = criar_pasta();
        assertNotNull(pasta.resolver("server.log.2026-12-09"));
    }

    @Test
    void recusa_travessia_de_pasta_e_nomes_estranhos() throws Exception {
        PastaLog pasta = criar_pasta();
        assertNull(pasta.resolver(null));
        assertNull(pasta.resolver(""));
        assertNull(pasta.resolver("../fora.log"));
        assertNull(pasta.resolver("..\\fora.log"));
        assertNull(pasta.resolver("/etc/passwd"));
        assertNull(pasta.resolver("log/../../fora.log"));
        assertNull(pasta.resolver("segredo.txt"));
        assertNull(pasta.resolver("subpasta.log"));
        assertNull(pasta.resolver("nao_existe.log"));
        assertNull(pasta.resolver("server.log%00.txt"));
        assertNull(pasta.resolver(".server.log"));
    }

    @Test
    void recusa_link_simbolico() throws Exception {
        PastaLog pasta = criar_pasta();
        Path link = pasta.caminho().resolve("link.log");
        try {
            Files.createSymbolicLink(link, raiz.resolve("fora.log"));
        } catch (Exception erro) {
            // Windows sem permissao de criar link: nada a testar aqui
            return;
        }
        assertNull(pasta.resolver("link.log"));
        assertFalse(pasta.listar().stream().anyMatch(item -> item.nome.equals("link.log")));
    }
}
