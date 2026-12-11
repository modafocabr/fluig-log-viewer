package log_viewer;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApiServletTest {

    @Test
    void auditoria_nao_deixa_forjar_linha_no_log() {
        assertEquals("termo 2026-12-11 00:00:00,000 ERROR falso",
                ApiServlet.limpar("termo\n2026-12-11 00:00:00,000 ERROR falso"));
        assertEquals("a b c", ApiServlet.limpar("a\rb\u2028c"));
        assertEquals("", ApiServlet.limpar(null));
    }

    @Test
    void auditoria_corta_texto_longo() {
        String limpo = ApiServlet.limpar("x".repeat(500));
        assertEquals(203, limpo.length());
        assertTrue(limpo.endsWith("..."));
    }
}
