package log_viewer;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Formato das linhas do server.log do Fluig (WildFly):
 *   2026-12-10 13:31:08,315 WARN  [categoria] (thread) mensagem
 * Linha que nao comeca assim e continuacao da entrada anterior (SQL, stack trace, dump).
 */
public final class FormatoLog {

    private static final Pattern CABECALHO =
            Pattern.compile("^\\d{4}-\\d{2}-\\d{2} (\\d{2}):(\\d{2}):\\d{2}[,.]\\d{3}\\s+([A-Z]+)\\b");

    private FormatoLog() {
    }

    /** Nivel e minuto do dia de uma entrada. minuto = -1 quando nao se sabe. */
    public static final class Estado {
        public final String nivel;
        public final int minuto;

        public Estado(String nivel, int minuto) {
            this.nivel = nivel;
            this.minuto = minuto;
        }

        public static final Estado DESCONHECIDO = new Estado(null, -1);
    }

    /** Estado se a linha for cabecalho de entrada; null se for continuacao. */
    public static Estado ler_cabecalho(String linha) {
        if (linha == null || linha.length() < 24 || !Character.isDigit(linha.charAt(0))) {
            return null;
        }
        Matcher cabecalho = CABECALHO.matcher(linha);
        if (!cabecalho.find()) {
            return null;
        }
        int minuto = Integer.parseInt(cabecalho.group(1)) * 60 + Integer.parseInt(cabecalho.group(2));
        return new Estado(normalizar_nivel(cabecalho.group(3)), minuto);
    }

    /** Junta os nomes de nivel do JBoss Logging e do java.util.logging em cinco grupos. */
    static String normalizar_nivel(String nivel) {
        switch (nivel) {
            case "FATAL":
            case "SEVERE":
            case "ERROR":
                return "ERROR";
            case "WARN":
            case "WARNING":
                return "WARN";
            case "INFO":
            case "CONFIG":
                return "INFO";
            case "DEBUG":
            case "FINE":
                return "DEBUG";
            case "TRACE":
            case "FINER":
            case "FINEST":
                return "TRACE";
            default:
                return nivel;
        }
    }

    /** "HH:mm" para minuto do dia; -1 se vazio ou invalido. */
    public static int minuto_de_texto(String texto) {
        if (texto == null || !texto.matches("^\\d{2}:\\d{2}$")) {
            return -1;
        }
        int hora = Integer.parseInt(texto.substring(0, 2));
        int minuto = Integer.parseInt(texto.substring(3, 5));
        if (hora > 23 || minuto > 59) {
            return -1;
        }
        return hora * 60 + minuto;
    }
}
